package com.senkoje.infrastructure.nlp;

import com.senkoje.domain.conjugation.GodanEnding;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.conjugation.WordClassResolver;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Bộ chuyển đổi hạ tầng dựa trên Kuromoji IPADIC để phân loại nhóm từ tiếng Nhật ({@link WordClass})
 * từ mặt chữ thể từ điển. Chỉ trả về kết quả khi chuỗi đầu vào tách thành đúng một token nội dung
 * ở dạng cơ bản ({@code 基本形}) hoặc cặp danh từ + {@code する}; mọi trường hợp mơ hồ, đa từ,
 * đã chia thể hoặc không có trong từ điển đều trả về {@link Optional#empty()} và không bao giờ
 * đoán nhóm động từ bằng quy tắc đuôi iru/eru.
 */
public class KuromojiWordClassResolver implements WordClassResolver {

    private static final String POS_VERB = "動詞";
    private static final String POS_ADJECTIVE = "形容詞";
    private static final String POS_NOUN = "名詞";
    private static final String POS_AUXILIARY = "助動詞";

    private static final String DETAIL_INDEPENDENT = "自立";
    private static final String DETAIL_NA_ADJECTIVE_STEM = "形容動詞語幹";
    private static final String DETAIL_SURU_CONNECTIVE = "サ変接続";
    private static final String DETAIL_GENERAL_NOUN = "一般";

    private static final String FORM_DICTIONARY = "基本形";

    private static final String CTYPE_GODAN_PREFIX = "五段・";
    private static final String CTYPE_GODAN_RA_SPECIAL = "五段・ラ行特殊";
    private static final String CTYPE_ICHIDAN = "一段";
    private static final String CTYPE_ICHIDAN_KURERU = "一段・クレル";
    private static final String CTYPE_SURU = "サ変・スル";
    private static final String CTYPE_KURU_KANJI = "カ変・来ル";
    private static final String CTYPE_KURU_KANA = "カ変・クル";
    private static final String CTYPE_I_ADJ_AUO = "形容詞・アウオ段";
    private static final String CTYPE_I_ADJ_I = "形容詞・イ段";
    private static final String CTYPE_I_ADJ_II = "形容詞・イイ";

    /**
     * Các chuỗi đồng âm/đồng hình giao cắt giữa nhiều nhóm động từ mà bộ giải mã Viterbi đơn lẻ
     * của IPADIC thường chọn sai nhóm (ví dụ かえる vừa là 帰る Ngũ đoạn vừa là 変える Nhất đoạn).
     * Toàn bộ các trường hợp này phải trả về rỗng thay vì đoán nhóm từ.
     */
    private static final Set<String> AMBIGUOUS_CROSS_CLASS_TERMS = Set.of(
            "かえる",
            "きる",
            "いる",
            "くる",
            "ねる",
            "しめる",
            "へる",
            "える",
            "居る",
            "過ぎる",
            "為る"
    );

    private final JapaneseTokenizerService tokenizerService;

    /**
     * Khởi tạo bộ phân loại với một thể hiện {@link JapaneseTokenizerService} tải lười mặc định.
     */
    public KuromojiWordClassResolver() {
        this(new JapaneseTokenizerService());
    }

    /**
     * Khởi tạo bộ phân loại dùng chung {@link JapaneseTokenizerService} đã được quản lý bởi ứng dụng.
     *
     * @param tokenizerService dịch vụ tách từ Kuromoji dùng chung
     */
    public KuromojiWordClassResolver(JapaneseTokenizerService tokenizerService) {
        this.tokenizerService = Objects.requireNonNull(tokenizerService, "tokenizerService must not be null");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<WordClass> resolve(String term) {
        return resolve(term, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<WordClass> resolve(String term, String reading) {
        String trimmed = trimUnicodeWhitespace(term);
        if (trimmed.isEmpty() || containsWhitespace(trimmed)) {
            return Optional.empty();
        }

        String normalizedReading = normalizeExpectedReading(reading);
        if (AMBIGUOUS_CROSS_CLASS_TERMS.contains(trimmed)) {
            return Optional.empty();
        }

        // Trong IPADIC, từ đơn độc "する" thường bị Viterbi gán nhầm sang động từ Ngũ đoạn 擦る (五段・ラ行)
        if ("する".equals(trimmed)) {
            if (normalizedReading != null && !"する".equals(normalizedReading)) {
                return Optional.empty();
            }
            return Optional.of(WordClass.SURU);
        }

        List<JapaneseToken> tokens = tokenizerService.tokenize(trimmed);
        if (tokens.isEmpty() || containsNonContentToken(tokens)) {
            return Optional.empty();
        }

        if (tokens.size() == 2) {
            return resolveTwoTokenSuruCompound(tokens.get(0), tokens.get(1), normalizedReading);
        }

        if (tokens.size() == 1) {
            return resolveSingleToken(tokens.getFirst(), normalizedReading);
        }

        return Optional.empty();
    }

    private Optional<WordClass> resolveTwoTokenSuruCompound(
            JapaneseToken nounToken,
            JapaneseToken suruToken,
            String normalizedReading
    ) {
        if (!nounToken.known() || !suruToken.known()) {
            return Optional.empty();
        }
        if (!POS_NOUN.equals(nounToken.partOfSpeechLevel1())) {
            return Optional.empty();
        }
        String nounDetail = nounToken.partOfSpeechDetail();
        boolean supportedNoun = DETAIL_SURU_CONNECTIVE.equals(nounDetail) || DETAIL_GENERAL_NOUN.equals(nounDetail);
        if (!supportedNoun) {
            return Optional.empty();
        }

        boolean isDictionarySuru = "する".equals(suruToken.surface())
                && "する".equals(suruToken.baseForm())
                && POS_VERB.equals(suruToken.partOfSpeechLevel1())
                && CTYPE_SURU.equals(suruToken.conjugationType())
                && FORM_DICTIONARY.equals(suruToken.conjugationForm());
        if (!isDictionarySuru) {
            return Optional.empty();
        }

        if (normalizedReading != null && nounToken.readingHiragana() != null) {
            String combinedReading = nounToken.readingHiragana() + "する";
            if (!combinedReading.equals(normalizedReading)) {
                return Optional.empty();
            }
        }
        return Optional.of(WordClass.SURU);
    }

    private Optional<WordClass> resolveSingleToken(JapaneseToken token, String normalizedReading) {
        if (!token.known()) {
            return Optional.empty();
        }
        if (!matchesExpectedReading(token, normalizedReading)) {
            return Optional.empty();
        }

        String pos1 = token.partOfSpeechLevel1();
        String detail = token.partOfSpeechDetail();
        String ctype = token.conjugationType();
        String cform = token.conjugationForm();
        String surface = token.surface();

        // Tính từ đuôi な (gốc hình dung động từ trong IPADIC không có thông tin conjugationType/Form)
        if (POS_NOUN.equals(pos1) && DETAIL_NA_ADJECTIVE_STEM.equals(detail)) {
            return Optional.of(WordClass.NA_ADJECTIVE);
        }

        // Động từ và tính từ đuôi い bắt buộc phải ở đúng thể từ điển (基本形) và trùng với baseForm
        if (!FORM_DICTIONARY.equals(cform) || ctype == null || !surface.equals(token.baseForm())) {
            return Optional.empty();
        }

        if (POS_VERB.equals(pos1) && DETAIL_INDEPENDENT.equals(detail)) {
            return mapVerbConjugationType(surface, ctype);
        }

        // Ngoại lệ kính ngữ ござる / 御座る được IPADIC gắn nhãn 助動詞 với 五段・ラ行特殊
        if (POS_AUXILIARY.equals(pos1)
                && CTYPE_GODAN_RA_SPECIAL.equals(ctype)
                && ("ござる".equals(surface) || "御座る".equals(surface))) {
            return Optional.of(WordClass.GODAN);
        }

        if (POS_ADJECTIVE.equals(pos1)
                && DETAIL_INDEPENDENT.equals(detail)
                && surface.endsWith("い")
                && isSupportedIAdjectiveType(ctype)) {
            return Optional.of(WordClass.I_ADJECTIVE);
        }

        return Optional.empty();
    }

    private static Optional<WordClass> mapVerbConjugationType(String surface, String conjugationType) {
        if (conjugationType.startsWith(CTYPE_GODAN_PREFIX)) {
            return GodanEnding.fromWord(surface).isPresent()
                    ? Optional.of(WordClass.GODAN)
                    : Optional.empty();
        }
        if (CTYPE_ICHIDAN.equals(conjugationType) || CTYPE_ICHIDAN_KURERU.equals(conjugationType)) {
            return surface.endsWith("る") ? Optional.of(WordClass.ICHIDAN) : Optional.empty();
        }
        if (CTYPE_SURU.equals(conjugationType)) {
            return surface.endsWith("する") ? Optional.of(WordClass.SURU) : Optional.empty();
        }
        if (CTYPE_KURU_KANJI.equals(conjugationType) || CTYPE_KURU_KANA.equals(conjugationType)) {
            return (surface.endsWith("来る") || surface.endsWith("くる"))
                    ? Optional.of(WordClass.KURU)
                    : Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean isSupportedIAdjectiveType(String conjugationType) {
        return CTYPE_I_ADJ_AUO.equals(conjugationType)
                || CTYPE_I_ADJ_I.equals(conjugationType)
                || CTYPE_I_ADJ_II.equals(conjugationType);
    }

    private static boolean matchesExpectedReading(JapaneseToken token, String normalizedReading) {
        if (normalizedReading == null || token.readingHiragana() == null) {
            return true;
        }
        String tokenReading = token.readingHiragana();
        if (tokenReading.equals(normalizedReading)) {
            return true;
        }
        // Chấp nhận biến thể cách đọc cùng nhóm từ cho 良い (いい / よい) và 行く (いく / ゆく)
        if ("良い".equals(token.surface())
                && ("いい".equals(normalizedReading) || "よい".equals(normalizedReading))) {
            return true;
        }
        return "行く".equals(token.surface())
                && ("いく".equals(normalizedReading) || "ゆく".equals(normalizedReading));
    }

    private static boolean containsNonContentToken(List<JapaneseToken> tokens) {
        for (JapaneseToken token : tokens) {
            if (token.isPunctuationOrWhitespace()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeExpectedReading(String reading) {
        String trimmed = trimUnicodeWhitespace(reading);
        if (trimmed.isEmpty()) {
            return null;
        }
        return KanaConverter.katakanaToHiragana(trimmed);
    }

    private static boolean containsWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || ch == '\u3000') {
                return true;
            }
        }
        return false;
    }

    private static String trimUnicodeWhitespace(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int start = 0;
        int end = input.length();
        while (start < end && (Character.isWhitespace(input.charAt(start)) || input.charAt(start) == '\u3000')) {
            start++;
        }
        while (end > start && (Character.isWhitespace(input.charAt(end - 1)) || input.charAt(end - 1) == '\u3000')) {
            end--;
        }
        return input.substring(start, end);
    }
}
