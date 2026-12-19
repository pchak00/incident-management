package com.incidentplatform.api;

import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.Entity.IncidentEventType;
import com.incidentplatform.Entity.IncidentStatusType;
import com.incidentplatform.application.incident.IncidentEventView;
import com.incidentplatform.application.incident.IncidentManagementService;
import com.incidentplatform.application.incident.IncidentQueryService;
import com.incidentplatform.application.incident.IncidentReportService;
import com.incidentplatform.application.incident.IncidentView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.CodePointLength;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;

import static com.incidentplatform.Entity.IncidentReport.CONTENT_MAX_LENGTH;

@RestController
@Profile("local-management")
@RequestMapping("/api/incidents")
class IncidentController {
    private final IncidentQueryService queries;
    private final IncidentManagementService management;
    private final IncidentReportService reports;

    IncidentController(IncidentQueryService queries, IncidentManagementService management, IncidentReportService reports) {
        this.queries = queries;
        this.management = management;
        this.reports = reports;
    }

    @GetMapping
    PageResponse<IncidentResponse> list(@RequestParam(required = false) IncidentStatusType status,
                                       @RequestParam(required = false) @Positive Long serviceId,
                                       @RequestParam(defaultValue = "false") boolean unresolvedOnly,
                                       @RequestParam(required = false) @Positive Long leadEngineerId,
                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.from(queries.list(status, serviceId, unresolvedOnly, leadEngineerId, page, size)
                .map(IncidentResponse::from));
    }

    @GetMapping("/{id}")
    IncidentResponse get(@PathVariable @Positive long id) {
        return IncidentResponse.from(queries.get(id));
    }

    @GetMapping("/{id}/events")
    PageResponse<EventResponse> timeline(@PathVariable @Positive long id,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.from(queries.timeline(id, page, size).map(EventResponse::from));
    }

    @PostMapping("/{id}/acknowledge")
    IncidentResponse acknowledge(@PathVariable @Positive long id) {
        return IncidentResponse.from(management.acknowledge(id));
    }

    @PostMapping("/{id}/assign")
    IncidentResponse assign(@PathVariable @Positive long id, @Valid @RequestBody Assignment request) {
        return IncidentResponse.from(management.assign(id, request.assigneeId()));
    }

    @PostMapping("/{id}/resolve")
    IncidentResponse resolve(@PathVariable @Positive long id) {
        return IncidentResponse.from(management.resolve(id));
    }

    @GetMapping("/{id}/report")
    ReportResponse getReport(@PathVariable @Positive long id) {
        return ReportResponse.from(reports.get(id));
    }

    @PostMapping("/{id}/report")
    ResponseEntity<ReportResponse> createReport(@PathVariable @Positive long id,
                                                 @Valid @RequestBody ReportContent request) {
        var view = reports.create(id, request.content());
        return ResponseEntity.created(URI.create("/api/incidents/" + id + "/report")).body(ReportResponse.from(view));
    }

    @PutMapping("/{id}/report")
    ReportResponse editReport(@PathVariable @Positive long id, @Valid @RequestBody ReportContent request) {
        return ReportResponse.from(reports.edit(id, request.content()));
    }

    record Assignment(@NotNull @Positive Long assigneeId) {}

    record ReportContent(@NotBlank @CodePointLength(max = CONTENT_MAX_LENGTH) String content) {}

    record EngineerSummary(long id, String name) {
        static EngineerSummary of(Long id, String name) {
            return id == null ? null : new EngineerSummary(id, name);
        }
    }

    record ServiceSummary(long id, String name, HealthStatus healthStatus) {}

    record IncidentResponse(long id, String description, IncidentStatusType status, Instant createdAt,
                            Instant resolvedAt, ServiceSummary service, EngineerSummary acknowledgedBy,
                            EngineerSummary leadEngineer, boolean reportAvailable) {
        static IncidentResponse from(IncidentView view) {
            return new IncidentResponse(view.id(), view.description(), view.status(), view.createdAt(), view.resolvedAt(),
                    new ServiceSummary(view.serviceId(), view.serviceName(), view.serviceHealth()),
                    EngineerSummary.of(view.acknowledgerId(), view.acknowledgerName()),
                    EngineerSummary.of(view.leadId(), view.leadName()), view.reportAvailable());
        }
    }

    enum EventOrigin { SYSTEM, HUMAN }

    record EventResponse(long id, IncidentEventType type, Instant createdAt, String description,
                         EventOrigin origin, EngineerSummary actor) {
        static EventResponse from(IncidentEventView event) {
            return new EventResponse(event.id(), event.type(), event.createdAt(), event.description(),
                    event.actorId() == null ? EventOrigin.SYSTEM : EventOrigin.HUMAN,
                    EngineerSummary.of(event.actorId(), event.actorName()));
        }
    }

    record ReportResponse(long id, long incidentId, String content, EngineerSummary author, Instant createdAt,
                          Instant updatedAt) {
        static ReportResponse from(IncidentReportService.ReportView view) {
            return new ReportResponse(view.id(), view.incidentId(), view.content(),
                    new EngineerSummary(view.authorId(), view.authorName()), view.createdAt(), view.updatedAt());
        }
    }
}
