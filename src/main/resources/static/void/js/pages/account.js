import { appearanceChoices } from "../brand.js";
import { button, checkPassword, clearPasswords, el, feedback, heading, muted, passwordField, roleNames } from "../ui.js";

export function account(ctx) {
  const error = el("p", { role: "alert", class: "form-error" });
  const save = el("button", { type: "submit", class: "primary" }, "Change password");
  const form = el("form", { class: "form", onsubmit: async event => {
    event.preventDefault();
    if (save.disabled) return;
    const data = Object.fromEntries(new FormData(form));
    clearPasswords(form);
    save.disabled = true;
    error.textContent = "";
    try {
      checkPassword(data.newPassword);
      await ctx.write("POST", "/auth/change-password", data, "", false);
      ctx.signedOut("Password changed. Sign in again.");
    } catch (failure) {
      error.textContent = feedback(failure);
    } finally {
      save.disabled = false;
    }
  } },
  passwordField("Current password", "currentPassword", true), passwordField("New password", "newPassword"), error, save);

  return {
    node: el("div", { class: "account" }, heading("Account"), el("p", {}, ctx.user.engineerName),
      el("p", {}, ctx.user.email), muted(roleNames(ctx.user.roles)),
      el("section", { class: "account-section" }, el("h2", {}, "Change password"), form),
      el("section", { class: "account-section" }, el("h2", {}, "Appearance"), appearanceChoices()),
      el("section", { class: "account-section" }, el("h2", {}, "Session"), button("Sign out", ctx.signOut))),
  };
}
