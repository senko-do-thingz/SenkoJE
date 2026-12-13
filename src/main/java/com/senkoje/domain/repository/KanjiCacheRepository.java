package com.senkoje.domain.repository;

import com.senkoje.domain.model.KanjiInfo;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ bộ nhớ đệm siêu dữ liệu chữ Hán cục bộ trong SQLite.
 */
public interface KanjiCacheRepository {

    /**
     * Tìm thông tin chữ Hán đã được lưu đệm cục bộ theo ký tự Kanji.
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return thông tin chữ Hán nếu có trong bộ nhớ đệm
     */
    Optional<KanjiInfo> findByKanji(String kanjiChar);

    /**
     * Lưu mới hoặc cập nhật thông tin chữ Hán vào bộ nhớ đệm cục bộ.
     *
     * @param kanjiInfo dữ liệu chữ Hán cần lưu
     */
    void save(KanjiInfo kanjiInfo);

    /**
     * Xóa một mục chữ Hán khỏi bộ nhớ đệm cục bộ.
     *
     * @param kanjiChar ký tự chữ Hán cần xóa
     * @return true nếu có bản ghi bị xóa
     */
    boolean deleteByKanji(String kanjiChar);

    /**
     * Đếm tổng số chữ Hán hiện có trong bộ nhớ đệm cục bộ.
     *
     * @return số lượng bản ghi trong kanji_cache
     */
    long countCached();
}
