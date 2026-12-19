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

## Repository locations

The visual contract is [DESIGN.md](../../DESIGN.md). The [reference mockups](reference/) and [raster wordmarks](assets/) stay outside the application. The production SVGs, browser icons, grain and tokens live together under [Spring Boot static resources](../../src/main/resources/static/void/). [Packaged browser captures](verification/) show the implemented dashboard using controlled fixture data.

## Typeface and asset provenance

Wordmark and favicon vector paths were generated from IBM Plex Mono Semibold, weight class 600, version 2.3, available in the design environment. Reference mockups use the actual Regular, Medium and Semibold typefaces. IBM Plex is available under the SIL Open Font License 1.1 from the official repository: https://github.com/IBM/plex. The application serves the three IBM Plex Mono WOFF2 weights and the SIL Open Font License locally. The fonts come from [IBM Plex Mono 2.5.0](https://github.com/IBM/plex/tree/2f9ba1b25957d958db71a849e85d72e3ecfb845a/packages/plex-mono). SVG paths contain only the brand lettering, not an embedded font.

Background noise is original generated raster artwork. All reference screens are original static mockups using the approved identity. The packaged browser captures are stored separately for comparison. The package makes no trademark clearance or production accessibility certification claims.

## Review

Open `reference/overview-dark.png` first, then compare the light counterpart. Read `DESIGN.md` before implementation. Colors and dimensions in the CSS are the design defaults; verify responsive behavior and accessible contrast in the actual frontend.
