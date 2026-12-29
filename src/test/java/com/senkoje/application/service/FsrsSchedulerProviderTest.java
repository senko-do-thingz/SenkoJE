package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.FsrsScheduler;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteFsrsParameterSetRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử đơn vị và tích hợp cho {@link FsrsSchedulerProvider}:
 * xác minh bộ đệm theo từng ngôn ngữ JA/EN, rơi về mặc định an toàn, xóa bộ đệm tức thì và bộ điều hợp cố định.
 */
class FsrsSchedulerProviderTest {

    @TempDir
    Path tempDir;

    private Clock fixedClock;
    private Instant baseTime;
    private SqliteFsrsParameterSetRepository repository;
    private FsrsSchedulerProvider provider;

    @BeforeEach
    void setUp() throws SQLException {
        baseTime = Instant.parse("2026-05-01T10:00:00Z");
        fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("scheduler-provider.db"));
        new DatabaseMigrator(manager).migrate();
        repository = new SqliteFsrsParameterSetRepository(manager);
        provider = new FsrsSchedulerProvider(repository, fixedClock);
    }

    @Test
    void shouldFallbackToDefaultsAndCachePerLanguageIndependently() {
        FsrsScheduler jaFirst = provider.getScheduler(TargetLanguage.JA);
        FsrsScheduler jaSecond = provider.getScheduler(TargetLanguage.JA);
        FsrsScheduler enFirst = provider.getScheduler(TargetLanguage.EN);
        FsrsScheduler nullFallback = provider.getScheduler(null);

        assertSame(jaFirst, jaSecond, "Repeated lookups for JA must return the same cached scheduler");
        assertNotSame(jaFirst, enFirst, "JA and EN must maintain separate cached schedulers");
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, jaFirst.parameters().parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, enFirst.parameters().parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, nullFallback.parameters().parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, provider.getActiveParameterVersion(null));
    }

    @Test
    void shouldReloadOnlyInvalidatedLanguageWithoutAffectingOtherLanguage() {
        FsrsScheduler initialJa = provider.getScheduler(TargetLanguage.JA);
        FsrsScheduler initialEn = provider.getScheduler(TargetLanguage.EN);

        double[] customJaWeights = FsrsParameters.defaults().weightsCopy();
        customJaWeights[0] = 0.55;
        customJaWeights[20] = 0.22;
        FsrsParameterSet savedJa = repository.insert(new FsrsParameterSet(
                null,
                TargetLanguage.JA,
                "fsrs-6-user-ja-20260501100000",
                customJaWeights,
                Source.OPTIMIZED,
                1200,
                120,
                0.45,
                0.40,
                0.06,
                0.04,
                false,
                baseTime
        ));
        repository.activate(savedJa.id());

        // Trước khi hủy bộ đệm, JA vẫn trả về thể hiện cũ trong cache
        assertSame(initialJa, provider.getScheduler(TargetLanguage.JA));

        // Hủy riêng bộ đệm JA: JA nạp tham số mới còn EN giữ nguyên thể hiện cũ
        provider.invalidate(TargetLanguage.JA);
        FsrsScheduler updatedJa = provider.getScheduler(TargetLanguage.JA);
        assertNotSame(initialJa, updatedJa);
        assertEquals("fsrs-6-user-ja-20260501100000", updatedJa.parameters().parameterVersion());
        assertEquals(0.55, updatedJa.parameters().weight(0), 1e-12);
        assertEquals(0.22, updatedJa.parameters().weight(20), 1e-12);
        assertSame(initialEn, provider.getScheduler(TargetLanguage.EN));

        // Hủy toàn bộ bộ đệm sau khi đặt lại JA về mặc định
        repository.deactivateAllForLanguage(TargetLanguage.JA);
        provider.invalidateAll();
        FsrsScheduler resetJa = provider.getScheduler(TargetLanguage.JA);
        FsrsScheduler reloadedEn = provider.getScheduler(TargetLanguage.EN);
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, resetJa.parameters().parameterVersion());
        assertNotSame(initialEn, reloadedEn);
    }

    @Test
    void shouldAdaptFixedSchedulerForBackwardCompatibleCallers() {
        double[] weights = FsrsParameters.defaults().weightsCopy();
        weights[2] = 3.5;
        FsrsScheduler fixedScheduler = new FsrsScheduler(
                FsrsParameters.of("fsrs-6-fixed-test", weights),
                fixedClock
        );
        FsrsSchedulerProvider fixedProvider = FsrsSchedulerProvider.fixed(fixedScheduler);

        assertSame(fixedScheduler, fixedProvider.getScheduler(TargetLanguage.JA));
        assertSame(fixedScheduler, fixedProvider.getScheduler(TargetLanguage.EN));
        assertSame(fixedScheduler, fixedProvider.getScheduler(null));
        assertEquals("fsrs-6-fixed-test", fixedProvider.getActiveParameterVersion(TargetLanguage.JA));

        // Các lệnh hủy bộ đệm trên bộ điều hợp cố định không gây lỗi và vẫn giữ nguyên bộ lập lịch cố định
        fixedProvider.invalidate(TargetLanguage.JA);
        fixedProvider.invalidateAll();
        assertSame(fixedScheduler, fixedProvider.getScheduler(TargetLanguage.JA));
    }
}
