package com.laptopoptimizer.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Audit trail entry for every scan, cleanup, or performance boost action.
 */
@Entity
@Table(name = "optimization_history")
public class OptimizationHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OperationType operationType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private OperationStatus status;

    @Column(nullable = false)
    private Instant executedAt;

    @Column(nullable = false, length = 500)
    private String summary;

    @Column(nullable = false)
    private long bytesReclaimed;

    @Column(nullable = false)
    private long filesDeleted;

    @Column(nullable = false)
    private long filesSkipped;

    @Column(nullable = false)
    private double memoryFreedMb;

    @Column(nullable = false)
    private long durationMs;

    @Column(length = 2000)
    private String details;

    public OptimizationHistory() {
    }

    public Long getId() {
        return id;
    }

    public OperationType getOperationType() {
        return operationType;
    }

    public void setOperationType(OperationType operationType) {
        this.operationType = operationType;
    }

    public OperationStatus getStatus() {
        return status;
    }

    public void setStatus(OperationStatus status) {
        this.status = status;
    }

    public Instant getExecutedAt() {
        return executedAt;
    }

    public void setExecutedAt(Instant executedAt) {
        this.executedAt = executedAt;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public long getBytesReclaimed() {
        return bytesReclaimed;
    }

    public void setBytesReclaimed(long bytesReclaimed) {
        this.bytesReclaimed = bytesReclaimed;
    }

    public long getFilesDeleted() {
        return filesDeleted;
    }

    public void setFilesDeleted(long filesDeleted) {
        this.filesDeleted = filesDeleted;
    }

    public long getFilesSkipped() {
        return filesSkipped;
    }

    public void setFilesSkipped(long filesSkipped) {
        this.filesSkipped = filesSkipped;
    }

    public double getMemoryFreedMb() {
        return memoryFreedMb;
    }

    public void setMemoryFreedMb(double memoryFreedMb) {
        this.memoryFreedMb = memoryFreedMb;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    public String getDetails() {
        return details;
    }

    public void setDetails(String details) {
        this.details = details;
    }
}
