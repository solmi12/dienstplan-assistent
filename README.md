# Dienstplan-Assistent

A web app that helps care homes (*Pflegeheime*) plan staff shifts. It is built for the **PDL**
(*Pflegedienstleitung*, the care manager), who today plans the month by hand in Excel.

> The user interface and the user guides are in German. Only invented test data is used in this repository;
> no real names and no medical data.

## What it does

| Feature | What the PDL gets |
|---|---|
| **Ersatz finden** (find a replacement) | Someone calls in sick: the app lists who can take over on each day, ranked, with the reasons (✓ fits, – drawback, ? please check). |
| **Rule check** | Checks any plan against the home's rules (rest time between shifts, minimum number of *Fachkräfte*, weekends, max hours per day, …) and explains every violation. |
| **Plan suggestions** | Fills a month around the fixed entries (holidays, wishes) and offers up to three ranked plans (Timefold Solver), as a background job with progress. |
| **Import** | Reads existing plans: Excel in any layout (Apache POI), or **photos and PDFs** of a plan read by AI (Google Gemini). |
| **Export** | Plan or suggestion as Excel or PDF, for the whole home or one station. |

Rules are data, not code: there is a fixed catalogue of rule types, and the PDL sets the numbers, whether a rule
is hard or soft, and its weight.

### AI import (photo / PDF)

- One import button: the backend picks the reader by file type (Excel → POI, image/PDF → Gemini).
- Several photos or pages form **one** plan; on a phone the camera can be used directly.
- Gemini answers in a fixed JSON schema, which becomes the same import preview as an Excel file.
- **The AI only suggests:** cells it is unsure about become warnings, and the PDL checks and confirms every import.
- Privacy: requests are sent with `store: false`, the result stays in memory only (max. 2 hours) and the pictures
  are not saved. Without `GEMINI_API_KEY` the AI import is simply switched off and Excel still works.

## Tech stack

| Part | Technology |
|---|---|
| Backend | Java 21, Spring Boot 4.2, Maven, Spring Modulith (modular monolith), REST + JSON, springdoc-openapi |
| Planning | Timefold Solver |
| Database | PostgreSQL 16, Flyway migrations, `home_id` on every table + row-level security (multi-tenant) |
| Login | Keycloak (roles PDL, WBL, MITARBEITER, ADMIN), backend validates JWT tokens; PDL uses 2-factor login |
| Frontend | Angular PWA |
| AI | Google Gemini (Interactions API) for reading photos and PDFs |
| Packaging | Docker + Docker Compose, Caddy for HTTPS; also runs on a home's own server |
| CI | GitHub Actions (backend, frontend, security) + Dependabot |

## Project layout

```
backend/     Spring Boot app (modules: importer, rules, replacement, planner, export, audit, shiftcodes, …)
frontend/    Angular PWA
keycloak/    Dev realm (roles, clients, test users)
deploy/      Production: Caddyfile, backup and restore scripts, database init
docs/        Business rules, decisions, user guide, installation, privacy documents
docker-compose.yml        Dev services (PostgreSQL + Keycloak)
docker-compose.prod.yml   Full production setup
```

The `rules` module has no database or web code: it is plain Java and every rule has its own unit tests.

## Run it locally (development)

You need Docker, Java 21 and Node.js.

```sh
# 1. Start PostgreSQL (port 5432) and Keycloak (port 8081)
docker compose up -d

# 2. Backend (http://localhost:8080)
cd backend
cp src/main/resources/application-dev.yml.example src/main/resources/application-dev.yml   # then fill in local values
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# 3. Frontend (http://localhost:4200), in a second terminal
cd frontend
npm install
npm start
```

Dev test users (password `test123`, dev only): `pdl.test`, `wbl.test`, `mitarbeiter.test`, `admin.test`.

Optional, for the photo/PDF import: set `GEMINI_API_KEY` (free key from aistudio.google.com). On the free tier
Google may use the data, so use **test data only**.

### Fake data

```sh
cd backend && ./mvnw test-compile exec:java    # writes plans with 30 invented workers to target/fake-data/
```

## Tests

```sh
cd backend  && ./mvnw verify                    # all backend tests (Testcontainers, needs Docker)
cd frontend && npx ng test --watch=false        # frontend tests
cd frontend && npx ng build                     # production build
```

## Production

One server with Linux and Docker is enough:

```sh
cp .env.example .env        # set addresses, passwords, HTTPS mode, optional GEMINI_API_KEY
docker compose -f docker-compose.prod.yml up -d --build
```

Full steps (HTTPS options, first home, backups, updates): [docs/installation.md](docs/installation.md).

## Documentation

| Document | Content |
|---|---|
| [docs/anleitung-pdl.md](docs/anleitung-pdl.md) | User guide for the PDL (German) |
| [docs/installation.md](docs/installation.md) | Installation and operation (German) |
| [docs/business-rules.md](docs/business-rules.md) | How rules, staffing, hours, import and planner behave |
| [docs/decisions.md](docs/decisions.md) | Dated decisions and why things are as they are |
| [docs/backend-state.md](docs/backend-state.md) | What is built in the backend: endpoints, migrations, modules |
| [docs/datenschutz/](docs/datenschutz/) | Privacy: TOMs, deletion concept, sub-processors (German) |

## Status

Milestones M0–M6 are done (data model, rule check, Excel import, replacement search, plan view, three
suggestions). M7 (export and documentation) is done except the privacy notice, the data processing agreement
(AVV), the record of processing and the data-leak plan. The AI import has been tested with test data only, not
yet with a real Gemini key. Next: **M8 pilot** in a care home.
