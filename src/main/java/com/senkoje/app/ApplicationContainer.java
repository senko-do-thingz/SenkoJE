package com.senkoje.app;

import com.senkoje.application.service.AnalyticsService;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.CurriculumLibraryService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.FolderService;
import com.senkoje.application.service.FsrsOptimizationService;
import com.senkoje.application.service.FsrsSchedulerProvider;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.ReviewService;
import com.senkoje.application.service.SentenceGeneratorService;
import com.senkoje.application.service.StatisticsService;
import com.senkoje.application.service.StudySessionService;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.conjugation.WordClassResolver;
import com.senkoje.domain.practice.ReadingNormalizer;
import com.senkoje.domain.repository.AppSettingRepository;
import com.senkoje.domain.repository.CardLearnProgressRepository;
import com.senkoje.domain.repository.CardRepository;
import com.senkoje.domain.repository.CurriculumPackRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.domain.repository.DictionaryOnlineCacheRepository;
import com.senkoje.domain.repository.DictionaryRepository;
import com.senkoje.domain.repository.FolderRepository;
import com.senkoje.domain.repository.FsrsParameterSetRepository;
import com.senkoje.domain.repository.KanjiCacheRepository;
import com.senkoje.domain.repository.PracticeSessionRepository;
import com.senkoje.domain.repository.RadicalProgressRepository;
import com.senkoje.domain.repository.ReviewLogRepository;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.domain.repository.ReviewTransactionRepository;
import com.senkoje.domain.repository.StatisticsRepository;
import com.senkoje.domain.repository.StudySessionRepository;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DeckValidator;
import com.senkoje.domain.service.FolderValidator;
import com.senkoje.infrastructure.backup.SqliteBackupService;
import com.senkoje.infrastructure.exporter.DeckJsonExporter;
import com.senkoje.infrastructure.exporter.VocabularyCsvExporter;
import com.senkoje.infrastructure.importer.AnkiApkgImporter;
import com.senkoje.infrastructure.importer.AtomicDeckImporter;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.VocabularyCsvImporter;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.curriculum.OfflineCurriculumDatasetLoader;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.dictionary.OnlineDictionaryApiClient;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.infrastructure.kanji.OfflineRadicalDatasetLoader;
import com.senkoje.infrastructure.kanji.OnlineKanjiApiClient;
import com.senkoje.infrastructure.nlp.EnglishTextTokenizer;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.JapaneseTokenizerService;
import com.senkoje.infrastructure.nlp.KuromojiWordClassResolver;
import com.senkoje.infrastructure.tts.BundledOfflineTtsProvider;
import com.senkoje.infrastructure.tts.SystemTtsProvider;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.UnsupportedTtsProvider;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.repository.SqliteCardLearnProgressRepository;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteCurriculumPackRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqliteDictionaryOnlineCacheRepository;
import com.senkoje.persistence.repository.SqliteDictionaryRepository;
import com.senkoje.persistence.repository.SqliteFolderRepository;
import com.senkoje.persistence.repository.SqliteFsrsParameterSetRepository;
import com.senkoje.persistence.repository.SqliteKanjiCacheRepository;
import com.senkoje.persistence.repository.SqlitePracticeSessionRepository;
import com.senkoje.persistence.repository.SqliteRadicalProgressRepository;
import com.senkoje.persistence.repository.SqliteReviewLogRepository;
import com.senkoje.persistence.repository.SqliteReviewStateRepository;
import com.senkoje.persistence.repository.SqliteReviewTransactionRepository;
import com.senkoje.persistence.repository.SqliteStatisticsRepository;
import com.senkoje.persistence.repository.SqliteStudySessionRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Bộ chứa phụ thuộc chính của ứng dụng desktop SenkoJE, kết nối toàn bộ tầng lưu trữ,
 * dịch vụ ứng dụng, lập lịch FSRS-6 và các trình quản lý giao diện bằng tiêm qua hàm khởi tạo.
 */
public class ApplicationContainer implements AutoCloseable {

