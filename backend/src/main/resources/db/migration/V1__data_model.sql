-- V1: the 14 tables of the data model (project plan, chapter 8).
--
-- Rules for every table:
--  * home_id on every table except home (multi-tenant). Row-level security follows in V2.
--  * Links to other tables include home_id: FOREIGN KEY (home_id, x_id) REFERENCES x (home_id, id).
--    So a row can never point to another home's data, even by mistake.
--  * Nothing medical. An absence is a shift code of category ABWESEND, never with a reason.
--
-- Released scripts are never edited. Changes go into a new script (V2, V3, ...).

-- One row per care home (tenant).
CREATE TABLE home (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name       text        NOT NULL,
    address    text,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Altbau (AB), Neubau (NB), ...
CREATE TABLE building (
    id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id uuid        NOT NULL REFERENCES home (id),
    code    varchar(10) NOT NULL,
    name    text        NOT NULL,
    UNIQUE (home_id, code),
    UNIQUE (home_id, id)
);

-- Never deleted, only set inactive.
CREATE TABLE employee (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id          uuid        NOT NULL REFERENCES home (id),
    name             text        NOT NULL,
    qualification    varchar(20) NOT NULL CHECK (qualification IN
                         ('PDL', 'STELLV_PDL', 'WBL', 'PFLEGEFACHKRAFT', 'PFLEGEHILFSKRAFT', 'AZUBI')),
    home_building_id uuid,
    active           boolean     NOT NULL DEFAULT true,
    UNIQUE (home_id, id),
    FOREIGN KEY (home_id, home_building_id) REFERENCES building (home_id, id)
);

-- Buildings where someone may also work (besides the home building).
CREATE TABLE employee_building (
    home_id     uuid NOT NULL REFERENCES home (id),
    employee_id uuid NOT NULL,
    building_id uuid NOT NULL,
    PRIMARY KEY (employee_id, building_id),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id),
    FOREIGN KEY (home_id, building_id) REFERENCES building (home_id, id)
);

-- A change of contract gets a new row with a new valid_from.
CREATE TABLE contract (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id      uuid         NOT NULL REFERENCES home (id),
    employee_id  uuid         NOT NULL,
    type         varchar(20)  NOT NULL CHECK (type IN ('VOLLZEIT', 'TEILZEIT', 'MINIJOB', 'AUSBILDUNG')),
    weekly_hours numeric(4, 2) NOT NULL CHECK (weekly_hours > 0 AND weekly_hours <= 60),
    valid_from   date         NOT NULL,
    valid_to     date,
    CHECK (valid_to IS NULL OR valid_to >= valid_from),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id)
);
CREATE INDEX contract_employee_idx ON contract (employee_id, valid_from);

-- e.g. LIKES 'SPAET' (soft) or ONLY 'not before 08:00' (hard).
CREATE TABLE preference (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id     uuid        NOT NULL REFERENCES home (id),
    employee_id uuid        NOT NULL,
    type        varchar(20) NOT NULL CHECK (type IN ('LIKES', 'ONLY')),
    value       text        NOT NULL,
    strength    varchar(4)  NOT NULL CHECK (strength IN ('HARD', 'SOFT')),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id)
);

-- One line of the legend. Hours as written in the legend, never recalculated.
-- A changed code gets a new row with a new valid_from; a retired code gets valid_to, never deleted.
CREATE TABLE shift_code (
    id                     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id                uuid        NOT NULL REFERENCES home (id),
    code                   varchar(10) NOT NULL,
    label                  text        NOT NULL,
    category               varchar(12) NOT NULL CHECK (category IN
                               ('FRUEH', 'SPAET', 'NACHT', 'GETEILT', 'VERWALTUNG', 'SCHULE', 'ABWESEND', 'MARKER')),
    kind                   varchar(6)  NOT NULL CHECK (kind IN ('MAIN', 'MARKER')),
    start_time             time,
    end_time               time,
    break_min              integer     NOT NULL DEFAULT 0 CHECK (break_min >= 0),
    hours                  numeric(4, 2) CHECK (hours >= 0),       -- NULL = the worker's daily target (Urlaub)
    counts_for_care        boolean     NOT NULL DEFAULT false,     -- A1, AD, QB ... do not count for staffing
    allowed_qualifications text[]      NOT NULL DEFAULT ARRAY ['FACHKRAFT', 'HELFER', 'AZUBI']
                               CHECK (allowed_qualifications <@ ARRAY ['FACHKRAFT', 'HELFER', 'AZUBI']),
    locked                 boolean     NOT NULL DEFAULT false,     -- fixed entry: Urlaub, Schule, Fortbildung
    building_id            uuid,                                   -- NULL = any building
    valid_from             date        NOT NULL,
    valid_to               date,
    CHECK ((start_time IS NULL) = (end_time IS NULL)),
    CHECK (valid_to IS NULL OR valid_to >= valid_from),
    UNIQUE (home_id, code, valid_from),
    UNIQUE (home_id, id),
    FOREIGN KEY (home_id, building_id) REFERENCES building (home_id, id)
);

