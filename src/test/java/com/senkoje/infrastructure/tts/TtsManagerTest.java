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