    // Múi giờ chuẩn Việt Nam (UTC+7) cố định cho phiên bản v1.0 theo đặc tả hệ thống
    public static final ZoneId DEFAULT_TIMEZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final Clock clock;
    private final AppDataPathResolver pathResolver;
    private final SqliteConnectionManager connectionManager;
    private final DatabaseMigrator databaseMigrator;

    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final ReviewStateRepository reviewStateRepository;
    private final ReviewLogRepository reviewLogRepository;
    private final ReviewTransactionRepository reviewTransactionRepository;
    private final StudySessionRepository studySessionRepository;
    private final StatisticsRepository statisticsRepository;
    private final AppSettingRepository appSettingRepository;
    private final KanjiCacheRepository kanjiCacheRepository;
    private final DictionaryRepository dictionaryRepository;
    private final DictionaryOnlineCacheRepository dictionaryOnlineCacheRepository;
    private final CurriculumPackRepository curriculumPackRepository;
    private final RadicalProgressRepository radicalProgressRepository;
    private final PracticeSessionRepository practiceSessionRepository;
    private final CardLearnProgressRepository cardLearnProgressRepository;
    private final FolderRepository folderRepository;
    private final FsrsParameterSetRepository fsrsParameterSetRepository;

    private final DeckService deckService;
    private final FolderService folderService;
    private final CardService cardService;
    private final AppSettingsService appSettingsService;
    private final FsrsSchedulerProvider fsrsSchedulerProvider;
    private final FsrsOptimizationService fsrsOptimizationService;
    private final ReviewService reviewService;
    private final StudySessionService studySessionService;
    private final ReadingNormalizer readingNormalizer;
    private final PracticeSessionService practiceSessionService;
    private final AnalyticsService analyticsService;
    private final StatisticsService statisticsService;
    private final OfflineKanjiDatasetService offlineKanjiDatasetService;
    private final OnlineKanjiApiClient onlineKanjiApiClient;
    private final KanjiLookupService kanjiLookupService;
    private final OfflineDictionaryDatasetLoader offlineDictionaryDatasetLoader;
    private final OnlineDictionaryApiClient onlineDictionaryApiClient;
    private final DictionaryLookupService dictionaryLookupService;
    private final OfflineCurriculumDatasetLoader offlineCurriculumDatasetLoader;
    private final CurriculumLibraryService curriculumLibraryService;
    private final OfflineSentenceGeneratorDatasetLoader offlineSentenceGeneratorDatasetLoader;
    private final SentenceGeneratorService sentenceGeneratorService;
    private final OfflineRadicalDatasetLoader offlineRadicalDatasetLoader;
    private final RadicalService radicalService;

    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final TtsManager ttsManager;
    private final JapaneseTokenizerService japaneseTokenizerService;
    private final WordClassResolver wordClassResolver;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private final EnglishTextTokenizer englishTextTokenizer;

    private final SqliteBackupService sqliteBackupService;
    private final DeckJsonExporter deckJsonExporter;
    private final VocabularyCsvExporter vocabularyCsvExporter;
    private final DeckJsonImporter deckJsonImporter;
    private final VocabularyCsvImporter vocabularyCsvImporter;
    private final AtomicDeckImporter atomicDeckImporter;
    private final AnkiApkgImporter ankiApkgImporter;

    /**
     * Khởi tạo bộ chứa ứng dụng mặc định dùng đường dẫn dữ liệu chuẩn theo hệ điều hành và múi giờ Việt Nam.
     *
     * @return bộ chứa ứng dụng đã chạy di trú Flyway
     * @throws SQLException nếu di trú cơ sở dữ liệu thất bại
     */
    public static ApplicationContainer createDefault() throws SQLException {
        AppDataPathResolver resolver = new AppDataPathResolver();
        return createForDatabase(resolver.resolveDatabasePath(), resolver, Clock.system(DEFAULT_TIMEZONE));
    }

    /**
     * Khởi tạo bộ chứa ứng dụng cho một đường dẫn cơ sở dữ liệu cụ thể (hữu ích cho kiểm thử tích hợp UI).
     *
     * @param databasePath đường dẫn tệp SQLite
     * @param pathResolver bộ phân giải đường dẫn ứng dụng
     * @param clock nguồn đồng hồ và múi giờ của ứng dụng
     * @return bộ chứa ứng dụng đã sẵn sàng sử dụng
     * @throws SQLException nếu di trú cơ sở dữ liệu thất bại
     */
    public static ApplicationContainer createForDatabase(
            Path databasePath,
            AppDataPathResolver pathResolver,
            Clock clock
    ) throws SQLException {
        return new ApplicationContainer(databasePath, pathResolver, clock);
    }

    private ApplicationContainer(Path databasePath, AppDataPathResolver pathResolver, Clock clock) throws SQLException {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.pathResolver = Objects.requireNonNull(pathResolver, "pathResolver must not be null");
        this.connectionManager = new SqliteConnectionManager(databasePath);
        this.databaseMigrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                this.clock
        );
        // Chạy quy trình nâng cấp an toàn và di trú lược đồ Flyway trước khi đọc cấu hình ban đầu từ app_settings
        this.databaseMigrator.migrateSafely();

