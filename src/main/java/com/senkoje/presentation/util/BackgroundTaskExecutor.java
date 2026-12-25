package com.senkoje.presentation.util;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ thực thi tác vụ nền dành cho giao diện JavaFX nhằm đẩy toàn bộ truy vấn SQLite và I/O
 * ra khỏi luồng giao diện chính (JavaFX Application Thread).
 */
public class BackgroundTaskExecutor implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(BackgroundTaskExecutor.class);
    private static final int DEFAULT_POOL_SIZE = 3;

    private final ExecutorService executorService;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * Khởi tạo bộ thực thi nền với nhóm luồng daemon mặc định.
     */
    public BackgroundTaskExecutor() {
        AtomicInteger threadCounter = new AtomicInteger(1);
        this.executorService = Executors.newFixedThreadPool(DEFAULT_POOL_SIZE, runnable -> {
            Thread thread = new Thread(runnable, "senkoje-worker-" + threadCounter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Kiểm tra xem bộ thực thi nền đã được yêu cầu đóng hoặc nhóm luồng đã ngừng nhận tác vụ hay chưa.
     *
     * @return {@code true} nếu bộ thực thi đã đóng
     */
    public boolean isShutdown() {
        return closed.get() || executorService.isShutdown();
    }

    /**
     * Thực thi tác vụ nặng trên luồng nền bằng JavaFX Task và trả kết quả an toàn về luồng JavaFX.
     *
     * @param work tác vụ cần chạy ở nền
     * @param onSuccess hàm xử lý kết quả trên luồng JavaFX (có thể null)
     * @param onError hàm xử lý ngoại lệ trên luồng JavaFX (có thể null)
     * @param <T> kiểu dữ liệu kết quả
     * @return đối tượng JavaFX Task đang được thực thi, hoặc Task đã hủy nếu bộ thực thi đã đóng
     */
    public <T> Task<T> runAsync(Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        Objects.requireNonNull(work, "work must not be null");
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                if (isShutdown()) {
                    cancel(false);
                    return null;
                }
                return work.call();
            }
        };
        if (isShutdown()) {
            // Bộ thực thi đã đóng: bỏ qua gửi tác vụ mới để tránh RejectedExecutionException trên luồng JavaFX
            LOGGER.debug("Skipping background task submission because BackgroundTaskExecutor is already closed");
            task.cancel(false);
            return task;
        }
        task.setOnSucceeded(event -> {
            if (isShutdown()) {
                LOGGER.debug("Suppressing stale onSuccess callback after BackgroundTaskExecutor shutdown");
                return;
            }
            if (onSuccess != null) {
                onSuccess.accept(task.getValue());
            }
        });
        task.setOnFailed(event -> {
            if (isShutdown()) {
                LOGGER.debug("Suppressing stale onError callback after BackgroundTaskExecutor shutdown");
                return;
            }
            Throwable exception = task.getException();
            LOGGER.error("Background task failed", exception);
            if (onError != null) {
                onError.accept(exception);
            }
        });
        try {
            executorService.submit(task);
        } catch (RejectedExecutionException exception) {
            // Xử lý tranh chấp thời điểm giữa kiểm tra isShutdown() và close() đang thực thi đồng thời
            LOGGER.debug("Background task submission rejected during BackgroundTaskExecutor shutdown", exception);
            task.cancel(false);
        }
        return task;
    }

    /**
     * Thực thi một tác vụ không trả về giá trị trên luồng nền.
     *
     * @param work tác vụ nền
     * @param onSuccess hàm gọi lại khi hoàn tất trên luồng JavaFX (có thể null)
     * @param onError hàm xử lý lỗi trên luồng JavaFX (có thể null)
     * @return đối tượng JavaFX Task đang được thực thi, hoặc Task đã hủy nếu bộ thực thi đã đóng
     */
    public Task<Void> runAsyncVoid(Runnable work, Runnable onSuccess, Consumer<Throwable> onError) {
        Objects.requireNonNull(work, "work must not be null");
        return runAsync(() -> {
            work.run();
            return null;
        }, ignored -> {
            if (onSuccess != null) {
                onSuccess.run();
            }
        }, onError);
    }

    /**
     * Thực thi trực tiếp một tác vụ không cần phản hồi về luồng JavaFX (ví dụ lưu cấu hình khi đóng cửa sổ).
     *
     * @param work tác vụ cần chạy ở nền
     */
    public void submitFireAndForget(Runnable work) {
        Objects.requireNonNull(work, "work must not be null");
        if (isShutdown()) {
            LOGGER.debug("Skipping fire-and-forget task submission because BackgroundTaskExecutor is already closed");
            return;
        }
        try {
            executorService.submit(() -> {
                if (isShutdown()) {
                    return;
                }
                try {
                    work.run();
                } catch (RuntimeException exception) {
                    LOGGER.error("Fire-and-forget background task failed", exception);
                }
            });
        } catch (RejectedExecutionException exception) {
            LOGGER.debug("Fire-and-forget task submission rejected during BackgroundTaskExecutor shutdown", exception);
        }
    }

    @Override
    public void close() {
        closed.set(true);
        executorService.shutdownNow();
        try {
            // Chờ ngắn để các tác vụ SQLite đang dở kịp đóng kết nối sạch sẽ trước khi thoát
            executorService.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
