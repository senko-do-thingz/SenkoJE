package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Trình khách HTTP tùy chọn (opt-in) dùng java.net.http.HttpClient để bổ sung thông tin chữ Hán
 * từ dịch vụ công khai kanjiapi.dev khi người dùng chủ động bật tra cứu trực tuyến trong Cài đặt.
 * Không bao giờ tự động gọi mạng nếu chưa được người dùng cho phép.
 */
public class OnlineKanjiApiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(OnlineKanjiApiClient.class);

    public static final String DEFAULT_BASE_URL = "https://kanjiapi.dev/v1/kanji/";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient httpClient;
    private final String baseUrl;
    private final Duration requestTimeout;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo trình khách với địa chỉ kanjiapi.dev mặc định và thời gian chờ tiêu chuẩn.
     *
     * @param clock nguồn đồng hồ ứng dụng
     */
    public OnlineKanjiApiClient(Clock clock) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(DEFAULT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                DEFAULT_BASE_URL,
                DEFAULT_TIMEOUT,
                clock
        );
    }

    /**
     * Khởi tạo trình khách với HttpClient và địa chỉ máy chủ tùy chỉnh (phục vụ kiểm thử mô phỏng ngoại tuyến).
     *
     * @param httpClient đối tượng HttpClient để gửi yêu cầu
     * @param baseUrl địa chỉ gốc kết thúc bằng dấu gạch chéo
     * @param requestTimeout thời gian chờ tối đa cho mỗi yêu cầu
     * @param clock nguồn đồng hồ để ghi dấu thời gian tải
     */
    public OnlineKanjiApiClient(
            HttpClient httpClient,
            String baseUrl,
            Duration requestTimeout,
            Clock clock
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Gửi yêu cầu HTTPS để lấy chi tiết chữ Hán từ API bên ngoài.
     * Mọi lỗi mạng, hết thời gian chờ hoặc phản hồi không hợp lệ đều được xử lý an toàn và trả về rỗng.
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return thông tin chữ Hán với nguồn ONLINE_API nếu thành công, ngược lại trả về Optional.empty()
     */
    public Optional<KanjiInfo> fetchKanji(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        String trimmed = kanjiChar.trim();
        String encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8);
        URI requestUri = URI.create(baseUrl + encoded);
        HttpRequest request = HttpRequest.newBuilder(requestUri)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header("User-Agent", "SenkoJE/1.1.0")
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                LOGGER.warn("Online kanji API returned HTTP {} for '{}'", response.statusCode(), trimmed);
                return Optional.empty();
            }
            return parseResponseBody(response.body(), clock.instant());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.warn("Online kanji lookup interrupted for '{}'", trimmed);
            return Optional.empty();
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Online kanji lookup failed for '{}': {}", trimmed, exception.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Phân tích chuỗi JSON phản hồi từ kanjiapi.dev thành mô hình miền KanjiInfo.
     *
     * @param jsonBody nội dung JSON trả về từ máy chủ
     * @param fetchedAt thời điểm tải dữ liệu
     * @return thông tin chữ Hán đã phân tích hoặc Optional.empty() nếu dữ liệu không hợp lệ
     */
    public Optional<KanjiInfo> parseResponseBody(String jsonBody, Instant fetchedAt) {
        if (jsonBody == null || jsonBody.isBlank()) {
            return Optional.empty();
        }
        try {
            KanjiApiPayload payload = objectMapper.readValue(jsonBody, KanjiApiPayload.class);
            if (payload == null || payload.kanji() == null || payload.kanji().isBlank()) {
                return Optional.empty();
            }
            int strokes = payload.strokeCount() == null ? 0 : Math.max(0, payload.strokeCount());
            return Optional.of(new KanjiInfo(
                    payload.kanji().trim(),
                    strokes,
                    payload.jlpt(),
                    payload.grade(),
                    List.of(),
                    sanitizeList(payload.onReadings()),
                    sanitizeList(payload.kunReadings()),
                    sanitizeList(payload.meanings()),
                    KanjiDataSource.ONLINE_API,
                    fetchedAt == null ? clock.instant() : fetchedAt
            ));
        } catch (JsonProcessingException exception) {
            LOGGER.warn("Failed to parse online kanji API response JSON: {}", exception.getMessage());
            return Optional.empty();
        }
    }

    private static List<String> sanitizeList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(value -> value.replace('\u2013', '-').replace('\u2014', '-').trim())
                .filter(value -> !value.isEmpty())
                .toList();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record KanjiApiPayload(
            String kanji,
            @JsonProperty("stroke_count") Integer strokeCount,
            Integer jlpt,
            Integer grade,
            @JsonProperty("on_readings") List<String> onReadings,
            @JsonProperty("kun_readings") List<String> kunReadings,
            List<String> meanings
    ) {
    }
}
