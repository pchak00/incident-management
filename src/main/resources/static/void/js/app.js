import { forgetToken, onUnauthorized, read, restore, write } from "./api.js";
import { loginView } from "./auth.js";
import { appearance, logo } from "./brand.js";
import { account } from "./pages/account.js";
import { engineers } from "./pages/engineers.js";
import { incidentDetail, incidents } from "./pages/incidents.js";
import { overview } from "./pages/overview.js";
import { services } from "./pages/services.js";
import { button, el, feedback, link, muted, responder, roleNames, time } from "./ui.js";

const root = document.getElementById("app");
const pages = { overview, services, incidents, engineers, account };
let user;
let current;
let timer;
let pendingRead;
let reading = false;
let refreshQueued = false;
let writing = false;

function showLogin(notice = "", focus = false) {
  user = undefined;
  current = undefined;
  forgetToken();
  stopReads();
  const { node, email } = loginView(notice, identity => {
    user = identity;
    renderRoute(true);
  });
  root.replaceChildren(node);
  document.title = "Sign in · void.";
  if (focus) email.focus();
}

async function signOut() {
  if (writing) return;
  try {
    await mutate("POST", "/auth/logout", undefined, "", false);
    showLogin("", true);
  } catch (error) {
    if (user) current.notice.textContent = feedback(error);
  }
}

function getRoute() {
  const route = location.hash.slice(1);
  if (!responder(user)) return ["account", null];
  if (Object.hasOwn(pages, route)) return [route, null];
  const match = /^incidents\/([1-9][0-9]{0,18})$/.exec(route);
  return match ? ["incidents", match[1]] : ["overview", null];
}

function renderRoute(focus = false) {
  if (!user) return;
  stopReads();
  const [page, id] = getRoute();
  const route = id ? `incidents/${id}` : page;
  if (location.hash !== `#${route}`) history.replaceState(null, "", `#${route}`);
  const navLink = (key, name) => link(name, key, { "aria-current": page === key ? "page" : null });
  const sidebar = el("aside", { id: "sidebar", class: "sidebar" }, logo(),
    responder(user) ? el("nav", { "aria-label": "Operations" },
      ["overview", "services", "incidents", "engineers"].map(key => navLink(key, key[0].toUpperCase() + key.slice(1)))) : null,
    el("nav", { "aria-label": "Preferences" }, navLink("account", "Account"), appearance()),
    el("footer", {}, el("p", {}, user.engineerName), muted(roleNames(user.roles)), button("Sign out", signOut)));
  const menu = button("Menu", () => {
    const open = sidebar.classList.toggle("open");
    menu.setAttribute("aria-expanded", String(open));
  }, "plain", { "aria-controls": "sidebar", "aria-expanded": "false" });
  sidebar.addEventListener("keydown", event => {
    if (event.key === "Escape" && sidebar.classList.contains("open")) {
      sidebar.classList.remove("open");
      menu.setAttribute("aria-expanded", "false");
      menu.focus();
    }
  });
  const ctx = { user, write: mutate, reload: () => refresh(true), signOut,
    signedOut: notice => showLogin(notice, true) };
  const view = id ? incidentDetail(ctx, id) : pages[page](ctx);
  const sync = el("p", { class: "meta sync" });
  const issue = el("div", { class: "view-error" });
  const notice = el("p", { class: "operation-notice", role: "status" });
  const loading = el("p", { class: "meta", role: "status", hidden: !view.load }, "Loading…");
  const main = el("main", { class: id ? "workspace incident-workspace" : "workspace", id: "content", tabindex: "-1" },
    el("div", { class: "workspace-top" }, sync), notice, issue, view.node, loading);
  const skip = el("a", { class: "skip", href: "#content", onclick: event => {
    event.preventDefault();
    main.focus();
  } }, "Skip to content");
  root.replaceChildren(skip, el("div", { class: "shell" }, el("header", { class: "mobile-bar" }, logo(), menu), sidebar, main));
  document.title = `${id ? "Incident" : page[0].toUpperCase() + page.slice(1)} · void.`;
  current = { view, main, sync, issue, notice, loading, signature: null, lastSync: null };
  if (focus) (main.querySelector("h1") || main).focus();
  refresh();
}

