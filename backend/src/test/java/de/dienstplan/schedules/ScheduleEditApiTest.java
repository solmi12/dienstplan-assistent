package de.dienstplan.schedules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Opening and editing month plans (M5 step 2) on a real PostgreSQL. Invented people; F6 / UR as in the legend. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ScheduleEditApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000008a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000008a2");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000008b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID altbau;
    UUID neubau;
    UUID anna;
    UUID ina;
    UUID f6;
    UUID ur;
    UUID qb;
    UUID february;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Bearbeiten Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Bearbeiten Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeB, PDL_B);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        neubau = db.queryForObject("INSERT INTO building (home_id, code, name, active) VALUES (?, 'NB', 'Neubau', false) RETURNING id", UUID.class, homeA);
        anna = db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, 'Test, Anna', 'FACHKRAFT', ?) RETURNING id",
                UUID.class, homeA, altbau);
        ina = db.queryForObject("INSERT INTO employee (home_id, name, active_until) VALUES (?, 'Inaktiv, Ina', DATE '2025-12-31') RETURNING id", UUID.class, homeA);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?::numeric, ?, ?, ?, ?, DATE '2000-01-01') RETURNING id""";
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Frühdienst", "FRUEH", "06:15", "13:45", "7.00", true, false, false, true);
        ur = db.queryForObject(code, UUID.class, homeA, "UR", "Urlaub (GW)", "ABWESEND", "08:00", "08:00", null, false, true, true, true);
        qb = db.queryForObject(code, UUID.class, homeA, "QB", "Qualitätsbeauftragter", "VERWALTUNG", "07:30", "13:30", "6.00", false, false, false, false);
        february = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-02-01', ?, ?, false, 'IMPORT')""", homeA, february, anna, f6, altbau);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- open a month ----

    @Test
    void pdlOpensAnEmptyMonthBeforeTheImport() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("{\"month\":\"2027-03\"}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.status").value("PLANNING"))
                .andExpect(jsonPath("$.days", hasSize(31)))
                // every active employee, so the PDL can find anyone (Ina is inactive)
                .andExpect(jsonPath("$.people[*].name", contains("Test, Anna")))
                .andExpect(jsonPath("$.people[0].entries", hasSize(0)))
                .andExpect(jsonPath("$.people[0].balance.calculated").value(true))
                .andExpect(jsonPath("$.people[0].balance.ist").value(0))
                .andExpect(jsonPath("$.people[0].balance.soll").doesNotExist());
        // an inactive person with an entry in the month is still shown
        UUID march = db.queryForObject("SELECT id FROM schedule WHERE home_id = ? AND month = DATE '2027-03-01'", UUID.class, homeA);
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source) VALUES (?, ?, ?, DATE '2027-03-02', ?, true, 'MANUAL')",
                homeA, march, ina, ur);
        mvc.perform(as(PDL_A, "PDL", get("/api/schedules/2027-03")))
                .andExpect(jsonPath("$.people[*].name", contains("Inaktiv, Ina", "Test, Anna")));
        // an imported month keeps showing only people with entries or a balance
        db.update("INSERT INTO employee (home_id, name) VALUES (?, 'Ohne, Eintrag')", homeA);
        mvc.perform(as(PDL_A, "PDL", get("/api/schedules/2027-02")))
                .andExpect(jsonPath("$.people[*].name", contains("Test, Anna")));
        mvc.perform(as(WBL_A, "WBL", get("/api/schedules")))
                .andExpect(jsonPath("$[*].month", contains("2027-03", "2027-02")))
                .andExpect(jsonPath("$[*].status", contains("PLANNING", "CHOSEN")));
        mvc.perform(as(PDL_A, "PDL", get("/api/schedules/2027-02"))).andExpect(jsonPath("$.status").value("CHOSEN"));
    }

    @Test
    void monthWithAPlanCannotBeOpenedAgain() throws Exception {
        open("2027-03");
        open("2027-03").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Für März 2027 gibt es schon einen Plan"));
        open("2027-02").andExpect(status().isConflict());
        open("März").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("month"));
    }

    @Test
    void twoRequestsOpeningTheSameMonthAtOnceGiveOnePlan() throws Exception {
        // the frontend opens a month on its first entry, so two tabs may do it at the same moment (V16)
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> openApril = () -> {
            start.await();
            return open("2027-04").andReturn().getResponse().getStatus();
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(openApril));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND month = DATE '2027-04-01'",
                Integer.class, homeA)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'schedule'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void databaseAllowsOnlyOnePlanPerMonthButKeepsDraftsAndOtherHomes() {
        String insert = "INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', ?)";
        assertThatThrownBy(() -> db.update(insert, homeA, "PLANNING")).isInstanceOf(DuplicateKeyException.class);
        db.update(insert, homeA, "DRAFT");
        db.update(insert, homeA, "SUGGESTION");
        db.update(insert, homeB, "PLANNING");
    }

    // ---- entries ----

    @Test
    void pdlEntersUrlaubAsLockedManualEntries() throws Exception {
        open("2027-03");
        entries("2027-03", anna, ur, null, "2027-03-02", "2027-03-01", "2027-03-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeId").value(anna.toString()))
                .andExpect(jsonPath("$.name").value("Test, Anna"))
                .andExpect(jsonPath("$.entries[*].date", contains("2027-03-01", "2027-03-02", "2027-03-03")))
                .andExpect(jsonPath("$.entries[*].code", contains("UR", "UR", "UR")))
                .andExpect(jsonPath("$.entries[0].locked").value(true))
                .andExpect(jsonPath("$.entries[0].stationCode").doesNotExist());
        assertThat(db.queryForList("SELECT DISTINCT source FROM assignment WHERE employee_id = ?", String.class, anna))
                .containsExactlyInAnyOrder("IMPORT", "MANUAL");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'assignment' AND action = 'UPDATE'",
                Integer.class, homeA)).isEqualTo(1);
    }

    @Test
    void farFutureMonthKeepsItsEntriesAndUsesTheCodeVersionValidThen() throws Exception {
        // the PDL may pick any month, also more than a year ahead; Urlaub is saved in exactly that month
        YearMonth far = YearMonth.now().plusMonths(15);
        YearMonth now = YearMonth.now();
        // UR changed 3 months from now: the old version ends, the new one is open-ended
        LocalDate change = now.plusMonths(3).atDay(1);
        db.update("UPDATE shift_code SET valid_to = ?::date WHERE id = ?", change.minusDays(1).toString(), ur);
        UUID urNew = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, counts_for_care,
                                        locked, blocks_day, active, valid_from)
                VALUES (?, 'UR', 'Urlaub neu', 'ABWESEND', 'MAIN', '08:00', '08:00', false, true, true, true, ?::date) RETURNING id""",
                UUID.class, homeA, change.toString());

        open(far.toString()).andExpect(status().isCreated()).andExpect(jsonPath("$.month").value(far.toString()));
        String day = far.atDay(10).toString();
        entries(far.toString(), anna, urNew, null, day)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[*].date", contains(day)))
                .andExpect(jsonPath("$.entries[0].code").value("UR"));

        assertThat(db.queryForList("""
                SELECT a.shift_code_id FROM assignment a JOIN schedule s ON s.id = a.schedule_id
                WHERE a.employee_id = ? AND s.month = ?::date""", UUID.class, anna, far.atDay(1).toString()))
                .containsExactly(urNew);
        mvc.perform(as(PDL_A, "PDL", get("/api/schedules/" + far)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLANNING"))
                .andExpect(jsonPath("$.people[?(@.name == 'Test, Anna')].entries[*].date", contains(day)));
        // the current month has nothing of it
        open(now.toString()).andExpect(status().isCreated());
        mvc.perform(as(PDL_A, "PDL", get("/api/schedules/" + now)))
                .andExpect(jsonPath("$.people[?(@.name == 'Test, Anna')].entries[*]", hasSize(0)));
    }

    @Test
    void planningMonthListsEveryoneActiveOnAtLeastOneDayWithTheirDates() throws Exception {
        // Anna leaves on 15.04.2027; Nina starts on 20.04.2027; Otto starts in May; Ina left in 2025
        db.update("UPDATE employee SET active_until = DATE '2027-04-15' WHERE id = ?", anna);
        db.update("INSERT INTO employee (home_id, name, active_from) VALUES (?, 'Neu, Nina', DATE '2027-04-20'), (?, 'Otto, Mai', DATE '2027-05-01')",
                homeA, homeA);
        open("2027-04").andExpect(status().isCreated())
                .andExpect(jsonPath("$.people[*].name", contains("Neu, Nina", "Test, Anna")))
                .andExpect(jsonPath("$.people[0].activeFrom").value("2027-04-20"))
                .andExpect(jsonPath("$.people[0].activeUntil").doesNotExist())
                .andExpect(jsonPath("$.people[1].activeUntil").value("2027-04-15"));
    }

    @Test
    void entriesOnlyBetweenTheDatesButClearingIsAlwaysAllowed() throws Exception {
        db.update("UPDATE employee SET active_until = DATE '2027-02-10' WHERE id = ?", anna);
        // one day inside, two outside: refused at those days, nothing saved
        entries("2027-02", anna, ur, null, "2027-02-10", "2027-02-11", "2027-02-12")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("dates[1]", "dates[2]")))
                .andExpect(jsonPath("$.errors[0].message").value("Test, Anna ist am 11.02.2027 nicht mehr aktiv (Aktiv bis 10.02.2027)"));
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE employee_id = ? AND source = 'MANUAL'", Integer.class, anna)).isZero();

        db.update("UPDATE employee SET active_from = DATE '2027-02-05' WHERE id = ?", anna);
        entries("2027-02", anna, ur, null, "2027-02-04")
                .andExpect(jsonPath("$.errors[0].message").value("Test, Anna ist am 04.02.2027 noch nicht aktiv (Aktiv ab 05.02.2027)"));
        // the imported F6 on 01.02. is now outside the dates: it can still be cleared
        entries("2027-02", anna, null, null, "2027-02-01").andExpect(status().isOk())
                .andExpect(jsonPath("$.entries", hasSize(0)))
                .andExpect(jsonPath("$.activeFrom").value("2027-02-05"));
    }

    @Test
    void careShiftGoesToTheHomeStationUnlessOneIsGiven() throws Exception {
        entries("2027-02", anna, f6, null, "2027-02-03").andExpect(jsonPath("$.entries[1].stationCode").value("AB"));
        entries("2027-02", anna, f6, neubau, "2027-02-04")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("buildingId"))
                .andExpect(jsonPath("$.errors[0].message").value("Station ist deaktiviert"));
    }

    @Test
    void importedEntryIsReplacedAndDaysCanBeCleared() throws Exception {
        entries("2027-02", anna, ur, null, "2027-02-01")
                .andExpect(jsonPath("$.entries[*].code", contains("UR")));
        assertThat(db.queryForObject("SELECT source FROM assignment WHERE employee_id = ? AND date = DATE '2027-02-01'",
                String.class, anna)).isEqualTo("MANUAL");

        entries("2027-02", anna, null, null, "2027-02-01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test, Anna"))
                .andExpect(jsonPath("$.entries", hasSize(0)));
    }

    @Test
    void sameEntryAgainIsNotAudited() throws Exception {
        entries("2027-02", anna, ur, null, "2027-02-05");
        entries("2027-02", anna, ur, null, "2027-02-05");
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'assignment'",
                Integer.class, homeA)).isEqualTo(1);
    }

    // ---- invalid ----

    @Test
    void problemsAreNamedPerField() throws Exception {
        entries("2027-02", ina, ur, null, "2027-02-05")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("dates[0]"))
                .andExpect(jsonPath("$.errors[0].message").value("Inaktiv, Ina ist am 05.02.2027 nicht mehr aktiv (Aktiv bis 31.12.2025)"));
        entries("2027-02", anna, UUID.randomUUID(), null, "2027-02-05")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("shiftCodeId"));
        entries("2027-02", anna, qb, null, "2027-02-05")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("dates[0]"))
                .andExpect(jsonPath("$.errors[0].message").value("QB gibt es am 05.02.2027 nicht (mehr)"));
        entries("2027-02", anna, ur, null, "2027-02-05", "2027-03-01")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("dates[1]"))
                .andExpect(jsonPath("$.errors[0].message").value("01.03.2027 liegt nicht im Februar 2027"));
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE employee_id = ? AND date = DATE '2027-02-05'",
                Integer.class, anna)).isZero(); // nothing saved when a day is wrong
        entries("2027-04", anna, ur, null, "2027-04-01")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für April 2027 gibt es keinen Plan"));
    }

    @Test
    void aMarkStaysWhenTheDaysEntryChangesAndGoesWhenTheDayIsCleared() throws Exception {
        // QB as a mark next to Anna's imported F6 on 1 February (V23)
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source, mark) VALUES (?, ?, ?, DATE '2027-02-01', ?, 'IMPORT', true)",
                homeA, february, anna, qb);

        entries("2027-02", anna, ur, null, "2027-02-01").andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[*].code", contains("UR", "QB")))
                .andExpect(jsonPath("$.entries[*].mark", contains(false, true)));

        // a mark's own code as the day's entry: it is no longer listed twice
        db.update("INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, source, mark) VALUES (?, ?, ?, DATE '2027-02-01', ?, 'IMPORT', true)",
                homeA, february, anna, f6);
        entries("2027-02", anna, f6, null, "2027-02-01").andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[*].code", contains("F6", "QB")))
                .andExpect(jsonPath("$.entries[*].mark", contains(false, true)));

        entries("2027-02", anna, null, null, "2027-02-01").andExpect(status().isOk())
                .andExpect(jsonPath("$.entries", hasSize(0)));
    }

    @Test
    void onlyThePdlEditsAndOnlyInTheOwnHome() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("{\"month\":\"2027-03\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", put("/api/schedules/2027-02/entries").contentType(MediaType.APPLICATION_JSON)
                        .content(body(anna, ur, null, "2027-02-05"))))
                .andExpect(status().isForbidden());
        mvc.perform(as(PDL_B, "PDL", put("/api/schedules/2027-02/entries").contentType(MediaType.APPLICATION_JSON)
                        .content(body(anna, ur, null, "2027-02-05"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void aWblWithPlanEditingFromThePdlMayOpenMonthsAndSetEntries() throws Exception {
        db.update("UPDATE app_user SET can_edit_plan = true WHERE keycloak_id = ?", WBL_A);
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("{\"month\":\"2027-03\"}")))
                .andExpect(status().isCreated());
        mvc.perform(as(WBL_A, "WBL", put("/api/schedules/2027-02/entries").contentType(MediaType.APPLICATION_JSON)
                        .content(body(anna, ur, null, "2027-02-05"))))
                .andExpect(status().isOk());
        // the permission belongs to the login, not to the role
        mvc.perform(as(UUID.randomUUID(), "WBL", put("/api/schedules/2027-02/entries").contentType(MediaType.APPLICATION_JSON)
                        .content(body(anna, ur, null, "2027-02-06"))))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private ResultActions open(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/schedules").contentType(MediaType.APPLICATION_JSON)
                .content("{\"month\":\"" + month + "\"}")));
    }

    private ResultActions entries(String month, UUID employee, UUID code, UUID building, String... dates) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/schedules/" + month + "/entries").contentType(MediaType.APPLICATION_JSON)
                .content(body(employee, code, building, dates))));
    }

    private static String body(UUID employee, UUID code, UUID building, String... dates) {
        String list = String.join(",", java.util.Arrays.stream(dates).map(d -> "\"" + d + "\"").toList());
        return "{\"employeeId\":\"%s\",\"dates\":[%s],\"shiftCodeId\":%s,\"buildingId\":%s}".formatted(employee, list,
                code == null ? "null" : "\"" + code + "\"", building == null ? "null" : "\"" + building + "\"");
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
