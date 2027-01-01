package com.senkoje.infrastructure.tts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.dto.TtsPreferences;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử điều phối TtsManager và UnsupportedTtsProvider theo cấu hình AppSettingsService.
 */
class TtsManagerTest {

    @Test
    void shouldSelectConfiguredProviderAndFallbackToUnsupportedWhenDisabled(@TempDir Path tempDir) throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("tts-manager.db"));
        new DatabaseMigrator(connectionManager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(connectionManager));

        TtsService fakeSystem = new StubTtsService(SystemTtsProvider.PROVIDER_ID, true);
        TtsService fakeBundled = new StubTtsService(BundledOfflineTtsProvider.PROVIDER_ID, false);
        UnsupportedTtsProvider unsupported = new UnsupportedTtsProvider();
        TtsManager manager = new TtsManager(settingsService, fakeSystem, fakeBundled, unsupported);

        // Mặc định enabled=true, provider=system
        assertEquals(SystemTtsProvider.PROVIDER_ID, manager.resolveActiveProvider().getProviderId());
        assertTrue(manager.checkActiveAvailability().available());
        assertTrue(manager.speak("hello", TargetLanguage.EN).succeeded());

        // Chuyển sang bundled
        settingsService.saveTtsPreferences(new TtsPreferences(true, "bundled", 1.1, "", ""));
        assertEquals(BundledOfflineTtsProvider.PROVIDER_ID, manager.resolveActiveProvider().getProviderId());
        assertFalse(manager.checkActiveAvailability().available());

        // Tắt TTS -> luôn rơi về UnsupportedTtsProvider an toàn
        settingsService.saveTtsPreferences(new TtsPreferences(false, "system", 1.0, "", ""));
        assertEquals(UnsupportedTtsProvider.PROVIDER_ID, manager.resolveActiveProvider().getProviderId());
        TtsPlaybackResult disabledResult = manager.speak("hello", TargetLanguage.EN);
        assertFalse(disabledResult.succeeded());
        assertEquals("tts.status.disabled", disabledResult.statusCode());
    }

    @Test
    void shouldClampAndPersistSpeechRateWhilePreservingOtherTtsPreferences(@TempDir Path tempDir) throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("tts-rate.db"));
        new DatabaseMigrator(connectionManager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(connectionManager));

        settingsService.saveTtsPreferences(new TtsPreferences(true, "system", 1.0, "ja-voice-1", "en-voice-2"));
        TtsManager manager = new TtsManager(
                settingsService,
                new StubTtsService(SystemTtsProvider.PROVIDER_ID, true),
                new StubTtsService(BundledOfflineTtsProvider.PROVIDER_ID, false),
                new UnsupportedTtsProvider()
        );

        assertEquals(1.0, manager.getSpeechRate(), 0.001);
        assertEquals(1.25, manager.setSpeechRate(1.25), 0.001);
        assertEquals(1.25, manager.getSpeechRate(), 0.001);

        // Kiểm tra giới hạn biên [0.5, 2.0] và bảo toàn đầy đủ các cấu hình TTS khác
        assertEquals(0.5, manager.setSpeechRate(0.1), 0.001);
        assertEquals(2.0, manager.setSpeechRate(3.5), 0.001);

        TtsPreferences persisted = settingsService.getTtsPreferences();
        assertTrue(persisted.enabled());
        assertEquals("system", persisted.provider());
        assertEquals(2.0, persisted.speechRate(), 0.001);
        assertEquals("ja-voice-1", persisted.japaneseVoice());
        assertEquals("en-voice-2", persisted.englishVoice());

        // Xác minh previewVoice gọi stop() trước và dùng đúng giọng/tốc độ chưa lưu
        java.util.concurrent.atomic.AtomicReference<TtsPlaybackRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger stopCalls = new java.util.concurrent.atomic.AtomicInteger(0);
        TtsService recordingProvider = new TtsService() {
            @Override
            public String getProviderId() {
                return "system";
            }

            @Override
            public TtsAvailability checkAvailability() {
                return new TtsAvailability(true, "system", "tts.status.ready", "");
            }

            @Override
            public List<TtsVoice> listVoices(TargetLanguage language) {
                return List.of();
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                captured.set(request);
                return new TtsPlaybackResult(true, "system", "tts.status.played", "");
            }

            @Override
            public void stop() {
                stopCalls.incrementAndGet();
            }
        };
        TtsManager previewManager = new TtsManager(
                settingsService, recordingProvider, new UnsupportedTtsProvider(), new UnsupportedTtsProvider());
        TtsPlaybackResult previewResult = previewManager.previewVoice(
                "system", "Hello, I am Microsoft Zira, nice to meet you.", TargetLanguage.EN, 1.4, "Microsoft Zira");
        assertTrue(previewResult.succeeded());
        assertEquals(1, stopCalls.get(), "previewVoice must call stop() first to avoid overlapping audio");
        assertEquals("Hello, I am Microsoft Zira, nice to meet you.", captured.get().text());
        assertEquals("Microsoft Zira", captured.get().preferredVoice());
        assertEquals(1.4, captured.get().speechRate(), 0.001);
    }

    @Test
    void shouldSupportWarmUpPrefetchSkipWhenDisabledCoalesceAsyncAndCloseCleanly(@TempDir Path tempDir)
            throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("tts-prefetch.db"));
        new DatabaseMigrator(connectionManager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(connectionManager));
        settingsService.saveTtsPreferences(new TtsPreferences(true, "system", 0.85, "Haruka", "Zira"));

        AtomicInteger warmUpCalls = new AtomicInteger(0);
        AtomicInteger speakCalls = new AtomicInteger(0);
        List<TtsPlaybackRequest> prefetched = new CopyOnWriteArrayList<>();
        CountDownLatch firstPrefetchEntered = new CountDownLatch(1);
        CountDownLatch releaseFirstPrefetch = new CountDownLatch(1);
        CountDownLatch latestPrefetchCompleted = new CountDownLatch(1);

        TtsService recordingSystem = new TtsService() {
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
            public boolean supportsBackgroundPreparation() {
                return true;
            }

            @Override
            public void warmUp() {
                warmUpCalls.incrementAndGet();
            }

            @Override
            public void prefetch(TtsPlaybackRequest request) {
                prefetched.add(request);
                if ("item-1".equals(request.text())) {
                    firstPrefetchEntered.countDown();
                    try {
                        releaseFirstPrefetch.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                } else if ("item-final".equals(request.text())) {
                    latestPrefetchCompleted.countDown();
                }
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                speakCalls.incrementAndGet();
                return new TtsPlaybackResult(true, SystemTtsProvider.PROVIDER_ID, "tts.status.played", "");
            }

            @Override
            public void stop() {
            }
        };

        try (TtsManager manager = new TtsManager(
                settingsService,
                recordingSystem,
                new StubTtsService(BundledOfflineTtsProvider.PROVIDER_ID, false),
                new UnsupportedTtsProvider()
        )) {
            manager.warmUp();
            assertEquals(1, warmUpCalls.get());

            manager.prefetch("同期テスト", TargetLanguage.JA);
            assertEquals(1, prefetched.size());
            assertEquals("同期テスト", prefetched.getFirst().text());
            assertEquals(0.85, prefetched.getFirst().speechRate(), 0.001);
            assertEquals("Haruka", prefetched.getFirst().preferredVoice());

            // Kiểm tra gộp yêu cầu bất đồng bộ (latest-wins) và tuyệt đối không gọi speak()
            manager.prefetchAsync("item-1", TargetLanguage.EN, 1.0);
            assertTrue(firstPrefetchEntered.await(3, TimeUnit.SECONDS));
            manager.prefetchAsync("item-2", TargetLanguage.EN, 1.0);
            manager.prefetchAsync("item-3", TargetLanguage.EN, 1.0);
            manager.prefetchAsync("item-final", TargetLanguage.EN, 0.75);
            releaseFirstPrefetch.countDown();

            assertTrue(latestPrefetchCompleted.await(3, TimeUnit.SECONDS));
            assertEquals(0, speakCalls.get(), "prefetchAsync must never invoke speak()");
            assertTrue(prefetched.stream().anyMatch(r -> "item-final".equals(r.text())
                    && Math.abs(r.speechRate() - 0.75) < 0.001));
            assertFalse(prefetched.stream().anyMatch(r -> "item-2".equals(r.text())),
                    "Superseded intermediate prefetch item-2 must be coalesced away");

            // Khi tắt TTS, warmUp và prefetch phải bỏ qua an toàn
            settingsService.saveTtsPreferences(new TtsPreferences(false, "system", 1.0, "", ""));
            int warmBefore = warmUpCalls.get();
            int prefetchedBefore = prefetched.size();
            manager.warmUp();
            manager.prefetch("disabled", TargetLanguage.EN);
            assertEquals(warmBefore, warmUpCalls.get());
            assertEquals(prefetchedBefore, prefetched.size());
        }
    }

    @Test
    void shouldSkipAsyncWarmUpAndPrefetchWhenNoProviderSupportsBackgroundPreparation(@TempDir Path tempDir)
            throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("tts-noop-bg.db"));
        new DatabaseMigrator(connectionManager).migrate();
        AtomicInteger settingsReadCount = new AtomicInteger(0);
        AppSettingsService countingSettingsService =
                new AppSettingsService(new SqliteAppSettingRepository(connectionManager)) {
                    @Override
                    public TtsPreferences getTtsPreferences() {
                        settingsReadCount.incrementAndGet();
                        return super.getTtsPreferences();
                    }
                };

        AtomicInteger warmUpCalls = new AtomicInteger(0);
        AtomicInteger prefetchCalls = new AtomicInteger(0);
        TtsService noOpBgProvider = new TtsService() {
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
            public void warmUp() {
                warmUpCalls.incrementAndGet();
            }

            @Override
            public void prefetch(TtsPlaybackRequest request) {
                prefetchCalls.incrementAndGet();
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                return new TtsPlaybackResult(true, SystemTtsProvider.PROVIDER_ID, "tts.status.played", "");
            }

            @Override
            public void stop() {
            }
        };

        try (TtsManager manager = new TtsManager(
                countingSettingsService,
                noOpBgProvider,
                new StubTtsService(BundledOfflineTtsProvider.PROVIDER_ID, false),
                new UnsupportedTtsProvider()
        )) {
            assertFalse(noOpBgProvider.supportsBackgroundPreparation());
            manager.warmUpAsync();
            manager.prefetchAsync("こんにちは", TargetLanguage.JA);
            manager.prefetchAsync("Hello", TargetLanguage.EN, 0.75);
            Thread.sleep(60);

            assertEquals(0, warmUpCalls.get(), "No-op background provider must never receive warmUpAsync()");
            assertEquals(0, prefetchCalls.get(), "No-op background provider must never receive prefetchAsync()");
            assertEquals(0, settingsReadCount.get(),
                    "No-op background provider must not spawn SQLite reads on prefetch thread");
        }
    }

    private record StubTtsService(String providerId, boolean available) implements TtsService {
        @Override
        public String getProviderId() {
            return providerId;
        }

        @Override
        public TtsAvailability checkAvailability() {
            return new TtsAvailability(
                    available, providerId, available ? "tts.status.ready" : "tts.status.bundledMissing", "");
        }

        @Override
        public List<TtsVoice> listVoices(TargetLanguage language) {
            return List.of();
        }

        @Override
        public TtsPlaybackResult speak(TtsPlaybackRequest request) {
            return new TtsPlaybackResult(
                    available, providerId, available ? "tts.status.played" : "tts.status.bundledMissing", "");
        }

        @Override
        public void stop() {
        }
    }
}
