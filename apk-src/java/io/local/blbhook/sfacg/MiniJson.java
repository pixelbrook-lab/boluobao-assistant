package io.local.blbhook.sfacg;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MiniJson {
    private MiniJson() {
    }

    public static Object parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("text must not be null");
        }
        Parser parser = new Parser(text);
        Object value = parser.readValue(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw parser.error("Unexpected trailing content");
        }
        return value;
    }

    public static String stringify(Object value) {
        StringBuilder output = new StringBuilder();
        writeValue(value, output, 0);
        return output.toString();
    }

    private static void writeValue(Object value, StringBuilder output, int depth) {
        if (depth > 256) {
            throw new IllegalArgumentException("JSON nesting is too deep");
        }
        if (value == null) {
            output.append("null");
        } else if (value instanceof String || value instanceof Character) {
            writeString(String.valueOf(value), output);
        } else if (value instanceof Boolean) {
            output.append(value);
        } else if (value instanceof Number) {
            writeNumber((Number) value, output);
        } else if (value instanceof Map) {
            output.append('{');
            boolean first = true;
            for (Object entryObject : ((Map<?, ?>) value).entrySet()) {
                Map.Entry<?, ?> entry = (Map.Entry<?, ?>) entryObject;
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException("JSON object keys must be strings");
                }
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeString((String) entry.getKey(), output);
                output.append(':');
                writeValue(entry.getValue(), output, depth + 1);
            }
            output.append('}');
        } else if (value instanceof Iterable) {
            output.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) value) {
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeValue(item, output, depth + 1);
            }
            output.append(']');
        } else if (value instanceof Object[]) {
            output.append('[');
            Object[] items = (Object[]) value;
            for (int i = 0; i < items.length; i++) {
                if (i > 0) {
                    output.append(',');
                }
                writeValue(items[i], output, depth + 1);
            }
            output.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported JSON value type: " + value.getClass().getName());
        }
    }

    private static void writeNumber(Number value, StringBuilder output) {
        if (value instanceof Double || value instanceof Float) {
            double number = value.doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number)) {
                throw new IllegalArgumentException("Non-finite numbers are not valid JSON");
            }
        }
        String text = value.toString();
        if (value instanceof BigDecimal) {
            text = ((BigDecimal) value).toPlainString();
        }
        output.append(text);
    }

    private static void writeString(String value, StringBuilder output) {
        output.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    output.append("\\\"");
                    break;
                case '\\':
                    output.append("\\\\");
                    break;
                case '\b':
                    output.append("\\b");
                    break;
                case '\f':
                    output.append("\\f");
                    break;
                case '\n':
                    output.append("\\n");
                    break;
                case '\r':
                    output.append("\\r");
                    break;
                case '\t':
                    output.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        output.append(String.format("\\u%04x", (int) c));
                    } else {
                        output.append(c);
                    }
            }
        }
        output.append('"');
    }

    private static final class Parser {
        private final String text;
        private int position;

        private Parser(String text) {
            this.text = text;
        }

        private Object readValue(int depth) {
            if (depth > 256) {
                throw error("JSON nesting is too deep");
            }
            skipWhitespace();
            if (atEnd()) {
                throw error("Expected a JSON value");
            }
            char c = text.charAt(position);
            if (c == '{') {
                return readObject(depth + 1);
            }
            if (c == '[') {
                return readArray(depth + 1);
            }
            if (c == '"') {
                return readString();
            }
            if (c == 't') {
                readLiteral("true");
                return Boolean.TRUE;
            }
            if (c == 'f') {
                readLiteral("false");
                return Boolean.FALSE;
            }
            if (c == 'n') {
                readLiteral("null");
                return null;
            }
            if (c == '-' || (c >= '0' && c <= '9')) {
                return readNumber();
            }
            throw error("Unexpected character");
        }

        private Map<String, Object> readObject(int depth) {
            position++;
            LinkedHashMap<String, Object> result = new LinkedHashMap<String, Object>();
            skipWhitespace();
            if (consume('}')) {
                return result;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || text.charAt(position) != '"') {
                    throw error("Expected an object key");
                }
                String key = readString();
                if (result.containsKey(key)) {
                    throw error("Duplicate object key");
                }
                skipWhitespace();
                expect(':');
                result.put(key, readValue(depth));
                skipWhitespace();
                if (consume('}')) {
                    return result;
                }
                expect(',');
            }
        }

        private List<Object> readArray(int depth) {
            position++;
            ArrayList<Object> result = new ArrayList<Object>();
            skipWhitespace();
            if (consume(']')) {
                return result;
            }
            while (true) {
                result.add(readValue(depth));
                skipWhitespace();
                if (consume(']')) {
                    return result;
                }
                expect(',');
            }
        }

        private String readString() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (!atEnd()) {
                char c = text.charAt(position++);
                if (c == '"') {
                    return result.toString();
                }
                if (c < 0x20) {
                    throw error("Unescaped control character in string");
                }
                if (c != '\\') {
                    result.append(c);
                    continue;
                }
                if (atEnd()) {
                    throw error("Unterminated escape sequence");
                }
                char escaped = text.charAt(position++);
                switch (escaped) {
                    case '"':
                    case '\\':
                    case '/':
                        result.append(escaped);
                        break;
                    case 'b':
                        result.append('\b');
                        break;
                    case 'f':
                        result.append('\f');
                        break;
                    case 'n':
                        result.append('\n');
                        break;
                    case 'r':
                        result.append('\r');
                        break;
                    case 't':
                        result.append('\t');
                        break;
                    case 'u':
                        result.append(readUnicodeEscape());
                        break;
                    default:
                        throw error("Invalid escape sequence");
                }
            }
            throw error("Unterminated string");
        }

        private char readUnicodeEscape() {
            if (position + 4 > text.length()) {
                throw error("Incomplete unicode escape");
            }
            int value = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(text.charAt(position++), 16);
                if (digit < 0) {
                    throw error("Invalid unicode escape");
                }
                value = (value << 4) | digit;
            }
            return (char) value;
        }

        private Number readNumber() {
            int start = position;
            consume('-');
            if (consume('0')) {
                if (!atEnd() && Character.isDigit(text.charAt(position))) {
                    throw error("Leading zero in number");
                }
            } else {
                readDigits(true);
            }
            boolean decimal = false;
            if (consume('.')) {
                decimal = true;
                readDigits(true);
            }
            if (!atEnd() && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
                decimal = true;
                position++;
                if (!atEnd() && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
                    position++;
                }
                readDigits(true);
            }
            String number = text.substring(start, position);
            try {
                if (decimal) {
                    double value = Double.parseDouble(number);
                    if (Double.isInfinite(value) || Double.isNaN(value)) {
                        throw error("Non-finite number");
                    }
                    return value;
                }
                try {
                    return Long.valueOf(number);
                } catch (NumberFormatException ignored) {
                    return new BigDecimal(number);
                }
            } catch (NumberFormatException e) {
                throw error("Invalid number");
            }
        }

        private void readDigits(boolean requireOne) {
            int start = position;
            while (!atEnd() && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
                position++;
            }
            if (requireOne && start == position) {
                throw error("Expected a digit");
            }
        }

        private void readLiteral(String literal) {
            if (!text.regionMatches(position, literal, 0, literal.length())) {
                throw error("Invalid literal");
            }
            position += literal.length();
        }

        private void skipWhitespace() {
            while (!atEnd()) {
                char c = text.charAt(position);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                    position++;
                } else {
                    break;
                }
            }
        }

        private void expect(char expected) {
            if (!consume(expected)) {
                throw error("Expected '" + expected + "'");
            }
        }

        private boolean consume(char expected) {
            if (!atEnd() && text.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private boolean atEnd() {
            return position >= text.length();
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at JSON offset " + position);
        }
    }
}
