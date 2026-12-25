package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.service.RadicalService.RadicalDashboardSummary;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.application.service.RadicalService.RadicalQuery;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalPosition;
import com.senkoje.infrastructure.kanji.OfflineRadicalDatasetLoader;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteRadicalProgressRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho RadicalService với cơ sở dữ liệu SQLite thực và bản di trú Flyway V10.
 */
class RadicalServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldFilterRadicalsByCategoryPositionStrokeStatusAndMultilingualSearch() throws Exception {
        RadicalService service = createService(tempDir.resolve("radicals-filter.db"), Instant.parse("2026-12-19T08:00:00Z"));

        assertEquals(214, service.listAllRadicals().size());

        // Lọc theo chủ đề Thiên nhiên & Thời tiết
        List<RadicalItem> nature = service.queryRadicals(
                new RadicalQuery(RadicalCategory.NATURE_WEATHER, null, null, null, false, ""));
        assertFalse(nature.isEmpty());
        assertTrue(nature.stream().allMatch(item -> item.radical().category() == RadicalCategory.NATURE_WEATHER));

        // Lọc theo vị trí Hen (bên trái)
        List<RadicalItem> hen = service.queryRadicals(
                new RadicalQuery(null, RadicalPosition.HEN, null, null, false, ""));
        assertFalse(hen.isEmpty());
        assertTrue(hen.stream().allMatch(item -> item.radical().position() == RadicalPosition.HEN));

        // Lọc theo số nét (4 nét)
        List<RadicalItem> fourStrokes = service.queryRadicals(
                new RadicalQuery(null, null, 4, null, false, ""));
        assertFalse(fourStrokes.isEmpty());
        assertTrue(fourStrokes.stream().allMatch(item -> item.radical().strokeCount() == 4));