        this.deckRepository = new SqliteDeckRepository(connectionManager);
        this.cardRepository = new SqliteCardRepository(connectionManager);
        this.reviewStateRepository = new SqliteReviewStateRepository(connectionManager);
        this.reviewLogRepository = new SqliteReviewLogRepository(connectionManager);
        this.reviewTransactionRepository = new SqliteReviewTransactionRepository(connectionManager);
        this.studySessionRepository = new SqliteStudySessionRepository(connectionManager);
        this.statisticsRepository = new SqliteStatisticsRepository(connectionManager);
        this.appSettingRepository = new SqliteAppSettingRepository(connectionManager);
        this.kanjiCacheRepository = new SqliteKanjiCacheRepository(connectionManager);
        this.dictionaryRepository = new SqliteDictionaryRepository(connectionManager);
        this.dictionaryOnlineCacheRepository = new SqliteDictionaryOnlineCacheRepository(connectionManager);
        this.curriculumPackRepository = new SqliteCurriculumPackRepository(connectionManager);
        this.radicalProgressRepository = new SqliteRadicalProgressRepository(connectionManager);
        this.practiceSessionRepository = new SqlitePracticeSessionRepository(connectionManager);
        this.cardLearnProgressRepository = new SqliteCardLearnProgressRepository(connectionManager);
        this.fsrsParameterSetRepository = new SqliteFsrsParameterSetRepository(connectionManager);

        DeckValidator deckValidator = new DeckValidator();
        DeckSettingsValidator deckSettingsValidator = new DeckSettingsValidator();
        CardValidator cardValidator = new CardValidator();
        // Nhà cung cấp bộ lập lịch FSRS-6 cá nhân hóa theo từng ngôn ngữ học (JA/EN) kèm bộ đệm có thể làm mới nóng
        this.fsrsSchedulerProvider = new FsrsSchedulerProvider(fsrsParameterSetRepository, this.clock);
        this.fsrsOptimizationService = new FsrsOptimizationService(
                fsrsParameterSetRepository,
                fsrsSchedulerProvider,
                this.clock
        );

        this.deckService = new DeckService(deckRepository, deckValidator, deckSettingsValidator, this.clock);
        this.cardService = new CardService(cardRepository, cardValidator, this.clock);
        this.appSettingsService = new AppSettingsService(appSettingRepository, this.clock);
        this.reviewService = new ReviewService(
                cardRepository,
                deckRepository,
                reviewStateRepository,
                reviewLogRepository,
                reviewTransactionRepository,
                fsrsSchedulerProvider,
                this.clock
        );
        this.studySessionService = new StudySessionService(
                reviewService,
                cardService,
                deckService,
                studySessionRepository,
                this.clock
        );
        this.readingNormalizer = PracticeSessionService.createDefaultReadingNormalizer();
        this.practiceSessionService = new PracticeSessionService(
                deckRepository,
                cardRepository,
                reviewStateRepository,
                cardLearnProgressRepository,
                practiceSessionRepository,
                dictionaryRepository,
                reviewService,
                this.readingNormalizer,
                this.clock
        );
        this.analyticsService = new AnalyticsService(
                deckRepository,
                cardRepository,
                reviewStateRepository,
                reviewLogRepository,
                studySessionRepository,
                practiceSessionRepository,
                this.clock
        );
        this.statisticsService = new StatisticsService(
                statisticsRepository,
                fsrsSchedulerProvider,
                this.clock
        );
        // Dùng chung một thể hiện OfflineRadicalDatasetLoader cho cả OfflineKanjiDatasetService và RadicalService
        this.offlineRadicalDatasetLoader = new OfflineRadicalDatasetLoader();
        // Dịch vụ từ điển Kanji ưu tiên ngoại tuyến kèm tùy chọn gọi API trực tuyến và lưu đệm SQLite
        this.offlineKanjiDatasetService = new OfflineKanjiDatasetService(this.offlineRadicalDatasetLoader);
        this.onlineKanjiApiClient = new OnlineKanjiApiClient(this.clock);
        this.kanjiLookupService = new KanjiLookupService(
                kanjiCacheRepository,
                offlineKanjiDatasetService,
                onlineKanjiApiClient,
                appSettingsService,
                this.clock
        );
        // Dịch vụ từ điển song ngữ ngoại tuyến kèm bộ nhớ đệm và tra cứu trực tuyến tùy chọn (mặc định tắt)
        this.offlineDictionaryDatasetLoader = new OfflineDictionaryDatasetLoader();
        this.onlineDictionaryApiClient = new OnlineDictionaryApiClient();
        this.dictionaryLookupService = new DictionaryLookupService(
                dictionaryRepository,
                offlineDictionaryDatasetLoader,
                dictionaryOnlineCacheRepository,
                onlineDictionaryApiClient,
                appSettingsService,
                this.clock
        );

