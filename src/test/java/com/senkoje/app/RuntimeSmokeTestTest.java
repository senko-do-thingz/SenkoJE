package com.senkoje.app;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho quy trình kiểm tra khởi chạy nhanh (RuntimeSmokeTest).
 */
class RuntimeSmokeTestTest {

    @Test
    void runCompletesCleanlyWithoutDisplay() {
        assertDoesNotThrow(RuntimeSmokeTest::run);
    }
}
