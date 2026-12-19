import { query } from "../api.js";
import { admin, button, el, heading, incidentCode, link, muted, status, time } from "../ui.js";
import { incidentTitle } from "./incidents.js";
import { serviceEditor } from "./services.js";

export function overview(ctx) {
  const headingStatus = el("span");
  const view = el("div");
  return {
    node: el("div", {}, heading("Overview", admin(ctx.user)
      ? button("+ New service", () => serviceEditor(ctx), "primary") : null, headingStatus), view),
    async load(read) {
      const count = async params => (await read(query("/services", { size: 1, ...params }))).totalElements;
      const [services, incidents, monitor, inactive, healthy, failing, unhealthy, unknown] = await Promise.all([
        read(query("/services", { size: 5 })),
        read(query("/incidents", { unresolvedOnly: true, size: 4 })),
        read("/monitoring/status"),
        count({ active: false }),
        ...["HEALTHY", "FAILING", "UNHEALTHY", "UNKNOWN"].map(status => count({ active: true, status })),
      ]);
      return { services, incidents, monitor, inactive, healthy, failing, unhealthy, unknown };
    },
    paint({ services, incidents, monitor, inactive, healthy, failing, unhealthy, unknown }) {
      const active = healthy + failing + unhealthy + unknown;
      if (!monitor.enabled) headingStatus.replaceChildren(status("UNKNOWN", "Monitoring is disabled. Health reflects recorded observations."));
      else if (!active) headingStatus.replaceChildren(status("UNKNOWN", "No active services."));
      else if (unhealthy) headingStatus.replaceChildren(status("UNHEALTHY",
        unhealthy === 1 ? "One active service is unhealthy." : `${unhealthy} active services are unhealthy.`));
      else if (failing) headingStatus.replaceChildren(status("FAILING", `${failing} active service${failing === 1 ? " is" : "s are"} failing.`));
      else if (unknown) headingStatus.replaceChildren(status("UNKNOWN", "Some active services have unknown health."));
      else headingStatus.replaceChildren(status("HEALTHY", "All active services report healthy."));

      const section = (title, route, ...content) => el("section", {},
        el("div", { class: "section-head" }, el("h2", {}, title),
          link("View all ↗", route, { class: "meta", "aria-label": `View all ${title.toLowerCase()}` })), content);
      const metric = (label, value, color = "") =>
        el("div", {}, el("span", { class: `metric ${color}` }, String(value).padStart(2, "0")),
          el("span", { class: "metric-label" }, label));
      const serviceList = services.items.length ? el("ul", { class: "list" },
        services.items.map(service => el("li", {},
          el("div", { class: "line" }, status(service.active ? service.status : "INACTIVE",
            el("span", { class: "service-label" }, service.serviceName)),
            el("span", { class: service.active ? service.status.toLowerCase() : "unknown" },
              service.active ? service.status[0] + service.status.slice(1).toLowerCase() : "Inactive")),
          muted(service.consecutiveFailures
            ? `${service.consecutiveFailures} consecutive ${service.consecutiveFailures === 1 ? "failure" : "failures"}`
            : `${service.checkIntervalSeconds}s interval`)))) : muted("No services registered.");
      const incidentList = incidents.items.length ? el("ul", { class: "list" },
        incidents.items.map(incident => el("li", { class: "incident-preview" },
          el("div", { class: "line" }, muted(incidentCode(incident.id)), status(incident.status)),
          link(incidentTitle(incident), `incidents/${incident.id}`),
          el("p", { class: "meta" }, "Detected ", time(incident.createdAt)),
          incident.service.healthStatus === "HEALTHY" ? el("p", { class: "healthy meta" }, "Service healthy · awaiting resolution") : null)))
        : muted("No unresolved incidents.");

      view.replaceChildren(el("div", { class: "metrics" },
        metric("Monitored services", services.totalElements), metric("Unresolved incidents", incidents.totalElements),
        metric("Unhealthy services", unhealthy, unhealthy ? "unhealthy" : "")),
      el("div", { class: "split" },
        section("Service health", "services", serviceList,
          el("div", { class: "summary-list" },
            muted(`Showing ${services.items.length} of ${services.totalElements} registered · ${inactive} inactive`),
            muted(`Active: ${healthy} healthy · ${failing} failing · ${unhealthy} unhealthy · ${unknown} unknown`))),
        section("Active incidents", "incidents", incidentList)));
    },
  };
}
