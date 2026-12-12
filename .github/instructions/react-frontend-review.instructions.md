---
applyTo: "frontend/**/*.{ts,tsx,css,html},frontend/nginx.conf,frontend/Dockerfile,frontend/package.json,frontend/vite.config.ts"
---

# Code review instructions: React frontend

You are reviewing the React 19 + TypeScript 5.7 (strict) + Vite 6 single-page app in `frontend/`, served by nginx and proxying `/api/` to the Spring Boot backend. The only runtime dependencies are `react` and `react-dom`. The full conventions are in `frontend/AGENTS.md`. Review against them and don't contradict them.

## How to review
- Focus on correctness, security, accessibility, performance and maintainability. Skip style issues that a formatter or linter would catch.
- Only comment when you can explain the concrete problem and its impact. Prefer a suggested fix over a vague remark.
- Label each comment: **[blocker]** (bug, security, broken a11y, data exposure), **[suggestion]** (worth changing), or **[nit]** (optional). Keep nits to a minimum.
- Mention a recurring issue once, not on every occurrence.
- Don't suggest memoization, new libraries or abstractions without a concrete reason visible in the diff.

## Architecture
- Code is feature-first: `features/<area>` owns its components, hooks and local state. Code only moves to `components/` after a second real use.
- All API access goes through `data/gateway.ts`. Flag any `fetch` or XHR call inside components or hooks outside the gateway.
- Business rules belong in plain, testable TypeScript functions, not inside JSX.
- Function components and hooks only. Components should be small and pure, with data and orchestration in hooks or containers.
- File names are kebab-case and components are PascalCase.
- Flag dead code, commented-out blocks and demo data on the production path.

## TypeScript
- No `any`, unexplained `as` casts, `@ts-ignore` / `@ts-expect-error` without a reason, or non-null `!` shortcuts.
- Async and domain state should use discriminated unions (`loading | error | ready`), not several booleans that allow impossible states.
- API responses are untrusted at runtime. The types in `data/model.ts` don't enforce the shape, so flag code that assumes fields exist without validation at the boundary.
- Prefer `unknown` over `any` for caught errors and external data, and narrow it before use.

## State and effects
- Use the lowest-power tool: derived value, then local state or reducer, then URL state, then Context, then a store. Flag state that mirrors props or other state and could be computed during render.
- Filters, tabs, pagination and selected ids should live in the URL.
- Server data must not be copied into client state. Flag hand-rolled caching and refetch logic that keeps growing.
- `useEffect` is for synchronizing with the outside world only. Flag effects used to derive state or react to user events.
- Every effect must clean up (abort controllers, unsubscribe, clear timers) and list correct dependencies. Look for stale closures and race conditions, such as an old response overwriting a newer one.
- Search-as-you-type and streamed assistant answers need debouncing, cancellation of superseded requests and handling of partial results.
- Never mutate state or props. Optimistic updates need a rollback path.
- Context values must be memoized, and Context should not hold fast-changing data.
- Lists need stable, unique `key`s (no array index for reorderable or changing lists).

## Async views
- Every async view must handle loading, empty, error and success states. Flag any that are missing.
- Feature areas should be wrapped in error boundaries.
- Error messages shown to users must not leak raw backend errors, stack traces or internal details.

## Security
- Flag `dangerouslySetInnerHTML` with non-trusted data, `eval`, `new Function`, `javascript:` URLs and `innerHTML` assignments. Assistant output and imported file content are untrusted: render as text or sanitized Markdown only.
- No secrets, tokens or internal URLs in code, `VITE_*` variables, source maps or Docker build args. Every `VITE_*` value is public.
- Don't store tokens or personal data in `localStorage` / `sessionStorage`. Auth should use HttpOnly, Secure, SameSite cookies from the backend. Cookie-based state-changing requests need CSRF protection.
- Authorization is enforced by the API. Hiding a button is UX, not security. Flag client-side filtering of data the user should not receive.
- Clear session data on logout and role switch. Roles must never combine in one session.
- Build URLs with `URL` / `URLSearchParams`, validate redirect targets, and add `rel="noopener noreferrer"` to external links opened in a new tab.
- File uploads and imports need client-side type and size checks (the server still re-validates).
- Never log tokens or personal data to the console.
- New dependencies must be justified (size, maintenance, install scripts, supply-chain risk). `package-lock.json` must be updated with `package.json` and installs must use `npm ci`. Flag unpinned versions.

## Accessibility
- Use semantic elements (`button`, `a`, `nav`, `main`, `table`, headings in order) instead of clickable `div`s.
- Form controls need labels. Images need meaningful `alt` text (or `alt=""` if decorative). Icon-only buttons need an accessible name.
- Everything must be keyboard operable with a visible focus state. Check focus management in dialogs, menus and route changes.
- Use `aria-*` only when native semantics are not enough, and use it correctly.
- Don't convey information by color alone, and check contrast. Respect `prefers-reduced-motion`.
- Status changes (errors, loading, toasts) should be announced, for example with `role="status"` or `aria-live`.

## Performance
- Check bundle impact: whole-library imports, heavy code in the main chunk. Suggest `React.lazy` + `Suspense` or dynamic `import()` for feature-level or rarely used code.
- Independent requests must not run in a waterfall. Use `Promise.all` or parallel calls. Stale requests should be cancelled.
- Don't create new objects or functions in props of memoized children. Add `memo`/`useMemo`/`useCallback` only where it helps, not by reflex.
- Lists with hundreds of rows should be paginated server-side or virtualized.
- Images need explicit width and height and lazy loading below the fold. Flag layout shifts.
- Use `useTransition` or `useDeferredValue` for non-urgent updates that block input.

## Styling
- Follow the existing approach in `styles.css`. Flag duplicated rules, `!important`, magic numbers where design tokens or variables exist, and inline styles that belong in CSS.
- Layouts must work at narrow widths and not rely on fixed pixel sizes.

## Docker and nginx
- Dockerfile: `npm ci`, copy `package*.json` before sources for layer caching, pinned image tags, no secrets in `ARG`/`ENV`. Prefer a non-root runtime.
- `nginx.conf`:
  - SPA fallback `try_files $uri $uri/ /index.html`, with a real 404 for missing files under `/assets/`.
  - `no-cache` on `index.html` and `immutable` long-lived caching on hashed assets.
  - Gzip or brotli enabled.
  - Security headers: CSP without `unsafe-inline` / `unsafe-eval`, `X-Content-Type-Options`, `Referrer-Policy`, `Permissions-Policy`, `frame-ancestors 'none'`.
  - Any `location` with its own `add_header` repeats the security headers, because nginx does not inherit them.
  - The `/api/` proxy forwards `Host`, `X-Forwarded-For` and `X-Forwarded-Proto`, has sane timeouts, and sets `proxy_buffering off` on streamed routes.
  - `server_tokens off`.

## Testing
- New behavior and bug fixes need tests. The project's chosen stack is Vitest, React Testing Library, MSW, Playwright and axe.
- Tests should query by role or label and assert user-visible behavior, not implementation details or snapshots of large trees.
- Cover loading, error and empty states and role-based visibility.
- Tests must be deterministic: no real network, no arbitrary timeouts, no shared mutable state between tests.
- `npm run build` (`tsc --noEmit` and `vite build`) must pass. Point out changes that would break it.

## Do not
- Don't suggest rewriting working code purely for taste.
- Don't request changes unrelated to the diff, other than to point out a serious issue you noticed.
- Don't approve or claim something is correct when you could not verify it from the diff. Say what you couldn't check.