-- Minimum staffing per building, weekday and shift. building_id NULL = all buildings together (night).
CREATE TABLE requirement (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id       uuid        NOT NULL REFERENCES home (id),
    building_id   uuid,
    weekday       smallint    NOT NULL CHECK (weekday BETWEEN 1 AND 7),  -- ISO: 1 = Monday, 7 = Sunday
    category      varchar(12) NOT NULL CHECK (category IN ('FRUEH', 'SPAET', 'NACHT', 'GETEILT')),
    min_total     smallint    NOT NULL CHECK (min_total >= 0),
    min_fachkraft smallint    NOT NULL DEFAULT 0 CHECK (min_fachkraft >= 0 AND min_fachkraft <= min_total),
    UNIQUE NULLS NOT DISTINCT (home_id, building_id, weekday, category),
    FOREIGN KEY (home_id, building_id) REFERENCES building (home_id, id)
);

-- The home's settings for the fixed rule catalogue ("rules are data, not code").
CREATE TABLE rule (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id    uuid        NOT NULL REFERENCES home (id),
    type       varchar(40) NOT NULL,                      -- rule type from the catalogue (checked in code, M2)
    params     jsonb       NOT NULL DEFAULT '{}',
    strength   varchar(4)  NOT NULL CHECK (strength IN ('HARD', 'SOFT')),
    weight     smallint    CHECK (weight BETWEEN 1 AND 5),
    valid_from date        NOT NULL,
    valid_to   date,
    active     boolean     NOT NULL DEFAULT true,
    CHECK (strength = 'HARD' OR weight IS NOT NULL),       -- a soft rule needs a weight
    CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

-- A monthly plan: the imported draft, a suggestion (variant 1-3) or the chosen one.
CREATE TABLE schedule (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id    uuid        NOT NULL REFERENCES home (id),
    month      date        NOT NULL CHECK (EXTRACT(DAY FROM month) = 1),  -- first day of the month
    variant    smallint    NOT NULL DEFAULT 0 CHECK (variant >= 0),
    status     varchar(10) NOT NULL CHECK (status IN ('DRAFT', 'SUGGESTION', 'CHOSEN')),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (home_id, id)
);

-- One cell of a plan: who works which code on which day, and where.
CREATE TABLE assignment (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id       uuid       NOT NULL REFERENCES home (id),
    schedule_id   uuid       NOT NULL,
    employee_id   uuid       NOT NULL,
    date          date       NOT NULL,
    shift_code_id uuid       NOT NULL,
    building_id   uuid,
    locked        boolean    NOT NULL DEFAULT false,
    source        varchar(6) NOT NULL CHECK (source IN ('IMPORT', 'WISH', 'SOLVER', 'MANUAL')),
    UNIQUE (schedule_id, employee_id, date),
    FOREIGN KEY (home_id, schedule_id) REFERENCES schedule (home_id, id) ON DELETE CASCADE,
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id),
    FOREIGN KEY (home_id, shift_code_id) REFERENCES shift_code (home_id, id),
    FOREIGN KEY (home_id, building_id) REFERENCES building (home_id, id)
);
CREATE INDEX assignment_employee_date_idx ON assignment (employee_id, date);

-- Soll / Ist / Saldo per person and month, carried over from the import.
CREATE TABLE month_balance (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id     uuid          NOT NULL REFERENCES home (id),
    employee_id uuid          NOT NULL,
    month       date          NOT NULL CHECK (EXTRACT(DAY FROM month) = 1),
    soll_hours  numeric(6, 2) NOT NULL,
    ist_hours   numeric(6, 2) NOT NULL,
    saldo       numeric(7, 2) NOT NULL,
    UNIQUE (employee_id, month),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id)
);

-- Login account of a home's user. Roles themselves live in Keycloak; role here mirrors it for the home.
-- employee_id links a Mitarbeiter/WBL to their own employee row (own shifts, own building).
CREATE TABLE app_user (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id     uuid        NOT NULL REFERENCES home (id),
    keycloak_id uuid        NOT NULL UNIQUE,                -- "sub" claim of the Keycloak token
    role        varchar(12) NOT NULL CHECK (role IN ('PDL', 'WBL', 'MITARBEITER')),
    employee_id uuid,
    created_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (home_id, id),
    FOREIGN KEY (home_id, employee_id) REFERENCES employee (home_id, id)
);

-- Who changed what, and when. Append only.
CREATE TABLE audit_log (
    id        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    home_id   uuid        NOT NULL REFERENCES home (id),
    user_id   uuid,                                          -- NULL = system (e.g. import job)
    action    varchar(20) NOT NULL,
    entity    varchar(40) NOT NULL,
    entity_id uuid,
    before    jsonb,
    after     jsonb,
    at        timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (home_id, user_id) REFERENCES app_user (home_id, id)
);
CREATE INDEX audit_log_home_at_idx ON audit_log (home_id, at);
