package bookexchange.web;

import bookexchange.exception.ExchangeException;
import bookexchange.model.Book;
import bookexchange.model.ExchangeRequest;
import bookexchange.model.ExchangeStatus;
import bookexchange.model.ListingType;
import bookexchange.model.Rating;
import bookexchange.model.Student;
import bookexchange.service.BookExchangeService;
import bookexchange.service.PasswordUtil;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.time.format.DateTimeFormatter;
import java.time.LocalTime;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.Set;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * The website. Uses the HttpServer that ships with the JDK, so there is nothing to install.
 *
 * Everything a JavaScript site would do in the browser is done here in Java instead:
 *   - search and filters  -> the form reloads /browse with new parameters, Java filters the list
 *   - dark mode           -> /theme saves a cookie, Java adds data-theme="dark" to every page
 *   - wishlist            -> /wishlist/toggle saves the book id on the server
 *   - tabs on Requests    -> ?tab=incoming or ?tab=outgoing, Java decides which list to show
 *
 * How a page is made: read parameters -> ask the service for data -> fill a template -> send it.
 *
 * Unit 5: setExecutor(...) gives the server a pool of 4 threads, so several students can use
 * the site at the same time. That is why the service methods are synchronized.
 */
public class WebServer {

    /** A functional interface, so each route can be passed as a method reference (Unit 7). */
    @FunctionalInterface
    private interface Route {
        void handle(HttpExchange ex, Student user) throws IOException;
    }

    private static final List<String> CONDITIONS = Arrays.asList("Like new", "Good", "Fair", "Heavily marked");

    /** Pages anyone can open. Every other page sends a logged-out visitor to the login page. */
    private static final Set<String> PUBLIC_PATHS = new HashSet<>(Arrays.asList("/", "/login", "/register", "/style.css"));

    /**
     * A new value every time the program starts. The browser keeps it in a "loaded" cookie
     * after seeing the loading page. If the cookie is missing (new browser window) or old
     * (the program was restarted), the loading page is shown first, whatever page was opened.
     */
    private final String bootId = Long.toString(System.currentTimeMillis());

    /**
     * Logged-in students: random session token (kept in the browser's "session" cookie) -> roll number.
     * The cookie holds only a random token, so nobody can log in as someone else by editing it.
     * ConcurrentHashMap (Unit 5) because several server threads read and change it at once.
     */
    private final Map<String, String> sessions = new ConcurrentHashMap<>();

    private final BookExchangeService service;
    private final HttpServer server;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    public WebServer(BookExchangeService service, int port) throws IOException {
        this.service = service;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(pool);

        on("/", this::splash);          // loading page, then login or dashboard
        on("/dashboard", this::dashboard);
        on("/browse", this::browse);
        on("/book", this::bookPage);
        on("/book/remove", this::removeBook);
        on("/sell", this::sell);
        on("/login", this::login);
        on("/register", this::register);
        on("/logout", this::logout);
        on("/request", this::sendRequest);
        on("/requests", this::requestsPage);
        on("/request/status", this::changeStatus);
        on("/rate", this::rate);
        on("/wishlist", this::wishlistPage);
        on("/wishlist/toggle", this::toggleWish);
        on("/sellers", this::sellers);
        on("/seller", this::sellerPage);
        on("/about", this::about);
        on("/theme", this::theme);
        on("/style.css", this::css);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        pool.shutdown();
    }

    /** Registers a route and wraps it with error handling and the logged-in user lookup. */
    private void on(String path, Route route) {
        server.createContext(path, ex -> {
            try {
                Student user = currentUser(ex);
                if (!ex.getRequestURI().getPath().equals(path)) { // "/" would otherwise match everything
                    ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                    byte[] body = layout(ex, user, "Not found", "", Template.of("not-found").render())
                            .getBytes(StandardCharsets.UTF_8);
                    ex.sendResponseHeaders(404, body.length);
                    ex.getResponseBody().write(body);
                    return;
                }
                // loading page first: on the first visit, whichever address was typed
                boolean firstVisit = !bootId.equals(HttpUtil.cookie(ex, "loaded"));
                if (firstVisit && "GET".equalsIgnoreCase(ex.getRequestMethod()) && !path.equals("/style.css")) {
                    showLoadingPage(ex);
                    return;
                }
                if (user == null && !PUBLIC_PATHS.contains(path)) {
                    HttpUtil.redirect(ex, withMsg("/login", "err", "Log in to continue."));
                    return;
                }
                route.handle(ex, user);
            } catch (RuntimeException e) {
                e.printStackTrace();
                HttpUtil.send(ex, 500, "text/plain", "Something went wrong: " + e.getMessage());
            } finally {
                ex.close();
            }
        });
    }

    // =================================================================== layout

    /** Fills layout.html: nav for guest or student, theme, messages, and the page content. */
    private String layout(HttpExchange ex, Student user, String title, String current, String content) {
        Map<String, String> q = HttpUtil.queryParams(ex);

        String nav;
        if (user == null) {
            nav = Template.of("nav-guest").set("navLogin", "login".equals(current) ? "current" : "").render();
        } else {
            nav = Template.of("nav-user")
                    .set("roll", user.getRollNo())
                    .set("firstName", Html.firstName(user.getName()))
                    .set("wishBadge", Html.badge(service.wishlistCount(user.getRollNo())))
                    .set("pendingBadge", Html.badge(service.pendingCount(user.getRollNo())))
                    .set("navWishlist", "wishlist".equals(current) ? "current" : "")
                    .set("navRequests", "requests".equals(current) ? "current" : "")
                    .set("navProfile", "profile".equals(current) ? "current" : "")
                    .render();
        }

        String messages = messages(ex);

        // dark mode is a cookie read by Java, no JavaScript needed
        boolean dark = "dark".equals(HttpUtil.cookie(ex, "theme"));
        String themeAttr = themeAttr(ex);

        // the page to come back to after switching theme (without old messages)
        String back = ex.getRequestURI().getPath();
        String query = ex.getRequestURI().getRawQuery();
        if (query != null && !query.contains("msg=") && !query.contains("err=")) {
            back += "?" + query;
        }

        return Template.of("layout")
                .set("title", title)
                .set("themeAttr", themeAttr)
                .set("themeNext", dark ? "light" : "dark")
                .set("themeLabel", dark ? "Light" : "Dark")
                .set("back", HttpUtil.encode(back))
                .set("q", "browse".equals(current) ? q.getOrDefault("title", "") : "")
                .set("navDashboard", "dashboard".equals(current) ? "current" : "")
                .set("navBrowse", "browse".equals(current) ? "current" : "")
                .set("navAbout", "about".equals(current) ? "current" : "")
                .set("nav", nav)
                .set("messages", messages)
                .set("content", content)
                .render();
    }

