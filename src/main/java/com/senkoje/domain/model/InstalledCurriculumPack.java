package com.senkoje.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Bản ghi trạng thái một gói học liệu đã được cài đặt vào cơ sở dữ liệu SQLite của người dùng.
 *
 * @param packId mã định danh gói học liệu
 * @param packVersion phiên bản gói tại thời điểm cài đặt
 * @param deckId mã bộ thẻ mục tiêu đã được tạo hoặc ánh xạ trong bảng decks
 * @param installedCardCount số lượng thẻ đã được cài đặt thành công
 * @param installedAt thời điểm cài đặt theo chuẩn UTC
 */
public record InstalledCurriculumPack(
        String packId,
        String packVersion,
        long deckId,
        int installedCardCount,
        Instant installedAt
) {

    public InstalledCurriculumPack {
        if (packId == null || packId.isBlank()) {
            throw new IllegalArgumentException("InstalledCurriculumPack packId must not be blank");
        }
        if (packVersion == null || packVersion.isBlank()) {
            throw new IllegalArgumentException("InstalledCurriculumPack packVersion must not be blank");
        }
        if (deckId <= 0) {
            throw new IllegalArgumentException("InstalledCurriculumPack deckId must be positive");
        }
        if (installedCardCount < 0) {
            throw new IllegalArgumentException("InstalledCurriculumPack installedCardCount must not be negative");
        }
        Objects.requireNonNull(installedAt, "InstalledCurriculumPack installedAt must not be null");

        packId = packId.trim();
        packVersion = packVersion.trim();
    }
}
