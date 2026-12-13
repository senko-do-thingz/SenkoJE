package com.senkoje.domain.model;

/**
 * Nguồn dữ liệu của thông tin chữ Hán đang được hiển thị cho người dùng.
 */
public enum KanjiDataSource {
    /**
     * Nạp trực tiếp từ bộ dữ liệu Jouyou Kanji ngoại tuyến đóng gói sẵn trong ứng dụng.
     */
    OFFLINE_DATASET,

    /**
     * Đọc từ bảng bộ nhớ đệm SQLite cục bộ sau khi đã tải trực tuyến trước đó.
     */
    ONLINE_CACHE,

    /**
     * Vừa tải trực tiếp từ API từ điển Kanji trực tuyến khi người dùng chủ động bật tùy chọn.
     */
    ONLINE_API
}
