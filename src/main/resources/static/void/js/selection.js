import { button, el, feedback, pagination, replace } from "./ui.js";

let sequence = 0;

export function textChoices(label, choices, value, change) {
  const name = `choice-${++sequence}`;
  return el("fieldset", { class: "text-choices" }, el("legend", {}, label),
    el("div", {}, choices.map(([key, text]) => el("label", {},
      el("input", { type: "radio", name, value: key, checked: key === value,
        onchange: event => change(event.target.value) }), el("span", {}, text)))));
}

export function pagedChoice(label, initial, load, change = () => {}) {
  let selected = initial;
  let pending;
  let page = 0;
  const id = `choice-panel-${++sequence}`;
  const options = el("div", { class: "choice-options", role: "group", "aria-label": label });
  const message = el("p", { class: "meta choice-message", role: "status" });
  const paging = el("div", { class: "choice-paging" });
  const panel = el("div", { class: "choice-panel", id, hidden: true }, message, options, paging);
  const caption = el("span", {}, selected.label);
  const trigger = button([caption, el("span", { class: "chevron", "aria-hidden": "true" })], toggle,
    "choice-trigger", { "aria-label": `${label}: ${selected.label}`, "aria-controls": id, "aria-expanded": "false" });
  const node = el("div", { class: "paged-choice" }, el("span", { class: "choice-label" }, label), trigger, panel);

  function close(restoreFocus = false) {
    pending?.abort();
    panel.hidden = true;
    trigger.setAttribute("aria-expanded", "false");
    if (restoreFocus) trigger.focus();
  }

  function toggle() {
    if (!panel.hidden) return close(true);
    panel.hidden = false;
    trigger.setAttribute("aria-expanded", "true");
    show(page);
  }

  async function show(requestedPage, last = false) {
    pending?.abort();
    const controller = new AbortController();
    pending = controller;
    if (panel.contains(document.activeElement)) trigger.focus();
    message.textContent = "Loading…";
    replace(options);
    replace(paging);
    try {
      const { choices, result, unit } = await load(requestedPage, controller.signal);
      if (controller.signal.aborted || !node.isConnected) return;
      page = result.page;
      const controls = choices.map(choice => button([
        el("span", {},
          choice.label, choice.detail ? el("span", { class: "meta choice-detail" }, choice.detail) : null),
        el("span", { class: "choice-check", "aria-hidden": "true" }, "✓"),
      ], () => {
        selected = choice;
        caption.textContent = choice.summary ?? choice.label;
        trigger.setAttribute("aria-label", `${label}: ${choice.label}${choice.detail ? ` · ${choice.detail}` : ""}`);
        close(true);
        change(choice.value);
      }, "choice-option", { "aria-pressed": String(choice.value === selected.value) }));
      replace(options, controls);
      replace(paging, result.totalPages > 1 ? pagination(result, unit, next => show(next)) : null);
      message.textContent = controls.length ? "" : `No eligible ${unit} on this page.`;
      if (document.activeElement === trigger) {
        const next = last ? controls.at(-1) : controls.find(control => control.getAttribute("aria-pressed") === "true");
        (next || controls[0] || paging.querySelector("button:not(:disabled)"))?.focus();
      }
    } catch (error) {
      if (controller.signal.aborted) return;
      message.textContent = feedback(error);
      replace(paging, button("Retry", () => show(requestedPage)));
    }
  }

  node.addEventListener("focusout", event => {
    if (!node.contains(event.relatedTarget) && !panel.hidden) close();
  });
  node.addEventListener("keydown", event => {
    if (!panel.hidden && event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      close(true);
      return;
    }
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
    if (event.target === trigger && step) {
      event.preventDefault();
      if (panel.hidden) {
        panel.hidden = false;
        trigger.setAttribute("aria-expanded", "true");
        show(page, step < 0);
      } else {
        const controls = options.querySelectorAll("button");
        controls[step > 0 ? 0 : controls.length - 1]?.focus();
      }
    } else if (options.contains(event.target) && (step || event.key === "Home" || event.key === "End")) {
      event.preventDefault();
      const controls = [...options.querySelectorAll("button")];
      const index = controls.indexOf(event.target);
      const next = step ? Math.max(0, Math.min(index + step, controls.length - 1))
        : event.key === "Home" ? 0 : controls.length - 1;
      controls[next]?.focus();
    }
  });

  return { node, value: () => selected.value, close };
}
