package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackStatus;
import com.senkoje.application.service.CurriculumLibraryService.PackInstallResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho CurriculumLibraryService: truy vấn ngữ pháp, cài đặt gói lũy đẳng,
 * không ghi đè dữ liệu người dùng và tạo thẻ CardType.GRAMMAR từ điểm lý thuyết.
 */
class CurriculumLibraryServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private ApplicationContainer container;
    private CurriculumLibraryService curriculumService;

    @BeforeEach
    void setUp() throws Exception {
        AppDataPathResolver resolver = new AppDataPathResolver();
        container = ApplicationContainer.createForDatabase(tempDir.resolve("curriculum-service.db"), resolver, FIXED_CLOCK);
        curriculumService = container.getCurriculumLibraryService();
    }

    @AfterEach
    void tearDown() {
        if (container != null) {
            container.close();
        }
    }

    @Test
    void freshContainerStartsEmptyWithoutSilentAutoSeeding() {
        assertTrue(container.getDeckRepository().findAll().isEmpty());
        List<CurriculumPackStatus> packs = curriculumService.listCurriculumPacks(null, null);
        assertEquals(11, packs.size());
        assertTrue(packs.stream().noneMatch(CurriculumPackStatus::installed));
    }

    @Test
    void grammarFilteringSupportsLanguageLevelAndKeywordSearch() {
        List<GrammarPoint> jaN5 = curriculumService.listGrammarPoints(TargetLanguage.JA, "N5", null);
        assertTrue(jaN5.size() >= 10);
        assertTrue(jaN5.stream().allMatch(p -> p.language() == TargetLanguage.JA && "N5".equals(p.level().code())));

        List<GrammarPoint> enC2 = curriculumService.listGrammarPoints(TargetLanguage.EN, "C2", null);
        assertTrue(enC2.size() >= 8);
        assertTrue(enC2.stream().allMatch(p -> p.language() == TargetLanguage.EN && "C2".equals(p.level().code())));

        List<GrammarPoint> searched = curriculumService.listGrammarPoints(TargetLanguage.JA, null, "ください");
        assertFalse(searched.isEmpty());
        assertTrue(searched.stream().anyMatch(p -> p.id().equals("ja_n5_te_kudasai")));
    }

    @Test
    void countGrammarPointsByLevelReturnsOrderedCountsForJaAndEn() {
        java.util.Map<String, Integer> jaCounts = curriculumService.countGrammarPointsByLevel(TargetLanguage.JA);
        assertEquals(List.of("N5", "N4", "N3", "N2", "N1"), List.copyOf(jaCounts.keySet()));
        assertEquals(55, jaCounts.get("N5"));
        assertEquals(75, jaCounts.get("N4"));
        assertEquals(100, jaCounts.get("N3"));
        assertEquals(100, jaCounts.get("N2"));
        assertEquals(100, jaCounts.get("N1"));

        java.util.Map<String, Integer> enCounts = curriculumService.countGrammarPointsByLevel(TargetLanguage.EN);
        assertEquals(List.of("A1", "A2", "B1", "B2", "C1", "C2"), List.copyOf(enCounts.keySet()));
        assertEquals(24, enCounts.get("A1"));
        assertEquals(30, enCounts.get("A2"));
        assertEquals(32, enCounts.get("B1"));
        assertEquals(32, enCounts.get("B2"));
        assertEquals(28, enCounts.get("C1"));
        assertEquals(20, enCounts.get("C2"));
    }

    @Test
    void installPackIsIdempotentAndPreservesUserModifiedCards() {
        PackInstallResult first = curriculumService.installPack("pack_ja_n5_vocab");
        assertFalse(first.alreadyInstalled());
        assertTrue(first.importedCards() >= 15);
        assertEquals(0, first.skippedCards());

        // Chỉnh sửa một thẻ vừa cài đặt như người dùng thật
        List<Card> installedCards = container.getCardService().listCardsByDeck(first.deckId());
        assertEquals(first.importedCards(), installedCards.size());
        Card firstCard = installedCards.get(0);
        container.getCardService().editCard(
                firstCard.id(),
                firstCard.cardType(),
                firstCard.term(),
                firstCard.reading(),
                "Nghĩa tùy chỉnh của người dùng",
                firstCard.partOfSpeech(),
                firstCard.level(),
                firstCard.extraData(),
                "Ghi chú riêng"
        );

        // Cài đặt lại cùng gói phải trả về lũy đẳng, không tạo bộ thẻ mới và không ghi đè thẻ đã sửa
        PackInstallResult second = curriculumService.installPack("pack_ja_n5_vocab");
        assertTrue(second.alreadyInstalled());
        assertEquals(first.deckId(), second.deckId());
        assertEquals(0, second.importedCards());
        assertEquals(1, container.getDeckRepository().findAll().size());

        Card reloaded = container.getCardService().getCard(firstCard.id()).orElseThrow();
        assertEquals("Nghĩa tùy chỉnh của người dùng", reloaded.meaning());
        assertEquals("Ghi chú riêng", reloaded.notes());

        // Kiểm tra trạng thái live trong danh sách gói
        CurriculumPackStatus status = curriculumService.listCurriculumPacks(TargetLanguage.JA, "N5").get(0);
        assertTrue(status.installed());
        assertEquals(first.deckId(), status.installedDeckId());

        // Nếu người dùng xóa bộ thẻ đã cài, gói chuyển về chưa cài và có thể cài lại sạch sẽ
        container.getDeckService().deleteDeck(first.deckId());
        CurriculumPackStatus afterDelete = curriculumService.listCurriculumPacks(TargetLanguage.JA, "N5").get(0);
        assertFalse(afterDelete.installed());

        PackInstallResult reinstalled = curriculumService.installPack("pack_ja_n5_vocab");
        assertFalse(reinstalled.alreadyInstalled());
        assertNotEquals(first.deckId(), reinstalled.deckId());
        assertTrue(reinstalled.importedCards() >= 15);
    }

    @Test
    void installStarterPackIfEmptySeedsOnlyWhenDatabaseHasNoDecks() {
        List<PackInstallResult> seeded = curriculumService.installStarterPackIfEmpty();
        assertEquals(2, seeded.size());
        assertEquals(2, container.getDeckRepository().findAll().size());

        // Gọi lại lần hai không chèn thêm gì
        List<PackInstallResult> secondCall = curriculumService.installStarterPackIfEmpty();
        assertTrue(secondCall.isEmpty());
        assertEquals(2, container.getDeckRepository().findAll().size());
    }

    @Test
    void installStarterPackIfEmptyDoesNothingWhenUserAlreadyHasDeck() {
        container.getDeckService().createDeck(
                "User Custom Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, "My own deck");

        List<PackInstallResult> results = curriculumService.installStarterPackIfEmpty();
        assertTrue(results.isEmpty());
        assertEquals(1, container.getDeckRepository().findAll().size());
    }

    @Test
    void createGrammarCardFromPointStoresGrammarTypeExtraDataAndExamples() {
        Deck targetDeck = container.getDeckService().createDeck(
                "JLPT N3 Grammar", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N3, "Grammar deck");
        GrammarPoint point = curriculumService.findGrammarPointById("ja_n3_okage_de").orElseThrow();

        Card created = curriculumService.createGrammarCardFromPoint(targetDeck.id(), point, false);
        assertEquals(CardType.GRAMMAR, created.cardType());
        assertEquals(point.title(), created.term());
        assertEquals(point.pattern(), created.reading());
        assertEquals(point.summaryVi(), created.meaning());
        assertEquals(ProficiencyLevel.JLPT_N3, created.level());
        assertTrue(created.extraData().contains(point.pattern()));
        assertTrue(point.examples().size() >= 2);
        assertEquals(point.examples().size(), container.getCardService().getExamples(created.id()).size());
        assertEquals(2, container.getCardService().getMeanings(created.id()).size());
    }

    @Test
    void shouldValidateExpandedBuiltInPacksAndLoadPreviewCards() {
        List<CurriculumPackStatus> allPacks = curriculumService.listCurriculumPacks(null, null);
        assertEquals(11, allPacks.size());

        for (CurriculumPackStatus status : allPacks) {
            var pack = status.pack();
            assertTrue(pack.cardCount() >= 40,
                    "Expected >= 40 cards in catalog for " + pack.packId() + ", got " + pack.cardCount());

            var previews = curriculumService.loadPackCardsPreview(pack.packId());
            assertEquals(pack.cardCount(), previews.size(),
                    "Catalog cardCount must match parsed JSON cards for " + pack.packId());

            java.util.Set<String> uniqueTerms = new java.util.HashSet<>();
            for (var card : previews) {
                assertFalse(card.term().isBlank(), "Blank term in " + pack.packId());
                assertFalse(card.meaningVi().isBlank(), "Blank VI meaning for " + card.term() + " in " + pack.packId());
                assertFalse(card.meaningEn().isBlank(), "Blank EN meaning for " + card.term() + " in " + pack.packId());
                assertFalse(card.exampleSentence().isBlank(), "Blank example for " + card.term() + " in " + pack.packId());
                assertFalse(card.exampleTranslationVi().isBlank(),
                        "Blank VI example translation for " + card.term() + " in " + pack.packId());
                if (pack.language() == TargetLanguage.JA) {
                    assertFalse(card.exampleTranslationEn().isBlank(),
                            "Blank EN example translation for JA card " + card.term() + " in " + pack.packId());
                }
                assertTrue(uniqueTerms.add(card.term().trim().toLowerCase(java.util.Locale.ROOT)),
                        "Duplicate term " + card.term() + " in " + pack.packId());
            }
        }

        // Cài đặt gói JA N5 phải khử trùng lặp câu ví dụ (mỗi thẻ chỉ lưu 1 câu ví dụ thay vì 2 dòng trùng câu Nhật)
        PackInstallResult installed = curriculumService.installPack("pack_ja_n5_vocab");
        List<Card> installedCards = container.getCardService().listCardsByDeck(installed.deckId());
        assertEquals(45, installedCards.size());
        assertEquals(1, container.getCardService().getExamples(installedCards.getFirst().id()).size());

        // Tìm kiếm theo từ vựng bên trong gói phải khớp đúng gói chứa từ đó
        List<CurriculumPackStatus> byInnerWord = curriculumService.listCurriculumPacks(null, null, "学生");
        assertTrue(byInnerWord.stream().anyMatch(s -> "pack_ja_n5_vocab".equals(s.pack().packId())));
    }
}
