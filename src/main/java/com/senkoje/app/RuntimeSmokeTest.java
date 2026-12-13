package com.senkoje.app;

import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Kiểm tra khởi chạy nhanh (smoke test) cho ảnh runtime jlink ở chế độ không cần màn hình đồ họa.
 * Xác minh SQLite, Flyway, Kuromoji IPADIC, Jackson, Apache Commons CSV và bộ mã ký tự tiếng Nhật.
 */
public final class RuntimeSmokeTest {

    public static final String SMOKE_TEST_ARG = "--smoke-test";

    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeSmokeTest.class);

    private RuntimeSmokeTest() {
    }

    /**
     * Thực thi kiểm tra toàn bộ các thành phần cốt lõi trên một thư mục tạm và dọn dẹp sạch sau khi hoàn tất.
     *
     * @throws IOException nếu không thể tạo hoặc xử lý tệp tạm
     * @throws SQLException nếu khởi tạo SQLite hoặc di trú Flyway thất bại
     */
    public static void run() throws IOException, SQLException {
        Path tempRoot = Files.createTempDirectory("senkoje-smoke-");
        try {
            // Đảm bảo thư mục nhật ký trỏ vào thư mục tạm để không ghi vào dữ liệu người dùng thật
            System.setProperty(
                    AppDataPathResolver.LOG_DIR_SYSTEM_PROPERTY,
                    tempRoot.resolve("logs").toAbsolutePath().toString()
            );

            // Bước 1: Kiểm tra bộ mã ký tự tiếng Nhật Shift_JIS (thuộc mô-đun jdk.charsets)
            Charset shiftJis = Charset.forName("Shift_JIS");
            byte[] encoded = "日本語".getBytes(shiftJis);
            String decoded = new String(encoded, shiftJis);
            if (!"日本語".equals(decoded)) {
                throw new IllegalStateException("Shift_JIS charset round-trip verification failed");
            }

            // Bước 2: Khởi tạo ApplicationContainer với cơ sở dữ liệu SQLite tạm và chạy di trú Flyway
            Path dbPath = tempRoot.resolve("senkoje-smoke.db");
            AppDataPathResolver pathResolver = new AppDataPathResolver(
                    System.getProperty("os.name", "Linux"),
                    tempRoot.toAbsolutePath().toString(),
                    tempRoot.toAbsolutePath().toString()
            );

            try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                    dbPath,
                    pathResolver,
                    Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
            )) {
                // Bước 3: Kiểm tra PRAGMA integrity_check của SQLite
                verifyIntegrityCheck(container);

                // Bước 4: Kiểm tra tạo và đọc bộ thẻ qua tầng dịch vụ và lưu trữ
                Deck createdDeck = container.getDeckService().createDeck(
                        "Smoke Test Deck",
                        TargetLanguage.JA,
                        DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5,
                        "Runtime verification deck"
                );
                if (createdDeck.id() == null || container.getDeckService().listAllDecks().isEmpty()) {
                    throw new IllegalStateException("Deck persistence verification failed");
                }
                DeckSettings settings = container.getDeckService()
                        .getDeckSettings(createdDeck.id())
                        .orElseThrow(() -> new IllegalStateException("Deck settings missing"));

                // Bước 5: Kiểm tra bộ phân tích hình thái tiếng Nhật Kuromoji IPADIC ngoại tuyến
                List<JapaneseToken> tokens = container.getJapaneseTokenizerService().tokenize("日本語を勉強します");
                if (tokens.isEmpty()) {
                    throw new IllegalStateException("Kuromoji tokenization returned no tokens");
                }

                // Bước 6: Kiểm tra tuần tự hóa JSON (Jackson) và CSV (Apache Commons CSV)
                Path jsonPath = tempRoot.resolve("smoke-deck.json");
                container.getDeckJsonExporter().exportDeck(createdDeck, settings, List.of(), jsonPath);
                if (!Files.exists(jsonPath) || Files.readString(jsonPath, StandardCharsets.UTF_8).isBlank()) {
                    throw new IllegalStateException("JSON export verification failed");
                }

                Path csvPath = tempRoot.resolve("smoke-deck.csv");
                container.getVocabularyCsvExporter().exportCards(List.of(), csvPath);
                if (!Files.exists(csvPath)) {
                    throw new IllegalStateException("CSV export verification failed");
                }

                // Bước 7: Kiểm tra tra cứu chữ Hán ngoại tuyến và mô-đun java.net.http / TLS trong runtime jlink
                KanjiInfo sunKanji = container.getKanjiLookupService().lookup("日")
                        .orElseThrow(() -> new IllegalStateException("Offline kanji dataset lookup failed"));
                if (sunKanji.strokes() != 4 || sunKanji.source() != KanjiDataSource.OFFLINE_DATASET) {
                    throw new IllegalStateException("Unexpected offline kanji lookup result: " + sunKanji);
                }
                try {
                    Class.forName("java.net.http.HttpClient");
                } catch (ClassNotFoundException exception) {
                    throw new IllegalStateException("java.net.http module missing from jlink runtime", exception);
                }
            }

            LOGGER.info("SenkoJE runtime smoke test passed successfully");
            System.out.println("SenkoJE runtime smoke test passed.");
        } finally {
            deleteRecursivelyQuietly(tempRoot);
        }
    }

    private static void verifyIntegrityCheck(ApplicationContainer container) throws SQLException {
        try (Connection connection = container.getConnectionManager().openConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA integrity_check")) {
            if (!rs.next() || !"ok".equalsIgnoreCase(rs.getString(1))) {
                throw new SQLException("SQLite integrity_check failed during runtime smoke test");
            }
        }
    }

    private static void deleteRecursivelyQuietly(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
