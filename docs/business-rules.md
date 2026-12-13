# Business rules (as they stand now)

The final rules only, without history. Why and when each was decided: docs/decisions.md. How it is built:
docs/backend-state.md. Moved from CLAUDE.md "Business constraints" on 2026-12-12.

## Privacy and law
- GDPR: employee data only, no health data. Absences stored as "abwesend", never with a reason.
  Exception: the legend code Kal "Krank außerhalb Lfz" is loaded as in the plan file's legend; the PDL assigns it when a colleague
  is sick.
- No money: the app never stores salaries or hourly rates. Payroll and paying out plus hours are done outside the app.
- ArbZG: 11 h rest and 10 h per day are hard rules, on by default. The PDL may change the numbers and turn them off;
  the settings page shows the legal value next to them.

## Employees: title, group, active dates
- Title is free text ("Krankenschwester/Krankenpfleger", anything), set by the PDL or read from the export. Display
  only; the rules never read it.
- Group is one fixed choice the PDL picks per person (also when creating a person): FACHKRAFT, HELFER, AZUBI,
  VERWALTUNG, SONSTIGE. The rules use only the group. SONSTIGE (people who run events and activities) and VERWALTUNG
  are never counted for care shifts, and need no extra message. Missing group = "Gruppe fehlt", to be set by PDL;
  never guessed from the title.
- Usually PDL, stellv. PDL, WBL, Pflegefachkraft = Fachkraft; Pflegehilfskraft = Helfer.
- A Fachkraft may fill a Helfer slot, not the reverse.
- Two dates per person: "Aktiv ab" and optional "Aktiv bis"; "active" is always worked out from the dates
  (Deaktivieren = Aktiv bis today), no separate switch. Used for future months, the rule check and the planner. A
  month where the person starts or leaves mid-month shows the row with the days outside greyed out (no entry
  possible); a shift on such a day is a HARD violation. The weekend rule is checked as usual for the whole month.

## Staffing count
- Azubi counts as Helfer by default (PDL can turn it off); never as Fachkraft. Azubi may work every code open to
  Helfer (Azubi = Helfer).
- The code decides how a Fachkraft counts: on a code open to Fachkräfte she counts as Fachkraft; on a Helfer code (PDL
  set "who may work it" without FACHKRAFT, e.g. N) she counts as Helfer. Not set yet = group.
- Missing group on a care shift is reported ("Gruppe fehlt – bitte festlegen"), because the person counts for nothing.
- Verwaltung codes (A1, ...) never count, even for a Fachkraft. But when a shift lacks a Fachkraft, the violation gets
  a hint naming Fachkräfte in Verwaltung that day ("Als Fachkraft einsetzen?"); PDL decides.

## Stations and staffing numbers
- What the code calls "building" is shown to the PDL as "Station". A home has one or more stations (name + short code
  as in plan cells, e.g. AB), from the Excel or added by the PDL.
- Per station and shift the PDL sets minimum and "better" numbers of Fachkräfte and Helfer, the same every day (no
  weekday/weekend numbers). Below minimum = hard; below "better" = soft. Extra Fachkräfte fill Helfer places.
- Staffing numbers have a valid-from date: old plans are always checked with the numbers valid then, never changed.
- If the Excel has only station names, the app asks the PDL for the numbers ("Besetzung fehlt").
- Suggestion from imports: per day and shift (Früh/Spät/Nacht/Geteilt) for the WHOLE home (no station split) count
  how many Fachkräfte and Helfer worked. Suggest minimum = lowest count seen (hard), "better" = highest count seen
  (soft, being 1-2 below is fine). PDL confirms.
- Min Fachkraft is never broken.
- Working in a station the person may not work in is a hard rule (ALLOWED_BUILDING; allowed = home station + stations
  the PDL added). A person without any station is not checked. "Stay in home station" is a soft planner rule.

## Shift codes
- Shift hours come from the legend of the plan file and are never recalculated.
- "Bezahlte Stunden" on a shift code = hours the shift counts as work time (not money).
- "Who may work it" (allowed qualifications) and "which station" are set by the PDL, only for codes where people
  work. Absences and marks (categories ABWESEND, MARKER) never need them.

## Fixed entries and Wunschfrei
- Per shift code the PDL sets "Ganzer Tag – kein Dienst daneben" (blocksDay; default yes for ABWESEND, SCHULE and
  WF). UR/Kal + shift, Schule day + shift and WF + shift = hard violation; FW + shift is allowed (FW starts with no).
- Wunschfrei = legend code WF "Wunsch Frei" (MARKER). The PDL enters it in the plan like Urlaub; it is HARD like
  Urlaub/Krank: no shift that day, locked, the planner never changes it. It is a fixed entry, not a weight.
- The planner never changes locked cells.

## "Kann nur" / "lieber"
- Learned per person from the care shifts (Früh/Spät/Nacht/Geteilt) of ALL imported months together, recalculated
  after each import.
- The fewest kinds that together reach >= 80% -> suggestion "kann nur <kinds>" (type ONLY, hard once confirmed);
  otherwise the fewest kinds reaching >= 70% -> "lieber <kinds>" (type LIKES, soft); below that no suggestion.
  Example: 50% Früh + 50% Spät -> "kann nur Früh, Spät". All four kinds = no restriction, no row. The PDL can change
  80 and 70 (rule settings).
- minShifts: the PDL enters it, or the app suggests it from the imports = average number of care shifts per person per
  imported month; shown as "Vorschlag aus Import: X Schichten – bitte bestätigen" until the PDL confirms.