        this.localizationManager = new LocalizationManager(appSettingsService);
        this.themeManager = new ThemeManager(appSettingsService);
        this.backgroundTaskExecutor = new BackgroundTaskExecutor();
        this.ttsManager = new TtsManager(
                appSettingsService,
                new SystemTtsProvider(),
                new BundledOfflineTtsProvider(this.pathResolver.resolveAppDataDirectory().resolve("voices")),
                new UnsupportedTtsProvider()
        );
        // Khởi tạo dịch vụ Kuromoji ở chế độ tải lười, không nạp từ điển ngay lúc khởi động ứng dụng
        this.japaneseTokenizerService = new JapaneseTokenizerService();
        this.wordClassResolver = new KuromojiWordClassResolver(this.japaneseTokenizerService);
        this.furiganaSegmentBuilder = new FuriganaSegmentBuilder();
        this.englishTextTokenizer = new EnglishTextTokenizer();

        this.sqliteBackupService = new SqliteBackupService(this.connectionManager, this.clock);
        this.deckJsonExporter = new DeckJsonExporter(this.clock);
        this.vocabularyCsvExporter = new VocabularyCsvExporter();
        this.deckJsonImporter = new DeckJsonImporter(this.clock);
        this.vocabularyCsvImporter = new VocabularyCsvImporter();
        this.atomicDeckImporter = new AtomicDeckImporter(this.connectionManager, this.clock);
        this.ankiApkgImporter = new AnkiApkgImporter(this.clock);

