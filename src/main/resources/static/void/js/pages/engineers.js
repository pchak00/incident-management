import { query } from "../api.js";
import {
  admin, button, checkPassword, dialog, el, field, heading, input, muted, pagination, passwordField, replace, roleNames, table,
} from "../ui.js";

function register(ctx) {
  dialog("New engineer", [
    field("Name", input("engineerName", { required: true, maxlength: 255 })),
    field("Position", input("engineerPosition", { required: true, maxlength: 255 })),
    field("Email", input("email", { type: "email", required: true, maxlength: 255 })),
  ], "Register engineer", form => ctx.write("POST", "/engineers", {
    engineerName: form.get("engineerName").trim(), engineerPosition: form.get("engineerPosition").trim(),
    email: form.get("email").trim(),
  }, "Engineer registered."));
}

function replaceRoles(ctx, engineer) {
  dialog("Manage roles", [
    el("p", {}, engineer.engineerName),
    el("fieldset", {}, el("legend", {}, "Roles"),
      [["ADMIN", "Administrator"], ["RESPONDER", "Responder"]].map(([value, label]) =>
        el("label", {}, input("roles", { type: "checkbox", value, checked: engineer.roles.includes(value) }), label))),
  ], "Save roles", form => ctx.write("PUT", `/engineers/${engineer.id}/roles`,
    { roles: form.getAll("roles") }, "Roles updated."));
}

function accountPassword(ctx, engineer, reset) {
  const action = reset ? "Reset password" : "Provision account";
  dialog(action, [
    el("p", {}, engineer.engineerName), muted(engineer.email), passwordField("New password"),
    reset ? muted("Resetting this password revokes existing sessions for this account.") : null,
  ], action, form => {
    const password = form.get("password");
    checkPassword(password);
    return ctx.write("POST", `/engineers/${engineer.id}/account${reset ? "/reset-password" : ""}`, { password },
      reset ? "Password reset." : "Account provisioned.");
  });
}

export function engineers(ctx) {
  let page = 0;
  const isAdmin = admin(ctx.user);
  const view = el("div");
  return {
    node: el("div", {}, heading("Engineers", isAdmin ? button("+ New engineer", () => register(ctx), "primary") : null,
      "Response team and account access."), view),
    load: read => read(query("/engineers", { size: 10, page, includeAccountStatus: isAdmin ? true : null })),
    paint(data) {
      const columns = ["Engineer", "Email", "Roles"];
      if (isAdmin) columns.push("Actions");
      replace(view, table("Engineers", columns, data.items.map(engineer => {
        const row = [[engineer.engineerName, muted(engineer.engineerPosition)], engineer.email, roleNames(engineer.roles)];
        if (isAdmin) {
          const accountAction = engineer.accountProvisioned
            ? button("Reset password", () => accountPassword(ctx, engineer, true), "plain",
              { "aria-label": `Reset password for ${engineer.engineerName}` })
            : engineer.accountProvisioned === false
              ? button("Provision", () => accountPassword(ctx, engineer, false), "plain",
                { "aria-label": `Provision account for ${engineer.engineerName}` })
              : null;
          row.push(el("div", { class: "actions" },
            button("Roles", () => replaceRoles(ctx, engineer), "plain", { "aria-label": `Manage roles for ${engineer.engineerName}` }),
            accountAction));
        }
        return row;
      })), pagination(data, "engineers", next => { page = next; ctx.reload(); }));
    },
  };
}
