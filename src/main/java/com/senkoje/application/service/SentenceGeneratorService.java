package com.senkoje.application.service;

import com.senkoje.domain.generator.GeneratedSentence;
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.SentenceGenerator;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.infrastructure.nlp.KanaConverter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Dịch vụ ứng dụng điều phối bộ sinh câu ví dụ ngoại tuyến đa ngôn ngữ (tiếng Nhật và tiếng Anh)
 * cùng bước xây dựng phân đoạn Furigana (chỉ áp dụng cho tiếng Nhật) hoàn toàn ở ngoài tầng miền.
 * Dữ liệu từng ngôn ngữ được nạp lười độc lập một lần và an toàn đa luồng.
 */
public class SentenceGeneratorService {

    private final OfflineSentenceGeneratorDatasetLoader datasetLoader;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private volatile SentenceGenerator cachedJaGenerator;
    private volatile SentenceGenerator cachedEnGenerator;

    /**
     * Khởi tạo dịch vụ sinh câu với bộ nạp dữ liệu ngoại tuyến và bộ căn chỉnh Furigana.
     *
     * @param datasetLoader bộ nạp dữ liệu từ vựng, mẫu câu và danh sách chặn ngoại tuyến
     * @param furiganaSegmentBuilder bộ xây dựng phân đoạn Furigana cho từng token tiếng Nhật
     */
    public SentenceGeneratorService(
            OfflineSentenceGeneratorDatasetLoader datasetLoader,
            FuriganaSegmentBuilder furiganaSegmentBuilder
    ) {
        this.datasetLoader = Objects.requireNonNull(datasetLoader, "datasetLoader must not be null");
        this.furiganaSegmentBuilder = Objects.requireNonNull(
                furiganaSegmentBuilder, "furiganaSegmentBuilder must not be null"
        );
    }

    /**
     * Bản ghi kết quả trả về cho tầng ứng dụng/giao diện, kết hợp kết quả thuần miền
     * với danh sách phân đoạn Furigana đã căn chỉnh theo từng token (rỗng với tiếng Anh).
     *
     * @param result kết quả sinh câu thuần miền (Success hoặc Unavailable)
     * @param furiganaSegments danh sách phân đoạn Furigana tương ứng khi thành công ở tiếng Nhật, hoặc rỗng
     */
    public record GeneratedSentenceView(
            GenerationResult result,
            List<FuriganaSegment> furiganaSegments
    ) {

        /**
         * Xác thực kết quả không null và sao chép bất biến danh sách phân đoạn Furigana.
         */
        public GeneratedSentenceView {
            Objects.requireNonNull(result, "result must not be null");
            furiganaSegments = furiganaSegments == null ? List.of() : List.copyOf(furiganaSegments);
        }

        /**
         * Kiểm tra nhanh yêu cầu sinh câu có thành công hay không.
         *
         * @return true nếu kết quả là {@link GenerationResult.Success}
         */
        public boolean isSuccess() {
            return result instanceof GenerationResult.Success;
        }
    }

    /**
     * Kiểm tra điểm ngữ pháp có được bộ sinh câu hỗ trợ hay không (tự định tuyến JA/EN).
     *
     * @param grammarPointId mã điểm ngữ pháp cần kiểm tra
     * @return true nếu đã có mẫu câu hỗ trợ điểm ngữ pháp này
     */
    public boolean hasGeneratorSupport(String grammarPointId) {
        if (grammarPointId == null || grammarPointId.isBlank()) {
            return false;
        }
        String trimmed = grammarPointId.trim();
        if (isEnglishGrammarPoint(trimmed)) {
            return getOrLoadEnGenerator().hasSupport(trimmed);
        }
        if (isJapaneseGrammarPoint(trimmed)) {
            return getOrLoadJaGenerator().hasSupport(trimmed);
        }
        return getOrLoadJaGenerator().hasSupport(trimmed) || getOrLoadEnGenerator().hasSupport(trimmed);
    }

    /**
     * Truy vấn tập hợp bất biến toàn bộ mã điểm ngữ pháp được bộ sinh câu hỗ trợ cho một ngôn ngữ đích.
     *
     * @param language ngôn ngữ đích ({@link TargetLanguage#JA} hoặc {@link TargetLanguage#EN})
     * @return tập bất biến các mã điểm ngữ pháp có hỗ trợ sinh câu
     */
    public Set<String> supportedGrammarPointIds(TargetLanguage language) {
        if (language == null) {
            return Set.of();
        }
        return switch (language) {
            case JA -> getOrLoadJaGenerator().supportedGrammarPointIds();
            case EN -> getOrLoadEnGenerator().supportedGrammarPointIds();
        };
    }

