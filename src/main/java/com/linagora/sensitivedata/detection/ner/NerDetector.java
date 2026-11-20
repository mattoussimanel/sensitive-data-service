package com.linagora.sensitivedata.detection.ner;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.config.NerProperties;
import com.linagora.sensitivedata.detection.Detector;
import com.linagora.sensitivedata.detection.DetectorUnavailableException;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.DocumentText;
import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Finds names, addresses, birth dates, salaries, health terms, identity numbers, trade union
 * membership, religion and biometric data by asking the NER container. The text is sent in
 * overlapping chunks; the container answers positions only.
 * Nothing about the text or the entities is logged: on failure only the kind of failure is.
 */
@Component
public class NerDetector implements Detector {

    private static final Logger LOG = LoggerFactory.getLogger(NerDetector.class);

    private static final int CHUNK_CHARS = 4000;
    private static final int OVERLAP_CHARS = 200;

    private final NerProperties properties;
    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public NerDetector(final NerProperties properties) {
        this.properties = properties;
        this.client = HttpClient.newBuilder()
                // The container is plain HTTP/1.1 (uvicorn): without this the client asks for an upgrade to h2c.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(properties.timeoutSeconds()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public DetectorName name() {
        return DetectorName.ner;
    }

    @Override
    public boolean isAvailable() {
        return properties.isConfigured();
    }

    @Override
    public List<Match> detect(final DocumentText text) {
        return detect(text, new ArrayList<>());
    }

    /**
     * The chunks are sent one after the other; the matches of each chunk go into {@code found} as soon as it is
     * answered, so a chunk that fails or a deadline that passes does not lose the ones before it.
     */
    @Override
    public List<Match> detect(final DocumentText text, final Collection<Match> found) {
        if (!properties.isConfigured()) {
            throw new DetectorUnavailableException("not configured");
        }
        final List<Match> all = new ArrayList<>();
        for (final PageText page : text.pages()) {
            for (final NerChunker.Chunk chunk : NerChunker.chunks(page.text(), CHUNK_CHARS, OVERLAP_CHARS)) {
                final List<Match> matches = entities(page.number(), chunk);
                all.addAll(matches);
                found.addAll(matches);
            }
        }
        return merge(all);
    }

    /** The matches of the chunks answered so far, merged like a final result (overlaps counted once). */
    @Override
    public List<Match> clean(final List<Match> partial) {
        return merge(partial);
    }

    private List<Match> entities(final int page, final NerChunker.Chunk chunk) {
        final JsonNode list = call(chunk.text()).path("entities");
        final List<Match> matches = new ArrayList<>();
        for (final JsonNode entity : list) {
            final EntityType type = type(entity.path("label").asText(""));
            final int start = entity.path("start").asInt(-1);
            final int end = entity.path("end").asInt(-1);
            if (type == null || start < 0 || start >= end || end > chunk.text().length()) {
                continue;
            }
            matches.add(new Match(type, page, chunk.offset() + start, chunk.offset() + end,
                    entity.path("score").asDouble(0.0)));
        }
        return matches;
    }

    private JsonNode call(final String chunkText) {
        final HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(entitiesUrl()))
                    .timeout(Duration.ofSeconds(properties.timeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of("text", chunkText))))
                    .build();
        } catch (JacksonException | IllegalArgumentException e) {
            throw new DetectorUnavailableException("invalid request");
        }
        final HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            LOG.warn("NER container did not answer in time");
            throw DetectorUnavailableException.timeout();
        } catch (IOException e) {
            LOG.warn("NER container unreachable: {}", e.getClass().getSimpleName());
            throw new DetectorUnavailableException("container unreachable");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DetectorUnavailableException("interrupted");
        }
        if (response.statusCode() != 200) {
            LOG.warn("NER container answered HTTP {}", response.statusCode());
            throw new DetectorUnavailableException("container error");
        }
        try {
            final JsonNode body = mapper.readTree(response.body());
            if (body == null || !body.path("entities").isArray()) {
                throw new DetectorUnavailableException("invalid answer");
            }
            return body;
        } catch (JacksonException e) {
            // The parser message may quote the answer: never pass it on.
            LOG.warn("NER answer refused: not JSON");
            throw new DetectorUnavailableException("invalid answer");
        }
    }

    private String entitiesUrl() {
        String base = properties.baseUrl();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/entities";
    }

    private static EntityType type(final String label) {
        try {
            final EntityType type = EntityType.valueOf(label);
            return switch (type) {
                case PERSON, ADDRESS, BIRTH_DATE, SALARY, HEALTH, ID_NUMBER, TRADE_UNION, RELIGION, BIOMETRIC -> type;
                default -> null;
            };
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Same type on the same page and overlapping: one match (chunk overlaps, cut entities). */
    private static List<Match> merge(final List<Match> matches) {
        final List<Match> sorted = new ArrayList<>(matches);
        sorted.sort(Comparator.comparing(Match::type).thenComparingInt(Match::page)
                .thenComparingInt(Match::start));
        final List<Match> merged = new ArrayList<>();
        Match current = null;
        for (final Match next : sorted) {
            if (current != null && current.type() == next.type() && current.page() == next.page()
                    && next.start() < current.end()) {
                current = new Match(current.type(), current.page(), current.start(),
                        Math.max(current.end(), next.end()), Math.max(current.confidence(), next.confidence()));
            } else {
                if (current != null) {
                    merged.add(current);
                }
                current = next;
            }
        }
        if (current != null) {
            merged.add(current);
        }
        merged.sort(Comparator.comparingInt(Match::page).thenComparingInt(Match::start));
        return merged;
    }
}
