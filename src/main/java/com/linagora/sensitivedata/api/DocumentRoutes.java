package com.linagora.sensitivedata.api;

import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Which requests are document requests ({@code POST /v1/analyze} and {@code POST /v1/redact}), for the filters that
 * protect them (the API key, the load limit).
 *
 * <p>The decision must be taken on the path <b>the router will see</b>, not on the raw request URI: the raw URI is
 * neither decoded nor normalised, so {@code /v1/analyze;x=1}, {@code /v1/%61nalyze} or {@code //v1/analyze} are not the
 * text {@code /v1/analyze} for a string comparison but are the same route for the router. Comparing the raw URI let a
 * caller without a key reach the analysis (and skip the load limit) by adding {@code ;x=1} to the path. The servlet
 * path and the path info are what the container computed after decoding, removing the path parameters and
 * normalising: they are what Spring maps to a controller.
 */
final class DocumentRoutes {

    private static final Set<String> ROUTES = Set.of("/v1/analyze", "/v1/redact");

    private DocumentRoutes() {
    }

    static boolean isDocumentRequest(final HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && ROUTES.contains(routedPath(request));
    }

    /** The path as the router sees it, without trailing slashes. */
    static String routedPath(final HttpServletRequest request) {
        final String servletPath = request.getServletPath() == null ? "" : request.getServletPath();
        final String pathInfo = request.getPathInfo() == null ? "" : request.getPathInfo();
        String path = servletPath + pathInfo;
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }
}
