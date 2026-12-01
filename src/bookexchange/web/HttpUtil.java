package bookexchange.web;

import com.sun.net.httpserver.HttpExchange;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Small helpers for reading forms and sending responses (byte streams, Unit 8). */
public final class HttpUtil {

    private HttpUtil() {
        // utility class: only static methods, no objects
    }

    /** "a=1&b=hello+world" -> {a=1, b=hello world} */
    public static Map<String, String> parseQuery(String query) {
        Map<String, String> params = new HashMap<>();
        if (query == null || query.isEmpty()) {
            return params;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            params.put(decode(key), decode(value));
        }
        return params;
    }

    public static Map<String, String> queryParams(HttpExchange ex) {
        return parseQuery(ex.getRequestURI().getRawQuery());
    }

    /** Reads a POSTed form body (application/x-www-form-urlencoded). */
    public static Map<String, String> formParams(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[1024];
            int n;
            while ((n = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, n);
                if (buffer.size() > 64 * 1024) {
                    throw new IOException("Form is too large.");
                }
            }
            return parseQuery(buffer.toString(StandardCharsets.UTF_8.name()));
        }
    }

    public static String cookie(HttpExchange ex, String name) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) {
            return null;
        }
        for (String part : header.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2 && kv[0].equals(name)) {
                return decode(kv[1]);
            }
        }
        return null;
    }

    public static void setCookie(HttpExchange ex, String name, String value, boolean clear) {
        String cookie = name + "=" + encode(value) + "; Path=/; HttpOnly; SameSite=Lax"
                + (clear ? "; Max-Age=0" : "");
        ex.getResponseHeaders().add("Set-Cookie", cookie);
    }

    public static void send(HttpExchange ex, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType + "; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    public static void html(HttpExchange ex, String body) throws IOException {
        send(ex, 200, "text/html", body);
    }

    /** Post/Redirect/Get: after a form is handled, send the browser to a normal page. */
    public static void redirect(HttpExchange ex, String location) throws IOException {
        ex.getResponseHeaders().set("Location", location);
        ex.sendResponseHeaders(303, -1);
        ex.close();
    }

    public static String encode(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e); // UTF-8 always exists
        }
    }

    public static String decode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) { // multi-catch
            return s;
        }
    }

    public static int intParam(Map<String, String> params, String key) {
        try {
            return Integer.parseInt(params.getOrDefault(key, "").trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
