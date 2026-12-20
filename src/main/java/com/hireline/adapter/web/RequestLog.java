package com.hireline.adapter.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

/**
 * One line per web request: method, path, status, time taken and the names of the fields sent, e.g.
 * {@code POST /goals/3/candidates 302 340ms fields=[files(182 KB)]}. Never a value: what people type here is mostly
 * personal (resumes, names, emails, interview answers), and the logs must not keep what "delete my data" removes.
 * A private link's token (interview, booking, Q&A, "delete my data", interviewer, manager) shows as {token}.
 * Static files and the actuator are not logged.
 * <p>
 * For testing only, {@code hireline.log.request-values=true} (off by default) adds the values, with names, emails and
 * phone numbers masked and files still as their size: see {@link #values}.
 */
@Component
class RequestLog extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("hireline.http");

    /** Paths whose second segment is a private link's token. */
    private static final List<String> TOKEN_PATHS =
            List.of("ask", "book", "interview", "interviewer", "manager", "privacy");

    /** A backup for a token route added later: any long, token-like segment. */
    private static final Pattern TOKEN_LIKE = Pattern.compile("[A-Za-z0-9_-]{20,}");

    /** A field whose whole value is masked in the values line: it names or reaches a person. */
    private static final Pattern PERSONAL_FIELD = Pattern.compile("(?i).*(name|email|mail|phone|mobile).*");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d ()-]{7,}\\d");
    static final int MAX_VALUE = 200;

    private final boolean logValues;

    RequestLog(@Value("${hireline.log.request-values:false}") boolean logValues) {
        this.logValues = logValues;
        if (logValues) {
            log.warn("hireline.log.request-values is on: request values are logged (names, emails and phone numbers"
                    + " masked). For testing with made-up data only.");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        // An uploaded file's size is read first: Spring deletes the file when the request ends. The upload is parsed
        // once either way (the servlet keeps the parts for Spring).
        Map<String, Long> files = log.isInfoEnabled() ? files(request) : Map.of();
        boolean failed = false;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            failed = true; // the container turns it into a 500 after this filter: the response still says 200
            throw e;
        } finally {
            if (log.isInfoEnabled()) {
                long ms = (System.nanoTime() - start) / 1_000_000;
                // The form fields after the request ran: parsed by then, so no body is consumed here.
                Map<String, String[]> params = request.getParameterMap();
                int status = failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
                log.info("{} {} {} {}ms{}", request.getMethod(), safePath(request.getRequestURI()), status, ms,
                        fields(params, files));
                if (logValues && (!params.isEmpty() || !files.isEmpty())) {
                    log.info("  values: {}", values(params, files));
                }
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

    /** The path with every private link's token replaced by {token}, and no path parameters (a ;jsessionid=…). */
    static String safePath(String path) {
        String[] parts = path.split("/", -1);
        for (int i = 1; i < parts.length; i++) {
            int semicolon = parts[i].indexOf(';');
            if (semicolon >= 0) {
                parts[i] = parts[i].substring(0, semicolon);
            }
            boolean tokenSlot = i == 2 && TOKEN_PATHS.contains(parts[1]);
            if (tokenSlot || TOKEN_LIKE.matcher(parts[i]).matches()) {
                parts[i] = "{token}";
            }
        }
        return String.join("/", parts);
    }

    /** e.g. {@code " fields=[name, email, files(182 KB)]"}: names only, and an uploaded file's size; "" with none. */
    static String fields(Map<String, String[]> params, Map<String, Long> files) {
        List<String> names = new ArrayList<>(params.keySet());
        files.forEach((name, bytes) -> names.add(name + "(" + size(bytes) + ")"));
        return names.isEmpty() ? "" : " fields=[" + String.join(", ", names) + "]";
    }

    /**
     * For testing only: each value, cut to {@value #MAX_VALUE} characters, with a field that names or reaches a person
     * (name, email, phone) masked whole and any email or phone number elsewhere masked too; a file as its size. Free
     * text (an interview answer, a question) is shown as typed, so turn this on only with made-up data.
     */
    static String values(Map<String, String[]> params, Map<String, Long> files) {
        Map<String, String> shown = new LinkedHashMap<>();
        params.forEach((name, vals) -> {
            List<String> each = new ArrayList<>();
            for (String v : vals) {
                each.add(PERSONAL_FIELD.matcher(name).matches() ? "***" : mask(v));
            }
            shown.put(name, each.size() == 1 ? each.getFirst() : each.toString());
        });
        files.forEach((name, bytes) -> shown.put(name, "(file, " + size(bytes) + ")"));
        return shown.toString();
    }

    static String mask(String value) {
        String masked = PHONE.matcher(EMAIL.matcher(value).replaceAll("***@***")).replaceAll("***");
        String oneLine = masked.replaceAll("\\s+", " ");
        return oneLine.length() > MAX_VALUE ? oneLine.substring(0, MAX_VALUE) + "…" : oneLine;
    }

    private static Map<String, Long> files(HttpServletRequest request) {
        Map<String, Long> files = new LinkedHashMap<>();
        String type = request.getContentType();
        if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            return files;
        }
        try {
            Collection<Part> parts = request.getParts();
            for (Part part : parts) {
                if (part.getSubmittedFileName() != null) {
                    files.merge(part.getName(), part.getSize(), Long::sum);
                }
            }
        } catch (IOException | ServletException | RuntimeException e) {
            // Too large or unreadable: the request goes on and fails there as before; the line has no file sizes.
        }
        return files;
    }

    static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : bytes < 1024 * 1024 ? (bytes / 1024) + " KB"
                : String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