- Every suggestion needs the PDL to confirm; confirmed rows are never touched by learning; unconfirmed rows are
  replaced or removed on recalculation.
- Unconfirmed "kann nur" -> rule check asks "Bitte bestätigen"; confirmed -> hard, but may be broken only as the very
  last option when nothing else is possible: shown last with a clear warning, the PDL decides.
- "Lieber" is NOT reported by the rule check; shown on the employee page and used by the planner only.

## Weekends
- HARD rule per care worker and month: at least N free weekends AND at least M worked weekends; PDL sets N and M;
  without PDL input everyone gets the chance to work and to be free (default N=1, M=1).

## Rule templates
- The catalogue stays fixed, but the PDL adds rules from templates as often as she wants, for everybody or one person,
  hard or soft, own numbers: MAX_DAYS_IN_ROW (suggest 6), MAX_NIGHTS_IN_ROW (4), MAX_WEEKENDS_PER_MONTH (2),
  NEVER_ON_WEEKDAYS, NOT_NEXT_DAY (after shift X not Y), FREE_DAYS_AFTER_NIGHTS. Weights always set by the PDL.
- MAX_WEEKENDS_PER_MONTH counts worked Saturdays and worked Sundays separately, each day in its own month.
- Free days after nights: the day the last night ends counts as free if no shift starts on it.

## Contracts and monthly hours balance
- Contract hours per person (e.g. "27,00 Std./Woche") are learned from the plan file (M3),
  never guessed. Contract name is free text (PDL or export); hours stored as written with period
  WOCHE or JAHR ("104,00 Std./Jahr"), never recalculated.
- Per person and month (as on the "Gesamtplanung" print of the standard layout): contract hours, Soll (hours to work this month),
  Saldo VM (balance from last month), Ist (planned hours) and Saldo.
- Ist = sum of the legend hours of all the person's shifts in the month.
- Saldo = Saldo VM + Ist - Soll. Balances carry over month to month.
- The Excel is uploaded ONCE (onboarding, some past months). The app keeps all data (codes, employees, contracts,
  groups, stations, plans) and plans every later month itself; no new Excel.
- Imported months keep Soll and Saldo VM as read, never calculated.
- New months: Soll is calculated with a formula LEARNED from the imported months (plain formulas from contract hours
  and the month's days; the one matching the imported Soll values is shown to the PDL, PDL confirms; no match = PDL
  enters Soll). Saldo VM of a new month = Saldo of the month before.
- The planner aims for Ist close to Soll, taking Saldo VM into account, and shows the new Saldo. In the rule
  catalogue: a soft rule "monthly hours close to Soll", allowed deviation set by the PDL.

## Import
- Homes upload different Excel types (standard layout variants, other programs, hand-made plans); the app must handle all of
  them. What it cannot read or understand, it ASKS the PDL about (which column/row is the name, days, code, station,
  contract, Soll...; unknown values), never guesses silently. A layout the PDL mapped once is saved automatically with
  a default name and remembered for the next file of the same kind.
- A cell the app cannot read (only a colour, unknown text) counts as FREI by default AND the preview asks the PDL
  about it (keep frei or set a code).
- One month per file/import.
- A file may have no stations: import and plan suggestions work without station; the plan row always has the station
  cell next to the name, left empty when unknown, and the PDL can fill it in by hand there.
- Flow: upload -> preview with questions -> import, then rule check. The PDL answers every preview question in the
  import dialog:
  - Person new or similar: pick the existing person, create a new one, or skip (skipped people's shifts are not
    imported; the report says so). Matching a similar name: the dialog also asks "take the file's contract or keep?"
    if the contracts differ; nothing happens silently.
  - Shifts outside the person's Aktiv ab/bis: the preview asks the PDL (extend the person's dates or skip those
    shifts). New people from the file are active from the 1st of the month.
  - Unknown shift code: define it in the dialog (name, times, paid hours, type) or skip (cells stay empty). A code
    defined in the dialog is valid from the 1st of the imported month; for a retired code this is a new version, old
    versions stay unchanged.
  - New person's home station: the PDL picks (hint: most used in the plan) or leaves it empty.
  - Contract hours missing: the PDL enters them or chooses "später" (Vertrag fehlt). A new contract from the file is
    named as written in the Excel ("27,00 Std./Woche") and starts on the 1st of the imported month (PDL may rename).
  - A file cell that differs from an app entry (ENTRY_CONFLICT): one card per day, plus per person one button "Alle
    App-Einträge behalten" / "Alle aus der Datei übernehmen"; single days can still be changed afterwards.

## Planning a month
- The PDL picks ANY month and year (month/year picker); a month without a plan shows all active employees and its plan
  is created automatically on the first entry.
- She selects days for a person and picks a code (e.g. Urlaub, WF); stored as locked entries, used by the rule check
  and the planner. Allowed: PDL and anyone the PDL gives the permission ("Plan bearbeiten") to.
- A future month shows only days and all employee names. No rule check on such a month; the rules run when the plan is
  generated around what is already entered.
- Three plans = top 3 by score.

## Ersatz finden ranking
- "Kann nur" emergency candidates last; then whoever closes the Fachkraft/staffing gap; then fewest soft penalties
  (× PDL weight); then Saldo closest to 0; then name.

## Roles
- WBL (Wohnbereichsleitung) sees the whole home (no WBL->station link yet); edits the plan only with "Plan
  bearbeiten" from the PDL. Plan suggestions, Übernehmen and Ersatz finden stay with the PDL.
