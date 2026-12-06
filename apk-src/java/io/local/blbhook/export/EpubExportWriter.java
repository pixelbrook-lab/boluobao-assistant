package io.local.blbhook.export;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class EpubExportWriter implements Closeable {
    private static final byte[] MIMETYPE_BYTES =
            "application/epub+zip".getBytes(StandardCharsets.US_ASCII);
    private static final DateTimeFormatter OPF_MODIFIED =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    private static final class ChapterEntry {
        final String id;
        final String href;
        final int volumeIndex;
        final String volumeTitle;
        final String chapterTitle;

        ChapterEntry(String id, String href, int volumeIndex, String volumeTitle,
                     String chapterTitle) {
            this.id = id;
            this.href = href;
            this.volumeIndex = volumeIndex;
            this.volumeTitle = volumeTitle;
            this.chapterTitle = chapterTitle;
        }
    }

    private final ExportCatalog.Catalog catalog;
    private final String bookUuid;
    private final ZipOutputStream zip;
    private final List<ChapterEntry> exportedChapters = new ArrayList<ChapterEntry>();
    private int lastVolumeWritten = -1;
    private boolean finished;
    private boolean closed;

    public EpubExportWriter(OutputStream outputStream, ExportCatalog.Catalog catalog,
                            String exportedAt) throws IOException {
        if (outputStream == null || catalog == null) {
            throw new IllegalArgumentException("outputStream and catalog are required");
        }
        this.catalog = catalog;
        this.bookUuid = "urn:uuid:" + UUID.randomUUID().toString();
        this.zip = new ZipOutputStream(outputStream, StandardCharsets.UTF_8);
        writeMimetypeEntry();
        writeUtf8Entry("META-INF/container.xml", containerXml());
        writeUtf8Entry("OEBPS/style.css", defaultCss());
        writeUtf8Entry("OEBPS/title.xhtml", titlePageXhtml(exportedAt));
    }

    public void writeChapter(int volumeIndex, String volumeTitle, String chapterTitle, String html)
            throws IOException {
        if (finished || closed) {
            throw new IllegalStateException("EPUB writer already finished");
        }
        int ordinal = exportedChapters.size() + 1;
        String id = String.format(Locale.ROOT, "chap_%05d", ordinal);
        String fileName = id + ".xhtml";
        boolean newVolume = volumeIndex != lastVolumeWritten;
        lastVolumeWritten = volumeIndex;
        writeUtf8Entry("OEBPS/" + fileName,
                chapterXhtml(newVolume ? volumeTitle : null, chapterTitle, html));
        exportedChapters.add(new ChapterEntry(id, fileName, volumeIndex,
                volumeTitle == null ? "" : volumeTitle, chapterTitle == null ? "" : chapterTitle));
    }

    public void finish(String exportedAt, List<ExportTask.Skipped> skipped) throws IOException {
        if (finished || closed) {
            return;
        }
        finished = true;
        boolean hasSkipped = skipped != null && !skipped.isEmpty();
        if (hasSkipped) {
            writeUtf8Entry("OEBPS/skipped.xhtml", skippedXhtml(skipped));
        }
        writeUtf8Entry("OEBPS/nav.xhtml", navXhtml(hasSkipped));
        writeUtf8Entry("OEBPS/toc.ncx", tocNcx(hasSkipped));
        writeUtf8Entry("OEBPS/content.opf", contentOpf(hasSkipped));
        zip.finish();
        zip.flush();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        zip.close();
    }

    static String escapeXml(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            int codePoint = value.codePointAt(index);
            int charCount = Character.charCount(codePoint);
            index += charCount;
            if (!isValidXmlCodePoint(codePoint)) {
                continue;
            }
            if (codePoint == '&') {
                out.append("&amp;");
            } else if (codePoint == '<') {
                out.append("&lt;");
            } else if (codePoint == '>') {
                out.append("&gt;");
            } else if (codePoint == '"') {
                out.append("&quot;");
            } else if (codePoint == '\'') {
                out.append("&#39;");
            } else {
                out.appendCodePoint(codePoint);
            }
        }
        return out.toString();
    }

    private static boolean isValidXmlCodePoint(int cp) {
        return cp == 0x9 || cp == 0xA || cp == 0xD
                || (cp >= 0x20 && cp <= 0xD7FF)
                || (cp >= 0xE000 && cp <= 0xFFFD)
                || (cp >= 0x10000 && cp <= 0x10FFFF);
    }

    private void writeMimetypeEntry() throws IOException {
        ZipEntry entry = new ZipEntry("mimetype");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(MIMETYPE_BYTES.length);
        entry.setCompressedSize(MIMETYPE_BYTES.length);
        CRC32 crc = new CRC32();
        crc.update(MIMETYPE_BYTES);
        entry.setCrc(crc.getValue());
        entry.setExtra(null);
        zip.putNextEntry(entry);
        zip.write(MIMETYPE_BYTES);
        zip.closeEntry();
    }

    private void writeUtf8Entry(String path, String content) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private String containerXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n"
                + "  <rootfiles>\n"
                + "    <rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/>\n"
                + "  </rootfiles>\n"
                + "</container>\n";
    }

    private String defaultCss() {
        return "body { font-family: serif; line-height: 1.75; margin: 1em; }\n"
                + "h1 { font-size: 1.3em; margin: 0.6em 0 1em 0; }\n"
                + "p.vol { color: #666666; font-size: 0.9em; margin: 0 0 0.3em 0; }\n"
                + "p.meta { color: #555555; font-size: 0.95em; text-indent: 0; margin: 0.3em 0; }\n"
                + "p { text-indent: 2em; margin: 0.55em 0; }\n"
                + "p.illus { text-indent: 0; text-align: center; color: #777777; }\n"
                + "ul { padding-left: 1.2em; }\n"
                + "li { margin: 0.35em 0; }\n";
    }

    private String titlePageXhtml(String exportedAt) {
        String author = catalog.author == null || catalog.author.isEmpty()
                ? "未知" : catalog.author;
        StringBuilder sb = new StringBuilder();
        sb.append(xhtmlHeader(catalog.title));
        sb.append("<h1>").append(escapeXml(catalog.title)).append("</h1>\n");
        sb.append("<p class=\"meta\">作者：").append(escapeXml(author)).append("</p>\n");
        sb.append("<p class=\"meta\">导出时间：")
                .append(escapeXml(exportedAt == null ? "" : exportedAt)).append("</p>\n");
        sb.append("<p class=\"meta\">来源：菠萝包轻小说个人缓存</p>\n");
        sb.append("</body>\n</html>\n");
        return sb.toString();
    }

    private String chapterXhtml(String volumeHeading, String chapterTitle, String html) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append(xhtmlHeader(chapterTitle));
        if (volumeHeading != null && !volumeHeading.isEmpty()) {
            sb.append("<p class=\"vol\">").append(escapeXml(volumeHeading)).append("</p>\n");
        }
        sb.append("<h1>").append(escapeXml(chapterTitle == null ? "" : chapterTitle)).append("</h1>\n");
        String plain = TxtExportWriter.toPlainText(html);
        if (!plain.isEmpty()) {
            String[] lines = plain.split("\n", -1);
            for (String line : lines) {
                if (line.isEmpty()) {
                    continue;
                }
                if ("[插图]".equals(line)) {
                    sb.append("<p class=\"illus\">[插图]</p>\n");
                } else {
                    sb.append("<p>").append(escapeXml(line)).append("</p>\n");
                }
            }
        }
        sb.append("</body>\n</html>\n");
        return sb.toString();
    }

    private String skippedXhtml(List<ExportTask.Skipped> skipped) {
        StringBuilder sb = new StringBuilder();
        sb.append(xhtmlHeader("未导出章节"));
        sb.append("<h1>未导出章节</h1>\n<ul>\n");
        for (ExportTask.Skipped item : skipped) {
            sb.append("<li>").append(escapeXml(item.volumeTitle))
                    .append(" / ").append(escapeXml(item.chapterTitle))
                    .append("：").append(escapeXml(item.reason))
                    .append("</li>\n");
        }
        sb.append("</ul>\n</body>\n</html>\n");
        return sb.toString();
    }

    private String navXhtml(boolean hasSkipped) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<!DOCTYPE html>\n")
                .append("<html xmlns=\"http://www.w3.org/1999/xhtml\"")
                .append(" xmlns:epub=\"http://www.idpf.org/2007/ops\"")
                .append(" xml:lang=\"zh-CN\" lang=\"zh-CN\">\n")
                .append("<head>\n")
                .append("<meta charset=\"UTF-8\"/>\n")
                .append("<title>目录</title>\n")
                .append("<link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>\n")
                .append("</head>\n<body>\n")
                .append("<nav epub:type=\"toc\" id=\"toc\">\n")
                .append("<h1>目录</h1>\n<ol>\n");
        sb.append("<li><a href=\"title.xhtml\">").append(escapeXml(catalog.title)).append("</a></li>\n");
        Map<Integer, List<ChapterEntry>> grouped = groupByVolume();
        for (List<ChapterEntry> chapters : grouped.values()) {
            ChapterEntry first = chapters.get(0);
            sb.append("<li><a href=\"").append(first.href).append("\">")
                    .append(escapeXml(first.volumeTitle)).append("</a>\n<ol>\n");
            for (ChapterEntry ch : chapters) {
                sb.append("<li><a href=\"").append(ch.href).append("\">")
                        .append(escapeXml(ch.chapterTitle)).append("</a></li>\n");
            }
            sb.append("</ol>\n</li>\n");
        }
        if (hasSkipped) {
            sb.append("<li><a href=\"skipped.xhtml\">未导出章节</a></li>\n");
        }
        sb.append("</ol>\n</nav>\n</body>\n</html>\n");
        return sb.toString();
    }

    private String tocNcx(boolean hasSkipped) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\">\n")
                .append("<head>\n")
                .append("  <meta name=\"dtb:uid\" content=\"").append(escapeXml(bookUuid)).append("\"/>\n")
                .append("  <meta name=\"dtb:depth\" content=\"2\"/>\n")
                .append("  <meta name=\"dtb:totalPageCount\" content=\"0\"/>\n")
                .append("  <meta name=\"dtb:maxPageNumber\" content=\"0\"/>\n")
                .append("</head>\n")
                .append("<docTitle><text>").append(escapeXml(catalog.title)).append("</text></docTitle>\n")
                .append("<navMap>\n");
        int order = 1;
        sb.append("  <navPoint id=\"np-title\" playOrder=\"").append(order++).append("\">\n")
                .append("    <navLabel><text>").append(escapeXml(catalog.title)).append("</text></navLabel>\n")
                .append("    <content src=\"title.xhtml\"/>\n  </navPoint>\n");
        Map<Integer, List<ChapterEntry>> grouped = groupByVolume();
        for (List<ChapterEntry> chapters : grouped.values()) {
            ChapterEntry first = chapters.get(0);
            int volOrder = order++;
            sb.append("  <navPoint id=\"np-vol-").append(first.volumeIndex)
                    .append("\" playOrder=\"").append(volOrder).append("\">\n")
                    .append("    <navLabel><text>").append(escapeXml(first.volumeTitle))
                    .append("</text></navLabel>\n")
                    .append("    <content src=\"").append(first.href).append("\"/>\n");
            for (ChapterEntry ch : chapters) {
                sb.append("    <navPoint id=\"np-").append(ch.id)
                        .append("\" playOrder=\"").append(order++).append("\">\n")
                        .append("      <navLabel><text>").append(escapeXml(ch.chapterTitle))
                        .append("</text></navLabel>\n")
                        .append("      <content src=\"").append(ch.href).append("\"/>\n")
                        .append("    </navPoint>\n");
            }
            sb.append("  </navPoint>\n");
        }
        if (hasSkipped) {
            sb.append("  <navPoint id=\"np-skipped\" playOrder=\"").append(order++).append("\">\n")
                    .append("    <navLabel><text>未导出章节</text></navLabel>\n")
                    .append("    <content src=\"skipped.xhtml\"/>\n  </navPoint>\n");
        }
        sb.append("</navMap>\n</ncx>\n");
        return sb.toString();
    }

    private String contentOpf(boolean hasSkipped) {
        String author = catalog.author == null || catalog.author.isEmpty()
                ? "未知" : catalog.author;
        String modified = OPF_MODIFIED.format(Instant.now());
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\"")
                .append(" unique-identifier=\"bookid\">\n")
                .append("  <metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
                .append("    <dc:identifier id=\"bookid\">").append(escapeXml(bookUuid))
                .append("</dc:identifier>\n")
                .append("    <dc:title>").append(escapeXml(catalog.title)).append("</dc:title>\n")
                .append("    <dc:creator>").append(escapeXml(author)).append("</dc:creator>\n")
                .append("    <dc:language>zh-CN</dc:language>\n")
                .append("    <meta property=\"dcterms:modified\">").append(modified).append("</meta>\n")
                .append("  </metadata>\n")
                .append("  <manifest>\n")
                .append("    <item id=\"style\" href=\"style.css\" media-type=\"text/css\"/>\n")
                .append("    <item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
                .append("    <item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
                .append("    <item id=\"title\" href=\"title.xhtml\" media-type=\"application/xhtml+xml\"/>\n");
        for (ChapterEntry ch : exportedChapters) {
            sb.append("    <item id=\"").append(ch.id).append("\" href=\"").append(ch.href)
                    .append("\" media-type=\"application/xhtml+xml\"/>\n");
        }
        if (hasSkipped) {
            sb.append("    <item id=\"skipped\" href=\"skipped.xhtml\" media-type=\"application/xhtml+xml\"/>\n");
        }
        sb.append("  </manifest>\n")
                .append("  <spine toc=\"ncx\">\n")
                .append("    <itemref idref=\"title\"/>\n");
        for (ChapterEntry ch : exportedChapters) {
            sb.append("    <itemref idref=\"").append(ch.id).append("\"/>\n");
        }
        if (hasSkipped) {
            sb.append("    <itemref idref=\"skipped\"/>\n");
        }
        sb.append("  </spine>\n</package>\n");
        return sb.toString();
    }

    private Map<Integer, List<ChapterEntry>> groupByVolume() {
        Map<Integer, List<ChapterEntry>> grouped = new LinkedHashMap<Integer, List<ChapterEntry>>();
        for (ChapterEntry ch : exportedChapters) {
            List<ChapterEntry> list = grouped.get(ch.volumeIndex);
            if (list == null) {
                list = new ArrayList<ChapterEntry>();
                grouped.put(ch.volumeIndex, list);
            }
            list.add(ch);
        }
        return grouped;
    }

    private String xhtmlHeader(String title) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE html>\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\" xml:lang=\"zh-CN\" lang=\"zh-CN\">\n"
                + "<head>\n"
                + "<meta charset=\"UTF-8\"/>\n"
                + "<title>" + escapeXml(title == null ? "" : title) + "</title>\n"
                + "<link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/>\n"
                + "</head>\n<body>\n";
    }
}
