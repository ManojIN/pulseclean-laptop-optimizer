package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DuplicateDeleteRequest;
import com.laptopoptimizer.dto.DuplicateDeleteResult;
import com.laptopoptimizer.dto.DuplicateScanReport;
import com.laptopoptimizer.dto.DuplicateScanReport.DuplicateFileEntry;
import com.laptopoptimizer.dto.DuplicateScanReport.DuplicateGroup;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Two-phase (exact size, then SHA-256) duplicate file finder with strict server-side
 * protection that always preserves at least one identical copy during deletion.
 */
@Service
public class DuplicateFinderService {

    private static final int MAX_DEPTH = 6;
    private static final long MAX_FILES = 15_000L;
    private static final long MAX_HASH_FILE_BYTES = 250L * 1024L * 1024L; // 250 MB safety cap
    private static final int HASH_BUFFER_SIZE = 64 * 1024;
    private static final int MAX_GROUPS_RETURNED = 100;

    private final AnalysisScopeResolver scopeResolver;
    private final OptimizationHistoryService historyService;

    public DuplicateFinderService(AnalysisScopeResolver scopeResolver, OptimizationHistoryService historyService) {
        this.scopeResolver = scopeResolver;
        this.historyService = historyService;
    }

    public DuplicateScanReport scan(AnalysisScope scope, long minSizeBytes) {
        long startNanos = System.nanoTime();
        long safeMinBytes = Math.max(1024L, minSizeBytes);
        Path root = scopeResolver.resolveRoot(scope);
        if (!Files.exists(root) || !Files.isDirectory(root) || !Files.isReadable(root)) {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return new DuplicateScanReport(scope, root.toString(), 0L, 0, 0, 0L, durationMs, false, List.of());
        }

        // Phase 1: group regular non-symlink files by exact byte size
        Map<Long, List<FileCandidate>> bySize = new HashMap<>();
        AtomicLong scannedFiles = new AtomicLong(0L);
        AtomicBoolean truncated = new AtomicBoolean(false);

        walkEligibleFiles(root, scope, MAX_FILES, scannedFiles, truncated, (file, attrs) -> {
            long size = attrs.size();
            if (size >= safeMinBytes && size <= MAX_HASH_FILE_BYTES && !scopeResolver.isProtectedFile(root, file)) {
                bySize.computeIfAbsent(size, k -> new ArrayList<>())
                        .add(new FileCandidate(file.toAbsolutePath().normalize(), size, attrs.lastModifiedTime().toInstant()));
            }
        });

        // Phase 2: SHA-256 hash only files that collide in exact byte size
        List<DuplicateGroup> groups = new ArrayList<>();
        int duplicateFilesCount = 0;
        long totalWastedBytes = 0L;

        for (Map.Entry<Long, List<FileCandidate>> entry : bySize.entrySet()) {
            List<FileCandidate> candidates = entry.getValue();
            if (candidates.size() < 2) {
                continue;
            }
            Map<String, List<FileCandidate>> byHash = new HashMap<>();
            for (FileCandidate c : candidates) {
                String hash = computeSha256(c.path());
                if (hash != null) {
                    byHash.computeIfAbsent(hash, k -> new ArrayList<>()).add(c);
                }
            }
            for (Map.Entry<String, List<FileCandidate>> hashEntry : byHash.entrySet()) {
                List<FileCandidate> matching = hashEntry.getValue();
                if (matching.size() < 2) {
                    continue;
                }
                matching.sort(Comparator.comparing(FileCandidate::lastModified));
                long fileSize = entry.getKey();
                long wasted = fileSize * (matching.size() - 1);
                duplicateFilesCount += (matching.size() - 1);
                totalWastedBytes += wasted;
                List<DuplicateFileEntry> entries = matching.stream()
                        .map(m -> new DuplicateFileEntry(
                                m.path().toString(),
                                m.path().getFileName() != null ? m.path().getFileName().toString() : m.path().toString(),
                                m.lastModified()
                        ))
                        .toList();
                groups.add(new DuplicateGroup(hashEntry.getKey(), fileSize, wasted, entries));
            }
        }

        groups.sort(Comparator.comparingLong(DuplicateGroup::wastedBytes).reversed());
        List<DuplicateGroup> limited = groups.size() > MAX_GROUPS_RETURNED
                ? List.copyOf(groups.subList(0, MAX_GROUPS_RETURNED))
                : groups;

        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new DuplicateScanReport(
                scope,
                root.toString(),
                scannedFiles.get(),
                groups.size(),
                duplicateFilesCount,
                totalWastedBytes,
                durationMs,
                truncated.get(),
                limited
        );
    }

