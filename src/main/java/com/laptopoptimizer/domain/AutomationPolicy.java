package com.laptopoptimizer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Persisted scheduled maintenance policy for automated background temp cleanup.
 */
@Entity
@Table(name = "automation_policy")
public class AutomationPolicy {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    @Column(nullable = false)
    private boolean enabled = false;

    @Column(nullable = false)
    private int intervalMinutes = 360;

    @Column(nullable = false)
    private int minAgeHours = 24;

    @Column(nullable = false, length = 500)
    private String targetIdsCsv = "USER_TEMP,WINDOWS_WER,CHROME_CACHE,EDGE_CACHE";

    @Column(nullable = false)
    private boolean flushDnsOnSchedule = false;

    private Instant lastRunAt;

    private Instant nextRunAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getIntervalMinutes() {
        return intervalMinutes;
    }

    public void setIntervalMinutes(int intervalMinutes) {
        this.intervalMinutes = intervalMinutes;
    }

    public int getMinAgeHours() {
        return minAgeHours;
    }

    public void setMinAgeHours(int minAgeHours) {
        this.minAgeHours = minAgeHours;
    }

    public String getTargetIdsCsv() {
        return targetIdsCsv;
    }

    public void setTargetIdsCsv(String targetIdsCsv) {
        this.targetIdsCsv = targetIdsCsv;
    }

    public boolean isFlushDnsOnSchedule() {
        return flushDnsOnSchedule;
    }

    public void setFlushDnsOnSchedule(boolean flushDnsOnSchedule) {
        this.flushDnsOnSchedule = flushDnsOnSchedule;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public void setLastRunAt(Instant lastRunAt) {
        this.lastRunAt = lastRunAt;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public void setNextRunAt(Instant nextRunAt) {
        this.nextRunAt = nextRunAt;
    }
}
