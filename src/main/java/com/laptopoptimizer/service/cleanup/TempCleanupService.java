package com.laptopoptimizer.service.cleanup;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.CleanupReport;
import com.laptopoptimizer.dto.CleanupSampleFile;
import com.laptopoptimizer.dto.CleanupTargetInfo;
import com.laptopoptimizer.dto.CleanupTargetResult;
import com.laptopoptimizer.dto.TargetAccessStatus;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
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
import java.util.List;
import java.util.PriorityQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safely scans and cleans allowlisted temp and cache directories with dry-run support,
 * symlink protection, age filters, and graceful handling of locked OS files.
 */
@Service
public class TempCleanupService {

    private static final Pattern RECYCLE_BIN_PATTERN = Pattern.compile("COUNT=(\\d+)\\s+BYTES=(\\d+)");

    private final CleanupTargetRegistry targetRegistry;
    private final CleanupSafetyValidator safetyValidator;
    private final WindowsCommandExecutor commandExecutor;
    private final OptimizationHistoryService historyService;
    private final OptimizerProperties properties;

    public TempCleanupService(
            CleanupTargetRegistry targetRegistry,
            CleanupSafetyValidator safetyValidator,
            WindowsCommandExecutor commandExecutor,
            OptimizationHistoryService historyService,
            OptimizerProperties properties
    ) {
        this.targetRegistry = targetRegistry;
        this.safetyValidator = safetyValidator;
        this.commandExecutor = commandExecutor;
        this.historyService = historyService;
        this.properties = properties;
    }

    public List<CleanupTargetInfo> listTargets() {
        return targetRegistry.listAllTargets();
    }

    public CleanupReport scanTargets(List<String> requestedIds, int minAgeHours, boolean recordHistory) {
        List<CleanupTargetInfo> targets = resolveTargets(requestedIds, true);
        return executeWalk(targets, minAgeHours, true, recordHistory, OperationType.SCAN);
    }

    public CleanupReport cleanTargets(List<String> requestedIds, int minAgeHours, boolean dryRun) {
        return cleanTargets(requestedIds, minAgeHours, dryRun, OperationType.CLEANUP);
    }

