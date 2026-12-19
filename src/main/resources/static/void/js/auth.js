import { signIn } from "./api.js";
import { appearance, logo } from "./brand.js";
import { clearPasswords, el, feedback, field, input, muted } from "./ui.js";

export function loginView(notice, signedIn) {
  const problem = el("p", { class: "form-error", role: "alert" }, notice);
  const submit = el("button", { class: "primary", type: "submit" }, "Sign in");
  const email = input("email", { type: "email", autocomplete: "username", required: true, placeholder: "you@example.com" });
  const form = el("form", { class: "form" }, field("Email", email),
    field("Password", input("password", { type: "password", autocomplete: "current-password", required: true, placeholder: "••••••••" })),
    problem, submit);
  form.addEventListener("submit", async event => {
    event.preventDefault();
    if (submit.disabled) return;
    const data = new FormData(form);
    clearPasswords(form);
    problem.textContent = "";
    submit.disabled = true;
    submit.textContent = "Signing in…";
    try {
      signedIn(await signIn(email.value.trim(), data.get("password")));
    } catch (error) {
      problem.textContent = error.status === 401 ? "Invalid email or password." : feedback(error);
    } finally {
      submit.disabled = false;
      submit.textContent = "Sign in";
    }
  });
  const node = el("div", { class: "login" },
    el("header", {}, logo(), appearance()),
    el("main", { class: "login-panel" }, el("h1", {}, "Sign in"), form,
      muted("Access is managed by your administrator.")));
  return { node, email };
}
