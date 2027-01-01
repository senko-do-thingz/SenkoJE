package com.senkoje.domain.generator;

import com.senkoje.domain.conjugation.ConjugationForm;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Giao diện niêm phong biểu diễn một thành phần cấu tạo trong mẫu câu sinh tự động.
 * Bao gồm đoạn văn bản cố định, ô điền từ vựng có ràng buộc ngữ nghĩa,
 * nhóm tùy chọn nguyên tử và token cố định đã gắn siêu dữ liệu từ điển.
 */
public sealed interface TemplatePart
        permits TemplatePart.LiteralPart,
                TemplatePart.SlotPart,
                TemplatePart.OptionalGroupPart,
                TemplatePart.FixedTokenPart {

    /**
     * Thu thập toàn bộ tên ô từ vựng được khai báo trong thành phần này (bao gồm bên trong nhóm tùy chọn).
     *
     * @param sink tập đích nhận tên các ô từ vựng
     */
    default void collectSlotNames(Set<String> sink) {
        if (this instanceof SlotPart slot) {
            sink.add(slot.name());
        } else if (this instanceof OptionalGroupPart group) {
            for (TemplatePart child : group.parts()) {
                child.collectSlotNames(sink);
            }
        }
    }

    /**
     * Thành phần văn bản cố định (trợ từ, đuôi câu, dấu câu hoặc cụm từ cố định có kèm cách đọc Kana),
     * trong đó khóa từ điển luôn là null.
     *
     * @param text nội dung văn bản cố định
     * @param reading cách đọc Kana tương ứng (mặc định bằng text nếu không khai báo riêng)
     */
    record LiteralPart(String text, String reading) implements TemplatePart {

        /**
         * Xác thực đoạn văn bản cố định không null và không rỗng, đồng thời đặt mặc định cách đọc bằng text nếu rỗng.
         */
        public LiteralPart {
            if (text == null || text.isEmpty()) {
                throw new IllegalArgumentException("LiteralPart text must not be null or empty");
            }
            if (reading == null || reading.isEmpty()) {
                reading = text;
            }
        }

        /**
         * Hàm khởi tạo tương thích ngược khi mặt chữ và cách đọc trùng nhau.
         *
         * @param text nội dung văn bản cố định
         */
        public LiteralPart(String text) {
            this(text, text);
        }
    }

    /**
     * Thành phần token cố định đã dựng sẵn (phục vụ kho câu mẫu tuyển chọn có gắn khóa từ điển
     * để hỗ trợ tra cứu tương tác mà không cần điền ô từ vựng).
     *
     * @param token đơn vị token hoàn chỉnh sẽ được phát ra nguyên vẹn khi hiện thực hóa mẫu câu
     */
    record FixedTokenPart(SentenceToken token) implements TemplatePart {

        /**
         * Xác thực token cố định không null.
         */
        public FixedTokenPart {
            Objects.requireNonNull(token, "FixedTokenPart token must not be null");
        }
    }

    /**
     * Thành phần ô điền từ vựng hỗ trợ lọc từ loại, nhãn ngữ nghĩa, ràng buộc khung động từ,
     * chia thể tiếng Nhật (đơn hoặc theo chuỗi) và biến đổi hình thái tiếng Anh.
     *
     * @param name tên duy nhất của ô trong mẫu câu (ví dụ: SUBJ, OBJ, VERB)
     * @param pos từ loại yêu cầu đã chuẩn hóa (ví dụ: noun, verb, pronoun)
     * @param requiredTags tập nhãn ngữ nghĩa bắt buộc mục từ phải có
     * @param fromFrameOf tên ô neo mà ô này phụ thuộc khung ngữ nghĩa (có thể null)
     * @param frameRole vai trò trong khung ngữ nghĩa của ô neo, ví dụ obj_wo (bắt buộc khi có fromFrameOf)
     * @param requiresFrameRole vai trò khung mà mục từ ở ô này bắt buộc phải khai báo (có thể null)
     * @param conjugationForm thể chia ngữ pháp tiếng Nhật đầu tiên cần áp dụng (có thể null nếu giữ nguyên dạng)
     * @param conjugationChain chuỗi thể chia ngữ pháp tiếng Nhật áp dụng tuần tự (rỗng nếu giữ nguyên dạng)
     * @param englishForm dạng biến đổi hình thái tiếng Anh cần áp dụng (có thể null)
     * @param agreeWithSlot tên ô chủ ngữ để chia hòa hợp động từ tiếng Anh (bắt buộc với PRESENT_AGREE / PAST_BE_AGREE)
     */
    record SlotPart(
            String name,
            String pos,
            Set<String> requiredTags,
            String fromFrameOf,
            String frameRole,
            String requiresFrameRole,
            ConjugationForm conjugationForm,
            List<ConjugationForm> conjugationChain,
            EnglishInflectionForm englishForm,
            String agreeWithSlot
    ) implements TemplatePart {

        /**
         * Hàm khởi tạo tương thích ngược chỉ định một thể chia tiếng Nhật đơn (hoặc null).
         *
         * @param name tên duy nhất của ô trong mẫu câu
         * @param pos từ loại yêu cầu đã chuẩn hóa
         * @param requiredTags tập nhãn ngữ nghĩa bắt buộc
         * @param fromFrameOf tên ô neo phụ thuộc khung (có thể null)
         * @param frameRole vai trò trong khung ngữ nghĩa (có thể null)
         * @param requiresFrameRole vai trò khung bắt buộc khai báo ở mục từ này (có thể null)
         * @param conjugationForm thể chia ngữ pháp đơn (có thể null)
         */
        public SlotPart(
                String name,
                String pos,
                Set<String> requiredTags,
                String fromFrameOf,
                String frameRole,
                String requiresFrameRole,
                ConjugationForm conjugationForm
        ) {
            this(
                    name,
                    pos,
                    requiredTags,
                    fromFrameOf,
                    frameRole,
                    requiresFrameRole,
                    conjugationForm,
                    conjugationForm == null ? List.of() : List.of(conjugationForm),
                    null,
                    null
            );
        }

        /**
         * Hàm khởi tạo tương thích ngược 8 tham số cho mẫu câu tiếng Nhật có chuỗi chia thể.
         *
         * @param name tên duy nhất của ô trong mẫu câu
         * @param pos từ loại yêu cầu đã chuẩn hóa
         * @param requiredTags tập nhãn ngữ nghĩa bắt buộc
         * @param fromFrameOf tên ô neo phụ thuộc khung (có thể null)
         * @param frameRole vai trò trong khung ngữ nghĩa (có thể null)
         * @param requiresFrameRole vai trò khung bắt buộc khai báo ở mục từ này (có thể null)
         * @param conjugationForm thể chia ngữ pháp đầu tiên (có thể null)
         * @param conjugationChain chuỗi thể chia ngữ pháp tuần tự (có thể rỗng)
         */
        public SlotPart(
                String name,
                String pos,
                Set<String> requiredTags,
                String fromFrameOf,
                String frameRole,
                String requiresFrameRole,
                ConjugationForm conjugationForm,
                List<ConjugationForm> conjugationChain
        ) {
            this(
                    name,
                    pos,
                    requiredTags,
                    fromFrameOf,
                    frameRole,
                    requiresFrameRole,
                    conjugationForm,
                    conjugationChain,
                    null,
                    null
            );
        }

        /**
         * Chuẩn hóa và kiểm tra các điều kiện bất biến của ô từ vựng,
         * đồng bộ nhất quán giữa {@code conjugationForm}, {@code conjugationChain},
         * {@code englishForm} và {@code agreeWithSlot}.
         */
        public SlotPart {
            name = requireNonBlank(name, "name");
            pos = requireNonBlank(pos, "pos");
            requiredTags = normalizeTagSet(requiredTags);
            fromFrameOf = trimToNull(fromFrameOf);
            frameRole = trimToNull(frameRole);
            requiresFrameRole = trimToNull(requiresFrameRole);
            agreeWithSlot = trimToNull(agreeWithSlot);

            if ((fromFrameOf == null) != (frameRole == null)) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " must specify both fromFrameOf and frameRole together"
                );
            }
            if (fromFrameOf != null && fromFrameOf.equals(name)) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " cannot depend on its own frame"
                );
            }

            if (conjugationChain == null) {
                conjugationChain = List.of();
            } else {
                for (ConjugationForm form : conjugationChain) {
                    Objects.requireNonNull(form, "SlotPart " + name + " conjugationChain must not contain null");
                }
                conjugationChain = List.copyOf(conjugationChain);
            }

            if (!conjugationChain.isEmpty() && conjugationForm == null) {
                conjugationForm = conjugationChain.getFirst();
            } else if (conjugationChain.isEmpty() && conjugationForm != null) {
                conjugationChain = List.of(conjugationForm);
            } else if (!conjugationChain.isEmpty() && !conjugationChain.getFirst().equals(conjugationForm)) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " has conflicting conjugationForm (" + conjugationForm
                                + ") and conjugationChain (" + conjugationChain + ")"
                );
            }

            if (englishForm != null && !conjugationChain.isEmpty()) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " cannot combine Japanese conjugationChain and English englishForm"
                );
            }
            if (agreeWithSlot != null && agreeWithSlot.equals(name)) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " cannot agree with itself"
                );
            }
            if ((englishForm == EnglishInflectionForm.PRESENT_AGREE
                    || englishForm == EnglishInflectionForm.PAST_BE_AGREE)
                    && agreeWithSlot == null) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " with " + englishForm + " must specify agreeWithSlot"
                );
            }
            if (agreeWithSlot != null && englishForm == null) {
                throw new IllegalArgumentException(
                        "SlotPart " + name + " specifying agreeWithSlot must also specify englishForm"
                );
            }
        }

        /**
         * Kiểm tra ô này có phụ thuộc vào khung ngữ nghĩa của một ô neo khác hay không.
         *
         * @return true nếu có khai báo fromFrameOf
         */
        public boolean isFrameDependent() {
            return fromFrameOf != null;
        }
    }

    /**
     * Nhóm thành phần tùy chọn được quyết định nguyên tử theo xác suất,
     * đảm bảo trợ từ đi kèm (như は) không bao giờ bị lẻ loi khi chủ ngữ được lược bỏ.
     *
     * @param groupId mã định danh của nhóm tùy chọn trong mẫu câu
     * @param probability xác suất xuất hiện nằm trong đoạn [0.0, 1.0]
     * @param parts danh sách thành phần con đi cùng nhau một cách nguyên tử
     */
    record OptionalGroupPart(
            String groupId,
            double probability,
            List<TemplatePart> parts
    ) implements TemplatePart {

        /**
         * Xác thực mã nhóm, xác suất hợp lệ và danh sách thành phần con không rỗng.
         */
        public OptionalGroupPart {
            groupId = requireNonBlank(groupId, "groupId");
            if (Double.isNaN(probability) || probability < 0.0 || probability > 1.0) {
                throw new IllegalArgumentException(
                        "OptionalGroupPart probability must be in [0.0, 1.0]: " + probability
                );
            }
            Objects.requireNonNull(parts, "parts must not be null");
            if (parts.isEmpty()) {
                throw new IllegalArgumentException("OptionalGroupPart parts must not be empty");
            }
            for (TemplatePart part : parts) {
                Objects.requireNonNull(part, "OptionalGroupPart child part must not be null");
            }
            parts = List.copyOf(parts);
        }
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

    private static Set<String> normalizeTagSet(Set<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>(tags.size());
        for (String tag : tags) {
            if (tag != null && !tag.isBlank()) {
                normalized.add(tag.trim());
            }
        }
        return Set.copyOf(normalized);
    }
}
