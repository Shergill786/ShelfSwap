package bookexchange.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/**
 * Joins the HTML files in public/templates with data from Java.
 *
 * Inside a template:
 *   {{name}}    is replaced with the value, HTML-escaped (safe for anything a user typed)
 *   {{{name}}}  is replaced with the value as-is (used for HTML that Java already built,
 *               such as a list of book cards made from book-card.html)
 *
 * The file is read from disk every time (Unit 8: file reading), so you can edit an
 * .html file and just refresh the browser, with no need to recompile.
 */
public final class Template {

    private static final Path FOLDER = Paths.get("public", "templates");

    private Template() {
    }

    /** Starts building a template: Template.of("login").set("roll", "...").render() */
    public static Builder of(String name) {
        return new Builder(name);
    }

    public static final class Builder {
        private final String name;
        private final Map<String, String> values = new HashMap<>();

        private Builder(String name) {
            this.name = name;
        }

        /** Plain text value: will be escaped when it is used with {{name}}. */
        public Builder set(String key, Object value) {
            values.put(key, value == null ? "" : value.toString());
            return this; // returning 'this' lets calls be chained
        }

        /**
         * Walks through the template once, copying text and swapping each placeholder.
         * One pass means a value that happens to contain "{{...}}" is never replaced again.
         * A placeholder with no value becomes empty.
         */
        public String render() {
            String html = read(name);
            StringBuilder out = new StringBuilder(html.length() + 256);
            int i = 0;
            while (i < html.length()) {
                int start = html.indexOf("{{", i);
                if (start < 0) {
                    out.append(html, i, html.length());
                    break;
                }
                out.append(html, i, start);
                boolean raw = html.startsWith("{{{", start);
                String close = raw ? "}}}" : "}}";
                int end = html.indexOf(close, start);
                if (end < 0) { // no closing braces: copy the rest as plain text
                    out.append(html, start, html.length());
                    break;
                }
                String key = html.substring(start + (raw ? 3 : 2), end).trim();
                String value = values.getOrDefault(key, "");
                out.append(raw ? value : Html.esc(value));
                i = end + close.length();
            }
            return out.toString();
        }
    }

    private static String read(String name) {
        Path file = FOLDER.resolve(name + ".html");
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            // unchecked so every page does not need 'throws'; WebServer shows it as an error page
            throw new IllegalStateException("Template not found: " + file.toAbsolutePath()
                    + ". Run the program from the BookExchange folder.", e);
        }
    }
}
