package com.senkoje.infrastructure.tts;

import com.senkoje.domain.model.TargetLanguage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Worker nền tái sử dụng một tiến trình PowerShell duy nhất kèm SpeechSynthesizer trên Windows
 * nhằm cắt giảm độ trễ khởi động lạnh giữa các lượt phát âm TTS liên tiếp.
 * Giao thức dòng văn bản sử dụng mã hóa Base64 thuần ASCII để đảm bảo an toàn tuyệt đối cho tiếng Nhật,
 * dấu ngoặc kép, ký tự xuống dòng và miễn nhiễm với bảng mã cục bộ Windows.
 */
public class WindowsPersistentTtsWorker implements AutoCloseable {

    static final Duration DEFAULT_STARTUP_TIMEOUT = Duration.ofSeconds(8);
    static final Duration DEFAULT_SPEAK_TIMEOUT = Duration.ofSeconds(15);
    static final Duration DEFAULT_SHUTDOWN_GRACE_TIMEOUT = Duration.ofMillis(750);

    static final String READY_TOKEN = "READY";
    static final String OK_TOKEN = "OK";
    static final String WAV_PREFIX = "WAV";
    static final String ERR_PREFIX = "ERR";
    static final String SYNTH_COMMAND_PREFIX = "SYNTH ";
    static final String QUIT_COMMAND = "QUIT";
    static final String STOP_COMMAND = "STOP";
    static final String EMPTY_FIELD_TOKEN = "-";

    private static final int MAX_STDERR_CHARS = 4096;
    private static final int MAX_STRAY_STARTUP_LINES = 20;

    // Kịch bản PowerShell hằng số duy trì vòng lặp đọc lệnh ASCII Base64 qua stdin và phản hồi qua stdout
    static final String WINDOWS_WORKER_SCRIPT =
            "$utf8NoBom = New-Object System.Text.UTF8Encoding($false); "
                    + "[Console]::InputEncoding = $utf8NoBom; "
                    + "[Console]::OutputEncoding = $utf8NoBom; "
                    + "Add-Type -AssemblyName System.Speech; "
                    + "$script:s = $null; "
                    + "$script:defaultVoice = ''; "
                    + "$script:currentVoice = ''; "
                    + "$script:installedVoices = @(); "
                    + "function Select-SenkoVoice($voice, $lang) { "
                    + "$targetVoice = ''; "
                    + "if (-not [string]::IsNullOrWhiteSpace($voice)) { "
                    + "$targetVoice = $voice; "
                    + "} elseif (-not [string]::IsNullOrWhiteSpace($lang)) { "
                    + "$match = $script:installedVoices | Where-Object { $_.VoiceInfo.Culture.Name -like ($lang + '*') } | Select-Object -First 1; "
                    + "if ($null -ne $match) { $targetVoice = $match.VoiceInfo.Name } "
                    + "} "
                    + "if ([string]::IsNullOrWhiteSpace($targetVoice)) { $targetVoice = $script:defaultVoice } "
                    + "if (-not [string]::IsNullOrWhiteSpace($targetVoice) -and $targetVoice -ne $script:currentVoice) { "
                    + "try { "
                    + "$script:s.SelectVoice($targetVoice); "
                    + "$script:currentVoice = $targetVoice; "
                    + "} catch { "
                    + "$fallback = $script:defaultVoice; "
                    + "if (-not [string]::IsNullOrWhiteSpace($lang)) { "
                    + "$match = $script:installedVoices | Where-Object { $_.VoiceInfo.Culture.Name -like ($lang + '*') } | Select-Object -First 1; "
                    + "if ($null -ne $match) { $fallback = $match.VoiceInfo.Name } "
                    + "} "
                    + "if (-not [string]::IsNullOrWhiteSpace($fallback) -and $fallback -ne $script:currentVoice) { "
                    + "try { $script:s.SelectVoice($fallback); $script:currentVoice = $fallback } catch { } "
                    + "} "
                    + "} "
                    + "} "
                    + "}; "
                    + "try { "
                    + "$script:s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                    + "$script:defaultVoice = if ($null -ne $script:s.Voice) { $script:s.Voice.Name } else { '' }; "
                    + "$script:currentVoice = $script:defaultVoice; "
                    + "$script:installedVoices = @($script:s.GetInstalledVoices()); "
                    + "[Console]::Out.WriteLine('READY'); "
                    + "[Console]::Out.Flush(); "
                    + "while ($null -ne ($line = [Console]::In.ReadLine())) { "
                    + "$trimmed = $line.Trim(); "
                    + "if ($trimmed.Length -eq 0) { continue } "
                    + "if ($trimmed -eq 'QUIT') { break } "
                    + "if ($trimmed -eq 'STOP') { "
                    + "$script:s.SpeakAsyncCancelAll(); "
                    + "[Console]::Out.WriteLine('OK'); "
                    + "[Console]::Out.Flush(); "
                    + "continue "
                    + "} "
                    + "if ($trimmed -eq 'PING') { "
                    + "[Console]::Out.WriteLine('PONG'); "
                    + "[Console]::Out.Flush(); "
                    + "continue "
                    + "} "
                    + "if ($trimmed.StartsWith('SYNTH ')) { "
                    + "$parts = $trimmed.Split([char[]]@(' '), 6); "
                    + "if ($parts.Length -lt 6) { "
                    + "[Console]::Out.WriteLine('ERR ' + [Convert]::ToBase64String($utf8NoBom.GetBytes('Invalid SYNTH frame'))); "
                    + "[Console]::Out.Flush(); "
                    + "continue "
                    + "} "
                    + "$ms = $null; "
                    + "try { "
                    + "$rate = 0; "
                    + "[int]::TryParse($parts[1], [ref]$rate) | Out-Null; "
                    + "$script:s.Rate = [Math]::Max(-10, [Math]::Min(10, $rate)); "
                    + "$lang = if ($parts[2] -eq '-') { '' } else { $parts[2] }; "
                    + "$voice = if ($parts[3] -eq '-') { '' } else { $utf8NoBom.GetString([Convert]::FromBase64String($parts[3])) }; "
                    + "$ssml = $utf8NoBom.GetString([Convert]::FromBase64String($parts[4])); "
                    + "$plainText = $utf8NoBom.GetString([Convert]::FromBase64String($parts[5])); "
                    + "Select-SenkoVoice $voice $lang; "
                    + "$ms = New-Object System.IO.MemoryStream; "
                    + "$wavBytes = $null; "
                    + "try { "
                    + "$script:s.SetOutputToWaveStream($ms); "
                    + "$script:s.SpeakSsml($ssml); "
                    + "$script:s.SetOutputToNull(); "
                    + "$wavBytes = $ms.ToArray(); "
                    + "} catch { "
                    + "$script:s.SetOutputToNull(); "
                    + "$ms.Dispose(); "
                    + "$ms = New-Object System.IO.MemoryStream; "
                    + "$script:s.SetOutputToWaveStream($ms); "
                    + "$script:s.Speak($plainText); "
                    + "$script:s.SetOutputToNull(); "
                    + "$wavBytes = $ms.ToArray(); "
                    + "} "
                    + "[Console]::Out.WriteLine('WAV ' + [Convert]::ToBase64String($wavBytes)); "
                    + "[Console]::Out.Flush(); "
                    + "} catch { "
                    + "$errMsg = if ($null -ne $_.Exception) { $_.Exception.Message } else { 'Speech synthesis failed' }; "
                    + "[Console]::Out.WriteLine('ERR ' + [Convert]::ToBase64String($utf8NoBom.GetBytes($errMsg))); "
                    + "[Console]::Out.Flush(); "
                    + "} finally { "
                    + "try { $script:s.SetOutputToNull() } catch { }; "
                    + "if ($null -ne $ms) { $ms.Dispose() } "
                    + "} "
                    + "continue "
                    + "} "
                    + "if ($trimmed.StartsWith('SPEAK ')) { "
                    + "$parts = $trimmed.Split([char[]]@(' '), 5); "
                    + "if ($parts.Length -lt 5) { "
                    + "[Console]::Out.WriteLine('ERR ' + [Convert]::ToBase64String($utf8NoBom.GetBytes('Invalid SPEAK frame'))); "
                    + "[Console]::Out.Flush(); "
                    + "continue "
                    + "} "
                    + "try { "
                    + "$rate = 0; "
                    + "[int]::TryParse($parts[1], [ref]$rate) | Out-Null; "
                    + "$script:s.Rate = [Math]::Max(-10, [Math]::Min(10, $rate)); "
                    + "$lang = if ($parts[2] -eq '-') { '' } else { $parts[2] }; "
                    + "$voice = if ($parts[3] -eq '-') { '' } else { $utf8NoBom.GetString([Convert]::FromBase64String($parts[3])) }; "
                    + "$text = $utf8NoBom.GetString([Convert]::FromBase64String($parts[4])); "
                    + "Select-SenkoVoice $voice $lang; "
                    + "$script:s.SetOutputToDefaultAudioDevice(); "
                    + "$script:s.Speak($text); "
                    + "[Console]::Out.WriteLine('OK'); "
                    + "[Console]::Out.Flush(); "
                    + "} catch { "
                    + "$errMsg = if ($null -ne $_.Exception) { $_.Exception.Message } else { 'Speech synthesis failed' }; "
                    + "[Console]::Out.WriteLine('ERR ' + [Convert]::ToBase64String($utf8NoBom.GetBytes($errMsg))); "
                    + "[Console]::Out.Flush(); "
                    + "} "
                    + "} "
                    + "} "
                    + "} finally { "
                    + "if ($null -ne $script:s) { $script:s.Dispose() } "
                    + "}";

