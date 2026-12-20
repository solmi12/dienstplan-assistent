# Decisions (dated, in date order)

The history of the business decisions, moved from CLAUDE.md "Business constraints" on 2026-12-12. The text of each
entry is unchanged; entries that mixed several dates are split, each part under its own date ("part of ..." says
where it came from). Later entries win over earlier ones; the rules as they stand now are in docs/business-rules.md.
Decisions recorded inside the backend notes stay there (docs/backend-state.md) and are listed here as pointers.

## 2026-11-25

- GDPR: employee data only, no health data. Absences stored as "abwesend", never with a reason.
  Exception (user decision 2026-11-25): the legend code Kal "Krank außerhalb Lfz" is loaded as in the plan file's legend;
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
  - Verwaltung codes (A1, ...) never count, even for a Fachkraft. But when a shift lacks a Fachkraft, the
    violation gets a hint naming Fachkräfte in Verwaltung that day ("Als Fachkraft einsetzen?"); PDL decides.

- Fixed entries (user decision 2026-11-25): per shift code the PDL sets "Ganzer Tag – kein Dienst daneben"
  (blocksDay; default yes for ABWESEND and SCHULE). UR/Kal + shift and Schule day + shift = hard violation;
  FW + shift is allowed (FW starts with no). The planner never changes locked cells (checked in M5/M6).

- Buildings (user decision 2026-11-25): working in a building the person may not work in is a hard rule
  (ALLOWED_BUILDING; allowed = home building + buildings the PDL added, table employee_building).
  Person without any building is not checked. "Stay in home building" stays a soft planner rule (M6).

- "Who may work it" (allowed qualifications) and "which building" are set by the PDL, only for codes where
  people work. Absences and marks (categories ABWESEND, MARKER) never need them (user decision 2026-11-25).

- Monthly hours balance (user decision 2026-11-25, seen on the "Gesamtplanung" print of the standard layout):
  - Per person and month the standard layout shows: contract hours (e.g. "40,00 Std./Woche", or "104,00 Std./Jahr"),
    Soll (hours to work this month), Saldo VM (balance from last month), Ist (planned hours) and Saldo.
  - Ist = sum of the legend hours of all the person's shifts in the month.
  - Saldo = Saldo VM + Ist - Soll (checked against 4 rows of the print). Balances carry over month to month.
  - Soll and Saldo VM are READ from the export (M3), never calculated by us (month length, holidays and
    yearly contracts make it unclear; e.g. 104,00 Std./Jahr shows Soll 8,00, rule unknown).
  - The planner (M6) aims for Ist close to Soll, taking Saldo VM into account, and shows the new Saldo.
    In the rule catalogue: a soft rule "monthly hours close to Soll", allowed deviation set by the PDL.
  - No money: the app never stores salaries or hourly rates. Payroll and paying out plus hours are
    done outside the app.

## 2026-11-26

- Stations (user decision 2026-11-26): what the code calls "building" is shown to the PDL as "Station".
  A home has one or more stations (name + short code as in plan cells, e.g. AB), from the Excel or added by
  the PDL. Per station and shift the PDL sets minimum and "better" numbers of Fachkräfte and Helfer, the
  same every day. Below minimum = hard; below "better" = soft. Extra Fachkräfte fill Helfer places.
  If the Excel has only station names, the app asks the PDL for the numbers ("Besetzung fehlt").
  Planner (M6): share weekends fairly; now a HARD rule, see decisions 2026-11-27.

- Rule templates (user decision 2026-11-26): the catalogue stays fixed, but the PDL adds rules from
  templates as often as she wants, for everybody or one person, hard or soft, own numbers:
  MAX_DAYS_IN_ROW (suggest 6), MAX_NIGHTS_IN_ROW (4), MAX_WEEKENDS_PER_MONTH (2), NEVER_ON_WEEKDAYS,
  NOT_NEXT_DAY (after shift X not Y), FREE_DAYS_AFTER_NIGHTS. Weights always set by the PDL.
  MAX_WEEKENDS_PER_MONTH counts worked Saturdays and worked Sundays separately, each day in its own month
  (user decision 2026-11-26). Free days after nights: the day the last night ends counts as free if no
  shift starts on it (confirmed 2026-11-26).

