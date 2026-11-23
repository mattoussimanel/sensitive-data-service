package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Security: with a key configured, a document route must answer 401 to a caller without a valid key, <b>whatever way
 * the path is written</b>. The filters decide from the raw request URI, which is neither decoded nor normalised, while
 * the router decodes, drops path parameters and normalises: a path the filter does not recognise but the router does
 * would reach the analysis without a key. A real server is used (a mock request does not write paths like Tomcat).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "security.clients[0].name=linshare", "security.clients[0].api-key=key-linshare",
        "load.max-concurrent-requests=1", "load.max-inflight-mb=1" })
class ApiKeyBypassTest {

    private static final String BOUNDARY = "----bypass-test";

    /** Ways to write the two protected paths that a router may still map to them. */
    private static final List<String> ROUTE_VARIANTS = List.of(
            "/v1/analyze", "/v1/analyze/", "//v1/analyze", "/v1//analyze", "/v1/./analyze", "/v1/x/../analyze",
            "/v1/analyze;x=1", "/v1/analyze;jsessionid=abc", "/v1;x=1/analyze", "/v1/analyze/;x=1",
            "/v1/%61nalyze", "/v1/analyz%65", "/%76%31/analyze", "/v1/analyze%20", "/v1/analyze.json", "/V1/analyze",
            "/v1/redact", "/v1/redact/", "//v1/redact", "/v1/redact;x=1", "/v1/%72edact", "/v1/./redact");

    @LocalServerPort
    private int port;

    private HttpResponse<String> post(final String path, final String key) throws Exception {
        final String field = path.contains("redact") ? "file" : "files";
        final String body = "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"a.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n"
                + "Please pay to IBAN FR76 3000 6000 0112 3456 7890 189.\r\n"
                + "--" + BOUNDARY + "--\r\n";
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (key != null) {
            request.header("X-API-Key", key);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theRealPathsWithoutAKeyAreRefused() throws Exception {
        assertEquals(401, post("/v1/analyze", null).statusCode());
        assertEquals(401, post("/v1/redact", null).statusCode());
    }

    @Test
    void aValidKeyOnTheRealPathIsAccepted() throws Exception {
        assertEquals(200, post("/v1/analyze", "key-linshare").statusCode());
    }

    @Test
    void noWayOfWritingTheDocumentPathsReachesTheAnalysisWithoutAValidKey() throws Exception {
        for (final String path : ROUTE_VARIANTS) {
            for (final String key : new String[] { null, "", "   ", "nope", "KEY-LINSHARE", "key-linshar" }) {
                final HttpResponse<String> response = post(path, key);

                // Never an analysis (200) and never a result of the analysis in the body.
                assertNotEquals(200, response.statusCode(), "path " + path + " with key " + key);
                assertTrue(!response.body().contains("\"results\"") && !response.body().contains("\"findings\""),
                        "path " + path + " with key " + key + " leaked an analysis");
            }
        }
    }

    @Test
    void noWayOfWritingTheDocumentPathsEscapesTheLoadLimitEither() throws Exception {
        // A path the load filter does not recognise would skip both the places and the bytes. With one place and a 1 MB
        // budget, a 2 MB upload must be refused (413) on every writing of the path that still reaches the analysis.
        final byte[] big = new byte[2 * 1024 * 1024];
        java.util.Arrays.fill(big, (byte) 'a');
        for (final String path : ROUTE_VARIANTS) {
            final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                    .header("X-API-Key", "key-linshare")
                    .POST(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY + "\r\n"
                            + "Content-Disposition: form-data; name=\"" + (path.contains("edact") ? "file" : "files")
                            + "\"; filename=\"a.txt\"\r\nContent-Type: text/plain\r\n\r\n"
                            + new String(big, StandardCharsets.US_ASCII) + "\r\n--" + BOUNDARY + "--\r\n"))
                    .build();
            final int status;
            try {
                status = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
            } catch (java.io.IOException reset) {
                continue; // the server answered before the end of the body: a reset is a refusal too
            }
            assertNotEquals(200, status, "path " + path + " was analysed beyond the memory budget");
        }
    }
}
