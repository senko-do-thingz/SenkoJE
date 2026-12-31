package com.senkoje.application.service;

import com.senkoje.domain.generator.GeneratedSentence;
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.SentenceGenerator;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.infrastructure.nlp.KanaConverter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Dịch vụ ứng dụng điều phối bộ sinh câu ví dụ ngoại tuyến và xây dựng phân đoạn Furigana
 * hoàn toàn ở ngoài tầng miền. Dữ liệu sinh câu được nạp lười một lần an toàn đa luồng.
 */
public class SentenceGeneratorService {

    private final OfflineSentenceGeneratorDatasetLoader datasetLoader;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private volatile SentenceGenerator cachedGenerator;

    /**
     * Khởi tạo dịch vụ sinh câu với bộ nạp dữ liệu ngoại tuyến và bộ căn chỉnh Furigana.
     *
     * @param datasetLoader bộ nạp dữ liệu từ vựng, mẫu câu và danh sách chặn ngoại tuyến
     * @param furiganaSegmentBuilder bộ xây dựng phân đoạn Furigana cho từng token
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
     * với danh sách phân đoạn Furigana đã căn chỉnh theo từng token.
     *
     * @param result kết quả sinh câu thuần miền (Success hoặc Unavailable)
     * @param furiganaSegments danh sách phân đoạn Furigana tương ứng khi thành công, hoặc rỗng khi không khả dụng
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
     * Kiểm tra điểm ngữ pháp có được bộ sinh câu hỗ trợ hay không.
     *
     * @param grammarPointId mã điểm ngữ pháp cần kiểm tra
     * @return true nếu đã có mẫu câu hỗ trợ điểm ngữ pháp này
     */
    public boolean hasGeneratorSupport(String grammarPointId) {
        return getOrLoadGenerator().hasSupport(grammarPointId);
    }

    /**
     * Truy vấn cấp độ từ vựng tối thiểu cần thiết để sinh được câu cho điểm ngữ pháp.
     *
     * @param grammarPointId mã điểm ngữ pháp cần truy vấn
     * @return cấp độ từ vựng tối thiểu nếu tồn tại
     */
    public Optional<ProficiencyLevel> minimumVocabularyLevel(String grammarPointId) {
        return getOrLoadGenerator().minimumVocabularyLevel(grammarPointId);
    }

    /**
     * Sinh một câu ví dụ cho điểm ngữ pháp với giới hạn trình độ từ vựng và hạt giống tùy chọn,
     * đồng thời xây dựng danh sách phân đoạn Furigana từ từng token của câu sinh ra.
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
        GenerationResult result = getOrLoadGenerator().generate(grammarPointId, maxVocabLevel, random);

        if (result instanceof GenerationResult.Success success) {
            List<FuriganaSegment> segments = buildFuriganaSegments(success.sentence());
            return new GeneratedSentenceView(result, segments);
        }
        return new GeneratedSentenceView(result, List.of());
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

    private SentenceGenerator getOrLoadGenerator() {
        SentenceGenerator generator = cachedGenerator;
        if (generator == null) {
            synchronized (this) {
                generator = cachedGenerator;
                if (generator == null) {
                    generator = datasetLoader.buildJapaneseGenerator();
                    cachedGenerator = generator;
                }
            }
        }
        return generator;
    }
}
