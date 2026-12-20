package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Photos / PDF through the one import button, on a real PostgreSQL; the AI is a mock (fixed JSON, invented people,
 * no API call). The pictures are read once: the month answer and the import use the readingId.
 */
@Import(TestcontainersConfiguration.class)
// the one-call reader "plan" (its JSON below); the agents: AgentImportApiTest
@SpringBootTest(properties = "dienstplan.ai.reader=plan")
@AutoConfigureMockMvc
class PictureImportApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000005a1");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000005b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    @MockitoBean
    PlanVision vision;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID anna;

    static final String READING = """
            {"month": %s, "holidays": [],
             "people": [{"name": "Test, Anna", "title": null, "contractText": null, "soll": null, "saldoVm": null,
                         "ist": null, "saldo": null,
                         "days": [{"day": 1, "code": "F6", "marks": [], "unsure": false},
                                  {"day": 2, "code": "F6", "marks": [], "unsure": true}]}],
             "problems": []}
            """;

    @BeforeEach
    void home() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Foto Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Foto Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeB, PDL_B);
        anna = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Anna', 'FACHKRAFT') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, active, valid_from)
                VALUES (?, 'F6', 'Test Früh', 'FRUEH', 'MAIN', '06:00'::time, '13:00'::time, 6.50, true, false, true,
                        DATE '2000-01-01')""", homeA);
    }

    @AfterEach
    void cleanUp() {
        reset(vision);
        for (String table : new String[] {"audit_log", "import_layout", "preference", "rule", "month_balance", "assignment",
                "schedule", "contract", "employee_building", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    @SuppressWarnings("unchecked")
    void twoPhotosAreReadOnceShownAndImportedWithTheReadingId() throws Exception {
        when(vision.read(anyString(), any(), anyString(), anyMap())).thenReturn(READING.formatted("\"2027-02\""));

        String readingId = field(mvc.perform(as(PDL_A, multipart("/api/imports/preview")
                        .file(picture("seite1.jpg", "image/jpeg")).file(picture("seite2.PNG", "")))), "$.readingId");
        mvc.perform(as(PDL_A, multipart("/api/imports/preview").param("readingId", readingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.canImport").value(true))
                .andExpect(jsonPath("$.readingId").value(readingId))
                .andExpect(jsonPath("$.sheet").doesNotExist())
                .andExpect(jsonPath("$.people[0].match").value("KNOWN"))
                .andExpect(jsonPath("$.people[0].employeeId").value(anna.toString()))
                .andExpect(jsonPath("$.people[0].days[0].code").value("F6"))
                .andExpect(jsonPath("$.people[0].days[0].cell").value("Person 1, Tag 1"))
                .andExpect(jsonPath("$.problems[*].message", contains("Test, Anna, 2.2.: „F6“ unsicher gelesen – bitte prüfen")))
                // the same questions as for an Excel: no contract on the photo
                .andExpect(jsonPath("$.questions[*].id", contains("contract:1")))
                .andExpect(jsonPath("$.questions[0].type").value("CONTRACT_MISSING"));

        // both pictures in one request, type from the content type or else the file ending, the home's codes as help
        ArgumentCaptor<List<PlanVision.Picture>> sent = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> instructions = ArgumentCaptor.forClass(String.class);
        verify(vision, times(1)).read(anyString(), sent.capture(), instructions.capture(), anyMap());
        assertThat(sent.getValue()).extracting(PlanVision.Picture::mediaType).containsExactly("image/jpeg", "image/png");
        assertThat(instructions.getValue()).contains("already uses (only a reading help, still write what you see): F6");

        // another home cannot use the reading
        mvc.perform(as(PDL_B, multipart("/api/imports/preview").param("readingId", readingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("readingId"));

        String later = "{\"answers\": [{\"questionId\": \"contract:1\", \"action\": \"LATER\"}]}";
        mvc.perform(as(PDL_A, multipart("/api/imports").param("readingId", readingId).file(answers(later))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.month").value("2027-02"));
        assertThat(db.queryForList("""
                SELECT a.date || ' ' || c.code FROM assignment a JOIN shift_code c ON c.id = a.shift_code_id
                WHERE a.home_id = ? AND a.employee_id = ? ORDER BY a.date""", String.class, homeA, anna))
                .containsExactly("2027-02-01 F6", "2027-02-02 F6");
        verify(vision, times(1)).read(anyString(), any(), anyString(), anyMap()); // never read again

        // imported: the reading is gone
        mvc.perform(as(PDL_A, multipart("/api/imports").param("readingId", readingId).file(answers(later))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Die gelesenen Bilder sind nicht mehr da – bitte die Bilder noch einmal hochladen"));
    }

    @Test
    void aPlanWithoutMonthAsksForItAndTheAnswerUsesTheSameReading() throws Exception {
        when(vision.read(anyString(), any(), anyString(), anyMap())).thenReturn(READING.formatted("null"));

        ResultActions first = mvc.perform(as(PDL_A, multipart("/api/imports/preview").file(picture("plan.pdf", "application/pdf"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").doesNotExist())
                .andExpect(jsonPath("$.questions[0].type").value("MONTH_MISSING"))
                .andExpect(jsonPath("$.canImport").value(false));
        String readingId = field(first, "$.readingId");

        mvc.perform(as(PDL_A, multipart("/api/imports/preview").param("readingId", readingId).param("month", "2027-03")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.people[0].days[0].date").value("2027-03-01"));
        verify(vision, times(1)).read(anyString(), any(), anyString(), anyMap());
    }

    @Test
    void whatTheAiCannotDoIsAProblemAndOddUploadsAre400() throws Exception {
        when(vision.read(anyString(), any(), anyString(), anyMap())).thenThrow(new PlanVision.Unavailable("Testtext nicht eingerichtet"));
        mvc.perform(as(PDL_A, multipart("/api/imports/preview").file(picture("foto.jpeg", null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canImport").value(false))
                .andExpect(jsonPath("$.problems[0].level").value("ERROR"))
                .andExpect(jsonPath("$.problems[0].message").value("Testtext nicht eingerichtet"));

        mvc.perform(as(PDL_A, multipart("/api/imports/preview").file(picture("notiz.txt", "text/plain"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("„notiz.txt“: bitte Excel (.xlsx, .xls), PDF oder Fotos (JPG, PNG, WebP, GIF) hochladen"));
        mvc.perform(as(PDL_A, multipart("/api/imports/preview").file(picture("plan.xlsx", "")).file(picture("foto.jpg", "image/jpeg"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Bitte nur eine Excel-Datei auf einmal, ohne Fotos"));
        mvc.perform(as(PDL_A, multipart("/api/imports/preview")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("file"));
        // pictures cannot be imported without looking at them first
        mvc.perform(as(PDL_A, multipart("/api/imports").file(picture("foto.jpg", "image/jpeg")).file(answers("{\"answers\": []}"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("readingId"));
    }

    private static MockMultipartFile picture(String name, String type) {
        return new MockMultipartFile("file", name, type, new byte[] {1, 2, 3});
    }

    private static MockMultipartFile answers(String json) {
        return new MockMultipartFile("answers", "", "application/json", json.getBytes(StandardCharsets.UTF_8));
    }

    private static String field(ResultActions answer, String path) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(answer.andReturn().getResponse().getContentAsString(), path);
    }

    private static MockMultipartHttpServletRequestBuilder as(UUID user, MockMultipartHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL")));
    }
}