    public CleanupReport cleanTargets(
            List<String> requestedIds,
            int minAgeHours,
            boolean dryRun,
            OperationType operationType
    ) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            throw new IllegalArgumentException("At least one cleanup target must be selected.");
        }
        List<CleanupTargetInfo> targets = resolveTargets(requestedIds, false);
        return executeWalk(targets, minAgeHours, dryRun, true, operationType);
    }

    private List<CleanupTargetInfo> resolveTargets(List<String> requestedIds, boolean allowAllIfEmpty) {
        if (requestedIds == null || requestedIds.isEmpty()) {
            if (allowAllIfEmpty) {
                return targetRegistry.listAllTargets();
            }
            throw new IllegalArgumentException("No cleanup targets specified.");
        }
        List<CleanupTargetInfo> resolved = new ArrayList<>();
        for (String rawId : requestedIds) {
            CleanupTargetInfo info = targetRegistry.findById(rawId)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown or disallowed cleanup target: " + rawId));
            resolved.add(info);
        }
        return resolved;
    }

    private CleanupReport executeWalk(
            List<CleanupTargetInfo> targets,
            int minAgeHours,
            boolean dryRun,
            boolean recordHistory,
            OperationType operationType
    ) {
        long startNs = System.nanoTime();
        Instant now = Instant.now();
        Instant cutoff = minAgeHours > 0 ? now.minus(Duration.ofHours(minAgeHours)) : null;
        int sampleLimit = Math.max(5, properties.getScanSampleLimit());

        // Min-heap ordered by smallest size first so we retain top N largest files in O(n log k)
        PriorityQueue<CleanupSampleFile> topFilesHeap = new PriorityQueue<>(
                Comparator.comparingLong(CleanupSampleFile::sizeBytes)
        );

        List<CleanupTargetResult> targetResults = new ArrayList<>();
        long totalEligible = 0;
        long totalDeleted = 0;
        long totalSkipped = 0;
        long totalReclaimable = 0;
        long totalReclaimed = 0;

        for (CleanupTargetInfo target : targets) {
            CleanupTargetResult result;
            if (target.specialShell() && CleanupTargetRegistry.RECYCLE_BIN.equals(target.id())) {
                result = processRecycleBin(target, dryRun);
            } else {
                result = processDirectoryTarget(target, cutoff, now, dryRun, topFilesHeap, sampleLimit);
            }
            targetResults.add(result);
            totalEligible += result.eligibleFiles();
            totalDeleted += result.deletedFiles();
            totalSkipped += result.skippedFiles();
            totalReclaimable += result.reclaimableBytes();
            totalReclaimed += result.reclaimedBytes();
        }

        List<CleanupSampleFile> largestFiles = new ArrayList<>(topFilesHeap);
        largestFiles.sort(Comparator.comparingLong(CleanupSampleFile::sizeBytes).reversed());

        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
        String message = buildReportMessage(dryRun, operationType, totalEligible, totalDeleted, totalSkipped,
                totalReclaimable, totalReclaimed);

        if (recordHistory) {
            OperationStatus status = dryRun
                    ? OperationStatus.DRY_RUN
                    : (totalSkipped > 0 ? OperationStatus.PARTIAL : OperationStatus.SUCCESS);
            historyService.record(
                    operationType,
                    status,
                    message,
                    dryRun ? 0L : totalReclaimed,
                    dryRun ? 0L : totalDeleted,
                    totalSkipped,
                    0.0,
                    durationMs,
                    "Targets: " + targets.stream().map(CleanupTargetInfo::id).toList() + ", minAgeHours=" + minAgeHours
            );
        }

        return new CleanupReport(
                dryRun,
                now,
                minAgeHours,
                durationMs,
                totalEligible,
                totalDeleted,
                totalSkipped,
                totalReclaimable,
                totalReclaimed,
                targetResults,
                largestFiles,
                message
        );
    }

    private CleanupTargetResult processDirectoryTarget(
            CleanupTargetInfo target,
            Instant cutoff,
            Instant now,
            boolean dryRun,
            PriorityQueue<CleanupSampleFile> topFilesHeap,
            int sampleLimit
    ) {
        boolean allowOverride = targetRegistry.isOverriddenTarget(target.id());
        int existingRoots = 0;
        long[] stats = new long[4]; // [0]=eligible, [1]=deleted, [2]=skipped, [3]=reclaimableBytes
        long[] reclaimedBytes = new long[1];
        boolean[] hadAccessDenial = new boolean[1];

        for (String pathStr : target.resolvedPaths()) {
            Path root = Path.of(pathStr).toAbsolutePath().normalize();
            if (Files.notExists(root)) {
                continue;
            }
            if (!Files.exists(root) || !Files.isReadable(root)) {
                // Both Files.exists() and Files.notExists() return false when Windows ACL denies access
                existingRoots++;
                hadAccessDenial[0] = true;
                continue;
            }
            if (!Files.isDirectory(root)) {
                continue;
            }
            if (!safetyValidator.isSafeTargetRoot(root, allowOverride)) {
                hadAccessDenial[0] = true;
                continue;
            }
            existingRoots++;

            try {
                Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), 32, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (Files.isSymbolicLink(dir)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!attrs.isRegularFile() || !safetyValidator.isSafeDeletableFile(root, file)) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (cutoff != null && attrs.lastModifiedTime().toInstant().isAfter(cutoff)) {
                            return FileVisitResult.CONTINUE;
                        }

                        long size = Math.max(0L, attrs.size());
                        stats[0]++; // eligible
                        stats[3] += size;

                        long ageHours = Math.max(0L, Duration.between(attrs.lastModifiedTime().toInstant(), now).toHours());
                        offerSampleFile(topFilesHeap, sampleLimit, new CleanupSampleFile(
                                target.id(),
                                file.getFileName().toString(),
                                file.toString(),
                                size,
                                ageHours
                        ));

                        if (!dryRun) {
                            try {
                                Files.delete(file);
                                stats[1]++; // deleted
                                reclaimedBytes[0] += size;
                            } catch (IOException ex) {
                                stats[2]++; // skipped (locked / permission denied)
                                if (ex instanceof AccessDeniedException) {
                                    hadAccessDenial[0] = true;
                                }
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        stats[2]++;
                        if (exc instanceof AccessDeniedException) {
                            hadAccessDenial[0] = true;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                        if (!dryRun && !dir.equals(root)) {
                            try {
                                Files.delete(dir);
                            } catch (DirectoryNotEmptyException | AccessDeniedException ignored) {
                                // Only remove completely empty leftover directories
                            } catch (IOException ignored) {
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                hadAccessDenial[0] = true;
            }
        }

        TargetAccessStatus status;
        String note;
        if (existingRoots == 0) {
            status = TargetAccessStatus.NOT_FOUND;
            note = "Folder not present on this laptop.";
        } else if (hadAccessDenial[0] && stats[0] == 0) {
            status = TargetAccessStatus.REQUIRES_ADMIN;
            note = "Access restricted for some system items; run as Administrator for full access.";
        } else if (stats[2] > 0) {
            status = TargetAccessStatus.PARTIAL_ACCESS;
            note = stats[2] + " active/locked items safely skipped.";
        } else if (stats[0] == 0) {
            status = TargetAccessStatus.EMPTY;
            note = "Clean — no eligible temp items matching current age filter.";
        } else {
            status = TargetAccessStatus.READY;
            note = dryRun ? "Ready for safe cleanup." : "Cleaned successfully.";
        }

        return new CleanupTargetResult(
                target.id(),
                target.name(),
                target.category(),
                target.description(),
                target.resolvedPaths(),
                status,
                target.selectedByDefault(),
                target.requiresConfirmation(),
                stats[0],
                stats[1],
                stats[2],
                stats[3],
                reclaimedBytes[0],
                note
        );
    }

    private CleanupTargetResult processRecycleBin(CleanupTargetInfo target, boolean dryRun) {
        if (!commandExecutor.isWindows()) {
            return new CleanupTargetResult(
                    target.id(), target.name(), target.category(), target.description(), target.resolvedPaths(),
                    TargetAccessStatus.NOT_FOUND, target.selectedByDefault(), target.requiresConfirmation(),
                    0, 0, 0, 0, 0, "Windows Recycle Bin is only available on Windows."
            );
        }

        WindowsCommandExecutor.CommandResult query = commandExecutor.executePowerShell(
                "$shell = New-Object -ComObject Shell.Application; " +
                        "$rb = $shell.NameSpace(0x0a); " +
                        "$items = @($rb.Items()); " +
                        "$sum = ($items | Measure-Object -Property Size -Sum).Sum; " +
                        "$bytes = if ($null -eq $sum) { 0 } else { [long]$sum }; " +
                        "Write-Output \"COUNT=$($items.Count) BYTES=$bytes\""
        );

        long count = 0;
        long bytes = 0;
        if (query.isSuccess()) {
            Matcher matcher = RECYCLE_BIN_PATTERN.matcher(query.stdout());
            if (matcher.find()) {
                count = Long.parseLong(matcher.group(1));
                bytes = Long.parseLong(matcher.group(2));
            }
        }

        long deleted = 0;
        long reclaimed = 0;
        String note;
        if (count == 0) {
            note = "Recycle Bin is empty.";
        } else if (dryRun) {
            note = count + " item(s) inside Recycle Bin.";
        } else {
            WindowsCommandExecutor.CommandResult clearRes = commandExecutor.executePowerShell(
                    "Clear-RecycleBin -Force -ErrorAction SilentlyContinue"
            );
            if (clearRes.isSuccess()) {
                deleted = count;
                reclaimed = bytes;
                note = "Recycle Bin emptied (" + deleted + " item(s)).";
            } else {
                note = "Could not empty Recycle Bin: " + clearRes.stderr();
            }
        }

        return new CleanupTargetResult(
                target.id(),
                target.name(),
                target.category(),
                target.description(),
                target.resolvedPaths(),
                count == 0 ? TargetAccessStatus.EMPTY : TargetAccessStatus.SPECIAL_SHELL,
                target.selectedByDefault(),
                target.requiresConfirmation(),
                count,
                deleted,
                0,
                bytes,
                reclaimed,
                note
        );
    }

    private void offerSampleFile(
            PriorityQueue<CleanupSampleFile> heap,
            int limit,
            CleanupSampleFile candidate
    ) {
        if (candidate.sizeBytes() <= 0) {
            return;
        }
        if (heap.size() < limit) {
            heap.offer(candidate);
        } else if (heap.peek() != null && candidate.sizeBytes() > heap.peek().sizeBytes()) {
            heap.poll();
            heap.offer(candidate);
        }
    }

    private String buildReportMessage(
            boolean dryRun,
            OperationType operationType,
            long eligible,
            long deleted,
            long skipped,
            long reclaimableBytes,
            long reclaimedBytes
    ) {
        if (operationType == OperationType.SCAN || dryRun) {
            return String.format("Scan complete: %d reclaimable files (%s), %d locked/skipped.",
                    eligible, formatBytes(reclaimableBytes), skipped);
        }
        return String.format("Cleanup complete: removed %d files (%s reclaimed), %d active/locked files safely skipped.",
                deleted, formatBytes(reclaimedBytes), skipped);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format("%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format("%.1f MB", mb);
        }
        return String.format("%.2f GB", mb / 1024.0);
    }
}
