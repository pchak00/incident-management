import { query, read } from "../api.js";
import {
  admin, button, dialog, el, feedback, field, heading, incidentCode, input, link, muted, option,
  pagination, responder, select, status, table, time, titleCase,
} from "../ui.js";

export const incidentTitle = incident => `${incident.service.name} outage`;

export function incidents(ctx) {
  let page = 0;
  let incidentStatus = "";
  let serviceId = "";
  const view = el("div");
  const statusFilter = select("status", [["", "All statuses"],
    ...["OPEN", "ACKNOWLEDGED", "WORKING", "RESOLVED"].map(value => [value, titleCase(value)])], "");
  const serviceFilter = input("serviceId", { type: "number", min: 1, list: "affected-services", placeholder: "Any service" });
  const suggestions = el("datalist", { id: "affected-services" });
  const filters = el("form", { class: "filters", onsubmit: event => {
    event.preventDefault();
    incidentStatus = statusFilter.value;
    serviceId = serviceFilter.value;
    page = 0;
    ctx.reload();
  } },
  field("Status", statusFilter), field("Affected service ID", serviceFilter), suggestions,
  el("button", { type: "submit", class: "plain" }, "Apply filters"));

  return {
    node: el("div", {}, heading("Incidents", null, "Response activity and incident history."), filters, view),
    async load(read) {
      const params = { status: incidentStatus, serviceId, size: 10, page };
      const [first, catalog] = await Promise.all([
        read(query("/incidents", params)), read(query("/services", { size: 100 })),
      ]);
      const lastPage = Math.max(0, first.totalPages - 1);
      const result = first.page > lastPage ? await read(query("/incidents", { ...params, page: lastPage })) : first;
      return { result, catalog };
    },
    paint({ result, catalog }) {
      page = result.page;
      suggestions.replaceChildren(...catalog.items.map(service => option(service.id, service.serviceName)));
      view.replaceChildren(table("Incidents", ["Incident", "Status", "Affected service", "Lead", "Detected"],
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
  SERVICE_UNHEALTHY: "Service unhealthy",
  RESOLVED: "Incident resolved",
};

function assign(ctx, path) {
  const controller = new AbortController();
  const engineers = el("select", { name: "assigneeId", required: true });
  const paginator = el("div");
  const loaded = async (page = 0) => {
    engineers.disabled = true;
    engineers.replaceChildren(option("", "Loading engineers…"));
    paginator.replaceChildren();
    try {
      const result = await read(query("/engineers", { page, size: 20 }), controller.signal);
      const eligible = result.items.filter(responder);
      engineers.replaceChildren(option("", eligible.length ? "Choose an engineer" : "No eligible engineers on this page"),
        ...eligible.map(engineer => option(engineer.id, `${engineer.engineerName} · ${engineer.email}`)));
      engineers.disabled = false;
      paginator.replaceChildren(pagination(result, "engineers", loaded));
    } catch (error) {
      if (controller.signal.aborted) return;
      engineers.replaceChildren(option("", feedback(error)));
      paginator.replaceChildren(button("Retry", () => loaded(page)));
    }
  };
  const modal = dialog("Assign lead", [field("Lead engineer", engineers), paginator], "Assign lead", form => {
    const assigneeId = Number(form.get("assigneeId"));
    if (!assigneeId) throw new Error("Choose an eligible engineer.");
    return ctx.write("POST", `${path}/assign`, { assigneeId }, "Lead assigned.");
  });
  modal.addEventListener("close", () => controller.abort());
  loaded();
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
      view.replaceChildren(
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
                el("p", { class: "meta" },
                  `${event.origin === "SYSTEM" ? "System" : event.actor?.name ?? "Unknown engineer"} · ${event.description}`))))),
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
