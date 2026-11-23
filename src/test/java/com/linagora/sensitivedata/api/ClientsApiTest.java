package com.linagora.sensitivedata.api;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * D10: each client has its own API key, which says who it is and which policy applies. The score and the level are the
 * same for everybody; only the recommended decision (allow, redact, block, review) differs.
 */
@SpringBootTest(properties = {
        "security.clients[0].name=linshare", "security.clients[0].api-key=key-linshare",
        "security.clients[1].name=twake", "security.clients[1].api-key=key-twake",
        "security.clients[1].policy.levels.MEDIUM=redact",
        "security.clients[2].name=strict", "security.clients[2].api-key=key-strict",
        "security.clients[2].policy.block-types[0]=IBAN" })
@AutoConfigureMockMvc
class ClientsApiTest {

    private static final String IBAN_ONLY = "Please pay to IBAN FR76 3000 6000 0112 3456 7890 189 before Friday.\n";
    private static final String PAYSLIP = "Payslip\nNIR 2 85 05 75 123 456 23\nIBAN FR76 3000 6000 0112 3456 7890 189\n";

    @Autowired
    private MockMvc mockMvc;

    private static MockMultipartHttpServletRequestBuilder upload(final String name, final String text) {
        return multipart("/v1/analyze").file(new MockMultipartFile("files", name, "text/plain",
                text.getBytes(StandardCharsets.UTF_8))).param("detectors", "rules");
    }

    @Test
    void withoutAKeyOrWithAnUnknownOneTheAnalysisIsRefused() throws Exception {
        mockMvc.perform(upload("a.txt", IBAN_ONLY)).andExpect(status().isUnauthorized());
        mockMvc.perform(upload("a.txt", IBAN_ONLY).header("X-API-Key", "nope")).andExpect(status().isUnauthorized());
    }

    @Test
    void theKeyOfAClientIsAcceptedAndNeverEchoed() throws Exception {
        final String body = mockMvc.perform(upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-linshare"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertFalse(body.contains("key-linshare"));
    }

    @Test
    void aMediumLevelIsAReviewByDefaultAndARedactionForTheClientThatChoseIt() throws Exception {
        mockMvc.perform(upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-linshare"))
                .andExpect(jsonPath("$.results[0].level").value("MEDIUM"))
                .andExpect(jsonPath("$.results[0].decision").value("review"))
                .andExpect(jsonPath("$.results[0].decision_reasons[0]").value("LEVEL_MEDIUM"));
        mockMvc.perform(upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-twake"))
                .andExpect(jsonPath("$.results[0].level").value("MEDIUM"))
                .andExpect(jsonPath("$.results[0].decision").value("redact"));
    }

    @Test
    void theScoreIsTheSameForEveryClient() throws Exception {
        final Integer a = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(
                upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-linshare"))
                .andReturn().getResponse().getContentAsString(), "$.results[0].score");
        final Integer b = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(
                upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-twake"))
                .andReturn().getResponse().getContentAsString(), "$.results[0].score");

        org.junit.jupiter.api.Assertions.assertEquals(a, b);
    }

    @Test
    void aHighLevelIsBlocked() throws Exception {
        mockMvc.perform(upload("p.txt", PAYSLIP).header("X-API-Key", "key-linshare"))
                .andExpect(jsonPath("$.results[0].level").value("HIGH"))
                .andExpect(jsonPath("$.results[0].decision").value("block"));
    }

    @Test
    void aBlockedTypeOfTheClientBlocksAnIbanThatWouldOnlyBeAReview() throws Exception {
        mockMvc.perform(upload("a.txt", IBAN_ONLY).header("X-API-Key", "key-strict"))
                .andExpect(jsonPath("$.results[0].level").value("MEDIUM"))
                .andExpect(jsonPath("$.results[0].decision").value("block"))
                .andExpect(jsonPath("$.results[0].decision_reasons[0]").value("TYPE_IBAN"));
    }

    @Test
    void anIncompleteAnalysisIsAReviewForEveryone() throws Exception {
        // The default detectors include the NER, which is not configured here: the answer is not complete.
        mockMvc.perform(multipart("/v1/analyze").file(new MockMultipartFile("files", "a.txt", "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8))).header("X-API-Key", "key-twake"))
                .andExpect(jsonPath("$.results[0].complete").value(false))
                .andExpect(jsonPath("$.results[0].decision").value("review"))
                .andExpect(jsonPath("$.results[0].decision_reasons[0]").value("INCOMPLETE_ANALYSIS"));
    }

    @Test
    void aFileThatWasNotAnalysedHasNoDecision() throws Exception {
        mockMvc.perform(upload("bad.pdf", "not a pdf").header("X-API-Key", "key-linshare"))
                .andExpect(jsonPath("$.results[0].status").value("skipped"))
                .andExpect(jsonPath("$.results[0].decision").doesNotExist())
                .andExpect(jsonPath("$.results", hasSize(1)));
    }

    @Test
    void theRoutesWithoutDocumentsStayOpen() throws Exception {
        mockMvc.perform(get("/v1/health")).andExpect(status().isOk());
        mockMvc.perform(get("/v1/categories")).andExpect(content().contentTypeCompatibleWith("application/json"));
    }
}
