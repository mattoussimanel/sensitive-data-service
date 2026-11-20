package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Gives every request an identifier (the client's {@code X-Request-Id} if it is safe, otherwise a
 * new UUID), puts it in the log context so every log line of the request carries it, returns it
 * in the response header, and writes one line per request: method, path, status and duration.
 * Never the query string, the file names or any content.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(RequestIdFilter.class);

    static final String HEADER = "X-Request-Id";
    static final String MDC_KEY = "requestId";
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** The identifier of the request being served, or one built from the header outside a request. */
    static String current(final String headerValue) {
        final String inContext = MDC.get(MDC_KEY);
        return inContext != null ? inContext : fromHeaderOrNew(headerValue);
    }

    private static String fromHeaderOrNew(final String headerValue) {
        if (isSafe(headerValue)) {
            return headerValue;
        }
        return UUID.randomUUID().toString();
    }

    /**
     * An identifier given by the caller: 1 to 128 characters among letters, digits and {@code . _ : -}. The
     * request identifier and the document identifiers follow the same rule.
     */
    static boolean isSafe(final String value) {
        return value != null && SAFE.matcher(value).matches();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final String id = fromHeaderOrNew(request.getHeader(HEADER));
        MDC.put(MDC_KEY, id);
        response.setHeader(HEADER, id);
        final long begin = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            LOG.info("{} {} -> {} in {} ms", request.getMethod(), request.getRequestURI(), response.getStatus(),
                    (System.nanoTime() - begin) / 1_000_000);
            MDC.remove(MDC_KEY);
        }
    }
}
