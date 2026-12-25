package com.senkoje.domain.service;

/**
 * Bộ kiểm tra cú pháp JSON nghiêm ngặt theo chuẩn RFC 8259 không phụ thuộc thư viện ngoài,
 * dùng riêng trong tầng miền để đảm bảo cách ly hoàn toàn khỏi Jackson.
 */
final class JsonSyntaxChecker {

    static final int MAX_NESTING_DEPTH = 64;

    private final String input;
    private final int length;
    private int index;

    private JsonSyntaxChecker(String input) {
        this.input = input;
        this.length = input.length();
        this.index = 0;
    }

    /**
     * Kiểm tra chuỗi đầu vào có phải là một giá trị JSON hợp lệ theo RFC 8259 hay không.
     *
     * @param json chuỗi cần kiểm tra cú pháp
     * @return true nếu toàn bộ chuỗi là JSON hợp lệ và không có token thừa ở cuối
     */
    static boolean isValid(String json) {
        if (json == null || json.isEmpty()) {
            return false;
        }
        JsonSyntaxChecker checker = new JsonSyntaxChecker(json);
        checker.skipWhitespace();
        if (checker.index >= checker.length) {
            return false;
        }
        if (!checker.parseValue(0)) {
            return false;
        }
        checker.skipWhitespace();
        return checker.index == checker.length;
    }

    private boolean parseValue(int depth) {
        if (index >= length) {
            return false;
        }
        char current = input.charAt(index);
        return switch (current) {
            case '{' -> parseObject(depth + 1);
            case '[' -> parseArray(depth + 1);
            case '"' -> parseString();
            case 't' -> parseLiteral("true");
            case 'f' -> parseLiteral("false");
            case 'n' -> parseLiteral("null");
            case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> parseNumber();
            default -> false;
        };
    }

    private boolean parseObject(int depth) {
        if (depth > MAX_NESTING_DEPTH) {
            return false;
        }
        // Bỏ qua dấu ngoặc nhọn mở
        index++;
        skipWhitespace();
        if (index < length && input.charAt(index) == '}') {
            index++;
            return true;
        }
        while (true) {
            if (index >= length || input.charAt(index) != '"') {
                return false;
            }
            if (!parseString()) {
                return false;
            }
            skipWhitespace();
            if (index >= length || input.charAt(index) != ':') {
                return false;
            }
            index++;
            skipWhitespace();
            if (!parseValue(depth)) {
                return false;
            }
            skipWhitespace();
            if (index >= length) {
                return false;
            }
            char delimiter = input.charAt(index++);
            if (delimiter == '}') {
                return true;
            }
            if (delimiter != ',') {
                return false;
            }
            skipWhitespace();
        }
    }

    private boolean parseArray(int depth) {
        if (depth > MAX_NESTING_DEPTH) {
            return false;
        }
        // Bỏ qua dấu ngoặc vuông mở
        index++;
        skipWhitespace();
        if (index < length && input.charAt(index) == ']') {
            index++;
            return true;
        }
        while (true) {
            if (!parseValue(depth)) {
                return false;
            }
            skipWhitespace();
            if (index >= length) {
                return false;
            }
            char delimiter = input.charAt(index++);
            if (delimiter == ']') {
                return true;
            }
            if (delimiter != ',') {
                return false;
            }
            skipWhitespace();
        }
    }

    private boolean parseString() {
        if (index >= length || input.charAt(index) != '"') {
            return false;
        }
        index++;
        while (index < length) {
            char current = input.charAt(index++);
            if (current == '"') {
                return true;
            }
            if (current == '\\') {
                if (index >= length) {
                    return false;
                }
                char escaped = input.charAt(index++);
                switch (escaped) {
                    case '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> {
                        // Ký tự thoát hợp lệ theo RFC 8259
                    }
                    case 'u' -> {
                        if (index + 4 > length) {
                            return false;
                        }
                        for (int i = 0; i < 4; i++) {
                            if (!isHexDigit(input.charAt(index++))) {
                                return false;
                            }
                        }
                    }
                    default -> {
                        return false;
                    }
                }
            } else if (current < 0x20) {
                // Từ chối ký tự điều khiển chưa thoát trong chuỗi JSON
                return false;
            }
        }
        return false;
    }

    private boolean parseNumber() {
        if (index < length && input.charAt(index) == '-') {
            index++;
        }
        if (index >= length) {
            return false;
        }
        char firstDigit = input.charAt(index);
        if (firstDigit == '0') {
            index++;
            // Không cho phép số nguyên có chữ số 0 thừa ở đầu như 01 hoặc -00
            if (index < length && isDigit(input.charAt(index))) {
                return false;
            }
        } else if (firstDigit >= '1' && firstDigit <= '9') {
            index++;
            while (index < length && isDigit(input.charAt(index))) {
                index++;
            }
        } else {
            return false;
        }

        if (index < length && input.charAt(index) == '.') {
            index++;
            if (index >= length || !isDigit(input.charAt(index))) {
                return false;
            }
            while (index < length && isDigit(input.charAt(index))) {
                index++;
            }
        }

        if (index < length && (input.charAt(index) == 'e' || input.charAt(index) == 'E')) {
            index++;
            if (index < length && (input.charAt(index) == '+' || input.charAt(index) == '-')) {
                index++;
            }
            if (index >= length || !isDigit(input.charAt(index))) {
                return false;
            }
            while (index < length && isDigit(input.charAt(index))) {
                index++;
            }
        }
        return true;
    }

    private boolean parseLiteral(String literal) {
        if (!input.startsWith(literal, index)) {
            return false;
        }
        index += literal.length();
        return true;
    }

    private void skipWhitespace() {
        while (index < length) {
            char current = input.charAt(index);
            if (current == ' ' || current == '\t' || current == '\n' || current == '\r') {
                index++;
            } else {
                break;
            }
        }
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private static boolean isHexDigit(char ch) {
        return (ch >= '0' && ch <= '9')
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F');
    }
}
