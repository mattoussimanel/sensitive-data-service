package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.linagora.sensitivedata.config.LoadProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * At most {@code load.max-concurrent-requests} document requests ({@code POST /v1/analyze} and
 * {@code POST /v1/redact}) are in progress at the same time. The next one is refused at once with 503 and a
 * {@code Retry-After}: no queue, so no request waits for an unknown time and nothing piles up in memory. It comes
 * after the API key check (an unauthorised caller takes no slot). The health check, the categories, the API
 * documentation and the web page are never limited. The refusal holds nothing of the request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ConcurrencyLimitFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(ConcurrencyLimitFilter.class);

    private static final Set<String> LIMITED = Set.of("/v1/analyze", "/v1/redact");

    private final Semaphore slots;
    private final boolean limited;
    private final int limit;
    private final int retryAfterSeconds;

    public ConcurrencyLimitFilter(final LoadProperties properties) {
        this.limited = properties.isLimited();
        this.limit = properties.maxConcurrentRequests();
        this.slots = new Semaphore(Math.max(1, limit));
        this.retryAfterSeconds = properties.retryAfterSeconds();
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return !limited || !"POST".equals(request.getMethod()) || !LIMITED.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        if (!slots.tryAcquire()) {
            LOG.warn("Too many document requests in progress (limit {}): one refused", limit);
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Service busy\",\"status\":503,"
                    + "\"detail\":\"too many documents are being analysed, retry later\",\"instance\":\""
                    + request.getRequestURI() + "\"}");
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            slots.release();
        }
    }
}
