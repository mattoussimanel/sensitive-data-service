package com.linagora.sensitivedata.detection.ner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.config.NerProperties;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;
import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class NerDetectorTest {

    private static final String NAME = "Camille Moreau";

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<String> receivedTexts = new CopyOnWriteArrayList<>();
    private final List<String> receivedUpgrades = new CopyOnWriteArrayList<>();

    private HttpServer container;
    private int status;
    private String fixedAnswer; // null = the fake container finds NAME itself
    private long delayMillis;
    private int delayAfterCalls; // the first calls are answered at once, the next ones after delayMillis
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void startContainer() throws IOException {
        status = 200;
        fixedAnswer = null;
        delayMillis = 0;
        delayAfterCalls = 0;
        container =HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        container.createContext("/entities", exchange -> {
            final String text = mapper.readTree(exchange.getRequestBody()).get("text").asText();
            receivedTexts.add(text);
            receivedUpgrades.add(String.valueOf(exchange.getRequestHeaders().getFirst("Upgrade")));
            try {
                if (receivedTexts.size() > delayAfterCalls) {
                    Thread.sleep(delayMillis);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            final String answer = fixedAnswer != null ? fixedAnswer : find(text);
            final byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        container.start();

        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger("com.linagora.sensitivedata.detection.ner")).addAppender(logs);
    }

    @AfterEach
    void stopContainer() {
        container.stop(0);
        ((Logger) LoggerFactory.getLogger("com.linagora.sensitivedata.detection.ner")).detachAppender(logs);
    }

    /** What the real container would answer for a text that contains NAME (also when it is cut). */
    private static String find(final String text) {
        final StringBuilder entities = new StringBuilder();
        int from = 0;
        int index = text.indexOf(NAME, from);
        while (index != -1) {
            entities.append(entities.length() > 0 ? "," : "").append(entity("PERSON", index, index + NAME.length()));
            from = index + NAME.length();
            index = text.indexOf(NAME, from);
        }
        // A name cut by the end of the chunk is still reported (partially), like a real model does.
        final int cut = text.lastIndexOf("Camille Mor");
        if (cut != -1 && !text.substring(cut).startsWith(NAME)) {
            entities.append(entities.length() > 0 ? "," : "").append(entity("PERSON", cut, text.length()));
        }
        return "{\"entities\":[" + entities + "]}";
    }

    private static String entity(final String label, final int start, final int end) {
        return "{\"label\":\"" + label + "\",\"start\":" + start + ",\"end\":" + end + ",\"score\":0.9}";
    }

    private NerDetector detector(final int timeoutSeconds) {
        return new NerDetector(new NerProperties("http://127.0.0.1:" + container.getAddress().getPort(),
                timeoutSeconds));
    }

    /**
     * The container (uvicorn) is plain HTTP/1.1: the Java client's default is to ask for an upgrade to HTTP/2
     * ("Upgrade: h2c"), which uvicorn answered with a warning before every request.
     */
    @Test
    void theRequestsAreHttp11WithoutAnUpgradeRequest() {
        detector(5).detect(pages("Bonjour " + NAME));

        assertEquals(List.of("null"), receivedUpgrades, "no Upgrade header, got " + receivedUpgrades);
    }

    private static DocumentText pages(final String... texts) {
        final List<PageText> pages = new java.util.ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            pages.add(new PageText(i + 1, texts[i]));
        }
        return new DocumentText(pages);
    }

    @Test
    void isNamedNerAndAvailableWhenConfigured() {
        assertEquals(DetectorName.ner, detector(5).name());
        assertTrue(detector(5).isAvailable());
        assertFalse(new NerDetector(new NerProperties("", 5)).isAvailable());
    }

    @Test
    void entitiesBecomeMatchesWithPageOffsets() {
        final List<Match> matches = detector(5).detect(pages("nothing here", "Salarie " + NAME + " ici"));

        assertEquals(1, matches.size());
        assertEquals(new Match(EntityType.PERSON, 2, 8, 8 + NAME.length(), 0.9), matches.get(0));
    }

    @Test
    void anEntityInALaterChunkHasTheRightOffset() {
        final String text = "mot ".repeat(2500) + NAME + " fin";

        final List<Match> matches = detector(5).detect(pages(text));

        assertEquals(1, matches.size());
        assertEquals(10_000, matches.get(0).start());
        assertEquals(10_000 + NAME.length(), matches.get(0).end());
        assertTrue(receivedTexts.size() > 1, "the text was cut in chunks");
    }

    @Test
    void anEntityFoundInTheOverlapOrCutByAChunkBoundaryIsCountedOnce() {
        // The name straddles the end of the first chunk, so both chunks report it.
        final String filler = "mot ".repeat(990);
        final String text = filler + NAME + " " + "mot ".repeat(1500);

        final List<Match> matches = detector(5).detect(pages(text));

        assertEquals(1, matches.size());
        assertEquals(filler.length(), matches.get(0).start());
        assertEquals(filler.length() + NAME.length(), matches.get(0).end());
    }

    @Test
    void unknownLabelsAndInvalidSpansAreDropped() {
        fixedAnswer = "{\"entities\":[" + entity("COLOR", 0, 3) + "," + entity("PERSON", 5, 5) + ","
                + entity("PERSON", 4, 2) + "," + entity("PERSON", 0, 999) + "," + entity("SALARY", 0, 3) + "]}";

        final List<Match> matches = detector(5).detect(pages("abc def"));

        assertEquals(List.of(new Match(EntityType.SALARY, 1, 0, 3, 0.9)), matches);
    }

    @Test
    void specialCategoriesAreAccepted() {
        fixedAnswer = "{\"entities\":[" + entity("TRADE_UNION", 0, 3) + "," + entity("RELIGION", 4, 7) + ","
                + entity("BIOMETRIC", 8, 11) + "," + entity("EMAIL", 12, 15) + "]}";

        final List<Match> matches = detector(5).detect(pages("abc def ghi jkl"));

        assertEquals(List.of(new Match(EntityType.TRADE_UNION, 1, 0, 3, 0.9), new Match(EntityType.RELIGION, 1, 4, 7, 0.9),
                new Match(EntityType.BIOMETRIC, 1, 8, 11, 0.9)), matches);
    }

    @Test
    void noEntityIsNotAnError() {
        fixedAnswer = "{\"entities\":[]}";

        assertTrue(detector(5).detect(pages("nothing sensitive")).isEmpty());
    }

    @Test
    void aFailingContainerMakesTheDetectorUnavailable() {
        status = 500;
        fixedAnswer = "{\"detail\":\"boom\"}";

        final DetectorUnavailableException e = assertThrows(DetectorUnavailableException.class,
                () -> detector(5).detect(pages("text")));

        assertFalse(e.isTimeout());
    }

    @Test
    void garbageIsUnavailable() {
        fixedAnswer = "this is not json";

        assertThrows(DetectorUnavailableException.class, () -> detector(5).detect(pages("text")));
    }

    @Test
    void aSlowContainerIsATimeout() {
        delayMillis = 3000;

        final DetectorUnavailableException e = assertThrows(DetectorUnavailableException.class,
                () -> detector(1).detect(pages("text")));

        assertTrue(e.isTimeout());
    }

    /**
     * D4, specification 5 ("partial response flagged"): the chunks that were answered before the container
     * failed or timed out are not lost, they are in the list the caller gave.
     */
    @Test
    void whatTheFirstChunksFoundIsKeptWhenALaterChunkTimesOut() {
        delayAfterCalls = 1;
        delayMillis = 3000;
        final String text = "mot ".repeat(990) + NAME + " " + "mot ".repeat(2500);
        final List<Match> found = new CopyOnWriteArrayList<>();

        final DetectorUnavailableException e = assertThrows(DetectorUnavailableException.class,
                () -> detector(1).detect(pages(text), found));

        assertTrue(e.isTimeout());
        assertFalse(found.isEmpty(), "the name of the first chunk is kept");
        assertTrue(found.stream().allMatch(match -> match.type() == EntityType.PERSON));
    }

    @Test
    void theListOfPartialMatchesIsMergedLikeTheFinalResult() {
        final Match first = new Match(EntityType.PERSON, 1, 10, 20, 0.9);
        final Match overlapping = new Match(EntityType.PERSON, 1, 15, 25, 0.8);
        final Match other = new Match(EntityType.ADDRESS, 1, 10, 20, 0.9);

        final List<Match> cleaned = detector(5).clean(List.of(first, overlapping, other));

        assertEquals(2, cleaned.size(), "the two overlapping names are one match: " + cleaned);
    }

    @Test
    void theFinalResultIsTheSameWithOrWithoutTheListOfPartialMatches() {
        final String text = "Salarie " + NAME + " ici";
        final List<Match> found = new CopyOnWriteArrayList<>();

        final List<Match> withList = detector(5).detect(pages(text), found);

        assertEquals(detector(5).detect(pages(text)), withList);
        assertEquals(1, found.size());
    }

    @Test
    void notConfiguredMakesNoCall() {
        final NerDetector notConfigured = new NerDetector(new NerProperties("", 5));

        assertThrows(DetectorUnavailableException.class, () -> notConfigured.detect(pages("text")));
        assertTrue(receivedTexts.isEmpty());
    }

    @Test
    void logsNeverContainTheTextOrTheEntities() {
        status = 500;
        fixedAnswer = "{\"detail\":\"" + NAME + "\"}";
        assertThrows(DetectorUnavailableException.class, () -> detector(5).detect(pages("Salarie " + NAME)));
        fixedAnswer = "not json " + NAME;
        status = 200;
        assertThrows(DetectorUnavailableException.class, () -> detector(5).detect(pages("Salarie " + NAME)));

        assertFalse(logs.list.isEmpty(), "failures should be logged");
        final String all = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (a, b) -> a + "\n" + b);
        assertFalse(all.contains("Camille"));
    }
}
