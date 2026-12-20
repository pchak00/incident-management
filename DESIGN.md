# void. — visual identity and frontend design contract

Version 1.1 · Approved visual direction · Phase 6.1 polish

This file defines the visual source of truth for void., a self-hosted incident management and service monitoring platform. `AGENTS.md` remains authoritative for domain rules, authorization, testing, and engineering workflow. This file does not authorize implementation or change backend business rules. Reference PNGs depict illustrative states, not real production data.

## 1. Identity

- Product and wordmark: **void.** (lowercase, same-color trailing period). Never use Void, VOID, IncidentOps, an alternative symbol, or an accompanying tagline in branded UI.
- IBM Plex Mono Semibold (600), tracking approximately -0.07em. Use the supplied outlined SVGs, not a substitute typeface. The dark-background asset is `assets/wordmark-on-dark.svg`; the light-background asset is `assets/wordmark-on-light.svg`. Transparent PNG equivalents are included for documentation.
- The favicon is **v.** in the same typeface and weight on an obsidian background. Use `assets/favicon.svg` with `assets/favicon.ico` as fallback; PNG icons at 16, 32, 48, 180 and 512 px are included.
- Wordmark and favicon are monochromatic. No texture, gradients, shadows, outline effects, badges, taglines or embellishments applied to them. Keep native aspect ratio, adequate clear space, and accessible alt text `void.`. Typical nominal wordmark font size 40px (sidebar), 44px (login); size outlined assets to comparable visible glyph height rather than stretching their viewBox. The login wordmark sits top left.
- Personality: quiet, mysterious, calm, precise, spacious and restrained. Typography and negative space carry the design. This is an engineering workspace, not a marketing site.

## 2. Theme tokens

Dark is the default, even if the system prefers light; provide Dark and Light choices under Account → Appearance and an Appearance control on the sign-in screen, persist only non-sensitive appearance preference, and apply it before paint where feasible without relaxing CSP. Use `design-tokens.css` as the token source; avoid per-page hardcoded theme values.

| Role | Obsidian (dark) | Porcelain (light) |
|---|---|---|
| Canvas | #09090B | #F8F8F7 |
| Sidebar | #0F0F11 | #EFEFEE |
| Input/hover/dialog surface | #1D1D20 | #E4E4E4 |
| Primary text | #F4F4F5 | #202024 |
| Secondary text | #A1A1AA | #626269 |
| Muted metadata | #81818B | #6E6E77 |
| Healthy | #91B79B | #39754A |
| Failing | #CFB17C | #89651E |
| Unhealthy | #E18B8B | #B23D3D |
| Unknown | #81818B | #6E6E77 |
| Primary button | #F4F4F5 | #202024 |
| Primary button text | #09090B | #FFFFFF |

Brand colors are monochrome; semantic colors are reserved for meaningful state. Show readable status text in addition to a small colored dot. Lifecycle state is independent of service health: OPEN may use unhealthy color, ACKNOWLEDGED/WORKING may use failing color, RESOLVED may use healthy color, but never communicate that an unresolved incident is resolved merely because its service recovered. Show inactive service state explicitly rather than equating it with a failed check.

Use stronger secondary/foreground text or an adjusted accessible token for small labels on raised surfaces whenever the muted token fails WCAG AA contrast. Do not sacrifice input discoverability or keyboard focus for visual minimalism. Grain is background-only: repeat `assets/grain.png` at native 192px size, static, full supplied alpha in dark mode and half opacity in light mode. Never animate, stretch, blur, or overlay it on text. Keep it extremely subtle; reduce/remove if readability or rendering performance suffers.

## 3. Typography

Use actual IBM Plex Mono for all interface typography (400 regular, 500 medium, 600 semibold). Host font resources locally; no CDN or external runtime request. Font binaries are not included in this handoff. Obtain the three licensed weights from the official IBM Plex repository https://github.com/IBM/plex, retain the accompanying SIL Open Font License, and declare local @font-face rules in the application. Use ui-monospace/Consolas/monospace fallback. Do not use an unrelated sans-serif in headings.

| Element | Nominal size | Weight |
|---|---:|---:|
| Sidebar wordmark | 40px | 600 |
| Login wordmark | 44px | 600 |
| Page title | 36–40px | 400 |
| Metric number | 56–64px | 400 |
| Section title | 18px | 500 |
| Body/navigation | 14px | 400 |
| Selected navigation | 14px | 600 |
| Button | 13px | 500 |
| Label | 12px | 400 |
| Metadata and table headings | 12px | 400 |