    private static final List<String> WORKER_COMMAND = List.of(
            "powershell",
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            WINDOWS_WORKER_SCRIPT
    );

    private final WorkerTransportFactory transportFactory;
    private final Duration startupTimeout;
    private final Duration speakTimeout;
    private final Duration shutdownGraceTimeout;
    private final Object speakLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicReference<ActiveOperation> activeOperation = new AtomicReference<>();

    // Phiên tiến trình hiện tại chỉ được đọc/ghi đồng bộ dưới speakLock
    private WorkerSession currentSession;

    /**
     * Khởi tạo worker nền Windows mặc định dùng ProcessBuilder để tạo tiến trình PowerShell khi cần.
     */
    public WindowsPersistentTtsWorker() {
        this(
                ProcessWorkerTransport::start,
                DEFAULT_STARTUP_TIMEOUT,
                DEFAULT_SPEAK_TIMEOUT,
                DEFAULT_SHUTDOWN_GRACE_TIMEOUT
        );
    }

    /**
     * Khởi tạo worker với nhà máy truyền tải và thời gian chờ tùy chỉnh phục vụ kiểm thử đa nền tảng.
     *
     * @param transportFactory nhà máy tạo phiên truyền tải nền
     * @param startupTimeout thời gian chờ tối đa cho tín hiệu READY khi khởi động worker
     * @param speakTimeout thời gian chờ mặc định cho mỗi lượt phát âm
     * @param shutdownGraceTimeout thời gian chờ thoát êm sau khi gửi QUIT trước khi ép dừng
     */
    WindowsPersistentTtsWorker(
            WorkerTransportFactory transportFactory,
            Duration startupTimeout,
            Duration speakTimeout,
            Duration shutdownGraceTimeout
    ) {
        this.transportFactory = Objects.requireNonNull(transportFactory, "transportFactory must not be null");
        this.startupTimeout = normalizePositiveDuration(startupTimeout, DEFAULT_STARTUP_TIMEOUT);
        this.speakTimeout = normalizePositiveDuration(speakTimeout, DEFAULT_SPEAK_TIMEOUT);
        this.shutdownGraceTimeout = normalizePositiveDuration(shutdownGraceTimeout, DEFAULT_SHUTDOWN_GRACE_TIMEOUT);
    }

