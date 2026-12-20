function present(children) {
  return children.flat(Infinity).filter(child => child != null);
}

export function replace(element, ...children) {
  element.replaceChildren(...present(children));
}

export function el(tag, attributes = {}, ...children) {
  const element = document.createElement(tag);
  for (const [name, value] of Object.entries(attributes)) {
    if (value === false || value == null) continue;
    if (name.startsWith("on")) element.addEventListener(name.slice(2), value);
    else if (value === true) element.setAttribute(name, "");
    else element.setAttribute(name, value);
  }
  element.append(...present(children));
  return element;
}

export const button = (label, action, kind = "plain", attributes = {}) =>
  el("button", { type: "button", class: kind, onclick: action, ...attributes }, label);

export const link = (label, hash, attributes = {}) => el("a", { href: `#${hash}`, ...attributes }, label);
export const muted = (text) => el("p", { class: "meta" }, text);
export const option = (value, text) => el("option", { value }, text);
export const titleCase = (value) => value[0] + value.slice(1).toLowerCase();
export const roleNames = (roles) => roles.map(role => role === "ADMIN" ? "Administrator" : "Responder").join(", ") || "No roles";
export const admin = (user) => user.roles.includes("ADMIN");
export const responder = (user) => admin(user) || user.roles.includes("RESPONDER");
export const incidentCode = (id) => `INC-${String(id).padStart(4, "0")}`;

const tone = {
  OPEN: "unhealthy", ACKNOWLEDGED: "failing", WORKING: "failing", RESOLVED: "healthy",
  HEALTHY: "healthy", FAILING: "failing", UNHEALTHY: "unhealthy", UNKNOWN: "unknown",
  INACTIVE: "unknown", CREATED: "unhealthy", SERVICE_RECOVERED: "healthy", SERVICE_UNHEALTHY: "unhealthy",
};

export function status(value, label = titleCase(value)) {
  return el("span", { class: `status ${tone[value] || "neutral"}` },
    el("span", { class: "dot", "aria-hidden": "true" }), label);
}

export function time(value, options = { dateStyle: "medium", timeStyle: "short" }) {
  return el("time", { datetime: value, title: new Date(value).toLocaleString() },
    new Intl.DateTimeFormat(undefined, options).format(new Date(value)));
}

let fieldSequence = 0;

export function field(label, control, help) {
  const id = `field-${++fieldSequence}`;
  control.id = id;
  if (help) control.setAttribute("aria-describedby", `${id}-help`);
  return el("div", { class: "field" }, el("label", { for: id }, label), control,
    help ? el("span", { class: "meta", id: `${id}-help` }, help) : null);
}

export function input(name, attrs = {}) {
  const { value = "", ...attributes } = attrs;
  const control = el("input", { name, ...attributes });
  // Set the property so password values never enter the markup.
  control.value = value;
  return control;
}

export function select(name, choices, value, onChange) {
  const control = el("select", { name, onchange: onChange }, choices.map(([key, label]) => option(key, label)));
  control.value = value;
  return control;
}

export function heading(title, action, subtitle, context) {
  return el("header", { class: "page-header" }, context,
    el("div", { class: "header-row" }, el("h1", { tabindex: "-1" }, title), action),
    subtitle ? el("p", { class: "subtitle" }, subtitle) : null);
}

export function table(label, columns, rows) {
  if (!rows.length) return muted(`No ${label.toLowerCase()} match these filters.`);
  return el("table", { "aria-label": label },
    el("thead", {}, el("tr", {}, columns.map(name => el("th", { scope: "col" }, name)))),
    el("tbody", {}, rows.map(row => el("tr", {}, row.map((value, index) =>
      el(index === 0 ? "th" : "td", { scope: index === 0 ? "row" : null, "data-label": columns[index] }, value))))));
}

export function pagination(page, label, change) {
  if (!page.totalElements) return null;
  const start = page.page * page.size + 1;
  return el("div", { class: "pagination" },
    muted(`${start}–${Math.min(start + page.items.length - 1, page.totalElements)} of ${page.totalElements} ${label}`),
    page.totalPages > 1 ? el("nav", { "aria-label": `${label} pagination` },
      button("←", () => change(page.page - 1), "plain", { disabled: page.page < 1, "aria-label": "Previous page" }),
      el("span", {}, `${page.page + 1} / ${page.totalPages}`),
      button("→", () => change(page.page + 1), "plain",
        { disabled: page.page + 1 >= page.totalPages, "aria-label": "Next page" })) : null);
}

export function feedback(error) {
  return error.feedback || error.message;
}

export function clearPasswords(form) {
  form.querySelectorAll('input[type="password"]').forEach(input => { input.value = ""; });
}

export function passwordField(label, name = "password", current = false) {
  return field(label, input(name, {
    type: "password", required: true, autocomplete: current ? "current-password" : "new-password",
  }), current ? null : "At least 12 characters and at most 72 UTF-8 bytes.");
}

export function checkPassword(value) {
  if ([...value].length < 12 || new TextEncoder().encode(value).length > 72) {
    throw new Error("Use at least 12 characters and at most 72 UTF-8 bytes for the new password.");
  }
}

export function dialog(title, fields, submitLabel, operation) {
  let submitting = false;
  const message = el("p", { role: "alert", class: "form-error" });
  const save = el("button", { class: "primary", type: "submit" }, submitLabel);
  const form = el("form", { class: "form" }, fields, message,
    el("div", { class: "actions" }, button("Cancel", () => windowDialog.close()), save));
  const windowDialog = el("dialog", { "aria-labelledby": "dialog-title" },
    el("h2", { id: "dialog-title" }, title), form);
  const cancel = form.querySelector('button[type="button"]');
  windowDialog.addEventListener("cancel", event => { if (submitting) event.preventDefault(); });
  windowDialog.addEventListener("close", () => {
    clearPasswords(form);
    windowDialog.remove();
  });
  form.addEventListener("submit", async event => {
    event.preventDefault();
    if (submitting) return;
    submitting = save.disabled = cancel.disabled = true;
    message.textContent = "";
    try {
      await operation(new FormData(form));
      windowDialog.close();
    } catch (error) {
      message.textContent = feedback(error);
    } finally {
      clearPasswords(form);
      submitting = save.disabled = cancel.disabled = false;
    }
  });
  document.getElementById("app").append(windowDialog);
  windowDialog.showModal();
  return windowDialog;
}
