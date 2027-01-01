package com.senkoje.infrastructure.tts;

import com.senkoje.domain.model.TargetLanguage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Nhà cung cấp TTS sử dụng bộ tổng hợp giọng nói sẵn có của hệ điều hành thông qua ProcessBuilder:
 * Windows (PowerShell + System.Speech), macOS (say), Linux (espeak-ng hoặc spd-say).
 * Mọi văn bản thẻ học đều được truyền qua tham số riêng biệt hoặc biến môi trường để tránh hoàn toàn lỗi chèn lệnh.
 */
public class SystemTtsProvider implements TtsService {

    public static final String PROVIDER_ID = "system";

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration SPEAK_TIMEOUT = Duration.ofSeconds(15);

    // Kịch bản PowerShell hằng số đọc văn bản từ biến môi trường, tuyệt đối không nối chuỗi đầu vào người dùng
    private static final String WINDOWS_PROBE_SCRIPT =
            "Add-Type -AssemblyName System.Speech; "
                    + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                    + "$s.GetInstalledVoices().Count";

    private static final String WINDOWS_LIST_VOICES_SCRIPT =
            "Add-Type -AssemblyName System.Speech; "
                    + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                    + "$s.GetInstalledVoices() | ForEach-Object { "
                    + "$i = $_.VoiceInfo; Write-Output ($i.Name + '|' + $i.Culture.Name) }";

    private static final String WINDOWS_SPEAK_SCRIPT =
            "Add-Type -AssemblyName System.Speech; "
                    + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                    + "$rate = 0; [int]::TryParse($env:SENKOJE_TTS_RATE, [ref]$rate) | Out-Null; "
                    + "$s.Rate = [Math]::Max(-10, [Math]::Min(10, $rate)); "
                    + "if (-not [string]::IsNullOrWhiteSpace($env:SENKOJE_TTS_VOICE)) { "
                    + "  try { $s.SelectVoice($env:SENKOJE_TTS_VOICE) } catch { } "
                    + "} elseif (-not [string]::IsNullOrWhiteSpace($env:SENKOJE_TTS_LANG)) { "
                    + "  $match = $s.GetInstalledVoices() | Where-Object { "
                    + "    $_.VoiceInfo.Culture.Name -like ($env:SENKOJE_TTS_LANG + '*') "
                    + "  } | Select-Object -First 1; "
                    + "  if ($null -ne $match) { $s.SelectVoice($match.VoiceInfo.Name) } "
                    + "}; "
                    + "if (-not [string]::IsNullOrWhiteSpace($env:SENKOJE_TTS_SSML)) { "
                    + "  try { $s.SpeakSsml($env:SENKOJE_TTS_SSML) } catch { $s.Speak($env:SENKOJE_TTS_TEXT) } "
                    + "} else { "
                    + "  $s.Speak($env:SENKOJE_TTS_TEXT) "
                    + "}";

    private final OsFamily osFamily;
    private final ProcessRunner processRunner;
    // Worker PowerShell tái sử dụng riêng cho Windows (luôn là null trên macOS, Linux hoặc chế độ test ProcessRunner)
    private final WindowsPersistentTtsWorker windowsWorker;
    // Trình phát WAV trong bộ nhớ riêng cho Windows khi dùng luồng tổng hợp nền + bộ nhớ đệm LRU
    private final WaveAudioPlayer waveAudioPlayer;
    // Bộ nhớ đệm an toàn đa luồng lưu danh sách giọng đọc theo từng ngôn ngữ để tránh gọi PowerShell lặp lại
    private final Map<TargetLanguage, List<TtsVoice>> voiceCache = new ConcurrentHashMap<>();
    // Bộ nhớ đệm LRU lưu WAV đã tổng hợp sẵn cho phát tức thì khi trúng đệm
    private final TtsAudioCache audioCache = new TtsAudioCache();
    // Khử trùng lặp các lượt tổng hợp WAV song song cho cùng một khóa (ví dụ: prefetch trùng lúc bấm Nghe)
    private final ConcurrentHashMap<TtsAudioCache.CacheKey, CompletableFuture<SynthOutcome>> inFlightSyntheses =
            new ConcurrentHashMap<>();
    private final AtomicLong playbackSequence = new AtomicLong(0L);
    private final AtomicBoolean directWindowsSpeakActive = new AtomicBoolean(false);

