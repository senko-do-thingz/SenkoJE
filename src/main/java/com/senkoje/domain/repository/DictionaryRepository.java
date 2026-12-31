package com.senkoje.domain.repository;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.NormalizedDictionaryQuery;
import java.util.List;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ từ điển song ngữ ngoại tuyến tại tầng miền (thuần Java).
 */
public interface DictionaryRepository {

    /**
     * Tìm kiếm các mục từ phù hợp theo truy vấn đã chuẩn hóa và trả về danh sách đã xếp hạng.
     *
     * @param normalizedQuery truy vấn đã chuẩn hóa kèm các khóa tìm kiếm
     * @return danh sách mục từ khớp theo thứ tự ưu tiên
     */
    List<DictionaryEntry> search(NormalizedDictionaryQuery normalizedQuery);

    /**
     * Tìm kiếm các mục từ phù hợp theo truy vấn thô (không bổ sung khóa Romaji).
     *
     * @param query truy vấn tìm kiếm thô
     * @return danh sách mục từ khớp theo thứ tự ưu tiên
     */
    default List<DictionaryEntry> search(DictionarySearchQuery query) {
        return search(NormalizedDictionaryQuery.fromRawQuery(query));
    }

    /**
     * Tra cứu trực tiếp một mục từ duy nhất theo khóa định danh mục từ (entryKey).
     *
     * @param entryKey khóa định danh duy nhất của mục từ (ví dụ: "ja:taberu", "ja:jm:1311110")
     * @return mục từ tương ứng nếu tồn tại trong kho lưu trữ
     */
    default Optional<DictionaryEntry> findByEntryKey(String entryKey) {
        return Optional.empty();
    }

    /**
     * Tìm các từ vựng tiếng Nhật chứa một chữ Hán (Kanji) cụ thể, ưu tiên khớp đơn âm, có nghĩa tiếng Việt và trình độ phổ thông.
     *
     * @param kanjiChar ký tự chữ Hán cần tìm từ ghép
     * @param limit số lượng kết quả tối đa
     * @return danh sách bất biến các từ vựng tiếng Nhật chứa chữ Hán đó
     */
    default List<DictionaryEntry> findWordsContainingKanji(String kanjiChar, int limit) {
        return List.of();
    }

    /**
     * Chọn ngẫu nhiên một mục từ theo ngôn ngữ và trình độ tùy chọn, ưu tiên loại trừ mục từ hiện tại
     * nếu bộ kết quả có từ 2 mục trở lên để tránh lặp lại liên tiếp.
     *
     * @param language ngôn ngữ cần chọn (JA hoặc EN)
     * @param levelCode mã trình độ tùy chọn (null hoặc rỗng để lấy mọi trình độ)
     * @param excludeEntryKey khóa mục từ cần loại trừ nếu có nhiều hơn 1 kết quả (có thể null)
     * @return mục từ ngẫu nhiên nếu tìm thấy ít nhất một mục khớp bộ lọc
     */
    default Optional<DictionaryEntry> findRandomEntry(
            DictionaryLanguage language,
            String levelCode,
            String excludeEntryKey
    ) {
        return Optional.empty();
    }

    /**
     * Đếm tổng số mục từ hiện có theo ngôn ngữ.
     *
     * @param language ngôn ngữ cần thống kê
     * @return số lượng mục từ trong kho lưu trữ
     */
    long countByLanguage(DictionaryLanguage language);

    /**
     * Đọc phiên bản bộ dữ liệu từ điển đã được nạp trước đó theo khóa bộ dữ liệu.
     *
     * @param datasetKey khóa định danh bộ dữ liệu (ví dụ: "ja_dictionary_core")
     * @return phiên bản bộ dữ liệu hiện tại nếu đã từng nạp
     */
    Optional<String> findDatasetVersion(String datasetKey);

    /**
     * Nạp hoặc cập nhật nguyên tử một bộ dữ liệu từ điển theo ngôn ngữ nếu phiên bản đã lưu
     * chưa tồn tại hoặc đã cũ hơn phiên bản mới.
     *
     * @param datasetKey khóa định danh bộ dữ liệu
     * @param datasetVersion phiên bản mục tiêu của bộ dữ liệu
     * @param language ngôn ngữ của bộ dữ liệu
     * @param entries danh sách mục từ cần nạp
     * @return true nếu đã thực hiện nạp mới/cập nhật, false nếu dữ liệu đã ở phiên bản mới nhất
     */
    boolean seedIfOutdated(
            String datasetKey,
            String datasetVersion,
            DictionaryLanguage language,
            List<DictionaryEntry> entries
    );

    /**
     * Chèn hoặc cập nhật hàng loạt danh sách mục từ trong một giao dịch duy nhất.
     *
     * @param entries danh sách mục từ cần lưu
     */
    void upsertBatch(List<DictionaryEntry> entries);
}
