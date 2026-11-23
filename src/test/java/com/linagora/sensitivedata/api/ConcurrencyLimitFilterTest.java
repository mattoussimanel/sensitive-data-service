package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.linagora.sensitivedata.config.LoadProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;

/**
 * D3: at most N document requests are in progress; the next one is refused at once with 503 and a Retry-After,
 * instead of slowing everybody down and filling the memory (uploads stay in memory).
 */
class ConcurrencyLimitFilterTest {

    private static ConcurrencyLimitFilter filter(final int max) {
        return new ConcurrencyLimitFilter(new LoadProperties(max, 10, -1));
    }

    private static MockHttpServletRequest post(final String path) {
        // A real container always sets the servlet path (decoded, without path parameters): the filter reads that one,
        // not the raw URI (see DocumentRoutes).
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        return request;
    }

    @Test
    void aRequestUnderTheLimitGoesThroughAndTheSlotIsGivenBack() throws Exception {
        final ConcurrencyLimitFilter filter = filter(1);
        final AtomicInteger calls = new AtomicInteger();
        final FilterChain chain = (request, response) -> calls.incrementAndGet();

        for (int i = 0; i < 3; i++) {
            final MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(post("/v1/analyze"), response, chain);
            assertEquals(200, response.getStatus());
        }

        assertEquals(3, calls.get(), "the same slot served three requests one after the other");
    }