    /**
     * Khởi động sẵn tiến trình PowerShell nền và chờ tín hiệu READY nếu chưa có phiên đang sống.
     * Thao tác này không bị hủy bởi stop() thông thường mà chỉ bị ngắt khi đóng worker (close()).
     *
     * @return true nếu worker nền đã sẵn sàng nhận lệnh
     */
    public boolean warmUp() {
        if (closed.get()) {
            return false;
        }
        synchronized (speakLock) {
            if (closed.get()) {
                return false;
            }
            if (currentSession != null && currentSession.isUsable()) {
                return true;
            }
            if (currentSession != null) {
                discardSession(currentSession);
                currentSession = null;
            }
            ActiveOperation operation = new ActiveOperation(false);
            activeOperation.set(operation);
            try {
                StartSessionResult started = startNewSession(operation);
                if (started.cancelled() || operation.isCancelled() || closed.get()) {
                    if (started.session() != null) {
                        discardSession(started.session());
                    }
                    return false;
                }
                if (!started.succeeded()) {
                    return false;
                }
                currentSession = started.session();
                return true;
            } finally {
                activeOperation.compareAndSet(operation, null);
                if ((operation.isCancelled() || closed.get()) && currentSession != null) {
                    discardSession(currentSession);
                    currentSession = null;
                }
            }
        }
    }

