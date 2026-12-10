package de.dienstplan.schedules;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/** Saved plans, read-only, on a real PostgreSQL with row-level security. Invented test data. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ScheduleApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000006a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000006a2");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000006a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000006b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID anna;
    UUID bert;
    UUID f6;
    UUID ur;
    UUID schedule;

    @BeforeEach
    void monthWithTwoPeople() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Plan Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Plan Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER'), (?, ?, 'PDL')",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A, homeB, PDL_B);
        UUID altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        anna = db.queryForObject("INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, 'Test, Anna', 'FACHKRAFT', ?) RETURNING id",
                UUID.class, homeA, altbau);
        bert = db.queryForObject("INSERT INTO employee (home_id, name) VALUES (?, 'Test, Bert') RETURNING id", UUID.class, homeA);
        db.update("INSERT INTO employee (home_id, name) VALUES (?, 'Test, Nicht im Plan')", homeA);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, active, valid_from)
                VALUES (?, ?, ?, ?, ?, ?::time, ?::time, ?::numeric, ?, ?, true, DATE '2000-01-01') RETURNING id""";
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Test Früh", "FRUEH", "MAIN", "06:15", "13:45", "7.00", true, false);
        ur = db.queryForObject(code, UUID.class, homeA, "UR", "Test Urlaub", "ABWESEND", "MAIN", null, null, null, false, true);
        schedule = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-02-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-01-01', 'CHOSEN')", homeA);
        String entry = "INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source) VALUES (?, ?, ?, ?::date, ?, ?, ?, 'IMPORT')";
        db.update(entry, homeA, schedule, anna, "2027-02-01", f6, altbau, false);
        db.update(entry, homeA, schedule, anna, "2027-02-02", ur, null, true);
        db.update(entry, homeA, schedule, bert, "2027-02-01", f6, null, false);
        db.update("INSERT INTO month_balance (home_id, employee_id, month, soll_hours, ist_hours, saldo, saldo_vm) VALUES (?, ?, DATE '2027-02-01', 160, 7, -150.5, 2.5)",
                homeA, anna);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"month_balance", "assignment", "schedule", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void listsMonthsNewestFirst() throws Exception {
        as(WBL_A, "WBL", "/api/schedules")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].month", contains("2027-02", "2027-01")))
                .andExpect(jsonPath("$[0].scheduleId").value(schedule.toString()))
                .andExpect(jsonPath("$[0].status").value("CHOSEN"))
                .andExpect(jsonPath("$[0].people").value(2))
                .andExpect(jsonPath("$[0].entries").value(3))
                .andExpect(jsonPath("$[1].entries").value(0));
        as(PDL_B, "PDL", "/api/schedules").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void monthShowsPeopleWithEntriesAndBalance() throws Exception {
        as(PDL_A, "PDL", "/api/schedules/2027-02")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.days", hasSize(28)))
                .andExpect(jsonPath("$.days[0]").value("2027-02-01"))
                .andExpect(jsonPath("$.people[*].name", contains("Test, Anna", "Test, Bert")))
                .andExpect(jsonPath("$.people[0].group").value("FACHKRAFT"))
                .andExpect(jsonPath("$.people[0].homeStationCode").value("AB"))
                .andExpect(jsonPath("$.people[0].balance.soll").value(160))
                .andExpect(jsonPath("$.people[0].balance.saldoVm").value(2.5))
                .andExpect(jsonPath("$.people[0].balance.saldo").value(-150.5))
                .andExpect(jsonPath("$.people[0].entries[*].code", contains("F6", "UR")))
                .andExpect(jsonPath("$.people[0].entries[0].start").value("06:15"))
                .andExpect(jsonPath("$.people[0].entries[0].end").value("13:45"))
                .andExpect(jsonPath("$.people[0].entries[0].hours").value("7.00"))
                .andExpect(jsonPath("$.people[0].entries[0].category").value("FRUEH"))
                .andExpect(jsonPath("$.people[0].entries[0].stationCode").value("AB"))
                .andExpect(jsonPath("$.people[0].entries[1].locked").value(true))
                .andExpect(jsonPath("$.people[0].entries[1].start").doesNotExist())
                .andExpect(jsonPath("$.people[1].group").doesNotExist())
                // nothing read from the import: calculated by the app, Ist = hours of the entries, no formula = no Soll
                .andExpect(jsonPath("$.people[1].balance.calculated").value(true))
                .andExpect(jsonPath("$.people[1].balance.ist").value(7.0))
                .andExpect(jsonPath("$.people[1].balance.soll").doesNotExist())
                .andExpect(jsonPath("$.people[1].balance.saldo").doesNotExist());
    }

    @Test
    void readableErrorsAndAccess() throws Exception {
        as(PDL_A, "PDL", "/api/schedules/2027-03")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für März 2027 gibt es keinen Plan"));
        as(PDL_A, "PDL", "/api/schedules/Februar")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("month"));
        as(PDL_B, "PDL", "/api/schedules/2027-02").andExpect(status().isNotFound()); // other home
        as(MITARBEITER_A, "MITARBEITER", "/api/schedules").andExpect(status().isForbidden());
        mvc.perform(get("/api/schedules")).andExpect(status().isUnauthorized());
    }

    private ResultActions as(UUID user, String role, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
