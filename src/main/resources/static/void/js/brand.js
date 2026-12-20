import { textChoices } from "./selection.js";
import { button, el } from "./ui.js";

export function logo() {
  return el("span", { class: "brand" },
    el("img", { src: "/void/assets/wordmark-on-dark.svg", alt: "void.", class: "dark" }),
    el("img", { src: "/void/assets/wordmark-on-light.svg", alt: "void.", class: "light" }));
}

function currentTheme() {
  return document.documentElement.dataset.theme === "light" ? "light" : "dark";
}

function setTheme(theme) {
  document.documentElement.dataset.theme = theme;
  try {
    localStorage.setItem("void.appearance", theme);
  } catch {
    // Appearance still works for the current page.
  }
}

export function appearance() {
  const toggle = button("Appearance", () => {
    setTheme(currentTheme() === "light" ? "dark" : "light");
    toggle.setAttribute("aria-pressed", String(currentTheme() === "light"));
  }, "plain", { "aria-label": "Appearance (light theme)", "aria-pressed": String(currentTheme() === "light") });
  return toggle;
}

export function appearanceChoices() {
  return textChoices("Color theme", [["dark", "Dark"], ["light", "Light"]], currentTheme(), setTheme);
}
