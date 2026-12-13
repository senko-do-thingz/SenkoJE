package com.senkoje.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.InstalledCurriculumPack;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp SQLite cho SqliteCurriculumPackRepository, bao gồm upsert lũy đẳng và cascade khi xóa bộ thẻ.
 */
class SqliteCurriculumPackRepositoryTest {

    @TempDir
    Path tempDir;

    private SqliteDeckRepository deckRepository;
    private SqliteCurriculumPackRepository packRepository;

    @BeforeEach
    void setUp() throws Exception {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("curriculum-repo.db"));
        new DatabaseMigrator(manager).migrate();
        deckRepository = new SqliteDeckRepository(manager);
        packRepository = new SqliteCurriculumPackRepository(manager);
    }

    @Test
    void shouldUpsertFindAndDeleteInstalledPackRecords() {
        Instant now = Instant.parse("2026-12-13T10:00:00Z");
        Deck deck = deckRepository.createWithSettings(
                new Deck(null, "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Starter", now, now),
                DeckSettings.defaults(null)
        );

        InstalledCurriculumPack first = new InstalledCurriculumPack("pack_ja_n5_vocab", "1.0.0", deck.id(), 15, now);
        packRepository.upsert(first);

        Optional<InstalledCurriculumPack> loaded = packRepository.findByPackId("pack_ja_n5_vocab");
        assertTrue(loaded.isPresent());
        assertEquals(deck.id(), loaded.get().deckId());
        assertEquals(15, loaded.get().installedCardCount());

        // Cập nhật lũy đẳng lên phiên bản mới mà không tạo bản ghi trùng
        Instant later = now.plusSeconds(120);
        InstalledCurriculumPack updated = new InstalledCurriculumPack("pack_ja_n5_vocab", "1.1.0", deck.id(), 20, later);
        packRepository.upsert(updated);

        List<InstalledCurriculumPack> all = packRepository.findAll();
        assertEquals(1, all.size());
        assertEquals("1.1.0", all.get(0).packVersion());
        assertEquals(20, all.get(0).installedCardCount());

        assertTrue(packRepository.deleteByPackId("pack_ja_n5_vocab"));
        assertFalse(packRepository.findByPackId("pack_ja_n5_vocab").isPresent());
    }

    @Test
    void deletingMappedDeckCascadesInstalledPackTrackingRow() {
        Instant now = Instant.parse("2026-12-13T10:00:00Z");
        Deck deck = deckRepository.createWithSettings(
                new Deck(null, "CEFR A1 Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_A1, "Starter", now, now),
                DeckSettings.defaults(null)
        );

        packRepository.upsert(new InstalledCurriculumPack("pack_en_a1_vocab", "1.0.0", deck.id(), 15, now));
        assertTrue(packRepository.findByPackId("pack_en_a1_vocab").isPresent());

        // Xóa bộ thẻ phải tự động dọn bản ghi theo dõi nhờ ON DELETE CASCADE
        deckRepository.deleteById(deck.id());
        assertFalse(packRepository.findByPackId("pack_en_a1_vocab").isPresent());
    }
}
