package com.linagora.sensitivedata.detection.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.PageText;
import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class LlmDetectorTest {

    private static final String API_KEY = "super-secret-key";
    private static final String DOCUMENT_MARKER = "MARKER-FROM-THE-DOCUMENT";
    private static final String VALID_ANSWER = "{\"level\":\"HIGH\",\"categories\":[\"HR\"]}";

    private final ObjectMapper mapper = new ObjectMapper();

    private HttpServer gateway;
    private int status;
    private String answerBody;
    private long delayMillis;
    private final List<String> receivedBodies = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> receivedAuthorization = new AtomicReference<>();
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void startGateway() throws IOException {
        status = 200;
        answerBody = completion(VALID_ANSWER);
        delayMillis = 0;
        gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gateway.createContext("/v1/chat/completions", exchange -> {
            receivedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            final byte[] body = answerBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        gateway.start();

        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger("com.linagora.sensitivedata.detection.llm")).addAppender(logs);
    }

    @AfterEach
    void stopGateway() {
        gateway.stop(0);
        ((Logger) LoggerFactory.getLogger("com.linagora.sensitivedata.detection.llm")).detachAppender(logs);
    }

    private String completion(final String content) {
        return mapper.writeValueAsString(
                Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
    }

    private LlmDetector detector(final int timeoutSeconds) {
        final String baseUrl = "http://127.0.0.1:" + gateway.getAddress().getPort() + "/v1";
        return new LlmDetector(new LlmProperties(baseUrl, API_KEY, "test-model", timeoutSeconds, 2000));
    }

    private static DocumentText document() {
        return new DocumentText(List.of(new PageText(1, "Payroll of the team. " + DOCUMENT_MARKER)));
    }

    private String allLogs() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + "\n" + b);
    }

    @Test
    void validAnswerGivesAnAssessment() throws Exception {
        final LlmAssessment assessment = detector(5).assess(document());

        assertEquals(Level.HIGH, assessment.level());
        assertEquals(Set.of(Category.HR), assessment.categories());
    }

    /** The gateway still answers with the field of v1: the answer stays accepted, end to end. */
    @Test
    void anAnswerThatStillCarriesTheFormerSubjectFieldIsAccepted() throws Exception {
        answerBody = completion(
                "{\"level\":\"HIGH\",\"categories\":[\"HR\"],\"personal_data_is_subject\":true}");

        final LlmAssessment assessment = detector(5).assess(document());

        assertEquals(Level.HIGH, assessment.level());
        assertEquals(Set.of(Category.HR), assessment.categories());
    }

    @Test
    void thePromptNoLongerAsksForTheFormerSubjectField() throws Exception {
        detector(5).assess(document());

        final JsonNode request = mapper.readTree(receivedBodies.get(0));
        final String system = request.get("messages").get(0).get("content").asText();
        assertFalse(system.contains("personal_data_is_subject"), system);
        assertTrue(system.contains("\"level\""), "the level is still asked");
        assertTrue(system.contains("\"categories\""), "the categories are still asked");
    }

    @Test
    void theRequestIsDeterministicBoundedAndAuthenticated() throws Exception {
        detector(5).assess(document());

        assertEquals("Bearer " + API_KEY, receivedAuthorization.get());
        final JsonNode request = mapper.readTree(receivedBodies.get(0));
        assertEquals("test-model", request.get("model").asText());
        assertEquals(0, request.get("temperature").asInt());
        assertEquals(300, request.get("max_tokens").asInt());
        assertEquals("system", request.get("messages").get(0).get("role").asText());
        assertEquals("user", request.get("messages").get(1).get("role").asText());
        final String user = request.get("messages").get(1).get("content").asText();
        assertTrue(user.contains("<document>"));
        assertTrue(user.contains(DOCUMENT_MARKER));
        assertFalse(request.has("tools"));
    }

    @Test
    void anHttpErrorIsUnavailable() {
        status = 500;
        answerBody = "{\"error\":\"boom\"}";

        final LlmUnavailableException e = assertThrows(LlmUnavailableException.class,
                () -> detector(5).assess(document()));

        assertFalse(e.isTimeout());
    }

    @Test
    void noChoiceIsUnavailable() {
        answerBody = "{\"choices\":[]}";

        assertThrows(LlmUnavailableException.class, () -> detector(5).assess(document()));
    }

    @Test
    void anAnswerThatIsNotJsonIsUnavailable() {
        answerBody = completion("hello " + DOCUMENT_MARKER);

        assertThrows(LlmUnavailableException.class, () -> detector(5).assess(document()));
    }

    @Test
    void aSlowGatewayIsATimeout() {
        delayMillis = 3000;

        final LlmUnavailableException e = assertThrows(LlmUnavailableException.class,
                () -> detector(1).assess(document()));

        assertTrue(e.isTimeout());
    }

    @Test
    void notConfiguredMakesNoCall() {
        final LlmDetector notConfigured = new LlmDetector(new LlmProperties("", "", "m", 5, 2000));

        assertFalse(notConfigured.isConfigured());
        assertThrows(LlmUnavailableException.class, () -> notConfigured.assess(document()));
        assertTrue(receivedBodies.isEmpty());
    }

    @Test
    void logsNeverContainTheDocumentTheAnswerOrTheKey() {
        status = 500;
        assertThrows(LlmUnavailableException.class, () -> detector(5).assess(document()));
        status = 200;
        answerBody = completion("hello " + DOCUMENT_MARKER);
        assertThrows(LlmUnavailableException.class, () -> detector(5).assess(document()));
        delayMillis = 3000;
        answerBody = completion(VALID_ANSWER);
        assertThrows(LlmUnavailableException.class, () -> detector(1).assess(document()));

        assertFalse(logs.list.isEmpty(), "failures should be logged");
        assertFalse(allLogs().contains(DOCUMENT_MARKER));
        assertFalse(allLogs().contains(API_KEY));
    }
}
