import { query } from "../api.js";
import { replace,
  admin, button, dialog, el, field, heading, input, muted, pagination, select, status, table, titleCase,
} from "../ui.js";

const healthStates = ["HEALTHY", "FAILING", "UNHEALTHY", "UNKNOWN"];

export function serviceEditor(ctx, service) {
  const existing = Boolean(service);
  dialog(existing ? "Edit service" : "New service", [
    field("Service name", input("serviceName", { required: true, maxlength: 255, value: service?.serviceName })),
    field("Endpoint URL", input("serviceUrl", { type: "url", required: true, maxlength: 255, value: service?.serviceUrl }),
      "Monitoring requires an operator-approved endpoint."),
    field("Check interval (seconds)", input("checkIntervalSeconds", {
      type: "number", min: 1, max: 2147483647, required: true, value: service?.checkIntervalSeconds ?? 30,
    })),
  ], existing ? "Save changes" : "Register service", form => ctx.write(
    existing ? "PATCH" : "POST", existing ? `/services/${service.id}` : "/services", {
      serviceName: form.get("serviceName").trim(),
      serviceUrl: form.get("serviceUrl").trim(),
      checkIntervalSeconds: Number(form.get("checkIntervalSeconds")),
    }, existing ? "Service updated." : "Service registered."));
}

export function services(ctx) {
  let page = 0;
  let health = "";
  let active = "";
  const isAdmin = admin(ctx.user);
  const view = el("div");
  const healthFilters = ["", ...healthStates].map(value =>
    button(value ? titleCase(value) : "All", () => {
      health = value;
      page = 0;
      healthFilters.forEach((filter, index) => filter.setAttribute("aria-pressed",
        String(["", ...healthStates][index] === value)));
      ctx.reload();
    }, "plain", { "aria-pressed": String(!value) }));

  return {
    node: el("div", {},
      heading("Services", isAdmin ? button("+ New service", () => serviceEditor(ctx), "primary") : null,
        "Monitor and configure your infrastructure."),
      el("div", { class: "filters" }, el("div", { role: "group", "aria-label": "Health filter" }, healthFilters),
        el("div", { class: "last-filter" }, field("Activation", select("active",
          [["", "All services"], ["true", "Active"], ["false", "Inactive"]], active, event => {
            active = event.target.value;
            page = 0;
            ctx.reload();
          })))),
      view),
    load: async read => {
      const params = { status: health, active, size: 10, page };
      const result = await read(query("/services", params));
      if (params.page > 0 && result.totalPages <= params.page) {
        const lastPage = Math.max(0, result.totalPages - 1);
        return read(query("/services", { ...params, page: lastPage }));
      }
      return result;
    },
    paint(data) {
      page = data.page;
      const columns = ["Service", "Health", "Interval", "Failures"];
      if (isAdmin) columns.push("Actions");
      replace(view, table("Services", columns, data.items.map(service => {
        const path = `/services/${service.id}`;
        const action = service.active ? "Deactivate" : "Activate";
        const row = [
          [service.serviceName, muted(service.serviceUrl)],
          [status(service.status), !service.active ? muted("Inactive") : null],
          `${service.checkIntervalSeconds}s`,
          String(service.consecutiveFailures),
        ];
        if (isAdmin) {
          row.push(el("div", { class: "actions" },
            button("Edit", () => serviceEditor(ctx, service), "plain", { "aria-label": `Edit ${service.serviceName}` }),
            button(action, () => dialog(`${action} service`, [
              el("p", {}, service.serviceName),
              muted(service.active ? "Recorded health and incidents are preserved." :
                "Checks resume when monitoring is enabled and the endpoint is approved."),
            ], action, () => ctx.write("POST", `${path}/${action.toLowerCase()}`, undefined,
              service.active ? "Service deactivated." : "Service activated.")), "plain",
            { "aria-label": `${action} ${service.serviceName}` })));
        }
        return row;
      })), pagination(data, "services", next => { page = next; ctx.reload(); }));
    },
  };
}
