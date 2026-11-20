package com.linagora.sensitivedata.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.domain.Level;

/**
 * Runs every fictitious document of {@code testset/} through the running application and
 * compares the answer with the {@code *.expected.json} file next to it.
 *
 * <p>Expected file fields: {@code file}, {@code status}, optional {@code minimum_level},
 * {@code maximum_level}, {@code required_findings}, {@code max_findings}, {@code truncated},
 * {@code reason}, and {@code values_never_returned} (fictitious values that must not appear
 * anywhere in the response).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class TestSetAcceptanceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final PathMatchingResourcePatternResolver RESOLVER =
            new PathMatchingResourcePatternResolver();

    @Autowired
    private TestRestTemplate rest;

    static Stream<String> expectedFiles() throws IOException {
        final List<String> names = new ArrayList<>();
        for (final Resource resource : RESOLVER.getResources("classpath:testset/*.expected.json")) {
            names.add(resource.getFilename());
        }
        names.sort(String::compareTo);
        return names.stream();
    }

    @Test
    void testSetContainsTheExpectedDocuments() throws IOException {
        assertTrue(expectedFiles().count() >= 9, "the rules-only test set has at least 9 documents");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("expectedFiles")
    void eachDocumentMatchesItsExpectedFile(final String expectedName) throws IOException {
        final JsonNode expected = MAPPER.readTree(read("testset/" + expectedName));
        final String filename = expected.get("file").asText();
        final byte[] content = read("testset/" + filename);

        final ResponseEntity<String> response = upload(filename, content);

        assertEquals(200, response.getStatusCode().value(), expectedName);
        final String raw = response.getBody();
        final JsonNode result = MAPPER.readTree(raw).get("results").get(0);
        assertEquals(expected.get("status").asText(), result.get("status").asText(), expectedName);

        if (expected.has("reason")) {
            assertEquals(expected.get("reason").asText(), result.get("reason").asText(), expectedName);
        }
        if ("skipped".equals(expected.get("status").asText())) {
            assertFalse(result.has("level"), expectedName + ": a skipped document has no level");
            assertFalse(result.has("score"), expectedName + ": a skipped document has no score");
        }
        if (expected.has("minimum_level")) {
            final Level actual = Level.valueOf(result.get("level").asText());
            assertTrue(actual.compareTo(Level.valueOf(expected.get("minimum_level").asText())) >= 0,
                    expectedName + ": level " + actual + " is below the minimum");
        }
        if (expected.has("maximum_level")) {
            final Level actual = Level.valueOf(result.get("level").asText());
            assertTrue(actual.compareTo(Level.valueOf(expected.get("maximum_level").asText())) <= 0,
                    expectedName + ": level " + actual + " is above the maximum");
        }
        if (expected.has("truncated")) {
            assertEquals(expected.get("truncated").asBoolean(), result.get("truncated").asBoolean(), expectedName);
        }
        final List<String> found = new ArrayList<>();
        if (result.has("findings")) {
            result.get("findings").forEach(finding -> found.add(finding.get("type").asText()));
        }
        if (expected.has("required_findings")) {
            expected.get("required_findings").forEach(type -> assertTrue(found.contains(type.asText()),
                    expectedName + ": missing finding " + type.asText() + ", found " + found));
        }
        if (expected.has("max_findings")) {
            assertTrue(found.size() <= expected.get("max_findings").asInt(),
                    expectedName + ": unexpected findings " + found);
        }
        if (expected.has("values_never_returned")) {
            expected.get("values_never_returned").forEach(value -> assertFalse(
                    raw.contains(value.asText()), expectedName + ": a fictitious value is in the response"));
        }
    }

    private ResponseEntity<String> upload(final String filename, final byte[] content) {
        final MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("files", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        final HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        // The expectations of this test set are those of the rules alone: the NER and the LLM are not configured
        // here, and a requested detector that did not run leaves no level (decision D1).
        return rest.postForEntity("/v1/analyze?detectors=rules", new HttpEntity<>(body, headers), String.class);
    }

    private static byte[] read(final String path) throws IOException {
        try (InputStream in = TestSetAcceptanceTest.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("missing test resource " + path);
            }
            return in.readAllBytes();
        }
    }
}
