package com.hireline.core.email;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTML part of an email, built from its plain text: the text stays the one source (our templates, rule 11), is
 * what the outbox stores, and goes along as the plain alternative. Layout: a header, the text in paragraphs, a line that
 * is only a link becomes a button, a block of "Label: value" lines becomes a small table, and what follows the "--"
 * line becomes the footer. Every piece of text is escaped, so a name, a question or the recruiter's reply can never
 * add markup. Only links to HireLine itself (the public base URL) become links or buttons: a link someone typed into a
 * question or a reason stays plain text, so it can never pose as one of our buttons. Only the templates' own markers
 * shape the layout (the redirect notice at the very top, a footer whose every line carries our own link). Inline CSS
 * and one centred column, so mail apps and phones show it.
 */
public final class EmailHtml {

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+");
    private static final Pattern ONLY_URL = Pattern.compile("https?://[^\\s<>\"]+");
    private static final Pattern FIELD = Pattern.compile("([A-Z][A-Za-z0-9 ]{0,24}): (.+)");
    /** The redirect notice MailRouting puts above the email in testing: its first line, then this rule. */
    private static final String NOTICE = "In production this email would go to ";
    private static final String RULE = "-------------------------------------------------------";

    private static final String BLUE = "#3156c4";
    private static final String INK = "#1c2230";
    private static final String MUTED = "#6b7486";

    private EmailHtml() {
    }

    /** @param baseUrl where HireLine's own links start (hireline.public-base-url) */
    public static String render(String subject, String body, String baseUrl) {
        String base = baseUrl.replaceFirst("/+$", "");
        String text = body.replace("\r\n", "\n");
        String notice = null;
        int firstLine = text.indexOf('\n');
        if (text.startsWith(NOTICE) && firstLine > 0 && text.startsWith(RULE + "\n", firstLine + 1)) {
            notice = text.substring(0, firstLine).strip();
            text = text.substring(firstLine + 1 + RULE.length() + 1);
        }
        String footer = null;
        int sig = text.lastIndexOf("\n--\n");
        if (sig >= 0 && isFooter(text.substring(sig + 4).strip(), base)) {
            footer = text.substring(sig + 4).strip();
            text = text.substring(0, sig);
        }

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<title>").append(escape(subject)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f6f7fa;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"background:#f6f7fa;\"><tr><td align=\"center\" style=\"padding:24px 12px;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"")
                .append("max-width:600px;background:#ffffff;border:1px solid #e4e7ee;border-radius:10px;")
                .append("font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:16px;")
                .append("line-height:1.55;color:").append(INK).append(";\">")
                .append("<tr><td style=\"background:#1b2130;border-radius:10px 10px 0 0;padding:16px 28px;")
                .append("color:#ffffff;font-size:18px;font-weight:700;\">HireLine</td></tr>");
        if (notice != null) {
            html.append("<tr><td style=\"background:#fff4e0;color:#a15c00;font-size:13px;padding:10px 28px;\">")
                    .append(lines(notice, base)).append("</td></tr>");
        }
        html.append("<tr><td style=\"padding:24px 28px 8px;\">");
        for (String block : text.strip().split("\n\\s*\n")) {
            html.append(block(block.strip(), base));
        }
        html.append("</td></tr>");
        if (footer != null) {
            html.append("<tr><td style=\"border-top:1px solid #eef0f5;padding:16px 28px 20px;font-size:13px;color:")
                    .append(MUTED).append(";\">").append(lines(footer, base)).append("</td></tr>");
        }
        html.append("</table></td></tr></table></body></html>");
        return html.toString();
    }

    /** Our footer: every line carries one of our own links ("Ask here: …", "delete your data: …"). */
    private static boolean isFooter(String footer, String base) {
        return !footer.isEmpty() && footer.lines().allMatch(line -> {
            Matcher m = URL.matcher(line);
            return m.find() && ours(m.group(), base);
        });
    }

    private static boolean ours(String url, String base) {
        return url.startsWith(base + "/");
    }

    private static String block(String block, String base) {
        if (block.isEmpty()) {
            return "";
        }
        List<String> lines = List.of(block.split("\n"));
        if (lines.size() > 1 && lines.stream().allMatch(l -> FIELD.matcher(l).matches() && !URL.matcher(l).find())) {
            return fields(lines);
        }
        StringBuilder out = new StringBuilder();
        List<String> paragraph = new ArrayList<>();
        for (String line : lines) {
            if (ONLY_URL.matcher(line.strip()).matches() && ours(line.strip(), base)) {
                out.append(paragraph(paragraph, base));
                paragraph.clear();
                out.append(button(line.strip()));
            } else {
                paragraph.add(line);
            }
        }
        return out.append(paragraph(paragraph, base)).toString();
    }

    private static String paragraph(List<String> lines, String base) {
        if (lines.isEmpty()) {
            return "";
        }
        return "<p style=\"margin:0 0 16px;\">" + lines(String.join("\n", lines), base) + "</p>";
    }

    private static String fields(List<String> lines) {
        StringBuilder out = new StringBuilder("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"margin:0 0 16px;background:#f6f7fa;border-radius:8px;width:100%;\">");
        for (String line : lines) {
            Matcher m = FIELD.matcher(line);
            m.matches();
            out.append("<tr><td style=\"padding:6px 14px;color:").append(MUTED).append(";font-size:14px;")
                    .append("white-space:nowrap;vertical-align:top;\">").append(escape(m.group(1))).append("</td>")
                    .append("<td style=\"padding:6px 14px 6px 0;\">").append(escape(m.group(2))).append("</td></tr>");
        }
        return out.append("</table>").toString();
    }

    private static String button(String url) {
        return "<p style=\"margin:4px 0 20px;\"><a href=\"" + escape(url) + "\" style=\"display:inline-block;"
                + "background:" + BLUE + ";color:#ffffff;text-decoration:none;font-weight:600;padding:12px 22px;"
                + "border-radius:6px;\">" + escape(buttonText(url)) + "</a></p>";
    }

    /** What the button does, from our own link's path. */
    static String buttonText(String url) {
        String path = url.replaceFirst("https?://[^/]+", "");
        if (path.startsWith("/interview/")) {
            return "Start the role-play";
        }
        if (path.startsWith("/book/")) {
            return "Pick a time";
        }
        if (path.startsWith("/interviewer/")) {
            return "Open your page";
        }
        if (path.startsWith("/candidates/")) {
            return "Open their page";
        }
        if (path.startsWith("/ask/")) {
            return "Ask a question";
        }
        return "Open the link";
    }

    /** Escaped text with line breaks kept and our own links made clickable; any other link stays plain text. */
    private static String lines(String text, String base) {
        StringBuilder out = new StringBuilder();
        Matcher m = URL.matcher(text);
        int at = 0;
        while (m.find()) {
            String url = m.group().replaceFirst("[.,;:)]+$", ""); // a full stop after a link is not part of it
            if (!ours(url, base)) {
                continue; // left in the text: escaped with the rest
            }
            out.append(escape(text.substring(at, m.start())));
            out.append("<a href=\"").append(escape(url)).append("\" style=\"color:").append(BLUE).append(";\">")
                    .append(escape(url)).append("</a>");
            at = m.start() + url.length();
        }
        out.append(escape(text.substring(at)));
        return out.toString().replace("\n", "<br>");
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
