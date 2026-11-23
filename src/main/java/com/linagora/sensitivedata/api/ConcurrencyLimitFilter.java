package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LoadProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Two limits on the document requests ({@code POST /v1/analyze} and {@code POST /v1/redact}), both answered at once
 * and with no queue, so no request waits for an unknown time and nothing piles up in memory:
 * <ul>
 *   <li><b>places</b>: at most {@code load.max-concurrent-requests} requests in progress; the next one gets 503 and a
 *       {@code Retry-After};</li>
 *   <li><b>bytes</b>: the uploads of the requests in progress, counted by their {@code Content-Length}, never exceed
 *       {@code load.max-inflight-mb} (a sixth of the heap by default). The places alone do not protect the memory: a
 *       request may carry several files, up to 500 MB. A request that does not fit now gets 503 and a
 *       {@code Retry-After}; one that is larger than the whole budget could never fit and gets 413.</li>
 * </ul>
 * A request without a length counts as one file of the limit ({@code limits.max-file-mb}). The filter comes after the
 * API key check (an unauthorised caller takes nothing). The health check, the categories, the API documentation and
 * the web page are never limited. A refusal holds nothing of the request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ConcurrencyLimitFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(ConcurrencyLimitFilter.class);

    private static final Set<String> LIMITED = Set.of("/v1/analyze", "/v1/redact");

    private static final long MB = 1024L * 1024L;

    /** The memory needed was measured at about five times the uploads in flight: leave a sixth of the heap to them. */
    private static final long HEAP_DIVISOR = 6;

    private static final int DEFAULT_UNKNOWN_LENGTH_MB = 50;

    private final Semaphore slots;
    private final boolean limitedPlaces;
    private final int limit;
    private final int retryAfterSeconds;
    private final long budget;
    private final long unknownLengthBytes;
    private final AtomicLong held = new AtomicLong();

    public ConcurrencyLimitFilter(final LoadProperties properties) {
        this(properties, Runtime.getRuntime().maxMemory(), DEFAULT_UNKNOWN_LENGTH_MB);
    }

    @Autowired
    public ConcurrencyLimitFilter(final LoadProperties properties, final LimitsProperties limits) {
        this(properties, Runtime.getRuntime().maxMemory(), limits.maxFileMb());
    }

    ConcurrencyLimitFilter(final LoadProperties properties, final long maxMemoryBytes, final int unknownLengthMb) {
        this.limitedPlaces = properties.isLimited();
        this.limit = properties.maxConcurrentRequests();
        this.slots = new Semaphore(Math.max(1, limit));
        this.retryAfterSeconds = properties.retryAfterSeconds();
        if (properties.maxInflightMb() < 0) {
            this.budget = Long.MAX_VALUE;
        } else if (properties.maxInflightMb() > 0) {
            this.budget = properties.maxInflightMb() * MB;
        } else {
            this.budget = Math.max(MB, maxMemoryBytes / HEAP_DIVISOR);
        }
        this.unknownLengthBytes = unknownLengthMb * MB;
    }

    /** How many bytes of uploads may be held at the same time. */
    long budgetBytes() {
        return budget;
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        final boolean limitedBytes = budget != Long.MAX_VALUE;
        return !(limitedPlaces || limitedBytes) || !"POST".equals(request.getMethod())
                || !LIMITED.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final long length = request.getContentLengthLong();
        final long cost = length >= 0 ? length : unknownLengthBytes;
        if (cost > budget) {
            LOG.warn("A document request is larger than the whole memory budget ({} MB): one refused", budget / MB);
            refuse(request, response, HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large",
                    "this request is larger than the memory this service can hold for one analysis");
            return;
        }
        if (!reserve(cost)) {
            LOG.warn("The document requests in progress hold {} MB, the budget: one refused", budget / MB);
            refuse(request, response, HttpStatus.SERVICE_UNAVAILABLE, "Service busy",
                    "too many documents are being analysed, retry later");
            return;
        }
        if (limitedPlaces && !slots.tryAcquire()) {
            held.addAndGet(-cost);
            LOG.warn("Too many document requests in progress (limit {}): one refused", limit);
            refuse(request, response, HttpStatus.SERVICE_UNAVAILABLE, "Service busy",
                    "too many documents are being analysed, retry later");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (limitedPlaces) {
                slots.release();
            }
            held.addAndGet(-cost);
        }
    }

    /** Takes {@code cost} bytes of the budget if they are free, and says whether it did. */
    private boolean reserve(final long cost) {
        while (true) {
            final long now = held.get();
            if (now + cost > budget) {
                return false;
            }
            if (held.compareAndSet(now, now + cost)) {
                return true;
            }
        }
    }

    private void refuse(final HttpServletRequest request, final HttpServletResponse response, final HttpStatus status,
            final String title, final String detail) throws IOException {
        response.setStatus(status.value());
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        }
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":"
                + status.value() + ",\"detail\":\"" + detail + "\",\"instance\":\"" + request.getRequestURI()
                + "\"}");
    }
}
