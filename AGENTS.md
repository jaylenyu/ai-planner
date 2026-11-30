# Repository Guidelines

## Project Structure & Module Organization
- `backend-spring/`: Java 21 / Spring Boot 3 API (Gradle, base package `us.dateplanner`) with the AI pipeline (`ai/`), auth, admin, and services. Tests live under `backend-spring/src/test/java/`. Configuration is `backend-spring/src/main/resources/application.yml`; Flyway migrations sit in `backend-spring/src/main/resources/db/migration/`.
- `frontend/`: Next.js 16 App Router app. UI components are under `src/components/`, hooks in `src/hooks/`, and library helpers (API client, auth utilities, shared types) in `src/lib/`.
- `infra/`: Compose files, Nginx config and test-server setup. Backend deploys use `.github/workflows/deploy-spring.yml` (manual, `target=test|prod`; see `backend-spring/DEPLOY.md`); backend CI is `.github/workflows/ci-spring.yml`. Frontend CI is `ci.yml` and frontend deploys are `deploy.yml` (main) and `canary.yml`/`deploy-test.yml` (canary). Server-side `.env` and compose files live outside the repo on the EC2 host.

## Build, Test, and Development Commands
- Backend dev server: `cd backend-spring && ./gradlew bootRun` (port 4000; needs `DATABASE_URL` and `JWT_SECRET` in the environment).
- Backend compile + tests + jar: `cd backend-spring && ./gradlew build` before commits (same as CI). No separate lint task is configured.
- Backend tests: `cd backend-spring && ./gradlew test` (integration tests use Testcontainers PostgreSQL, so Docker is needed or they are skipped).
- Frontend dev server: `cd frontend && npm run dev` (Next.js on port 3000).
- Frontend lint: `npm run lint` (runs `eslint`).

## Coding Style & Naming Conventions
- Backend is Java 21 with 4-space indentation, PascalCase classes and camelCase members; frontend is TypeScript with 2-space indentation, camelCase for variables/functions and PascalCase for components.
- Run ESLint (`frontend` Next.js config) before pushing. Avoid non-ASCII characters unless UI copy requires Korean text.
- Backend settings are read from environment variables (see `application.yml`); the backend does not load `.env` itself, so export them in the shell or IDE run config. The frontend uses `.env.local`. Reference `.env.production.template` for required keys.

## Testing Guidelines
- Backend uses JUnit 5 and Spring Boot Test; mirror the main package under `src/test/java` and name classes `*Test` (integration tests `*IT`). Keep tests deterministic; mock external services (OpenRouter, Naver) when possible.
- Schema changes need a new Flyway `V<n>__*.sql`; Hibernate only validates the schema (`ddl-auto: validate`), so run the integration tests after changing entities or migrations.

## Commit & Pull Request Guidelines
- Follow conventional-style prefixes seen in history (`feat:`, `fix:`, `docs:`, `chore:`). Keep subject under ~60 chars and include concise body when context is needed.
- PRs should describe the change, note testing performed, and link to issues/tasks. Attach screenshots/GIFs for UI changes and mention any env or Flyway migration impacts.

## Security & Configuration Tips
- Do not commit secrets. Keep `NAVER_*`, `OPENROUTER_API_KEY`, and OAuth keys in local `.env` or GitHub Secrets only.
- When debugging place search, ensure `NAVER_SEARCH_CLIENT_ID/SECRET` are set; missing keys log a warning and return empty search results.
