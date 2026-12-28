package com.senkoje.domain.model;

import java.time.Instant;
import java.util.Optional;

/**
 * Thực thể miền đại diện cho một thẻ học tập thuộc bộ thẻ.
 *
 * @param id mã định danh duy nhất của thẻ (có thể null khi chưa lưu)
 * @param deckId mã bộ thẻ chứa thẻ này
 * @param cardType phân loại thẻ (từ vựng, cụm từ hoặc ngữ pháp)
 * @param term nội dung chính cần ghi nhớ
 * @param reading cách đọc hoặc phiên âm (có thể null)
 * @param meaning nghĩa chính của thẻ
 * @param partOfSpeech từ loại của mục học tập (có thể null)
 * @param level trình độ ngôn ngữ riêng của thẻ (có thể null)
 * @param extraData dữ liệu mở rộng định dạng JSON hợp lệ (có thể null)
 * @param notes ghi chú cá nhân của người học (có thể null)
 * @param suspended cờ tạm ngưng đưa thẻ vào phiên ôn tập
 * @param starred cờ đánh dấu sao để lọc và ưu tiên luyện tập
 * @param createdAt thời điểm tạo thẻ
 * @param updatedAt thời điểm cập nhật thẻ gần nhất
 * @param leechFlaggedAt thời điểm gần nhất thẻ bị gắn cờ khó nhớ (rỗng nếu không phải thẻ khó nhớ)
 */
public record Card(
        Long id,
        Long deckId,
        CardType cardType,
        String term,
        String reading,
        String meaning,
        String partOfSpeech,
        ProficiencyLevel level,
        String extraData,
        String notes,
        boolean suspended,
        boolean starred,
        Instant createdAt,
        Instant updatedAt,
        Optional<Instant> leechFlaggedAt
) {

    /**
     * Chuẩn hóa leechFlaggedAt null thành Optional.empty() để đảm bảo tính bất biến an toàn.
     */
    public Card {
        leechFlaggedAt = leechFlaggedAt == null ? Optional.empty() : leechFlaggedAt;
    }

    /**
     * Hàm khởi tạo tương thích ngược mặc định leechFlaggedAt = Optional.empty().
     * Mã nguồn nghiệp vụ chỉnh sửa thẻ cần truyền tường minh leechFlaggedAt hiện có để tránh vô tình xóa cờ.
     */
    public Card(
            Long id,
            Long deckId,
            CardType cardType,
            String term,
            String reading,
            String meaning,
            String partOfSpeech,
            ProficiencyLevel level,
            String extraData,
            String notes,
            boolean suspended,
            boolean starred,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id,
                deckId,
                cardType,
                term,
                reading,
                meaning,
                partOfSpeech,
                level,
                extraData,
                notes,
                suspended,
                starred,
                createdAt,
                updatedAt,
                Optional.empty()
        );
    }

    /**
     * Hàm khởi tạo tương thích ngược mặc định starred = false và leechFlaggedAt = Optional.empty()
     * chỉ dành cho các điểm gọi kiểm thử cũ.
     */
    public Card(
            Long id,
            Long deckId,
            CardType cardType,
            String term,
            String reading,
            String meaning,
            String partOfSpeech,
            ProficiencyLevel level,
            String extraData,
            String notes,
            boolean suspended,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id,
                deckId,
                cardType,
                term,
                reading,
                meaning,
                partOfSpeech,
                level,
                extraData,
                notes,
                suspended,
                false,
                createdAt,
                updatedAt,
                Optional.empty()
        );
    }

    /**
     * Kiểm tra thẻ hiện có đang bị gắn cờ khó nhớ (leech) hay không.
     *
     * @return true nếu thẻ có dấu thời gian gắn cờ khó nhớ
     */
    public boolean isLeech() {
        return leechFlaggedAt.isPresent();
    }

    /**
     * Tạo bản sao thẻ hiện tại với trạng thái đánh dấu sao mới mà vẫn giữ nguyên mọi thuộc tính khác.
     *
     * @param newStarred trạng thái đánh dấu sao mới
     * @return bản ghi Card mới với giá trị starred đã cập nhật
     */
    public Card withStarred(boolean newStarred) {
        return new Card(
                id,
                deckId,
                cardType,
                term,
                reading,
                meaning,
                partOfSpeech,
                level,
                extraData,
                notes,
                suspended,
                newStarred,
                createdAt,
                updatedAt,
                leechFlaggedAt
        );
    }

    /**
     * Tạo bản sao thẻ hiện tại với dấu thời gian thẻ khó nhớ mới mà vẫn giữ nguyên mọi thuộc tính khác.
     *
     * @param newLeechFlaggedAt dấu thời gian gắn cờ khó nhớ mới (rỗng để xóa cờ)
     * @return bản ghi Card mới với giá trị leechFlaggedAt đã cập nhật
     */
    public Card withLeechFlaggedAt(Optional<Instant> newLeechFlaggedAt) {
        return new Card(
                id,
                deckId,
                cardType,
                term,
                reading,
                meaning,
                partOfSpeech,
                level,
                extraData,
                notes,
                suspended,
                starred,
                createdAt,
                updatedAt,
                newLeechFlaggedAt
        );
    }
}
