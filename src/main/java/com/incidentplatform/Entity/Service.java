package com.incidentplatform.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.net.URI;
import java.util.Locale;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

@Entity
@Table(name = "monitored_services")
public class Service {

    public static final int DEFAULT_CHECK_INTERVAL_SECONDS = 30;
    public static final int FAILURE_THRESHOLD = 3;
    public static final int CONFIGURATION_TEXT_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = CONFIGURATION_TEXT_MAX_LENGTH)
    private String serviceName;

    @Column(nullable = false, length = CONFIGURATION_TEXT_MAX_LENGTH)
    private String serviceUrl;

    @Column(nullable = false)
    private boolean active;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HealthStatus status;

    @Column(nullable = false)
    private int consecutiveFailures;

    @Column(nullable = false)
    private int checkIntervalSeconds;

    @Column(nullable = false)
    private long monitoringRevision;

    protected Service() {
    }

    public Service(String serviceName, String serviceUrl) {
        this(serviceName, serviceUrl, DEFAULT_CHECK_INTERVAL_SECONDS);
    }

    public Service(String serviceName, String serviceUrl, int checkIntervalSeconds) {
        String validServiceName = requireNonBlank(serviceName, "Service name");
        String validServiceUrl = requireValidHealthCheckUrl(serviceUrl);
        checkArgument(checkIntervalSeconds > 0, "Check interval must be greater than zero");

        this.serviceName = validServiceName;
        this.serviceUrl = validServiceUrl;
        this.checkIntervalSeconds = checkIntervalSeconds;
        this.active = true;
        this.status = HealthStatus.UNKNOWN;
        this.consecutiveFailures = 0;
        checkInvariant();
    }

    public void changeUrl(String serviceUrl) {
        String validServiceUrl = requireValidHealthCheckUrl(serviceUrl);

        if (this.serviceUrl.equals(validServiceUrl)) {
            return;
        }
        advanceMonitoringRevision();
        this.serviceUrl = validServiceUrl;
        if (status != HealthStatus.UNHEALTHY) {
            consecutiveFailures = 0;
            status = HealthStatus.UNKNOWN;
        }
        checkInvariant();
    }

    public void recordSuccessfulCheck() {
        consecutiveFailures = 0;
        status = HealthStatus.HEALTHY;

        checkInvariant();
    }

    public void recordFailedCheck() {
        if (consecutiveFailures < Integer.MAX_VALUE) {
            consecutiveFailures++;
        }
        status = switch (consecutiveFailures) {
            case 1 -> HealthStatus.UNKNOWN;
            case 2 -> HealthStatus.FAILING;
            default -> HealthStatus.UNHEALTHY;
        };
        checkInvariant();
    }

    public void activateService() {
        changeActivation(true);
    }

    public void deactivateService() {
        changeActivation(false);
    }

    private void changeActivation(boolean active) {
        if (this.active == active) {
            return;
        }
        advanceMonitoringRevision();
        this.active = active;
        checkInvariant();
    }

    public Long getId() {
        return id;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void rename(String serviceName) {
        String validServiceName = requireNonBlank(serviceName, "Service name");

        this.serviceName = validServiceName;
        checkInvariant();
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    public boolean isActive() {
        return active;
    }

    public HealthStatus getStatus() {
        return status;
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public int getCheckIntervalSeconds() {
        return checkIntervalSeconds;
    }

    public long getMonitoringRevision() {
        return monitoringRevision;
    }

    public void changeCheckInterval(int checkIntervalSeconds) {
        checkArgument(checkIntervalSeconds > 0, "Check interval must be greater than zero");

        if (this.checkIntervalSeconds == checkIntervalSeconds) {
            return;
        }
        advanceMonitoringRevision();
        this.checkIntervalSeconds = checkIntervalSeconds;
        checkInvariant();
    }

    private void advanceMonitoringRevision() {
        checkState(monitoringRevision < Long.MAX_VALUE, "Monitoring revision overflow");
        monitoringRevision++;
    }

    private void checkInvariant() {
        checkState(isNonBlank(serviceName), "Service name cannot be blank");
        checkState(isValidHealthCheckUrl(serviceUrl), "Service URL must be a valid absolute HTTP or HTTPS URL");
        checkState(status != null, "Health status cannot be null");
        checkState(consecutiveFailures >= 0, "Consecutive failures cannot be negative");
        checkState(checkIntervalSeconds > 0, "Check interval must be greater than zero");
        checkState(monitoringRevision >= 0, "Monitoring revision cannot be negative");

        switch (status) {
            case UNKNOWN -> checkState(consecutiveFailures <= 1,
                    "Unknown services can have at most one consecutive failure");
            case HEALTHY -> checkState(consecutiveFailures == 0,
                    "Healthy services cannot have consecutive failures");
            case FAILING -> checkState(consecutiveFailures == 2,
                    "Failing services must have exactly two consecutive failures");
            case UNHEALTHY -> checkState(consecutiveFailures >= FAILURE_THRESHOLD,
                    "Unhealthy services must have reached the failure threshold");
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        checkArgument(isNonBlank(value), "%s cannot be blank", fieldName);
        String trimmed = value.trim();
        checkArgument(trimmed.length() <= CONFIGURATION_TEXT_MAX_LENGTH,
                "%s must be at most %s characters", fieldName, CONFIGURATION_TEXT_MAX_LENGTH);
        return trimmed;
    }

    private static String requireValidHealthCheckUrl(String serviceUrl) {
        String value = requireNonBlank(serviceUrl, "Service URL");
        checkArgument(isValidHealthCheckUrl(value),
                "Service URL must be a valid absolute HTTP or HTTPS URL");
        return value;
    }

    private static boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isValidHealthCheckUrl(String value) {
        if (!isNonBlank(value)) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (scheme == null) {
                return false;
            }
            String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
            return (normalizedScheme.equals("http") || normalizedScheme.equals("https"))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