    /**
     * Khởi tạo nhà cung cấp SystemTtsProvider với hệ điều hành hiện tại, DefaultProcessRunner,
     * worker nền Windows khởi tạo lười và trình phát WAV trong bộ nhớ khi chạy trên Windows.
     */
    public SystemTtsProvider() {
        this(
                System.getProperty("os.name", ""),
                new DefaultProcessRunner(),
                detectOsFamily(System.getProperty("os.name", "")) == OsFamily.WINDOWS
                        ? new WindowsPersistentTtsWorker()
                        : null,
                detectOsFamily(System.getProperty("os.name", "")) == OsFamily.WINDOWS
                        ? new JavaxSoundWavePlayer()
                        : null
        );
    }

    /**
     * Khởi tạo nhà cung cấp SystemTtsProvider với tên hệ điều hành và ProcessRunner tiêm vào phục vụ kiểm thử.
     *
     * @param osName tên hệ điều hành (ví dụ: Windows 11, Mac OS X, Linux)
     * @param processRunner bộ thực thi tiến trình
     */
    public SystemTtsProvider(String osName, ProcessRunner processRunner) {
        this(osName, processRunner, null, null);
    }

    /**
     * Khởi tạo nhà cung cấp SystemTtsProvider với ProcessRunner và worker nền Windows tùy chọn phục vụ kiểm thử.
     * Worker nền chỉ được kích hoạt trên Windows và luôn bị bỏ qua trên macOS hoặc Linux.
     *
     * @param osName tên hệ điều hành
     * @param processRunner bộ thực thi tiến trình cho lệnh thăm dò và dự phòng chạy một lần
     * @param windowsWorker worker PowerShell nền cho Windows (có thể null)
     */
    SystemTtsProvider(String osName, ProcessRunner processRunner, WindowsPersistentTtsWorker windowsWorker) {
        this(osName, processRunner, windowsWorker, null);
    }

    /**
     * Khởi tạo nhà cung cấp SystemTtsProvider đầy đủ với worker nền và trình phát WAV tiêm vào phục vụ kiểm thử.
     * Cả worker nền và trình phát WAV chỉ được kích hoạt trên Windows.
     *
     * @param osName tên hệ điều hành
     * @param processRunner bộ thực thi tiến trình cho lệnh thăm dò và dự phòng chạy một lần
     * @param windowsWorker worker PowerShell nền cho Windows (có thể null)
     * @param waveAudioPlayer trình phát WAV trong bộ nhớ cho Windows (có thể null để phát trực tiếp qua worker)
     */
    SystemTtsProvider(
            String osName,
            ProcessRunner processRunner,
            WindowsPersistentTtsWorker windowsWorker,
            WaveAudioPlayer waveAudioPlayer
    ) {
        this.osFamily = detectOsFamily(osName);
        this.processRunner = Objects.requireNonNull(processRunner, "processRunner must not be null");
        this.windowsWorker = this.osFamily == OsFamily.WINDOWS ? windowsWorker : null;
        this.waveAudioPlayer = this.osFamily == OsFamily.WINDOWS ? waveAudioPlayer : null;
    }

    @Override
    public String getProviderId() {
        return PROVIDER_ID;
    }

    @Override
    public TtsAvailability checkAvailability() {
        return switch (osFamily) {
            case WINDOWS -> checkWindowsAvailability();
            case MACOS -> checkMacAvailability();
            case LINUX -> checkLinuxAvailability();
            case OTHER -> new TtsAvailability(
                    false, PROVIDER_ID, "tts.status.unsupportedOs", "Unsupported operating system");
        };
    }

    @Override
    public List<TtsVoice> listVoices(TargetLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        return voiceCache.computeIfAbsent(language, this::probeVoices);
    }

    @Override
    public void invalidateVoiceCache() {
        voiceCache.clear();
        audioCache.clear();
        if (windowsWorker != null) {
            // Làm mới worker nền để nhận các giọng đọc Windows vừa được người dùng cài đặt thêm
            windowsWorker.reset();
        }
    }

    /**
     * Khởi động sẵn worker TTS nền trên Windows để giảm tối đa độ trễ ở lượt phát âm đầu tiên.
     */
    public void warmUp() {
        if (osFamily == OsFamily.WINDOWS && windowsWorker != null) {
            windowsWorker.warmUp();
        }
    }

