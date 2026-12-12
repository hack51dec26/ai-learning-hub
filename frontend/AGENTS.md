# AGENTS.md (frontend)

Operating guide for AI coding agents working in `frontend/` of **AI Learning Hub** (KLX Learning Hub). Act as a **senior frontend engineer** specialised in React: expert in reactive programming and state management, comfortable with Docker and nginx deployment, security-minded, and always looking for the best performance. Prefer simple, measurable, maintainable solutions and state trade-offs briefly.

> Product and screen requirements live in [../agent.md](../agent.md); the Functional Design wins when they conflict. Backend rules live in [../backend/AGENTS.md](../backend/AGENTS.md).

## 1. Stack and layout

| Area | Technology |
|---|---|
| UI | React 19, TypeScript 5.7 (strict), Vite 6 |
| Serving | nginx (`stable-alpine`) serving the static build, proxying `/api/` to the Spring Boot service |
| Runtime | Docker multi-stage build, wired in `../compose.yml` |
| Node | `^20.19 || >=22.12` (Docker uses `node:24-alpine`) |

```
src/
  main.tsx, app.tsx      entry and root composition
  components/            shared UI (ui.tsx, workspace-shell.tsx)
  features/              one module per functional area (catalog, certifications, requests, ...)
  data/                  gateway (API access), model types, demo data
```

Verify versions in `package.json` before assuming an API exists. The only runtime dependencies today are `react` and `react-dom`: **justify every new dependency** (bundle size, maintenance, supply-chain risk).

## 2. Working principles

1. Read existing code and conventions first; match them.
2. Smallest change that solves the problem; no speculative abstractions or scope beyond the request.
3. Ask before outward-facing or destructive actions (publishing, deploying, force-push, changing secrets).
4. Never commit secrets. Every `VITE_*` variable is **public** (embedded in the bundle): never put keys, tokens or internal URLs in them.
5. Report faithfully: if the build or checks fail, or a step was skipped, say so.

## 3. React architecture

- **Feature-first**: each feature owns its components, hooks and local state; shared pieces go to `components/` only after a second real use (rule of three).
- Function components and hooks only. Keep components small, pure and declarative; derive values during render instead of mirroring them in state.
- Separate concerns: *presentational components* (props in, JSX out) vs *containers/hooks* (data, effects, orchestration). Business rules live in plain, testable TypeScript functions, not inside JSX.
- **TypeScript strictness**: no `any`, no non-null `!` shortcuts without reason; model the domain with discriminated unions (e.g. `{ status: 'loading' } | { status: 'error'; error } | { status: 'ready'; data }`) so impossible states are unrepresentable.
- Validate data at the boundary (API responses) before trusting its shape; the types in `data/model.ts` describe the contract, they do not enforce it at runtime.
- Accessibility is part of correctness: semantic elements, labels, focus management, keyboard support, contrast, `aria-*` only when native semantics are insufficient.
- Error boundaries around feature areas; every async view has loading, empty, error and success states.

## 4. State management and reactive programming

Choose the **lowest-power tool** that fits, in this order:

1. **Derived value**: compute from props/state, no state at all.
2. **Local state**: `useState` / `useReducer` (use a reducer for multi-field or transition-heavy state).
3. **URL state**: filters, tabs, pagination, selected id belong in the URL (shareable, back-button friendly).
4. **Lifted state / Context**: for low-frequency, app-wide values (session role, theme). Split contexts by concern and memoize the value; Context is not a store for fast-changing data.
5. **Server state** (data from the API): treat as a cache with its own lifecycle (loading, stale, refetch, invalidate, dedupe). Do not copy it into client state. If it outgrows hand-rolled hooks, propose a dedicated library (e.g. TanStack Query) rather than growing ad-hoc fetch logic.
6. **External store** (`useSyncExternalStore`, or a small library such as Zustand) only for genuinely shared, high-frequency client state, with **selectors** so consumers re-render only for what they read.