        // Tìm kiếm theo ký tự biến thể 氵, Hán-Việt không dấu "thuy", nghĩa tiếng Anh "water", số thứ tự "85"
        assertTrue(service.queryRadicals(new RadicalQuery(null, null, null, null, false, "氵"))
                .stream().anyMatch(item -> item.radical().number() == 85));
        assertTrue(service.queryRadicals(new RadicalQuery(null, null, null, null, false, "thuy"))
                .stream().anyMatch(item -> item.radical().number() == 85));
        assertTrue(service.queryRadicals(new RadicalQuery(null, null, null, null, false, "water"))
                .stream().anyMatch(item -> item.radical().number() == 85));
        assertTrue(service.queryRadicals(new RadicalQuery(null, null, null, null, false, "85"))
                .stream().anyMatch(item -> item.radical().number() == 85));
    }

    @Test
    void shouldPersistMasteryMetricsAndTrackUpToSixRecentRadicals() throws Exception {
        Path dbPath = tempDir.resolve("radicals-progress.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(connectionManager).migrate();
        OfflineRadicalDatasetLoader loader = new OfflineRadicalDatasetLoader();
        SqliteRadicalProgressRepository repo = new SqliteRadicalProgressRepository(connectionManager);

        MutableClock mutableClock = new MutableClock(Instant.parse("2026-12-19T08:00:00Z"));
        RadicalService service = new RadicalService(loader, repo, mutableClock);

        // Cập nhật trạng thái một số bộ thủ
        service.setStatus(85, RadicalMasteryStatus.MASTERED);
        mutableClock.plusSeconds(10);
        service.setStatus(75, RadicalMasteryStatus.MASTERED);
        mutableClock.plusSeconds(10);
        service.setStatus(9, RadicalMasteryStatus.LEARNING);
        mutableClock.plusSeconds(10);

        // Chuyển vòng trạng thái của bộ #30: UNLEARNED -> LEARNING -> MASTERED
        assertEquals(RadicalMasteryStatus.LEARNING, service.toggleStatus(30).status());
        mutableClock.plusSeconds(10);
        assertEquals(RadicalMasteryStatus.MASTERED, service.toggleStatus(30).status());

        // Ghi nhận 8 lượt mở xem khác nhau để kiểm tra giới hạn 6 mục gần nhất theo thứ tự mới nhất trước
        int[] viewedOrder = {1, 9, 30, 61, 75, 85, 86, 149};
        for (int num : viewedOrder) {
            mutableClock.plusSeconds(5);
            service.recordViewed(num);
        }

        RadicalDashboardSummary summary = service.getDashboardSummary();
        assertEquals(214, summary.totalCount());
        assertEquals(3, summary.masteredCount());
        assertEquals(1, summary.learningCount());
        assertEquals(210, summary.unlearnedCount());
        assertEquals(6, summary.categories().size());
        assertEquals(6, summary.recentRadicals().size());
        assertEquals(149, summary.recentRadicals().getFirst().radical().number());
        assertEquals(30, summary.recentRadicals().getLast().radical().number());

        // Lọc theo trạng thái MASTERED trả về đúng 3 bộ thủ và LEARNING trả về đúng 1 bộ thủ
        List<RadicalItem> mastered = service.queryRadicals(
                new RadicalQuery(null, null, null, RadicalMasteryStatus.MASTERED, false, ""));
        assertEquals(3, mastered.size());
        List<RadicalItem> learning = service.queryRadicals(
                new RadicalQuery(null, null, null, RadicalMasteryStatus.LEARNING, false, ""));
        assertEquals(1, learning.size());
        assertEquals(9, learning.getFirst().radical().number());
    }

    @Test
    void shouldFilterStandaloneAndCommonMilestoneRadicalsAndSupportSingleSnapshotQueries() throws Exception {
        RadicalService service = createService(
                tempDir.resolve("radicals-filters-snapshot.db"), Instant.parse("2026-12-19T10:00:00Z"));

        // Kiểm tra bộ lọc vị trí STANDALONE trả về đúng 40 bộ thủ đứng độc lập
        List<RadicalItem> standalone = service.queryRadicals(
                new RadicalQuery(null, RadicalPosition.STANDALONE, null, null, false, ""));
        assertEquals(40, standalone.size(), "Phải có đúng 40 bộ thủ vị trí STANDALONE");
        assertTrue(standalone.stream().allMatch(item -> item.radical().position() == RadicalPosition.STANDALONE));

        // Kiểm tra bộ lọc commonOnly khớp chính xác mục tiêu commonMilestoneTarget (59 bộ phổ biến)
        List<RadicalItem> commonRadicals = service.queryRadicals(
                new RadicalQuery(null, null, null, null, true, ""));
        RadicalDashboardSummary summary = service.getDashboardSummary();
        assertEquals(59, commonRadicals.size(), "Phải có đúng 59 bộ thủ phổ biến");
        assertEquals(commonRadicals.size(), summary.commonMilestoneTarget(),
                "commonMilestoneTarget phải khớp chính xác tổng số bộ phổ biến trong bộ dữ liệu");

        // Kiểm tra truy vấn gộp một bản chụp duy nhất
        service.setStatus(commonRadicals.getFirst().radical().number(), RadicalMasteryStatus.LEARNING);
        RadicalService.StudyQuerySnapshot studySnapshot = service.queryStudySnapshot(
                new RadicalQuery(null, null, null, RadicalMasteryStatus.LEARNING, true, ""),
                new RadicalQuery(null, null, null, null, true, "")
        );
        assertEquals(1, studySnapshot.studyItems().size());
        assertEquals(59, studySnapshot.groupItems().size());

        RadicalService.FullStudySnapshot fullSnapshot = service.loadFullSnapshot(
                new RadicalQuery(null, RadicalPosition.STANDALONE, null, null, false, ""),
                null,
                commonRadicals.getFirst().radical().number()
        );
        assertEquals(1, fullSnapshot.summary().learningCount());
        assertEquals(40, fullSnapshot.studyItems().size());
        assertTrue(fullSnapshot.groupItems().isEmpty());
        assertEquals(RadicalMasteryStatus.LEARNING, fullSnapshot.refreshedSelected().status());
    }

    @Test
    void shouldBatchMarkStrokeGroupAndSyncDashboardMetricsAndReset() throws Exception {
        RadicalService service = createService(tempDir.resolve("radicals-batch.db"), Instant.parse("2026-12-19T09:00:00Z"));

        List<RadicalItem> oneStroke = service.queryRadicals(new RadicalQuery(null, null, 1, null, false, ""));
        assertEquals(6, oneStroke.size(), "Phải có đúng 6 bộ thủ 1 nét");
        List<Integer> oneStrokeNumbers = oneStroke.stream().map(item -> item.radical().number()).toList();

        // Đánh dấu hàng loạt cả 6 bộ 1 nét là đã thuộc
        service.markBatchStatus(oneStrokeNumbers, RadicalMasteryStatus.MASTERED);
        RadicalDashboardSummary afterMark = service.getDashboardSummary();
        assertEquals(6, afterMark.masteredCount());
        assertEquals(208, afterMark.unlearnedCount());
        int sumCategoryMastered = afterMark.categories().stream()
                .mapToInt(RadicalService.RadicalCategorySummary::masteredCount)
                .sum();
        assertEquals(6, sumCategoryMastered, "Tổng số bộ đã học theo 6 chủ đề phải khớp chính xác 6");
        assertTrue(service.queryRadicals(new RadicalQuery(null, null, 1, null, false, ""))
                .stream().allMatch(item -> item.status() == RadicalMasteryStatus.MASTERED));

        // Đặt lại cả nhóm 1 nét về chưa học
        service.markBatchStatus(oneStrokeNumbers, RadicalMasteryStatus.UNLEARNED);
        RadicalDashboardSummary afterReset = service.getDashboardSummary();
        assertEquals(0, afterReset.masteredCount());
        assertEquals(214, afterReset.unlearnedCount());
        int sumCategoryAfterReset = afterReset.categories().stream()
                .mapToInt(RadicalService.RadicalCategorySummary::masteredCount)
                .sum();
        assertEquals(0, sumCategoryAfterReset, "Tổng số bộ đã học theo 6 chủ đề phải quay về 0 sau khi đặt lại");
    }

    @Test
    void shouldLookupRadicalsBySymbolVariantAndNumberAndExtractPrimaryKanaReading() throws Exception {
        RadicalService service = createService(
                tempDir.resolve("radicals-lookup-glyph.db"), Instant.parse("2026-12-19T11:00:00Z"));

        RadicalItem bySymbol = service.findBySymbolOrVariant("水").orElseThrow();
        assertEquals(85, bySymbol.radical().number());
        assertEquals("みず", bySymbol.radical().primaryJapaneseKanaReading());

        RadicalItem byVariant = service.findBySymbolOrVariant("氵").orElseThrow();
        assertEquals(85, byVariant.radical().number());

        RadicalItem grassVariant = service.findBySymbolOrVariant("艹").orElseThrow();
        assertEquals(140, grassVariant.radical().number());

        RadicalItem byNumber = service.findByNumber(75).orElseThrow();
        assertEquals("木", byNumber.radical().symbol());
        assertTrue(service.findBySymbolOrVariant("not-a-radical").isEmpty());
    }

    private RadicalService createService(Path dbPath, Instant fixedInstant) throws Exception {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(connectionManager).migrate();
        return new RadicalService(
                new OfflineRadicalDatasetLoader(),
                new SqliteRadicalProgressRepository(connectionManager),
                Clock.fixed(fixedInstant, ZoneOffset.UTC)
        );
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void plusSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
