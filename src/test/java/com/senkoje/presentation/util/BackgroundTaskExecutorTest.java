package com.senkoje.presentation.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.concurrent.Task;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link BackgroundTaskExecutor}, xác minh cơ chế bảo vệ khi đóng bộ thực thi
 * không ném {@code RejectedExecutionException} và chặn các callback cũ trên luồng JavaFX.
 */
class BackgroundTaskExecutorTest {

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
        } catch (IllegalStateException alreadyStarted) {
            latch.countDown();
        }
        assertTrue(latch.await(15, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
        Platform.setImplicitExit(false);
    }

    @Test
    void shouldExecuteTasksNormallyBeforeClose() throws Exception {
        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            assertFalse(executor.isShutdown());

            CountDownLatch asyncLatch = new CountDownLatch(1);
            AtomicReference<String> asyncResult = new AtomicReference<>();
            AtomicBoolean callbackOnFxThread = new AtomicBoolean(false);
            runOnFxThread(() -> executor.runAsync(
                    () -> "senkoje-ok",
                    value -> {
                        callbackOnFxThread.set(Platform.isFxApplicationThread());
                        asyncResult.set(value);
                        asyncLatch.countDown();
                    },
                    error -> asyncLatch.countDown()
            ));

            assertTrue(asyncLatch.await(10, TimeUnit.SECONDS));
            assertEquals("senkoje-ok", asyncResult.get());
            assertTrue(callbackOnFxThread.get());

            CountDownLatch fireAndForgetLatch = new CountDownLatch(1);
            executor.submitFireAndForget(fireAndForgetLatch::countDown);
            assertTrue(fireAndForgetLatch.await(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void shouldIgnoreSubmissionsAfterCloseWithoutThrowingRejectedExecutionException() throws Exception {
        BackgroundTaskExecutor executor = new BackgroundTaskExecutor();
        executor.close();
        assertTrue(executor.isShutdown());

        AtomicBoolean workExecuted = new AtomicBoolean(false);
        AtomicBoolean successCalled = new AtomicBoolean(false);
        AtomicBoolean errorCalled = new AtomicBoolean(false);

        AtomicReference<Task<String>> valueTaskRef = new AtomicReference<>();
        AtomicReference<Task<Void>> voidTaskRef = new AtomicReference<>();

        runOnFxThread(() -> {
            valueTaskRef.set(assertDoesNotThrow(() -> executor.runAsync(
                    () -> {
                        workExecuted.set(true);
                        return "ignored";
                    },
                    value -> successCalled.set(true),
                    error -> errorCalled.set(true)
            )));

            voidTaskRef.set(assertDoesNotThrow(() -> executor.runAsyncVoid(
                    () -> workExecuted.set(true),
                    () -> successCalled.set(true),
                    error -> errorCalled.set(true)
            )));

            assertDoesNotThrow(() -> executor.submitFireAndForget(() -> workExecuted.set(true)));
        });

        drainFxQueue();

        assertTrue(valueTaskRef.get().isCancelled());
        assertTrue(voidTaskRef.get().isCancelled());
        assertFalse(workExecuted.get());
        assertFalse(successCalled.get());
        assertFalse(errorCalled.get());
    }

    @Test
    void shouldSuppressQueuedOnSuccessCallbackAfterClose() throws Exception {
        BackgroundTaskExecutor executor = new BackgroundTaskExecutor();
        AtomicBoolean onSuccessCalled = new AtomicBoolean(false);

        // Chạy tác vụ nền và đóng executor ngay trên luồng JavaFX trước khi callback onSucceeded kịp thực thi
        runOnFxThread(() -> {
            Task<String> task = executor.runAsync(
                    () -> "completed-before-close",
                    value -> onSuccessCalled.set(true),
                    error -> {
                    }
            );
            try {
                assertEquals("completed-before-close", task.get(10, TimeUnit.SECONDS));
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
            executor.close();
        });

        drainFxQueue();
        assertFalse(onSuccessCalled.get(), "onSuccess callback must be suppressed once executor is closed");
    }

    @Test
    void shouldSuppressQueuedOnErrorCallbackAfterClose() throws Exception {
        BackgroundTaskExecutor executor = new BackgroundTaskExecutor();
        AtomicBoolean onErrorCalled = new AtomicBoolean(false);

        // Chạy tác vụ thất bại và đóng executor ngay trên luồng JavaFX trước khi callback onFailed kịp thực thi
        runOnFxThread(() -> {
            Task<String> task = executor.runAsync(
                    () -> {
                        throw new IllegalStateException("expected-failure");
                    },
                    value -> {
                    },
                    error -> onErrorCalled.set(true)
            );
            assertThrows(ExecutionException.class, () -> task.get(10, TimeUnit.SECONDS));
            executor.close();
        });

        drainFxQueue();
        assertFalse(onErrorCalled.get(), "onError callback must be suppressed once executor is closed");
    }

    private static void runOnFxThread(Runnable action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS), "Timed out waiting for JavaFX thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            if (failure.get() instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure.get());
        }
    }

    private static void drainFxQueue() throws Exception {
        runOnFxThread(() -> {
            // Đợi toàn bộ sự kiện JavaFX đã xếp hàng trước đó hoàn tất
        });
    }
}
