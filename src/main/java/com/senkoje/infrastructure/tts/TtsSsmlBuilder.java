package com.senkoje.infrastructure.tts;

import com.senkoje.domain.model.TargetLanguage;
import java.util.Objects;

/**
 * Bộ dựng chuỗi SSML 1.0 an toàn cho bộ tổng hợp giọng nói Windows System.Speech,
 * bổ sung khoảng nghỉ đầu câu chống cắt âm tiết và nhịp ngắt tự nhiên theo dấu câu của từng ngôn ngữ.
 */
final class TtsSsmlBuilder {

    private static final String LEADING_BREAK = "<break time=\"60ms\"/>";

    private static final int JA_MIDDOT_MS = 110;
    private static final int JA_CLAUSE_MS = 170;
    private static final int JA_SENTENCE_MS = 280;

    private static final int EN_CLAUSE_MS = 130;
    private static final int EN_SENTENCE_MS = 240;

    private TtsSsmlBuilder() {
    }

    /**
     * Chuyển đổi văn bản thô thành tài liệu SSML 1.0 hợp lệ kèm khoảng nghỉ phù hợp cho ngôn ngữ đích.
     *
     * @param rawText văn bản đầu vào (có thể rỗng hoặc chứa ký tự đặc biệt XML)
     * @param language ngôn ngữ mục tiêu (JA hoặc EN)
     * @return chuỗi SSML hoàn chỉnh sẵn sàng gửi cho SpeechSynthesizer.SpeakSsml
     */
    static String buildSsml(String rawText, TargetLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        String xmlLang = language == TargetLanguage.JA ? "ja-JP" : "en-US";
        String cleaned = sanitizeXmlText(rawText);

        StringBuilder ssml = new StringBuilder(cleaned.length() + 160);
        ssml.append("<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"")
                .append(xmlLang)
                .append("\">")
                .append(LEADING_BREAK);

        int len = cleaned.length();
        int i = 0;
        while (i < len) {
            int breakMs = breakDurationAt(cleaned, i, language);
            if (breakMs > 0) {
                // Gom toàn bộ cụm dấu câu liên tiếp (ví dụ: ！？, 。。。) để chỉ chèn một thẻ <break> mạnh nhất
                int maxBreakMs = breakMs;
                while (i < len) {
                    int currentMs = breakDurationAt(cleaned, i, language);
                    if (currentMs <= 0) {
                        break;
                    }
                    if (currentMs > maxBreakMs) {
                        maxBreakMs = currentMs;
                    }
                    char ch = cleaned.charAt(i);
                    if (ch == '\n') {
                        ssml.append(' ');
                    } else {
                        appendXmlEscaped(ssml, ch);
                    }
                    i++;
                }
                if (hasRemainingSpeechContent(cleaned, i, language)) {
                    ssml.append("<break time=\"").append(maxBreakMs).append("ms\"/>");
                }
            } else {
                appendXmlEscaped(ssml, cleaned.charAt(i));
                i++;
            }
        }

        ssml.append("</speak>");
        return ssml.toString();
    }

    private static String sanitizeXmlText(String rawText) {
        if (rawText == null || rawText.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(rawText.length());
        int len = rawText.length();
        for (int i = 0; i < len; i++) {
            char ch = rawText.charAt(i);
            if (ch == '\r') {
                if (i + 1 < len && rawText.charAt(i + 1) == '\n') {
                    i++;
                }
                out.append('\n');
            } else if (isIllegalXmlChar(ch)) {
                out.append(' ');
            } else {
                out.append(ch);
            }
        }
        return out.toString().trim();
    }

    private static boolean isIllegalXmlChar(char ch) {
        if (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') {
            return true;
        }
        return ch == 0xFFFE || ch == 0xFFFF;
    }

    private static int breakDurationAt(String text, int index, TargetLanguage language) {
        char ch = text.charAt(index);
        if (language == TargetLanguage.JA) {
            return switch (ch) {
                case '。', '！', '？', '!', '?', '\n' -> JA_SENTENCE_MS;
                case '、', ',', '；', ';', '：', ':' -> JA_CLAUSE_MS;
                case '・' -> JA_MIDDOT_MS;
                default -> 0;
            };
        }
        return switch (ch) {
            case '!', '?', '\n' -> EN_SENTENCE_MS;
            case ',', ';', ':' -> EN_CLAUSE_MS;
            case '.' -> isEnglishSentencePeriod(text, index) ? EN_SENTENCE_MS : 0;
            default -> 0;
        };
    }

    private static boolean isEnglishSentencePeriod(String text, int index) {
        if (index + 1 >= text.length()) {
            return false;
        }
        if (!Character.isWhitespace(text.charAt(index + 1))) {
            return false;
        }
        // Bảo toàn các chữ viết tắt dạng e.g. hoặc i.e. không chèn ngắt câu giữa chừng
        if (index >= 2 && text.charAt(index - 2) == '.' && Character.isLetter(text.charAt(index - 1))) {
            return false;
        }
        return true;
    }

    private static boolean hasRemainingSpeechContent(String text, int startIndex, TargetLanguage language) {
        int len = text.length();
        for (int i = startIndex; i < len; i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) {
                continue;
            }
            if (breakDurationAt(text, i, language) > 0) {
                continue;
            }
            if (isPureTrailingPunctuation(ch)) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean isPureTrailingPunctuation(char ch) {
        return ch == '.' || ch == '。' || ch == '、' || ch == '！' || ch == '？'
                || ch == '!' || ch == '?' || ch == ',' || ch == ';' || ch == ':'
                || ch == '；' || ch == '：' || ch == '・';
    }

    private static void appendXmlEscaped(StringBuilder out, char ch) {
        switch (ch) {
            case '&' -> out.append("&amp;");
            case '<' -> out.append("&lt;");
            case '>' -> out.append("&gt;");
            case '"' -> out.append("&quot;");
            case '\'' -> out.append("&apos;");
            default -> out.append(ch);
        }
    }
}
