# Dienstplan-Assistent: Project Context

## Decisions
- Only the user decides business rules, defaults and numbers. If a choice is open, ask. Do not pick a "coordinator choice" silently.
- If a choice is unavoidable to continue, pick the simplest one, mark it "TO CONFIRM" in docs/decisions.md and tell me in your answer.
- Never change an existing decision without asking.
## What this is
A web app for care homes (Pflegeheime) that helps the PDL (care manager) plan shifts:
1. Ersatz finden (MVP): when someone calls in sick, find and rank replacements with reasons.
2. Rule check: validate any plan against hard/soft rules (rest time, Fachkraft minimum, etc.).
3. Plan view, three ranked monthly plans (Timefold Solver), Excel/PDF export.
Input is the plan file: Excel (standard or any other layout, Apache POI), PDF or photo(s) of a plan (read by AI, the PDL confirms). Nothing medical is stored.
Full spec: docs/project-plan.pdf

## Read first (by kind of task)
- Backend code, endpoints, migrations, modules, CI, Docker, production: docs/backend-state.md (the module's part).
- How a rule, staffing, hours, import question or the planner must behave: docs/business-rules.md.
- Why something is as it is, or before changing behaviour: docs/decisions.md (dated, latest wins).
- Frontend work: frontend/CLAUDE.md. Tables: backend/src/main/resources/db/migration/ (V1 ...).
- Installation and operation: docs/installation.md. A page the PDL uses changed: update docs/anleitung-pdl.md.
- Privacy: docs/datenschutz/ (toms.md, loeschkonzept.md).

## Decisions already made (do not re-debate)
- Backend: Java 21, Spring Boot 4.2 (Boot 3 no longer offered by Initializr), Maven, modular monolith with Spring Modulith.
  Modules: importer, rules, replacement, planner, export, audit, shiftcodes.
  The `rules` module must have NO database or web code (pure, unit-testable).
- API: REST + JSON, documented with springdoc-openapi. No SOAP, no gRPC, no microservices.
- DB: PostgreSQL 16, Flyway migrations (never edit a released script),
  home_id on every table except home, plus row-level security (multi-tenant).
- Auth: Keycloak. Roles: PDL, WBL, MITARBEITER, ADMIN. Backend validates JWT tokens.
- Frontend: Angular PWA (frontend/).
- Packaging: Docker + Docker Compose. Must also run unchanged on a home's own server.
- CI/CD: GitHub Actions. The repo is PUBLIC (decision 2026-12-20): never commit secrets, real names or real plans.
- Dev data: fake data only (generator with 30 invented workers). Never real names.
- Rules are data, not code: fixed catalogue of rule types; PDL sets numbers, hard/soft, weights.

## How to run
- Dev services: docker compose up -d (Postgres + Keycloak; ports, dev logins and test users: docs/backend-state.md).
- Backend: cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev (needs application-dev.yml, see
  application-dev.yml.example). Tests: ./mvnw verify (Testcontainers, needs Docker).
- Frontend: cd frontend && npm start (localhost:4200). Tests: npx ng test --watch=false. Build: npx ng build.
- Fake data: cd backend && ./mvnw test-compile exec:java -> target/fake-data/.

## Current step
- Done: M0-M6, M7 export + TOMs + deletion concept + sub-processor list (privacy notice, AVV, record of processing, data-leak plan missing). Next milestone: M8 pilot.
- Done 2026-12-13: plan suggestions as a background job with progress.
- Done 2026-12-13: AI photo/PDF import (one import button; several photos/pages = one plan; camera; read once, readingId).
- Done 2026-12-14: the import reads with Google Gemini (GEMINI_API_KEY, free tier, test data only).
- Tried with the real key 2026-12-17 (fake PDF docs/Dienstplan_Beispiel_Altenheim_24_MA.pdf): 24 people read, 5 legend codes
  suggested, approve/reject + re-run from readingId OK. Free tier often answers 503 (2 of 3 tries).
- Done 2026-12-17: learn unknown shift codes from the legend (backend + frontend import page).
- Done 2026-12-20: photo/PDF import reads with the agents (legend + people, grid, checker, one re-read); AI_READER=plan = old one-call reader. Next: setup screen, daily AI limit, retry from saved state.
- Input: Excel (any layout), PDF or photo of a plan. One import button, the backend picks the reader by file type. AI only suggests, the PDL confirms. Nothing medical is stored. 

## Milestone roadmap
M0 Setup, M1 Data model + RLS + shift codes, M2 Rule check (unit tests per rule),
M3 Excel import, M4 Ersatz finden (demo), M5 Plan view, M6 Three suggestions (Timefold),
M7 Export + docs, M8 Pilot.

## How I want you to work
- One small step at a time. Each step ends with something that runs and is verified.
- First tell me the plan in a few lines, then do it.
- Explain briefly what each command or file does (I am learning). Keep it concise.
- Unit tests for every rule before it is used anywhere.
- Never commit secrets. Dev passwords (docs/backend-state.md) are dev-only. Use application-dev.yml or env vars.
- Ask before big structural changes. Commit in small steps with clear messages.
- I am on Linux (user msoulmi), IntelliJ IDEA.

## Folder ownership (two Claude sessions run in parallel)
- Backend session (IntelliJ): works only in backend/, plus the shared files
  docker-compose.yml, docker-compose.prod.yml, .env.example, deploy/, docs/installation.md, keycloak/, .github/,
  .gitignore and this CLAUDE.md (with docs/backend-state.md, docs/business-rules.md, docs/decisions.md).
- Frontend session (VS Code): works only in frontend/ (see frontend/CLAUDE.md).
- Commit only your own folder: git add backend/ or git add frontend/.
  Run git pull --rebase before git push.

## Never invent business data
- Never invent real-world data (shift codes, times, hours, staffing numbers, rules,
  qualifications). Use only what is in docs/ or what I tell you.
- If something is missing or unclear, ask me or mark it "to be set by PDL". Do not guess.
- Shift codes come from docs/shift-codes.csv (checked against docs/samples/legend-*.jpg).
  Hours are taken as written, never recalculated.
- docs/shift-codes.csv and docs/*.xlsx stay out of git; tests that need them skip when they are missing.
