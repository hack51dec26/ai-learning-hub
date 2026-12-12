# KLX Learning Hub Frontend

A React, TypeScript, and Vite application for managing employee training. The Portuguese interface includes role-specific views for Employees, Managers, Training, and Finance.

## Run locally

Requires Node.js 20.19 or later on the 20.x release line, or Node.js 22.12 or later.

```bash
cd frontend
npm ci
npm run dev
```

Open the URL printed by Vite. The development server proxies API requests to Java on port 8080. Start the Java service and PostgreSQL before opening the frontend.

- `npm run build` checks TypeScript and generates the production build in `dist/`.
- `npm run preview` serves the production build locally. Set a reachable API base URL before building for preview.

## Run with Docker

From the repository root, run `docker compose up -d --build` and open [localhost](http://localhost). The [Dockerfile](Dockerfile) builds the app with Node 24 and serves the compiled files with Nginx Alpine. Nginx forwards `/api/*` to Java and preserves the path. Java also listens directly on port 8080.

## Source layout

| Path | Purpose |
| --- | --- |
| [src/components/](src/components/) | Reusable controls, cards, tables, dialogs, and status indicators |
| [src/features/](src/features/) | Role dashboards and training workflows |
| [src/data/](src/data/) | TypeScript contracts and HTTP adapter |
| [src/features/backend.tsx](src/features/backend.tsx) | Role navigation and API-backed pages |
| [src/styles.css](src/styles.css) | Design tokens and responsive layouts |

## Java API integration

The frontend reads the database-backed API in every environment. The default `VITE_API_BASE_URL` is `/api`. For development, set `KLX_API_PROXY_TARGET` in `.env.local` if Java runs somewhere other than `http://127.0.0.1:8080`. A direct connection requires the complete API base URL (such as `http://localhost:8080/api`) and CORS configured on the Java server.

The session selector obtains the seeded role assignments from Java. Each request for a selected session sends `X-Session-Email` and one `X-Session-Role`. The Java server enforces the scope of each role.

| Role | API-backed pages |
| --- | --- |
| Employee | Personal compliance, assignments and activity, catalogue, learning paths, requests, certifications, platform access, notifications |
| Manager | Team compliance and deadlines, direct reports, assignments and recommendations, catalogue, approvals, notifications |
| Training | Population by Business Unit, executive KPIs and CSV exports, catalogue management, approvals, certification validation, provider imports and diagnostics, IFCAM runs, notifications, HR movement status, configuration and audit |
| Finance | Approval queue, notifications, own session profile |

The [HTTP adapter](src/data/gateway.ts) maps the [published API contract](../docs/openapi.yaml). The assistant sends each question to Java for Employee, Manager and Training sessions. The chat displays the answer, optional explanation, priority actions, sources and suggested follow-up questions returned by the API. The transcript stays in browser memory until a reload or session change. AI provider selection and credentials are handled by Java. The notification list refreshes when the Java WebSocket delivers a notification.