    /**
     * Tổng hợp âm thầm dữ liệu WAV của một mục trọng tâm vào bộ nhớ đệm LRU trên Windows
     * mà không phát ra loa, giúp bấm Nghe phản hồi gần như tức thì.
     *
     * @param request yêu cầu cần tổng hợp trước
     */
    public void prefetch(TtsPlaybackRequest request) {
        if (request == null || request.text().isBlank()) {
            return;
        }
        if (osFamily == OsFamily.WINDOWS && windowsWorker != null && waveAudioPlayer != null) {
            getOrSynthesizeWindowsWav(request);
        }
    }

    private List<TtsVoice> probeVoices(TargetLanguage language) {
        return switch (osFamily) {
            case WINDOWS -> listWindowsVoices(language);
            case MACOS -> listMacVoices(language);
            case LINUX -> listLinuxVoices(language);
            case OTHER -> List.of();
        };
    }

    @Override
    public TtsPlaybackResult speak(TtsPlaybackRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.text().isBlank()) {
            return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.emptyText", "");
        }

        // Tăng số thứ tự phát để vô hiệu hóa các lượt đang chờ trước đó và chỉ dừng âm thanh đang phát
        long mySeq = playbackSequence.incrementAndGet();
        stopActiveAudioOnly();

        return switch (osFamily) {
            case WINDOWS -> speakWindows(request, mySeq);
            case MACOS -> speakMac(request);
            case LINUX -> speakLinux(request);
            case OTHER -> new TtsPlaybackResult(
                    false, PROVIDER_ID, "tts.status.unsupportedOs", "Unsupported operating system");
        };
    }

    @Override
    public void stop() {
        playbackSequence.incrementAndGet();
        stopActiveAudioOnly();
    }

    @Override
    public void close() {
        playbackSequence.incrementAndGet();
        if (waveAudioPlayer != null) {
            waveAudioPlayer.stop();
        }
        audioCache.clear();
        processRunner.cancelActive();
        if (windowsWorker != null) {
            windowsWorker.close();
        }
    }

    private void stopActiveAudioOnly() {
        if (waveAudioPlayer != null) {
            waveAudioPlayer.stop();
        }
        processRunner.cancelActive();
        // Chỉ dừng worker nền khi đang phát trực tiếp bằng SPEAK để không làm chết tiến trình PowerShell ấm
        if (windowsWorker != null && (waveAudioPlayer == null || directWindowsSpeakActive.get())) {
            windowsWorker.stop();
        }
    }

    private TtsAvailability checkWindowsAvailability() {
        ProcessExecutionResult result = processRunner.run(
                List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", WINDOWS_PROBE_SCRIPT),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (result.isSuccess()) {
            return new TtsAvailability(true, PROVIDER_ID, "tts.status.ready", "Windows System.Speech");
        }
        return new TtsAvailability(false, PROVIDER_ID, "tts.status.systemUnavailable", result.stderr());
    }

    private TtsAvailability checkMacAvailability() {
        ProcessExecutionResult result = processRunner.run(
                List.of("say", "-v", "?"),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (result.isSuccess()) {
            return new TtsAvailability(true, PROVIDER_ID, "tts.status.ready", "macOS say");
        }
        return new TtsAvailability(false, PROVIDER_ID, "tts.status.systemUnavailable", result.stderr());
    }

    private TtsAvailability checkLinuxAvailability() {
        ProcessExecutionResult espeak = processRunner.run(
                List.of("espeak-ng", "--version"),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (espeak.isSuccess()) {
            return new TtsAvailability(true, PROVIDER_ID, "tts.status.ready", "Linux espeak-ng");
        }
        ProcessExecutionResult spdSay = processRunner.run(
                List.of("spd-say", "--version"),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (spdSay.isSuccess()) {
            return new TtsAvailability(true, PROVIDER_ID, "tts.status.ready", "Linux spd-say");
        }
        return new TtsAvailability(
                false, PROVIDER_ID, "tts.status.systemUnavailable", "Neither espeak-ng nor spd-say found");
    }

    private List<TtsVoice> listWindowsVoices(TargetLanguage language) {
        ProcessExecutionResult result = processRunner.run(
                List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", WINDOWS_LIST_VOICES_SCRIPT),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (!result.isSuccess() || result.stdout().isBlank()) {
            return List.of();
        }
        String prefix = language == TargetLanguage.JA ? "ja" : "en";
        List<TtsVoice> voices = new ArrayList<>();
        for (String line : result.stdout().split("\\R")) {
            String[] parts = line.split("\\|", 2);
            if (parts.length == 2 && parts[1].toLowerCase(Locale.ROOT).startsWith(prefix)) {
                String name = parts[0].trim();
                if (!name.isEmpty()) {
                    voices.add(new TtsVoice(name, name + " (" + parts[1].trim() + ")", language));
                }
            }
        }
        return List.copyOf(voices);
    }

    private List<TtsVoice> listMacVoices(TargetLanguage language) {
        ProcessExecutionResult result = processRunner.run(
                List.of("say", "-v", "?"),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (!result.isSuccess() || result.stdout().isBlank()) {
            return List.of();
        }
        String localePrefix = language == TargetLanguage.JA ? "ja_" : "en_";
        List<TtsVoice> voices = new ArrayList<>();
        for (String line : result.stdout().split("\\R")) {
            if (line.contains(localePrefix)) {
                String trimmed = line.trim();
                int firstSpace = trimmed.indexOf(' ');
                if (firstSpace > 0) {
                    String voiceName = trimmed.substring(0, firstSpace).trim();
                    voices.add(new TtsVoice(voiceName, voiceName, language));
                }
            }
        }
        return List.copyOf(voices);
    }

    private List<TtsVoice> listLinuxVoices(TargetLanguage language) {
        String langCode = language == TargetLanguage.JA ? "ja" : "en";
        ProcessExecutionResult result = processRunner.run(
                List.of("espeak-ng", "--voices=" + langCode),
                Map.of(),
                PROBE_TIMEOUT
        );
        if (!result.isSuccess() || result.stdout().isBlank()) {
            return List.of();
        }
        List<TtsVoice> voices = new ArrayList<>();
        String[] lines = result.stdout().split("\\R");
        for (int i = 1; i < lines.length; i++) {
            String[] cols = lines[i].trim().split("\\s+");
            if (cols.length >= 4) {
                String name = cols[3];
                voices.add(new TtsVoice(name, name, language));
            }
        }
        return List.copyOf(voices);
    }

    private TtsPlaybackResult speakWindows(TtsPlaybackRequest request, long mySeq) {
        if (windowsWorker != null && waveAudioPlayer != null) {
            SynthOutcome synth = getOrSynthesizeWindowsWav(request);
            if (mySeq != playbackSequence.get()) {
                return cancelledResult();
            }
            return switch (synth.status()) {
                case SUCCEEDED -> {
                    WaveAudioPlayer.WavePlayResult playResult = waveAudioPlayer.play(synth.wavBytes());
                    yield switch (playResult.outcome()) {
                        case PLAYED -> new TtsPlaybackResult(true, PROVIDER_ID, "tts.status.played", "", false);
                        case CANCELLED -> cancelledResult();
                        case AUDIO_DEVICE_UNAVAILABLE -> speakWindowsDirect(request, mySeq);
                        case FAILED -> new TtsPlaybackResult(
                                false, PROVIDER_ID, "tts.status.failed", playResult.detailMessage(), false);
                    };
                }
                case WORKER_UNAVAILABLE -> speakWindowsOneShot(request);
                case CANCELLED, CLOSED -> cancelledResult();
                case TIMED_OUT -> new TtsPlaybackResult(
                        false, PROVIDER_ID, "tts.status.timeout", synth.detailMessage(), false);
                case SYNTHESIS_ERROR -> new TtsPlaybackResult(
                        false, PROVIDER_ID, "tts.status.failed", synth.detailMessage(), false);
            };
        }
        if (windowsWorker != null) {
            return speakWindowsDirect(request, mySeq);
        }
        return speakWindowsOneShot(request);
    }

    private TtsPlaybackResult speakWindowsDirect(TtsPlaybackRequest request, long mySeq) {
        if (mySeq != playbackSequence.get()) {
            return cancelledResult();
        }
        directWindowsSpeakActive.set(true);
        try {
            WindowsPersistentTtsWorker.WorkerSpeakResult workerResult = windowsWorker.speak(request, SPEAK_TIMEOUT);
            if (!workerResult.shouldFallbackToOneShot()) {
                return toPlaybackResult(workerResult);
            }
        } finally {
            directWindowsSpeakActive.set(false);
        }
        // Dự phòng trong suốt sang lệnh PowerShell chạy một lần nếu worker nền không thể khởi động hoặc phục hồi
        return speakWindowsOneShot(request);
    }

    private SynthOutcome getOrSynthesizeWindowsWav(TtsPlaybackRequest request) {
        int effectiveRate = WindowsPersistentTtsWorker.toSapiRate(request.speechRate(), request.language());
        TtsAudioCache.CacheKey key = new TtsAudioCache.CacheKey(
                request.text(),
                request.language(),
                request.preferredVoice(),
                effectiveRate
        );
        byte[] cached = audioCache.get(key);
        if (cached != null) {
            return SynthOutcome.succeeded(cached);
        }

        CompletableFuture<SynthOutcome> newFuture = new CompletableFuture<>();
        CompletableFuture<SynthOutcome> existing = inFlightSyntheses.putIfAbsent(key, newFuture);
        if (existing != null) {
            try {
                return existing.get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return new SynthOutcome(WindowsPersistentTtsWorker.Status.CANCELLED, null, "");
            } catch (ExecutionException executionException) {
                Throwable cause = executionException.getCause();
                return new SynthOutcome(
                        WindowsPersistentTtsWorker.Status.SYNTHESIS_ERROR,
                        null,
                        cause == null ? "Speech synthesis failed" : cause.getMessage()
                );
            }
        }

        try {
            byte[] cachedAfterLock = audioCache.get(key);
            if (cachedAfterLock != null) {
                SynthOutcome hit = SynthOutcome.succeeded(cachedAfterLock);
                newFuture.complete(hit);
                return hit;
            }
            WindowsPersistentTtsWorker.WorkerSynthResult synthResult =
                    windowsWorker.synthesizeWav(request, SPEAK_TIMEOUT);
            SynthOutcome outcome = new SynthOutcome(
                    synthResult.status(),
                    synthResult.wavBytes(),
                    synthResult.detailMessage()
            );
            if (synthResult.isSuccess() && synthResult.wavBytes() != null && synthResult.wavBytes().length > 0) {
                audioCache.put(key, synthResult.wavBytes());
            }
            newFuture.complete(outcome);
            return outcome;
        } catch (RuntimeException exception) {
            SynthOutcome failed = new SynthOutcome(
                    WindowsPersistentTtsWorker.Status.SYNTHESIS_ERROR,
                    null,
                    exception.getMessage() == null ? "Speech synthesis failed" : exception.getMessage()
            );
            newFuture.complete(failed);
            return failed;
        } finally {
            inFlightSyntheses.remove(key, newFuture);
        }
    }

    private TtsPlaybackResult cancelledResult() {
        return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.cancelled", "", true);
    }

    private TtsPlaybackResult speakWindowsOneShot(TtsPlaybackRequest request) {
        int sapiRate = WindowsPersistentTtsWorker.toSapiRate(request.speechRate(), request.language());
        Map<String, String> env = new HashMap<>();
        env.put("SENKOJE_TTS_TEXT", request.text());
        env.put("SENKOJE_TTS_SSML", TtsSsmlBuilder.buildSsml(request.text(), request.language()));
        env.put("SENKOJE_TTS_VOICE", request.preferredVoice());
        env.put("SENKOJE_TTS_RATE", Integer.toString(sapiRate));
        env.put("SENKOJE_TTS_LANG", request.language() == TargetLanguage.JA ? "ja" : "en");

        ProcessExecutionResult result = processRunner.run(
                List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", WINDOWS_SPEAK_SCRIPT),
                env,
                SPEAK_TIMEOUT
        );
        return toPlaybackResult(result);
    }

    private TtsPlaybackResult speakMac(TtsPlaybackRequest request) {
        double baseWpm = request.language() == TargetLanguage.JA ? 150.0 : 180.0;
        int wordsPerMinute = (int) Math.max(75, Math.min(360, Math.round(baseWpm * request.speechRate())));
        List<String> command = new ArrayList<>();
        command.add("say");
        command.add("-r");
        command.add(Integer.toString(wordsPerMinute));
        if (!request.preferredVoice().isBlank()) {
            command.add("-v");
            command.add(request.preferredVoice());
        }
        command.add("--");
        command.add(request.text());

        ProcessExecutionResult result = processRunner.run(command, Map.of(), SPEAK_TIMEOUT);
        return toPlaybackResult(result);
    }

    private TtsPlaybackResult speakLinux(TtsPlaybackRequest request) {
        double baseWpm = request.language() == TargetLanguage.JA ? 145.0 : 170.0;
        int wordsPerMinute = (int) Math.max(75, Math.min(350, Math.round(baseWpm * request.speechRate())));
        String defaultVoice = request.language() == TargetLanguage.JA ? "ja" : "en";
        String voice = request.preferredVoice().isBlank() ? defaultVoice : request.preferredVoice();

        List<String> espeakCmd = List.of(
                "espeak-ng",
                "-v", voice,
                "-s", Integer.toString(wordsPerMinute),
                "--",
                request.text()
        );
        ProcessExecutionResult espeakResult = processRunner.run(espeakCmd, Map.of(), SPEAK_TIMEOUT);
        if (!espeakResult.launchFailed()) {
            return toPlaybackResult(espeakResult);
        }

        // Dự phòng bằng spd-say nếu espeak-ng không có trên máy Linux
        int ratePercent = (int) Math.max(-50, Math.min(100, Math.round((request.speechRate() - 1.0) * 100.0)));
        List<String> spdCmd = new ArrayList<>();
        spdCmd.add("spd-say");
        spdCmd.add("-w");
        spdCmd.add("-l");
        spdCmd.add(defaultVoice);
        spdCmd.add("-r");
        spdCmd.add(Integer.toString(ratePercent));
        if (!request.preferredVoice().isBlank()) {
            spdCmd.add("-y");
            spdCmd.add(request.preferredVoice());
        }
        spdCmd.add("--");
        spdCmd.add(request.text());

        ProcessExecutionResult spdResult = processRunner.run(spdCmd, Map.of(), SPEAK_TIMEOUT);
        return toPlaybackResult(spdResult);
    }

    private TtsPlaybackResult toPlaybackResult(WindowsPersistentTtsWorker.WorkerSpeakResult result) {
        return switch (result.status()) {
            case SUCCEEDED -> new TtsPlaybackResult(true, PROVIDER_ID, "tts.status.played", "", false);
            case CANCELLED, CLOSED -> new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.cancelled", "", true);
            case TIMED_OUT -> new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.timeout", result.detailMessage(), false);
            case SYNTHESIS_ERROR -> new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.failed", result.detailMessage(), false);
            case WORKER_UNAVAILABLE -> new TtsPlaybackResult(
                    false, PROVIDER_ID, "tts.status.systemUnavailable", result.detailMessage(), false);
        };
    }

    private TtsPlaybackResult toPlaybackResult(ProcessExecutionResult result) {
        if (result.isSuccess()) {
            return new TtsPlaybackResult(true, PROVIDER_ID, "tts.status.played", "", false);
        }
        if (result.cancelled()) {
            return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.cancelled", "", true);
        }
        if (result.timedOut()) {
            return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.timeout", result.stderr(), false);
        }
        if (result.launchFailed()) {
            return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.systemUnavailable", result.stderr(), false);
        }
        return new TtsPlaybackResult(false, PROVIDER_ID, "tts.status.failed", result.stderr(), false);
    }

    private static OsFamily detectOsFamily(String osName) {
        String normalized = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (normalized.contains("win")) {
            return OsFamily.WINDOWS;
        }
        if (normalized.contains("mac") || normalized.contains("darwin")) {
            return OsFamily.MACOS;
        }
        if (normalized.contains("nux") || normalized.contains("nix")) {
            return OsFamily.LINUX;
        }
        return OsFamily.OTHER;
    }

    private record SynthOutcome(
            WindowsPersistentTtsWorker.Status status,
            byte[] wavBytes,
            String detailMessage
    ) {
        private static SynthOutcome succeeded(byte[] wavBytes) {
            return new SynthOutcome(WindowsPersistentTtsWorker.Status.SUCCEEDED, wavBytes, "");
        }
    }

    private enum OsFamily {
        WINDOWS,
        MACOS,
        LINUX,
        OTHER
    }
}