    @Test
    void whenEverySlotIsTakenTheNextRequestIsRefusedAtOnceWith503AndRetryAfter() throws Exception {
        final ConcurrencyLimitFilter filter = filter(1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final FilterChain slow = (request, response) -> {
            inside.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        final Thread first = new Thread(() -> {
            try {
                filter.doFilter(post("/v1/analyze"), new MockHttpServletResponse(), slow);
            } catch (ServletException | java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        assertTrue(inside.await(5, TimeUnit.SECONDS), "the first request is in progress");
        final AtomicInteger calls = new AtomicInteger();

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(post("/v1/redact"), refused, (request, response) -> calls.incrementAndGet());

        assertEquals(503, refused.getStatus());
        assertEquals("10", refused.getHeader("Retry-After"));
        assertTrue(refused.getContentType().startsWith("application/problem+json"), refused.getContentType());
        assertTrue(refused.getContentAsString().contains("\"status\":503"), refused.getContentAsString());
        assertEquals(0, calls.get(), "the refused request never reaches the analysis");
        release.countDown();
        first.join(5000);

        // The slot is free again.
        final MockHttpServletResponse later = new MockHttpServletResponse();
        filter.doFilter(post("/v1/analyze"), later, (request, response) -> calls.incrementAndGet());
        assertEquals(200, later.getStatus());
        assertEquals(1, calls.get());
    }

    @Test
    void theSlotIsGivenBackEvenWhenTheRequestFails() throws Exception {
        final ConcurrencyLimitFilter filter = filter(1);
        final FilterChain failing = (request, response) -> {
            throw new IllegalStateException("boom");
        };

        assertThrows(IllegalStateException.class,
                () -> filter.doFilter(post("/v1/analyze"), new MockHttpServletResponse(), failing));

        final MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(post("/v1/analyze"), response, (request, ignored) -> { });
        assertEquals(200, response.getStatus());
    }

    @Test
    void onlyTheTwoDocumentRoutesAreLimited() throws Exception {
        final ConcurrencyLimitFilter filter = filter(1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread first = new Thread(() -> {
            try {
                filter.doFilter(post("/v1/analyze"), new MockHttpServletResponse(), (request, response) -> {
                    inside.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (ServletException | java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        for (final MockHttpServletRequest request : new MockHttpServletRequest[] {
                new MockHttpServletRequest("GET", "/v1/health"), new MockHttpServletRequest("GET", "/v1/categories"),
                new MockHttpServletRequest("GET", "/v1/analyze"), post("/v1/health") }) {
            final MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> { });
            assertEquals(200, response.getStatus(), request.getMethod() + " " + request.getRequestURI());
        }
        release.countDown();
        first.join(5000);
    }

    @Test
    void zeroMeansNoLimit() throws Exception {
        final ConcurrencyLimitFilter filter = filter(0);
        final AtomicInteger calls = new AtomicInteger();

        for (int i = 0; i < 50; i++) {
            final MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(post("/v1/analyze"), response, (request, ignored) -> calls.incrementAndGet());
            assertEquals(200, response.getStatus());
        }
        assertEquals(50, calls.get());
    }

    @Test
    void theRefusalNeverContainsAnythingOfTheRequest() throws Exception {
        final ConcurrencyLimitFilter filter = filter(1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread first = new Thread(() -> {
            try {
                filter.doFilter(post("/v1/analyze"), new MockHttpServletResponse(), (request, response) -> {
                    inside.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (ServletException | java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        assertTrue(inside.await(5, TimeUnit.SECONDS));
        final MockHttpServletRequest request = post("/v1/analyze");
        request.setQueryString("document_ids=SECRETDOC-1");
        request.addHeader("X-Request-Id", "SECRETREQ-1");

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(request, refused, (req, res) -> { });

        assertEquals(503, refused.getStatus());
        assertFalse(refused.getContentAsString().contains("SECRET"), refused.getContentAsString());
        release.countDown();
        first.join(5000);
    }

    // ---- The budget of bytes: the memory is what runs out, not the number of requests ----

    private static final int MB = 1024 * 1024;

    /** One megabyte of budget, and a request that has no length counts as {@code unknownMb} megabytes. */
    private static ConcurrencyLimitFilter withBudget(final int budgetMb, final int unknownMb) {
        return new ConcurrencyLimitFilter(new LoadProperties(10, 10, budgetMb), 6L * 1024 * MB, unknownMb);
    }

    private static MockHttpServletRequest bodyOf(final int bytes) {
        final MockHttpServletRequest request = post("/v1/analyze");
        request.setContent(new byte[bytes]);
        return request;
    }

    /** Runs a request in a thread that stays inside the filter until {@code release} is counted down. */
    private static Thread holding(final ConcurrencyLimitFilter filter, final MockHttpServletRequest request,
            final CountDownLatch inside, final CountDownLatch release) {
        final Thread thread = new Thread(() -> {
            try {
                filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                    inside.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (ServletException | java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
        thread.start();
        return thread;
    }

    @Test
    void aRequestThatFitsTheBudgetGoesThroughAndGivesItsBytesBack() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);

        for (int i = 0; i < 3; i++) {
            final MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(bodyOf(700_000), response, (request, ignored) -> { });
            assertEquals(200, response.getStatus(), "the same 700 KB were served three times, one after the other");
        }
    }

    @Test
    void whileABigUploadHoldsTheBudgetAnotherBigOneIsRefusedWith503EvenIfPlacesRemain() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread first = holding(filter, bodyOf(700_000), inside, release);
        assertTrue(inside.await(5, TimeUnit.SECONDS));
        final AtomicInteger calls = new AtomicInteger();

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(bodyOf(700_000), refused, (request, response) -> calls.incrementAndGet());

        assertEquals(503, refused.getStatus(), "9 of the 10 places are free, the memory is not");
        assertEquals("10", refused.getHeader("Retry-After"));
        assertEquals(0, calls.get());
        release.countDown();
        first.join(5000);
        final MockHttpServletResponse later = new MockHttpServletResponse();
        filter.doFilter(bodyOf(700_000), later, (request, response) -> calls.incrementAndGet());
        assertEquals(200, later.getStatus(), "the bytes were given back");
    }

    @Test
    void aSmallRequestStillFitsBesideABigOne() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread first = holding(filter, bodyOf(700_000), inside, release);
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        final MockHttpServletResponse small = new MockHttpServletResponse();
        filter.doFilter(bodyOf(100_000), small, (request, response) -> { });

        assertEquals(200, small.getStatus());
        release.countDown();
        first.join(5000);
    }

    @Test
    void aRequestLargerThanTheWholeBudgetIsRefusedWith413AtOnce() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);
        final AtomicInteger calls = new AtomicInteger();

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(bodyOf(2 * MB), refused, (request, response) -> calls.incrementAndGet());

        assertEquals(413, refused.getStatus(), "it could never be held, whatever else is running");
        assertEquals(0, calls.get());
        assertTrue(refused.getContentType().startsWith("application/problem+json"), refused.getContentType());
        assertFalse(refused.containsHeader("Retry-After"), "retrying later would not help");
    }

    @Test
    void theBytesAreGivenBackWhenTheRequestFails() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);

        assertThrows(IllegalStateException.class, () -> filter.doFilter(bodyOf(700_000),
                new MockHttpServletResponse(), (request, response) -> {
                    throw new IllegalStateException("boom");
                }));

        final MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(bodyOf(700_000), response, (request, ignored) -> { });
        assertEquals(200, response.getStatus());
    }

    @Test
    void aRequestWithoutALengthCountsAsOneFileOfTheLimit() throws Exception {
        // 1 MB of budget, and a request with no Content-Length counts as 1 MB: it takes everything.
        final ConcurrencyLimitFilter filter = withBudget(1, 1);
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final Thread first = holding(filter, post("/v1/analyze"), inside, release);
        assertTrue(inside.await(5, TimeUnit.SECONDS));

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(bodyOf(100_000), refused, (request, response) -> { });

        assertEquals(503, refused.getStatus());
        release.countDown();
        first.join(5000);
    }

    @Test
    void theBudgetFollowsTheHeapWhenItIsNotSet() {
        // A sixth of the heap: the measures say the memory needed is about five times the uploads in flight.
        final ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(new LoadProperties(4, 10, 0),
                6L * 1024 * MB, 50);

        assertEquals(1024L * MB, filter.budgetBytes());
    }

    @Test
    void theBudgetCanBeSetInMegabytes() {
        assertEquals(300L * MB, new ConcurrencyLimitFilter(new LoadProperties(4, 10, 300), 6L * 1024 * MB, 50)
                .budgetBytes());
    }

    @Test
    void aNegativeBudgetMeansNoLimitOfBytes() throws Exception {
        final ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(new LoadProperties(4, 10, -1),
                6L * 1024 * MB, 50);
        final MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(bodyOf(5 * MB), response, (request, ignored) -> { });

        assertEquals(Long.MAX_VALUE, filter.budgetBytes());
        assertEquals(200, response.getStatus());
    }

    @Test
    void theRefusalForTheBudgetNeverContainsAnythingOfTheRequest() throws Exception {
        final ConcurrencyLimitFilter filter = withBudget(1, 1);
        final MockHttpServletRequest request = bodyOf(2 * MB);
        request.setQueryString("document_ids=SECRETDOC-1");
        request.addHeader("X-Request-Id", "SECRETREQ-1");

        final MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(request, refused, (req, res) -> { });

        assertFalse(refused.getContentAsString().contains("SECRET"), refused.getContentAsString());
    }

    @Configuration
    @EnableConfigurationProperties(LoadProperties.class)
    static class Wiring {

        @Bean
        ConcurrencyLimitFilter concurrencyLimitFilter(final LoadProperties properties) {
            return new ConcurrencyLimitFilter(properties);
        }
    }

    /** The names of the configuration file: the environment variables LOAD_* map to these. */
    @Test
    void thePropertiesAreBoundFromTheConfiguration() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class)
                .withPropertyValues("load.max-concurrent-requests=7", "load.retry-after-seconds=3",
                        "load.max-inflight-mb=300")
                .run(context -> {
                    final LoadProperties properties = context.getBean(LoadProperties.class);
                    assertEquals(7, properties.maxConcurrentRequests());
                    assertEquals(3, properties.retryAfterSeconds());
                    assertEquals(300, properties.maxInflightMb());
                });
    }

    @Test
    void theDefaultsAreFourRequestsAndTenSeconds() {
        new ApplicationContextRunner().withUserConfiguration(Wiring.class).run(context -> {
            final LoadProperties properties = context.getBean(LoadProperties.class);
            assertEquals(4, properties.maxConcurrentRequests());
            assertEquals(10, properties.retryAfterSeconds());
            assertEquals(0, properties.maxInflightMb(), "0: a sixth of the heap");
        });
    }
}