    /**
     * Truy vấn cấp độ từ vựng tối thiểu cần thiết để sinh được câu cho điểm ngữ pháp.
     *
     * @param grammarPointId mã điểm ngữ pháp cần truy vấn
     * @return cấp độ từ vựng tối thiểu nếu tồn tại
     */
    public Optional<ProficiencyLevel> minimumVocabularyLevel(String grammarPointId) {
        if (grammarPointId == null || grammarPointId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = grammarPointId.trim();
        if (isEnglishGrammarPoint(trimmed)) {
            return getOrLoadEnGenerator().minimumVocabularyLevel(trimmed);
        }
        if (isJapaneseGrammarPoint(trimmed)) {
            return getOrLoadJaGenerator().minimumVocabularyLevel(trimmed);
        }
        Optional<ProficiencyLevel> jaLevel = getOrLoadJaGenerator().minimumVocabularyLevel(trimmed);
        return jaLevel.isPresent() ? jaLevel : getOrLoadEnGenerator().minimumVocabularyLevel(trimmed);
    }

    /**
     * Sinh một câu ví dụ cho điểm ngữ pháp với giới hạn trình độ từ vựng và hạt giống tùy chọn.
     * Chỉ dựng danh sách phân đoạn Furigana cho câu tiếng Nhật; câu tiếng Anh luôn trả về danh sách rỗng.
     *
     * @param grammarPointId mã điểm ngữ pháp cần sinh ví dụ
     * @param maxVocabLevel cấp độ từ vựng tối đa được phép sử dụng
     * @param seed hạt giống ngẫu nhiên tùy chọn (null để sinh ngẫu nhiên không cố định)
     * @return đối tượng {@link GeneratedSentenceView} chứa kết quả và phân đoạn Furigana
     */
    public GeneratedSentenceView generateSentence(
            String grammarPointId,
            ProficiencyLevel maxVocabLevel,
            Long seed
    ) {
        Objects.requireNonNull(maxVocabLevel, "maxVocabLevel must not be null");
        RandomGenerator random = seed != null ? new SplittableRandom(seed) : ThreadLocalRandom.current();

        if (grammarPointId == null || grammarPointId.isBlank()) {
            return new GeneratedSentenceView(
                    new GenerationResult.Unavailable(
                            GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT,
                            null
                    ),
                    List.of()
            );
        }

        String trimmed = grammarPointId.trim();
        boolean routeJapanese;
        SentenceGenerator generator;
        if (isEnglishGrammarPoint(trimmed)) {
            routeJapanese = false;
            generator = getOrLoadEnGenerator();
        } else if (isJapaneseGrammarPoint(trimmed)) {
            routeJapanese = true;
            generator = getOrLoadJaGenerator();
        } else if (getOrLoadJaGenerator().hasSupport(trimmed)) {
            routeJapanese = true;
            generator = getOrLoadJaGenerator();
        } else {
            routeJapanese = false;
            generator = getOrLoadEnGenerator();
        }

        GenerationResult result = generator.generate(trimmed, maxVocabLevel, random);
        if (result instanceof GenerationResult.Success success) {
            List<FuriganaSegment> segments = (routeJapanese && maxVocabLevel.isJlpt())
                    ? buildFuriganaSegments(success.sentence())
                    : List.of();
            return new GeneratedSentenceView(result, segments);
        }
        return new GeneratedSentenceView(result, List.of());
    }

    private static boolean isJapaneseGrammarPoint(String grammarPointId) {
        return grammarPointId.startsWith("ja_");
    }

    private static boolean isEnglishGrammarPoint(String grammarPointId) {
        return grammarPointId.startsWith("en_");
    }

    private List<FuriganaSegment> buildFuriganaSegments(GeneratedSentence sentence) {
        List<SentenceToken> tokens = sentence.tokens();
        List<FuriganaSegment> segments = new ArrayList<>(tokens.size());
        int offset = 0;
        for (SentenceToken token : tokens) {
            int endOffset = offset + token.surface().length();
            if (token.isInspectable()) {
                // Dựng JapaneseToken tổng hợp trực tiếp từ siêu dữ liệu sinh câu (không gọi Kuromoji)
                String readingHira = KanaConverter.katakanaToHiragana(token.reading());
                String readingKata = KanaConverter.hiraganaToKatakana(readingHira);
                JapaneseToken syntheticToken = new JapaneseToken(
                        token.surface(),
                        token.baseForm(),
                        readingKata,
                        readingHira,
                        token.partOfSpeech() == null ? "word" : token.partOfSpeech(),
                        "generator",
                        "",
                        offset,
                        endOffset,
                        token.entryKey() != null
                );
                segments.add(furiganaSegmentBuilder.buildSegment(syntheticToken));
            } else {
                segments.add(furiganaSegmentBuilder.buildSegment(token.surface(), token.reading()));
            }
            offset = endOffset;
        }
        return List.copyOf(segments);
    }

    private SentenceGenerator getOrLoadJaGenerator() {
        SentenceGenerator generator = cachedJaGenerator;
        if (generator == null) {
            synchronized (this) {
                generator = cachedJaGenerator;
                if (generator == null) {
                    generator = datasetLoader.buildJapaneseGenerator();
                    cachedJaGenerator = generator;
                }
            }
        }
        return generator;
    }

    private SentenceGenerator getOrLoadEnGenerator() {
        SentenceGenerator generator = cachedEnGenerator;
        if (generator == null) {
            synchronized (this) {
                generator = cachedEnGenerator;
                if (generator == null) {
                    generator = datasetLoader.buildEnglishGenerator();
                    cachedEnGenerator = generator;
                }
            }
        }
        return generator;
    }
}
