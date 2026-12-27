package com.laptopoptimizer.service.automation;

import com.laptopoptimizer.domain.AutomationPolicy;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.AutomationPolicyDto;
import com.laptopoptimizer.repository.AutomationPolicyRepository;
import com.laptopoptimizer.service.cleanup.CleanupTargetRegistry;
import com.laptopoptimizer.service.cleanup.TempCleanupService;
import com.laptopoptimizer.service.performance.PerformanceBoosterService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Persists and executes user-configured scheduled temp maintenance runs.
 */
@Service
public class ScheduledMaintenanceService {

    private final AutomationPolicyRepository policyRepository;
    private final CleanupTargetRegistry targetRegistry;
    private final TempCleanupService cleanupService;
    private final PerformanceBoosterService boosterService;

    public ScheduledMaintenanceService(
            AutomationPolicyRepository policyRepository,
            CleanupTargetRegistry targetRegistry,
            TempCleanupService cleanupService,
            PerformanceBoosterService boosterService
    ) {
        this.policyRepository = policyRepository;
        this.targetRegistry = targetRegistry;
        this.cleanupService = cleanupService;
        this.boosterService = boosterService;
    }

    @Transactional
    public AutomationPolicyDto getPolicy() {
        AutomationPolicy policy = loadOrCreatePolicy();
        return toDto(policy);
    }

    @Transactional
    public AutomationPolicyDto updatePolicy(AutomationPolicyDto request) {
        for (String id : request.targetIds()) {
            if (targetRegistry.findById(id).isEmpty()) {
                throw new IllegalArgumentException("Invalid cleanup target in schedule: " + id);
            }
        }
        AutomationPolicy policy = loadOrCreatePolicy();
        policy.setEnabled(request.enabled());
        policy.setIntervalMinutes(request.intervalMinutes());
        policy.setMinAgeHours(Math.max(1, request.minAgeHours()));
        policy.setTargetIdsCsv(String.join(",", request.targetIds()));
        policy.setFlushDnsOnSchedule(request.flushDnsOnSchedule());
        policy.setNextRunAt(request.enabled()
                ? Instant.now().plus(Duration.ofMinutes(request.intervalMinutes()))
                : null);
        return toDto(policyRepository.save(policy));
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 60_000L)
    @Transactional
    public void runDueMaintenance() {
        AutomationPolicy policy = loadOrCreatePolicy();
        if (!policy.isEnabled() || policy.getNextRunAt() == null) {
            return;
        }
        Instant now = Instant.now();
        if (now.isBefore(policy.getNextRunAt())) {
            return;
        }

        List<String> targets = parseTargetIds(policy.getTargetIdsCsv());
        if (!targets.isEmpty()) {
            cleanupService.cleanTargets(targets, Math.max(1, policy.getMinAgeHours()), false, OperationType.SCHEDULED_CLEANUP);
        }
        if (policy.isFlushDnsOnSchedule()) {
            boosterService.flushDns();
        }

        policy.setLastRunAt(now);
        policy.setNextRunAt(now.plus(Duration.ofMinutes(policy.getIntervalMinutes())));
        policyRepository.save(policy);
    }

    private AutomationPolicy loadOrCreatePolicy() {
        return policyRepository.findById(AutomationPolicy.SINGLETON_ID)
                .orElseGet(() -> {
                    AutomationPolicy created = new AutomationPolicy();
                    created.setId(AutomationPolicy.SINGLETON_ID);
                    created.setEnabled(false);
                    created.setIntervalMinutes(360);
                    created.setMinAgeHours(24);
                    created.setTargetIdsCsv(String.join(",", targetRegistry.getDefaultSelectedIds()));
                    created.setFlushDnsOnSchedule(false);
                    return policyRepository.save(created);
                });
    }

    private AutomationPolicyDto toDto(AutomationPolicy policy) {
        return new AutomationPolicyDto(
                policy.isEnabled(),
                policy.getIntervalMinutes(),
                policy.getMinAgeHours(),
                parseTargetIds(policy.getTargetIdsCsv()),
                policy.isFlushDnsOnSchedule(),
                policy.getLastRunAt(),
                policy.getNextRunAt()
        );
    }

    private List<String> parseTargetIds(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank() && targetRegistry.findById(s).isPresent())
                .toList();
    }
}
