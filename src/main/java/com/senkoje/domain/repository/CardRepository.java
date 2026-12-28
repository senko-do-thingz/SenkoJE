package com.senkoje.domain.repository;

import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.ReviewState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ cho thẻ học tập, nghĩa bổ sung và câu ví dụ đi kèm.
 */
public interface CardRepository {

    /**
     * Tạo mới thẻ cùng nghĩa bổ sung, câu ví dụ và trạng thái ôn tập khởi đầu trong một giao dịch nguyên tử.
     *
     * @param card thông tin thẻ mới
     * @param meanings danh sách nghĩa bổ sung
     * @param examples danh sách câu ví dụ
     * @param initialReviewState trạng thái ôn tập khởi đầu (thường là NEW)
     * @return thẻ đã lưu kèm mã định danh sinh tự động
     */
    Card createWithDetails(
            Card card,
            List<CardMeaning> meanings,
            List<CardExample> examples,
            ReviewState initialReviewState
    );

    /**
     * Tìm thẻ theo mã định danh duy nhất.
     *
     * @param cardId mã thẻ
     * @return thẻ tìm thấy nếu tồn tại
     */
    Optional<Card> findById(long cardId);

    /**
     * Lấy toàn bộ thẻ thuộc một bộ thẻ xác định.
     *
     * @param deckId mã bộ thẻ
     * @return danh sách thẻ trong bộ thẻ
     */
    List<Card> findByDeckId(long deckId);

    /**
     * Tìm kiếm và lọc thẻ theo bộ thẻ, từ khóa, loại thẻ và trạng thái tạm ngưng.
     *
     * @param deckId mã bộ thẻ cần lọc (có thể null)
     * @param query từ khóa tìm kiếm trên nội dung chính, cách đọc, nghĩa và ghi chú (có thể null)
     * @param cardType loại thẻ cần lọc (có thể null)
     * @param suspended trạng thái tạm ngưng cần lọc (có thể null)
     * @return danh sách thẻ phù hợp
     */
    List<Card> search(Long deckId, String query, CardType cardType, Boolean suspended);

    /**
     * Tìm kiếm và lọc thẻ theo bộ thẻ, từ khóa, loại thẻ, trạng thái tạm ngưng và trạng thái đánh dấu sao.
     *
     * @param deckId mã bộ thẻ cần lọc (có thể null)
     * @param query từ khóa tìm kiếm trên nội dung chính, cách đọc, nghĩa và ghi chú (có thể null)
     * @param cardType loại thẻ cần lọc (có thể null)
     * @param suspended trạng thái tạm ngưng cần lọc (có thể null)
     * @param starred trạng thái đánh dấu sao cần lọc (có thể null)
     * @return danh sách thẻ phù hợp
     */
    List<Card> search(Long deckId, String query, CardType cardType, Boolean suspended, Boolean starred);

    /**
     * Tìm kiếm và lọc thẻ theo bộ thẻ, từ khóa, loại thẻ, trạng thái tạm ngưng, đánh dấu sao và cờ thẻ khó nhớ.
     *
     * @param deckId mã bộ thẻ cần lọc (có thể null)
     * @param query từ khóa tìm kiếm trên nội dung chính, cách đọc, nghĩa và ghi chú (có thể null)
     * @param cardType loại thẻ cần lọc (có thể null)
     * @param suspended trạng thái tạm ngưng cần lọc (có thể null)
     * @param starred trạng thái đánh dấu sao cần lọc (có thể null)
     * @param leechOnly cờ lọc thẻ khó nhớ (true: chỉ thẻ khó nhớ, false: chỉ thẻ thường, null: tất cả)
     * @return danh sách thẻ phù hợp
     */
    List<Card> search(
            Long deckId,
            String query,
            CardType cardType,
            Boolean suspended,
            Boolean starred,
            Boolean leechOnly
    );

    /**
     * Cập nhật thông tin cốt lõi của một thẻ đã tồn tại.
     *
     * @param card thẻ cần cập nhật
     * @return thẻ sau khi cập nhật
     */
    Card update(Card card);

    /**
     * Thay đổi trạng thái tạm ngưng ôn tập của một thẻ.
     *
     * @param cardId mã thẻ
     * @param suspended true để tạm ngưng, false để kích hoạt lại
     * @param updatedAt thời điểm cập nhật
     * @return true nếu thẻ tồn tại và đã được cập nhật
     */
    boolean setSuspended(long cardId, boolean suspended, Instant updatedAt);

