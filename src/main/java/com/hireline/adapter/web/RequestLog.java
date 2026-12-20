package com.hireline.adapter.web;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * One line per web request: method, path, status and time taken, e.g. {@code POST /candidates/12/move 302 41ms}.
 * <p>
 * No personal data: never the query string or a form field, and a private link's token (interview, booking, Q&A,
 * "delete my data", interviewer, manager) shows as {token}, since anyone holding it can open that page. Static files
 * and the health check are not logged.
 */
@Component
class RequestLog extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("hireline.http");

    /** Paths whose second segment is a private link's token. */
    private static final List<String> TOKEN_PATHS =
            List.of("ask", "book", "interview", "interviewer", "manager", "privacy");

    /** A backup for a token route added later: any long, token-like segment. */
    private static final Pattern TOKEN_LIKE = Pattern.compile("[A-Za-z0-9_-]{20,}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            if (log.isInfoEnabled()) {
                long ms = (System.nanoTime() - start) / 1_000_000;
                log.info("{} {} {} {}ms", request.getMethod(), safePath(request.getRequestURI()), response.getStatus(), ms);
            }
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return skipped(request.getRequestURI());
    }

    /** Static files (css, js, images, the favicon) and the actuator. */
    static boolean skipped(String path) {
        return path.startsWith("/actuator") || path.matches(".*\\.(css|js|png|jpg|jpeg|svg|ico|map|woff2?)$");
    }

    /** The path with every private link's token replaced by {token}. */
    static String safePath(String path) {
        String[] parts = path.split("/", -1);
        for (int i = 1; i < parts.length; i++) {
            boolean tokenSlot = i == 2 && TOKEN_PATHS.contains(parts[1]);
            if (tokenSlot || TOKEN_LIKE.matcher(parts[i]).matches()) {
                parts[i] = "{token}";
            }
        }
        return String.join("/", parts);
    }
}
