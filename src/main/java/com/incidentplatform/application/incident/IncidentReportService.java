package com.incidentplatform.application.incident;

import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.IncidentReport;
import com.incidentplatform.Repository.IncidentReportRepository;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.application.ManagementException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
@Transactional(readOnly = true)
public class IncidentReportService {
    private final IncidentRepository incidents;
    private final IncidentReportRepository reports;
    private final IncidentAuthorization authorization;

    public IncidentReportService(IncidentRepository incidents, IncidentReportRepository reports,
                                 IncidentAuthorization authorization) {
        this.incidents = incidents;
        this.reports = reports;
        this.authorization = authorization;
    }

    public ReportView get(long incidentId) {
        return reports.findReport(incidentId).map(report -> view(incidentId, report))
                .orElseThrow(() -> ManagementException.notFound("Report"));
    }

    @Transactional
    public ReportView create(long incidentId, String content) {
        long actorId = authorization.requireCallerId();
        Incident incident = forUpdate(incidentId);
        var author = authorization.lockResponder(actorId);
        if (incident.getReport() != null) {
            throw ManagementException.conflict("This incident already has a report.");
        }

        IncidentReport report;
        try {
            report = incident.createReport(author, content);
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }
        incidents.flush();
        return view(incidentId, report);
    }

    @Transactional
    public ReportView edit(long incidentId, String content) {
        long actorId = authorization.requireCallerId();
        Incident incident = forUpdate(incidentId);
        authorization.lockResponder(actorId);
        IncidentReport report = incident.getReport();
        if (report == null) {
            throw ManagementException.notFound("Report");
        }
        if (report.getCreatedBy().getId() != actorId) {
            throw ManagementException.forbidden("Only the original author can edit this report.");
        }

        try {
            report.writeReport(content);
        } catch (IllegalArgumentException ex) {
            throw ManagementException.invalidInput(ex.getMessage());
        }
        return view(incidentId, report);
    }

    private Incident forUpdate(long id) {
        return incidents.findByIdForUpdate(id).orElseThrow(() -> ManagementException.notFound("Incident"));
    }

    private static ReportView view(long incidentId, IncidentReport report) {
        return new ReportView(report.getId(), incidentId, report.getReport(), report.getCreatedBy().getId(),
                report.getCreatedBy().getEngineerName(), report.getCreatedAt(), report.getUpdatedAt());
    }

    public record ReportView(long id, long incidentId, String content, long authorId, String authorName,
                             Instant createdAt, Instant updatedAt) {}
}
