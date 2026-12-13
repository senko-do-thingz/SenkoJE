package com.senkoje.domain.repository;

import com.senkoje.domain.model.InstalledCurriculumPack;
import java.util.List;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ trạng thái cài đặt của các gói học liệu tích hợp sẵn trong SenkoJE.
 */
public interface CurriculumPackRepository {

    /**
     * Lấy danh sách toàn bộ gói học liệu đã được cài đặt trong cơ sở dữ liệu.
     *
     * @return danh sách các bản ghi gói học liệu đã cài đặt
     */
    List<InstalledCurriculumPack> findAll();

    /**
     * Tìm bản ghi trạng thái cài đặt theo mã gói học liệu.
     *
     * @param packId mã định danh gói học liệu
     * @return bản ghi cài đặt nếu gói đã từng được cài đặt
     */
    Optional<InstalledCurriculumPack> findByPackId(String packId);

    /**
     * Lưu mới hoặc cập nhật trạng thái cài đặt của một gói học liệu một cách lũy đẳng.
     *
     * @param installedPack bản ghi trạng thái cài đặt cần lưu
     */
    void upsert(InstalledCurriculumPack installedPack);

    /**
     * Xóa bản ghi theo dõi cài đặt theo mã gói học liệu.
     *
     * @param packId mã gói học liệu cần xóa theo dõi
     * @return true nếu có bản ghi bị xóa
     */
    boolean deleteByPackId(String packId);
}
