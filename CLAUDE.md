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

## Current state (M0, M1, M2 done; M3 Excel import in progress)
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
    V3 home_of_user(), V4 shift_code for the real legend (code 20 chars, second time range for split
    shifts, active flag, allowed_qualifications / building / break may be "not set"),
    V5 employee title (free) + staff_group, contract free name + hours + period (WOCHE/JAHR),
    V6 preference.confirmed + "kann nur" format (value 'FRUEH,SPAET', one ONLY per person),
    V7 shift_code.blocks_day ("Ganzer Tag – kein Dienst daneben"),
    V8 requirement per station and shift: min_fachkraft, min_helfer, ideal_fachkraft, ideal_helfer (no weekday),
    V9 building.active (stations are deactivated, never deleted),
    V10 template_rule (rules the PDL adds from templates; versions by series_id + valid_from, RLS).
    V13 Wunschfrei: WF (MARKER) is locked + blocks_day (user decision 2026-11-27); existing WF rows: locked
    always, blocks_day only where the PDL never saved the code (no audit entry). New WF codes (API, import
    dialog, dev legend) default to locked + blocksDay yes.
    Dev profile also runs db/devdata: R__dev_home.sql (dev home, fixed IDs a0000000-..., b0000000-...)
    and R__dev_legend (Java, loads docs/shift-codes.csv, only confirmed rows = no "?" in any field;
    removed codes are retired; re-runs when the CSV changes). Dev ignores missing dev seeds ("*:missing").
  - Modules: auth (JWT, roles, CORS, GET /api/me incl. home), tenant (TenantFilter -> TenantContext ->
    app.home_id on every connection), shiftcodes (GET /api/shift-codes?date=),
    employees (/api/employees: list for PDL+WBL; create, edit, new contract from a date, deactivate/activate
    for PDL only; plain SQL; missingSetup GROUP/CONTRACT; no hard delete; homeBuildingId + otherBuildingIds
    = "also works in" stations, table employee_building, null on edit = keep).
  - web (ApiErrorHandler): every 400 has a readable German "detail" plus "errors": [{field, message}]
    (field = JSON path, e.g. contract.hours) so forms can show each message next to its input.
    Checks only a service can do: throw web.FieldProblemException (inRow for list rows: detail "Zeile 1: ...",
    path only in errors[].field). Never put a technical path into a German text.
  - spring-modulith-starter-jpa (event_publication table) not added yet.
  - rules module (pure Java): plan model, RuleChecker; REST_TIME (between working days; split shifts and
    several entries per day are one block), MAX_HOURS_PER_DAY, MIN_STAFF, MIN_FACHKRAFT, ALLOWED_GROUP,
    GROUP_MISSING, CAN_ONLY, FIXED_ENTRY, ALLOWED_BUILDING, WEEKENDS. Working time = code with paid hours. Violations may carry a hint (question
    for the PDL). RuleSettings.inactiveRules = rules the PDL turned off.
  - buildings = stations (/api/buildings: list for PDL+WBL with staffingMissing, ?includeInactive; create,
    rename, deactivate/activate for PDL; unique code per home; last active station and home station of
    active employees cannot be deactivated; audit log). rulecheck (POST /api/rule-check, PDL+WBL): loads employees,
    codes, rule table (row valid on plan start) and requirement table.
    GET /api/rule-settings?date= (PDL+WBL), PUT /api/rule-settings/{type} (PDL, audit log): fixed catalogue
    RuleType with defaults (no row = default: on, hard, 11 h / 10 h, Azubi switch on). PDL sets on/off,
    hard/soft + weight 1-5, hours, validFrom (previous setting ends the day before; earlier = 409).
    GET /api/staffing-requirements?date= (PDL+WBL) -> {validFrom, validTo, requirements[]}; PUT (PDL)
    {validFrom, requirements}: the whole list from validFrom on, the open list ends the day before, same date
    replaces, earlier than the latest change = 409, [] = no staffing from then on; audit log. Lines per station
    (buildingId, null = all) and shift FRUEH/SPAET/NACHT/GETEILT: minFachkraft, minHelfer, idealFachkraft,
    idealHelfer (optional, not below min). No default numbers. Rules MIN_FACHKRAFT, MIN_STAFF (Helfer places)
    hard, IDEAL_STAFF soft (weight to be set by PDL). V14 requirement.valid_from/valid_to (existing rows from
    2000-01-01 = unchanged behaviour). Rule check uses the list valid on the plan start; station staffingMissing
    = no line valid today or later. Frontend staffing page: view any day, save from "Gültig ab".
    Suggestions from imports (read-only; the PDL confirms via the normal PUTs): GET
    /api/staffing-requirements/suggestion -> {months, requirements[]} for the whole home (buildingId null), per
    shift min = lowest, better = highest count seen over every day of all imported months (latest CHOSEN schedule
    per month), counted like the staffing rules (rules.StaffCount, shared with StaffingRule).
    GET /api/rule-settings/PREFERENCE_LEARNING/suggestion -> {months, minShifts} = average care shifts per person
    and imported month (only person-months with care shifts), rounded down.
    M2 hard rules all done. Later: "locked cell was changed" needs stored plans (M5/M6).
  - WEEKENDS (rules.WeekendsRule, user decision 2026-11-27): per care worker (FACHKRAFT/HELFER/AZUBI) and month at
    least minFreeWeekends free and minWorkedWeekends worked weekends, default 1/1, HARD, params JSON in rule.params
    (no migration); free + worked <= 4. Coordinator choices (recommended, chosen by coordinator 2026-11-27, user may
    change): weekend = Sa + following Su, month of its Saturday; worked = working-time entry on Sa or Su, counted on
    the day it starts; free = none on both days (Urlaub counts as free); min worked not reported without a care shift
    in the month or when blocked (blocksDay) on every weekend day; a month is checked only if the plan has all its
    Saturdays; a Sunday after the plan end counts as not worked; free + worked <= 4.
    PREFERENCE_LEARNING default onlyPercent 80.
  - Rule templates: GET /api/rule-templates (6 templates, suggestions only from the project plan),
    GET /api/template-rules?date=, POST, PUT /{id} (new version from validFrom), POST /{id}/end {lastDay};
    PDL changes, WBL reads, audit log. Loaded into the rule check (valid on plan start).
  - FakePlanRuleCheckTest: fake months through the real RuleChecker (ToRules maps them): clean months give
    nothing, "mit Fehlern" months give exactly the 4 injected errors.
  - importer (M3, in progress): MediFoxPlanReader reads the Excel into ImportedMonth (pure, layout in one
    class, columns found by header text). Layout = docs/test-dienstplan-2026-12.xlsx, a TEST ASSUMPTION built
    like the MediFox print (3 rows per person: code / station AB-NB or mark FW / contract), not a real export.
    docs/*.xlsx is git-ignored (sheet "Dienstliste" = private legend extract); tests skip if it is missing.
    POST /api/imports/preview (PDL, multipart field "file", optional ?month=2026-12 when the file names none):
    parsed month + people (match KNOWN/SIMILAR/NEW via NameMatcher: umlauts, swapped names, typos are only
    SIMILAR, never matched silently) + questions for the PDL (MONTH_MISSING, MONTH_EXISTS, NEW_PERSON,
    SIMILAR_PERSON, INACTIVE_PERSON, CONTRACT_MISSING, CONTRACT_CHANGED, UNKNOWN_CODE, UNKNOWN_MARK,
    INACTIVE_STATION) + reader problems + canImport. Saves nothing, no rule check (user decision 2026-11-26:
    upload -> preview with questions -> import, then rule check). Upload limit 10 MB.
    POST /api/imports (PDL; parts file, month?, answers JSON = ImportAnswers, one per question id):
    reads the file again, checks all answers first (400 FieldProblemsException, field = question id or
    "person:14.group"), answer to a question that no longer exists = 409 (reload preview). Saves in one
    transaction through the modules' public services (StationService, ShiftCodeService, EmployeeService;
    their refusals are shown at the question), then schedule (status CHOSEN), assignments (source IMPORT,
    station = first mark that is an active station, locked from the code), month_balance (Soll/Ist/Saldo as
    read), audit IMPORT, then RuleCheckService on the month. MATCH with activate=false = person skipped.
    Marks (V23, user OK 2026-12-11; was a known gap): assignment.mark; a day has at most one main entry (partial
    unique index WHERE NOT mark) plus marks (each code once per day). Import: marks that are legend codes (not stations,
    e.g. PA under F6) are saved as marks (no station, locked from the code, source IMPORT; kept-app days skip them);
    a cell with only such a mark = the first one is the day's entry (coordinator choice). Plan: Entry.mark, main entry
    listed first; PUT entries sets the main entry (a mark with the same code is dropped), clearing a day removes its
    marks (coordinator choice). Export joins "F6/PA". Rule check, planner, Ersatz finden see marks as entries (no
    paid hours in the legend; WF next to a shift = FIXED_ENTRY violation as intended).
    Frontend (2026-12-11): ScheduleEntry.mark (was the announced fromMark), shown small next to the day's code. V11 month_balance.saldo_vm: Saldo VM stored as read.
    After each import: "kann nur"/"lieber" learned for every employee from all imported months
    (importer.PreferenceLearner, pure; kinds with equal counts are taken together, a tie is never split),
    applied via employees.ShiftPreferenceService.applyLearned; response field preferenceSuggestions.
    Later: legend sheet of the file.
    Import of any layout: step A = reading split into SheetGrid / Layout + LayoutDetector (MediFox) / GridReader.
    Step B (backend done 2026-12-03): optional multipart part "layout" (LayoutDto, Excel terms: rows 1-based,
    columns "C"; sheet, dayHeaderRow, firstDayColumn, weekdayRow?, nameColumn, firstPersonRow, lastPersonRow?
    (rows between that are no person are skipped), rowsPerPerson? 1-10 (null = MediFox blocks), title/contract/
    soll/saldoVm/ist/saldo {column, row 1 = name row; contract row null = any row that looks like one}) on
    preview and import; incomplete = 400 field "layout.x". Preview returns layout (used/found, null if none) and
    sheet {name, sheetNames, rowCount, rows (first 200 rows x 60 columns as text)}; question LAYOUT_MISSING (id
    "layout") when the file is an Excel but reading failed; import without it = 400 field "layout". Days in the
    header may be "1", "1." or a date.
    Step C (backend done 2026-12-03): V18 import_layout (name, layout jsonb = normalized LayoutDto, last_used_at,
    unique per home+layout, RLS). A successful import with part "layout" saves it (default name "Aufbau aus
    <file>", else "Aufbau vom dd.MM.yyyy"; same layout = only last_used_at; audit CREATE import_layout). Preview
    without layout: MediFox detection first; if it fails (not for month missing: month is asked first), saved
    layouts are tried most recently used first, the first reading the file without errors and with people wins
    (saved sheet name missing in the file = the default sheet). Preview field savedLayout {id, name}; import
    result field layout {id, name, created} (null = app read it itself). Managing (rename/delete) later.
    Step D (backend done 2026-12-03): unreadable cell = FREI by default + question. SheetGrid reads the solid fill
    ("RRGGBB", white = none). A day cell without text keeps its colour (Day/DayDto.colour) unless it is decoration:
    same as the person's name cell, the day header/weekday cell, or >half of the people that day (only with >= 3
    people). Question UNKNOWN_COLOUR per colour (id "colour:FFC000", code = colour, cells): SKIP (frei, dialog
    default) or USE_CODE {code}. UNKNOWN_CODE gets USE_CODE too ("Urlaub" -> UR); DEFINE/SKIP stay. USE_CODE =
    a code usable in the month, else 400 field "<id>.code". Import: a colour cell given a code is skipped on days
    outside Aktiv ab/bis and never overrides a MANUAL app entry (kept, no conflict question); skipped cells list
    code "#RRGGBB". Coordinator choices (user may change): one question per colour, decoration rules above.
    Step E (done 2026-12-04): frontend "Aufbau der Datei" dialog on the import page: sheet grid (Excel row numbers/
    column letters), click steps (Tag 1, Name der ersten / zweiten Person = rows per person, Wochentag, values) or
    typed fields, "Mit diesem Aufbau lesen" (preview with part layout, sent again with the import), "Aufbau
    anpassen" for a layout the app found, saved layout named in summary and result; UNKNOWN_COLOUR card (swatch,
    "Frei lassen" preselected, "Als Code eintragen"), UNKNOWN_CODE gets "Vorhandenen Code verwenden" and also starts
    on "Frei lassen"; colour-only cells tinted in the plan table; multi-file queue keeps files that need a layout.
    Backend: preview ?sheet=Name (only without layout) shows another sheet's rows; unknown = 400 field "sheet".
    Real-looking files (2026-12-04, importer.RealLookingFilesTest, coordinator choices, user may change):
    formula cells read as their cached value (Soll, codes); month also from the sheet name, else from the dates of
    the day header (all in one month); a line without entries between people ("Wohnbereich B", a person with an
    empty month) is skipped with WARNING "Zeile N „X“ übersprungen: keine Dienste eingetragen" when people follow
    (no longer ends the list silently; signature line after the last person still ends it); automatic blocks
    (rowsPerPerson empty) with a name-like text under a name that is not the title = ERROR at that cell (asks
    "Zeilen pro Person" instead of merging two people); .xls (Excel 97-2003) accepted by backend and frontend.
    Two rows per person, merged name cells, long/short weekday names already worked.
    Saved layouts (2026-12-04): GET /api/import-layouts (PDL; most recently used first; valid=false = no longer
    complete, never tried), PUT /{id} {name} (rename, 400 field name, audit UPDATE), DELETE /{id} (204, audit DELETE;
    the next file of that kind is asked again); other home = 404 (RLS). Frontend: "Gespeicherte Aufbauten" on the
    upload screen (rename inline, delete asks once more in the row).
    First and last name in two columns (backend done 2026-12-09): optional layout field firstNameColumn ("C";
    nameColumn = last name), read as "Nachname, Vorname" like MediFox (only one filled = that one); 400 field
    layout.firstNameColumn when not a column or same as name/Tag 1; left out of the saved JSON when null (old saved
    layouts unchanged). Frontend (done 2026-12-10): optional field "Spalte mit den Vornamen" + click step "Vorname der
    ersten Person" (never jumped to by itself), checked like the backend, left out of the sent layout when empty.
  - replacement (M4): POST /api/replacements {absentEmployeeId, dates} (PDL) -> per day the absent person's shift
    (or note), ranked candidates (rank, penalty, newSaldo, fillsStaffing, lastResort, reasons OK/MINUS/ASK) and
    excluded people with reasons. Pure ReplacementFinder runs the real RuleChecker on the saved month (latest
    CHOSEN schedule, rules valid on the 1st): absent person's entries on those days removed (no absence code),
    each active employee tried on the same code and station, only violations the change adds count. Hard =
    excluded, except confirmed kann nur alone = lastResort (last), unconfirmed kann nur and Gruppe fehlt = ASK.
    Order (user OK 2026-11-28): lastResort, fillsStaffing, penalty (soft × PDL weight, missing weight = ASK),
    |Saldo as read + shift hours| (no balance = ASK, last), name. fillsStaffing = no new staffing gap (true when
    the absence opened none). Lieber = reason only. Days tried one by one; weekday shift ignores new WEEKENDS
    violations. Coordinator/backend choices, user may change. Frontend: results with emergency box, "Nicht möglich".
  - Without docs/shift-codes.csv (git-ignored; CI, clean checkout) R__dev_legend loads nothing and logs a warning
    (re-runs when the CSV appears); the real-legend tests skip.
  - Plan editing (M5 step 2, PDL): POST /api/schedules {month} opens a month without plan (status PLANNING, V15; V16: at most one CHOSEN/PLANNING plan per home+month, unique index, the loser of a race gets 409;
    any month; 409 if it has a plan). PUT /api/schedules/{month}/entries {employeeId, dates, shiftCodeId|null,
    buildingId?} sets or clears one code per day (source MANUAL, locked from the code, each day the version of
    that code valid that day, care codes default to the home station), returns the person's row; audit entity
    assignment. No rule check blocks saving. The month's plan = latest CHOSEN or PLANNING schedule. Import into a
    month with app entries merges: ENTRY_CONFLICT per file cell that differs from a MANUAL entry of that employee
    and day (KEEP_APP recommended / TAKE_FILE; SIMILAR: per candidate, only the matched one needs an answer); the
    import goes into the month's plan (becomes CHOSEN); Ersetzen removes only imported entries; result
    keptAppEntries. PLANNING months list every active employee.
  - Aktiv ab/bis (user 2026-11-30, V17): employee.active_from (NOT NULL) / active_until (null = open); active flag
    dropped, 'active' in responses = active today. V17: active_from = first contract, else CREATE audit date, else
    2000-01-01, moved back to the earliest entry; formerly inactive: active_until = day before last DEACTIVATE (else
    yesterday), moved forward to the last entry before today. GET /api/employees lists people not yet left (future
    starters included), ?includeInactive all, ?month=YYYY-MM everyone active on a day of the month. POST requires
    activeFrom; PUT /{id}/active-dates {activeFrom, activeUntil} (PDL, audit); deactivate = activeUntil today (user
    2026-11-30: still active today, gone tomorrow), activate = clear activeUntil. Plan: PLANNING month lists everyone
    active on a day of it, PersonPlan.activeFrom/activeUntil; a code on a day outside = 400 at dates[i], clearing
    allowed. Rule ACTIVE_DATES (HARD, working time outside the dates; last in RuleType). Ersatz finden skips people
    not active that day. Import: OUTSIDE_DATES (EXTEND_DATES / SKIP_SHIFTS, no recommendation; per candidate for
    SIMILAR) replaces INACTIVE_PERSON and MATCH.activate (ignored); new people from the file are active from the 1st
    of the month. Frontend: form "Aktiv ab/bis", grid greys out days outside (not selectable), import card.
  - planner (M6 step 1): Timefold Solver 2.8.0 core (no starter; Boot 4.2), time limit dienstplan.planner.time-limit
    (PLANNER_TIME_LIMIT, default 30s). POST /api/schedules/{month}/generate (PDL): slots = MIN staffing places not
    covered by the plan's entries (all existing entries are fixed), value range pre-filtered (active that day, no
    entry that day, group/code/station allowed), score = real RuleChecker per person (cached) + open slots; ASK (unconfirmed
    kann nur, Gruppe fehlt) = medium level above all soft rules, response score {hard, ask, soft}. Code per place = most used per shift kind + group in imported months (planner.SlotCodes, easy to
    swap). Saved as schedule SUGGESTION (variant 1, source SOLVER; plan unchanged; re-run replaces), audit GENERATE;
    response {suggestionId, score, generated[], openSlots[], ruleCheck}. Frontend: "Plan vorschlagen", suggestion
    tinted on top of the plan, open places, Verwerfen ("Übernehmen" = step 2).
    Übernehmen (backend done 2026-12-09): POST /api/schedules/{month}/suggestion/accept (PDL) -> {month, accepted}:
    the suggestion's SOLVER entries go into the month's plan (not locked, source SOLVER), the suggestion is deleted,
    audit ACCEPT. Never overwrites: a person with an entry on a day the suggestion fills, or not active that day =
    409 "Der Plan wurde nach dem Vorschlag geändert – bitte „Plan vorschlagen“ neu starten" (nothing changed).
    No plan or no suggestion = 404.
    3 variants (backend done 2026-12-09): generate runs the solver 3 times (each 1/3 of the time limit); later runs
    get the earlier runs' person+day pairs as "avoid" (+1 soft each, real soft penalty × (places+1) so a repeat never
    beats a real rule); a run equal to an earlier one is dropped; sorted hard, ask, soft, open; saved as SUGGESTION
    variant 1-3 (1 = best). Response: top-level fields = variant 1 (unchanged), plus variants[] {variant,
    suggestionId, score, generated, openSlots, ruleCheck}. Accept takes ?variant=1-3 (default 1, else 400 field
    variant), response {month, variant, accepted}, deletes all the month's suggestions. Frontend (done 2026-12-10):
    variant tabs "Vorschlag 1-3", "Übernehmen" for the variant shown (then plan reloaded, toast "Vorschlag N
    übernommen: X Schichten eingetragen"; 409 text shown in the suggestion box, suggestion kept).
  - export (M7, backend done 2026-12-09): GET /api/schedules/{month}/export?format=xlsx|pdf&variant= (PDL + WBL) ->
    file built in memory, Content-Disposition attachment "Dienstplan-2027-03[-Vorschlag-N].xlsx|pdf", Cache-Control
    no-store, never stored; audit EXPORT. No variant = the month's plan (ScheduleService.month), variant 1-3 = that
    suggestion (ScheduleService.suggestion; 404 "Für März 2027 gibt es keinen Vorschlag N"). Bad format/variant =
    400 field format/variant. Layout = Dienstplan page: title, home + "erstellt am" (Europe/Berlin), name, group
    ("Gruppe fehlt"), station, day numbers + weekdays (weekends shaded), days outside Aktiv ab/bis grey, Soll / Saldo
    VM / Ist / Saldo; legend of the codes used (label, times, paid hours as in the legend). Excel: sheets Dienstplan +
    Legende, frozen panes, A4 landscape fit to width. PDF (OpenPDF 2.2.2): A4 landscape, header repeats per page,
    legend kept together. Suggestion: Ist = hours of its entries, Saldo = Saldo VM + Ist - Soll (coordinator choice;
    the stored balance belongs to the plan). Pure PlanSheet / ExcelWriter / PdfWriter. Frontend (done 2026-12-10):
    "Excel" / "PDF" buttons for the plan (month with a plan on the server) and for the variant shown; file name built
    in the frontend like the backend's (Content-Disposition is not exposed by CORS); error detail read from the Blob.
    Verified live: 3 variants, xlsx/pdf for plan and variants, accept ?variant=2.
    Per station (2026-12-12, project plan "separately for Altbau and Neubau", COORDINATOR CHOICE, user may change):
    optional ?station=<buildingId> (also inactive; unknown/other home = 400 field station "Diese Station gibt es nicht"):
    only people with that home station or at least one entry on it (whole row shown, same as the plan page filter),
    title "… – Station Altbau (AB)", file "Dienstplan-2027-03-AB[-Vorschlag-N]", audit after.station. Frontend: the
    station chip picked on the plan page is exported, buttons read "Excel AB" / "PDF AB".
  - planner "better" staffing (done 2026-12-09): with IDEAL_STAFF on, extra "better" places on top of the minimum
    (gap counted as if the minimum places were filled; no code known = no place); an empty one costs the IDEAL_STAFF
    weight (null = 1) on the soft level, hard if the PDL made the rule hard; never listed in openSlots; the final rule
    check reports IDEAL_STAFF as usual.
  - balance (backend done 2026-12-10): Soll formula learned from imports. V19 soll_formula (per home + period
    WOCHE/JAHR, versioned valid_from/valid_to, RLS). Pure SollFormula catalogue (WEEKDAYS Mo-Fr ÷5, MON_TO_SAT,
    CALENDAR_DAYS, AVERAGE_WEEKS ×13÷3, FOUR_WEEKS; YEAR_TWELFTH, YEAR_CALENDAR_DAYS, YEAR_WEEKDAYS, YEAR_FOUR_WEEKS;
    rounded to 2 decimals, no public holidays) + SollLearner (match = within 0,01; person-months with one contract
    of the period the whole month; most matches recommended, none = null; mismatches listed, max 20).
    GET /api/soll-formula?date= (PDL+WBL) {week, year} confirmed; GET /suggestion {months, week, year: observations,
    recommended, candidates[], mismatches[]}; PUT /{period} {formula, validFrom} (PDL; 400 field formula/validFrom/
    period; earlier than latest = 409; same date replaces; audit soll_formula). MonthBalanceService: person-months
    without stored balance get Soll = confirmed formula × contract valid on the 1st (else latest in the month),
    Saldo VM = Saldo of the month before (stored, or calculated from its plan, up to 36 months back); unknown = null,
    never guessed. GET /api/schedules/{month} shows such balances with balance.calculated=true.
    Rule HOURS_NEAR_SOLL (last in RuleType, SOFT, hours = allowed deviation of the new Saldo from 0, NO default =
    nothing checked until the PDL sets it): only for a whole-month check and people with Soll + Saldo VM known.
    Planner: counts each started hour outside the band × weight (so every shift towards Soll pays off); it only
    fills minimum / "better" places, it never adds extra shifts just to reach Soll.
    GET /api/rule-settings entries have hasHours (number field, also without default: HOURS_NEAR_SOLL) and softOnly
    (LIKES, HOME_STATION); frontend settings form uses them (hours "nicht festgelegt", no "Hart" for soft-only; done
    2026-12-10). Frontend (done 2026-12-10): tab "Soll-Stunden" (/regeln/soll): per period the confirmed formula,
    every formula with "passt bei X von Y", "Empfohlen", misses table; PDL picks + "Gültig ab" (default: oldest
    imported month without a confirmed one, else 1st of next month) -> PUT; WBL reads. Plan grid: balance columns
    also in a PLANNING month when someone has a balance (coordinator choice, user may change); calculated values in
    italics, title "berechnet", legend "Soll / Saldo berechnet".
  - planner "lieber" (backend done 2026-12-10): rule type LIKES (last in RuleType, always SOFT: HARD = 400 "„Lieber“
    ist immer weich", weight by the PDL, none = 1, off = ignored). Only CONFIRMED LIKES rows count
    (RuleCheckService.confirmedLikes; coordinator choice, user may change). Each generated place whose shift kind is
    not in the person's "lieber" costs the weight on the soft level (fixed entries never count); the rule check
    never reports it. Response: generated[].againstLikes (hint for the PDL); score.soft includes it. Hard rules
    win (e.g. WEEKENDS: a free weekend forces places to people who prefer another shift).
    Home station (done 2026-12-10): rule type HOME_STATION (after LIKES, always SOFT, PDL weight, none = 1, on by
    default). A generated place on a station line, given to someone whose home station is another one, costs the
    weight; whole-home places and people without home station never cost. generated[].otherStation. Both wishes are
    PlanGenerator.Wishes (RuleType.plannerOnly(): HARD = 400 "Diese Regel ist immer weich ...").
  - Counter row (M5, backend 2026-12-11): POST /api/rule-check/staffing-count (PDL+WBL, same body as /api/rule-check)
    -> {lines[] {buildingId, stationCode (null = whole home), shift, min/ideal numbers}, days[] {date, counts[i] for
    lines[i] {fachkraft, helfer, status OK|BELOW_IDEAL|BELOW_MIN}}}; staffing lines valid on "from", whole home first.
    Counted with rules.StaffCount + rules.StaffingLevel (pure, same formula as StaffingRule). No lines = no staffing set.
    Frontend (done 2026-12-11): footer rows under the plan grid ("Früh AB" / "Nacht alle", "1+2" per day, red = below
    min, amber = below "better", title = numbers), for what the grid shows (plan + shown suggestion), station filter
    keeps that station + whole-home lines; plan/staffing-count.ts, plan/month-grid-counter.scss.
  - Frontend Dienstplan page (M5 step 1, read-only): month picker, grid with group, station, Soll/Saldo VM/Ist/
    Saldo, locked cells marked; "Regeln prüfen" marks violations (hard red, soft amber).
    Live check (2026-12-12, project plan M5 "quick change with live checks"): while a check result (or check error) is
    shown, saving entries or a home station runs the check again at once; no check shown = none started.
  - schedules (M4 step 1, read-only): GET /api/schedules (imported months, newest first) and
    GET /api/schedules/{month} (people with entries and balance; days; PDL+WBL). WBL sees the whole home
    (no WBL->station link yet; on the user's list).
  - "Kann nur" / "lieber" (employees module, table preference ONLY / LIKES, V12 one LIKES per person):
    GET /api/can-only and /api/likes (?unconfirmed=true; PDL+WBL), PUT /api/employees/{id}/can-only|likes
    {shifts} (PDL, always confirmed afterwards), DELETE (PDL). Audit entities can_only / likes.
    Rule setting PREFERENCE_LEARNING (kind LEARNING, params onlyPercent 90, likesPercent 70, minShifts
    optional = no default; user confirmed minShifts 2026-11-27, default 90 -> 80 and import suggestion still to build).
  - Fake data: ./mvnw test-compile exec:java -> target/fake-data/ (MediFox-style Excel, guessed layout,
    clean + "mit-fehlern" with 4 known violations). Uses the real legend from the CSV; its staffing
    numbers are TEST VALUES, not real. Code in src/test/java/de/dienstplan/devdata.
- Frontend (frontend/, separate session): Angular 22 PWA, design system, Keycloak login, shows current user.
  Logins without a home (ADMIN, or not linked yet) see only Übersicht (+ Häuser for ADMIN), no feature cards (the
  home pages answer 403 for them). Templates: inline text next to @if / {{ }} must stay on one line (prettier-ignore),
  or a visible space appears (bug seen in the greeting, fixed with a test).
  config.json may have "environment": "dev" (developer file only) = "Entwicklungsversion" chip; the production
  config.json from Caddy has none, so no chip (2026-12-10). Plan suggestion: cells of shifts with againstLikes /
  otherStation get a tooltip, the box counts them ("Wünsche: 2 Schichten gegen „lieber“ · …").
- CI: .github/workflows/backend.yml and frontend.yml (run per changed folder). Backend CI also builds the Docker image.
  Dependabot (.github/dependabot.yml, 2026-12-11): weekly Monday PRs for maven (backend), npm (frontend, Angular
  grouped), Dockerfiles, docker-compose images; GitHub Actions monthly; minor/patch grouped, max 5 open per ecosystem.
  Security alerts must be switched on in the repo settings (Settings > Code security) by the user.
  Security scan (.github/workflows/security.yml, 2026-12-11): Trivy on the built backend image + npm audit --omit=dev;
  fails only on HIGH/CRITICAL with a fix; on push to main, Mondays 05:00 UTC, by hand. NOT run locally (Docker-socket
  scan was blocked in the session). Action pinned to v0.36.0 by commit SHA (my first tag "0.33.1" lacked the "v"
  and did not exist = the CI failures). Also: eclipse-temurin:21-jre lagged 22 Ubuntu security
  fixes; backend/Dockerfile run stage now runs apt-get upgrade at build time (0 pending afterwards, checked locally;
  libraries checked against OSV: 0 known vulnerabilities).
- Backend image (2026-12-10): backend/Dockerfile (multi-stage, Maven build in Docker without tests, eclipse-temurin:21-jre,
  non-root user, -XX:MaxRAMPercentage=75) + .dockerignore (never copies application-dev.yml). No profile = no dev data.
  All settings by env vars (DB_URL, DB_USER/DB_PASSWORD, DB_APP_USER/DB_APP_PASSWORD, KEYCLOAK_ISSUER_URI,
  CORS_ALLOWED_ORIGINS, PLANNER_TIME_LIMIT, SERVER_PORT). Verified on a fresh empty DB: 19 migrations, health UP,
  401 without token, /api/me with a Keycloak token. Pointed at a DB with dev seeds it refuses to start (Flyway).
- Production setup (2026-12-10, user OK, HTTPS "both"): docker-compose.prod.yml (project "dienstplan") + .env.example
  (.env git-ignored) + deploy/: Caddyfile, keycloak/realm-dienstplan.json (prod realm: no users, no password grant,
  bruteForceProtected, passwordPolicy length(12) and notUsername = coordinator choice; frontend URIs = ${PUBLIC_URL}
  filled by Keycloak at import), postgres-init/10-keycloak-db.sh (own DB + user keycloak, first start only),
  certs/ (*.pem git-ignored). Guide: docs/installation.md (German, for the home's IT).
  Services: postgres (no port), keycloak 26 `start --import-realm` (realm imported once, "already exists. Import
  skipped" afterwards; KC_HOSTNAME=PUBLIC_URL/auth, relative path /auth, HTTP inside, proxy headers), backend
  (issuer = PUBLIC_URL/auth/realms/dienstplan, JWKs fetched internally via SPRING_SECURITY_OAUTH2_RESOURCESERVER_
  JWT_JWKSETURI), frontend (build ./frontend, port 80), caddy (only one with ports 80/443): /api -> backend,
  /auth -> keycloak, rest -> frontend, /config.json generated from PUBLIC_URL (frontend code unchanged). CADDY_TLS =
  e-mail (Let's Encrypt) | internal (own CA, PCs trust root.crt) | "/certs/cert.pem /certs/key.pem".
  Verified locally (internal + own cert; Let's Encrypt needs a public domain): login, admin creates home, PDL sees
  it, data survives Keycloak restart and down/up. Actuator not reachable from outside.
  2FA (2026-12-11, project plan "2FA for PDL and admin"): prod realm browser flow "browser-2fa": password, then OTP
  (TOTP, set up at first login via CONFIGURE_TOTP) required for PDL and for ADMIN (ADMIN subflow skips PDL so a
  PDL+ADMIN is asked once); other roles only if they set up OTP themselves. Verified in a throwaway Keycloak 26.0
  (setup at first login, one code page after; WBL/MITARBEITER password only). Realm import runs only on the first
  start: older installations switch it on by hand (guide "Betrieb"). Dev realm unchanged (password grant for tests).
  Keycloak console lock (2026-12-10, coordinator choice, user may change): Caddy answers 403 for /auth/admin/* and
  /auth/realms/master/* unless remote_ip matches ADMIN_ALLOWED_IPS (default private_ranges); realm dienstplan open.
  Verified both ways on the test stack.
  PDL guide (2026-12-10): docs/anleitung-pdl.md (German: first import, Regeln/Besetzung/Stationen/Soll-Stunden/
  Schichtcodes, Mitarbeitende, planning a month, Ersatz finden, roles); update it when a page changes.
  Backup (2026-12-10): deploy/backup.sh (pg_dumpall --clean --if-exists of the whole server = app + Keycloak + roles,
  gzip into backups/ (git-ignored, mode 600), KEEP_DAYS default 14, BACKUP_DIR; failed dump = no file, exit 1) and
  deploy/restore.sh <file> (asks JA or RESTORE_CONFIRM=JA; stops backend+keycloak, loads into db postgres, starts
  them). Verified: restore over changed data and onto a fresh empty stack; old files deleted, others kept.
  Encryption (2026-12-11): BACKUP_PASSWORD (env or .env, deploy/backup-password.sh) -> .sql.gz.enc (openssl
  aes-256-cbc, pbkdf2 200000 iterations, password via env: never on the command line), decrypted once to check before
  kept; without it .sql.gz + warning. restore.sh decrypts .enc (password from env/.env or asked; wrong = exit 1,
  nothing changed). Verified on an isolated stack: encrypted backup, wrong password refused, restore, plain fallback. Guide
  section "Sicherung und Wiederherstellung" (cron example). Admin setup in the guide now via the "Häuser" page.
  Frontend image (done 2026-12-10): frontend/Dockerfile (Node 24 build, nginx:1.29-alpine on port 80, frontend/nginx.conf:
  unknown paths -> index.html, hashed js/css cached 1 year, index.html/config.json/ngsw files no-cache). Verified the
  whole prod stack on spare ports (internal TLS): app, deep routes, config.json from Caddy, /api 401, Keycloak realm.
- First-run setup (admin module, 2026-12-10, user OK): V20 SECURITY DEFINER functions admin_create_home,
  admin_link_user, admin_list_homes (the ADMIN has no home, RLS blocks everything else; audit rows user_id NULL,
  after.by = Admin's Keycloak id). ADMIN only: GET /api/admin/homes (id, name, address, createdAt, users; no plan
  data), POST /api/admin/homes {name, address?, pdlKeycloakId} -> 201 {homeId, userId, keycloakId, role},
  POST /api/admin/homes/{id}/users {keycloakId, role PDL|WBL|MITARBEITER} -> 201; 400 fields name/pdlKeycloakId/
  keycloakId/role, 404 unknown home, 409 "Dieser Login gehört schon zu einem Haus". The Keycloak realm role still
  decides the rights (app_user.role must match; the Admin creates the user in Keycloak first). GET /api/me has userId
  (Keycloak "sub") so a login without a home can tell the Admin its id. Verified with real Keycloak logins on a fresh
  DB in the Docker image. Frontend (done 2026-12-10): page /admin "Häuser" (nav only for ADMIN): list (address, since,
  number of logins), "Haus anlegen" (name, address optional, PDL Benutzer-ID checked 8-4-4-4-12 like the backend), per
  home "Login hinzufügen" (ID + role PDL/WBL/MITARBEITER); 400 fields at the inputs, 409/404 text under the form. Start
  page of a login without a home (not ADMIN): "Noch keinem Haus zugeordnet" + "Ihre Benutzer-ID" with copy button.

- privacy (GDPR, 2026-12-11): GET /api/employees/{id}/data-export (PDL only; other home = 404) -> JSON download
  "Datenauskunft-<date>.json" (no-store, never stored, audit EXPORT employee): person (incl. home station), other
  stations, contracts, "kann nur"/"lieber", personal template rules, every plan entry (plan and suggestions,
  "Vorschlag N"), monthly balances, linked logins, change log rows with entity_id = person or before/after.employeeId.
  Plain SQL across tables in module privacy. Frontend (done 2026-12-11): button "Datenauskunft" in the person's edit
  panel (PDL), file "Datenauskunft-<Name>-<date>.json" named in the frontend.
  Anonymisieren (Art. 17, backend 2026-12-11, COORDINATOR CHOICE, user may change): POST /api/employees/{id}/anonymize
  (PDL) only for a person who has left (Aktiv bis before today, else 409). No hard delete (ArbZG: working-time records
  >= 2 years; old plans need hours): name -> "Anonym N" (per home), title null, preferences + personal template rules
  deleted, app_user.employee_id unlinked; assignments, contracts, balances, station kept. V21 employee.anonymized_at +
  SECURITY DEFINER anonymize_employee(id, name) (own home, left, not yet anonymous) = the only write to the
  append-only audit_log: replaces the name where it is a whole JSON string, drops title in the person's rows.
  Audit ANONYMIZE {name}. EmployeeDto.anonymized; any change to an anonymous person = 409. Final, cannot be undone.
  Frontend (done 2026-12-11): "Anonymisieren" in the edit panel only for someone who has left (asks once more,
  "Nicht umkehrbar"); an anonymous person is read-only (note, only Datenauskunft + Abbrechen).
  Later: real deletion after the retention period.
  Documents (2026-12-11): docs/datenschutz/toms.md (Art. 32, only what is built; [Betreiber] items to fill) and
  docs/datenschutz/loeschkonzept.md ([Haus] periods to fill; open: deletion after retention). Privacy notice and AVV
  are still missing: legal texts need the operator's details and legal review (user).

- logins ("Plan bearbeiten", backend 2026-12-11, COORDINATOR CHOICES, user may change): V22 app_user.display_name
  (name/preferred_username from the token, stored by GET /api/me) + can_edit_plan. GET /api/logins (PDL; PDL, WBL,
  Mitarbeiter, by name; own) -> {id, displayName (null = never logged in), role, canEditPlan, own};
  PUT /api/logins/{id}/plan-permission {canEditPlan} (PDL; only WBL logins, else 400 field canEditPlan; audit
  app_user). POST /api/schedules and PUT /{month}/entries: PDL or WBL with the permission (@planEditors.allowed()).
  Suggestions, Übernehmen, Ersatz finden stay PDL. /api/me has canEditPlan (PDL always true).
  Frontend (done 2026-12-11): CurrentUser.canEditPlan (from /api/me); plan page edits with it, "Plan vorschlagen"
  only for the PDL; Mitarbeitende page (PDL) section "Logins und Rechte" (logins/logins-panel: name or "noch nie
  angemeldet", role, checkbox "Plan bearbeiten" for WBL).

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
  docker-compose.yml, docker-compose.prod.yml, .env.example, deploy/, docs/installation.md, keycloak/, .github/,
  .gitignore and this CLAUDE.md.
- Frontend session (VS Code): works only in frontend/ (see frontend/CLAUDE.md).
- Commit only your own folder: git add backend/ or git add frontend/.
  Run git pull --rebase before git push.

## Business constraints
- GDPR: employee data only, no health data. Absences stored as "abwesend", never with a reason.
  Exception (user decision 2026-11-25): the legend code Kal "Krank außerhalb Lfz" is loaded as in MediFox;
  the PDL assigns it when a colleague is sick.
- ArbZG: 11 h rest and 10 h per day are hard rules, on by default. The PDL may change the numbers and
  turn them off (user decision 2026-11-25); the settings page shows the legal value next to them.
- Employee title vs. group (user decision 2026-11-25):
  - Title is free text ("Krankenschwester/Krankenpfleger", anything), set by the PDL or read from the
    export. Display only; the rules never read it.
  - Group is one fixed choice the PDL picks per person: FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE.
    The rules use only the group. SONSTIGE (people who run events and activities) and VERWALTUNG are
    never counted for care shifts, and need no extra message.
    Missing group = "Gruppe fehlt", to be set by PDL; never guessed from the title.
  - Usually PDL, stellv. PDL, WBL, Pflegefachkraft = Fachkraft; Pflegehilfskraft = Helfer.
  - A Fachkraft may fill a Helfer slot, not the reverse.
- Staffing count (user decision 2026-11-25):
  - Azubi counts as Helfer by default (PDL can turn it off); never as Fachkraft.
  - The code decides how a Fachkraft counts: on a code open to Fachkräfte she counts as Fachkraft; on a
    Helfer code (PDL set "who may work it" without FACHKRAFT, e.g. N) she counts as Helfer. Not set yet = group.
  - Azubi may work every code open to Helfer (Azubi = Helfer). Missing group on a care shift is reported
    ("Gruppe fehlt – bitte festlegen"), because the person counts for nothing.
  - (Dropped by user 2026-11-27: per-Azubi days. Azubi = Helfer by default, PDL can switch it off and picks the
    group when creating a person.) Old plan was: per Azubi the PDL sets hours and the days they work; on those
    days the Azubi counts as Helfer. Azubi mark comes from the Excel or the PDL.
  - Verwaltung codes (A1, ...) never count, even for a Fachkraft. But when a shift lacks a Fachkraft, the
    violation gets a hint naming Fachkräfte in Verwaltung that day ("Als Fachkraft einsetzen?"); PDL decides.
- "Kann nur" / "lieber" (user decision 2026-11-27, replaces the "only Früh -> kann nur Früh" reading of 2026-11-25):
  learned per person from the care shifts (Früh/Spät/Nacht/Geteilt) of ALL imported months together,
  recalculated after each import. The fewest kinds that together reach >= 80% (user 2026-11-27, was 90) -> suggestion "kann nur <kinds>"
  (type ONLY, hard once confirmed); otherwise the fewest kinds reaching >= 70% -> "lieber <kinds>" (type LIKES,
  soft); below that no suggestion. Example: 50% Früh + 50% Spät -> "kann nur Früh, Spät". All four kinds =
  no restriction, no row. The PDL can change 80 and 70 (rule settings). Every suggestion needs the PDL to
  confirm; confirmed rows are never touched by learning; unconfirmed rows are replaced or removed on
  recalculation. Unconfirmed "kann nur" -> rule check asks "Bitte bestätigen"; confirmed -> hard.
  "Lieber" is NOT reported by the rule check; shown on the employee page and used by the planner (M6) only.
- Fixed entries (user decision 2026-11-25): per shift code the PDL sets "Ganzer Tag – kein Dienst daneben"
  (blocksDay; default yes for ABWESEND and SCHULE). UR/Kal + shift and Schule day + shift = hard violation;
  FW + shift is allowed (FW starts with no). The planner never changes locked cells (checked in M5/M6).
- Stations (user decision 2026-11-26): what the code calls "building" is shown to the PDL as "Station".
  A home has one or more stations (name + short code as in plan cells, e.g. AB), from the Excel or added by
  the PDL. Per station and shift the PDL sets minimum and "better" numbers of Fachkräfte and Helfer, the
  same every day. Below minimum = hard; below "better" = soft. Extra Fachkräfte fill Helfer places.
  If the Excel has only station names, the app asks the PDL for the numbers ("Besetzung fehlt").
  Planner (M6): share weekends fairly; now a HARD rule, see decisions 2026-11-27.
- Buildings (user decision 2026-11-25): working in a building the person may not work in is a hard rule
  (ALLOWED_BUILDING; allowed = home building + buildings the PDL added, table employee_building).
  Person without any building is not checked. "Stay in home building" stays a soft planner rule (M6).
- Rule templates (user decision 2026-11-26): the catalogue stays fixed, but the PDL adds rules from
  templates as often as she wants, for everybody or one person, hard or soft, own numbers:
  MAX_DAYS_IN_ROW (suggest 6), MAX_NIGHTS_IN_ROW (4), MAX_WEEKENDS_PER_MONTH (2), NEVER_ON_WEEKDAYS,
  NOT_NEXT_DAY (after shift X not Y), FREE_DAYS_AFTER_NIGHTS. Weights always set by the PDL.
  MAX_WEEKENDS_PER_MONTH counts worked Saturdays and worked Sundays separately, each day in its own month
  (user decision 2026-11-26). Free days after nights: the day the last night ends counts as free if no
  shift starts on it (confirmed 2026-11-26).
- Shift hours come from the MediFox legend and are never recalculated.
- "Who may work it" (allowed qualifications) and "which building" are set by the PDL, only for codes where
  people work. Absences and marks (categories ABWESEND, MARKER) never need them (user decision 2026-11-25).
- Contract hours per person (e.g. "27,00 Std./Woche") are learned from the MediFox Excel export (M3),
  never guessed. Contract name is free text (PDL or export); hours stored as written with period
  WOCHE or JAHR ("104,00 Std./Jahr"), never recalculated.
- Monthly hours balance (user decision 2026-11-25, seen on the MediFox "Gesamtplanung" print):
  - Per person and month MediFox shows: contract hours (e.g. "40,00 Std./Woche", or "104,00 Std./Jahr"),
    Soll (hours to work this month), Saldo VM (balance from last month), Ist (planned hours) and Saldo.
  - Ist = sum of the legend hours of all the person's shifts in the month.
  - Saldo = Saldo VM + Ist - Soll (checked against 4 rows of the print). Balances carry over month to month.
  - Soll and Saldo VM are READ from the export (M3), never calculated by us (month length, holidays and
    yearly contracts make it unclear; e.g. 104,00 Std./Jahr shows Soll 8,00, rule unknown).
  - CHANGED (user 2026-11-30): the Excel is uploaded ONCE (onboarding, some past months). The app keeps all data
    (codes, employees, contracts, groups, stations, plans) and plans every later month itself; no new Excel.
    So for new months the app calculates Soll: the formula is LEARNED from the imported months (backend tries
    plain formulas from contract hours and the month's days, picks the one matching the imported Soll values,
    shows the match to the PDL, PDL confirms; no match = PDL enters Soll). Saldo VM of a new month = Saldo of
    the month before (Saldo = Saldo VM + Ist - Soll). Imported months keep their values as read.
  - The planner (M6) aims for Ist close to Soll, taking Saldo VM into account, and shows the new Saldo.
    In the rule catalogue: a soft rule "monthly hours close to Soll", allowed deviation set by the PDL.
  - No money: the app never stores salaries or hourly rates. Payroll and paying out plus hours are
    done outside the app.
- "Bezahlte Stunden" on a shift code = hours the shift counts as work time (not money).

- Import answers (user decision 2026-11-27): the PDL answers every preview question in the import dialog.
  Person new or similar: pick the existing person, create a new one, or skip (skipped people's shifts are
  not imported; the report says so). Unknown shift code: define it in the dialog (name, times, paid hours,
  type) or skip (cells stay empty). New person's home station: the PDL picks (hint: most used in the plan)
  or leaves it empty. Contract hours missing: ask the PDL; she enters them or chooses "später" (Vertrag fehlt).
  Matching a similar name: the dialog also asks "activate?" if that person is inactive and "take the file's
  contract or keep?" if the contracts differ; nothing happens silently. A new contract from the file is named
  as written in the Excel ("27,00 Std./Woche") and starts on the 1st of the imported month (PDL may rename).
  A code defined in the dialog is valid from the 1st of the imported month; for a retired code this is a new
  version, old versions stay unchanged (user decisions 2026-11-27).

- Decisions 2026-11-27 (user, coordinator session):
  - Staffing is the same every day (no weekday/weekend numbers). Requirement rows get valid_from: old plans
    are always checked with the numbers valid then, never changed.
  - Staffing suggestion from imports: count per day and shift (Früh/Spät/Nacht/Geteilt) for the WHOLE home
    (no station split; row with buildingId null) how many Fachkräfte and Helfer worked. Suggest minimum =
    lowest count seen (hard), "better" = highest count seen (soft, being 1-2 below is fine). PDL confirms.
  - Min Fachkraft is never broken. Confirmed "kann nur" is hard, but may be broken only as the very last
    option when nothing else is possible: shown last with a clear warning, the PDL decides.
  - "Kann nur" default threshold 80% (was 90), "lieber" 70%. minShifts stays: the PDL enters it, or the app
    suggests it from the imports = average number of care shifts per person per imported month; shown as
    "Vorschlag aus Import: X Schichten – bitte bestätigen" until the PDL confirms.
  - Weekends: HARD rule per care worker and month: at least N free weekends AND at least M worked weekends;
    PDL sets N and M; without PDL input everyone gets the chance to work and to be free (default N=1, M=1).
  - Three plans (M6) = top 3 by score.
  - Roles now: everyone using the app acts as PDL, sees the whole home; WBL (Wohnbereichsleitung) roles later.
  - Plan editing: the PDL opens a (next) month's plan, selects days for a person, picks a code (e.g. Urlaub);
    stored as locked entries, used by the rule check and the planner. Allowed: PDL and anyone the PDL gives
    the permission ("Plan bearbeiten") to.
  - Ersatz finden ranking (user OK 2026-11-28): "kann nur" emergency candidates last; then whoever closes the
    Fachkraft/staffing gap; then fewest soft penalties (× PDL weight); then Saldo closest to 0; then name.
  - Future month (user 2026-11-28): the PDL sees only days and all employee names, finds the person, selects
    days and sets Urlaub/WF. No rule check on such a month; the rules run when the plan is generated (M6) around
    what is already entered.
    The PDL picks ANY month and year (month/year picker); a month without a plan shows all active employees and
    its plan is created automatically on the first entry (user 2026-11-28).
  - Done 2026-11-30 (was to do 2026-11-28): employee active from/until a date (e.g. someone leaving on
    31.03.), used for future months, the rule check and the planner.
    Decided (user 2026-11-30): two dates per person, "Aktiv ab" and optional "Aktiv bis"; "active" is always
    worked out from the dates (Deaktivieren = Aktiv bis today), no separate switch. A month where the person
    starts/leaves mid-month shows the row with the days outside greyed out (no entry possible); a shift on such a
    day is a HARD violation. Weekend rule is checked as usual for the whole month (no special case). Import with
    shifts outside the dates: preview asks the PDL (extend the person's dates or skip those shifts).
  - Import of ANY Excel layout (user 2026-11-30): homes upload different Excel types (MediFox variants, other
    programs, hand-made plans); the app must handle all of them. What it cannot read or understand, it ASKS the
    PDL about (which column/row is the name, days, code, station, contract, Soll...; unknown values), never guesses
    silently. A layout the PDL mapped once is remembered for the next file of the same kind. Will be tested with
    many real-looking files.
    Answers (user 2026-11-30): a) a cell the app cannot read (only a colour, unknown text) counts as FREI by default
    (as in the old Excel example) AND the preview asks the PDL about it (keep frei or set a code). b) one month per
    file/import. c) a file may have no stations: import and plan suggestions work without station; the plan row
    always has the station cell next to the name, left empty when unknown, and the PDL can fill it in by hand
    there. d) mapped layouts are saved automatically with a default name, managing them later (user confirmed 2026-11-30).
  - Import ENTRY_CONFLICT (user 2026-11-30): one card per day stays, plus per person one button "Alle
    App-Einträge behalten" / "Alle aus der Datei übernehmen"; single days can still be changed afterwards.
  - docs/shift-codes.csv stays out of git (user 2026-11-28); tests that need it skip when it is missing.
  - Wunschfrei = legend code WF "Wunsch Frei" (MARKER). The PDL enters it in the plan like Urlaub; it is HARD
    like Urlaub/Krank: blocksDay defaults to yes for WF (no shift that day), locked, the planner never changes it.
    It is a fixed entry, not a weight.

## Never invent business data
- Never invent real-world data (shift codes, times, hours, staffing numbers, rules,
  qualifications). Use only what is in docs/ or what I tell you.
- If something is missing or unclear, ask me or mark it "to be set by PDL". Do not guess.
- Shift codes come from docs/shift-codes.csv (checked against docs/samples/legend-*.jpg).
  Hours are taken as written, never recalculated.
