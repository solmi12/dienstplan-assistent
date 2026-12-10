package de.dienstplan.balance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Balance of months planned in the app, through GET /api/schedules/{month}. Invented: Anna 38,50 Std./Woche;
 * February 2027 imported (Saldo -6,00 as read), March (2 × F6) and April (1 × F6) planned in the app; formula
 * WEEKDAYS confirmed from 01.03.2027. TEST VALUES.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MonthBalanceApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009f5");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID anna;
    UUID f6;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Saldo Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL')", homeA, PDL_A);
        anna = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Anna', 'FACHKRAFT') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, '38,50 Std./Woche', 38.50, 'WOCHE', DATE '2020-01-01')",
                homeA, anna);
        f6 = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, 'F6', 'Frühdienst', 'FRUEH', 'MAIN', '06:15', '13:45', 7.00, true, false, false, true, DATE '2000-01-01')
                RETURNING id""", UUID.class, homeA);
        UUID february = schedule("2027-02-01", "CHOSEN");
        entry(february, "2027-02-01");
        db.update("""
                INSERT INTO month_balance (home_id, employee_id, month, soll_hours, saldo_vm, ist_hours, saldo)
                VALUES (?, ?, DATE '2027-02-01', 160.00, 0, 154.00, -6.00)""", homeA, anna);
        UUID march = schedule("2027-03-01", "PLANNING");
        entry(march, "2027-03-01");
        entry(march, "2027-03-02");
        UUID april = schedule("2027-04-01", "PLANNING");
        entry(april, "2027-04-01");
    }

    private UUID schedule(String month, String status) {
        return db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, ?::date, ?) RETURNING id",
                UUID.class, homeA, month, status);
    }

    private void entry(UUID schedule, String day) {
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source)
                VALUES (?, ?, ?, ?::date, ?, false, 'MANUAL')""", homeA, schedule, anna, day, f6);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "rule", "soll_formula", "assignment", "schedule", "month_balance", "contract",
                "shift_code", "employee", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void importedMonthsKeepTheirValuesPlannedMonthsAreCalculated() throws Exception {
        // no formula confirmed yet: Saldo VM from February is known, Soll is not
        month("2027-03")
                .andExpect(jsonPath("$.people[0].balance.calculated").value(true))
                .andExpect(jsonPath("$.people[0].balance.soll").doesNotExist())
                .andExpect(jsonPath("$.people[0].balance.saldoVm").value(-6.0))
                .andExpect(jsonPath("$.people[0].balance.ist").value(14.0))
                .andExpect(jsonPath("$.people[0].balance.saldo").doesNotExist());
        // ... and April cannot know March's Saldo
        month("2027-04").andExpect(jsonPath("$.people[0].balance.saldoVm").doesNotExist());

        db.update("INSERT INTO soll_formula (home_id, period, formula, valid_from) VALUES (?, 'WOCHE', 'WEEKDAYS', DATE '2027-03-01')", homeA);

        month("2027-02")
                .andExpect(jsonPath("$.people[0].balance.calculated").value(false))
                .andExpect(jsonPath("$.people[0].balance.soll").value(160.0))
                .andExpect(jsonPath("$.people[0].balance.saldo").value(-6.0));
        // March: 38,50 / 5 × 23 = 177,10; Saldo = -6,00 + 14,00 - 177,10
        month("2027-03")
                .andExpect(jsonPath("$.people[0].balance.soll").value(177.10))
                .andExpect(jsonPath("$.people[0].balance.saldoVm").value(-6.0))
                .andExpect(jsonPath("$.people[0].balance.ist").value(14.0))
                .andExpect(jsonPath("$.people[0].balance.saldo").value(-169.10));
        // April: 38,50 / 5 × 22 = 169,40; Saldo VM = March's Saldo; Saldo = -169,10 + 7,00 - 169,40
        month("2027-04")
                .andExpect(jsonPath("$.people[0].balance.soll").value(169.40))
                .andExpect(jsonPath("$.people[0].balance.saldoVm").value(-169.10))
                .andExpect(jsonPath("$.people[0].balance.ist").value(7.0))
                .andExpect(jsonPath("$.people[0].balance.saldo").value(-331.50));
    }

    @Test
    void ruleCheckReportsASaldoFarFromZeroOnlyWhenThePdlSetTheDeviation() throws Exception {
        db.update("INSERT INTO soll_formula (home_id, period, formula, valid_from) VALUES (?, 'WOCHE', 'WEEKDAYS', DATE '2027-03-01')", homeA);
        String march = """
                {"from":"2027-03-01","to":"2027-03-31","assignments":[
                 {"employeeId":"%1$s","date":"2027-03-01","shiftCodeId":"%2$s"},
                 {"employeeId":"%1$s","date":"2027-03-02","shiftCodeId":"%2$s"}]}""".formatted(anna, f6);
        // deviation not set by the PDL: nothing checked
        ruleCheck(march).andExpect(jsonPath("$.violations[?(@.rule == 'HOURS_NEAR_SOLL')]", empty()));

        db.update("INSERT INTO rule (home_id, type, params, strength, weight, valid_from) VALUES (?, 'HOURS_NEAR_SOLL', '{\"hours\": 20}', 'SOFT', 2, DATE '2027-01-01')",
                homeA);
        // Saldo = -6,00 + 14,00 - 177,10 = -169,10, allowed ± 20
        ruleCheck(march)
                .andExpect(jsonPath("$.violations[?(@.rule == 'HOURS_NEAR_SOLL')]", hasSize(1)))
                .andExpect(jsonPath("$.violations[?(@.rule == 'HOURS_NEAR_SOLL')].strength").value("SOFT"))
                .andExpect(jsonPath("$.violations[?(@.rule == 'HOURS_NEAR_SOLL')].message").value(
                        "März 2027: Saldo −169,10 Std. (Saldo VM −6,00 + Ist 14,00 − Soll 177,10), erlaubt ± 20,00 Std."));
        // part of the month only: not checked
        ruleCheck(march.replace("\"to\":\"2027-03-31\"", "\"to\":\"2027-03-15\""))
                .andExpect(jsonPath("$.violations[?(@.rule == 'HOURS_NEAR_SOLL')]", empty()));
    }

    private ResultActions ruleCheck(String body) throws Exception {
        return mvc.perform(post("/api/rule-check").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(jwt().jwt(j -> j.subject(PDL_A.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL"))))
                .andExpect(status().isOk());
    }

    private ResultActions month(String month) throws Exception {
        return mvc.perform(get("/api/schedules/" + month).with(jwt().jwt(j -> j.subject(PDL_A.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_PDL")))).andExpect(status().isOk());
    }
}