Body line height around 1.6; headings around 1.2. Keep metrics typographic rather than enclosed in cards. Use tabular numbers (inherent in mono). Use readable secondary text for metadata and table headings. Enlarge essential text where appropriate. Sentence-case navigation and page headings; uppercase only for occasional quiet metadata labels. Do not make interface-wide copy lowercase just because the brand is lowercase.

## 4. Layout and surfaces

- Desktop fixed/sticky 224px text-only sidebar, no visible dividing line, sidebar tone subtly different from canvas. Main canvas 44px padding and max content width 1440px; center if needed on very wide displays. Let content scroll independently without clipping navigation.
- Main navigation: Overview, Services, Incidents, Engineers. Secondary: Account. Appearance lives on the Account page, including for roleless accounts. Current identity and Sign out near sidebar bottom. Use only available role-authorized pages; roleless users still need Account and Sign out. Active nav indicated by small monochrome dot and semibold text, not a filled nav pill. Unresolved count beside Incidents is optional, based on real data only. No navigation icons.
- Main grouping through alignment, negative space and hierarchy. Major sections 48–64px apart; rows 16–24px apart; form gaps 20px. Base spacing 4px. Controls use 4px corners. No decorative card grid, boxes, row rules, gradients, shadows or glass effects.
- Suggested responsive breakpoints (implementation defaults): desktop >=1024px; tablet 768–1023px (24px content padding, collapse sidebar if needed); mobile <768px (20px padding, wordmark and text Menu control, accessible navigation drawer or disclosure). Stack main sections on smaller screens; metric grid wraps and all metrics remain available. Dense data tables may wrap or scroll within a labelled region; no whole-page horizontal overflow. Preserve all permissions and functions on mobile.
- Use visible focus rings and readable input boundaries when necessary. Give dialogs a subtle tonal surface and dim the background for modal focus. Use outlines for keyboard focus and input boundaries. Accessibility overrides purely decorative constraints.

## 5. Page references and content

All reference images are static mockups, not browser screenshots or a working UI. Follow layout, type, and spacing; never hardcode depicted names, versions, counts, timestamps, roles, or sample service state. Use the live API and current identity. Prefer the existing API contracts; missing metrics must not be invented.

### Overview

Reference `reference/overview-dark.png` and `reference/overview-light.png`; mobile `reference/overview-mobile-dark.png`.

Quiet typographic header, concise status sentence, admin-only New service action, three unboxed metrics (monitored services, unresolved incidents, unhealthy services), service-health list and active incidents side by side on desktop. Real counts must reflect total filtered result metadata or other verified aggregate data, not just the first page. State whether counts include inactive services; distinguish monitoring disabled/inactive/unknown from an actual all-clear. When data unavailable, show unavailable/stale, not zero. Include all required health counts via secondary text or filters without inflating the hero. Incident summaries may show recovered-but-unresolved state if supported by actual data. No fabricated uptime or charts. Last synced refers to actual successful API refresh, not scheduler status.

### Login

Reference `reference/login-dark.png`, `reference/login-light.png`.

Full canvas, top-left wordmark, Appearance control at top right, centered approximately 360px max-width form; no enclosing card. Sign in heading, Email and Password with explicit labels and safe autocomplete, monochrome full-width Sign in button, operational hint about administrator-managed access if appropriate. No tagline, registration link, imagery, decorative background or marketing. Use generic invalid-credentials message. Provide loading and expired-session states.

### Services

Reference `reference/services-dark.png`.

Page title, short functional subtitle, admin-only New service action. Inline Health (All, Healthy, Failing, Unhealthy, Unknown) and Activation (All, Active, Inactive) choices, borderless table/list with service name, endpoint, current health, interval and failures. Paginate using server totals. Responders read only; admins can register, edit configuration, activate/deactivate. Explain that registering a URL does not authorize outbound monitoring; operator allowlist remains outside UI. Do not claim disabled monitoring is an outage. Keep forms simple and use explicit validation.

### Incidents and incident detail

Reference `reference/incident-dark.png`.

Incident list: newest first, pagination, inline status choices, and a paged affected-service picker. Show service names with their endpoint and ID to distinguish duplicates. Include All services. Keep text labels for lifecycle, affected service, lead and timestamp. Details resemble a case file: title, lifecycle state, current service health, actor/lead, timestamps; chronological event history with timestamp, small dot, event description and true human/system attribution. Use the event title and actor on routine rows and retain meaningful details, including the assignee when a lead is assigned. No enclosing timeline panel or decorative timeline rail. Show report on the open canvas, beside timeline on desktop, stacked on mobile. Display only legal authorized actions (Acknowledge, Assign lead, Resolve); backend remains authoritative. Manual resolution may be valid even when service remains unhealthy. Report is plain text and optional, editing restricted to original author with current response permissions. Do not invent event details unavailable from API. On 409 refresh the current incident without losing unsaved user content.

