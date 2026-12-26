package com.senkoje.presentation.controller.study;

import javafx.scene.Node;
import javafx.scene.input.KeyEvent;

/**
 * Hợp đồng chuẩn cho từng màn hình con của một chế độ học tập hoặc luyện tập
 * được gắn bên trong bộ điều phối StudyWorkspaceController.
 */
public interface StudyModePane {

    /**
     * Trả về nút gốc JavaFX đại diện cho giao diện của chế độ học này.
     *
     * @return nút gốc để gắn vào vùng hiển thị chính
     */
    Node getRootNode();

    /**
     * Cho biết chế độ này hiện có đang vận hành một phiên học chưa kết thúc hay không.
     *
     * @return true nếu phiên học đang hoạt động
     */
    boolean hasActiveSession();

    /**
     * Xác nhận với người dùng trước khi rời màn hình hoặc đóng ứng dụng nếu chế độ có dữ liệu chưa nộp
     * (ví dụ bài kiểm tra chưa nộp trong chế độ Test).
     *
     * @return true nếu được phép thoát phiên học; false nếu người dùng hủy bỏ việc rời đi
     */
    boolean confirmExitIfNeeded();

    /**
     * Lưu tiến độ dở dang nếu cần, giải phóng bộ đếm thời gian Timeline và dừng phát âm TTS an toàn.
     */
    void finishAndCleanup();

    /**
     * Xử lý phím tắt đặc thù của chế độ học sau khi bộ điều phối đã kiểm tra lớp bảo vệ ô nhập văn bản.
     *
     * @param event sự kiện nhấn phím JavaFX
     * @return true nếu phím tắt đã được chế độ xử lý
     */
    boolean handleKeyEvent(KeyEvent event);

    /**
     * Cập nhật lại toàn bộ nhãn động và chú giải khi ngôn ngữ giao diện thay đổi trực tiếp.
     */
    void refreshLocalization();
}