- Import flow (user decision 2026-11-26): upload -> preview with questions -> import, then rule check.
  Recorded in docs/backend-state.md, importer (POST /api/imports/preview).

## 2026-11-27

- (part of "Staffing count", 2026-11-25:)
  - (Dropped by user 2026-11-27: per-Azubi days. Azubi = Helfer by default, PDL can switch it off and picks the
    group when creating a person.) Old plan was: per Azubi the PDL sets hours and the days they work; on those
    days the Azubi counts as Helfer. Azubi mark comes from the Excel or the PDL.

- "Kann nur" / "lieber" (user decision 2026-11-27, replaces the "only Früh -> kann nur Früh" reading of 2026-11-25):
  learned per person from the care shifts (Früh/Spät/Nacht/Geteilt) of ALL imported months together,
  recalculated after each import. The fewest kinds that together reach >= 80% (user 2026-11-27, was 90) -> suggestion "kann nur <kinds>"
  (type ONLY, hard once confirmed); otherwise the fewest kinds reaching >= 70% -> "lieber <kinds>" (type LIKES,
  soft); below that no suggestion. Example: 50% Früh + 50% Spät -> "kann nur Früh, Spät". All four kinds =
  no restriction, no row. The PDL can change 80 and 70 (rule settings). Every suggestion needs the PDL to
  confirm; confirmed rows are never touched by learning; unconfirmed rows are replaced or removed on
  recalculation. Unconfirmed "kann nur" -> rule check asks "Bitte bestätigen"; confirmed -> hard.
  "Lieber" is NOT reported by the rule check; shown on the employee page and used by the planner (M6) only.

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
  - Wunschfrei = legend code WF "Wunsch Frei" (MARKER). The PDL enters it in the plan like Urlaub; it is HARD
    like Urlaub/Krank: blocksDay defaults to yes for WF (no shift that day), locked, the planner never changes it.
    It is a fixed entry, not a weight.

- Pointers to decisions recorded in docs/backend-state.md: V13 Wunschfrei (WF locked + blocks_day, user decision
  2026-11-27); WEEKENDS (rules.WeekendsRule, user decision 2026-11-27); PREFERENCE_LEARNING minShifts (user
  confirmed 2026-11-27).

## 2026-11-28

- (part of "Decisions 2026-11-27":)
  - Ersatz finden ranking (user OK 2026-11-28): "kann nur" emergency candidates last; then whoever closes the
    Fachkraft/staffing gap; then fewest soft penalties (× PDL weight); then Saldo closest to 0; then name.

- (part of "Decisions 2026-11-27":)
  - Future month (user 2026-11-28): the PDL sees only days and all employee names, finds the person, selects
    days and sets Urlaub/WF. No rule check on such a month; the rules run when the plan is generated (M6) around
    what is already entered.
    The PDL picks ANY month and year (month/year picker); a month without a plan shows all active employees and
    its plan is created automatically on the first entry (user 2026-11-28).

- (part of "Decisions 2026-11-27":)
  - docs/shift-codes.csv stays out of git (user 2026-11-28); tests that need it skip when it is missing.

- Pointer: Ersatz finden order (user OK 2026-11-28) as built: docs/backend-state.md, replacement (M4).

## 2026-11-30

- (part of "Monthly hours balance", 2026-11-25:)
  - CHANGED (user 2026-11-30): the Excel is uploaded ONCE (onboarding, some past months). The app keeps all data
    (codes, employees, contracts, groups, stations, plans) and plans every later month itself; no new Excel.
    So for new months the app calculates Soll: the formula is LEARNED from the imported months (backend tries
    plain formulas from contract hours and the month's days, picks the one matching the imported Soll values,
    shows the match to the PDL, PDL confirms; no match = PDL enters Soll). Saldo VM of a new month = Saldo of
    the month before (Saldo = Saldo VM + Ist - Soll). Imported months keep their values as read.