function stopReads() {
  clearTimeout(timer);
  refreshQueued = false;
  pendingRead?.abort();
}

async function refresh(force = false) {
  clearTimeout(timer);
  if (!current || !user || writing || (document.hidden && !force)) return;
  if (reading) {
    if (force) pendingRead?.abort();
    refreshQueued = true;
    return;
  }
  reading = true;
  const frame = current;
  const controller = new AbortController();
  pendingRead = controller;
  const fetchData = path => read(path, controller.signal);
  const obsolete = () => frame !== current || controller.signal.aborted;
  try {
    const identity = await fetchData("/auth/me");
    if (obsolete()) return;
    if (identity.id !== user.id || [...identity.roles].sort().join() !== [...user.roles].sort().join()) {
      user = identity;
      renderRoute(true);
      return;
    }
    const data = await frame.view.load?.(fetchData);
    if (obsolete()) return;
    const signature = JSON.stringify(data);
    if (signature !== frame.signature) {
      const focus = document.activeElement;
      const wasInView = focus.matches("a, button") && frame.view.node.contains(focus);
      frame.view.paint?.(data);
      frame.signature = signature;
      if (wasInView && !focus.isConnected) {
        const replacement = Array.from(frame.view.node.querySelectorAll("a, button:not([disabled])")).find(control =>
          control.tagName === focus.tagName && control.textContent === focus.textContent
          && control.getAttribute("href") === focus.getAttribute("href")
          && control.getAttribute("aria-label") === focus.getAttribute("aria-label"));
        (replacement || frame.view.node.querySelector("h1") || frame.main).focus({ preventScroll: true });
      }
    }
    frame.loading.hidden = true;
    frame.view.node.hidden = false;
    frame.issue.replaceChildren();
    const hadData = frame.lastSync;
    frame.lastSync = new Date();
    if (frame.view.load) frame.sync.replaceChildren("Last synced ", time(frame.lastSync.toISOString(), { timeStyle: "medium" }));
    if (!hadData && frame.view.load && document.activeElement?.id === "content") {
      frame.view.node.querySelector("h1")?.focus();
    }
  } catch (error) {
    if (obsolete()) return;
    frame.loading.hidden = true;
    if (error.status === 403) {
      frame.view.node.hidden = true;
      frame.signature = null;
    }
    frame.issue.replaceChildren(el("p", { role: "status" }, feedback(error),
      frame.lastSync ? " Showing data from the last successful refresh." : ""),
    button("Retry", () => {
      frame.view.node.hidden = false;
      refresh(true);
    }));
    if (!frame.lastSync && frame.view.load) frame.sync.textContent = "Data unavailable";
  } finally {
    reading = false;
    pendingRead = undefined;
    if (refreshQueued) {
      refreshQueued = false;
      refresh(true);
    } else if (current && user && !document.hidden && !writing) {
      timer = setTimeout(refresh, 5000);
    }
  }
}

async function mutate(method, path, body, message, refreshAfter = true) {
  if (writing) throw new Error("Wait for the current action to complete.");
  writing = true;
  stopReads();
  const frame = current;
  let reload = false;
  try {
    const result = await write(method, path, body);
    if (frame === current) frame.notice.textContent = message;
    reload = refreshAfter;
    return result;
  } catch (error) {
    reload = error.status === 409 || error.status === 403;
    throw error;
  } finally {
    writing = false;
    if (reload) refresh(true);
    else if (user && current && !document.hidden) timer = setTimeout(refresh, 5000);
  }
}

onUnauthorized(() => {
  if (user) showLogin("Your session ended. Sign in to continue.", true);
});

window.addEventListener("hashchange", () => renderRoute(true));
document.addEventListener("visibilitychange", () => {
  if (document.hidden) clearTimeout(timer);
  else refresh();
});

try {
  user = await restore();
  renderRoute();
} catch (error) {
  showLogin(error.status === 401 ? "" : feedback(error));
}