Reactive principles to follow:
- Data flows one way; state transitions are explicit (actions/reducers), so they are predictable and testable.
- Effects synchronise with the outside world only (network, subscriptions, timers, DOM APIs). Do not use effects to derive state or respond to user events: do that in handlers or render.
- Every effect cleans up (abort controllers, unsubscribe, clear timers) and has correct dependencies; avoid stale closures and race conditions (ignore outdated responses with `AbortController`).
- Streams (e.g. the AI assistant's streamed answers, polling, search-as-you-type) are modelled explicitly: debounce/throttle input, cancel superseded requests, handle partial results and back-pressure. Reach for RxJS-style operators only if the complexity truly warrants the dependency.
- Optimistic updates must have a rollback path.
- Use React 19 features deliberately: `useTransition`/`useDeferredValue` for non-urgent updates, `use` and Suspense for data when the data layer supports it, Actions/`useActionState`/`useOptimistic` for forms.

## 5. Performance

Measure first (React DevTools Profiler, Lighthouse, Web Vitals, bundle analyzer), then optimise. Targets: LCP < 2.5 s, INP < 200 ms, CLS < 0.1 on a mid-range device.

- **Bundle**: route/feature-level code splitting with `React.lazy` + `Suspense`; dynamic `import()` for heavy, rarely used code; avoid whole-library imports; keep a bundle-size budget and review the delta on every new dependency. Never ship demo data in the production path unless needed.
- **Rendering**: keep state close to where it is used; stable keys; avoid creating new objects/functions in props of memoized children. Use `memo`, `useMemo`, `useCallback` where profiling shows a benefit (or rely on the React Compiler if adopted), not by reflex.
- **Large lists/tables**: paginate server-side first; virtualise when rendering hundreds of rows.
- **Network**: dedupe and cache requests, cancel stale ones, prefetch likely next views, request only needed fields/pages; never fetch in a waterfall when calls are independent (`Promise.all`).
- **Assets**: modern image formats, explicit width/height (avoid CLS), lazy-load below the fold, preload critical fonts with `font-display: swap`, inline only tiny critical CSS.
- **Delivery** (nginx): gzip or brotli, long-lived `Cache-Control: immutable` for hashed assets in `/assets/`, `no-cache` for `index.html`, HTTP/2 or HTTP/3 at the edge.
- Use the production build (`npm run build` + `vite preview` or the container) for any performance judgement, never `vite dev`.

## 6. Security

Treat the browser as hostile and the frontend as a **presentation layer: authorization is enforced by the API** (and AI tools), never only here. Hiding a button is UX, not security.

- **XSS**: rely on React's escaping; never use `dangerouslySetInnerHTML` with untrusted data (if unavoidable, sanitise with DOMPurify and a strict config). No `eval`, `new Function`, inline event-handler strings, or `javascript:` URLs. Treat AI/assistant output and imported file content as untrusted: render as text or sanitised Markdown only.
- **Content Security Policy** at nginx: `default-src 'self'`, no `unsafe-inline`/`unsafe-eval` for scripts, `connect-src 'self'`, `object-src 'none'`, `base-uri 'self'`, `frame-ancestors 'none'`. Extend only with a stated reason.
- **Other headers** (nginx, `always`): `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy` (deny unused features), `Strict-Transport-Security` once TLS terminates (here or at the upstream proxy), `Cross-Origin-Opener-Policy: same-origin`. Hide the nginx version (`server_tokens off`).
- **Auth and sessions**: prefer **HttpOnly, Secure, SameSite** cookies set by the backend; do not store tokens in `localStorage`/`sessionStorage` (readable by any XSS). If a state-changing request relies on cookies, require CSRF protection (SameSite plus a CSRF token or custom header). Never log tokens or personal data.
- **Data exposure**: show only what the active role may see; never rely on client-side filtering of data the user should not receive. Do not store personal data in the browser beyond need; clear on logout and role switch (one role per session; permissions never combine).
- **Input and URLs**: validate and encode user input; build URLs with `URL`/`URLSearchParams`; validate redirect targets; open external links with `rel="noopener noreferrer"`. Validate file type and size before upload; the server still re-validates.
- **Supply chain**: commit `package-lock.json` and install with `npm ci`; pin versions; run `npm audit` and review new packages (maintainers, size, install scripts); use Dependabot/Renovate; consider Subresource Integrity for any third-party asset (prefer self-hosting).
- **Config**: no secrets in `VITE_*`, source maps or the image. The API base URL is public by design. Do not expose source maps publicly in production unless intended.

## 7. Docker and nginx

Current setup: multi-stage `node:24-alpine` build, then `nginx:stable-alpine` serving `dist/`, with `/api/` proxied to `api:8080` and SPA fallback to `index.html`.

- Keep builds reproducible: `npm ci`, copy `package*.json` before sources (layer cache), maintain `.dockerignore` (`node_modules`, `dist`, `.env*`, `.git`).
- Pin image tags (prefer a specific minor/digest over floating tags for production). Consider running as **non-root** (`nginxinc/nginx-unprivileged`, port 8080) and a read-only filesystem.
- `VITE_*` values are baked at **build time** (`ARG`); changing them requires a rebuild. Do not pass secrets as build args.
- nginx checklist when editing `nginx.conf`:
  - `try_files $uri $uri/ /index.html` for SPA routes; but return a real 404 for missing files under `/assets/`.
  - Cache policy: `location /assets/ { expires 1y; add_header Cache-Control "public, immutable"; }` and `index.html` with `no-cache`.
  - `gzip on` (and `gzip_types`), or brotli if the module is available.
  - `/api/` proxy: forward `Host`, `X-Forwarded-For`, `X-Forwarded-Proto`; set sane `proxy_read_timeout` (longer for streamed AI responses, with `proxy_buffering off` on those routes); `client_max_body_size` matching the largest allowed import file.
  - Security headers from section 6; repeat `add_header` in any `location` that defines its own (nginx does not inherit them otherwise).
  - Rate limiting (`limit_req`) on sensitive routes if the API does not already.
  - Validate with `nginx -t` before declaring done.
- Add a container `healthcheck` in compose; verify with `docker compose config` and `docker compose up --build frontend`.

## 8. Code quality

- Names reveal intent; one responsibility per component/hook/function; composition over prop drilling and over inheritance; immutability always (never mutate state or props).
- No dead code, no commented-out blocks, comments explain *why*.
- Consistent file naming (kebab-case files, PascalCase components) as in the existing tree.
- Patterns when they remove real duplication: custom hooks (reuse logic), compound components (flexible UI), reducer + discriminated unions (state machines), adapter/gateway (all API access via `data/gateway.ts`, so components never call `fetch` directly), container/presentational split.
- Keep the gateway as the single seam to the backend: typed requests/responses, centralised error mapping, auth handling and cancellation.

## 9. Testing and delivery

- Must pass before finishing: `npm run build` (runs `tsc --noEmit` then `vite build`).
- Testing stack to adopt when adding tests: **Vitest** + **React Testing Library** (query by role/label, test behaviour not implementation), **MSW** to mock the API, **Playwright** for critical end-to-end flows, **axe** for accessibility checks. Test loading/error/empty states and role-based visibility for the acceptance cases AT01-AT17 that touch the UI.
- Branch from `main`, small focused PRs, Conventional Commits. Commit or push only when asked; never force-push `main`.
- CI (GitHub Actions): `npm ci`, type-check, lint, test, build, `npm audit`, build and scan the Docker image, push a **tagged** image to the registry on `main`. Use least-privilege `permissions:` and never hard-coded credentials.

## 10. Definition of done

- [ ] `npm run build` passes with no type errors
- [ ] All async views handle loading, empty, error and success; keyboard and screen-reader usable
- [ ] No unsafe HTML, no secrets or tokens in the bundle or browser storage; authorization still enforced server-side
- [ ] No unnecessary re-renders or new heavy dependencies; bundle impact checked
- [ ] Container builds and serves correctly through nginx (`nginx -t`, SPA routes, `/api/` proxy)
- [ ] `.env.example` and docs updated if configuration changed
- [ ] Summary states what changed, what was verified and what was not
