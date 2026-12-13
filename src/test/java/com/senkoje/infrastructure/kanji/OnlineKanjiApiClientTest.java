package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị ngoại tuyến cho OnlineKanjiApiClient:
 * phân tích JSON chuẩn kanjiapi.dev, xử lý mã lỗi HTTP 404/500, hết thời gian chờ và JSON hỏng.
 */
class OnlineKanjiApiClientTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-13T04:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Test
    void shouldParseValidKanjiApiJsonPayload() {
        String payload = """
                {
                  "kanji": "螢",
                  "grade": 9,
                  "stroke_count": 16,
                  "meanings": ["lightning-bug", "firefly"],
                  "kun_readings": ["ほたる"],
                  "on_readings": ["ケイ"],
                  "jlpt": 1
                }
                """;
        StubHttpClient stubClient = new StubHttpClient(200, payload, null);
        OnlineKanjiApiClient apiClient = new OnlineKanjiApiClient(
                stubClient, "https://example.invalid/v1/kanji/", Duration.ofSeconds(2), FIXED_CLOCK);

        Optional<KanjiInfo> resultOpt = apiClient.fetchKanji("螢");
        assertTrue(resultOpt.isPresent());
        KanjiInfo info = resultOpt.get();
        assertEquals("螢", info.kanji());
        assertEquals(16, info.strokes());
        assertEquals(1, info.jlptLevel());
        assertEquals(9, info.grade());
        assertEquals(List.of("ケイ"), info.onyomi());
        assertEquals(List.of("ほたる"), info.kunyomi());
        assertEquals(List.of("lightning-bug", "firefly"), info.meanings());
        assertEquals(KanjiDataSource.ONLINE_API, info.source());
        assertEquals(FIXED_NOW, info.fetchedAt());
    }

    @Test
    void shouldReturnEmptyGracefullyOnNotFoundTimeoutOrMalformedJson() {
        OnlineKanjiApiClient notFoundClient = new OnlineKanjiApiClient(
                new StubHttpClient(404, "{}", null),
                "https://example.invalid/v1/kanji/",
                Duration.ofSeconds(2),
                FIXED_CLOCK
        );
        assertTrue(notFoundClient.fetchKanji("螢").isEmpty());

        OnlineKanjiApiClient timeoutClient = new OnlineKanjiApiClient(
                new StubHttpClient(0, "", new HttpTimeoutException("Simulated timeout")),
                "https://example.invalid/v1/kanji/",
                Duration.ofSeconds(1),
                FIXED_CLOCK
        );
        assertTrue(timeoutClient.fetchKanji("螢").isEmpty());

        OnlineKanjiApiClient malformedClient = new OnlineKanjiApiClient(
                new StubHttpClient(200, "{not-valid-json", null),
                "https://example.invalid/v1/kanji/",
                Duration.ofSeconds(2),
                FIXED_CLOCK
        );
        assertTrue(malformedClient.fetchKanji("螢").isEmpty());
    }

    /**
     * HttpClient giả lập hoàn toàn ngoại tuyến để kiểm thử phản hồi HTTP và ngoại lệ mà không kết nối mạng.
     */
    private static final class StubHttpClient extends HttpClient {

        private final int statusCode;
        private final String body;
        private final IOException failure;

        private StubHttpClient(int statusCode, String body, IOException failure) {
            this.statusCode = statusCode;
            this.body = body;
            this.failure = failure;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler)
                throws IOException {
            if (failure != null) {
                throw failure;
            }
            return (HttpResponse<T>) new StubHttpResponse(request, statusCode, body);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            return null;
        }

        @Override
        public SSLParameters sslParameters() {
            return new SSLParameters();
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public Version version() {
            return Version.HTTP_1_1;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }
    }

    private record StubHttpResponse(HttpRequest request, int statusCode, String body) implements HttpResponse<String> {

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(Map.of(), (a, b) -> true);
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
