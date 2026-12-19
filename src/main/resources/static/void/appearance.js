try {
  if (localStorage.getItem("void.appearance") === "light") {
    document.documentElement.dataset.theme = "light";
  }
} catch {
  // Dark remains the default when browser storage is unavailable.
}
