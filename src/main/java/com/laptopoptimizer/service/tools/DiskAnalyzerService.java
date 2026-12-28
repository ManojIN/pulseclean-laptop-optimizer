package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DiskAnalysisReport;
import com.laptopoptimizer.dto.DiskAnalysisReport.AnalyzedFile;
import com.laptopoptimizer.dto.DiskAnalysisReport.CategoryStat;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Read-only disk usage analyzer grouped by file category with top-25 largest file reporting.
 */
@Service
public class DiskAnalyzerService {

    private static final int MAX_DEPTH = 6;
    private static final long MAX_FILES = 25_000L;
    private static final int TOP_FILES_LIMIT = 25;

    private static final List<String> CATEGORY_ORDER = List.of(
            "Videos",
            "Archives & Installers",
            "Images",
            "Documents",
            "Audio",
            "Temp & Logs",
            "Other"
    );

    private static final Set<String> VIDEO_EXT = Set.of("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v");
    private static final Set<String> ARCHIVE_EXT = Set.of("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "exe", "msi", "dmg", "pkg", "deb", "rpm", "apk");
    private static final Set<String> IMAGE_EXT = Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "tiff", "raw", "ico", "psd");
    private static final Set<String> DOC_EXT = Set.of("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json", "xml", "rtf", "odt", "epub");
    private static final Set<String> AUDIO_EXT = Set.of("mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus");
    private static final Set<String> TEMP_EXT = Set.of("tmp", "temp", "log", "bak", "old", "dmp", "cache", "part", "crdownload");

    private final AnalysisScopeResolver scopeResolver;

    public DiskAnalyzerService(AnalysisScopeResolver scopeResolver) {
        this.scopeResolver = scopeResolver;
    }

    public DiskAnalysisReport analyze(AnalysisScope scope) {
        long startNanos = System.nanoTime();
        Path root = scopeResolver.resolveRoot(scope);
        if (!Files.exists(root) || !Files.isDirectory(root) || !Files.isReadable(root)) {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return new DiskAnalysisReport(scope, root.toString(), 0L, 0L, durationMs, false, List.of(), List.of());
        }

        Map<String, long[]> buckets = new LinkedHashMap<>();
        for (String cat : CATEGORY_ORDER) {
            buckets.put(cat, new long[]{0L, 0L}); // [count, bytes]
        }

        PriorityQueue<AnalyzedFile> topHeap = new PriorityQueue<>(Comparator.comparingLong(AnalyzedFile::sizeBytes));
        AtomicLong totalFiles = new AtomicLong(0L);
        AtomicLong totalBytes = new AtomicLong(0L);
        AtomicBoolean truncated = new AtomicBoolean(false);
        Instant now = Instant.now();

        try {
            Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), MAX_DEPTH, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (scopeResolver.shouldSkipDirectory(root, dir, scope)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (totalFiles.get() >= MAX_FILES) {
                        truncated.set(true);
                        return FileVisitResult.TERMINATE;
                    }
                    if (!attrs.isRegularFile() || Files.isSymbolicLink(file)) {
                        return FileVisitResult.CONTINUE;
                    }

                    long size = Math.max(0L, attrs.size());
                    String fileName = file.getFileName() != null ? file.getFileName().toString() : file.toString();
                    String category = classify(fileName);

                    long[] stat = buckets.get(category);
                    stat[0] += 1;
                    stat[1] += size;

                    totalFiles.incrementAndGet();
                    totalBytes.addAndGet(size);

                    if (size > 0 && (topHeap.size() < TOP_FILES_LIMIT || size > topHeap.peek().sizeBytes())) {
                        long ageHours = Math.max(0L, Duration.between(attrs.lastModifiedTime().toInstant(), now).toHours());
                        topHeap.offer(new AnalyzedFile(fileName, file.toAbsolutePath().normalize().toString(), category, size, ageHours));
                        if (topHeap.size() > TOP_FILES_LIMIT) {
                            topHeap.poll();
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Return best-effort partial scan cleanly on transient OS errors
        }

        long grandBytes = totalBytes.get();
        List<CategoryStat> categories = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : buckets.entrySet()) {
            long count = entry.getValue()[0];
            long bytes = entry.getValue()[1];
            if (count > 0) {
                double pct = grandBytes > 0 ? Math.round((bytes * 1000.0) / grandBytes) / 10.0 : 0.0;
                categories.add(new CategoryStat(entry.getKey(), count, bytes, pct));
            }
        }
        categories.sort(Comparator.comparingLong(CategoryStat::totalBytes).reversed());

        List<AnalyzedFile> largestFiles = new ArrayList<>(topHeap);
        largestFiles.sort(Comparator.comparingLong(AnalyzedFile::sizeBytes).reversed());

        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new DiskAnalysisReport(
                scope,
                root.toString(),
                totalFiles.get(),
                grandBytes,
                durationMs,
                truncated.get(),
                categories,
                largestFiles
        );
    }

    private String classify(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "Other";
        }
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (VIDEO_EXT.contains(ext)) {
            return "Videos";
        }
        if (ARCHIVE_EXT.contains(ext)) {
            return "Archives & Installers";
        }
        if (IMAGE_EXT.contains(ext)) {
            return "Images";
        }
        if (DOC_EXT.contains(ext)) {
            return "Documents";
        }
        if (AUDIO_EXT.contains(ext)) {
            return "Audio";
        }
        if (TEMP_EXT.contains(ext)) {
            return "Temp & Logs";
        }
        return "Other";
    }
}
