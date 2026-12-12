package com.senkoje.app;

import com.senkoje.infrastructure.config.AppDataPathResolver;
import javafx.application.Application;

/**
 * Điểm khởi chạy chính của ứng dụng desktop SenkoJE.
 * Lớp này tách biệt khỏi lớp kế thừa JavaFX Application nhằm đảm bảo khởi chạy ổn định.
 */
public final class Main {

    // Ngăn khởi tạo thể hiện cho lớp điểm khởi chạy tĩnh
    private Main() {
    }

    /**
     * Khởi chạy vòng đời ứng dụng JavaFX SenkoJE hoặc chế độ kiểm tra nhanh khi truyền --smoke-test.
     *
     * @param args các tham số dòng lệnh truyền vào ứng dụng
     */
    public static void main(String[] args) {
        if (hasArgument(args, RuntimeSmokeTest.SMOKE_TEST_ARG)) {
            try {
                RuntimeSmokeTest.run();
                return;
            } catch (Exception exception) {
                System.err.println("SenkoJE runtime smoke test failed: " + exception.getMessage());
                exception.printStackTrace(System.err);
                System.exit(1);
            }
        }
        // Đồng bộ đường dẫn thư mục nhật ký theo hệ điều hành trước khi Logback khởi tạo
        new AppDataPathResolver().configureLogDirectorySystemProperty();
        Application.launch(SenkoJeApplication.class, args);
    }

    private static boolean hasArgument(String[] args, String target) {
        if (args == null) {
            return false;
        }
        for (String arg : args) {
            if (target.equals(arg)) {
                return true;
            }
        }
        return false;
    }
}
