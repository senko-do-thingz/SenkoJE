package com.senkoje.domain.kanji;

import java.util.Objects;

/**
 * Ứng viên chữ Hán kết quả từ bộ nhận diện chữ viết tay ngoại tuyến kèm điểm tương đồng chuẩn hóa.
 *
 * @param kanji ký tự chữ Hán ứng viên
 * @param score điểm tương đồng chuẩn hóa trong khoảng [0.0, 1.0] (càng cao càng khớp)
 */
public record RecognitionCandidate(String kanji, double score) {

    /**
     * Xác thực tính hợp lệ của ký tự chữ Hán và điểm tương đồng trong đoạn [0.0, 1.0].
     */
    public RecognitionCandidate {
        Objects.requireNonNull(kanji, "kanji must not be null");
        if (kanji.isBlank()) {
            throw new IllegalArgumentException("kanji must not be blank");
        }
        if (!Double.isFinite(score) || score < 0.0 || score > 1.0) {
            throw new IllegalArgumentException("score must be a finite value within [0.0, 1.0]");
        }
    }
}
