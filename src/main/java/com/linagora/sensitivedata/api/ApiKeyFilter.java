package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.linagora.sensitivedata.config.ClientsProperties;
import com.linagora.sensitivedata.config.SecurityProperties;
import com.linagora.sensitivedata.decision.ClientRegistry;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * When at least one API key is configured (the single {@code API_KEY}, or the key of a client), the document routes
 * ({@code POST /v1/analyze} and {@code POST /v1/redact}) answer 401 unless the {@code X-API-Key} header holds a known
 * key. The key says which client is calling: its name is kept for the request (see {@link #CLIENT_ATTRIBUTE}) and
 * decides the policy that applies. The health check, the categories, the API documentation and the web page stay open.
 * The keys are compared in constant time and are never written to a log or an answer.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {

    static final String HEADER = "X-API-Key";

    /** The request attribute that holds the name of the client, set when a key was recognised. */
    public static final String CLIENT_ATTRIBUTE = "sensitivedata.client";

    private static final Set<String> PROTECTED = Set.of("/v1/analyze", "/v1/redact");

    private final ClientRegistry clients;

    /**
     * Built from the properties, not injected: a web-layer slice of the application (a {@code @WebMvcTest}) loads the
     * filters but not the other components, and the registry is only a view of the two property objects.
     */
    public ApiKeyFilter(final SecurityProperties security, final ClientsProperties clients) {
        this.clients = new ClientRegistry(security, clients);
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return !clients.isEnforced() || !"POST".equals(request.getMethod())
                || !PROTECTED.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final Optional<String> client = clients.authenticate(request.getHeader(HEADER));
        if (client.isPresent()) {
            request.setAttribute(CLIENT_ATTRIBUTE, client.get());
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
                + "\"detail\":\"missing or invalid API key\",\"instance\":\"" + request.getRequestURI() + "\"}");
    }
}
