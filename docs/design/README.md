# void. / design handoff v1.0

Approved frontend visual identity for the incident management platform. This package is a design specification and asset library, **not an implemented application and not a Codex task prompt**.

## Files

- `DESIGN.md` — authoritative visual contract, page layouts, component rules and review checklist.
- `design-tokens.css` — theme variables, spacing, typography, motion and background grain helper.
- `assets/wordmark-on-dark.svg`, `assets/wordmark-on-light.svg` — transparent, outlined wordmarks (no fonts needed to display them).
- `assets/wordmark-on-dark.png`, `assets/wordmark-on-light.png` — transparent 1200px-wide raster versions.
- `assets/favicon.svg`, `assets/favicon.ico` — browser favicon (ICO contains 16/32/48px).
- `assets/icon-{16,32,48,180,512}.png` — raster icon variants.
- `assets/grain.png` — 192px seamless repeatable noise texture; low-alpha neutral black/white pixels.
- `reference/` — eight static visual references using actual IBM Plex Mono, including desktop dark/light overview and login, services, incident details, mobile overview, and brand board. Sample data is illustrative, not an actual running backend.

## Repository handoff

Place `DESIGN.md` at the repository root. Keep references under a documentation directory such as `docs/design/reference/`. Copy `design-tokens.css` and the `assets/` folder together into the appropriate same-origin static resource directory (the CSS grain URL is relative). Only production assets should be included in the runtime build, not the reference PNGs. Integrate with existing static routing and CSP. A future approved implementation can choose the final directory naming.

Example favicon links (adjust URL to the actual public static path):

```html
<link rel="icon" type="image/svg+xml" href="/void/assets/favicon.svg">
<link rel="alternate icon" href="/void/assets/favicon.ico">
<link rel="apple-touch-icon" href="/void/assets/icon-180.png">
```

## Typeface and asset provenance

Wordmark and favicon vector paths were generated from IBM Plex Mono Semibold, weight class 600, version 2.3, available in the design environment. Reference mockups use the actual Regular, Medium and Semibold typefaces. IBM Plex is available under the SIL Open Font License 1.1 from the official repository: https://github.com/IBM/plex. Font binaries are deliberately not included. During frontend implementation, acquire the required weights from that source, include their license, and serve them locally. SVG paths contain only the brand lettering, not an embedded font.

Background noise is original generated raster artwork. All reference screens are original static mockups using the approved identity. They are not browser screenshots and have not been tested against the live application. The package makes no trademark clearance or production accessibility certification claims.

## Review

Open `reference/overview-dark.png` first, then compare the light counterpart. Read `DESIGN.md` before implementation. Colors and dimensions in the CSS are the design defaults; verify responsive behavior and accessible contrast in the actual frontend. No repository files have been modified by this package.
