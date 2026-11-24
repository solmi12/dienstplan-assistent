# Dienstplan-Assistent: Project Context

## What this is
A web app for care homes (Pflegeheime) that helps the PDL (care manager) plan shifts:
1. Ersatz finden (MVP): when someone calls in sick, find and rank replacements with reasons.
2. Rule check: validate any plan against hard/soft rules (rest time, Fachkraft minimum, etc.).
3. Later: plan view, three ranked monthly plans (Timefold Solver), Excel/PDF export.
Input is a MediFox Excel export (Apache POI). Nothing medical is stored.
Full spec: docs/project-plan.pdf

## Decisions already made (do not re-debate)
- Backend: Java 21, Spring Boot 4.2 (Boot 3 no longer offered by Initializr), Maven, modular monolith with Spring Modulith.
  Modules: importer, rules, replacement, planner, export, audit, shiftcodes.
  The `rules` module must have NO database or web code (pure, unit-testable).
- API: REST + JSON, documented with springdoc-openapi. No SOAP, no gRPC, no microservices.
- DB: PostgreSQL 16, Flyway migrations (never edit a released script),
  home_id on every table except home, plus row-level security (multi-tenant).
- Auth: Keycloak. Roles: PDL, WBL, MITARBEITER, ADMIN. Backend validates JWT tokens.
- Frontend: Angular PWA (later milestone).
- Packaging: Docker + Docker Compose. Must also run unchanged on a home's own server.
- CI/CD: GitHub Actions (private repo).
- Dev data: fake data only (generator with 30 invented workers). Never real names.
- Rules are data, not code: fixed catalogue of rule types; PDL sets numbers, hard/soft, weights.

## Current state (M0 and M1 done, next: M2 rule check)
- Repo: github.com/solmi12/dienstplan-assistent (private), branch main.
  The user commits and pushes; Claude says "done" and suggests a commit message.
- docker-compose.yml:
  - postgres:16, container dienstplan-postgres, port 5432, owner user dienstplan / devpassword123 / db dienstplan_db
  - keycloak 26.0, container dienstplan-keycloak, host port 8081 -> 8080, admin / admin123, start-dev,
    imports keycloak/realm-dienstplan.json on fresh start (after editing: docker compose up -d --force-recreate keycloak)
- Keycloak realm `dienstplan`: roles PDL/WBL/MITARBEITER/ADMIN; clients dienstplan-backend (public, password
  grant for dev testing) and dienstplan-frontend (public, PKCE S256, localhost:4200); test users
  pdl.test/wbl.test/mitarbeiter.test/admin.test, password test123, fixed IDs d0000000-...-00000000000{1..4}.
- Backend (backend/): Spring Boot 4.2.0, Java 21, springdoc 3.2.1, Spring Modulith 2.2.0 (ModularityTest).
  Run: cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
  - Two DB users: DB_USER (owner, only Flyway) and DB_APP_USER dienstplan_app (the app; RLS applies).
    Local values in git-ignored application-dev.yml (see application-dev.yml.example).
  - Flyway: V1 data model (14 tables, home_id everywhere, same-home composite FKs), V2 row-level security,
    V3 home_of_user(). Dev profile also runs db/devdata (R__ dev home + legend, fixed IDs a0000000-..., b0000000-...).
  - Modules: auth (JWT, roles, CORS, GET /api/me incl. home), tenant (TenantFilter -> TenantContext ->
    app.home_id on every connection), shiftcodes (GET /api/shift-codes?date=).
  - spring-modulith-starter-jpa (event_publication table) not added yet.
  - Fake data: ./mvnw test-compile exec:java -> target/fake-data/ (MediFox-style Excel, guessed layout,
    clean + "mit-fehlern" with 4 known violations). Code in src/test/java/de/dienstplan/devdata.
- Frontend (frontend/, separate session): Angular 22 PWA, design system, Keycloak login, shows current user.
- CI: .github/workflows/backend.yml and frontend.yml (run per changed folder).

## Next steps, in this order
(All M0 steps done.)
1. Generate the Spring Boot project directly into backend/ (Maven, Java 21,
   group de.dienstplan, artifact dienstplan-backend). Dependencies: web, security,
   oauth2-resource-server, data-jpa, flyway, postgresql, validation, springdoc-openapi,
   spring-modulith, actuator, testcontainers. Connect to the Postgres above. Verify it starts.
2. Keycloak: realm `dienstplan`, client `dienstplan-backend`, roles PDL/WBL/MITARBEITER/ADMIN,
   one test user per role. Export the realm to a JSON file in the repo for automatic re-import.
3. Protected /api/me endpoint to prove login works.
4. Angular skeleton with Keycloak login.
5. GitHub Actions: build and test on push.
6. Fake-data generator (30 workers, Altbau/Neubau, one month of plans).

## Milestone roadmap
M0 Setup, M1 Data model + RLS + shift codes, M2 Rule check (unit tests per rule),
M3 Excel import, M4 Ersatz finden (demo), M5 Plan view, M6 Three suggestions (Timefold),
M7 Export + docs, M8 Pilot.

## How I want you to work
- One small step at a time. Each step ends with something that runs and is verified.
- First tell me the plan in a few lines, then do it.
- Explain briefly what each command or file does (I am learning). Keep it concise.
- Unit tests for every rule before it is used anywhere.
- Never commit secrets. Dev passwords above are dev-only. Use application-dev.yml or env vars.
- Ask before big structural changes. Commit in small steps with clear messages.
- I am on Linux (user msoulmi), IntelliJ IDEA.

## Folder ownership (two Claude sessions run in parallel)
- Backend session (IntelliJ): works only in backend/, plus the shared files
  docker-compose.yml, keycloak/, .github/, .gitignore and this CLAUDE.md.
- Frontend session (VS Code): works only in frontend/ (see frontend/CLAUDE.md).
- Commit only your own folder: git add backend/ or git add frontend/.
  Run git pull --rebase before git push.

## Business constraints
- GDPR: employee data only, no health data. Absences stored as "abwesend", never with a reason.
- ArbZG: 11 h rest and 10 h per day are hard rules.
- Qualifications: PDL, stellv. PDL, WBL, Pflegefachkraft = Fachkraft; Pflegehilfskraft = Helfer.
  A Fachkraft may fill a Helfer slot, not the reverse.
- Shift hours come from the MediFox legend and are never recalculated.

## Never invent business data
- Never invent real-world data (shift codes, times, hours, staffing numbers, rules,
  qualifications). Use only what is in docs/ or what I tell you.
- If something is missing or unclear, ask me or mark it "to be set by PDL". Do not guess.
- Shift codes come from docs/shift-codes.csv (checked against docs/samples/legend-*.jpg).
  Hours are taken as written, never recalculated.
