package com.senkoje.domain.generator;

import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.model.ProficiencyLevel;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bản ghi bất biến biểu diễn một mục từ trong kho từ vựng sinh câu,
 * có thể tham chiếu tới từ điển lõi qua entryKey hoặc khai báo nội tuyến độc lập.
 *
 * @param id mã định danh duy nhất của mục từ trong kho sinh câu
 * @param entryKey khóa liên kết tới mục từ trong từ điển lõi (null nếu là mục từ nội tuyến)
 * @param surface mặt chữ dạng từ điển
 * @param reading cách đọc Kana tương ứng
 * @param level trình độ ngôn ngữ áp dụng khi lọc theo giới hạn từ vựng
 * @param pos từ loại đã chuẩn hóa (ví dụ: noun, verb, pronoun, i_adjective, na_adjective)
 * @param wordClass nhóm chia thể tiếng Nhật (bắt buộc với động từ và tính từ tiếng Nhật)
 * @param tags tập nhãn ngữ nghĩa dùng để khớp điều kiện chọn từ
 * @param frames bản đồ khung ngữ nghĩa theo vai trò (ví dụ obj_wo -> tập nhãn đối tượng hợp lệ)
 * @param glossVi nghĩa ngắn tiếng Việt dùng để ghép bản dịch tự nhiên (có thể null)
 * @param glossEn nghĩa ngắn tiếng Anh dùng để ghép bản dịch tự nhiên (có thể null)
 */
public record LexiconEntry(
        String id,
        String entryKey,
        String surface,
        String reading,
        ProficiencyLevel level,
        String pos,
        WordClass wordClass,
        Set<String> tags,
        Map<String, Set<String>> frames,
        String glossVi,
        String glossEn
) {

    private static final Set<String> INFLECTABLE_JA_POS = Set.of("verb", "i_adjective", "na_adjective");

    /**
     * Xác thực các trường bắt buộc, bảo đảm động từ và tính từ tiếng Nhật luôn có wordClass,
     * đồng thời sao chép bất biến các tập nhãn và khung ngữ nghĩa.
     */
    public LexiconEntry {
        id = requireNonBlank(id, "id");
        entryKey = trimToNull(entryKey);
        surface = requireNonBlank(surface, "surface");
        reading = requireNonBlank(reading, "reading");
        Objects.requireNonNull(level, "level must not be null");
        pos = requireNonBlank(pos, "pos");

        if (level.isJlpt() && INFLECTABLE_JA_POS.contains(pos) && wordClass == null) {
            throw new IllegalArgumentException(
                    "Japanese inflectable lexicon entry " + id + " with pos=" + pos + " must declare wordClass"
            );
        }

        tags = normalizeTagSet(tags);
        frames = normalizeFrames(frames);
        glossVi = trimToNull(glossVi);
        glossEn = trimToNull(glossEn);
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static Set<String> normalizeTagSet(Set<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>(rawTags.size());
        for (String tag : rawTags) {
            if (tag != null && !tag.isBlank()) {
                normalized.add(tag.trim());
            }
        }
        return Set.copyOf(normalized);
    }

    private static Map<String, Set<String>> normalizeFrames(Map<String, Set<String>> rawFrames) {
        if (rawFrames == null || rawFrames.isEmpty()) {
            return Map.of();
        }
        Map<String, Set<String>> normalized = new LinkedHashMap<>(rawFrames.size());
        for (Map.Entry<String, Set<String>> entry : rawFrames.entrySet()) {
            String role = trimToNull(entry.getKey());
            if (role == null) {
                throw new IllegalArgumentException("Frame role key must not be null or blank");
            }
            normalized.put(role, normalizeTagSet(entry.getValue()));
        }
        return Collections.unmodifiableMap(normalized);
    }
}