- (part of "Decisions 2026-11-27":)
  - Done 2026-11-30 (was to do 2026-11-28): employee active from/until a date (e.g. someone leaving on
    31.03.), used for future months, the rule check and the planner.
    Decided (user 2026-11-30): two dates per person, "Aktiv ab" and optional "Aktiv bis"; "active" is always
    worked out from the dates (Deaktivieren = Aktiv bis today), no separate switch. A month where the person
    starts/leaves mid-month shows the row with the days outside greyed out (no entry possible); a shift on such a
    day is a HARD violation. Weekend rule is checked as usual for the whole month (no special case). Import with
    shifts outside the dates: preview asks the PDL (extend the person's dates or skip those shifts).

- (part of "Decisions 2026-11-27":)
  - Import of ANY Excel layout (user 2026-11-30): homes upload different Excel types (standard layout variants, other
    programs, hand-made plans); the app must handle all of them. What it cannot read or understand, it ASKS the
    PDL about (which column/row is the name, days, code, station, contract, Soll...; unknown values), never guesses
    silently. A layout the PDL mapped once is remembered for the next file of the same kind. Will be tested with
    many real-looking files.
    Answers (user 2026-11-30): a) a cell the app cannot read (only a colour, unknown text) counts as FREI by default
    (as in the old Excel example) AND the preview asks the PDL about it (keep frei or set a code). b) one month per
    file/import. c) a file may have no stations: import and plan suggestions work without station; the plan row
    always has the station cell next to the name, left empty when unknown, and the PDL can fill it in by hand
    there. d) mapped layouts are saved automatically with a default name, managing them later (user confirmed 2026-11-30).

- (part of "Decisions 2026-11-27":)
  - Import ENTRY_CONFLICT (user 2026-11-30): one card per day stays, plus per person one button "Alle
    App-Einträge behalten" / "Alle aus der Datei übernehmen"; single days can still be changed afterwards.

- Pointer: Aktiv ab/bis as built (user 2026-11-30, V17; deactivate = still active today, gone tomorrow):
  docs/backend-state.md, "Aktiv ab/bis".

## 2026-12-10

- Pointers: production setup (user OK, HTTPS "both") and first-run setup / admin module (user OK):
  docs/backend-state.md, "Production setup" and "First-run setup".

## 2026-12-11

- Pointer: marks next to the day's entry (V23, user OK 2026-12-11): docs/backend-state.md, importer "Marks".

## 2026-12-13

- Plan suggestions as a background job with progress (user OK 2026-12-13). Built as: progress = run 1-3 + time
  used, jobs only in memory (after a restart the page shows the saved suggestions, no running job), a second click
  while running shows the running job. TO CONFIRM: no "Abbrechen" button (the job runs to its time limit, default
  30 s).
- GitHub repo stays private (user 2026-12-13).
- AI import (user 2026-12-13): a plan can also come as PDF or photo (file or camera), several images/pages for ONE
  plan in one upload. Claude (Anthropic API) reads them into the same structure as an Excel import; the normal import
  preview shows it and the PDL confirms (AI only suggests). Always on (no per-home switch): the user tests only with
  example data / public pictures, never a real home. Before any real home uses it: AVV with Anthropic needed
  (privacy notice). Key: env var ANTHROPIC_API_KEY per installation, never in git; without the key the photo/PDF
  import says it is not set up.

## 2026-12-14

- AI photo/PDF import, testing (user 2026-12-14): the user runs it only locally, with plans found online OR with
  own plans that use letters (A, B, C, D, ...) instead of names; never real data. So no AVV with Anthropic is needed for these tests;
  it is still needed before any real home uses the import (unchanged, see 2026-12-13).
- AI import with Gemini (user 2026-12-14): the photo/PDF import uses Google Gemini (free tier, test data only), not
  the paid Anthropic API (the claude.ai subscription cannot pay for calls from the app). Only Gemini, no "JSON
  einfügen" box; the import waits for the answer (no background job). Built as: GeminiPlanVision, plain HTTP to the
  Interactions API (v1beta, store=false, response_format = the same JSON schema), key GEMINI_API_KEY, model
  gemini-4-hydrogen (GEMINI_MODEL). TO CONFIRM: default model gemini-4-hydrogen.

## 2026-12-15

- Claude removed (user 2026-12-15): Gemini is the only AI reader for the photo/PDF import. ClaudePlanVision, the
  Anthropic SDK, AI_PROVIDER and ANTHROPIC_API_KEY are gone; no AVV with Anthropic is needed any more. Replaces the
  2026-12-14 "Claude reader stays in the code, switched off" and the Anthropic parts of 2026-12-13.

