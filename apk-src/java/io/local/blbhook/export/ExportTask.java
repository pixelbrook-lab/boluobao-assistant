package io.local.blbhook.export;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ExportTask {
    public interface ChapterLoader {
        String load(long chapId) throws Exception;
    }

    public interface Cancellation {
        boolean isCancelled();
    }

    public interface ProgressListener {
        void onProgress(Progress progress);
    }

    public static final class Progress {
        public final String volumeTitle;
        public final String chapterTitle;
        public final int exported;
        public final int skipped;
        public final int processed;
        public final int total;

        Progress(String volumeTitle, String chapterTitle, int exported, int skipped,
                 int processed, int total) {
            this.volumeTitle = volumeTitle;
            this.chapterTitle = chapterTitle;
            this.exported = exported;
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
        public final int skipped;
        public final boolean cancelled;
        public final List<Skipped> skippedChapters;

        Result(int exported, int skipped, boolean cancelled, List<Skipped> skippedChapters) {
            this.exported = exported;
            this.skipped = skipped;
            this.cancelled = cancelled;
            this.skippedChapters = skippedChapters;
        }
    }

    private final ChapterLoader loader;
    private final Cancellation cancellation;
    private final ProgressListener progressListener;

    public ExportTask(ChapterLoader loader, Cancellation cancellation,
                      ProgressListener progressListener) {
        if (loader == null || cancellation == null) {
            throw new IllegalArgumentException("loader and cancellation are required");
        }
        this.loader = loader;
        this.cancellation = cancellation;
        this.progressListener = progressListener;
    }

    public Result run(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                      String exportedAt, Writer output) throws IOException {
        if (catalog == null || selectedVolumes == null || output == null) {
            throw new IllegalArgumentException("catalog, selection and output are required");
        }
        int total = 0;
        for (int volumeIndex = 0; volumeIndex < catalog.volumes.size(); volumeIndex++) {
            if (selectedVolumes.contains(volumeIndex)) {
                total += catalog.volumes.get(volumeIndex).chapters.size();
            }
        }
        int exported = 0;
        int skipped = 0;
        int processed = 0;
        boolean cancelled = false;
        List<Skipped> skippedChapters = new ArrayList<Skipped>();
        TxtExportWriter.writeHeader(output, catalog, exportedAt);
        outer:
        for (int volumeIndex = 0; volumeIndex < catalog.volumes.size(); volumeIndex++) {
            if (!selectedVolumes.contains(volumeIndex)) {
                continue;
            }
            ExportCatalog.Volume volume = catalog.volumes.get(volumeIndex);
            TxtExportWriter.writeVolume(output, volume.title);
            for (ExportCatalog.Chapter chapter : volume.chapters) {
                if (cancellation.isCancelled()) {
                    cancelled = true;
                    break outer;
                }
                String content = null;
                String reason = null;
                try {
                    content = loader.load(chapter.chapId);
                    if (content == null || content.trim().isEmpty()) {
                        reason = "未缓存";
                    }
                } catch (Exception error) {
                    reason = "读取失败";
                }
                if (reason == null) {
                    TxtExportWriter.writeChapter(output, chapter.title, content);
                    exported++;
                } else {
                    skippedChapters.add(new Skipped(volume.title, chapter.title, reason));
                    skipped++;
                }
                processed++;
                output.flush();
                if (progressListener != null) {
                    progressListener.onProgress(new Progress(volume.title, chapter.title,
                            exported, skipped, processed, total));
                }
            }
        }
        if (!skippedChapters.isEmpty()) {
            TxtExportWriter.writeSkipped(output, skippedChapters);
        }
        output.flush();
        return new Result(exported, skipped, cancelled, skippedChapters);
    }
}