    /**
     * Thay đổi trạng thái đánh dấu sao của một thẻ học tập.
     *
     * @param cardId mã thẻ
     * @param starred true để đánh dấu sao, false để bỏ đánh dấu sao
     * @param updatedAt thời điểm cập nhật
     * @return true nếu thẻ tồn tại và đã được cập nhật
     */
    boolean setStarred(long cardId, boolean starred, Instant updatedAt);

    /**
     * Thay đổi trạng thái đánh dấu sao hàng loạt cho nhiều thẻ trong một giao dịch nguyên tử.
     *
     * @param cardIds danh sách mã thẻ cần cập nhật
     * @param starred true để đánh dấu sao, false để bỏ đánh dấu sao
     * @param updatedAt thời điểm cập nhật
     * @return số lượng thẻ đã được cập nhật thành công
     */
    int setStarredBatch(List<Long> cardIds, boolean starred, Instant updatedAt);

    /**
     * Xóa cờ thẻ khó nhớ (leech_flagged_at = NULL) cho một thẻ học tập.
     *
     * @param cardId mã thẻ
     * @param updatedAt thời điểm cập nhật
     * @return true nếu thẻ tồn tại và đã được cập nhật
     */
    boolean clearLeechFlag(long cardId, Instant updatedAt);

    /**
     * Xóa cờ thẻ khó nhớ hàng loạt cho nhiều thẻ trong một giao dịch nguyên tử.
     *
     * @param cardIds danh sách mã thẻ cần xóa cờ khó nhớ
     * @param updatedAt thời điểm cập nhật
     * @return số lượng thẻ đã được cập nhật thành công
     */
    int clearLeechFlagsBatch(List<Long> cardIds, Instant updatedAt);

    /**
     * Đếm tổng số thẻ đang bị gắn cờ khó nhớ trong một bộ thẻ (bao gồm cả thẻ đang tạm ngưng).
     *
     * @param deckId mã bộ thẻ
     * @return số lượng thẻ khó nhớ trong bộ thẻ
     */
    int countLeechesByDeckId(long deckId);

    /**
     * Xóa thẻ theo mã định danh.
     *
     * @param cardId mã thẻ cần xóa
     * @return true nếu có thẻ bị xóa
     */
    boolean deleteById(long cardId);

    /**
     * Lấy danh sách nghĩa bổ sung của một thẻ theo thứ tự hiển thị tăng dần.
     *
     * @param cardId mã thẻ
     * @return danh sách nghĩa bổ sung
     */
    List<CardMeaning> findMeaningsByCardId(long cardId);

    /**
     * Nạp hàng loạt toàn bộ nghĩa bổ sung của các thẻ thuộc một bộ thẻ theo dạng bản đồ theo mã thẻ.
     * Chỉ chứa các mã thẻ có ít nhất một nghĩa bổ sung.
     *
     * @param deckId mã bộ thẻ
     * @return bản đồ ánh xạ từ mã thẻ sang danh sách nghĩa bổ sung theo thứ tự hiển thị tăng dần
     */
    Map<Long, List<CardMeaning>> findMeaningsByDeckId(long deckId);

    /**
     * Thay thế toàn bộ danh sách nghĩa bổ sung của một thẻ trong một giao dịch nguyên tử.
     *
     * @param cardId mã thẻ
     * @param meanings danh sách nghĩa bổ sung mới
     * @return danh sách nghĩa bổ sung đã lưu kèm mã định danh
     */
    List<CardMeaning> replaceMeanings(long cardId, List<CardMeaning> meanings);

    /**
     * Lấy danh sách câu ví dụ của một thẻ theo thứ tự hiển thị tăng dần.
     *
     * @param cardId mã thẻ
     * @return danh sách câu ví dụ
     */
    List<CardExample> findExamplesByCardId(long cardId);

    /**
     * Nạp hàng loạt toàn bộ câu ví dụ của các thẻ thuộc một bộ thẻ theo dạng bản đồ theo mã thẻ.
     * Chỉ chứa các mã thẻ có ít nhất một câu ví dụ.
     *
     * @param deckId mã bộ thẻ
     * @return bản đồ ánh xạ từ mã thẻ sang danh sách câu ví dụ theo thứ tự hiển thị tăng dần
     */
    Map<Long, List<CardExample>> findExamplesByDeckId(long deckId);

    /**
     * Thay thế toàn bộ danh sách câu ví dụ của một thẻ trong một giao dịch nguyên tử.
     *
     * @param cardId mã thẻ
     * @param examples danh sách câu ví dụ mới
     * @return danh sách câu ví dụ đã lưu kèm mã định danh
     */
    List<CardExample> replaceExamples(long cardId, List<CardExample> examples);
}