## 2026-12-15 (2)

- Learn unknown shift codes from the legend (change request, user 2026-12-15). Photo/PDF import only (Excel
  unchanged). The whole PDF, legend page included, goes to the AI (already so today: all pages in one request). The
  prompt says: a code not in the home's shift-code table -> look it up in the document's legend. The AI returns new
  codes ONLY as JSON (schema): code, name, start (HH:mm), end (HH:mm), kind (WORK / ABSENCE / FREE), legendText (the
  legend line as written). No legend, or code not in it -> nothing for that code. The import preview shows each
  suggestion with its legendText; the PDL approves or rejects each one. Only on approval it is saved as a new shift
  code of this home; an existing code is never overwritten; nothing is saved before approval. After approval the
  preview runs again from the saved readingId (no second AI call); the "unknown code" questions for approved codes
  are gone. Checked in code: code pattern, HH:mm, no duplicates, end < start = night shift. ABSENCE codes: no reason
  stored (GDPR). No legend -> the old question dialog (DEFINE / USE_CODE / SKIP). One audit_log entry per approval.
  AI tests with fake data only. Tests: unknown code + legend -> suggestion; rejected -> nothing saved; existing code
  not overwritten; no legend -> question dialog; re-run uses readingId, no AI call.
  Details (user 2026-12-15: "all proposals OK"):
  1. Hours: the schema has no hours, but shift hours come only from the legend, never recalculated. Added:
     "hours" as written in the legend (nullable; missing -> PDL enters it at approval).
  2. Kind -> category: the table has 8 categories (FRUEH ... MARKER), not WORK/ABSENCE/FREE. ABSENCE ->
     ABWESEND, FREE -> MARKER (like X), WORK -> FRUEH/SPAET/NACHT by times; the PDL can change it before approving.
     WORK starting before 12:00 -> FRUEH, from 12:00 -> SPAET; end < start -> NACHT (confirmed by user 2026-12-17).
  3. Night: end < start -> category NACHT (the PDL can change it before approving).
  4. "PDL/ADMIN approves": today only the PDL imports, and the ADMIN has no home. PDL only. (Confirmed by user 2026-12-17.)
  5. "No reason stored" for ABSENCE: the code's name is stored as in the legend (as today, e.g. UR
     "Urlaub"), legendText is shown but not stored, nothing per person.
  6. Defaults of a learned code: blocksDay (true for ABSENCE/FREE, false for WORK), countsForCare (false),
     break (empty), qualifications/buildings (all), valid from the first day of the imported month, open end.
  7. Rejected suggestion: that code falls back to the old question (DEFINE / USE_CODE / SKIP).
  8. Code pattern: the existing rule (no spaces, max 20 characters), case-sensitive like today.
  9. Split shifts (two time ranges) and codes without times: no second range in the schema. no times ->
     saved without times; two ranges -> no suggestion, old question.
  10. readingId expired (kept 2 h, only in memory, lost on restart): "please upload the file again".
  11. Photos (not PDF) with a legend in the picture: yes, same code path.

## 2026-12-17

