package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Learn unknown shift codes from the document's legend (decision 2026-12-15 (2)), on a real PostgreSQL. The AI is a
 * mock with fake data: invented person, invented codes Q1/Q2, invented legend lines.
 */
@Import(TestcontainersConfiguration.class)
// the one-call reader "plan" (its JSON below); the agents: AgentImportApiTest
@SpringBootTest(properties = "dienstplan.ai.reader=plan")
@AutoConfigureMockMvc
class LegendCodeApiTest {

    static final UUID PDL = UUID.fromString("e0000000-0000-4000-8000-0000000006a1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    @MockitoBean
    PlanVision vision;

    JdbcTemplate db;
    UUID home;

    /** F6 is a code of the home, Q1 and Q2 are not; the legend explains Q1 (and, wrongly, F6), not Q2. */
    static final String WITH_LEGEND = """
            {"month": "2027-02", "holidays": [], "problems": [],
             "people": [{"name": "Test, Anna", "title": null, "contractText": "38,50 Std./Woche", "soll": null,
                         "saldoVm": null, "ist": null, "saldo": null,
                         "days": [{"day": 1, "code": "F6", "marks": [], "unsure": false},
                                  {"day": 2, "code": "Q1", "marks": [], "unsure": false},
                                  {"day": 3, "code": "Q2", "marks": [], "unsure": false}]}],
             "newCodes": [
               {"code": "Q1", "name": "Testdienst früh", "start": "06:30", "end": "14:00", "kind": "WORK",
                "hours": "7,50", "twoTimeRanges": false, "legendText": "Q1 = Testdienst früh 06:30-14:00 (7,50 Std.)"},
               {"code": "F6", "name": "Anders gelesen", "start": "05:00", "end": "09:00", "kind": "WORK",
                "hours": "4,00", "twoTimeRanges": false, "legendText": "F6 Anders gelesen"}]}
            """;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        home = db.queryForObject("INSERT INTO home (name) VALUES ('Legenden Haus') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL')", home, PDL);
        db.update("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Anna', 'FACHKRAFT')", home);
        db.update("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, active, valid_from)
                VALUES (?, 'F6', 'Test Früh', 'FRUEH', 'MAIN', '06:00'::time, '13:00'::time, 6.50, true, false, true,
                        DATE '2000-01-01')""", home);
    }

    @AfterEach
    void cleanUp() {
        reset(vision);
        for (String table : new String[] {"audit_log", "import_layout", "preference", "rule", "month_balance", "assignment",
                "schedule", "contract", "employee_building", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", home);
        }
        db.update("DELETE FROM home WHERE id = ?", home);
    }

    @Test
    void unknownCodeInTheLegendIsSuggestedAndSavedOnApprovalWithoutASecondAiCall() throws Exception {
        String readingId = upload(WITH_LEGEND)
                .andExpect(jsonPath("$.codeSuggestions[*].code", contains("Q1")))     // not F6 (exists), not Q2 (no legend)
                .andExpect(jsonPath("$.codeSuggestions[0].name").value("Testdienst früh"))
                .andExpect(jsonPath("$.codeSuggestions[0].start").value("06:30:00"))
                .andExpect(jsonPath("$.codeSuggestions[0].hours").value("7.50"))
                .andExpect(jsonPath("$.codeSuggestions[0].category").value("FRUEH"))
                .andExpect(jsonPath("$.codeSuggestions[0].legendText").value("Q1 = Testdienst früh 06:30-14:00 (7,50 Std.)"))
                .andExpect(jsonPath("$.questions[*].id", hasItem("code:Q1")))        // stays until decided
                .andExpect(jsonPath("$.questions[*].id", hasItem("code:Q2")))
                .andReturn().getResponse().getContentAsString().transform(LegendCodeApiTest::readingId);
        assertThat(codes("Q1")).isZero(); // nothing saved before approval

        decide(readingId, "{\"code\": \"Q1\", \"approve\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeSuggestions").isEmpty())
                .andExpect(jsonPath("$.questions[*].id", not(hasItem("code:Q1"))))  // the unknown-code question is gone
                .andExpect(jsonPath("$.questions[*].id", hasItem("code:Q2")));      // no legend line: old question

        Map<String, Object> q1 = db.queryForMap("""
                SELECT label, category, kind, start_time::text AS st, end_time::text AS et, hours::text AS h,
                       blocks_day, valid_from::text AS vf, all_buildings
                FROM shift_code WHERE home_id = ? AND code = 'Q1'""", home);
        assertThat(q1).containsEntry("label", "Testdienst früh").containsEntry("category", "FRUEH")
                .containsEntry("kind", "MAIN").containsEntry("st", "06:30:00").containsEntry("et", "14:00:00")
                .containsEntry("h", "7.50").containsEntry("blocks_day", false).containsEntry("vf", "2027-02-01")
                .containsEntry("all_buildings", true);
        assertThat(db.queryForObject("""
                SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'APPROVE_LEGEND_CODE'
                  AND after ->> 'code' = 'Q1'""", Integer.class, home)).isEqualTo(1);
        verify(vision, times(1)).read(anyString(), any(), anyString(), anyMap()); // the re-run used the readingId
    }

    @Test
    void holidayIsSavedWithoutHoursEvenIfThePdlEntersSome() throws Exception {
        String reading = WITH_LEGEND.replace("""
                {"code": "Q1", "name": "Testdienst früh", "start": "06:30", "end": "14:00", "kind": "WORK",
                    "hours": "7,50", "twoTimeRanges": false, "legendText": "Q1 = Testdienst früh 06:30-14:00 (7,50 Std.)"}""",
                """
                {"code": "Q1", "name": "Testurlaub", "start": null, "end": null, "kind": "HOLIDAY",
                    "hours": "8,00", "twoTimeRanges": false, "legendText": "Q1 Testurlaub 8,00"}""");
        assertThat(reading).contains("HOLIDAY");
        String readingId = upload(reading)
                .andExpect(jsonPath("$.codeSuggestions[0].category").value("ABWESEND"))
                .andExpect(jsonPath("$.codeSuggestions[0].hours").doesNotExist())
                .andReturn().getResponse().getContentAsString().transform(LegendCodeApiTest::readingId);

        decide(readingId, "{\"code\": \"Q1\", \"approve\": true, \"hours\": \"8,00\"}").andExpect(status().isOk());

        assertThat(db.queryForMap("SELECT hours, blocks_day FROM shift_code WHERE home_id = ? AND code = 'Q1'", home))
                .containsEntry("hours", null).containsEntry("blocks_day", true);
    }

    @Test
    void existingCodeIsNotOverwritten() throws Exception {
        String readingId = readingId(upload(WITH_LEGEND).andReturn().getResponse().getContentAsString());

        decide(readingId, "{\"code\": \"F6\", \"approve\": true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("decisions[0].code"));

        assertThat(db.queryForMap("""
                SELECT count(*) AS n, min(label) AS label, min(start_time::text) AS st FROM shift_code
                WHERE home_id = ? AND code = 'F6'""", home))
                .containsEntry("n", 1L).containsEntry("label", "Test Früh").containsEntry("st", "06:00:00");
    }

    @Test
    void rejectedSuggestionSavesNothingAndLeavesTheQuestion() throws Exception {
        String readingId = readingId(upload(WITH_LEGEND).andReturn().getResponse().getContentAsString());

        decide(readingId, "{\"code\": \"Q1\", \"approve\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeSuggestions").isEmpty())
                .andExpect(jsonPath("$.questions[*].id", hasItem("code:Q1")));
        // shown again from the readingId: still rejected, no new AI call
        mvc.perform(as(multipart("/api/imports/preview").param("readingId", readingId)))
                .andExpect(jsonPath("$.codeSuggestions").isEmpty())
                .andExpect(jsonPath("$.questions[*].id", hasItem("code:Q1")));

        assertThat(codes("Q1")).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ?", Integer.class, home)).isZero();
        verify(vision, times(1)).read(anyString(), any(), anyString(), anyMap());
    }

    @Test
    void invalidDecisionSavesNothing() throws Exception {
        String readingId = readingId(upload(WITH_LEGEND).andReturn().getResponse().getContentAsString());

        decide(readingId, "{\"code\": \"Q1\", \"approve\": true, \"hours\": \"viel\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("decisions[0].hours"));
        decide(readingId, "{\"code\": \"Q1\", \"approve\": true, \"category\": \"PAUSE\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("decisions[0].category"));

        assertThat(codes("Q1")).isZero();
    }

    @Test
    void withoutALegendTheOldQuestionDialogStays() throws Exception {
        String noLegend = WITH_LEGEND.replaceAll("(?s)\"newCodes\": \\[.*\\]}", "\"newCodes\": []}");

        upload(noLegend)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codeSuggestions").isEmpty())
                .andExpect(jsonPath("$.questions[?(@.id == 'code:Q1')].type").value(contains("UNKNOWN_CODE")));
    }

    @Test
    void goneReadingAsksForTheFileAgain() throws Exception {
        decide(UUID.randomUUID().toString(), "{\"code\": \"Q1\", \"approve\": true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("readingId"));
    }

    private ResultActions upload(String reading) throws Exception {
        when(vision.read(anyString(), any(), anyString(), anyMap())).thenReturn(reading);
        return mvc.perform(as(multipart("/api/imports/preview")
                .file(new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1, 2, 3}))));
    }

    private ResultActions decide(String readingId, String decision) throws Exception {
        return mvc.perform(post("/api/imports/code-suggestions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"readingId\": \"%s\", \"decisions\": [%s]}".formatted(readingId, decision))
                .with(jwt().jwt(j -> j.subject(PDL.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL"))));
    }

    private int codes(String code) {
        return db.queryForObject("SELECT count(*) FROM shift_code WHERE home_id = ? AND code = ?", Integer.class, home, code);
    }

    private static String readingId(String json) {
        return com.jayway.jsonpath.JsonPath.read(json, "$.readingId");
    }

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder as(
            org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(PDL.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL")));
    }
}