    /** The green or red message line shown after a form, read from ?msg= or ?err= in the URL. */
    private static String messages(HttpExchange ex) {
        Map<String, String> q = HttpUtil.queryParams(ex);
        StringBuilder sb = new StringBuilder();
        if (notBlank(q.get("msg"))) {
            sb.append("<p class=\"note ok\">").append(Html.esc(q.get("msg"))).append("</p>");
        }
        if (notBlank(q.get("err"))) {
            sb.append("<p class=\"note bad\">").append(Html.esc(q.get("err"))).append("</p>");
        }
        return sb.toString();
    }

    /** Adds data-theme="dark" or "light" to <html> when the student picked one (cookie). */
    private static String themeAttr(HttpExchange ex) {
        String theme = HttpUtil.cookie(ex, "theme");
        return ("dark".equals(theme) || "light".equals(theme)) ? " data-theme=\"" + theme + "\"" : "";
    }

    private void show(HttpExchange ex, Student user, String title, String current, String content) throws IOException {
        HttpUtil.html(ex, layout(ex, user, title, current, content));
    }

    // =================================================================== small helpers

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private boolean isPost(HttpExchange ex) {
        return "POST".equalsIgnoreCase(ex.getRequestMethod());
    }

    /** Form-only URLs opened directly in the browser go back to the home page. */
    private boolean notPost(HttpExchange ex) throws IOException {
        if (isPost(ex)) {
            return false;
        }
        HttpUtil.redirect(ex, "/dashboard");
        return true;
    }

    /** Sends a logged-out visitor to the login page. Returns true if it did. */
    private boolean requireLogin(HttpExchange ex, Student user) throws IOException {
        if (user == null) {
            HttpUtil.redirect(ex, withMsg("/login", "err", "Log in with your roll number first."));
            return true;
        }
        return false;
    }

    private static String withMsg(String url, String key, String text) {
        return url + (url.contains("?") ? "&" : "?") + key + "=" + HttpUtil.encode(text);
    }

    private static List<String> semesters() {
        String[] s = new String[BookExchangeService.MAX_SEMESTER];
        for (int i = 0; i < s.length; i++) {
            s[i] = String.valueOf(i + 1);
        }
        return Arrays.asList(s);
    }

    private static String emptyState(String heading, String text, String actionHtml) {
        return Template.of("empty-state").set("heading", heading).set("text", text).set("action", actionHtml).render();
    }

    /** Fills book-card.html for one book. */
    private String bookCard(Book b) {
        Student seller = service.getStudent(b.getSellerRoll());
        return Template.of("book-card")
                .set("id", b.getId())
                .set("coverClass", Html.coverClass(b.getSubject()))
                .set("title", b.getTitle())
                .set("author", b.getAuthor())
                .set("subject", b.getSubject())
                .set("semester", b.getSemester())
                .set("condition", b.getCondition())
                .set("typeTag", Html.typeTag(b))
                .set("offer", b.getOfferSummary())
                .set("sellerName", service.nameOf(b.getSellerRoll()))
                .set("sellerStars", seller == null ? "" : Html.stars(seller.getAverageRating(), seller.getRatingCount()))
                .render();
    }

    private String bookCards(List<Book> books) {
        StringBuilder sb = new StringBuilder();
        for (Book b : books) {
            sb.append(bookCard(b));
        }
        return sb.toString();
    }

    private String bookGrid(List<Book> books) {
        return "<div class=\"book-grid\">" + bookCards(books) + "</div>";
    }

    // =================================================================== loading page

    /**
     * The site always starts here:  loading page  ->  login page  ->  dashboard.
     *
     * The loading page has no JavaScript; the <meta http-equiv="refresh"> tag in splash.html
     * opens the login page after 3 seconds. It also logs the browser out, so the student must
     * log in (authenticate) every time the site is opened. It is shown first on ANY page when a
     * browser visits for the first time or after the program was restarted (see on()).
     */
    private void splash(HttpExchange ex, Student user) throws IOException {
        showLoadingPage(ex);
    }

    private void showLoadingPage(HttpExchange ex) throws IOException {
        endSession(ex); // a fresh start always needs a fresh login
        // session cookie (no Max-Age): forgotten when the browser closes
        ex.getResponseHeaders().add("Set-Cookie", "loaded=" + bootId + "; Path=/; SameSite=Lax");
        HttpUtil.html(ex, Template.of("splash")
                .set("themeAttr", themeAttr(ex))
                .set("next", "/login")
                .set("books", service.availableCount())
                .set("students", service.studentCount())
                .render());
    }

    // =================================================================== dashboard

