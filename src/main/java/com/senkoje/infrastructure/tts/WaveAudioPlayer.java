package com.senkoje.infrastructure.tts;

import java.util.Objects;

/**
 * Giao diện trừu tượng phát trực tiếp bộ đệm âm thanh WAV trong bộ nhớ,
 * cho phép hủy phát tức thì mà không ảnh hưởng tới worker tổng hợp nền và dễ dàng giả lập trong kiểm thử.
 */
interface WaveAudioPlayer {

    /**
     * Phát đồng bộ mảng byte WAV cho đến khi hoàn tất, bị hủy qua stop() hoặc gặp lỗi thiết bị.
     *
     * @param wavBytes dữ liệu WAV hợp lệ đã tổng hợp trước
     * @return kết quả phát âm được phân loại rõ ràng
     */
    WavePlayResult play(byte[] wavBytes);

    /**
     * Dừng ngay luồng phát WAV đang chạy (lũy đẳng và an toàn đa luồng).
     */
    void stop();

    /**
     * Phân loại kết quả phát dữ liệu WAV.
     */
    enum Outcome {
        PLAYED,
        CANCELLED,
        AUDIO_DEVICE_UNAVAILABLE,
        FAILED
    }

    /**
     * Kết quả có cấu trúc trả về sau một lượt phát WAV.
     *
     * @param outcome trạng thái kết thúc
     * @param detailMessage thông tin lỗi chẩn đoán bổ sung (rỗng nếu thành công hoặc bị hủy)
     */
    record WavePlayResult(Outcome outcome, String detailMessage) {

        public WavePlayResult {
            Objects.requireNonNull(outcome, "outcome must not be null");
            detailMessage = detailMessage == null ? "" : detailMessage;
        }
    }
}
