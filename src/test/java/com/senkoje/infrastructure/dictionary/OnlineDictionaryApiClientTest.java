package com.senkoje.infrastructure.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị ngoại tuyến cho OnlineDictionaryApiClient xác minh phân tích JSON
 * từ Jisho API (tiếng Nhật) và Free Dictionary API (tiếng Anh) mà không phát sinh kết nối mạng.
 */
class OnlineDictionaryApiClientTest {

    @Test
    void shouldParseJishoJapaneseResponseCleanly() {
        String sampleJishoJson = """
                {
                  "data": [
                    {
                      "jlpt": ["jlpt-n1"],
                      "japanese": [
                        { "word": "憂鬱", "reading": "ゆううつ" }
                      ],
                      "senses": [
                        {
                          "english_definitions": ["depression", "melancholy", "gloom"],
                          "parts_of_speech": ["Na-adjective (keiyodoshi)", "Noun"]
                        }
                      ]
                    }
                  ]
                }
                """;
        OnlineDictionaryApiClient client = new OnlineDictionaryApiClient();
        List<DictionaryEntry> entries = client.parseJishoResponse(sampleJishoJson, "憂鬱");

        assertEquals(1, entries.size());
        DictionaryEntry first = entries.getFirst();
        assertEquals(DictionaryLanguage.JA, first.language());
        assertEquals("憂鬱", first.term());
        assertEquals("ゆううつ", first.reading());
        assertEquals("N1", first.level());
        assertEquals("na_adjective", first.partOfSpeech());
        assertTrue(first.meaningsEn().contains("melancholy"));
        assertTrue(first.entryKey().startsWith("online:jisho:"));
        assertEquals(List.of("憂", "鬱"), first.kanjiChars());
    }

    @Test
    void shouldParseFreeDictionaryEnglishResponseCleanly() {
        String sampleFreeDictJson = """
                [
                  {
                    "word": "serendipity",
                    "phonetic": "/ˌsɛɹ.ənˈdɪp.ɪ.ti/",
                    "meanings": [
                      {
                        "partOfSpeech": "noun",
                        "definitions": [
                          {
                            "definition": "The occurrence of finding valuable things not sought for.",
                            "example": "Discovering that quiet bookstore was pure serendipity."
                          }
                        ]
                      }
                    ]
                  }
                ]
                """;
        OnlineDictionaryApiClient client = new OnlineDictionaryApiClient();
        List<DictionaryEntry> entries = client.parseFreeDictionaryResponse(sampleFreeDictJson, "serendipity");

        assertEquals(1, entries.size());
        DictionaryEntry first = entries.getFirst();
        assertEquals(DictionaryLanguage.EN, first.language());
        assertEquals("serendipity", first.term());
        assertEquals("/ˌsɛɹ.ənˈdɪp.ɪ.ti/", first.ipa());
        assertEquals("noun", first.partOfSpeech());
        assertFalse(first.meaningsEn().isEmpty());
        assertTrue(first.exampleSentence().contains("serendipity"));
        assertTrue(first.entryKey().startsWith("online:freedict:"));
    }

    @Test
    void shouldHandleMalformedOrEmptyJsonSafely() {
        OnlineDictionaryApiClient client = new OnlineDictionaryApiClient();
        assertTrue(client.parseJishoResponse("not json", "test").isEmpty());
        assertTrue(client.parseFreeDictionaryResponse("{}", "test").isEmpty());
        assertTrue(client.parseJishoResponse("", "test").isEmpty());
    }
}