    /** The student's own start page after logging in. */
    private void dashboard(HttpExchange ex, Student user) throws IOException {
        String me = user.getRollNo();
        List<ExchangeRequest> incoming = service.incoming(me);
        List<ExchangeRequest> outgoing = service.outgoing(me);

        // requests for my books that I still have to answer (queue order, oldest first)
        List<ExchangeRequest> waiting = incoming.stream()
                .filter(r -> r.getStatus() == ExchangeStatus.REQUESTED)
                .collect(Collectors.toList());

        // exchanges still moving: my open requests, accepted deals on my books,
        // and completed purchases I have not rated yet
        List<ExchangeRequest> active = new ArrayList<>();
        for (ExchangeRequest r : outgoing) {
            boolean needsRating = r.getStatus() == ExchangeStatus.COMPLETED && !r.isRated();
            if (!r.getStatus().isFinal() || needsRating) {
                active.add(r);
            }
        }
        for (ExchangeRequest r : incoming) {
            if (r.getStatus() == ExchangeStatus.ACCEPTED) {
                active.add(r);
            }
        }
        active.sort(Comparator.comparingLong(ExchangeRequest::getUpdatedAt).reversed());
        long activeOut = outgoing.stream().filter(r -> !r.getStatus().isFinal()).count();
        long myAvailable = service.booksOf(me).stream().filter(Book::isAvailable).count();

        // ---- "Needs your answer": accept / decline straight from the dashboard
        StringBuilder waitingHtml = new StringBuilder();
        for (ExchangeRequest r : waiting.subList(0, Math.min(4, waiting.size()))) {
            Book b = bookOrNull(r.getBookId());
            waitingHtml.append(Template.of("dash-request")
                    .set("coverClass", b == null ? "c5" : Html.coverClass(b.getSubject()))
                    .set("bookId", r.getBookId())
                    .set("bookTitle", b == null ? "Removed listing" : b.getTitle())
                    .set("buyerName", service.nameOf(r.getBuyerRoll()))
                    .set("mode", r.isWantsToBuy() ? "buy it" : "swap")
                    .set("date", Html.date(r.getCreatedAt()))
                    .set("offer", r.getOffer().isEmpty() ? "" : "<p class=\"quote\">" + Html.esc(r.getOffer()) + "</p>")
                    .set("buttons", statusButton(r, ExchangeStatus.ACCEPTED, "Accept", "", "incoming", "dashboard")
                            + statusButton(r, ExchangeStatus.DECLINED, "Decline", "ghost", "incoming", "dashboard"))
                    .render());
        }
        if (waiting.size() > 4) {
            waitingHtml.append("<p class=\"small\" style=\"padding-top:10px\"><a href=\"/requests\">")
                       .append(waiting.size() - 4).append(" more waiting</a></p>");
        }
        if (waiting.isEmpty()) {
            waitingHtml.append("<div class=\"dash-empty\"><p>No requests waiting. When someone asks for one of your "
                    + "books, you can accept or decline it here.</p><a class=\"btn ghost\" href=\"/sell\">List a book</a></div>");
        }

        // ---- "Your exchanges": where each deal is up to
        StringBuilder exchangeHtml = new StringBuilder();
        for (ExchangeRequest r : active.subList(0, Math.min(5, active.size()))) {
            Book b = bookOrNull(r.getBookId());
            boolean iAmBuyer = r.getBuyerRoll().equals(me);
            String next;
            switch (r.getStatus()) {
                case COMPLETED: next = "Rate seller"; break;
                case ACCEPTED: next = "Mark exchanged"; break;
                default: next = "Waiting for reply";
            }
            String statusName = r.getStatus().name();
            exchangeHtml.append(Template.of("dash-exchange")
                    .set("coverClass", b == null ? "c5" : Html.coverClass(b.getSubject()))
                    .set("bookId", r.getBookId())
                    .set("bookTitle", b == null ? "Removed listing" : b.getTitle())
                    .set("role", iAmBuyer ? "Seller:" : "Buyer:")
                    .set("otherName", service.nameOf(iAmBuyer ? r.getSellerRoll() : r.getBuyerRoll()))
                    .set("tracker", tracker(r.getStatus()))
                    .set("statusClass", statusName.toLowerCase())
                    .set("statusLabel", statusName.charAt(0) + statusName.substring(1).toLowerCase())
                    .set("tab", iAmBuyer ? "outgoing" : "incoming")
                    .set("next", next)
                    .render());
        }
        if (active.isEmpty()) {
            exchangeHtml.append("<div class=\"dash-empty\"><p>No exchanges in progress. Find a book you need and "
                    + "send the seller a request.</p><a class=\"btn ghost\" href=\"/browse\">Browse books</a></div>");
        }

        // ---- semester tiles: TreeMap from the service gives counts in semester order
        Map<Integer, Long> bySem = service.availableBySemester();
        StringBuilder tiles = new StringBuilder();
        for (int sem = 1; sem <= BookExchangeService.MAX_SEMESTER; sem++) {
            long n = bySem.getOrDefault(sem, 0L);
            tiles.append("<a class=\"sem-tile\" href=\"/browse?semester=").append(sem).append("\">")
                 .append("<span class=\"label\">Semester</span><strong>").append(sem).append("</strong>")
                 .append("<span class=\"muted small\">").append(n).append(n == 1 ? " book" : " books").append("</span></a>");
        }

        // ---- popular subjects
        List<Map.Entry<String, Long>> popular = service.popularSubjects(10);
        StringBuilder subjectTiles = new StringBuilder();
        for (Map.Entry<String, Long> e : popular) {
            subjectTiles.append("<a class=\"subject-tile\" href=\"/browse?subject=").append(HttpUtil.encode(e.getKey())).append("\">")
                        .append("<i class=\"swatch ").append(Html.coverClass(e.getKey())).append("\"></i><span><strong>")
                        .append(Html.esc(e.getKey())).append("</strong><br><span class=\"muted small\">")
                        .append(e.getValue()).append(e.getValue() == 1 ? " book" : " books").append("</span></span></a>");
        }
        String subjectSection = popular.isEmpty() ? "" :
                "<section class=\"wrap section\" style=\"padding-top:0\"><div class=\"section-head\"><h2>Popular subjects</h2></div>"
                + "<div class=\"subject-grid\">" + subjectTiles + "</div></section>";

        // ---- newest books from other students
        List<Book> recent = service.search("", "", "", "", "newest", true).stream()
                .filter(b -> !b.getSellerRoll().equals(me))
                .limit(10)
                .collect(Collectors.toList());
        String recentHtml = recent.isEmpty()
                ? emptyState("No books from others yet", "Check back soon, or list one of yours.",
                             "<a class=\"btn\" href=\"/sell\">List a book</a>")
                : bookGrid(recent);

        int hour = LocalTime.now().getHour();
        String greeting = hour < 12 ? "Good morning" : (hour < 17 ? "Good afternoon" : "Good evening");

        String content = Template.of("dashboard")
                .set("today", LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)))
                .set("greeting", greeting)
                .set("firstName", Html.firstName(user.getName()))
                .set("rating", Html.stars(user.getAverageRating(), user.getRatingCount()))
                .set("trades", user.getCompletedTrades())
                .set("roll", me)
                .set("waitingCount", waiting.size())
                .set("waitingClass", waiting.isEmpty() ? "" : "attn")
                .set("activeOutCount", activeOut)
                .set("listingCount", myAvailable)
                .set("wishCount", service.wishlistCount(me))
                .set("waitingList", waitingHtml.toString())
                .set("exchangeList", exchangeHtml.toString())
                .set("available", service.availableCount())
                .set("semesterTiles", tiles.toString())
                .set("recentBooks", recentHtml)
                .set("subjectSection", subjectSection)
                .render();
        show(ex, user, "Dashboard", "dashboard", content);
    }

    /** The book for a request, or null if the seller removed the listing. */
    private Book bookOrNull(int id) {
        try {
            return service.getBook(id);
        } catch (ExchangeException e) {
            return null;
        }
    }

    // =================================================================== browse

    private void browse(HttpExchange ex, Student user) throws IOException {
        Map<String, String> q = HttpUtil.queryParams(ex);
        String subject = q.getOrDefault("subject", "");
        String semester = q.getOrDefault("semester", "");
        String author = q.getOrDefault("author", "");
        String title = q.getOrDefault("title", "");
        String type = q.getOrDefault("type", "");
        String sort = q.getOrDefault("sort", "newest");

        List<Book> results = service.search(subject, semester, author, title, sort, true);
        // offer type filter, done with a stream right here
        if ("SALE".equals(type)) {
            results = results.stream().filter(b -> b.getType().allowsSale()).collect(Collectors.toList());
        } else if ("EXCHANGE".equals(type)) {
            results = results.stream().filter(b -> b.getType().allowsExchange()).collect(Collectors.toList());
        }

        String sortOptions = Html.option("newest", "Newest first", sort.equals("newest"))
                + Html.option("price", "Lowest price", sort.equals("price"))
                + Html.option("semester", "Semester", sort.equals("semester"))
                + Html.option("title", "Title A to Z", sort.equals("title"))
                + Html.option("rating", "Best-rated seller", sort.equals("rating"));
        String typeOptions = Html.option("", "Sale or swap", type.isEmpty())
                + Html.option("SALE", "Can buy", type.equals("SALE"))
                + Html.option("EXCHANGE", "Can swap", type.equals("EXCHANGE"));

        // quick semester pills keep the other filters and change only the semester
        StringBuilder pills = new StringBuilder();
        pills.append("<a class=\"chip").append(semester.isEmpty() ? " on" : "").append("\" href=\"")
             .append(browseUrl(q, "semester", "")).append("\">All</a>");
        for (String s : semesters()) {
            pills.append("<a class=\"chip").append(s.equals(semester) ? " on" : "").append("\" href=\"")
                 .append(browseUrl(q, "semester", s)).append("\">Sem ").append(s).append("</a>");
        }

        String resultsHtml = results.isEmpty()
                ? emptyState("No books match", "Try removing a filter, or check back after more students list their books.",
                             "<a class=\"btn ghost\" href=\"/browse\">Clear filters</a>")
                : bookGrid(results);

        String content = Template.of("browse")
                .set("title", title)
                .set("author", author)
                .set("subjectOptions", Html.options(service.getSubjects(), subject, "Any subject"))
                .set("semesterOptions", Html.options(semesters(), semester, "Any semester"))
                .set("typeOptions", typeOptions)
                .set("sortOptions", sortOptions)
                .set("matrixTable", matrixTable())
                .set("resultCount", results.size() + (results.size() == 1 ? " book found" : " books found"))
                .set("semesterPills", pills.toString())
                .set("results", resultsHtml)
                .render();
        show(ex, user, "Browse books", "browse", content);
    }

    /** Rebuilds the current /browse URL with one parameter changed. */
    private static String browseUrl(Map<String, String> current, String key, String value) {
        StringBuilder sb = new StringBuilder("/browse?");
        for (String k : Arrays.asList("title", "author", "subject", "semester", "type", "sort")) {
            String v = k.equals(key) ? value : current.getOrDefault(k, "");
            if (!v.isEmpty()) {
                sb.append(k).append('=').append(HttpUtil.encode(v)).append("&amp;");
            }
        }
        String url = sb.toString();
        return url.endsWith("&amp;") ? url.substring(0, url.length() - 5) : url.replace("?", "");
    }

    /** The 2D array from the service as a semester x listing-type table. */
    private String matrixTable() {
        int[][] m = service.listingMatrix();
        StringBuilder sb = new StringBuilder("<div class=\"table-wrap\"><table class=\"small\"><tr><th>Sem</th><th>Sale</th><th>Swap</th><th>Both</th></tr>");
        boolean any = false;
        for (int row = 0; row < m.length; row++) {
            int total = 0;
            for (int col = 0; col < m[row].length; col++) {
                total += m[row][col];
            }
            if (total == 0) {
                continue;
            }
            any = true;
            sb.append("<tr><td>").append(row + 1).append("</td>");
            for (int col = 0; col < m[row].length; col++) {
                sb.append("<td>").append(m[row][col]).append("</td>");
            }
            sb.append("</tr>");
        }
        sb.append("</table></div>");
        return any ? sb.toString() : "<p class=\"muted small\">No listings yet.</p>";
    }

    // =================================================================== book page

    private void bookPage(HttpExchange ex, Student user) throws IOException {
        int id = HttpUtil.intParam(HttpUtil.queryParams(ex), "id");
        Book b;
        try {
            b = service.getBook(id);
        } catch (ExchangeException e) {
            HttpUtil.redirect(ex, withMsg("/browse", "err", e.getMessage()));
            return;
        }

        boolean wished = user != null && service.isWished(user.getRollNo(), b.getId());
        String wishButton = user == null ? "" : Template.of("wish-button")
                .set("bookId", b.getId())
                .set("label", wished ? "Saved to wishlist" : "Save for later")
                .render();

        // the action area depends on who is looking
        String actionArea;
        if (user == null) {
            actionArea = "<div class=\"panel\"><p>Log in to request this book or save it to your wishlist.</p>"
                    + "<div><a class=\"btn big\" href=\"/login\">Log in to request</a></div></div>";
        } else if (user.getRollNo().equals(b.getSellerRoll())) {
            actionArea = Template.of("book-owner").set("bookId", b.getId()).render();
        } else if (b.isAvailable()) {
            String modes = "";
            if (b.getType().allowsSale()) {
                modes += Html.option("BUY", String.format("Buy it for Rs %.0f", b.getPrice()), false);
            }
            if (b.getType().allowsExchange()) {
                modes += Html.option("SWAP", "Swap one of my books for it", false);
            }
            actionArea = Template.of("book-request-form")
                    .set("bookId", b.getId())
                    .set("modeOptions", modes)
                    .set("wishButton", wishButton)
                    .render();
        } else {
            actionArea = "<form method=\"post\" action=\"/wishlist/toggle\" class=\"row-actions\">" + wishButton + "</form>";
        }

        List<Book> related = service.relatedTo(b, 4);
        String relatedHtml = related.isEmpty() ? "" : Template.of("related")
                .set("semester", b.getSemester())
                .set("cards", bookCards(related))
                .render();

        Student seller = service.getStudent(b.getSellerRoll());
        String sellerName = service.nameOf(b.getSellerRoll());
        String content = Template.of("book")
                .set("coverClass", Html.coverClass(b.getSubject()))
                .set("title", b.getTitle())
                .set("author", b.getAuthor())
                .set("subject", b.getSubject())
                .set("subjectUrl", HttpUtil.encode(b.getSubject()))
                .set("semester", b.getSemester())
                .set("condition", b.getCondition())
                .set("typeTag", Html.typeTag(b))
                .set("listed", Html.date(b.getCreatedAt()))
                .set("offer", b.getOfferSummary())
                .set("wants", b.getType().allowsExchange()
                        ? (b.getWantsInReturn().isEmpty() ? "Any book" : b.getWantsInReturn()) : "Not swapping")
                .set("availability", b.isAvailable() ? ""
                        : "<p class=\"unavailable\">This book is reserved for another student right now.</p>")
                .set("sellerRoll", b.getSellerRoll())
                .set("sellerName", sellerName)
                .set("sellerInitials", Html.initials(sellerName))
                .set("sellerStars", seller == null ? "" : Html.stars(seller.getAverageRating(), seller.getRatingCount()))
                .set("sellerTrades", seller == null ? 0 : seller.getCompletedTrades())
                .set("actionArea", actionArea)
                .set("related", relatedHtml)
                .render();
        show(ex, user, b.getTitle(), "browse", content);
    }

    private void removeBook(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user) || notPost(ex)) {
            return;
        }
        int id = HttpUtil.intParam(HttpUtil.formParams(ex), "id");
        try {
            service.removeBook(id, user.getRollNo());
            HttpUtil.redirect(ex, withMsg("/seller?roll=" + HttpUtil.encode(user.getRollNo()), "msg", "Listing removed."));
        } catch (ExchangeException e) {
            HttpUtil.redirect(ex, withMsg("/book?id=" + id, "err", e.getMessage()));
        }
    }

    // =================================================================== sell

    private void sell(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user)) {
            return;
        }
        if (isPost(ex)) {
            Map<String, String> f = HttpUtil.formParams(ex);
            try {
                Book b = service.addBook(user.getRollNo(), f.get("title"), f.get("author"), f.get("subject"),
                        f.get("semester"), f.get("condition"), f.get("type"), f.get("price"), f.get("wants"));
                HttpUtil.redirect(ex, withMsg("/book?id=" + b.getId(), "msg", "Your book is listed. It now shows in search."));
            } catch (ExchangeException e) {
                HttpUtil.redirect(ex, withMsg("/sell", "err", e.getMessage()));
            }
            return;
        }
        StringBuilder typeOptions = new StringBuilder();
        for (ListingType t : ListingType.values()) {
            typeOptions.append(Html.option(t.name(), t.getLabel(), t == ListingType.BOTH));
        }
        String content = Template.of("sell")
                .set("subjectOptions", Html.options(service.getSubjects(), "", null))
                .set("semesterOptions", Html.options(semesters(), "", null))
                .set("conditionOptions", Html.options(CONDITIONS, "Good", null))
                .set("typeOptions", typeOptions.toString())
                .render();
        show(ex, user, "List a book", "sell", content);
    }

    // =================================================================== login

    /** The logged-in student for this browser, found through the session token in the cookie. */
    private Student currentUser(HttpExchange ex) {
        String token = HttpUtil.cookie(ex, "session");
        String roll = token == null ? null : sessions.get(token);
        return service.getStudent(roll);
    }

    /** After a correct password: make a new random token and give it to the browser. */
    private void startSession(HttpExchange ex, Student student) {
        endSession(ex); // never reuse an old token
        String token = PasswordUtil.newSessionToken();
        sessions.put(token, student.getRollNo());
        HttpUtil.setCookie(ex, "session", token, false);
    }

    private void endSession(HttpExchange ex) {
        String token = HttpUtil.cookie(ex, "session");
        if (token != null) {
            sessions.remove(token);
            HttpUtil.setCookie(ex, "session", "", true);
        }
    }

    /**
     * GET shows the login form. POST checks the roll number and password:
     *   correct  -> start a session and open the dashboard
     *   wrong    -> back to the login page with an error (the password is never put in the URL)
     */
    private void login(HttpExchange ex, Student user) throws IOException {
        if (isPost(ex)) {
            Map<String, String> f = HttpUtil.formParams(ex);
            try {
                Student s = service.authenticate(f.get("roll"), f.get("password"));
                startSession(ex, s);
                HttpUtil.redirect(ex, withMsg("/dashboard", "msg", "Welcome back, " + Html.firstName(s.getName()) + "."));
            } catch (ExchangeException e) {
                String roll = f.getOrDefault("roll", "").trim().toUpperCase();
                HttpUtil.redirect(ex, withMsg("/login?roll=" + HttpUtil.encode(roll), "err", e.getMessage()));
            }
            return;
        }
        if (user != null) { // already logged in during this visit
            HttpUtil.redirect(ex, "/dashboard");
            return;
        }
        // sample students: each link fills in the roll number box (no JavaScript, just ?roll=)
        StringBuilder demo = new StringBuilder();
        for (Student s : service.allStudents().stream().limit(3).collect(Collectors.toList())) {
            demo.append("<a class=\"chip\" href=\"/login?roll=").append(HttpUtil.encode(s.getRollNo())).append("\">")
                .append(Html.esc(s.getName())).append(" <span class=\"muted\">").append(Html.esc(s.getRollNo()))
                .append("</span></a>");
        }
        String roll = HttpUtil.queryParams(ex).getOrDefault("roll", "");
        HttpUtil.html(ex, Template.of("login")
                .set("themeAttr", themeAttr(ex))
                .set("messages", messages(ex))
                .set("roll", roll)
                // put the cursor where the student needs to type next
                .set("rollFocus", roll.isEmpty() ? "autofocus" : "")
                .set("passwordFocus", roll.isEmpty() ? "" : "autofocus")
                .set("books", service.availableCount())
                .set("demoAccounts", demo.toString())
                .set("samplePassword", BookExchangeService.SAMPLE_PASSWORD)
                .render());
    }

    /** New students create an account here, then go straight to their dashboard. */
    private void register(HttpExchange ex, Student user) throws IOException {
        if (isPost(ex)) {
            Map<String, String> f = HttpUtil.formParams(ex);
            try {
                Student s = service.register(f.get("roll"), f.get("name"), f.get("password"), f.get("confirm"));
                startSession(ex, s);
                HttpUtil.redirect(ex, withMsg("/dashboard", "msg", "Account created. Welcome, " + Html.firstName(s.getName()) + "."));
            } catch (ExchangeException e) {
                // send back what they typed, except the passwords
                String back = "/register?roll=" + HttpUtil.encode(f.getOrDefault("roll", ""))
                        + "&name=" + HttpUtil.encode(f.getOrDefault("name", ""));
                HttpUtil.redirect(ex, withMsg(back, "err", e.getMessage()));
            }
            return;
        }
        if (user != null) {
            HttpUtil.redirect(ex, "/dashboard");
            return;
        }
        Map<String, String> q = HttpUtil.queryParams(ex);
        HttpUtil.html(ex, Template.of("register")
                .set("themeAttr", themeAttr(ex))
                .set("messages", messages(ex))
                .set("roll", q.getOrDefault("roll", ""))
                .set("name", q.getOrDefault("name", ""))
                .set("minLength", BookExchangeService.MIN_PASSWORD_LENGTH)
                .set("books", service.availableCount())
                .render());
    }

    private void logout(HttpExchange ex, Student user) throws IOException {
        endSession(ex);
        HttpUtil.redirect(ex, withMsg("/login", "msg", "You are logged out."));
    }

    // =================================================================== requests

    private void sendRequest(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user) || notPost(ex)) {
            return;
        }
        Map<String, String> f = HttpUtil.formParams(ex);
        int bookId = HttpUtil.intParam(f, "bookId");
        try {
            service.sendRequest(bookId, user.getRollNo(), f.get("mode"), f.get("offer"));
            HttpUtil.redirect(ex, withMsg("/requests?tab=outgoing", "msg", "Request sent. Track it here."));
        } catch (ExchangeException e) {
            HttpUtil.redirect(ex, withMsg("/book?id=" + bookId, "err", e.getMessage()));
        }
    }

    private void requestsPage(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user)) {
            return;
        }
        boolean outgoingTab = "outgoing".equals(HttpUtil.queryParams(ex).get("tab"));
        List<ExchangeRequest> in = service.incoming(user.getRollNo());
        List<ExchangeRequest> out = service.outgoing(user.getRollNo());
        List<ExchangeRequest> shown = outgoingTab ? out : in;

        StringBuilder list = new StringBuilder();
        for (ExchangeRequest r : shown) {
            list.append(requestCard(r, !outgoingTab));
        }
        if (shown.isEmpty()) {
            list.append(outgoingTab
                    ? emptyState("No requests sent", "Find a book you need and send the seller a request.",
                                 "<a class=\"btn\" href=\"/browse\">Browse books</a>")
                    : emptyState("No requests for your books", "When someone wants one of your books, it appears here.",
                                 "<a class=\"btn\" href=\"/sell\">List a book</a>"));
        }

        String content = Template.of("requests")
                .set("tabIn", outgoingTab ? "" : "on")
                .set("tabOut", outgoingTab ? "on" : "")
                .set("inCount", in.size())
                .set("outCount", out.size())
                .set("list", list.toString())
                .render();
        show(ex, user, "Requests", "requests", content);
    }

    /** Fills request-card.html, with the buttons that make sense for this status and person. */
    private String requestCard(ExchangeRequest r, boolean iAmSeller) {
        String bookTitle;
        String coverClass;
        try {
            Book b = service.getBook(r.getBookId());
            bookTitle = b.getTitle();
            coverClass = Html.coverClass(b.getSubject());
        } catch (ExchangeException e) {
            bookTitle = "Removed listing";
            coverClass = "c5";
        }
        String tab = iAmSeller ? "incoming" : "outgoing";

        ExchangeStatus s = r.getStatus();
        StringBuilder buttons = new StringBuilder();
        if (iAmSeller && s == ExchangeStatus.REQUESTED) {
            buttons.append(statusButton(r, ExchangeStatus.ACCEPTED, "Accept", "", tab))
                   .append(statusButton(r, ExchangeStatus.DECLINED, "Decline", "ghost", tab));
        }
        if (!iAmSeller && s == ExchangeStatus.REQUESTED) {
            buttons.append(statusButton(r, ExchangeStatus.CANCELLED, "Cancel request", "ghost", tab));
        }
        if (s == ExchangeStatus.ACCEPTED) {
            buttons.append(statusButton(r, ExchangeStatus.COMPLETED, "Mark exchanged", "", tab))
                   .append(statusButton(r, ExchangeStatus.CANCELLED, "Call off", "ghost", tab));
        }

        String sellerName = service.nameOf(r.getSellerRoll());
        String rateForm = "";
        if (!iAmSeller && s == ExchangeStatus.COMPLETED && !r.isRated()) {
            rateForm = Template.of("rate-form").set("requestId", r.getId()).set("sellerName", Html.firstName(sellerName)).render();
        } else if (!iAmSeller && r.isRated()) {
            rateForm = "";
        }

        String other = iAmSeller ? r.getBuyerRoll() : r.getSellerRoll();
        String statusName = s.name();
        return Template.of("request-card")
                .set("coverClass", coverClass)
                .set("bookId", r.getBookId())
                .set("bookTitle", bookTitle)
                .set("statusClass", statusName.toLowerCase())
                .set("statusLabel", statusName.charAt(0) + statusName.substring(1).toLowerCase())
                .set("mode", r.isWantsToBuy() ? "Buying" : "Swap")
                .set("updated", Html.date(r.getUpdatedAt()))
                .set("direction", iAmSeller ? "Requested by" : "Sold by")
                .set("otherRoll", other)
                .set("otherName", service.nameOf(other))
                .set("offer", r.getOffer().isEmpty() ? "" : "<p class=\"quote\">" + Html.esc(r.getOffer()) + "</p>")
                .set("tracker", tracker(s))
                .set("buttons", buttons.toString())
                .set("rateForm", rateForm)
                .render();
    }

    /** The Requested > Accepted > Exchanged progress line, built from the enum. */
    private static String tracker(ExchangeStatus s) {
        String[] labels = {"Requested", "Accepted", "Exchanged"};
        int reached;
        switch (s) {
            case ACCEPTED: reached = 2; break;
            case COMPLETED: reached = 3; break;
            default: reached = 1;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labels.length; i++) {
            if (s == ExchangeStatus.DECLINED || s == ExchangeStatus.CANCELLED) {
                if (i == 1) {
                    sb.append("<li class=\"stopped\"><span class=\"dot\"></span>")
                      .append(s == ExchangeStatus.DECLINED ? "Declined" : "Cancelled").append("</li>");
                    break;
                }
            }
            sb.append("<li class=\"").append(i < reached ? "done" : "").append("\"><span class=\"dot\"></span>")
              .append(labels[i]).append("</li>");
        }
        return sb.toString();
    }

    private static String statusButton(ExchangeRequest r, ExchangeStatus next, String label, String cls, String tab) {
        return statusButton(r, next, label, cls, tab, "");
    }

    /** Overloaded version: 'from' = "dashboard" sends the student back to the dashboard afterwards. */
    private static String statusButton(ExchangeRequest r, ExchangeStatus next, String label, String cls,
                                       String tab, String from) {
        return Template.of("status-button")
                .set("from", from)
                .set("requestId", r.getId())
                .set("status", next.name())
                .set("label", label)
                .set("buttonClass", cls)
                .set("tab", tab)
                .render();
    }

    private void changeStatus(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user) || notPost(ex)) {
            return;
        }
        Map<String, String> f = HttpUtil.formParams(ex);
        String back = "/requests?tab=" + ("outgoing".equals(f.get("tab")) ? "outgoing" : "incoming");
        if ("dashboard".equals(f.get("from"))) {
            back = "/dashboard";
        }
        try {
            ExchangeStatus next = ExchangeStatus.valueOf(f.getOrDefault("status", ""));
            service.updateStatus(HttpUtil.intParam(f, "id"), user.getRollNo(), next);
            String done = next == ExchangeStatus.COMPLETED ? "Marked as exchanged." : "Request " + next.name().toLowerCase() + ".";
            HttpUtil.redirect(ex, withMsg(back, "msg", done));
        } catch (ExchangeException | IllegalArgumentException e) { // multi-catch: checked + unchecked
            HttpUtil.redirect(ex, withMsg(back, "err", e.getMessage()));
        }
    }

    private void rate(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user) || notPost(ex)) {
            return;
        }
        Map<String, String> f = HttpUtil.formParams(ex);
        try {
            service.rateSeller(HttpUtil.intParam(f, "id"), user.getRollNo(), f.get("stars"), f.get("comment"));
            HttpUtil.redirect(ex, withMsg("/requests?tab=outgoing", "msg", "Thanks, your rating is saved."));
        } catch (ExchangeException e) {
            HttpUtil.redirect(ex, withMsg("/requests?tab=outgoing", "err", e.getMessage()));
        }
    }

    // =================================================================== wishlist

    private void wishlistPage(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user)) {
            return;
        }
        List<Book> saved = service.wishlistOf(user.getRollNo());
        String list = saved.isEmpty()
                ? emptyState("Nothing saved yet", "Tap \"Save for later\" on any book to keep it here.",
                             "<a class=\"btn\" href=\"/browse\">Browse books</a>")
                : bookGrid(saved);
        show(ex, user, "Wishlist", "wishlist", Template.of("wishlist").set("list", list).render());
    }

    private void toggleWish(HttpExchange ex, Student user) throws IOException {
        if (requireLogin(ex, user) || notPost(ex)) {
            return;
        }
        int id = HttpUtil.intParam(HttpUtil.formParams(ex), "id");
        try {
            boolean nowSaved = service.toggleWishlist(user.getRollNo(), id);
            HttpUtil.redirect(ex, withMsg("/book?id=" + id, "msg", nowSaved ? "Saved to your wishlist." : "Removed from your wishlist."));
        } catch (ExchangeException e) {
            HttpUtil.redirect(ex, withMsg("/wishlist", "err", e.getMessage()));
        }
    }

    // =================================================================== sellers

    private void sellers(HttpExchange ex, Student user) throws IOException {
        List<Student> top = service.topSellers(10);
        StringBuilder rows = new StringBuilder();
        int rank = 1;
        for (Student s : top) {
            rows.append(Template.of("seller-row")
                    .set("rank", rank++)
                    .set("initials", Html.initials(s.getName()))
                    .set("roll", s.getRollNo())
                    .set("name", s.getName())
                    .set("stars", Html.stars(s.getAverageRating(), s.getRatingCount()))
                    .set("trades", s.getCompletedTrades())
                    .render());
        }
        if (top.isEmpty()) {
            rows.append(emptyState("No rated sellers yet", "Sellers appear here after their first completed exchange.",
                    "<a class=\"btn\" href=\"/browse\">Browse books</a>"));
        }
        show(ex, user, "Top sellers", "sellers", Template.of("sellers").set("rows", rows.toString()).render());
    }

    private void sellerPage(HttpExchange ex, Student user) throws IOException {
        Student s = service.getStudent(HttpUtil.queryParams(ex).get("roll"));
        if (s == null) {
            HttpUtil.redirect(ex, withMsg("/sellers", "err", "That student was not found."));
            return;
        }
        boolean mine = user != null && user.getRollNo().equals(s.getRollNo());
        List<Book> listed = service.booksOf(s.getRollNo());

        StringBuilder reviews = new StringBuilder("<div class=\"reviews\">");
        for (Rating r : s.getRatings()) {
            StringBuilder starText = new StringBuilder();
            for (int i = 0; i < 5; i++) {
                starText.append(i < r.getStars() ? '★' : '☆');
            }
            reviews.append(Template.of("review")
                    .set("starText", starText.toString())
                    .set("comment", r.getComment().isEmpty() ? "No comment." : r.getComment())
                    .set("rater", service.nameOf(r.getRaterRoll()))
                    .set("date", Html.date(r.getCreatedAt()))
                    .render());
        }
        reviews.append("</div>");

        String content = Template.of("seller")
                .set("initials", Html.initials(s.getName()))
                .set("name", s.getName())
                .set("stars", Html.stars(s.getAverageRating(), s.getRatingCount()))
                .set("trades", s.getCompletedTrades())
                .set("listingCount", listed.size())
                .set("listings", listed.isEmpty()
                        ? emptyState("No listings", mine ? "List a book you no longer need." : "This student has nothing listed right now.",
                                     mine ? "<a class=\"btn\" href=\"/sell\">List a book</a>" : "")
                        : bookGrid(listed))
                .set("reviews", s.getRatings().isEmpty()
                        ? emptyState("No reviews yet", "Reviews appear after a completed exchange.", "")
                        : reviews.toString())
                .render();
        show(ex, user, s.getName(), mine ? "profile" : "sellers", content);
    }

    // =================================================================== about, theme, css

    private void about(HttpExchange ex, Student user) throws IOException {
        show(ex, user, "How it works", "about", Template.of("about").render());
    }

    /** Dark mode without JavaScript: save the choice in a cookie, then go back to the same page. */
    private void theme(HttpExchange ex, Student user) throws IOException {
        Map<String, String> q = HttpUtil.queryParams(ex);
        String to = "dark".equals(q.get("to")) ? "dark" : "light";
        ex.getResponseHeaders().add("Set-Cookie", "theme=" + to + "; Path=/; Max-Age=31536000; SameSite=Lax");
        String back = q.getOrDefault("back", "/dashboard");
        // only allow going back to a page on this site
        if (!back.startsWith("/") || back.startsWith("//")) {
            back = "/dashboard";
        }
        HttpUtil.redirect(ex, back);
    }

    /** Serves public/style.css from disk (Unit 8: reading a file). */
    private void css(HttpExchange ex, Student user) throws IOException {
        Path path = Paths.get("public", "style.css");
        String body = Files.exists(path) ? new String(Files.readAllBytes(path), StandardCharsets.UTF_8) : "";
        HttpUtil.send(ex, 200, "text/css", body);
    }
}