    public DuplicateDeleteResult deleteDuplicates(DuplicateDeleteRequest request) {
        long startNanos = System.nanoTime();
        AnalysisScope scope = request.scope();
        Path root = scopeResolver.resolveRoot(scope);
        if (!Files.exists(root) || !Files.isDirectory(root)) {
            return new DuplicateDeleteResult(0, request.pathsToDelete().size(), 0L, "Target folder does not exist.");
        }

        Path realRoot;
        try {
            realRoot = root.toRealPath(LinkOption.NOFOLLOW_LINKS);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not resolve scope directory safely.");
        }

        Set<Path> requested = new LinkedHashSet<>();
        Set<Long> targetSizes = new HashSet<>();
        int skipped = 0;

        for (String raw : request.pathsToDelete()) {
            if (raw == null || raw.isBlank()) {
                skipped++;
                continue;
            }
            Path candidate;
            try {
                candidate = Path.of(raw.trim()).toAbsolutePath().normalize();
            } catch (Exception ex) {
                skipped++;
                continue;
            }
            if (!isStrictlyInsideRoot(root, realRoot, candidate)
                    || scopeResolver.isProtectedFile(root, candidate)
                    || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
                skipped++;
                continue;
            }
            try {
                long size = Files.size(candidate);
                if (size < 1024L || size > MAX_HASH_FILE_BYTES) {
                    skipped++;
                    continue;
                }
                if (requested.add(candidate)) {
                    targetSizes.add(size);
                }
            } catch (IOException ex) {
                skipped++;
            }
        }

        if (requested.isEmpty()) {
            return new DuplicateDeleteResult(0, skipped, 0L, "No eligible duplicate files matched safety checks.");
        }

        // Re-verify on disk that every deletion preserves at least 1 identical (size + SHA-256) copy
        Map<String, List<Path>> survivingGroups = new HashMap<>();
        AtomicLong scanned = new AtomicLong(0L);
        AtomicBoolean truncated = new AtomicBoolean(false);
        walkEligibleFiles(root, scope, MAX_FILES * 2, scanned, truncated, (file, attrs) -> {
            long size = attrs.size();
            if (!targetSizes.contains(size) || scopeResolver.isProtectedFile(root, file)) {
                return;
            }
            Path normalized = file.toAbsolutePath().normalize();
            if (!isStrictlyInsideRoot(root, realRoot, normalized)) {
                return;
            }
            String hash = computeSha256(normalized);
            if (hash != null) {
                String groupKey = size + ":" + hash;
                survivingGroups.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(normalized);
            }
        });

        Map<Path, String> pathToGroup = new HashMap<>();
        for (Map.Entry<String, List<Path>> entry : survivingGroups.entrySet()) {
            for (Path p : entry.getValue()) {
                pathToGroup.put(p, entry.getKey());
            }
        }

        int deleted = 0;
        long reclaimedBytes = 0L;

        for (Path candidate : requested) {
            String groupKey = pathToGroup.get(candidate);
            if (groupKey == null) {
                skipped++;
                continue;
            }
            List<Path> groupFiles = survivingGroups.get(groupKey);
            if (groupFiles == null || groupFiles.size() <= 1) {
                // Server-side safeguard: never delete the last surviving identical copy
                skipped++;
                continue;
            }
            try {
                long size = Files.size(candidate);
                boolean removed = Files.deleteIfExists(candidate);
                if (removed) {
                    groupFiles.remove(candidate);
                    deleted++;
                    reclaimedBytes += size;
                } else {
                    skipped++;
                }
            } catch (IOException ex) {
                skipped++;
            }
        }

        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        String summary = String.format("Removed %d duplicate file(s) from %s (%d skipped, kept at least 1 copy per group).",
                deleted, scope.getDisplayName(), skipped);

        if (deleted > 0) {
            historyService.record(
                    OperationType.CLEANUP,
                    skipped > 0 ? OperationStatus.PARTIAL : OperationStatus.SUCCESS,
                    summary,
                    reclaimedBytes,
                    deleted,
                    skipped,
                    0.0,
                    durationMs,
                    "Duplicate Finder cleanup in " + root
            );
        }

        return new DuplicateDeleteResult(deleted, skipped, reclaimedBytes, summary);
    }

    private boolean isStrictlyInsideRoot(Path root, Path realRoot, Path candidate) {
        if (!candidate.startsWith(root) || candidate.equals(root) || Files.isSymbolicLink(candidate)) {
            return false;
        }
        try {
            Path realCandidate = candidate.toRealPath(LinkOption.NOFOLLOW_LINKS);
            return realCandidate.startsWith(realRoot) && !realCandidate.equals(realRoot);
        } catch (IOException ex) {
            return false;
        }
    }

    private void walkEligibleFiles(
            Path root,
            AnalysisScope scope,
            long maxFiles,
            AtomicLong counter,
            AtomicBoolean truncated,
            FileVisitorConsumer consumer
    ) {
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
                    if (counter.get() >= maxFiles) {
                        truncated.set(true);
                        return FileVisitResult.TERMINATE;
                    }
                    if (!attrs.isRegularFile() || Files.isSymbolicLink(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    counter.incrementAndGet();
                    consumer.accept(file, attrs);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best-effort traversal
        }
    }

    private String computeSha256(Path file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[HASH_BUFFER_SIZE];
            try (InputStream in = Files.newInputStream(file);
                 DigestInputStream din = new DigestInputStream(in, digest)) {
                while (din.read(buffer) != -1) {
                    // stream into SHA-256 digest
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException ex) {
            return null;
        }
    }

    private record FileCandidate(Path path, long size, Instant lastModified) {
    }

    @FunctionalInterface
    private interface FileVisitorConsumer {
        void accept(Path file, BasicFileAttributes attrs);
    }
}
