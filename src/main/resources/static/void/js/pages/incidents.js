import { query, read } from "../api.js";
import { pagedChoice, textChoices } from "../selection.js";
import {
  admin, button, dialog, el, field, heading, incidentCode, link, muted,
  pagination, replace, responder, status, table, time, titleCase,
} from "../ui.js";

export const incidentTitle = incident => `${incident.service.name} outage`;

export function incidents(ctx) {
  let page = 0;
  let incidentStatus = "";
  let serviceId = "";
  const view = el("div");
  const filter = update => value => {
    update(value);
    page = 0;
    ctx.reload();
  };
  const statuses = [["", "All"], ...["OPEN", "ACKNOWLEDGED", "WORKING", "RESOLVED"]
    .map(value => [value, titleCase(value)])];
  const services = pagedChoice("Affected service", { value: "", label: "All services" }, async (page, signal) => {
    const result = await read(query("/services", { size: 20, page }), signal);
    return { result, unit: "services", choices: [{ value: "", label: "All services" },
      ...result.items.map(service => ({
        value: service.id, label: service.serviceName, summary: `${service.serviceName} · #${service.id}`, detail: `#${service.id} · ${service.serviceUrl}`,
      }))] };
  }, filter(value => { serviceId = value; }));
  const filters = el("div", { class: "filters" },
    textChoices("Status", statuses, incidentStatus, filter(value => { incidentStatus = value; })), services.node);

  return {
    node: el("div", {}, heading("Incidents", null, "Response activity and incident history."), filters, view),
    async load(read) {
      const params = { status: incidentStatus, serviceId, size: 10, page };
      const result = await read(query("/incidents", params));
      const lastPage = Math.max(0, result.totalPages - 1);
      return result.page > lastPage ? read(query("/incidents", { ...params, page: lastPage })) : result;
    },
    paint(result) {
      page = result.page;
      replace(view, table("Incidents", ["Incident", "Status", "Affected service", "Lead", "Detected"],
        result.items.map(incident => [
          [link(incidentTitle(incident), `incidents/${incident.id}`), muted(incidentCode(incident.id))],
          status(incident.status),
          [incident.service.name, muted(`ID ${incident.service.id}`) ],
          incident.leadEngineer?.name ?? "Unassigned",
          time(incident.createdAt),
        ])), pagination(result, "incidents", next => { page = next; ctx.reload(); }));
    },
  };
}

const eventLabels = {
  CREATED: "Incident created",
  ACKNOWLEDGED: "Incident acknowledged",
  LEAD_ASSIGNED: "Lead engineer assigned",
  SERVICE_RECOVERED: "Service recovered",
  SERVICE_UNHEALTHY: "Service became unhealthy again",
  RESOLVED: "Incident resolved",
};

function eventAttribution(event) {
  const actor = event.origin === "SYSTEM" ? "System" : event.actor?.name ?? "Unknown engineer";
  const repeated = {
    CREATED: eventLabels.CREATED,
    ACKNOWLEDGED: `${eventLabels.ACKNOWLEDGED} by ${actor}`,
    RESOLVED: `${eventLabels.RESOLVED} by ${actor}`,
    SERVICE_RECOVERED: "Affected service recovered",
    SERVICE_UNHEALTHY: "Affected service became unhealthy again",
  };
  return event.description && event.description !== repeated[event.type] ? `${actor} · ${event.description}` : actor;
}

function assign(ctx, path) {
  const engineers = pagedChoice("Lead engineer", { value: "", label: "Choose an engineer" }, async (page, signal) => {
    const result = await read(query("/engineers", { page, size: 20 }), signal);
    return { result, unit: "engineers", choices: result.items.filter(responder).map(engineer => ({
      value: engineer.id, label: engineer.engineerName, detail: engineer.email,
    })) };
  });
  const modal = dialog("Assign lead", [engineers.node], "Assign lead", () => {
    const assigneeId = engineers.value();
    if (!assigneeId) throw new Error("Choose an eligible engineer.");
    return ctx.write("POST", `${path}/assign`, { assigneeId }, "Lead assigned.");
  });
  modal.addEventListener("close", () => engineers.close());
}