- Empty homes + AI setup import (change request, user 2026-12-17; replaces the earlier draft of this day).
  Goal: every home starts EMPTY, the AI import fills it. The AI only suggests, the PDL confirms, the AI never
  writes to the DB.
  1. Empty homes: shift codes, employees, stations and plans are per home (home_id + RLS); no global shift codes;
     no seed data in Flyway or the dev setup. Released migrations V1-V23 are never edited (not even comments).
     Creating a home (admin page) creates only the home, its logins and the legal default rules (ArbZG etc.).
     Dev tooling: one command resets ONE home to empty, other homes untouched.
     State found 2026-12-17: V1-V23 seed no codes, employees, stations or plans (V20 only has the admin
     functions). Dev-only seeds: db/devdata/R__dev_home.sql (dev home, one building, app_user links) and
     R__dev_legend (codes from docs/shift-codes.csv into the dev home). Rules are already per home (tables rule
     and template_rule, home_id); a home without rule rows uses RuleSettings.defaults() in code (ArbZG 11 h rest,
     10 h per day, on). TO CONFIRM: rules per home as today; legal defaults from code or as rows at home creation.
  2. Import pipeline (fixed workflow, the code decides the order). Reader by file type: Excel/CSV -> POI reader
     (kept); PDF with text -> PdfGridReader (PDFBox, no AI; does not exist yet); photo or scanned PDF -> AI:
     A LegendAgent (legend page(s) only: code, name, start HH:mm, end HH:mm, kind WORK/ABSENCE/FREE, legendText;
     nothing for a code not in the legend), B PeopleAgent (left columns: name, qualification
     Fachkraft/Helfer/Azubi/other, contract hours per week, station marker; parallel to A), C GridAgent (after A,
     gets the legend codes; person x day -> code, "unclear" allowed, never guess), D code checker (no AI: every
     code in the legend or the home's codes; days per row = days of the month; one row group per person, names
     unique; hours from codes x legend vs printed Ist/Soll, mismatch -> row "check me"), E GridAgent again only for
     failed rows with a hint, max one re-read per row. Each agent gets only the pages/regions it needs, has its
     own JSON schema, prompt, model and config app.ai.agents.<name>.{model, timeoutSeconds (60), maxRetries (1)}.
     Gemini only; key only from env GEMINI_API_KEY (never in files, logs, chat); LlmClient interface (Mock +
     Gemini). The reading is kept (readingId, 2 h): re-runs and retries make no new AI call. No DB transaction
     open during AI calls. TO CONFIRM: exact JSON schemas and prompts (shown to the user before building).
     Claude reader: already deleted on 2026-12-15 (see there), nothing to switch off.
  3. Setup flow: the preview becomes a setup screen with confirmable parts: (1) shift code suggestions with
     legendText, approve/reject each, never overwrite existing codes, ABSENCE without reason (GDPR), end < start
     flagged as night; (2) employee suggestions (name, qualification, contract hours); (3) shifts from the grid,
     "check me" rows shown clearly. Nothing saved before confirmation; after approval the import re-runs from the
     readingId (no second AI call); later imports show only what is new or different; no legend -> existing
     question dialog. Audit log for every proposal, approval and rejection.
  4. Errors (all agents): timeout per call; timeout, network error or 5xx -> one retry after a short wait; 429 ->
     no loop, wait retry-after if given (max 30 s), retry once, stop. Codes AI_TIMEOUT, AI_QUOTA,
     AI_UNAVAILABLE; UI text "Die KI ist gerade nicht erreichbar oder das Limit ist erreicht. Bitte in ein paar
     Minuten noch einmal versuchen."; "Erneut versuchen" continues from the saved state, no new upload. Daily
     call limit per home over all agents together, clear message when reached. Logs: agent name, duration,
     result type only; never keys, file contents or names.
  5. Tests (fake Gemini client, fake data): two homes (dienstplan_app user) start empty, each imports its own
     fake plan, neither sees the other's codes, people or plans; legend suggestion / rejected -> nothing saved /
     never overwrite / no legend -> question dialog; checker: wrong hours, wrong day count, unknown code flagged;
     timeout -> one retry -> AI_TIMEOUT; 429 -> AI_QUOTA without loop; 5xx then success; retry does not repeat
     finished steps; daily limit across agents; re-run from readingId without AI call; reset-one-home leaves
     other homes untouched. Test files: docs/samples/ plan-A and plan-B (git-ignored, fake names).
  Rules: fake data only in AI tests, never real plans or names to a cloud AI; never commit secrets; CLAUDE.md
  and docs only briefly, details here.
  Built 2026-12-17: dev reset of one home (backend/dev-tools/reset-home.sh). TO CONFIRM: "empty" = as just
  created: also the home's rule rows, learned import layouts and Soll formulas are deleted (legal defaults from
  code apply again); logins and the audit log are kept.
  Open points: TO CONFIRM list in the answer of 2026-12-17 (agents, limits, dev seeds, PdfGridReader, ...);
  results added here once the user decides. Not built yet.

