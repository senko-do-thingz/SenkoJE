package com.senkoje.infrastructure.tts;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.TargetLanguage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đa nền tảng cho WindowsPersistentTtsWorker sử dụng lớp truyền tải giả trong bộ nhớ,
 * đảm bảo chạy ổn định trên Ubuntu, macOS và Windows mà không phụ thuộc thiết bị âm thanh thật.
 */
class WindowsPersistentTtsWorkerTest {

    private static final Duration TEST_STARTUP_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration TEST_SPEAK_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration TEST_SHUTDOWN_GRACE = Duration.ofMillis(120);

    @Test
    void shouldReuseSingleWorkerAcrossMultipleSequentialSpeakCalls() {
        AtomicInteger startCount = new AtomicInteger(0);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    startCount.incrementAndGet();
                    FakeWorkerTransport transport = FakeWorkerTransport.standardAutoOk();
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        )) {
            WindowsPersistentTtsWorker.WorkerSpeakResult r1 = worker.speak(
                    new TtsPlaybackRequest("図書館", TargetLanguage.JA, 1.0, ""));
            WindowsPersistentTtsWorker.WorkerSpeakResult r2 = worker.speak(
                    new TtsPlaybackRequest("おはようございます", TargetLanguage.JA, 1.25, "Microsoft Haruka Desktop"));
            WindowsPersistentTtsWorker.WorkerSpeakResult r3 = worker.speak(
                    new TtsPlaybackRequest("Hello world", TargetLanguage.EN, 0.85, ""));

            assertTrue(r1.isSuccess());
            assertTrue(r2.isSuccess());
            assertTrue(r3.isSuccess());
            assertEquals(1, startCount.get(), "Sequential speaks must reuse the single warm worker");
            assertTrue(worker.hasLiveSession());

            // Gọi stop() khi worker đang nhàn rỗi không được phá hủy tiến trình nền ấm
            worker.stop();
            assertTrue(worker.hasLiveSession());

            WindowsPersistentTtsWorker.WorkerSpeakResult r4 = worker.speak(
                    new TtsPlaybackRequest("ありがとう", TargetLanguage.JA, 1.0, ""));
            assertTrue(r4.isSuccess());
            assertEquals(1, startCount.get(), "Idle stop() must preserve warm worker reuse");
            assertEquals(4, createdTransports.getFirst().receivedSpeakLines().size());
        }
    }

    @Test
    void shouldFrameJapaneseQuotesAndNewlinesSafelyWithBase64Utf8() {
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();
        String trickyText = "図書館 \"quote\" 'single' $(whoami); Remove-Item -Recurse C:\\\nline2\r\n日本語テスト";
        String voiceName = "Microsoft Haruka Desktop (日本語)";

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    FakeWorkerTransport transport = FakeWorkerTransport.standardAutoOk();
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        )) {
            WindowsPersistentTtsWorker.WorkerSpeakResult first = worker.speak(
                    new TtsPlaybackRequest(trickyText, TargetLanguage.JA, 1.5, voiceName));
            WindowsPersistentTtsWorker.WorkerSpeakResult second = worker.speak(
                    new TtsPlaybackRequest("図書館", TargetLanguage.JA, 1.0, ""));

            assertTrue(first.isSuccess());
            assertTrue(second.isSuccess());

            List<String> speakLines = createdTransports.getFirst().receivedSpeakLines();
            assertEquals(2, speakLines.size());

            String firstFrame = speakLines.get(0);
            // Khung giao thức phải là một dòng thuần ASCII 7-bit, tuyệt đối không chứa lệnh thô hay ký tự xuống dòng
            assertFalse(firstFrame.contains("\n"));
            assertFalse(firstFrame.contains("\r"));
            assertFalse(firstFrame.contains("Remove-Item"));
            assertTrue(firstFrame.chars().allMatch(ch -> ch >= 32 && ch < 127));

            String[] parts = firstFrame.split(" ", 5);
            assertEquals(5, parts.length);
            assertEquals("SPEAK", parts[0]);
            assertEquals("2", parts[1]);
            assertEquals("ja", parts[2]);
            assertEquals(voiceName, WindowsPersistentTtsWorker.decodeBase64Utf8(parts[3]));
            assertEquals(trickyText, WindowsPersistentTtsWorker.decodeBase64Utf8(parts[4]));

            // Giọng đọc trống phải được biểu diễn bằng dấu '-' rõ ràng và tốc độ 1.0x JA hiệu chỉnh -2
            String[] secondParts = speakLines.get(1).split(" ", 5);
            assertEquals("-2", secondParts[1]);
            assertEquals("ja", secondParts[2]);
            assertEquals(WindowsPersistentTtsWorker.EMPTY_FIELD_TOKEN, secondParts[3]);
            assertEquals("図書館", WindowsPersistentTtsWorker.decodeBase64Utf8(secondParts[4]));
        }
    }

    @Test
    void shouldMapAllPresetRatesLogarithmicallyWithJapaneseCalibration() {
        double[] presets = {0.5, 0.6, 0.75, 0.85, 1.0, 1.25, 1.5, 2.0};
        int[] expectedJa = {-8, -7, -5, -3, -2, 0, 2, 4};
        int[] expectedEn = {-6, -5, -3, -1, 0, 2, 4, 6};

        for (int i = 0; i < presets.length; i++) {
            assertEquals(
                    expectedJa[i],
                    WindowsPersistentTtsWorker.toSapiRate(presets[i], TargetLanguage.JA),
                    "Unexpected JA SAPI rate for " + presets[i]
            );
            assertEquals(
                    expectedEn[i],
                    WindowsPersistentTtsWorker.toSapiRate(presets[i], TargetLanguage.EN),
                    "Unexpected EN SAPI rate for " + presets[i]
            );
            assertEquals(expectedEn[i], WindowsPersistentTtsWorker.toSapiRate(presets[i]));
        }
    }

    @Test
    void shouldWarmUpAndSynthesizeWavWithSsmlRecoveryAndNonAbortingStop() throws Exception {
        byte[] fakeWav = new byte[]{'R', 'I', 'F', 'F', 1, 2, 3, 4};
        String encodedWav = Base64.getEncoder().encodeToString(fakeWav);
        AtomicInteger startCount = new AtomicInteger(0);
        CountDownLatch synthStarted = new CountDownLatch(1);
        CountDownLatch releaseSynth = new CountDownLatch(1);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    int index = startCount.incrementAndGet();
                    FakeWorkerTransport transport;
                    if (index == 1) {
                        AtomicInteger synthCalls = new AtomicInteger(0);
                        transport = new FakeWorkerTransport((line, self) -> {
                            if (line.startsWith("SYNTH ")) {
                                int call = synthCalls.incrementAndGet();
                                if (call == 1) {
                                    // Lượt 1 giữ lại chờ để kiểm tra stop() KHÔNG được giết lệnh SYNTH nền
                                    synthStarted.countDown();
                                    Thread.ofVirtual().start(() -> {
                                        try {
                                            releaseSynth.await(3, TimeUnit.SECONDS);
                                        } catch (InterruptedException ignored) {
                                            Thread.currentThread().interrupt();
                                        }
                                        self.emitStdoutLine("WAV " + encodedWav);
                                    });
                                } else {
                                    // Lượt 2 mô phỏng worker sập bất ngờ -> phải tự phục hồi bằng phiên #2
                                    self.simulateCrash();
                                }
                            }
                        }, true);
                    } else {
                        transport = FakeWorkerTransport.standardAutoWav(fakeWav);
                    }
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        )) {
            assertTrue(worker.warmUp());
            assertTrue(worker.hasLiveSession());
            assertEquals(1, startCount.get());

            CompletableFuture<WindowsPersistentTtsWorker.WorkerSynthResult> inFlightSynth =
                    CompletableFuture.supplyAsync(() -> worker.synthesizeWav(
                            new TtsPlaybackRequest("東京、大阪。", TargetLanguage.JA, 1.0, "Microsoft Haruka"),
                            TEST_SPEAK_TIMEOUT
                    ));

            assertTrue(synthStarted.await(3, TimeUnit.SECONDS));
            // stop() chỉ hủy phát âm trực tiếp, tuyệt đối không giết tiến trình nền đang SYNTH
            worker.stop();
            assertFalse(createdTransports.getFirst().wasDestroyedForcibly());
            releaseSynth.countDown();

            WindowsPersistentTtsWorker.WorkerSynthResult first = inFlightSynth.get(3, TimeUnit.SECONDS);
            assertTrue(first.isSuccess());
            assertTrue(worker.hasLiveSession());
            assertArrayEquals(fakeWav, first.wavBytes());
            assertEquals(1, startCount.get());

            List<String> synthLines = createdTransports.getFirst().receivedSynthLines();
            assertEquals(1, synthLines.size());
            String[] parts = synthLines.getFirst().split(" ", 6);
            assertEquals(6, parts.length);
            assertEquals("SYNTH", parts[0]);
            assertEquals("-2", parts[1]);
            assertEquals("ja", parts[2]);
            assertEquals("Microsoft Haruka", WindowsPersistentTtsWorker.decodeBase64Utf8(parts[3]));
            String decodedSsml = WindowsPersistentTtsWorker.decodeBase64Utf8(parts[4]);
            assertTrue(decodedSsml.contains("<break time=\"60ms\"/>"));
            assertTrue(decodedSsml.contains("<break time=\"170ms\"/>"));
            assertEquals("東京、大阪。", WindowsPersistentTtsWorker.decodeBase64Utf8(parts[5]));

            // Lượt 2 gặp crash trên phiên #1 -> tự phục hồi sang phiên #2
            WindowsPersistentTtsWorker.WorkerSynthResult recovered = worker.synthesizeWav(
                    new TtsPlaybackRequest("学校", TargetLanguage.JA, 0.85, ""),
                    TEST_SPEAK_TIMEOUT
            );
            assertTrue(recovered.isSuccess());
            assertArrayEquals(fakeWav, recovered.wavBytes());
            assertEquals(2, startCount.get());
        }
    }

    @Test
    void shouldAbortInFlightSynthesizeImmediatelyOnClose() throws Exception {
        CountDownLatch synthEntered = new CountDownLatch(1);
        List<FakeWorkerTransport> transports = new CopyOnWriteArrayList<>();

        WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    FakeWorkerTransport transport = new FakeWorkerTransport((line, self) -> {
                        if (line.startsWith("SYNTH ")) {
                            synthEntered.countDown();
                        }
                    }, true);
                    transports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                Duration.ofSeconds(10),
                TEST_SHUTDOWN_GRACE
        );

        CompletableFuture<WindowsPersistentTtsWorker.WorkerSynthResult> synthFuture =
                CompletableFuture.supplyAsync(() -> worker.synthesizeWav(
                        new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.0, ""),
                        Duration.ofSeconds(10)
                ));
        assertTrue(synthEntered.await(3, TimeUnit.SECONDS));
        worker.close();

        WindowsPersistentTtsWorker.WorkerSynthResult result = synthFuture.get(3, TimeUnit.SECONDS);
        assertEquals(WindowsPersistentTtsWorker.Status.CLOSED, result.status());
        assertTrue(transports.getFirst().wasDestroyedForcibly());
    }

    @Test
    void shouldCancelActiveSpeechImmediatelyOnStopAndRespawnCleanlyNextCall() throws Exception {
        AtomicInteger startCount = new AtomicInteger(0);
        CountDownLatch speakEntered = new CountDownLatch(1);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    int index = startCount.incrementAndGet();
                    FakeWorkerTransport transport;
                    if (index == 1) {
                        // Phiên đầu giữ trạng thái đang phát để kiểm tra hủy tức thì qua stop()
                        transport = new FakeWorkerTransport((line, self) -> {
                            if (line.startsWith("SPEAK ")) {
                                speakEntered.countDown();
                            }
                        }, true);
                    } else {
                        transport = FakeWorkerTransport.standardAutoOk();
                    }
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                Duration.ofSeconds(10),
                TEST_SHUTDOWN_GRACE
        )) {
            CompletableFuture<WindowsPersistentTtsWorker.WorkerSpeakResult> inFlight =
                    CompletableFuture.supplyAsync(() -> worker.speak(
                            new TtsPlaybackRequest("長い文章を読み上げています", TargetLanguage.JA, 1.0, "")));

            assertTrue(speakEntered.await(3, TimeUnit.SECONDS), "Worker must receive SPEAK frame before stop()");
            worker.stop();

            WindowsPersistentTtsWorker.WorkerSpeakResult cancelled = inFlight.get(3, TimeUnit.SECONDS);
            assertFalse(cancelled.isSuccess());
            assertTrue(cancelled.isCancelled());
            assertEquals(WindowsPersistentTtsWorker.Status.CANCELLED, cancelled.status());
            assertTrue(createdTransports.getFirst().wasDestroyedForcibly());

            // Lần gọi tiếp theo phải tự khởi tạo lại worker mới và phát âm thành công
            WindowsPersistentTtsWorker.WorkerSpeakResult next = worker.speak(
                    new TtsPlaybackRequest("再開します", TargetLanguage.JA, 1.0, ""));
            assertTrue(next.isSuccess());
            assertEquals(2, startCount.get());
        }
    }

    @Test
    void shouldRecoverAutomaticallyFromUnexpectedCrashMidRequestAndBetweenRequests() {
        AtomicInteger startCount = new AtomicInteger(0);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    int index = startCount.incrementAndGet();
                    FakeWorkerTransport transport;
                    if (index == 1) {
                        AtomicInteger speaksOnFirst = new AtomicInteger(0);
                        transport = new FakeWorkerTransport((line, self) -> {
                            if (line.startsWith("SPEAK ")) {
                                if (speaksOnFirst.incrementAndGet() == 1) {
                                    self.emitStdoutLine("OK");
                                } else {
                                    // Mô phỏng tiến trình PowerShell sập đột ngột giữa lượt phát thứ hai
                                    self.simulateCrash();
                                }
                            }
                        }, true);
                    } else {
                        transport = FakeWorkerTransport.standardAutoOk();
                    }
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        )) {
            // Lượt 1 chạy bình thường trên worker #1
            assertTrue(worker.speak(new TtsPlaybackRequest("一回目", TargetLanguage.JA, 1.0, "")).isSuccess());
            assertEquals(1, startCount.get());

            // Lượt 2 gặp EOF bất ngờ trên worker #1 -> tự động khôi phục bằng worker #2 và thành công
            WindowsPersistentTtsWorker.WorkerSpeakResult recovered = worker.speak(
                    new TtsPlaybackRequest("二回目", TargetLanguage.JA, 1.0, ""));
            assertTrue(recovered.isSuccess(), "Worker must transparently respawn and retry after unexpected crash");
            assertEquals(2, startCount.get());

            // Mô phỏng worker #2 chết trong lúc nhàn rỗi trước lượt 3
            createdTransports.get(1).simulateCrash();

            WindowsPersistentTtsWorker.WorkerSpeakResult afterIdleCrash = worker.speak(
                    new TtsPlaybackRequest("三回目", TargetLanguage.JA, 1.0, ""));
            assertTrue(afterIdleCrash.isSuccess());
            assertEquals(3, startCount.get());
        }
    }

    @Test
    void shouldHandleSynthesisErrorWithoutRespawnAndRecoverAfterTimeout() {
        AtomicInteger startCount = new AtomicInteger(0);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    int index = startCount.incrementAndGet();
                    FakeWorkerTransport transport;
                    if (index == 1) {
                        AtomicInteger callNo = new AtomicInteger(0);
                        transport = new FakeWorkerTransport((line, self) -> {
                            if (line.startsWith("SPEAK ")) {
                                int current = callNo.incrementAndGet();
                                if (current == 1) {
                                    String err = WindowsPersistentTtsWorker.encodeBase64Utf8("Audio endpoint unavailable");
                                    self.emitStdoutLine("ERR " + err);
                                } else if (current == 2) {
                                    self.emitStdoutLine("OK");
                                }
                                // Lượt 3 cố tình không phản hồi để kiểm tra quá thời gian chờ
                            }
                        }, true);
                    } else {
                        transport = FakeWorkerTransport.standardAutoOk();
                    }
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                Duration.ofMillis(180),
                TEST_SHUTDOWN_GRACE
        )) {
            WindowsPersistentTtsWorker.WorkerSpeakResult errorResult = worker.speak(
                    new TtsPlaybackRequest("error case", TargetLanguage.EN, 1.0, ""));
            assertFalse(errorResult.isSuccess());
            assertEquals(WindowsPersistentTtsWorker.Status.SYNTHESIS_ERROR, errorResult.status());
            assertEquals("Audio endpoint unavailable", errorResult.detailMessage());
            assertFalse(errorResult.shouldFallbackToOneShot());
            assertEquals(1, startCount.get(), "Handled ERR must keep healthy worker alive");

            // Lượt kế tiếp vẫn dùng lại cùng worker #1
            assertTrue(worker.speak(new TtsPlaybackRequest("still alive", TargetLanguage.EN, 1.0, "")).isSuccess());
            assertEquals(1, startCount.get());

            // Lượt 3 bị treo quá giờ -> báo TIMED_OUT và ép dừng worker bị treo
            WindowsPersistentTtsWorker.WorkerSpeakResult timeoutResult = worker.speak(
                    new TtsPlaybackRequest("hang case", TargetLanguage.EN, 1.0, ""),
                    Duration.ofMillis(150));
            assertFalse(timeoutResult.isSuccess());
            assertEquals(WindowsPersistentTtsWorker.Status.TIMED_OUT, timeoutResult.status());
            assertFalse(timeoutResult.shouldFallbackToOneShot());
            assertTrue(createdTransports.getFirst().wasDestroyedForcibly());

            // Sau khi hết giờ, lượt 4 tự tạo worker #2 sạch và thành công
            assertTrue(worker.speak(new TtsPlaybackRequest("recovered", TargetLanguage.EN, 1.0, "")).isSuccess());
            assertEquals(2, startCount.get());
        }
    }

    @Test
    void shouldCloseGracefullyWithQuitBeIdempotentAndForceKillStubbornWorker() {
        // Trường hợp 1: Worker thoát êm sau khi nhận lệnh QUIT và close() lũy đẳng
        AtomicInteger gracefulStarts = new AtomicInteger(0);
        List<FakeWorkerTransport> gracefulTransports = new CopyOnWriteArrayList<>();
        WindowsPersistentTtsWorker gracefulWorker = new WindowsPersistentTtsWorker(
                command -> {
                    gracefulStarts.incrementAndGet();
                    FakeWorkerTransport transport = FakeWorkerTransport.standardAutoOk();
                    gracefulTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        );

        assertTrue(gracefulWorker.speak(new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.0, "")).isSuccess());
        gracefulWorker.close();
        gracefulWorker.close();

        assertTrue(gracefulWorker.isClosed());
        assertFalse(gracefulWorker.hasLiveSession());
        assertTrue(gracefulTransports.getFirst().receivedLines().contains("QUIT"));
        assertFalse(gracefulTransports.getFirst().isAlive());
        assertFalse(gracefulTransports.getFirst().wasDestroyedForcibly());

        // Gọi speak() sau khi đóng không bao giờ được khởi tạo tiến trình mới
        WindowsPersistentTtsWorker.WorkerSpeakResult afterClose = gracefulWorker.speak(
                new TtsPlaybackRequest("after close", TargetLanguage.EN, 1.0, ""));
        assertEquals(WindowsPersistentTtsWorker.Status.CLOSED, afterClose.status());
        assertEquals(1, gracefulStarts.get());

        // Trường hợp 2: Worker bỏ qua lệnh QUIT phải bị ép dừng bằng destroyForcibly()
        List<FakeWorkerTransport> stubbornTransports = new CopyOnWriteArrayList<>();
        WindowsPersistentTtsWorker stubbornWorker = new WindowsPersistentTtsWorker(
                command -> {
                    FakeWorkerTransport transport = new FakeWorkerTransport((line, self) -> {
                        if (line.startsWith("SPEAK ")) {
                            self.emitStdoutLine("OK");
                        }
                        // Cố tình bỏ qua lệnh QUIT để kiểm tra cơ chế ép dừng khi đóng
                    }, false);
                    stubbornTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                Duration.ofMillis(80)
        );

        assertTrue(stubbornWorker.speak(new TtsPlaybackRequest("hello", TargetLanguage.EN, 1.0, "")).isSuccess());
        stubbornWorker.close();
        assertTrue(stubbornTransports.getFirst().receivedLines().contains("QUIT"));
        assertTrue(stubbornTransports.getFirst().wasDestroyedForcibly());
        assertFalse(stubbornTransports.getFirst().isAlive());
    }

    @Test
    void shouldResetIdleWorkerWithoutPermanentlyClosing() {
        AtomicInteger startCount = new AtomicInteger(0);
        List<FakeWorkerTransport> createdTransports = new CopyOnWriteArrayList<>();

        try (WindowsPersistentTtsWorker worker = new WindowsPersistentTtsWorker(
                command -> {
                    startCount.incrementAndGet();
                    FakeWorkerTransport transport = FakeWorkerTransport.standardAutoOk();
                    createdTransports.add(transport);
                    return transport;
                },
                TEST_STARTUP_TIMEOUT,
                TEST_SPEAK_TIMEOUT,
                TEST_SHUTDOWN_GRACE
        )) {
            assertTrue(worker.speak(new TtsPlaybackRequest("first", TargetLanguage.EN, 1.0, "")).isSuccess());
            assertEquals(1, startCount.get());

            worker.reset();
            assertFalse(worker.isClosed());
            assertFalse(worker.hasLiveSession());
            assertTrue(createdTransports.getFirst().receivedLines().contains("QUIT"));

            assertTrue(worker.speak(new TtsPlaybackRequest("second", TargetLanguage.EN, 1.0, "")).isSuccess());
            assertEquals(2, startCount.get());
        }
    }

    @FunctionalInterface
    interface FakeLineHandler {
        void onLine(String line, FakeWorkerTransport transport);
    }

    /**
     * Bản giả WorkerTransport thuần bộ nhớ dùng hàng đợi byte để kiểm thử xác định trên mọi hệ điều hành.
     */
    static final class FakeWorkerTransport implements WindowsPersistentTtsWorker.WorkerTransport {

        private final QueueInputStream stdout = new QueueInputStream();
        private final QueueInputStream stderr = new QueueInputStream();
        private final OutputStream stdin;
        private final List<String> receivedLines = new CopyOnWriteArrayList<>();
        private final AtomicBoolean alive = new AtomicBoolean(true);
        private final AtomicBoolean destroyedForcibly = new AtomicBoolean(false);
        private final CountDownLatch exitedLatch = new CountDownLatch(1);

        FakeWorkerTransport(FakeLineHandler handler, boolean exitOnQuit) {
            this(handler, exitOnQuit, true);
        }

        FakeWorkerTransport(FakeLineHandler handler, boolean exitOnQuit, boolean emitReadyOnStart) {
            this.stdin = new LineCapturingOutputStream(line -> {
                receivedLines.add(line);
                if (exitOnQuit && WindowsPersistentTtsWorker.QUIT_COMMAND.equals(line)) {
                    terminateCleanly();
                    return;
                }
                handler.onLine(line, this);
            }, () -> alive.get());
            if (emitReadyOnStart) {
                emitStdoutLine(WindowsPersistentTtsWorker.READY_TOKEN);
            }
        }

        static FakeWorkerTransport standardAutoOk() {
            return new FakeWorkerTransport((line, self) -> {
                if (line.startsWith("SPEAK ") || WindowsPersistentTtsWorker.STOP_COMMAND.equals(line)) {
                    self.emitStdoutLine(WindowsPersistentTtsWorker.OK_TOKEN);
                }
            }, true);
        }

        static FakeWorkerTransport standardAutoWav(byte[] wavBytes) {
            String encoded = Base64.getEncoder().encodeToString(wavBytes);
            return new FakeWorkerTransport((line, self) -> {
                if (line.startsWith("SYNTH ")) {
                    self.emitStdoutLine(WindowsPersistentTtsWorker.WAV_PREFIX + " " + encoded);
                } else if (line.startsWith("SPEAK ") || WindowsPersistentTtsWorker.STOP_COMMAND.equals(line)) {
                    self.emitStdoutLine(WindowsPersistentTtsWorker.OK_TOKEN);
                }
            }, true);
        }

        void emitStdoutLine(String line) {
            stdout.pushUtf8(line + "\n");
        }

        void emitStderr(String text) {
            stderr.pushUtf8(text);
        }

        void simulateCrash() {
            emitStderr("Simulated worker crash\n");
            terminateCleanly();
        }

        private void terminateCleanly() {
            alive.set(false);
            stdout.signalEof();
            stderr.signalEof();
            exitedLatch.countDown();
        }

        List<String> receivedLines() {
            return List.copyOf(receivedLines);
        }

        List<String> receivedSpeakLines() {
            return receivedLines.stream().filter(line -> line.startsWith("SPEAK ")).toList();
        }

        List<String> receivedSynthLines() {
            return receivedLines.stream().filter(line -> line.startsWith("SYNTH ")).toList();
        }

        boolean wasDestroyedForcibly() {
            return destroyedForcibly.get();
        }

        @Override
        public OutputStream stdin() {
            return stdin;
        }

        @Override
        public InputStream stdout() {
            return stdout;
        }

        @Override
        public InputStream stderr() {
            return stderr;
        }

        @Override
        public boolean isAlive() {
            return alive.get();
        }

        @Override
        public boolean waitForExit(Duration timeout) throws InterruptedException {
            return exitedLatch.await(Math.max(1L, timeout.toMillis()), TimeUnit.MILLISECONDS);
        }

        @Override
        public void destroyForcibly() {
            destroyedForcibly.set(true);
            terminateCleanly();
        }
    }

    private static final class LineCapturingOutputStream extends OutputStream {
        private final java.util.function.Consumer<String> lineConsumer;
        private final java.util.function.BooleanSupplier aliveSupplier;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private volatile boolean closed = false;

        private LineCapturingOutputStream(
                java.util.function.Consumer<String> lineConsumer,
                java.util.function.BooleanSupplier aliveSupplier
        ) {
            this.lineConsumer = lineConsumer;
            this.aliveSupplier = aliveSupplier;
        }

        @Override
        public synchronized void write(int b) throws IOException {
            if (closed || !aliveSupplier.getAsBoolean()) {
                throw new IOException("Broken pipe");
            }
            if (b == '\n') {
                String line = buffer.toString(StandardCharsets.UTF_8);
                buffer.reset();
                if (line.endsWith("\r")) {
                    line = line.substring(0, line.length() - 1);
                }
                lineConsumer.accept(line);
            } else {
                buffer.write(b);
            }
        }

        @Override
        public synchronized void close() {
            closed = true;
        }
    }

    private static final class QueueInputStream extends InputStream {
        private static final byte[] EOF_SENTINEL = new byte[0];
        private final BlockingQueue<byte[]> chunks = new LinkedBlockingQueue<>();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private byte[] currentChunk;
        private int cursor = 0;

        void pushUtf8(String text) {
            if (closed.get() || text == null || text.isEmpty()) {
                return;
            }
            chunks.offer(text.getBytes(StandardCharsets.UTF_8));
        }

        void signalEof() {
            if (closed.compareAndSet(false, true)) {
                chunks.offer(EOF_SENTINEL);
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count == -1 ? -1 : (one[0] & 0xFF);
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            while (currentChunk == null || cursor >= currentChunk.length) {
                byte[] next;
                try {
                    next = chunks.take();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
                if (next == EOF_SENTINEL) {
                    // Đưa lại dấu hiệu kết thúc luồng để mọi lần đọc sau đều nhận -1 ngay lập tức
                    chunks.offer(EOF_SENTINEL);
                    return -1;
                }
                currentChunk = next;
                cursor = 0;
            }
            int available = currentChunk.length - cursor;
            int toCopy = Math.min(length, available);
            System.arraycopy(currentChunk, cursor, target, offset, toCopy);
            cursor += toCopy;
            return toCopy;
        }

        @Override
        public void close() {
            signalEof();
        }
    }
}
