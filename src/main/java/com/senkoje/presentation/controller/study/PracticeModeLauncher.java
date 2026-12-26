package com.senkoje.presentation.controller.study;

/**
 * Giao diện hàm dùng để đăng ký bộ khởi tạo cho từng chế độ luyện tập vào StudyWorkspaceController.
 */
@FunctionalInterface
public interface PracticeModeLauncher {

    /**
     * Khởi tạo và trả về màn hình con StudyModePane tương ứng với yêu cầu luyện tập.
     *
     * @param request cấu hình khởi chạy gồm bộ thẻ, ngôn ngữ, chế độ, phạm vi thẻ và chiều gợi ý
     * @param onReturnToLauncher hành động gọi lại để quay về màn hình chọn chế độ
     * @return màn hình con StudyModePane sẵn sàng hiển thị (hoặc null nếu không thể khởi chạy)
     */
    StudyModePane launch(PracticeLaunchRequest request, Runnable onReturnToLauncher);
}
