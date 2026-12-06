package io.local.blbhook.export;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ExportTask {
    public enum Format {
        TXT("text/plain", "txt"),
        EPUB("application/epub+zip", "epub");

        public final String mimeType;
        public final String extension;

        Format(String mimeType, String extension) {
            this.mimeType = mimeType;
            this.extension = extension;
        }
    }

    public interface ChapterLoader {
        String load(long chapId) throws Exception;
    }

    public interface ChapterDeleter {
        boolean delete(long chapId) throws Exception;
    }

    public interface Cancellation {
        boolean isCancelled();
    }

    public interface ProgressListener {
        void onProgress(Progress progress);
    }

    private interface ExportSink {
        void onStart(ExportCatalog.Catalog catalog, String exportedAt) throws IOException;

        void onVolume(int volumeIndex, String volumeTitle) throws IOException;

        void onChapter(int volumeIndex, String volumeTitle, String chapterTitle, String html)
                throws IOException;

        void onFinish(String exportedAt, List<Skipped> skippedChapters) throws IOException;
    }

    public static final class Progress {
        public final String volumeTitle;
        public final String chapterTitle;
        public final int exported;
        public final int fetched;
        public final int skipped;
        public final int processed;
        public final int total;

        Progress(String volumeTitle, String chapterTitle, int exported, int skipped,
                 int processed, int total) {
            this(volumeTitle, chapterTitle, exported, 0, skipped, processed, total);
        }

        Progress(String volumeTitle, String chapterTitle, int exported, int fetched, int skipped,
                 int processed, int total) {
            this.volumeTitle = volumeTitle;
            this.chapterTitle = chapterTitle;
            this.exported = exported;
            this.fetched = fetched;
            this.skipped = skipped;
            this.processed = processed;
            this.total = total;
        }
    }

    public static final class Skipped {
        public final String volumeTitle;
        public final String chapterTitle;
        public final String reason;

        Skipped(String volumeTitle, String chapterTitle, String reason) {
            this.volumeTitle = volumeTitle;
            this.chapterTitle = chapterTitle;
            this.reason = reason;
        }
    }

    public static final class Result {
        public final int exported;
        public final int fetched;
        public final int skipped;
        public final int cleaned;
        public final boolean cancelled;
        public final List<Skipped> skippedChapters;
        public final Set<Long> fetchedChapIds;

        Result(int exported, int skipped, boolean cancelled, List<Skipped> skippedChapters) {
            this(exported, 0, skipped, 0, cancelled, skippedChapters, Collections.<Long>emptySet());
        }

        Result(int exported, int fetched, int skipped, int cleaned, boolean cancelled,
               List<Skipped> skippedChapters, Set<Long> fetchedChapIds) {
            this.exported = exported;
            this.fetched = fetched;
            this.skipped = skipped;
            this.cleaned = cleaned;
            this.cancelled = cancelled;
            this.skippedChapters = skippedChapters;
            this.fetchedChapIds = Collections.unmodifiableSet(new LinkedHashSet<Long>(fetchedChapIds));
        }
    }

    private final ChapterLoader loader;
    private final ChapterFetcher fetcher;
    private final ChapterDeleter deleter;
    private final Cancellation cancellation;
    private final ProgressListener progressListener;

    public ExportTask(ChapterLoader loader, Cancellation cancellation,
                      ProgressListener progressListener) {
        this(loader, null, null, cancellation, progressListener);
    }

    public ExportTask(ChapterLoader loader, ChapterFetcher fetcher, ChapterDeleter deleter,
                      Cancellation cancellation, ProgressListener progressListener) {
        if (loader == null || cancellation == null) {
            throw new IllegalArgumentException("loader and cancellation are required");
        }
        this.loader = loader;
        this.fetcher = fetcher;
        this.deleter = deleter;
        this.cancellation = cancellation;
        this.progressListener = progressListener;
    }

    public Result run(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                      String exportedAt, Writer output) throws IOException {
        return runTxt(catalog, selectedVolumes, exportedAt, output, false);
    }

    public Result runTxt(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                         String exportedAt, final Writer output, boolean cleanupFetched)
            throws IOException {
        if (output == null) {
            throw new IllegalArgumentException("output is required");
        }
        return runWithSink(catalog, selectedVolumes, exportedAt, cleanupFetched, new ExportSink() {
            @Override
            public void onStart(ExportCatalog.Catalog cat, String time) throws IOException {
                TxtExportWriter.writeHeader(output, cat, time);
            }

            @Override
            public void onVolume(int volumeIndex, String volumeTitle) throws IOException {
                TxtExportWriter.writeVolume(output, volumeTitle);
            }

            @Override
            public void onChapter(int volumeIndex, String volumeTitle, String chapterTitle,
                                  String html) throws IOException {
                TxtExportWriter.writeChapter(output, chapterTitle, html);
                output.flush();
            }

            @Override
            public void onFinish(String time, List<Skipped> skippedChapters) throws IOException {
                if (!skippedChapters.isEmpty()) {
                    TxtExportWriter.writeSkipped(output, skippedChapters);
                }
                output.flush();
            }
        });
    }

    public Result runEpub(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                          String exportedAt, final OutputStream outputStream,
                          boolean cleanupFetched) throws IOException {
        if (outputStream == null || catalog == null) {
            throw new IllegalArgumentException("catalog and outputStream are required");
        }
        final EpubExportWriter epub = new EpubExportWriter(outputStream, catalog, exportedAt);
        try {
            return runWithSink(catalog, selectedVolumes, exportedAt, cleanupFetched,
                    new ExportSink() {
                        @Override
                        public void onStart(ExportCatalog.Catalog cat, String time) {
                        }

                        @Override
                        public void onVolume(int volumeIndex, String volumeTitle) {
                        }

                        @Override
                        public void onChapter(int volumeIndex, String volumeTitle,
                                              String chapterTitle, String html) throws IOException {
                            epub.writeChapter(volumeIndex, volumeTitle, chapterTitle, html);
                        }

                        @Override
                        public void onFinish(String time, List<Skipped> skippedChapters)
                                throws IOException {
                            epub.finish(time, skippedChapters);
                        }
                    });
        } finally {
            epub.close();
        }
    }

    private Result runWithSink(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                               String exportedAt, boolean cleanupFetched, ExportSink sink)
            throws IOException {
        if (catalog == null || selectedVolumes == null || sink == null) {
            throw new IllegalArgumentException("catalog, selection and sink are required");
        }
        int total = 0;
        for (int volumeIndex = 0; volumeIndex < catalog.volumes.size(); volumeIndex++) {
            if (selectedVolumes.contains(volumeIndex)) {
                total += catalog.volumes.get(volumeIndex).chapters.size();
            }
        }
        int exported = 0;
        int fetched = 0;
        int skipped = 0;
        int processed = 0;
        int cleaned = 0;
        boolean cancelled = false;
        List<Skipped> skippedChapters = new ArrayList<Skipped>();
        Set<Long> fetchedChapIds = new LinkedHashSet<Long>();
        try {
            sink.onStart(catalog, exportedAt);
            outer:
            for (int volumeIndex = 0; volumeIndex < catalog.volumes.size(); volumeIndex++) {
                if (!selectedVolumes.contains(volumeIndex)) {
                    continue;
                }
                ExportCatalog.Volume volume = catalog.volumes.get(volumeIndex);
                sink.onVolume(volumeIndex, volume.title);
                for (ExportCatalog.Chapter chapter : volume.chapters) {
                    if (cancellation.isCancelled()) {
                        cancelled = true;
                        break outer;
                    }
                    String content = null;
                    String reason = null;
                    try {
                        content = loader.load(chapter.chapId);
                    } catch (Exception error) {
                        reason = "读取失败";
                    }
                    boolean preCached = reason == null && content != null && !content.trim().isEmpty();
                    if (reason == null && !preCached) {
                        if (fetcher != null && fetcher.isAvailable()) {
                            ChapterFetcher.FetchResult fetchResult =
                                    fetcher.fetchAndRead(catalog.novelId, chapter.chapId,
                                            cancellation);
                            if (fetchResult.cancelled) {
                                cancelled = true;
                                break outer;
                            }
                            if (fetchResult.cachedWritten) {
                                fetchedChapIds.add(chapter.chapId);
                            }
                            if (fetchResult.fetched) {
                                content = fetchResult.content;
                                fetched++;
                            } else {
                                reason = fetchResult.failureReason;
                            }
                        } else {
                            reason = "未缓存";
                        }
                    }
                    if (reason == null) {
                        sink.onChapter(volumeIndex, volume.title, chapter.title, content);
                        exported++;
                    } else {
                        skippedChapters.add(new Skipped(volume.title, chapter.title, reason));
                        skipped++;
                    }
                    processed++;
                    if (progressListener != null) {
                        progressListener.onProgress(new Progress(volume.title, chapter.title,
                                exported, fetched, skipped, processed, total));
                    }
                }
            }
            sink.onFinish(exportedAt, skippedChapters);
        } finally {
            if (cleanupFetched && deleter != null && !fetchedChapIds.isEmpty()) {
                for (Long chapId : fetchedChapIds) {
                    try {
                        if (deleter.delete(chapId.longValue())) {
                            cleaned++;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return new Result(exported, fetched, skipped, cleaned, cancelled, skippedChapters,
                fetchedChapIds);
    }
}
