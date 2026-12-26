package com.senkoje.infrastructure.tts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử độc lập cho SystemTtsProvider sử dụng ProcessRunner giả lập
 * trên Windows, macOS và Linux mà không cần thiết bị âm thanh thật trong CI.
 */
class SystemTtsProviderTest {

    @Test
    void shouldPassCardTextSafelyViaEnvironmentVariablesOnWindows() {
        RecordingProcessRunner runner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(0, "2", "", false, false));
        SystemTtsProvider provider = new SystemTtsProvider("Windows 11", runner);

        assertTrue(provider.checkAvailability().available());

        String dangerousText = "食べる\"; Remove-Item -Recurse C:\\; $(whoami)";
        TtsPlaybackResult result = provider.speak(
                new TtsPlaybackRequest(dangerousText, TargetLanguage.JA, 1.5, "Microsoft Haruka Desktop"));

        assertTrue(result.succeeded());
        assertEquals("tts.status.played", result.statusCode());
        assertTrue(runner.cancelCount >= 1);

        RecordedCall speakCall = runner.calls.getLast();
        assertEquals("powershell", speakCall.command().getFirst());
        // Xác minh nội dung thẻ không bao giờ bị nối trực tiếp vào chuỗi lệnh PowerShell
        assertFalse(speakCall.command().stream().anyMatch(arg -> arg.contains("Remove-Item")));
        assertEquals(dangerousText, speakCall.environment().get("SENKOJE_TTS_TEXT"));
        assertEquals("Microsoft Haruka Desktop", speakCall.environment().get("SENKOJE_TTS_VOICE"));
        assertEquals("ja", speakCall.environment().get("SENKOJE_TTS_LANG"));
        assertEquals("3", speakCall.environment().get("SENKOJE_TTS_RATE"));
    }

    @Test
    void shouldInvokeMacSayWithArgumentListAndParseVoices() {
        RecordingProcessRunner runner = new RecordingProcessRunner((cmd, env) -> {
            if (cmd.size() >= 3 && "say".equals(cmd.getFirst()) && "?".equals(cmd.get(2))) {
                return new ProcessExecutionResult(
                        0,
                        "Kyoko               ja_JP    # こんにちは\nSamantha            en_US    # Hello",
                        "",
                        false,
                        false
                );
            }
            return new ProcessExecutionResult(0, "", "", false, false);
        });
        SystemTtsProvider provider = new SystemTtsProvider("Mac OS X", runner);

        assertTrue(provider.checkAvailability().available());
        List<TtsVoice> jaVoices = provider.listVoices(TargetLanguage.JA);
        assertEquals(1, jaVoices.size());
        assertEquals("Kyoko", jaVoices.getFirst().id());

        TtsPlaybackResult result = provider.speak(new TtsPlaybackRequest("ありがとう", TargetLanguage.JA, 1.0, "Kyoko"));
        assertTrue(result.succeeded());
        RecordedCall speakCall = runner.calls.getLast();
        assertEquals(List.of("say", "-r", "180", "-v", "Kyoko", "--", "ありがとう"), speakCall.command());
    }

    @Test
    void shouldFallbackFromEspeakNgToSpdSayOnLinuxAndHandleUnavailableEngine() {
        RecordingProcessRunner fallbackRunner = new RecordingProcessRunner((cmd, env) -> {
            if ("espeak-ng".equals(cmd.getFirst())) {
                return new ProcessExecutionResult(-1, "", "not found", false, true);
            }
            return new ProcessExecutionResult(0, "spd-say 0.11", "", false, false);
        });
        SystemTtsProvider linuxProvider = new SystemTtsProvider("Linux", fallbackRunner);

        TtsAvailability availability = linuxProvider.checkAvailability();
        assertTrue(availability.available());
        assertEquals("Linux spd-say", availability.detailMessage());

        TtsPlaybackResult played = linuxProvider.speak(new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.2, ""));
        assertTrue(played.succeeded());
        assertEquals("spd-say", fallbackRunner.calls.getLast().command().getFirst());

        // Khi cả espeak-ng và spd-say đều không tồn tại phải báo không khả dụng rõ ràng
        RecordingProcessRunner missingRunner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(-1, "", "not found", false, true));
        SystemTtsProvider unavailableProvider = new SystemTtsProvider("Linux", missingRunner);
        assertFalse(unavailableProvider.checkAvailability().available());
        TtsPlaybackResult unavailableResult = unavailableProvider.speak(
                new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.0, ""));
        assertFalse(unavailableResult.succeeded());
        assertEquals("tts.status.systemUnavailable", unavailableResult.statusCode());
    }

    @Test
    void shouldReportTimeoutAndCancelOnStop() {
        RecordingProcessRunner timeoutRunner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(-1, "", "Process timed out", true, false));
        SystemTtsProvider provider = new SystemTtsProvider("Windows 11", timeoutRunner);

        TtsPlaybackResult result = provider.speak(new TtsPlaybackRequest("test", TargetLanguage.EN, 1.0, ""));
        assertFalse(result.succeeded());
        assertEquals("tts.status.timeout", result.statusCode());

        int beforeStop = timeoutRunner.cancelCount;
        provider.stop();
        assertEquals(beforeStop + 1, timeoutRunner.cancelCount);

        RecordingProcessRunner cancelledRunner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(-1, "", "Process cancelled", false, false, true));
        SystemTtsProvider cancelledProvider = new SystemTtsProvider("Windows 11", cancelledRunner);
        TtsPlaybackResult cancelledResult = cancelledProvider.speak(
                new TtsPlaybackRequest("test", TargetLanguage.EN, 1.0, ""));
        assertFalse(cancelledResult.succeeded());
        assertTrue(cancelledResult.cancelled());
        assertEquals("tts.status.cancelled", cancelledResult.statusCode());
    }

    @Test
    void shouldRouteWindowsSpeakThroughPersistentWorkerAndCloseCleanly() {
        AtomicInteger workerStarts = new AtomicInteger(0);
        WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    workerStarts.incrementAndGet();
                    return WindowsPersistentTtsWorkerTest.FakeWorkerTransport.standardAutoOk();
                },
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                Duration.ofMillis(120)
        );
        RecordingProcessRunner runner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(0, "", "", false, false));

        try (SystemTtsProvider provider = new SystemTtsProvider("Windows 11", runner, worker)) {
            TtsPlaybackResult first = provider.speak(new TtsPlaybackRequest("図書館", TargetLanguage.JA, 1.0, ""));
            TtsPlaybackResult second = provider.speak(new TtsPlaybackRequest("学校", TargetLanguage.JA, 1.25, ""));

            assertTrue(first.succeeded());
            assertTrue(second.succeeded());
            assertEquals("tts.status.played", first.statusCode());
            assertEquals("tts.status.played", second.statusCode());
            assertEquals(1, workerStarts.get(), "Persistent worker must be reused across Windows speaks");
            assertTrue(runner.calls.isEmpty(), "One-shot ProcessRunner must not run when persistent worker succeeds");

            // Làm mới bộ nhớ đệm giọng đọc phải làm mới phiên worker nền mà không đóng vĩnh viễn
            provider.invalidateVoiceCache();
            assertFalse(worker.hasLiveSession());
            assertFalse(worker.isClosed());

            TtsPlaybackResult third = provider.speak(new TtsPlaybackRequest("先生", TargetLanguage.JA, 1.0, ""));
            assertTrue(third.succeeded());
            assertEquals(2, workerStarts.get());
        }

        assertTrue(worker.isClosed(), "SystemTtsProvider.close() must shut down Windows persistent worker");
        assertFalse(worker.hasLiveSession());
    }

    @Test
    void shouldFallbackToOneShotPowerShellWhenPersistentWorkerFailsToStart() {
        WindowsPersistentTtsWorker failingWorker = new WindowsPersistentTtsWorker(
                command -> {
                    throw new IOException("PowerShell worker launch failed");
                },
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                Duration.ofMillis(100)
        );
        RecordingProcessRunner runner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(0, "", "", false, false));

        try (SystemTtsProvider provider = new SystemTtsProvider("Windows 11", runner, failingWorker)) {
            TtsPlaybackResult result = provider.speak(
                    new TtsPlaybackRequest("図書館", TargetLanguage.JA, 1.0, "Microsoft Haruka Desktop"));

            assertTrue(result.succeeded());
            assertEquals("tts.status.played", result.statusCode());
            assertEquals(1, runner.calls.size(), "Must fall back to one-shot PowerShell when worker fails to start");
            RecordedCall fallbackCall = runner.calls.getFirst();
            assertEquals("powershell", fallbackCall.command().getFirst());
            assertEquals("図書館", fallbackCall.environment().get("SENKOJE_TTS_TEXT"));
        }
    }

    @Test
    void shouldNeverInvokeWindowsPersistentWorkerOnMacOrLinux() {
        WindowsPersistentTtsWorker forbiddenWorker = new WindowsPersistentTtsWorker(
                command -> {
                    throw new AssertionError("Windows persistent worker must never start on non-Windows OS");
                },
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                Duration.ofMillis(100)
        );
        RecordingProcessRunner runner = new RecordingProcessRunner(
                (cmd, env) -> new ProcessExecutionResult(0, "", "", false, false));

        try (SystemTtsProvider macProvider = new SystemTtsProvider("Mac OS X", runner, forbiddenWorker);
             SystemTtsProvider linuxProvider = new SystemTtsProvider("Linux", runner, forbiddenWorker)) {
            assertTrue(macProvider.speak(new TtsPlaybackRequest("こんにちは", TargetLanguage.JA, 1.0, "")).succeeded());
            assertTrue(linuxProvider.speak(new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.0, "")).succeeded());
            macProvider.stop();
            linuxProvider.stop();
        }
        assertFalse(forbiddenWorker.isClosed(), "Non-Windows providers must ignore Windows worker completely");
    }

    @Test
    void shouldCloseAllProvidersSafelyThroughTtsManagerEvenWhenOneThrows(@TempDir Path tempDir) throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("tts-close.db"));
        new DatabaseMigrator(connectionManager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(connectionManager));

        AtomicInteger closedCount = new AtomicInteger(0);
        TtsService throwingProvider = new TtsService() {
            @Override
            public String getProviderId() {
                return SystemTtsProvider.PROVIDER_ID;
            }

            @Override
            public TtsAvailability checkAvailability() {
                return new TtsAvailability(true, SystemTtsProvider.PROVIDER_ID, "tts.status.ready", "");
            }

            @Override
            public List<TtsVoice> listVoices(TargetLanguage language) {
                return List.of();
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                return new TtsPlaybackResult(true, SystemTtsProvider.PROVIDER_ID, "tts.status.played", "");
            }

            @Override
            public void stop() {
            }

            @Override
            public void close() {
                closedCount.incrementAndGet();
                throw new IllegalStateException("Simulated close failure");
            }
        };
        TtsService recordingBundled = new TtsService() {
            @Override
            public String getProviderId() {
                return BundledOfflineTtsProvider.PROVIDER_ID;
            }

            @Override
            public TtsAvailability checkAvailability() {
                return new TtsAvailability(false, BundledOfflineTtsProvider.PROVIDER_ID, "tts.status.bundledMissing", "");
            }

            @Override
            public List<TtsVoice> listVoices(TargetLanguage language) {
                return List.of();
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                return new TtsPlaybackResult(false, BundledOfflineTtsProvider.PROVIDER_ID, "tts.status.bundledMissing", "");
            }

            @Override
            public void stop() {
            }

            @Override
            public void close() {
                closedCount.incrementAndGet();
            }
        };

        TtsManager manager = new TtsManager(
                settingsService,
                throwingProvider,
                recordingBundled,
                new UnsupportedTtsProvider()
        );
        // Dù nhà cung cấp đầu tiên ném ngoại lệ khi đóng, các nhà cung cấp còn lại vẫn phải được đóng sạch sẽ
        manager.close();
        assertEquals(2, closedCount.get());
    }

    private record RecordedCall(List<String> command, Map<String, String> environment, Duration timeout) {
    }

    private interface FakeHandler {
        ProcessExecutionResult handle(List<String> command, Map<String, String> environment);
    }

    private static final class RecordingProcessRunner implements ProcessRunner {
        private final FakeHandler handler;
        private final List<RecordedCall> calls = new ArrayList<>();
        private int cancelCount = 0;

        private RecordingProcessRunner(FakeHandler handler) {
            this.handler = handler;
        }

        @Override
        public ProcessExecutionResult run(List<String> command, Map<String, String> environment, Duration timeout) {
            calls.add(new RecordedCall(List.copyOf(command), Map.copyOf(environment), timeout));
            return handler.handle(command, environment);
        }

        @Override
        public void cancelActive() {
            cancelCount++;
        }
    }
}