    /**
     * Tổng hợp yêu cầu TTS thành dữ liệu WAV trong bộ nhớ bằng SSML kèm nhịp ngắt dấu câu
     * (tự động dự phòng về văn bản thuần trong PowerShell nếu SpeakSsml gặp lỗi).
     * Lệnh tổng hợp không bị hủy bởi stop() để không làm chết worker nền ấm khi người dùng dừng phát âm.
     *
     * @param request yêu cầu phát âm cần tổng hợp thành WAV
     * @param timeoutOverride thời gian chờ tối đa (null hoặc không dương sẽ dùng mặc định)
     * @return kết quả tổng hợp kèm mảng byte WAV nếu thành công
     */
    public WorkerSynthResult synthesizeWav(TtsPlaybackRequest request, Duration timeoutOverride) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.text().isBlank()) {
            return new WorkerSynthResult(Status.SYNTHESIS_ERROR, null, "Text must not be blank");
        }
        if (closed.get()) {
            return new WorkerSynthResult(Status.CLOSED, null, "Worker is closed");
        }

        Duration effectiveTimeout = normalizePositiveDuration(timeoutOverride, speakTimeout);
        int sapiRate = toSapiRate(request.speechRate(), request.language());
        String langCode = request.language() == TargetLanguage.JA ? "ja" : "en";
        String ssml = TtsSsmlBuilder.buildSsml(request.text(), request.language());
        String synthCommand = buildSynthCommand(sapiRate, langCode, request.preferredVoice(), ssml, request.text());

        synchronized (speakLock) {
            if (closed.get()) {
                return new WorkerSynthResult(Status.CLOSED, null, "Worker is closed");
            }

            ActiveOperation operation = new ActiveOperation(false);
            activeOperation.set(operation);
            try {
                for (int attempt = 0; attempt < 2; attempt++) {
                    if (operation.isCancelled() || closed.get()) {
                        return cancelledOrClosedSynthResult();
                    }

                    if (currentSession != null && !currentSession.isUsable()) {
                        discardSession(currentSession);
                        currentSession = null;
                    }

                    if (currentSession == null) {
                        StartSessionResult started = startNewSession(operation);
                        if (started.cancelled() || operation.isCancelled() || closed.get()) {
                            if (started.session() != null) {
                                discardSession(started.session());
                            }
                            return cancelledOrClosedSynthResult();
                        }
                        if (!started.succeeded()) {
                            return new WorkerSynthResult(Status.WORKER_UNAVAILABLE, null, started.errorMessage());
                        }
                        currentSession = started.session();
                    }

                    WorkerSession session = currentSession;
                    operation.bindSession(session);
                    if (operation.isCancelled() || closed.get()) {
                        discardSession(session);
                        currentSession = null;
                        return cancelledOrClosedSynthResult();
                    }

                    try {
                        session.sendLine(synthCommand);
                    } catch (IOException writeException) {
                        String detail = buildFailureDetail(writeException.getMessage(), session.recentStderr());
                        discardSession(session);
                        currentSession = null;
                        if (operation.isCancelled() || closed.get()) {
                            return cancelledOrClosedSynthResult();
                        }
                        if (attempt == 0) {
                            continue;
                        }
                        return new WorkerSynthResult(Status.WORKER_UNAVAILABLE, null, detail);
                    }

                    ResponseOutcome response = session.awaitSynthResponse(effectiveTimeout, operation);
                    if (operation.isCancelled() || closed.get() || response.type() == ResponseType.ABORTED) {
                        discardSession(session);
                        currentSession = null;
                        return cancelledOrClosedSynthResult();
                    }

                    switch (response.type()) {
                        case OK -> {
                            byte[] wavBytes = response.wavBytes();
                            if (wavBytes == null || wavBytes.length == 0) {
                                return new WorkerSynthResult(
                                        Status.SYNTHESIS_ERROR, null, "Windows TTS worker returned empty WAV data");
                            }
                            return new WorkerSynthResult(Status.SUCCEEDED, wavBytes, "");
                        }
                        case ERROR -> {
                            if (!session.isUsable()) {
                                discardSession(session);
                                currentSession = null;
                            }
                            return new WorkerSynthResult(Status.SYNTHESIS_ERROR, null, response.message());
                        }
                        case TIMED_OUT -> {
                            String detail = buildFailureDetail("Windows TTS worker timed out", session.recentStderr());
                            discardSession(session);
                            currentSession = null;
                            return new WorkerSynthResult(Status.TIMED_OUT, null, detail);
                        }
                        case CRASHED -> {
                            String detail = buildFailureDetail(response.message(), session.recentStderr());
                            discardSession(session);
                            currentSession = null;
                            if (attempt == 0) {
                                continue;
                            }
                            return new WorkerSynthResult(Status.WORKER_UNAVAILABLE, null, detail);
                        }
                        case ABORTED -> {
                            discardSession(session);
                            currentSession = null;
                            return cancelledOrClosedSynthResult();
                        }
                    }
                }
                return new WorkerSynthResult(Status.WORKER_UNAVAILABLE, null, "Windows TTS worker recovery exhausted");
            } finally {
                activeOperation.compareAndSet(operation, null);
                if ((operation.isCancelled() || closed.get()) && currentSession != null) {
                    discardSession(currentSession);
                    currentSession = null;
                }
            }
        }
    }

    /**
     * Phát âm một yêu cầu TTS trên worker nền Windows sử dụng thời gian chờ mặc định.
     *
     * @param request yêu cầu phát âm
     * @return kết quả thực thi có phân loại rõ thành công, hủy, hết giờ hoặc lỗi khởi chạy worker
     */
    public WorkerSpeakResult speak(TtsPlaybackRequest request) {
        return speak(request, speakTimeout);
    }

    /**
     * Phát âm một yêu cầu TTS trên worker nền Windows với thời gian chờ tùy chọn.
     * Tự động tái sử dụng tiến trình đang sống và tự khôi phục một lần nếu tiến trình nền sập bất ngờ.
     *
     * @param request yêu cầu phát âm
     * @param timeoutOverride thời gian chờ tối đa cho lượt phát âm này (nếu null hoặc không dương sẽ dùng mặc định)
     * @return kết quả thực thi có cấu trúc
     */
    public WorkerSpeakResult speak(TtsPlaybackRequest request, Duration timeoutOverride) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.text().isBlank()) {
            return new WorkerSpeakResult(Status.SYNTHESIS_ERROR, "Text must not be blank");
        }
        if (closed.get()) {
            return new WorkerSpeakResult(Status.CLOSED, "Worker is closed");
        }

        Duration effectiveTimeout = normalizePositiveDuration(timeoutOverride, speakTimeout);
        int sapiRate = toSapiRate(request.speechRate(), request.language());
        String langCode = request.language() == TargetLanguage.JA ? "ja" : "en";
        String speakCommand = buildSpeakCommand(sapiRate, langCode, request.preferredVoice(), request.text());

        synchronized (speakLock) {
            if (closed.get()) {
                return new WorkerSpeakResult(Status.CLOSED, "Worker is closed");
            }

            ActiveOperation operation = new ActiveOperation(true);
            activeOperation.set(operation);
            try {
                for (int attempt = 0; attempt < 2; attempt++) {
                    if (operation.isCancelled() || closed.get()) {
                        return cancelledOrClosedResult();
                    }

                    if (currentSession != null && !currentSession.isUsable()) {
                        // Dọn dẹp phiên cũ đã thoát trong lúc nhàn rỗi trước khi tạo mới
                        discardSession(currentSession);
                        currentSession = null;
                    }

                    if (currentSession == null) {
                        StartSessionResult started = startNewSession(operation);
                        if (started.cancelled() || operation.isCancelled() || closed.get()) {
                            if (started.session() != null) {
                                discardSession(started.session());
                            }
                            return cancelledOrClosedResult();
                        }
                        if (!started.succeeded()) {
                            return new WorkerSpeakResult(Status.WORKER_UNAVAILABLE, started.errorMessage());
                        }
                        currentSession = started.session();
                    }

                    WorkerSession session = currentSession;
                    operation.bindSession(session);
                    if (operation.isCancelled() || closed.get()) {
                        discardSession(session);
                        currentSession = null;
                        return cancelledOrClosedResult();
                    }

                    try {
                        session.sendLine(speakCommand);
                    } catch (IOException writeException) {
                        String detail = buildFailureDetail(writeException.getMessage(), session.recentStderr());
                        discardSession(session);
                        currentSession = null;
                        if (operation.isCancelled() || closed.get()) {
                            return cancelledOrClosedResult();
                        }
                        if (attempt == 0) {
                            // Tự động khởi động lại worker một lần khi đường ống ghi gặp lỗi đột ngột
                            continue;
                        }
                        return new WorkerSpeakResult(Status.WORKER_UNAVAILABLE, detail);
                    }

                    ResponseOutcome response = session.awaitSpeakResponse(effectiveTimeout, operation);
                    if (operation.isCancelled() || closed.get() || response.type() == ResponseType.ABORTED) {
                        discardSession(session);
                        currentSession = null;
                        return cancelledOrClosedResult();
                    }

                    switch (response.type()) {
                        case OK -> {
                            return new WorkerSpeakResult(Status.SUCCEEDED, "");
                        }
                        case ERROR -> {
                            // Lỗi tổng hợp được PowerShell bắt an toàn, vẫn giữ tiến trình nền nếu còn sống
                            if (!session.isUsable()) {
                                discardSession(session);
                                currentSession = null;
                            }
                            return new WorkerSpeakResult(Status.SYNTHESIS_ERROR, response.message());
                        }
                        case TIMED_OUT -> {
                            String detail = buildFailureDetail("Windows TTS worker timed out", session.recentStderr());
                            discardSession(session);
                            currentSession = null;
                            return new WorkerSpeakResult(Status.TIMED_OUT, detail);
                        }
                        case CRASHED -> {
                            String detail = buildFailureDetail(response.message(), session.recentStderr());
                            discardSession(session);
                            currentSession = null;
                            if (attempt == 0) {
                                // Khôi phục trong suốt một lần khi worker thoát bất ngờ giữa lượt phát âm
                                continue;
                            }
                            return new WorkerSpeakResult(Status.WORKER_UNAVAILABLE, detail);
                        }
                        case ABORTED -> {
                            discardSession(session);
                            currentSession = null;
                            return cancelledOrClosedResult();
                        }
                    }
                }
                return new WorkerSpeakResult(Status.WORKER_UNAVAILABLE, "Windows TTS worker recovery exhausted");
            } finally {
                activeOperation.compareAndSet(operation, null);
                if ((operation.isCancelled() || closed.get()) && currentSession != null) {
                    discardSession(currentSession);
                    currentSession = null;
                }
            }
        }
    }

    /**
     * Hủy ngay lượt phát âm trực tiếp (SPEAK) đang chạy nếu có mà không phá hủy worker đang nhàn rỗi
     * hoặc đang tổng hợp WAV nền (warmUp / synthesizeWav).
     */
    public void stop() {
        ActiveOperation active = activeOperation.get();
        if (active != null && active.isCancellableByStop() && activeOperation.compareAndSet(active, null)) {
            active.cancel();
        }
    }

    private void abortActiveOperationForClose() {
        ActiveOperation active = activeOperation.getAndSet(null);
        if (active != null) {
            active.cancel();
        }
    }

    /**
     * Làm mới worker nền bằng cách đóng êm phiên hiện tại (nếu đang tồn tại) mà không đóng vĩnh viễn worker.
     * Hữu ích khi người dùng làm mới danh sách giọng đọc sau khi cài thêm giọng Windows mới.
     */
    public void reset() {
        if (closed.get()) {
            return;
        }
        stop();
        WorkerSession sessionToShutdown;
        synchronized (speakLock) {
            if (closed.get()) {
                return;
            }
            sessionToShutdown = currentSession;
            currentSession = null;
        }
        if (sessionToShutdown != null) {
            shutdownSessionGracefully(sessionToShutdown);
        }
    }

    /**
     * Đóng vĩnh viễn worker nền một cách xác định và lũy đẳng:
     * hủy mọi tác vụ đang chạy (kể cả warmUp/synthesizeWav), gửi QUIT để thoát êm, chờ ngắn rồi ép dừng.
     */
    @Override
    public void close() {
        closed.set(true);
        abortActiveOperationForClose();
        WorkerSession sessionToClose;
        synchronized (speakLock) {
            sessionToClose = currentSession;
            currentSession = null;
        }
        if (sessionToClose != null) {
            shutdownSessionGracefully(sessionToClose);
        }
    }

    /**
     * Kiểm tra worker hiện có đang giữ một phiên tiến trình sống hay không (dùng trong kiểm thử).
     *
     * @return true nếu có phiên tiến trình nền đang sống
     */
    boolean hasLiveSession() {
        synchronized (speakLock) {
            return currentSession != null && currentSession.isUsable();
        }
    }

    /**
     * Kiểm tra worker đã được đóng vĩnh viễn hay chưa.
     *
     * @return true nếu close() đã được gọi
     */
    boolean isClosed() {
        return closed.get();
    }

    /**
     * Chuyển đổi tốc độ đọc chuẩn hóa [0.5, 2.0] sang thang tốc độ SAPI5 [-10, 10] theo đường cong logarit 3^(Rate/10),
     * giữ mặc định tiếng Anh (không dịch nhịp).
     *
     * @param speechRate tốc độ đọc người dùng chọn
     * @return giá trị tốc độ nguyên nằm trong [-10, 10]
     */
    static int toSapiRate(double speechRate) {
        return toSapiRate(speechRate, TargetLanguage.EN);
    }

    /**
     * Chuyển đổi tốc độ đọc chuẩn hóa [0.5, 2.0] sang thang tốc độ SAPI5 [-10, 10] theo đường cong logarit 3^(Rate/10),
     * hiệu chỉnh riêng cho tiếng Nhật (-2 bậc) để nhịp đọc Haruka/Ayumi rõ ràng, tự nhiên hơn cho người học.
     *
     * @param speechRate tốc độ đọc người dùng chọn
     * @param language ngôn ngữ mục tiêu (JA hoặc EN)
     * @return giá trị tốc độ nguyên nằm trong [-10, 10]
     */
    static int toSapiRate(double speechRate, TargetLanguage language) {
        int offset = language == TargetLanguage.JA ? -2 : 0;
        if (!Double.isFinite(speechRate)) {
            return offset;
        }
        double clamped = Math.max(0.5, Math.min(2.0, speechRate));
        int baseStep = (int) Math.round(10.0 * Math.log(clamped) / Math.log(3.0));
        return Math.max(-10, Math.min(10, baseStep + offset));
    }

    /**
     * Xây dựng khung lệnh SYNTH 6 trường thuần ASCII gồm tốc độ SAPI, ngôn ngữ, giọng đọc, SSML và văn bản dự phòng.
     *
     * @param sapiRate tốc độ đọc SAPI trong khoảng [-10, 10]
     * @param languageCode mã ngôn ngữ đích ("ja", "en" hoặc rỗng)
     * @param preferredVoice tên giọng đọc ưu tiên (có thể null hoặc rỗng)
     * @param ssml tài liệu SSML 1.0 đã dựng sẵn
     * @param plainText văn bản thuần dự phòng khi SpeakSsml thất bại
     * @return dòng lệnh khung giao thức hoàn chỉnh (không chứa ký tự xuống dòng)
     */
    static String buildSynthCommand(
            int sapiRate,
            String languageCode,
            String preferredVoice,
            String ssml,
            String plainText
    ) {
        Objects.requireNonNull(ssml, "ssml must not be null");
        Objects.requireNonNull(plainText, "plainText must not be null");
        int clampedRate = Math.max(-10, Math.min(10, sapiRate));
        String safeLang = sanitizeAsciiToken(languageCode);
        String encodedVoice = (preferredVoice == null || preferredVoice.isBlank())
                ? EMPTY_FIELD_TOKEN
                : encodeBase64Utf8(preferredVoice.trim());
        String encodedSsml = encodeBase64Utf8(ssml);
        String encodedPlain = encodeBase64Utf8(plainText);
        return SYNTH_COMMAND_PREFIX + clampedRate + " " + safeLang + " " + encodedVoice
                + " " + encodedSsml + " " + encodedPlain;
    }

    /**
     * Xây dựng khung lệnh SPEAK một dòng thuần ASCII bằng cách mã hóa Base64 UTF-8 cho giọng đọc và văn bản.
     *
     * @param sapiRate tốc độ đọc SAPI trong khoảng [-10, 10]
     * @param languageCode mã ngôn ngữ đích ("ja", "en" hoặc rỗng)
     * @param preferredVoice tên giọng đọc ưu tiên (có thể null hoặc rỗng)
     * @param text nội dung văn bản cần phát âm
     * @return dòng lệnh khung giao thức hoàn chỉnh (không chứa ký tự xuống dòng)
     */
    static String buildSpeakCommand(int sapiRate, String languageCode, String preferredVoice, String text) {
        Objects.requireNonNull(text, "text must not be null");
        int clampedRate = Math.max(-10, Math.min(10, sapiRate));
        String safeLang = sanitizeAsciiToken(languageCode);
        String encodedVoice = (preferredVoice == null || preferredVoice.isBlank())
                ? EMPTY_FIELD_TOKEN
                : encodeBase64Utf8(preferredVoice.trim());
        String encodedText = encodeBase64Utf8(text);
        return "SPEAK " + clampedRate + " " + safeLang + " " + encodedVoice + " " + encodedText;
    }

    static String encodeBase64Utf8(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static String decodeBase64Utf8(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return "";
        }
        try {
            return new String(Base64.getDecoder().decode(encoded.trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            // Trả nguyên văn chuỗi thô nếu phía worker trả về thông báo lỗi không mã hóa Base64
            return encoded.trim();
        }
    }

    private static String sanitizeAsciiToken(String value) {
        if (value == null || value.isBlank()) {
            return EMPTY_FIELD_TOKEN;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_') {
                builder.append(ch);
            }
        }
        return builder.isEmpty() ? EMPTY_FIELD_TOKEN : builder.toString();
    }

    private StartSessionResult startNewSession(ActiveOperation operation) {
        WorkerTransport transport;
        try {
            transport = transportFactory.start(WORKER_COMMAND);
        } catch (IOException exception) {
            return StartSessionResult.failed(
                    exception.getMessage() == null ? "Failed to launch Windows TTS worker" : exception.getMessage());
        }

        WorkerSession session = new WorkerSession(transport);
        operation.bindSession(session);
        if (operation.isCancelled() || closed.get()) {
            discardSession(session);
            return StartSessionResult.cancelledResult();
        }

        ResponseOutcome ready = session.awaitReady(startupTimeout, operation);
        if (operation.isCancelled() || closed.get() || ready.type() == ResponseType.ABORTED) {
            discardSession(session);
            return StartSessionResult.cancelledResult();
        }
        if (ready.type() != ResponseType.OK) {
            String detail = buildFailureDetail(ready.message(), session.recentStderr());
            discardSession(session);
            return StartSessionResult.failed(detail);
        }
        return StartSessionResult.ready(session);
    }

    private WorkerSpeakResult cancelledOrClosedResult() {
        if (closed.get()) {
            return new WorkerSpeakResult(Status.CLOSED, "Worker is closed");
        }
        return new WorkerSpeakResult(Status.CANCELLED, "");
    }

    private WorkerSynthResult cancelledOrClosedSynthResult() {
        if (closed.get()) {
            return new WorkerSynthResult(Status.CLOSED, null, "Worker is closed");
        }
        return new WorkerSynthResult(Status.CANCELLED, null, "");
    }

    private void shutdownSessionGracefully(WorkerSession session) {
        try {
            if (session.isAlive()) {
                try {
                    session.sendLine(QUIT_COMMAND);
                } catch (IOException ignored) {
                    // Nếu đường ống stdin đã đóng thì chuyển thẳng sang kiểm tra thoát và ép dừng
                }
                session.closeStdinQuietly();
                boolean exited = false;
                try {
                    exited = session.waitForExit(shutdownGraceTimeout);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                if (!exited && session.isAlive()) {
                    session.forceAbort();
                }
            }
        } finally {
            session.closeResourcesQuietly();
        }
    }

    private void discardSession(WorkerSession session) {
        if (session == null) {
            return;
        }
        session.forceAbort();
        session.closeResourcesQuietly();
    }

    private static Duration normalizePositiveDuration(Duration candidate, Duration fallback) {
        if (candidate == null || candidate.isNegative() || candidate.isZero()) {
            return fallback;
        }
        return candidate;
    }

    private static String buildFailureDetail(String primary, String stderr) {
        String cleanPrimary = primary == null ? "" : primary.trim();
        String cleanStderr = stderr == null ? "" : stderr.trim();
        if (cleanPrimary.isEmpty()) {
            return cleanStderr;
        }
        if (cleanStderr.isEmpty()) {
            return cleanPrimary;
        }
        return cleanPrimary + " (" + cleanStderr + ")";
    }

    private static String stripLeadingBom(String line) {
        if (line != null && !line.isEmpty() && line.charAt(0) == '\uFEFF') {
            return line.substring(1);
        }
        return line;
    }

    /**
     * Phân loại trạng thái kết quả phát âm của worker nền Windows.
     */
    public enum Status {
        SUCCEEDED,
        CANCELLED,
        TIMED_OUT,
        SYNTHESIS_ERROR,
        WORKER_UNAVAILABLE,
        CLOSED
    }

    /**
     * Kết quả có cấu trúc trả về từ WindowsPersistentTtsWorker.
     *
     * @param status trạng thái thực thi của worker
     * @param detailMessage thông tin chẩn đoán bổ sung nếu có lỗi
     */
    public record WorkerSpeakResult(Status status, String detailMessage) {

        public WorkerSpeakResult {
            Objects.requireNonNull(status, "status must not be null");
            detailMessage = detailMessage == null ? "" : detailMessage;
        }

        public boolean isSuccess() {
            return status == Status.SUCCEEDED;
        }

        public boolean isCancelled() {
            return status == Status.CANCELLED || status == Status.CLOSED;
        }

        public boolean shouldFallbackToOneShot() {
            return status == Status.WORKER_UNAVAILABLE;
        }
    }

    /**
     * Kết quả có cấu trúc trả về từ WindowsPersistentTtsWorker cho lệnh tổng hợp WAV nền (SYNTH).
     *
     * @param status trạng thái thực thi của worker
     * @param wavBytes mảng byte WAV đã tổng hợp (null khi không thành công)
     * @param detailMessage thông tin chẩn đoán bổ sung nếu có lỗi
     */
    public record WorkerSynthResult(Status status, byte[] wavBytes, String detailMessage) {

        public WorkerSynthResult {
            Objects.requireNonNull(status, "status must not be null");
            detailMessage = detailMessage == null ? "" : detailMessage;
        }

        public boolean isSuccess() {
            return status == Status.SUCCEEDED;
        }

        public boolean isCancelled() {
            return status == Status.CANCELLED || status == Status.CLOSED;
        }

        public boolean shouldFallbackToOneShot() {
            return status == Status.WORKER_UNAVAILABLE;
        }
    }

    /**
     * Lớp truyền tải đầu vào/đầu ra cho tiến trình worker nền, cho phép tiêm bản giả đa nền tảng khi kiểm thử.
     */
    interface WorkerTransport {

        OutputStream stdin();

        InputStream stdout();

        InputStream stderr();

        boolean isAlive();

        boolean waitForExit(Duration timeout) throws InterruptedException;

        void destroyForcibly();
    }

    /**
     * Nhà máy khởi tạo một phiên truyền tải tiến trình mới cho worker.
     */
    @FunctionalInterface
    interface WorkerTransportFactory {
        WorkerTransport start(List<String> command) throws IOException;
    }

    private enum LineEventType {
        LINE,
        EOF,
        ABORTED
    }

    private record LineEvent(LineEventType type, String payload) {
        private static LineEvent line(String text) {
            return new LineEvent(LineEventType.LINE, text);
        }

        private static LineEvent eof(String reason) {
            return new LineEvent(LineEventType.EOF, reason == null ? "" : reason);
        }

        private static LineEvent aborted() {
            return new LineEvent(LineEventType.ABORTED, "");
        }
    }

    private enum ResponseType {
        OK,
        ERROR,
        TIMED_OUT,
        CRASHED,
        ABORTED
    }

    private record ResponseOutcome(ResponseType type, String message, byte[] wavBytes) {
        private ResponseOutcome(ResponseType type, String message) {
            this(type, message, null);
        }
    }

    private record StartSessionResult(boolean succeeded, boolean cancelled, WorkerSession session, String errorMessage) {
        private static StartSessionResult ready(WorkerSession session) {
            return new StartSessionResult(true, false, session, "");
        }

        private static StartSessionResult cancelledResult() {
            return new StartSessionResult(false, true, null, "");
        }

        private static StartSessionResult failed(String errorMessage) {
            return new StartSessionResult(false, false, null, errorMessage == null ? "" : errorMessage);
        }
    }

    private static final class ActiveOperation {
        private final boolean cancellableByStop;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<WorkerSession> sessionRef = new AtomicReference<>();

        private ActiveOperation(boolean cancellableByStop) {
            this.cancellableByStop = cancellableByStop;
        }

        boolean isCancellableByStop() {
            return cancellableByStop;
        }

        void bindSession(WorkerSession session) {
            sessionRef.set(session);
            if (cancelled.get() && session != null) {
                // Đảm bảo ngắt ngay cả khi stop() hoặc close() vừa gọi trong tích tắc trước khi gán phiên
                session.forceAbort();
            }
        }

        void cancel() {
            cancelled.set(true);
            WorkerSession session = sessionRef.get();
            if (session != null) {
                session.forceAbort();
            }
        }

        boolean isCancelled() {
            return cancelled.get();
        }
    }

    private static final class WorkerSession {
        private final WorkerTransport transport;
        private final BufferedWriter stdinWriter;
        private final BlockingQueue<LineEvent> stdoutQueue = new LinkedBlockingQueue<>();
        private final AtomicBoolean aborted = new AtomicBoolean(false);
        private final AtomicBoolean stdoutEnded = new AtomicBoolean(false);
        private final Object stderrLock = new Object();
        private final StringBuilder stderrBuffer = new StringBuilder();

        private WorkerSession(WorkerTransport transport) {
            this.transport = Objects.requireNonNull(transport, "transport must not be null");
            this.stdinWriter = new BufferedWriter(
                    new OutputStreamWriter(transport.stdin(), StandardCharsets.UTF_8));
            startStdoutReader();
            startStderrDrainer();
        }

        private void startStdoutReader() {
            Thread.ofVirtual().name("senkoje-tts-worker-stdout").start(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(transport.stdout(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        stdoutQueue.offer(LineEvent.line(line));
                    }
                    stdoutEnded.set(true);
                    stdoutQueue.offer(LineEvent.eof("Windows TTS worker closed stdout unexpectedly"));
                } catch (IOException exception) {
                    stdoutEnded.set(true);
                    stdoutQueue.offer(LineEvent.eof(
                            exception.getMessage() == null ? "Windows TTS worker stdout error" : exception.getMessage()));
                }
            });
        }

        private void startStderrDrainer() {
            Thread.ofVirtual().name("senkoje-tts-worker-stderr").start(() -> {
                byte[] buffer = new byte[1024];
                try (InputStream stderr = transport.stderr()) {
                    int bytesRead;
                    while ((bytesRead = stderr.read(buffer)) != -1) {
                        appendStderr(new String(buffer, 0, bytesRead, StandardCharsets.UTF_8));
                    }
                } catch (IOException ignored) {
                    // Đóng luồng stderr khi tiến trình dừng là hành vi bình thường
                }
            });
        }

        private void appendStderr(String chunk) {
            if (chunk == null || chunk.isEmpty()) {
                return;
            }
            synchronized (stderrLock) {
                stderrBuffer.append(chunk);
                if (stderrBuffer.length() > MAX_STDERR_CHARS) {
                    stderrBuffer.delete(0, stderrBuffer.length() - MAX_STDERR_CHARS);
                }
            }
        }

        String recentStderr() {
            synchronized (stderrLock) {
                return stderrBuffer.toString().trim();
            }
        }

        boolean isAlive() {
            return transport.isAlive();
        }

        boolean isUsable() {
            return !aborted.get() && !stdoutEnded.get() && transport.isAlive();
        }

        void sendLine(String line) throws IOException {
            stdinWriter.write(line);
            stdinWriter.newLine();
            stdinWriter.flush();
        }

        ResponseOutcome awaitReady(Duration timeout, ActiveOperation operation) {
            long deadlineNanos = System.nanoTime() + timeout.toNanos();
            int strayLines = 0;
            while (true) {
                if (operation.isCancelled() || aborted.get()) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker startup timed out");
                }
                LineEvent event = pollLine(remainingNanos);
                if (event == null) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker startup timed out");
                }
                if (event.type() == LineEventType.ABORTED) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                if (event.type() == LineEventType.EOF) {
                    return new ResponseOutcome(
                            ResponseType.CRASHED,
                            event.payload().isEmpty() ? "Windows TTS worker exited before READY" : event.payload());
                }
                String cleaned = stripLeadingBom(event.payload()).trim();
                if (cleaned.isEmpty()) {
                    continue;
                }
                if (READY_TOKEN.equals(cleaned)) {
                    return new ResponseOutcome(ResponseType.OK, "");
                }
                strayLines++;
                if (strayLines > MAX_STRAY_STARTUP_LINES) {
                    return new ResponseOutcome(
                            ResponseType.CRASHED, "Unexpected startup output from Windows TTS worker: " + cleaned);
                }
            }
        }

        ResponseOutcome awaitSpeakResponse(Duration timeout, ActiveOperation operation) {
            long deadlineNanos = System.nanoTime() + timeout.toNanos();
            while (true) {
                if (operation.isCancelled() || aborted.get()) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker timed out");
                }
                LineEvent event = pollLine(remainingNanos);
                if (event == null) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker timed out");
                }
                if (event.type() == LineEventType.ABORTED) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                if (event.type() == LineEventType.EOF) {
                    return new ResponseOutcome(
                            ResponseType.CRASHED,
                            event.payload().isEmpty() ? "Windows TTS worker terminated unexpectedly" : event.payload());
                }
                String cleaned = stripLeadingBom(event.payload()).trim();
                if (cleaned.isEmpty()) {
                    continue;
                }
                if (OK_TOKEN.equals(cleaned)) {
                    return new ResponseOutcome(ResponseType.OK, "");
                }
                if (ERR_PREFIX.equals(cleaned)) {
                    return new ResponseOutcome(ResponseType.ERROR, "Speech synthesis failed");
                }
                if (cleaned.startsWith(ERR_PREFIX + " ")) {
                    String decoded = decodeBase64Utf8(cleaned.substring(ERR_PREFIX.length() + 1));
                    return new ResponseOutcome(
                            ResponseType.ERROR, decoded.isEmpty() ? "Speech synthesis failed" : decoded);
                }
                return new ResponseOutcome(
                        ResponseType.CRASHED, "Malformed response from Windows TTS worker: " + cleaned);
            }
        }

        ResponseOutcome awaitSynthResponse(Duration timeout, ActiveOperation operation) {
            long deadlineNanos = System.nanoTime() + timeout.toNanos();
            while (true) {
                if (operation.isCancelled() || aborted.get()) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker timed out");
                }
                LineEvent event = pollLine(remainingNanos);
                if (event == null) {
                    return new ResponseOutcome(ResponseType.TIMED_OUT, "Windows TTS worker timed out");
                }
                if (event.type() == LineEventType.ABORTED) {
                    return new ResponseOutcome(ResponseType.ABORTED, "");
                }
                if (event.type() == LineEventType.EOF) {
                    return new ResponseOutcome(
                            ResponseType.CRASHED,
                            event.payload().isEmpty() ? "Windows TTS worker terminated unexpectedly" : event.payload());
                }
                String cleaned = stripLeadingBom(event.payload()).trim();
                if (cleaned.isEmpty()) {
                    continue;
                }
                if (cleaned.startsWith(WAV_PREFIX + " ")) {
                    String payload = cleaned.substring(WAV_PREFIX.length() + 1).trim();
                    try {
                        byte[] wavBytes = Base64.getDecoder().decode(payload);
                        if (wavBytes.length == 0) {
                            return new ResponseOutcome(ResponseType.ERROR, "Empty WAV payload from Windows TTS worker");
                        }
                        return new ResponseOutcome(ResponseType.OK, "", wavBytes);
                    } catch (IllegalArgumentException invalidBase64) {
                        return new ResponseOutcome(ResponseType.ERROR, "Invalid WAV Base64 payload");
                    }
                }
                if (ERR_PREFIX.equals(cleaned)) {
                    return new ResponseOutcome(ResponseType.ERROR, "Speech synthesis failed");
                }
                if (cleaned.startsWith(ERR_PREFIX + " ")) {
                    String decoded = decodeBase64Utf8(cleaned.substring(ERR_PREFIX.length() + 1));
                    return new ResponseOutcome(
                            ResponseType.ERROR, decoded.isEmpty() ? "Speech synthesis failed" : decoded);
                }
                return new ResponseOutcome(
                        ResponseType.CRASHED, "Malformed SYNTH response from Windows TTS worker: " + cleaned);
            }
        }

        private LineEvent pollLine(long timeoutNanos) {
            try {
                return stdoutQueue.poll(timeoutNanos, TimeUnit.NANOSECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return LineEvent.aborted();
            }
        }

        boolean waitForExit(Duration timeout) throws InterruptedException {
            return transport.waitForExit(timeout);
        }

        void forceAbort() {
            if (aborted.compareAndSet(false, true)) {
                stdoutQueue.offer(LineEvent.aborted());
                try {
                    transport.destroyForcibly();
                } catch (RuntimeException ignored) {
                    // Đảm bảo lệnh hủy không bao giờ ném ngoại lệ ra luồng gọi
                }
                closeResourcesQuietly();
            }
        }

        void closeStdinQuietly() {
            try {
                stdinWriter.close();
            } catch (IOException ignored) {
                // Bỏ qua lỗi đóng đường ống khi tiến trình đã thoát
            }
        }

        void closeResourcesQuietly() {
            closeStdinQuietly();
            try {
                transport.stdout().close();
            } catch (IOException ignored) {
                // Bỏ qua lỗi đóng stdout
            }
            try {
                transport.stderr().close();
            } catch (IOException ignored) {
                // Bỏ qua lỗi đóng stderr
            }
        }
    }

    private static final class ProcessWorkerTransport implements WorkerTransport {
        private final Process process;

        private ProcessWorkerTransport(Process process) {
            this.process = process;
        }

        private static WorkerTransport start(List<String> command) throws IOException {
            ProcessBuilder builder = new ProcessBuilder(command);
            return new ProcessWorkerTransport(builder.start());
        }

        @Override
        public OutputStream stdin() {
            return process.getOutputStream();
        }

        @Override
        public InputStream stdout() {
            return process.getInputStream();
        }

        @Override
        public InputStream stderr() {
            return process.getErrorStream();
        }

        @Override
        public boolean isAlive() {
            return process.isAlive();
        }

        @Override
        public boolean waitForExit(Duration timeout) throws InterruptedException {
            long waitMillis = Math.max(1L, timeout.toMillis());
            return process.waitFor(waitMillis, TimeUnit.MILLISECONDS);
        }

        @Override
        public void destroyForcibly() {
            try {
                // Dừng toàn bộ tiến trình con trước để tránh sót powershell.exe hoặc tiến trình nhánh trên Windows
                process.descendants().forEach(ProcessHandle::destroyForcibly);
            } catch (RuntimeException ignored) {
                // Tiếp tục ép dừng tiến trình cha nếu không thể duyệt cây tiến trình con
            }
            if (process.isAlive()) {
                process.destroyForcibly();
                try {
                    process.waitFor(1, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