### Engineers and Account

Reuse borderless lists and simple forms, not additional dashboard cards. Admin-only registration and role replacement. Show Provision for unprovisioned engineers and Reset password for provisioned engineers. Responders read as permitted. Account includes current identity and roles, password change, Dark and Light choices, and Sign out. Handle last-admin conflicts and session invalidation. Never display hashes, tokens or passwords after submission; clear sensitive inputs. Keep roleless authenticated accounts restricted to permissible actions.

## 6. Components and interaction

- Primary button: monochrome filled, 4px radius, 13px medium, compact 40–44px height. Secondary button: subtle neutral surface or text action. Destructive confirmations explicit; reserve semantic red for meaningful warnings. Do not turn all actions into pill buttons.
- Input: solid subtle surface, visible label above, helper/error below; readable placeholder, focus indicator and accessible contrast. Do not rely on placeholder as label. Provide validation and disabled/busy states.
- Small fixed choices use inline native radio controls with visible selection and keyboard focus. Paged pickers use a labeled disclosure and native option buttons inside a monochromatic surface with a small chevron and selected indicator. Support arrow keys and Home/End within the options, Enter or Space to select, and Escape to close and return focus. Keep the selection names and states available to assistive technology.
- Status: 6px semantic dot plus text; text alone must communicate meaning. Avoid oversized colored badges.
- Tables: aligned headers and columns, spacing rather than dividing lines. Hover/focus may use a subtle surface. Text filters and pagination controls; accessible hit targets and semantic table/list structure.
- Empty: omit absent children from DOM updates and preserve user-supplied text. Use a plain short status message (e.g. “All clear.” only if verified appropriate) and actionable next step where applicable. Loading: discreet text or minimal skeleton, no decorative motion. Errors: concise actionable ProblemDetail mapping; no internal errors, passwords, tokens or network details.
- Transition tokens: hover 120ms, navigation 180ms, page entrance 200ms, dialog 180ms, status 250ms, theme 200ms. Gentle fades/color changes only; no looping motion, animated grain, bouncing metrics, or status pulsing. Respect prefers-reduced-motion.

## 7. Engineering and fidelity constraints

The approved Phase 6 architecture is lightweight HTML/CSS/modular JavaScript served same-origin by Spring Boot, using the existing session and CSRF contracts, unless a later explicit decision changes it. Preserve backend authorization and security headers. Never store secrets in browser storage. Use safe DOM text APIs for all untrusted content. Fetch current roles and refresh data reliably; no overlapping polling (target ~5s), stop when signed out, pause/reduce when hidden, avoid stale responses and preserve unsaved forms. 401 transitions to login; 403 and 409 present actionable errors. Do not automatically retry unsafe writes. These are frontend design constraints, not new domain rules.

Reference fidelity means typography, negative space, visual hierarchy, brand assets, palette, and behavior across states; it does not mean pixel-perfect imitation of a 1440px screenshot at every viewport. Preserve focus, touch targets, contrast, semantic labels, zoom support and screen-reader access. Verify both themes, mobile layout, role-specific states, empty and error states. Use local font resources and assets and honor CSP; no remote images, fonts, libraries or analytics are required. Reference images are design review material, not assets to render as the actual interface.

## 8. Non-negotiable prohibitions

No generic AI dashboard aesthetics: decorative KPI cards, section boxes, divider-heavy tables, gradients, glassmorphism, glow, exaggerated rounding, arbitrary icons, fake charts, invented metrics, unnecessary copy, taglines, stock illustrations, and excessive badges or animations. No logo modifications. No rebranding. Do not introduce a new framework solely to reproduce the approved appearance. Keep the original domain and security invariants intact.

## 9. Review checklist

- [ ] Exact lowercase `void.` semibold wordmark and same-color period; `v.` favicon; no tagline.
- [ ] Dark default, light available and consistent; actual locally hosted IBM Plex Mono.
- [ ] Text-only sentence-case sidebar and active dot; top-left login logo.
- [ ] Spacious open canvas with no decorative containers or dividers; quiet numeric metrics.
- [ ] Grain nearly imperceptible and background-only; subtle motion, reduced-motion support.
- [ ] Consistent controls, accessible keyboard focus, contrast, semantics, mobile and zoom.
- [ ] All states use real authenticated backend data and permissions, no fake metrics.
- [ ] Review actual browser captures against reference PNGs and report gaps honestly.

The exact tablet/mobile breakpoints, accessibility-specific contrast adjustments, and dialog dimensions are implementation defaults, not separately user-approved visual changes. Do not alter the approved brand or core style to resolve ordinary responsive details.
