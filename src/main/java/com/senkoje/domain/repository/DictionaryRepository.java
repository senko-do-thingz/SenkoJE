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
