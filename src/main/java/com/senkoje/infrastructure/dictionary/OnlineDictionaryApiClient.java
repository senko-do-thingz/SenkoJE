package com.senkoje.infrastructure.dictionary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Trình khách HTTP tùy chọn (opt-in) dùng java.net.http.HttpClient để tra cứu bổ sung từ điển trực tuyến:
 * - Tiếng Nhật (JA): Jisho.org public API (https://jisho.org/api/v1/search/words)
 * - Tiếng Anh (EN): Free Dictionary API (https://api.dictionaryapi.dev/api/v2/entries/en/)
 * Không bao giờ tự động gọi mạng nếu chưa được người dùng bật tùy chọn trong Cài đặt.
 */
public class OnlineDictionaryApiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(OnlineDictionaryApiClient.class);

    public static final String DEFAULT_JISHO_BASE_URL = "https://jisho.org/api/v1/search/words?keyword=";
    public static final String DEFAULT_FREE_DICTIONARY_BASE_URL = "https://api.dictionaryapi.dev/api/v2/entries/en/";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(6);
    private static final int MAX_ONLINE_RESULTS = 10;

    private final HttpClient httpClient;
    private final String jishoBaseUrl;
    private final String freeDictionaryBaseUrl;
    private final Duration requestTimeout;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo trình khách với địa chỉ Jisho và Free Dictionary API mặc định cùng thời gian chờ tiêu chuẩn.
     */
    public OnlineDictionaryApiClient() {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(DEFAULT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                DEFAULT_JISHO_BASE_URL,
                DEFAULT_FREE_DICTIONARY_BASE_URL,
                DEFAULT_TIMEOUT
        );
    }

    /**
     * Khởi tạo trình khách với HttpClient và địa chỉ tùy chỉnh phục vụ kiểm thử mô phỏng ngoại tuyến.
     *
     * @param httpClient trình khách HTTP dùng gửi yêu cầu
     * @param jishoBaseUrl đường dẫn gốc Jisho API
     * @param freeDictionaryBaseUrl đường dẫn gốc Free Dictionary API
     * @param requestTimeout thời gian chờ tối đa
     */
    public OnlineDictionaryApiClient(
            HttpClient httpClient,
            String jishoBaseUrl,
            String freeDictionaryBaseUrl,
            Duration requestTimeout
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.jishoBaseUrl = Objects.requireNonNull(jishoBaseUrl, "jishoBaseUrl must not be null");
        this.freeDictionaryBaseUrl = Objects.requireNonNull(freeDictionaryBaseUrl, "freeDictionaryBaseUrl must not be null");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Tra cứu bổ sung trực tuyến theo ngôn ngữ từ điển (Jisho cho JA, Free Dictionary API cho EN).
     * Mọi lỗi mạng, hết thời gian chờ hoặc phản hồi HTTP khác 200 đều trả về danh sách rỗng an toàn.
     *
     * @param language ngôn ngữ cần tra cứu
     * @param rawQuery từ khóa tìm kiếm
     * @return danh sách mục từ thu được (rỗng nếu không tìm thấy hoặc lỗi kết nối)
     */
    public List<DictionaryEntry> search(DictionaryLanguage language, String rawQuery) {
        if (language == null || rawQuery == null || rawQuery.isBlank()) {
            return List.of();
        }
        String trimmed = rawQuery.trim();
        String encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8);
        URI uri = language == DictionaryLanguage.JA
                ? URI.create(jishoBaseUrl + encoded)
                : URI.create(freeDictionaryBaseUrl + encoded);

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("User-Agent", "SenkoJE/1.2.0")
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                LOGGER.warn("Online {} dictionary API returned HTTP {} for '{}'", language, response.statusCode(), trimmed);
                return List.of();
            }
            return language == DictionaryLanguage.JA
                    ? parseJishoResponse(response.body(), trimmed)
                    : parseFreeDictionaryResponse(response.body(), trimmed);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Online dictionary lookup interrupted for '{}'", trimmed);
            return List.of();
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Online dictionary lookup failed for '{}': {}", trimmed, exception.getMessage());
            return List.of();
        }
    }

    /**
     * Phân tích JSON phản hồi từ Jisho API thành danh sách DictionaryEntry chuẩn hóa.
     *
     * @param jsonBody nội dung JSON từ Jisho API
     * @param rawQuery chuỗi truy vấn gốc
     * @return danh sách mục từ tiếng Nhật
     */
    public List<DictionaryEntry> parseJishoResponse(String jsonBody, String rawQuery) {
        if (jsonBody == null || jsonBody.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(jsonBody);
            JsonNode dataArray = root.path("data");
            if (!dataArray.isArray()) {
                return List.of();
            }

            List<DictionaryEntry> results = new ArrayList<>();
            Set<String> seenKeys = new LinkedHashSet<>();
            int idx = 0;
            for (JsonNode item : dataArray) {
                if (results.size() >= MAX_ONLINE_RESULTS) {
                    break;
                }
                JsonNode jpArr = item.path("japanese");
                if (!jpArr.isArray() || jpArr.isEmpty()) {
                    continue;
                }
                JsonNode firstJp = jpArr.get(0);
                String reading = firstJp.path("reading").asText("").trim();
                String word = firstJp.path("word").asText("").trim();
                String term = word.isEmpty() ? reading : word;
                if (term.isEmpty()) {
                    continue;
                }
                if (reading.isEmpty()) {
                    reading = term;
                }

                String level = "";
                JsonNode jlptArr = item.path("jlpt");
                if (jlptArr.isArray() && !jlptArr.isEmpty()) {
                    String jlptTag = jlptArr.get(0).asText("").toUpperCase(Locale.ROOT);
                    if (jlptTag.startsWith("JLPT-")) {
                        level = jlptTag.substring(5);
                    }
                }

                List<String> meaningsEn = new ArrayList<>();
                String partOfSpeech = "noun";
                JsonNode senses = item.path("senses");
                if (senses.isArray()) {
                    for (JsonNode sense : senses) {
                        if (meaningsEn.size() >= 4) {
                            break;
                        }
                        if (partOfSpeech.equals("noun")) {
                            JsonNode posArr = sense.path("parts_of_speech");
                            if (posArr.isArray() && !posArr.isEmpty()) {
                                partOfSpeech = mapJishoPos(posArr.get(0).asText(""));
                            }
                        }
                        JsonNode defs = sense.path("english_definitions");
                        if (defs.isArray()) {
                            for (JsonNode def : defs) {
                                String text = def.asText("").trim();
                                if (!text.isEmpty() && !meaningsEn.contains(text) && meaningsEn.size() < 4) {
                                    meaningsEn.add(text);
                                }
                            }
                        }
                    }
                }
                if (meaningsEn.isEmpty()) {
                    continue;
                }

                String entryKey = "online:jisho:" + term + ":" + reading + ":" + idx++;
                if (!seenKeys.add(entryKey)) {
                    continue;
                }

                String furigana = term.equals(reading) ? term : term + "[" + reading + "]";
                String readingHira = KanaConverter.katakanaToHiragana(reading);
                String collapsedKana = RomajiSearchNormalizer.collapseLongVowelsKana(readingHira);
                String compactRomaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(readingHira);
                List<String> kanjiChars = OfflineDictionaryDatasetLoader.extractUniqueKanji(term);

                results.add(new DictionaryEntry(
                        entryKey,
                        DictionaryLanguage.JA,
                        term,
                        reading,
                        furigana,
                        "",
                        "",
                        partOfSpeech,
                        level,
                        List.of(),
                        meaningsEn,
                        "",
                        "",
                        "",
                        "",
                        readingHira,
                        collapsedKana,
                        compactRomaji,
                        kanjiChars
                ));
            }
            return List.copyOf(results);
        } catch (IOException exception) {
            LOGGER.warn("Failed to parse Jisho API JSON for '{}': {}", rawQuery, exception.getMessage());
            return List.of();
        }
    }

    /**
     * Phân tích JSON phản hồi từ Free Dictionary API thành danh sách DictionaryEntry chuẩn hóa.
     *
     * @param jsonBody nội dung JSON từ Free Dictionary API
     * @param rawQuery chuỗi truy vấn gốc
     * @return danh sách mục từ tiếng Anh
     */
    public List<DictionaryEntry> parseFreeDictionaryResponse(String jsonBody, String rawQuery) {
        if (jsonBody == null || jsonBody.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(jsonBody);
            if (!root.isArray() || root.isEmpty()) {
                return List.of();
            }

            List<DictionaryEntry> results = new ArrayList<>();
            int idx = 0;
            for (JsonNode wordNode : root) {
                if (results.size() >= MAX_ONLINE_RESULTS) {
                    break;
                }
                String term = wordNode.path("word").asText("").trim();
                if (term.isEmpty()) {
                    continue;
                }
                String ipa = wordNode.path("phonetic").asText("").trim();
                if (ipa.isEmpty() && wordNode.path("phonetics").isArray()) {
                    for (JsonNode ph : wordNode.path("phonetics")) {
                        String text = ph.path("text").asText("").trim();
                        if (!text.isEmpty()) {
                            ipa = text;
                            break;
                        }
                    }
                }

                JsonNode meaningsArr = wordNode.path("meanings");
                if (!meaningsArr.isArray()) {
                    continue;
                }
                for (JsonNode meaningNode : meaningsArr) {
                    if (results.size() >= MAX_ONLINE_RESULTS) {
                        break;
                    }
                    String pos = meaningNode.path("partOfSpeech").asText("noun").trim().toLowerCase(Locale.ROOT);
                    List<String> defsEn = new ArrayList<>();
                    String exampleSentence = "";
                    JsonNode defsArr = meaningNode.path("definitions");
                    if (defsArr.isArray()) {
                        for (JsonNode defNode : defsArr) {
                            String def = defNode.path("definition").asText("").trim();
                            if (!def.isEmpty() && defsEn.size() < 4) {
                                defsEn.add(def);
                            }
                            if (exampleSentence.isEmpty()) {
                                String ex = defNode.path("example").asText("").trim();
                                if (!ex.isEmpty()) {
                                    exampleSentence = ex;
                                }
                            }
                        }
                    }
                    if (defsEn.isEmpty()) {
                        continue;
                    }

                    String entryKey = "online:freedict:" + term.toLowerCase(Locale.ROOT) + ":" + pos + ":" + idx++;
                    results.add(new DictionaryEntry(
                            entryKey,
                            DictionaryLanguage.EN,
                            term,
                            "",
                            "",
                            ipa,
                            "",
                            pos,
                            "",
                            List.of(),
                            defsEn,
                            exampleSentence,
                            "",
                            "",
                            exampleSentence,
                            "",
                            "",
                            "",
                            List.of()
                    ));
                }
            }
            return List.copyOf(results);
        } catch (IOException exception) {
            LOGGER.warn("Failed to parse Free Dictionary API JSON for '{}': {}", rawQuery, exception.getMessage());
            return List.of();
        }
    }

    private static String mapJishoPos(String rawPos) {
        String lower = rawPos == null ? "" : rawPos.toLowerCase(Locale.ROOT);
        if (lower.contains("verb")) {
            return "verb";
        }
        if (lower.contains("i-adjective")) {
            return "i_adjective";
        }
        if (lower.contains("na-adjective")) {
            return "na_adjective";
        }
        if (lower.contains("adjective")) {
            return "adjective";
        }
        if (lower.contains("adverb")) {
            return "adverb";
        }
        if (lower.contains("pronoun")) {
            return "pronoun";
        }
        return "noun";
    }
}