        // Dịch vụ thư viện lý thuyết ngữ pháp và gói học liệu tích hợp ngoại tuyến (không tự chèn bộ thẻ ngầm)
        this.offlineCurriculumDatasetLoader = new OfflineCurriculumDatasetLoader();
        this.curriculumLibraryService = new CurriculumLibraryService(
                this.offlineCurriculumDatasetLoader,
                this.curriculumPackRepository,
                this.deckRepository,
                this.cardService,
                this.deckJsonImporter,
                this.atomicDeckImporter,
                this.clock
        );
        // Dịch vụ sinh câu ví dụ ngoại tuyến tái sử dụng bộ nạp từ điển, ngữ pháp và căn chỉnh Furigana sẵn có
        this.offlineSentenceGeneratorDatasetLoader = new OfflineSentenceGeneratorDatasetLoader(
                this.offlineDictionaryDatasetLoader,
                this.offlineCurriculumDatasetLoader,
                new Conjugator()
        );
        this.sentenceGeneratorService = new SentenceGeneratorService(
                this.offlineSentenceGeneratorDatasetLoader,
                this.furiganaSegmentBuilder
        );
        // Dịch vụ 214 bộ thủ Khang Hy ngoại tuyến kèm lưu tiến độ trong SQLite (dùng lại bộ nạp chung)
        this.radicalService = new RadicalService(
                this.offlineRadicalDatasetLoader,
                this.radicalProgressRepository,
                this.clock
        );
        // Kho lưu trữ và dịch vụ thư mục bộ thẻ nhiều-nhiều (V13) tách biệt ngôn ngữ JA/EN
        this.folderRepository = new SqliteFolderRepository(connectionManager);
        this.folderService = new FolderService(
                this.folderRepository,
                this.deckRepository,
                new FolderValidator(),
                this.clock
        );
    }

    public Clock getClock() {
        return clock;
    }

    public AppDataPathResolver getPathResolver() {
        return pathResolver;
    }

    public SqliteConnectionManager getConnectionManager() {
        return connectionManager;
    }

    public DeckService getDeckService() {
        return deckService;
    }

    public FolderService getFolderService() {
        return folderService;
    }

    public CardService getCardService() {
        return cardService;
    }

    public AppSettingsService getAppSettingsService() {
        return appSettingsService;
    }

    public ReviewService getReviewService() {
        return reviewService;
    }

    public FsrsParameterSetRepository getFsrsParameterSetRepository() {
        return fsrsParameterSetRepository;
    }

    public FsrsSchedulerProvider getFsrsSchedulerProvider() {
        return fsrsSchedulerProvider;
    }

    public FsrsOptimizationService getFsrsOptimizationService() {
        return fsrsOptimizationService;
    }

    public StudySessionService getStudySessionService() {
        return studySessionService;
    }

    public ReadingNormalizer getReadingNormalizer() {
        return readingNormalizer;
    }

    public PracticeSessionService getPracticeSessionService() {
        return practiceSessionService;
    }

    public AnalyticsService getAnalyticsService() {
        return analyticsService;
    }

    public StatisticsService getStatisticsService() {
        return statisticsService;
    }

    public StatisticsRepository getStatisticsRepository() {
        return statisticsRepository;
    }

    public DeckRepository getDeckRepository() {
        return deckRepository;
    }

    public FolderRepository getFolderRepository() {
        return folderRepository;
    }

    public CardRepository getCardRepository() {
        return cardRepository;
    }

    public ReviewStateRepository getReviewStateRepository() {
        return reviewStateRepository;
    }

    public ReviewLogRepository getReviewLogRepository() {
        return reviewLogRepository;
    }

    public StudySessionRepository getStudySessionRepository() {
        return studySessionRepository;
    }

    public LocalizationManager getLocalizationManager() {
        return localizationManager;
    }

    public ThemeManager getThemeManager() {
        return themeManager;
    }

    public BackgroundTaskExecutor getBackgroundTaskExecutor() {
        return backgroundTaskExecutor;
    }

    public TtsManager getTtsManager() {
        return ttsManager;
    }

    public JapaneseTokenizerService getJapaneseTokenizerService() {
        return japaneseTokenizerService;
    }

    public WordClassResolver getWordClassResolver() {
        return wordClassResolver;
    }

    public FuriganaSegmentBuilder getFuriganaSegmentBuilder() {
        return furiganaSegmentBuilder;
    }

    public EnglishTextTokenizer getEnglishTextTokenizer() {
        return englishTextTokenizer;
    }

    public SqliteBackupService getSqliteBackupService() {
        return sqliteBackupService;
    }

    public DeckJsonExporter getDeckJsonExporter() {
        return deckJsonExporter;
    }

    public VocabularyCsvExporter getVocabularyCsvExporter() {
        return vocabularyCsvExporter;
    }

    public DeckJsonImporter getDeckJsonImporter() {
        return deckJsonImporter;
    }

    public VocabularyCsvImporter getVocabularyCsvImporter() {
        return vocabularyCsvImporter;
    }

    public AtomicDeckImporter getAtomicDeckImporter() {
        return atomicDeckImporter;
    }

    public AnkiApkgImporter getAnkiApkgImporter() {
        return ankiApkgImporter;
    }

    public KanjiCacheRepository getKanjiCacheRepository() {
        return kanjiCacheRepository;
    }

    public OfflineKanjiDatasetService getOfflineKanjiDatasetService() {
        return offlineKanjiDatasetService;
    }

    public KanjiLookupService getKanjiLookupService() {
        return kanjiLookupService;
    }

    public DictionaryRepository getDictionaryRepository() {
        return dictionaryRepository;
    }

    public DictionaryOnlineCacheRepository getDictionaryOnlineCacheRepository() {
        return dictionaryOnlineCacheRepository;
    }

    public OfflineDictionaryDatasetLoader getOfflineDictionaryDatasetLoader() {
        return offlineDictionaryDatasetLoader;
    }

    public OnlineDictionaryApiClient getOnlineDictionaryApiClient() {
        return onlineDictionaryApiClient;
    }

    public DictionaryLookupService getDictionaryLookupService() {
        return dictionaryLookupService;
    }

    public CurriculumPackRepository getCurriculumPackRepository() {
        return curriculumPackRepository;
    }

    public OfflineCurriculumDatasetLoader getOfflineCurriculumDatasetLoader() {
        return offlineCurriculumDatasetLoader;
    }

    public CurriculumLibraryService getCurriculumLibraryService() {
        return curriculumLibraryService;
    }

    public SentenceGeneratorService getSentenceGeneratorService() {
        return sentenceGeneratorService;
    }

    public RadicalProgressRepository getRadicalProgressRepository() {
        return radicalProgressRepository;
    }

    public PracticeSessionRepository getPracticeSessionRepository() {
        return practiceSessionRepository;
    }

    public CardLearnProgressRepository getCardLearnProgressRepository() {
        return cardLearnProgressRepository;
    }

    public OfflineRadicalDatasetLoader getOfflineRadicalDatasetLoader() {
        return offlineRadicalDatasetLoader;
    }

    public RadicalService getRadicalService() {
        return radicalService;
    }

    @Override
    public void close() {
        try {
            ttsManager.close();
        } catch (RuntimeException ignored) {
            // Đảm bảo trình thực thi nền luôn được đóng ngay cả khi giải phóng TTS gặp lỗi
        }
        backgroundTaskExecutor.close();
    }
}