function reportEditor(ctx, path, report) {
  const content = el("textarea", { name: "content", rows: 9, required: true });
  content.value = report?.content ?? "";
  dialog(report ? "Edit report" : "Write report", [field("Report", content, "Plain text, up to 20,000 characters.")],
    report ? "Save report" : "Publish report", form => {
      const text = form.get("content");
      if (!text.trim() || [...text].length > 20000) {
        throw new Error("Enter a report of 1 to 20,000 characters.");
      }
      return ctx.write(report ? "PUT" : "POST", `${path}/report`, { content: text }, "Report saved.");
    });
}

export function incidentDetail(ctx, id) {
  let page = 0;
  const path = `/incidents/${id}`;
  const view = el("div");
  const breadcrumb = () => el("p", { class: "meta breadcrumb" }, link("Incidents", "incidents"), ` / ${incidentCode(id)}`);
  return {
    node: view,
    async load(read) {
      const [incident, timeline] = await Promise.all([
        read(path), read(query(`${path}/events`, { size: 20, page })),
      ]);
      const report = incident.reportAvailable ? await read(`${path}/report`) : null;
      return { incident, timeline, report };
    },
    paint({ incident, timeline, report }) {
      let action;
      if (incident.status === "OPEN") {
        action = button("Acknowledge incident", () => dialog("Acknowledge incident", [el("p", {}, incidentTitle(incident))],
          "Acknowledge incident", () => ctx.write("POST", `${path}/acknowledge`, undefined, "Incident acknowledged.")), "primary");
      } else if (incident.status === "ACKNOWLEDGED" && admin(ctx.user)) {
        action = button("Assign lead", () => assign(ctx, path), "primary");
      } else if (incident.status === "WORKING" && (admin(ctx.user) || incident.leadEngineer?.id === ctx.user.id)) {
        action = button("Resolve incident", () => dialog("Resolve incident", [
          el("p", {}, incidentTitle(incident)), muted("Resolution records the response outcome. Service health is tracked separately."),
        ], "Resolve incident", () => ctx.write("POST", `${path}/resolve`, undefined, "Incident resolved.")), "primary");
      }
      const fact = (label, value) => el("div", {}, el("dt", {}, label), el("dd", {}, value));
      const writeReport = report?.author.id === ctx.user.id || !report;
      const author = report ? el("p", { class: "meta" }, report.author.name, " · Updated ", time(report.updatedAt)) : null;
      const recovered = incident.status !== "RESOLVED" && incident.service.healthStatus === "HEALTHY";
      replace(view,
        heading(incidentTitle(incident), action, null, breadcrumb()),
        el("div", { class: "incident-state" }, status(incident.status),
          el("p", { class: "meta" }, "Created ", time(incident.createdAt)),
          incident.resolvedAt ? el("p", { class: "meta" }, "Resolved ", time(incident.resolvedAt)) : null),
        el("dl", { class: "facts" },
          fact("Affected service", incident.service.name), fact("Current health", status(incident.service.healthStatus)),
          fact("Assigned lead", [incident.leadEngineer?.name ?? "Unassigned",
            incident.acknowledgedBy ? muted(`Acknowledged by ${incident.acknowledgedBy.name}`) : null])),
        el("div", { class: "split detail-split" },
          el("section", {}, el("h2", {}, "Activity"), el("p", { class: "meta section-intro" }, "Chronological incident history"),
            el("ol", { class: "list timeline" }, timeline.items.map(event => el("li", {},
              el("span", { class: "meta" }, time(event.createdAt, { hour: "2-digit", minute: "2-digit" })),
              el("div", {}, status(event.type, el("span", { class: "event-label" }, eventLabels[event.type])),
                muted(eventAttribution(event)))))),
            pagination(timeline, "events", next => { page = next; ctx.reload(); })),
          el("section", {}, el("h2", { class: "section-head" }, "Report"),
            author,
            report ? el("p", { class: "report-content" }, report.content) : muted("No report written yet."),
            writeReport ? button(report ? "Edit report" : "+ Write report", () => reportEditor(ctx, path, report)) : null)),
        recovered ? el("p", { class: "meta healthy detail-note" }, "Service is healthy. Incident remains unresolved.") : null);
      view.querySelector(".page-header").classList.add("incident-header");
    },
  };
}