- AI agents: DRAFT schemas and prompts (2026-12-17, all TO CONFIRM, nothing built). One key (GEMINI_API_KEY) for
  all agents. Fields marked "as written" stay text, the code parses them. Prompts in English, notes for the PDL
  in German. Every agent: "Write down exactly what is written. Never guess, never calculate, never fill gaps."
  A) LegendAgent. Input: all pictures (finding the legend page first would need one more AI call).
     Prompt: "Find the legend (Legende, Zeichenerklärung, Schichtzeiten) of this shift plan. List EVERY code it
     explains, one entry per code. Read nothing outside the legend. If there is no legend, hasLegend = false and
     codes empty."
     Schema: { hasLegend: bool, codes: [ { code: string (as written), name: string (meaning as written),
       start: "HH:mm"|null, end: "HH:mm"|null (only if ONE time range), kind: WORK|ABSENCE|FREE,
       hours: string|null (paid hours as written), twoTimeRanges: bool, legendText: string (whole line) } ],
       problems: [string] }
     The code (not the AI) compares with the home's codes: only unknown codes become suggestions, never overwrite.
     Built 2026-12-17 (LegendAgent, not wired yet). Prompt as drafted plus: the legend can be anywhere and have
     any title (organisations differ), search all pictures; ABSENCE examples holiday, school, training (no "sick": GDPR).
  B) PeopleAgent (parallel to A). Input: all pictures.
     Rules from the user (2026-12-17, replace the first draft of B): plans come from different organisations and
     software, so NO position is fixed (not "line 2 = qualification", not "Ist at the end of the row"). The AI
     searches the whole document (all pages, header, row, end of row, footer, summary page) for each person's data
     and returns it. The AI itself understands what a text means and which staff group it belongs to (e.g.
     Pflegehilfskraft and Pflegehelfer = same group; Krankenschwester/Krankenpfleger = FACHKRAFT, confirmed by
     user). No mapping table, no fixed synonyms and no positions in code. If the data is not clear or not found:
     null, and the setup screen asks the PDL for it.
     Prompt: "List every person of the plan, once even if on several pages, in plan order. For each person search
     the WHOLE document for their data; it can be anywhere (beside or under the name, in other columns, at the end
     of the row, in a summary or on another page). name as written. qualificationText = the job or qualification
     as written. qualification = the staff group it means, by its meaning: FACHKRAFT (examined nurse, e.g.
     Pflegefachkraft, Krankenschwester/Krankenpfleger), HELFER (care helper, e.g. Pflegehelfer, Pflegehilfskraft),
     AZUBI (trainee), VERWALTUNG (office), SONSTIGE (anything else); null if nothing is written or you are not
     sure; never from the name. contractText = the contract hours as written (per week, month or year). soll,
     saldoVm (balance carried over), ist, saldo = the hour numbers printed for this person, as written, wherever
     they are; null if not printed or not readable. Never calculate. problems: what you could not find or read."
     Schema: { people: [ { row: int (1 = first person), name: string,
       qualificationText: string|null, qualification: FACHKRAFT|HELFER|AZUBI|VERWALTUNG|SONSTIGE|null,
       contractText: string|null, station: string|null (as written), soll, saldoVm, ist, saldo: string|null } ],
       problems: [string] }
     The PDL confirms or changes every person in the setup screen (the AI never writes to the DB).
     Confirmed by user 2026-12-17: B reads Soll, Saldo VM, Ist and Saldo (searched in the whole document).
     Layout example from the user 2026-12-17 ("this is how the plans could be"; photo docs/v53AiJMQ.jpeg,
     git-ignored, may be a real plan: never sent to the AI, never in tests, layout only, NOT a fixed layout):
     3-line person block (name / qualification / contract), "Soll / Saldo VM", days 1-31 with code and small marks
     (FW, AB, PA, star), "Ist / Saldo" at the end; "Seite 2/10"; holidays "Fe". A photo can cut a part off: a
     number not found -> null -> no hours check for that row, note for the PDL.
     ("ppr" was my misreading of the user's message: dropped.)
     Built 2026-12-17 (PeopleAgent, not wired yet), prompt as above.
  C) GridAgent (after A). Input: all pictures + the code list from A + the home's codes.
     Prompt: "Read the day grid. month = the plan's month YYYY-MM if written; daysInHeader = number of day columns
     you see; holidays = days the header marks as holiday. For each person row: rowName as written, then one
     entry per day with something written. code exactly as written; if you cannot read it for sure: code = null,
     unclear = true, seen = what you can see. marks = small extra text in the cell (station, FW). Leave out empty
     days. The code list is only a reading help: write what you see, also codes not in the list."
     Schema: { month: string|null, daysInHeader: int, holidays: [int], rows: [ { row: int, rowName: string,
       days: [ { day: int, code: string|null, unclear: bool, seen: string|null, marks: [string] } ] } ],
       problems: [string] }
     Built 2026-12-17 (GridAgent incl. reRead for E, not wired yet). Technical choice: a cell the AI marks
     unclear never keeps a code, even if the AI gave one ("never guess"); daysInHeader may be null.
  D) Checker (code, no AI): rowName matches a name from B (exact, else "check me"); daysInHeader = days of the
     month; every code in A's legend or the home's codes; hours from codes x legend vs printed Ist (and Soll
     where it applies) -> mismatch = row "check me" with the reason.
     Checker answers from the user 2026-12-17: (1) hours from the codes must match the printed Ist exactly
     (no tolerance). (2) A code used in the plan that the legend does not explain (and the home does not know):
     ask the PDL (as today's question dialog). (3) Urlaub "is 24 hours": the whole day is Urlaub; Urlaub counts on its
     own as Urlaub days, not as hours (user 2026-12-17): adds 0 h to the hours check, the checker counts the
     Urlaub days separately. Urlaub = holidays; it neither adds nor removes hours.
     (4) Marks too (user 2026-12-17): every code AND every small mark of the plan (station like AB, meeting like FW,
     ...) is explained in the document's legend; the AI understands it and suggests it as a shift code (the PDL
     confirms). Not explained -> ask the PDL. A code or mark adds only the hours the legend gives it; many have no
     link with hours (0 h).
     Resulting design (technical, follows from (1)-(4)): legend kinds WORK, HOLIDAY (Urlaub, new), ABSENCE (other
     away), FREE, MARK (new: station, meeting, other mark). HOLIDAY -> category ABWESEND, blocks the day, saved
     WITHOUT hours even if the legend prints some (adds 0, like Ist in the app = sum of the codes' hours); MARK ->
     shift code kind MARKER, hours as the legend gives (usually none). Hours check: sum of the hours of the day
     codes and the marks (legend or home codes), no hours = 0, HOLIDAY = 0; must equal the printed Ist; Urlaub days
     counted separately per person and shown.
     Built 2026-12-18 (legend kinds): LegendAgent asks WORK, HOLIDAY, ABSENCE, FREE, MARK; LegendCodeCheck: HOLIDAY ->
     ABWESEND, blocks the day, hours dropped; MARK -> MARKER, does not block the day, hours as in the legend. Technical
     choice: hours the PDL types for a HOLIDAY code at approval are ignored too. The checker (D) is not built yet.
     Confirmed by user 2026-12-18: "Urlaub is a free day, it will not count as hours" (so the PDL's hours for a HOLIDAY
     code are ignored as built; 0 h in the hours check).
     Soll in the checker (user 2026-12-18): the code hours are compared ONLY with the printed Ist (different = row
     "check me"). Soll is used only in the formula check Saldo = Saldo VM + Ist - Soll. Never mark a row because Ist
     differs from Soll.
     Built 2026-12-18 (PlanChecker = D, not wired yet). Technical choices (user may change): the document's legend
     wins over a home code of the same name (the printed Ist was made from it); a row with an unknown, unclear or
     unreadable-hours code gets no Ist check (it cannot be summed; the PDL sees the reason); the Saldo formula is
     checked only when all four numbers are printed, a mismatch is "check me" without a re-read hint (re-reading the
     grid cannot fix printed numbers); names match exactly (only spaces normalised). TO CONFIRM: how Urlaub is
     recognised among the home's existing codes (the wiring passes a holiday flag per home code).
  E) GridAgent again, only for "check me" rows, same schema, only those rows. Extra prompt line: "Re-read only
     these rows. Hint: <reason from D, e.g. 'Ist 120,00 printed, codes give 112,50' or 'day 31 missing'>."
     The hint never contains a value to write. Max one re-read per row; still wrong -> stays "check me" for the PDL.
  Config per agent: app.ai.agents.{legend,people,grid}.{model, timeoutSeconds 60, maxRetries 1}; model default =
  GEMINI_MODEL for all.
  Built 2026-12-17: LLM client part of 4 (agent config, retries, AI_TIMEOUT/AI_QUOTA/AI_UNAVAILABLE). Technical
  choices: config prefix dienstplan.ai.agents (the app's existing prefix, not app.ai), 2 s short wait, the
  existing one-call reader is agent "plan" with 300 s timeout (a whole month in 60 s often fails).
  Confirmed by user 2026-12-17: every agent gets all pages/pictures, no splitter call (saves one AI call per
  import on the free tier); each prompt says which part to read. Splitter or text search for "Legende" later.

## 2026-12-20

- GitHub repo is PUBLIC (user 2026-12-20). Replaces "GitHub repo stays private" (2026-12-13), which was wrong
  (kept above as written). Consequences: never commit secrets, real names, real plans or real photos; dev
  passwords (devpassword123, admin123, test123) are public, DEV ONLY, never reused anywhere; anything once
  committed stays in the git history even after deletion. History check 2026-12-20 (full clone, all branches,
  212 commits): no real API key (only empty "# ANTHROPIC_API_KEY=" / "# GEMINI_API_KEY=" placeholders), no
  .env, application-dev.yml, shift-codes.csv, xlsx or photo ever committed.
- Urlaub (answers the TO CONFIRM of the checker D, user 2026-12-20): Urlaub = vacation and is the ONLY free-day type
  counted (as Urlaub days, 0 h). Other free-day types (frei, WF, ...) are explained in the document's legend, the AI
  suggests them as shift codes (kind FREE) and the PDL adds them, but they are NOT counted for now. This is what
  is built (kinds HOLIDAY and FREE stay separate).
- Home codes and Urlaub (user 2026-12-20): "codes are added from the document, there are no codes in the
  database" (homes start empty). So Urlaub is recognised from the document's legend (kind HOLIDAY). Technical
  choice for the wiring: home codes pass holiday = false (no Urlaub flag on saved codes for now). TO CONFIRM later:
  a later plan without a legend would then not count Urlaub days from the saved codes.
- Dev reset of one home (answers the TO CONFIRM of 2026-12-17, user 2026-12-20): reset means reset everything of
  the home, as built (also rule rows, learned layouts, Soll formulas). Logins and the audit log are still kept
  (TO CONFIRM, see the answer of 2026-12-20).
- New wish (user 2026-12-20, not built): more reset buttons, one per kind of data (reset employees, reset shifts,
  ... any table). Open: dev only or also in production, which role, and which tables.
- Answers on reset (user 2026-12-20): the audit log is NEVER deleted by any reset (also not by "reset everything").
  Reset buttons only for the roles PDL and ADMIN, each asks "Sind Sie sicher?" before deleting. Technical
  choices (TO CONFIRM): a reset only touches the user's own home; logins (Keycloak) are kept; every reset is
  written to the audit log; which tables get a button is listed before building.
- Agents wired into the photo/PDF import (user 2026-12-20 "start connecting the agents"). Built as decided (A + B
  at the same time, then C, D, E at most once). Technical choices, TO CONFIRM:
  (1) setting dienstplan.ai.reader / AI_READER: agents (default) or plan (the old one-call reader kept as a fallback
  for a busy free tier: 1 AI call instead of 3-4); (2) grid agent timeout 300 s like "plan" (60 s is too short for a
  whole month); (3) if A, B or C fails the whole reading fails with its message, no partial result; if only the
  re-read E fails, the first reading is kept with a note; (4) a grid row that matches no person is kept as a person
  (PDL sees "passt zu keiner gelesenen Person") instead of being dropped; (5) an unclear cell is imported without a
  code (only its marks), the PDL sees "nicht sicher lesbar"; (6) every checker reason is a warning "Bitte prüfen"
  and does not block the import (the PDL decides). Not built yet: B's staff group in the preview (setup screen,
  part 3), daily AI call limit (part 4), "Erneut versuchen" continuing from the saved state (part 4).

