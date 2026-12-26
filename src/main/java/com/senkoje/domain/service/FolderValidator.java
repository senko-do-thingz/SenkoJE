package com.senkoje.domain.service;

import com.senkoje.domain.model.Folder;
import java.util.ArrayList;
import java.util.List;

/**
 * Bộ kiểm tra tính hợp lệ cho thực thể miền Folder trước khi lưu xuống cơ sở dữ liệu.
 */
public class FolderValidator {

    public static final int MAX_NAME_LENGTH = 120;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

    /**
     * Kiểm tra toàn bộ trường bắt buộc và giới hạn độ dài của một thư mục bộ thẻ.
     *
     * @param folder thư mục cần kiểm tra
     * @throws DomainValidationException nếu có bất kỳ quy tắc miền nào bị vi phạm
     */
    public void validate(Folder folder) {
        List<String> errors = new ArrayList<>();
        if (folder == null) {
            throw new DomainValidationException(List.of("Folder must not be null"));
        }

        if (folder.name() == null || folder.name().isBlank()) {
            errors.add("Folder name must not be blank");
        } else if (folder.name().trim().length() > MAX_NAME_LENGTH) {
            errors.add("Folder name must not exceed " + MAX_NAME_LENGTH + " characters");
        }

        if (folder.description() != null && folder.description().length() > MAX_DESCRIPTION_LENGTH) {
            errors.add("Folder description must not exceed " + MAX_DESCRIPTION_LENGTH + " characters");
        }

        if (folder.sortOrder() < 0) {
            errors.add("Folder sort order must be non-negative");
        }

        if (!errors.isEmpty()) {
            throw new DomainValidationException(errors);
        }
    }
}
