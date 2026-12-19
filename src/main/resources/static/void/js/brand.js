import { button, el } from "./ui.js";

export function logo() {
  return el("span", { class: "brand" },
    el("img", { src: "/void/assets/wordmark-on-dark.svg", alt: "void.", class: "dark" }),
    el("img", { src: "/void/assets/wordmark-on-light.svg", alt: "void.", class: "light" }));
}

export function appearance(label = "Appearance") {
  return button(label, () => {
    const theme = document.documentElement.dataset.theme === "light" ? "dark" : "light";
    document.documentElement.dataset.theme = theme;
    document.querySelectorAll("[data-appearance]").forEach(control =>
      control.setAttribute("aria-pressed", String(theme === "light")));
    try {
      localStorage.setItem("void.appearance", theme);
    } catch {
      // Appearance still works for the current page.
    }
  }, "plain", { "data-appearance": "",
    "aria-label": label === "Appearance" ? "Appearance (light theme)" : label,
    "aria-pressed": String(document.documentElement.dataset.theme === "light") });
}
