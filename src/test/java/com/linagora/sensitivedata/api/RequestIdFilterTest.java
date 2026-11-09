package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** A request can be followed in the logs by its identifier, and the logs never hold document content. */
@SpringBootTest
@AutoConfigureMockMvc
class RequestIdFilterTest {

    private static final String LOGGER = "com.linagora.sensitivedata.api.RequestIdFilter";

    @Autowired
    private MockMvc mockMvc;

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void captureLogs() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(LOGGER)).addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        ((Logger) LoggerFactory.getLogger(LOGGER)).detachAppender(logs);
    }

    @Test
    void theIdentifierSentByTheClientIsEchoedAndAttachedToTheLogLine() throws Exception {
        mockMvc.perform(get("/v1/health").header("X-Request-Id", "demo-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "demo-123"));

        assertEquals(1, logs.list.size());
        assertEquals("demo-123", logs.list.get(0).getMDCPropertyMap().get("requestId"));
        assertTrue(logs.list.get(0).getFormattedMessage().contains("GET /v1/health -> 200"));
    }

    @Test
    void withoutAnIdentifierOneIsGeneratedAndTheAnswerBodyUsesTheSameOne() throws Exception {
        final MockMultipartFile file = new MockMultipartFile("files", "note.txt", "text/plain", "hello".getBytes());

        final String id = mockMvc.perform(multipart("/v1/analyze").file(file))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.request_id").exists())
                .andReturn().getResponse().getHeader("X-Request-Id");

        assertEquals(36, id.length(), "a generated identifier is a UUID");
        assertEquals(id, logs.list.get(0).getMDCPropertyMap().get("requestId"));
    }

    @Test
    void anUnsafeIdentifierIsReplacedAndNeverEchoed() throws Exception {
        final String unsafe = "bad id with spaces and <script>";

        final String id = mockMvc.perform(get("/v1/health").header("X-Request-Id", unsafe))
                .andReturn().getResponse().getHeader("X-Request-Id");

        assertNotEquals(unsafe, id);
        assertEquals(36, id.length());
    }

    @Test
    void theLogLineHoldsTheMethodThePathTheStatusAndTheDurationButNoContent() throws Exception {
        final MockMultipartFile file = new MockMultipartFile("files", "secret-name-Dupont.txt", "text/plain",
                "Camille Moreau IBAN FR76 3000 6000 0112 3456 7890 189".getBytes());

        mockMvc.perform(multipart("/v1/analyze").file(file).param("categories", "FINANCIAL"));

        final String line = logs.list.get(0).getFormattedMessage();
        assertTrue(line.matches("POST /v1/analyze -> 200 in \\d+ ms"), line);
        assertFalse(line.contains("Dupont") || line.contains("Moreau") || line.contains("FR76")
                || line.contains("FINANCIAL"));
    }
}
