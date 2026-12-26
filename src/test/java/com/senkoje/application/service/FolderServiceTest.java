package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.DomainValidationException;
import com.senkoje.domain.service.FolderValidator;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử đơn vị và tích hợp cho FolderService và SqliteFolderRepository:
 * CRUD thư mục, kiểm tra hợp lệ miền, quan hệ nhiều-nhiều (N-N), xóa lan truyền an toàn
 * và cách ly nghiêm ngặt giữa ngôn ngữ học JA và EN ngay cả trên thư mục có phạm vi ALL.
 */
class FolderServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-26T04:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    @Test
    void shouldSupportFolderCrudAndValidateDomainConstraints() throws SQLException {
        try (ApplicationContainer container = createContainer("folder-crud.db")) {
            FolderService folderService = container.getFolderService();

            // Tạo mới, đọc, đổi tên, cập nhật đầy đủ và xóa thư mục
            Folder created = folderService.createFolder("  JLPT N5 Track  ", "  Core exam prep  ", TargetLanguage.JA);
            assertEquals("JLPT N5 Track", created.name());
            assertEquals("Core exam prep", created.description());
            assertEquals(TargetLanguage.JA, created.targetLanguage());
            assertEquals("JA", created.targetLanguageCode());
            assertEquals(0, created.sortOrder());

            Folder renamed = folderService.renameFolder(created.id(), "JLPT N5 Master");
            assertEquals("JLPT N5 Master", renamed.name());
            assertEquals("Core exam prep", renamed.description());

            Folder updated = folderService.updateFolder(created.id(), "Cross-Language Exam", "   ", null, 3);
            assertEquals("Cross-Language Exam", updated.name());
            assertNull(updated.description());
            assertNull(updated.targetLanguage());
            assertEquals(Folder.SCOPE_ALL, updated.targetLanguageCode());
            assertEquals(3, updated.sortOrder());
            assertEquals(updated, folderService.getFolder(created.id()).orElseThrow());

            // Kiểm tra quy tắc kiểm tra hợp lệ miền
            assertThrows(DomainValidationException.class,
                    () -> folderService.createFolder("   ", null, TargetLanguage.JA));
            assertThrows(DomainValidationException.class,
                    () -> folderService.createFolder("A".repeat(FolderValidator.MAX_NAME_LENGTH + 1), null, null));
            assertThrows(DomainValidationException.class,
                    () -> folderService.createFolder("Valid", "B".repeat(FolderValidator.MAX_DESCRIPTION_LENGTH + 1), null));
            assertThrows(DomainValidationException.class,
                    () -> folderService.createFolder("Negative Order", null, TargetLanguage.EN, -1));

            assertTrue(folderService.deleteFolder(created.id()));
            assertFalse(folderService.deleteFolder(created.id()));
            assertTrue(folderService.getFolder(created.id()).isEmpty());
        }
    }

    @Test
    void shouldSupportManyToManyDeckMembershipAndCascadeSafelyOnDelete() throws SQLException {
        try (ApplicationContainer container = createContainer("folder-many-to-many.db")) {
            DeckService deckService = container.getDeckService();
            FolderService folderService = container.getFolderService();

            Deck deck1 = deckService.createDeck(
                    "JLPT N5 Kanji", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck deck2 = deckService.createDeck(
                    "JLPT N5 Grammar", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck deck3 = deckService.createDeck(
                    "Daily Conversation", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);

            Folder examFolder = folderService.createFolder("Exam Prep", null, TargetLanguage.JA, 1);
            Folder favoriteFolder = folderService.createFolder("Daily Focus", null, TargetLanguage.JA, 2);
            Folder emptyFolder = folderService.createFolder("Archive", null, TargetLanguage.JA, 3);

            // Gắn 1 bộ thẻ vào 2 thư mục cùng lúc (quan hệ N-N) và kiểm tra tính lũy đẳng
            folderService.addDeckToFolder(examFolder.id(), deck1.id());
            folderService.addDeckToFolder(examFolder.id(), deck1.id());
            folderService.addDeckToFolder(favoriteFolder.id(), deck1.id());
            folderService.addDeckToFolder(examFolder.id(), deck2.id());

            assertEquals(List.of(examFolder.id(), favoriteFolder.id()), folderService.getFolderIdsForDeck(deck1.id()));
            assertEquals(
                    List.of(deck1.id(), deck2.id()),
                    folderService.listDecksInFolder(examFolder.id(), TargetLanguage.JA).stream().map(Deck::id).toList()
            );
            assertEquals(
                    List.of(deck1.id()),
                    folderService.listDecksInFolder(favoriteFolder.id(), TargetLanguage.JA).stream().map(Deck::id).toList()
            );
            assertEquals(
                    List.of(deck3.id()),
                    folderService.listUncategorizedDecks(TargetLanguage.JA).stream().map(Deck::id).toList()
            );

            // Kiểm tra đếm bộ thẻ trên từng thư mục (kể cả thư mục trống = 0)
            Map<Long, Integer> counts = folderService.countDecksByFolder(TargetLanguage.JA);
            assertEquals(2, counts.get(examFolder.id()));
            assertEquals(1, counts.get(favoriteFolder.id()));
            assertEquals(0, counts.get(emptyFolder.id()));

            // Đồng bộ lại danh sách thư mục cho deck1 bằng setDeckFolders (loại bỏ examFolder, giữ favoriteFolder, thêm emptyFolder)
            folderService.setDeckFolders(deck1.id(), List.of(favoriteFolder.id(), emptyFolder.id(), favoriteFolder.id()));
            assertEquals(List.of(favoriteFolder.id(), emptyFolder.id()), folderService.getFolderIdsForDeck(deck1.id()));
            assertEquals(
                    List.of(deck2.id()),
                    folderService.listDecksInFolder(examFolder.id(), TargetLanguage.JA).stream().map(Deck::id).toList()
            );

            // Gỡ liên kết đơn lẻ
            assertTrue(folderService.removeDeckFromFolder(emptyFolder.id(), deck1.id()));
            assertFalse(folderService.removeDeckFromFolder(emptyFolder.id(), deck1.id()));
            assertEquals(List.of(favoriteFolder.id()), folderService.getFolderIdsForDeck(deck1.id()));

            // Xóa thư mục: tự động xóa liên kết deck_folders nhưng KHÔNG xóa bộ thẻ deck2 (deck2 trở về chưa phân loại)
            assertTrue(folderService.deleteFolder(examFolder.id()));
            assertTrue(deckService.getDeck(deck2.id()).isPresent());
            assertEquals(
                    List.of(deck2.id(), deck3.id()),
                    folderService.listUncategorizedDecks(TargetLanguage.JA).stream().map(Deck::id).toList()
            );

            // Xóa bộ thẻ deck1: tự động dọn deck_folders nhưng vẫn giữ nguyên favoriteFolder với số đếm về 0
            assertTrue(deckService.deleteDeck(deck1.id()));
            assertTrue(folderService.getFolder(favoriteFolder.id()).isPresent());
            assertEquals(0, folderService.countDecksByFolder(TargetLanguage.JA).get(favoriteFolder.id()));

            // Bỏ chọn hết thư mục qua setDeckFolders(empty) đưa bộ thẻ về lại chưa phân loại
            folderService.setDeckFolders(deck2.id(), List.of(favoriteFolder.id()));
            assertEquals(List.of(deck3.id()), folderService.findUncategorizedDeckIds(TargetLanguage.JA));
            folderService.setDeckFolders(deck2.id(), List.of());
            assertEquals(List.of(deck2.id(), deck3.id()), folderService.findUncategorizedDeckIds(TargetLanguage.JA));
        }
    }

    @Test
    void shouldStrictlyIsolateJaAndEnDecksEvenInsideSharedAllLanguageFolders() throws SQLException {
        try (ApplicationContainer container = createContainer("folder-language-isolation.db")) {
            DeckService deckService = container.getDeckService();
            FolderService folderService = container.getFolderService();

            Deck jaDeck = deckService.createDeck(
                    "JLPT N4 Vocabulary", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
            Deck jaUncatDeck = deckService.createDeck(
                    "JLPT N5 Kana", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck enDeck = deckService.createDeck(
                    "IELTS Academic", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B2, null);
            Deck enUncatDeck = deckService.createDeck(
                    "TOEIC Listening", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

            Folder jaFolder = folderService.createFolder("Japanese Core", null, TargetLanguage.JA, 1);
            Folder enFolder = folderService.createFolder("English Core", null, TargetLanguage.EN, 2);
            Folder allFolder = folderService.createFolder("Exam Priority", "Shared across JA & EN", null, 3);

            // Gắn cả bộ thẻ JA và EN vào chung thư mục phạm vi ALL
            folderService.setDeckFolders(jaDeck.id(), List.of(jaFolder.id(), allFolder.id()));
            folderService.setDeckFolders(enDeck.id(), List.of(enFolder.id(), allFolder.id()));

            // Từ chối gắn trực tiếp bộ thẻ EN vào thư mục riêng của JA và ngược lại
            assertThrows(IllegalArgumentException.class,
                    () -> folderService.addDeckToFolder(jaFolder.id(), enDeck.id()));
            assertThrows(IllegalArgumentException.class,
                    () -> folderService.setDeckFolders(jaDeck.id(), List.of(enFolder.id())));

            // Kiểm tra danh sách thư mục hiển thị theo từng ngôn ngữ
            assertEquals(
                    List.of(jaFolder.id(), allFolder.id()),
                    folderService.listVisibleFolders(TargetLanguage.JA).stream().map(Folder::id).toList()
            );
            assertEquals(
                    List.of(enFolder.id(), allFolder.id()),
                    folderService.listVisibleFolders(TargetLanguage.EN).stream().map(Folder::id).toList()
            );

            // Kiểm tra cách ly nghiêm ngặt bên trong thư mục ALL: chế độ JA chỉ thấy jaDeck, chế độ EN chỉ thấy enDeck
            assertEquals(
                    List.of(jaDeck.id()),
                    folderService.listDecksInFolder(allFolder.id(), TargetLanguage.JA).stream().map(Deck::id).toList()
            );
            assertEquals(
                    List.of(enDeck.id()),
                    folderService.listDecksInFolder(allFolder.id(), TargetLanguage.EN).stream().map(Deck::id).toList()
            );

            // Thư mục thuộc ngôn ngữ khác phải trả danh sách rỗng khi lọc chéo ngôn ngữ
            assertTrue(folderService.listDecksInFolder(enFolder.id(), TargetLanguage.JA).isEmpty());
            assertTrue(folderService.listDecksInFolder(jaFolder.id(), TargetLanguage.EN).isEmpty());

            // Số đếm trên thư mục ALL cũng phải tách biệt chặt chẽ giữa JA và EN
            Map<Long, Integer> jaCounts = folderService.countDecksByFolder(TargetLanguage.JA);
            assertEquals(1, jaCounts.get(jaFolder.id()));
            assertEquals(1, jaCounts.get(allFolder.id()));
            assertFalse(jaCounts.containsKey(enFolder.id()));

            Map<Long, Integer> enCounts = folderService.countDecksByFolder(TargetLanguage.EN);
            assertEquals(1, enCounts.get(enFolder.id()));
            assertEquals(1, enCounts.get(allFolder.id()));
            assertFalse(enCounts.containsKey(jaFolder.id()));

            // Bộ thẻ chưa phân loại cũng tách biệt theo ngôn ngữ
            assertEquals(List.of(jaUncatDeck.id()), folderService.findUncategorizedDeckIds(TargetLanguage.JA));
            assertEquals(List.of(enUncatDeck.id()), folderService.findUncategorizedDeckIds(TargetLanguage.EN));

            // Ngay cả khi bộ thẻ JA sau này bị đổi ngôn ngữ sang EN, nó vẫn không bao giờ rò rỉ trong chế độ JA
            deckService.updateDeck(
                    jaDeck.id(),
                    jaDeck.title(),
                    TargetLanguage.EN,
                    jaDeck.definitionLanguage(),
                    ProficiencyLevel.CEFR_B1,
                    jaDeck.description()
            );
            assertTrue(folderService.listDecksInFolder(allFolder.id(), TargetLanguage.JA).isEmpty());
            assertTrue(folderService.listDecksInFolder(jaFolder.id(), TargetLanguage.JA).isEmpty());
            assertEquals(
                    List.of(jaDeck.id(), enDeck.id()),
                    folderService.listDecksInFolder(allFolder.id(), TargetLanguage.EN).stream().map(Deck::id).toList()
            );
            assertEquals(0, folderService.countDecksByFolder(TargetLanguage.JA).get(allFolder.id()));
            assertEquals(2, folderService.countDecksByFolder(TargetLanguage.EN).get(allFolder.id()));
        }
    }

    private ApplicationContainer createContainer(String dbName) throws SQLException {
        return ApplicationContainer.createForDatabase(
                tempDir.resolve(dbName),
                new AppDataPathResolver(),
                FIXED_CLOCK
        );
    }
}
