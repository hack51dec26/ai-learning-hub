# KLX Learning Hub Frontend

A React, TypeScript, and Vite application for managing employee training. The Portuguese interface includes role-specific views for Employees, Managers, Training, and Finance.

## Run locally

Requires Node.js 20.19 or later on the 20.x release line, or Node.js 22.12 or later.

```bash
cd frontend
npm ci
npm run dev
```

Open the URL printed by Vite. Choose a role under **Ver como (demo)** to explore the application with fictional data. The demo starts on December 10, 2026. Changes are saved in the browser's local storage, and the selected role is kept for the life of the tab.

- `npm run build` checks TypeScript and writes the production build to `dist/`.
- `npm run preview` serves the production build locally.

## Run with Docker

From the repository root, build the image and start the Nginx container.

```bash
docker build -t klx-frontend ./frontend
docker run --rm -p 8080:80 klx-frontend
```

Open [localhost:8080](http://localhost:8080). The [Dockerfile](Dockerfile) builds the app with Node 24 and serves the compiled files with Nginx Alpine.

To connect the Java service in a Docker build, pass `--build-arg VITE_API_BASE_URL=https://api.example.invalid` with the actual service URL. Vite embeds this value at build time. Use `/api` if a same-origin proxy forwards that path to the Java service.

## Source layout

| Path | Purpose |
| --- | --- |
| [src/components/](src/components/) | Reusable controls, cards, tables, dialogs, and status indicators |
| [src/features/](src/features/) | Role dashboards and training workflows |
| [src/data/](src/data/) | TypeScript contracts, HTTP adapter, and demo fixtures |
| [src/app.tsx](src/app.tsx) | App shell, role navigation, and session loading |
| [src/styles.css](src/styles.css) | Design tokens and responsive layouts |

## Java API integration

Create `.env.local` using [.env.example](.env.example) and set `VITE_API_BASE_URL` to the service URL. An empty value enables demo mode. In API mode, the frontend sends session cookies and obtains the authenticated role from `GET /session`. For cross-origin deployments, configure credentialed CORS and cookies on the service.

The following HTTP contract is proposed for alignment with the Java team. [model.ts](src/data/model.ts) defines the TypeScript payloads, and [gateway.ts](src/data/gateway.ts) is the HTTP adapter.

| Endpoint | Contract |
| --- | --- |
| `GET /session` | Returns the authenticated `Session`. |
| `GET /snapshot` | Returns a `Snapshot` scoped to the current session. |
| `POST /commands` | Accepts a `Command` and returns the updated `Snapshot`. |
| `GET /dashboard` | Returns the `Dashboard`, with optional `company`, `bu`, `kind`, and `personId` filters. |
| `GET /dashboard/evidence/{id}` | Returns the underlying `Evidence` for the KPI using the same filters. |
| `POST /assistant` | Accepts `{question, scope?}` and returns `{answer}`. |
| `POST /imports` | Accepts the `provider` and `file` fields as `multipart/form-data` and returns the updated `Snapshot`. |
| `GET /exports/{kind}` | Downloads a `directory`, `changes`, `learning`, or `audit` file. Use `runId` for directory and change report exports. |

The service supplies calculated compliance, training statuses, and provider activity metrics. It also enforces session permissions for commands, dashboard evidence, downloads, and assistant responses.

## Demo coverage and verification

The demo uses fictional records and answers the suggested assistant prompts from the current role's data. Configuration changes persist locally. Compliance results that depend on changed parameters become unavailable until the defaults are restored. Full recalculation, provider imports, IFCAM file generation, live metrics, and end-to-end acceptance require the Java integration.

The production build passed TypeScript and Vite checks. The Nginx container served the built HTML and JavaScript. The following checks cover the frontend and its demo adapter.

| Cases | Roles | Observed result |
| --- | --- | --- |
| AT01 | Training, Manager, Employee | The demo adapter verified bulk assignment without duplicates and recommendations. Chrome verified accepting all recommendations and enrolling in a free course. |
| AT02–AT03 | Training | Provider imports, diagnostics based on source files, and both IFCAM exports are pending API integration. |
| AT04–AT05 | Training | Chrome verified editing, persisting, and restoring the reference date. Recalculation and status transitions are pending API integration. |
| AT06–AT07 | Employee, Manager | Chrome verified reminders, notifications, access to a direct report, and denial for a profile outside the team. The adapter verified that the initial load produced no retroactive notifications. Deadline-driven transitions are pending API integration. |
| AT08 | Employee, Training | The demo adapter verified registering and validating a linked renewal. Expiry and replacement of the compliance obligation are pending API integration. |
| AT09 | Employee, Manager, Training, Finance | Chrome verified sequential approvals and the final notification. The adapter verified rejection and prevention of out-of-order approvals. |
| AT10–AT11 | Employee, Training | Chrome verified catalogue search. The adapter verified that deactivation preserves existing obligations and that an entitlement can be unknown even when activity exists. |
| AT12–AT13 | Employee, Manager, Training | Chrome verified that a suggested answer matched the dashboard. The adapter verified an out-of-scope question and a KPI with a zero denominator. Live assistant responses and provider-backed KPIs are pending API integration. |
| AT14–AT15 | Manager, Finance | The demo adapter verified scoped exports and rejected an out-of-scope download. Chrome verified denial for a restricted page. Service-side permissions are pending API integration. |
| AT16 | All | The frontend build and run instructions are available. End-to-end acceptance and IFCAM outputs are pending API integration. |
| AT17 | Employee | The demo adapter verified a fixture with three of five mandatory modules at 60%. Aggregation with real completion evidence is pending API integration. |
