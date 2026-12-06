package io.local.blbhook.export;

import java.io.IOException;
import java.io.Writer;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class TxtExportWriter {
    private TxtExportWriter() {
    }

    public static String toPlainText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        StringBuilder output = new StringBuilder(html.length());
        int index = 0;
        while (index < html.length()) {
            char current = html.charAt(index);
            if (current == '\r') {
                appendBreak(output, false);
                index++;
                if (index < html.length() && html.charAt(index) == '\n') {
                    index++;
                }
                continue;
            }
            if (current == '\n') {
                appendBreak(output, false);
                index++;
                continue;
            }
            if (current == '<') {
                int end = html.indexOf('>', index + 1);
                if (end < 0) {
                    output.append(current);
                    index++;
                    continue;
                }
                String tag = html.substring(index + 1, end).trim();
                String name = tagName(tag);
                boolean closing = tag.startsWith("/");
                if ("p".equals(name) || "br".equals(name)
                        || ("div".equals(name) && closing)) {
                    appendBreak(output, true);
                } else if ("img".equals(name) && !closing) {
                    appendBreak(output, true);
                    output.append("[插图]");
                    appendBreak(output, true);
                }
                index = end + 1;
                continue;
            }
            if (current == '&') {
                int semicolon = html.indexOf(';', index + 1);
                if (semicolon > index + 1 && semicolon - index <= 12) {
                    String entity = html.substring(index + 1, semicolon);
                    String decoded = decodeEntity(entity);
                    if (decoded != null) {
                        output.append(decoded);
                        index = semicolon + 1;
                        continue;
                    }
                }
            }
            output.append(current);
            index++;
        }
        return cleanLines(output.toString());
    }

    public static String tagHistogram(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        Map<String, Integer> counts = new TreeMap<String, Integer>();
        int index = 0;
        while (index < html.length()) {
            int start = html.indexOf('<', index);
            if (start < 0) {
                break;
            }
            int end = html.indexOf('>', start + 1);
            if (end < 0) {
                break;
            }
            String name = tagName(html.substring(start + 1, end).trim());
            if (!name.isEmpty()) {
                Integer previous = counts.get(name);
                counts.put(name, previous == null ? 1 : previous + 1);
            }
            index = end + 1;
        }
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (result.length() > 0) {
                result.append(',');
            }
            result.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return result.toString();
    }

    public static String suggestedFileName(String title, String volume) {
        return suggestedFileName(title, volume, "txt");
    }

    public static String suggestedFileName(String title, String volume, String extension) {
        String safeTitle = sanitizePart(title, "小说");
        String safeVolume = sanitizePart(volume, "全部");
        String safeExt = sanitizePart(extension, "txt").toLowerCase(Locale.ROOT);
        String suffix = "-" + safeVolume + "." + safeExt;
        int maximumTitle = Math.max(1, 92 - suffix.length());
        if (safeTitle.length() > maximumTitle) {
            safeTitle = safeTitle.substring(0, maximumTitle);
        }
        return safeTitle + suffix;
    }

    static void writeHeader(Writer output, ExportCatalog.Catalog catalog, String exportedAt)
            throws IOException {
        output.write("书名：");
        output.write(catalog.title);
        output.write("\n作者：");
        output.write(catalog.author);
        output.write("\n导出时间：");
        output.write(exportedAt == null ? "" : exportedAt);
        output.write("\n来源：菠萝包轻小说个人缓存\n\n");
    }

    static void writeVolume(Writer output, String title) throws IOException {
        output.write("卷：");
        output.write(title);
        output.write("\n\n");
    }

    static void writeChapter(Writer output, String title, String html) throws IOException {
        output.write("章：");
        output.write(title);
        output.write("\n\n");
        output.write(toPlainText(html));
        output.write("\n\n");
    }

    static void writeSkipped(Writer output, Iterable<ExportTask.Skipped> skipped) throws IOException {
        output.write("未导出章节\n\n");
        for (ExportTask.Skipped item : skipped) {
            output.write(item.volumeTitle);
            output.write(" / ");
            output.write(item.chapterTitle);
            output.write("：");
            output.write(item.reason);
            output.write('\n');
        }
    }

    private static String sanitizePart(String value, String fallback) {
        String source = value == null ? "" : value.trim();
        StringBuilder safe = new StringBuilder(source.length());
        boolean replacement = false;
        for (int index = 0; index < source.length(); index++) {
            char current = source.charAt(index);
            boolean invalid = current < 0x20 || "\\/:*?\"<>|".indexOf(current) >= 0;
            if (invalid) {
                if (!replacement && safe.length() > 0) {
                    safe.append('_');
                }
                replacement = true;
            } else {
                safe.append(current);
                replacement = false;
            }
        }
        int start = 0;
        int end = safe.length();
        while (start < end && (safe.charAt(start) == '.' || safe.charAt(start) == '_'
                || Character.isWhitespace(safe.charAt(start)))) {
            start++;
        }
        while (end > start && (safe.charAt(end - 1) == '.' || safe.charAt(end - 1) == '_'
                || Character.isWhitespace(safe.charAt(end - 1)))) {
            end--;
        }
        String result = safe.substring(start, end).trim();
        return result.isEmpty() ? fallback : result;
    }

    private static String tagName(String tag) {
        if (tag.isEmpty() || tag.charAt(0) == '!' || tag.charAt(0) == '?') {
            return "";
        }
        int index = tag.startsWith("/") ? 1 : 0;
        int start = index;
        while (index < tag.length()) {
            char current = tag.charAt(index);
            if (!(Character.isLetterOrDigit(current) || current == '-' || current == ':')) {
                break;
            }
            index++;
        }
        return index == start ? "" : tag.substring(start, index).toLowerCase(Locale.ROOT);
    }

    private static String decodeEntity(String entity) {
        if ("amp".equals(entity)) {
            return "&";
        }
        if ("lt".equals(entity)) {
            return "<";
        }
        if ("gt".equals(entity)) {
            return ">";
        }
        if ("quot".equals(entity)) {
            return "\"";
        }
        if ("apos".equals(entity)) {
            return "'";
        }
        if ("nbsp".equals(entity)) {
            return " ";
        }
        if (entity.charAt(0) != '#') {
            return null;
        }
        try {
            final int codePoint;
            if (entity.length() > 2 && (entity.charAt(1) == 'x' || entity.charAt(1) == 'X')) {
                codePoint = Integer.parseInt(entity.substring(2), 16);
            } else {
                codePoint = Integer.parseInt(entity.substring(1), 10);
            }
            if (!Character.isValidCodePoint(codePoint) || codePoint == 0
                    || (codePoint >= 0xD800 && codePoint <= 0xDFFF)) {
                return null;
            }
            return new String(Character.toChars(codePoint));
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private static void appendBreak(StringBuilder output, boolean paragraph) {
        int length = output.length();
        if (length == 0) {
            return;
        }
        int existing = 0;
        for (int index = length - 1; index >= 0 && output.charAt(index) == '\n'; index--) {
            existing++;
        }
        int wanted = paragraph ? 2 : 1;
        while (existing < wanted) {
            output.append('\n');
            existing++;
        }
    }

    private static String cleanLines(String value) {
        String[] lines = value.split("\n", -1);
        StringBuilder clean = new StringBuilder(value.length());
        int blankLines = 0;
        for (String line : lines) {
            int end = line.length();
            while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
                end--;
            }
            String trimmed = line.substring(0, end);
            if (trimmed.isEmpty()) {
                blankLines++;
                continue;
            }
            if (clean.length() > 0) {
                int count = Math.min(blankLines + 1, 2);
                for (int index = 0; index < count; index++) {
                    clean.append('\n');
                }
            }
            clean.append(trimmed);
            blankLines = 0;
        }
        return clean.toString();
    }
}
