package com.incidentplatform.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

@Entity
@Table(name = "incident_reports")
public class IncidentReport {
    public static final int CONTENT_MAX_LENGTH = 20_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Lob
    @Column(nullable = false)
    private String report;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false, unique = true, updatable = false)
    private Incident createdFrom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by_engineer_id", nullable = false, updatable = false)
    private Engineer createdBy;

    protected IncidentReport() {
    }

    IncidentReport(Incident createdFrom, Engineer createdBy, String report) {
        checkArgument(createdFrom != null, "Incident cannot be null");
        checkArgument(createdBy != null, "Report author cannot be null");
        String validReport = requireValidContent(report);

        this.createdFrom = createdFrom;
        this.createdBy = createdBy;
        this.report = validReport;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        this.updatedAt = createdAt;
        checkInvariant();
    }

    public void writeReport(String report) {
        checkInvariant();
        String validReport = requireValidContent(report);
        Instant updateTime = Instant.now().truncatedTo(ChronoUnit.MICROS);

        this.report = validReport;
        this.updatedAt = updateTime.isAfter(updatedAt) ? updateTime : updatedAt.plus(1, ChronoUnit.MICROS);
        checkInvariant();
    }

    public Long getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getReport() {
        return report;
    }

    public Incident getCreatedFrom() {
        return createdFrom;
    }

    public Engineer getCreatedBy() {
        return createdBy;
    }

    private void checkInvariant() {
        checkState(createdFrom != null, "Report must belong to an incident");
        checkState(createdBy != null, "Report must preserve its original author");
        checkState(isNonBlank(report), "Report content cannot be blank");
        checkState(createdAt != null, "Report creation time cannot be null");
        checkState(updatedAt != null, "Report update time cannot be null");
        checkState(!updatedAt.isBefore(createdAt), "Report update time cannot precede its creation time");
    }

    private static String requireValidContent(String value) {
        checkArgument(isNonBlank(value), "Report content cannot be blank");
        checkArgument(value.codePointCount(0, value.length()) <= CONTENT_MAX_LENGTH,
                "Report content must be at most %s characters", CONTENT_MAX_LENGTH);
        return value.trim();
    }

    private static boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
