package com.hireline.core.email;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTML part of an email, built when it is queued from the same template as its plain text (rule 11). Only the
 * template's own text shapes the layout: a header, its paragraphs, a template line that is only a link placeholder
 * becomes a button, a block of "Label: value" template lines a small table, and what follows the template's "--" line
 * the footer. Values (a name, a question, the recruiter's reply) are always escaped text: they never add a button,
 * a table or markup, and a value becomes a link only when it is wholly one of HireLine's own links
 * (hireline.public-base-url). Inline CSS and one centred column, so mail apps and phones show it.
 */
public final class EmailHtml {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");
    private static final Pattern ONLY_PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+");
    /** A template line "Label: value"; the label may hold a placeholder ("Round {{roundNumber}}"). */
    private static final Pattern FIELD = Pattern.compile("([A-Z][A-Za-z0-9 {}]{0,40}?): (.+)");
    private static final String NOTICE_SLOT = "<!--notice-->";
    /**
     * Values that code writes with one of our links inside a sentence (BookInterview's "Need another time? Change it
     * here …: <link>"): their own links become clickable. Never a value someone typed.
     */
    private static final java.util.Set<String> CODE_WRITTEN_WITH_LINK = java.util.Set.of("changeLine");

    private static final String BLUE = "#3156c4";
    private static final String INK = "#1c2230";
    private static final String MUTED = "#6b7486";

    private EmailHtml() {
    }

    /**
     * @param templateBody the template's body, with its {{placeholders}}
     * @param baseUrl      where HireLine's own links start (hireline.public-base-url)
     */
    public static String fromTemplate(String subject, String templateBody, Map<String, String> values, String baseUrl) {
        Fill fill = new Fill(values, baseUrl.replaceFirst("/+$", ""));
        String text = templateBody.replace("\r\n", "\n");
        String footer = null;
        int sig = text.lastIndexOf("\n--\n");
        if (sig >= 0) {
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
                .append("color:#ffffff;font-size:18px;font-weight:700;\">HireLine</td></tr>")
                .append(NOTICE_SLOT)
                .append("<tr><td style=\"padding:24px 28px 8px;\">");
        for (String block : text.strip().split("\n\\s*\n")) {
            html.append(block(block.strip(), fill));
        }
        html.append("</td></tr>");
        if (footer != null) {
            html.append("<tr><td style=\"border-top:1px solid #eef0f5;padding:16px 28px 20px;font-size:13px;color:")
                    .append(MUTED).append(";\">").append(fill.text(footer)).append("</td></tr>");
        }
        html.append("</table></td></tr></table></body></html>");
        return html.toString();
    }

    /** The testing redirect's notice (MailRouting), as a bar under the header. */
    public static String withNotice(String html, String notice) {
        return html.replace(NOTICE_SLOT, "<tr><td style=\"background:#fff4e0;color:#a15c00;font-size:13px;"
                + "padding:10px 28px;\">" + escape(notice) + "</td></tr>");
    }

    private static String block(String block, Fill fill) {
        if (block.isEmpty()) {
            return "";
        }
        List<String> lines = List.of(block.split("\n"));
        if (lines.size() > 1 && lines.stream().allMatch(l -> FIELD.matcher(l).matches())) {
            return fields(lines, fill);
        }
        StringBuilder out = new StringBuilder();
        List<String> paragraph = new ArrayList<>();
        for (String line : lines) {
            Matcher only = ONLY_PLACEHOLDER.matcher(line.strip());
            if (only.matches() && fill.ourLink(only.group(1)) != null) {
                out.append(paragraph(paragraph, fill));
                paragraph.clear();
                out.append(button(fill.ourLink(only.group(1))));
            } else {
                paragraph.add(line);
            }
        }
        return out.append(paragraph(paragraph, fill)).toString();
    }

    private static String paragraph(List<String> lines, Fill fill) {
        String filled = fill.text(String.join("\n", lines));
        return filled.isBlank() ? "" : "<p style=\"margin:0 0 16px;\">" + filled + "</p>";
    }

    private static String fields(List<String> lines, Fill fill) {
        StringBuilder out = new StringBuilder("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"margin:0 0 16px;background:#f6f7fa;border-radius:8px;width:100%;\">");
        for (String line : lines) {
            Matcher m = FIELD.matcher(line);
            m.matches();
            out.append("<tr><td style=\"padding:6px 14px;color:").append(MUTED).append(";font-size:14px;")
                    .append("white-space:nowrap;vertical-align:top;\">").append(fill.text(m.group(1))).append("</td>")
                    .append("<td style=\"padding:6px 14px 6px 0;\">").append(fill.text(m.group(2))).append("</td></tr>");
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

    /** Template text with its values filled in, all escaped; line breaks kept. */
    private record Fill(Map<String, String> values, String base) {

        /** The value of a placeholder when it is wholly one of our own links, else null. */
        String ourLink(String name) {
            String value = values.get(name);
            if (value == null) {
                return null;
            }
            String v = value.strip();
            Matcher m = URL.matcher(v);
            return m.matches() && v.startsWith(base + "/") ? v : null;
        }

        private String anchor(String url) {
            return "<a href=\"" + escape(url) + "\" style=\"color:" + BLUE + ";\">" + escape(url) + "</a>";
        }

        /** Escaped text whose own links (a full stop after one is not part of it) are clickable. */
        private String withOurLinks(String value) {
            Matcher m = URL.matcher(value);
            StringBuilder out = new StringBuilder();
            int at = 0;
            while (m.find()) {
                String url = m.group().replaceFirst("[.,;:)]+$", "");
                if (!url.startsWith(base + "/")) {
                    continue;
                }
                out.append(escape(value.substring(at, m.start()))).append(anchor(url));
                at = m.start() + url.length();
            }
            return out.append(escape(value.substring(at))).toString();
        }

        String text(String template) {
            Matcher m = PLACEHOLDER.matcher(template);
            StringBuilder out = new StringBuilder();
            int at = 0;
            while (m.find()) {
                out.append(escape(template.substring(at, m.start())));
                String link = ourLink(m.group(1));
                String value = values.getOrDefault(m.group(1), "");
                out.append(link != null ? anchor(link)
                        : CODE_WRITTEN_WITH_LINK.contains(m.group(1)) ? withOurLinks(value) : escape(value));
                at = m.end();
            }
            out.append(escape(template.substring(at)));
            return out.toString().strip().replace("\n", "<br>");
        }
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
