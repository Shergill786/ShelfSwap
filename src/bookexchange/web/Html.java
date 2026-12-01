package bookexchange.web;

import bookexchange.model.Book;
import bookexchange.model.ListingType;

import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;

/**
 * Small HTML helpers. Page structure lives in public/templates/*.html;
 * this class only makes tiny repeated bits (dropdown options, stars, tags, dates).
 */
public final class Html {

    private static final int COVER_COLOURS = 8; // .c0 to .c7 in style.css

    private Html() {
    }

    /** Escapes text so a book titled <script> shows as text instead of running. */
    public static String esc(Object value) {
        if (value == null) {
            return "";
        }
        String s = value.toString();
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Builds <option> tags for a <select>. */
    public static String options(Collection<String> values, String selected, String anyLabel) {
        StringBuilder sb = new StringBuilder();
        if (anyLabel != null) {
            sb.append(option("", anyLabel, false));
        }
        for (String v : values) {
            sb.append(option(v, v, v.equalsIgnoreCase(selected == null ? "" : selected)));
        }
        return sb.toString();
    }

    public static String option(String value, String label, boolean selected) {
        return "<option value=\"" + esc(value) + "\"" + (selected ? " selected" : "") + ">" + esc(label) + "</option>";
    }

    public static String stars(double avg, int count) {
        if (count == 0) {
            return "<span class=\"muted\">New seller</span>";
        }
        return String.format("<span class=\"stars\">&#9733; %.1f</span> <span class=\"muted\">(%d)</span>", avg, count);
    }

    /** Same subject always gets the same cover colour: hashCode -> 0..7 (wrapper/maths practice). */
    public static String coverClass(String subject) {
        int h = subject.toLowerCase().hashCode();
        h = h ^ (h >>> 16);                       // mix the high bits in, so colours spread out more
        return "c" + Math.floorMod(h, COVER_COLOURS); // floorMod is never negative
    }

    public static String typeTag(Book b) {
        if (b.getType() == ListingType.SALE) {
            return "<span class=\"tag sale\">For sale</span>";
        }
        if (b.getType() == ListingType.EXCHANGE) {
            return "<span class=\"tag swap\">Swap only</span>";
        }
        return "<span class=\"tag sale\">Sale</span> <span class=\"tag swap\">Swap</span>";
    }

    /** "Riya Sharma" -> "RS" (String split + StringBuilder). */
    public static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && sb.length() < 2) {
                sb.append(Character.toUpperCase(part.charAt(0)));
            }
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    public static String firstName(String name) {
        String[] parts = name.trim().split("\\s+");
        return parts[0];
    }

    public static String badge(int n) {
        return n > 0 ? "<span class=\"badge\">" + n + "</span>" : "";
    }

    public static String date(long millis) {
        // SimpleDateFormat is not thread-safe, so make a new one each time
        return new SimpleDateFormat("d MMM yyyy").format(new Date(millis));
    }
}
