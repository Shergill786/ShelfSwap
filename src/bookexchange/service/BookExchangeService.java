package bookexchange.service;

import bookexchange.exception.BookNotAvailableException;
import bookexchange.exception.BookNotFoundException;
import bookexchange.exception.ExchangeException;
import bookexchange.exception.InvalidInputException;
import bookexchange.exception.InvalidRatingException;
import bookexchange.exception.NotAllowedException;
import bookexchange.model.Book;
import bookexchange.model.ExchangeRequest;
import bookexchange.model.ExchangeStatus;
import bookexchange.model.ListingType;
import bookexchange.model.Rating;
import bookexchange.model.Student;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * All the rules of the book exchange live here. The web layer only calls these methods.
 *
 * Unit 4 (Collections) - which collection is used and why:
 *   Repository (LinkedHashMap) : books, students, requests by id, fast lookup + insertion order
 *   TreeSet<String>            : subjects, no duplicates, always sorted for the filter dropdown
 *   HashMap<String, Queue>     : each seller's pending requests, first come first served
 *   ArrayList<Rating>          : all ratings, simple growing list
 *   ArrayDeque (as a stack)    : recent activity, newest on top
 *   PriorityQueue + Comparator : top-rated sellers
 *
 * Unit 5 (synchronization): the web server handles requests on several threads at once,
 * so every method that CHANGES data is 'synchronized'. Without it, two buyers clicking
 * "Accept" at the same moment could both get the same book (a race condition).
 */
public class BookExchangeService {

    public static final int MAX_SEMESTER = 8;

    private final Repository<String, Student> students = new Repository<>();
    private final Repository<Integer, Book> books = new Repository<>();
    private final Repository<Integer, ExchangeRequest> requests = new Repository<>();
    private final List<Rating> ratings = new ArrayList<>();
    private final Set<String> subjects = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, Queue<Integer>> pendingBySeller = new HashMap<>();
    private final Deque<String> recentActivity = new ArrayDeque<>();

    // wishlist: roll number -> saved book ids. LinkedHashSet = no duplicates + keeps the order saved
    private final Map<String, Set<Integer>> wishlists = new HashMap<>();

    // ------------------------------------------------------------------ wishlist

    /** Adds the book if it is not saved yet, removes it if it is. Returns true if now saved. */
    public synchronized boolean toggleWishlist(String rollNo, int bookId) throws BookNotFoundException {
        getBook(bookId); // throws if the book does not exist
        Set<Integer> saved = wishlists.computeIfAbsent(rollNo, k -> new java.util.LinkedHashSet<>());
        if (saved.remove(bookId)) {
            return false;
        }
        saved.add(bookId);
        return true;
    }

    public synchronized boolean isWished(String rollNo, int bookId) {
        Set<Integer> saved = wishlists.get(rollNo);
        return saved != null && saved.contains(bookId);
    }

    /** Saved books that still exist, most recently saved first. */
    public synchronized List<Book> wishlistOf(String rollNo) {
        List<Book> result = new ArrayList<>();
        for (Integer id : wishlists.getOrDefault(rollNo, new java.util.LinkedHashSet<>())) {
            books.findById(id).ifPresent(result::add);
        }
        java.util.Collections.reverse(result);
        return result;
    }

    public synchronized int wishlistCount(String rollNo) {
        return wishlistOf(rollNo).size();
    }

    public synchronized Map<String, Set<Integer>> allWishlists() {
        return new HashMap<>(wishlists);
    }

    public synchronized void restoreWish(String rollNo, int bookId) {
        wishlists.computeIfAbsent(rollNo, k -> new java.util.LinkedHashSet<>()).add(bookId);
    }

    // ------------------------------------------------------------------ site stats

    public synchronized int availableCount() {
        return (int) books.findAll().stream().filter(Book::isAvailable).count();
    }

    public synchronized int studentCount() {
        return students.size();
    }

    public synchronized int completedCount() {
        return (int) requests.findAll().stream().filter(r -> r.getStatus() == ExchangeStatus.COMPLETED).count();
    }

    /** Unit 7 (streams): subjects with the most available books, for the home page tiles. */
    public synchronized List<Map.Entry<String, Long>> popularSubjects(int limit) {
        Map<String, Long> counts = books.findAll().stream()
                .filter(Book::isAvailable)
                .collect(Collectors.groupingBy(Book::getSubject, TreeMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(limit)
                .collect(Collectors.toList());
    }

    /** Other available books in the same subject or semester, for "You may also need". */
    public synchronized List<Book> relatedTo(Book book, int limit) {
        return books.findAll().stream()
                .filter(b -> b.getId() != book.getId().intValue() && b.isAvailable())
                .filter(b -> b.getSubject().equalsIgnoreCase(book.getSubject()) || b.getSemester() == book.getSemester())
                .sorted(Comparator.comparing((Book b) -> !b.getSubject().equalsIgnoreCase(book.getSubject())))
                .limit(limit)
                .collect(Collectors.toList());
    }

    // ------------------------------------------------------------------ students

    /** Password every sample student from the seed folder starts with. */
    public static final String SAMPLE_PASSWORD = "pass123";
    public static final int MIN_PASSWORD_LENGTH = 6;

    /**
     * Authentication: returns the student only if the roll number exists AND the password matches.
     * The error message is the same for both cases, so it does not reveal which roll numbers exist.
     */
    public Student authenticate(String rollNo, String password) throws ExchangeException {
        String roll = rollNo == null ? "" : rollNo.trim().toUpperCase();
        if (roll.isEmpty() || password == null || password.isEmpty()) {
            throw new InvalidInputException("Enter your roll number and password.");
        }
        Student student = getStudent(roll);
        if (student == null || !student.checkPassword(password)) {
            throw new NotAllowedException("Wrong roll number or password.");
        }
        return student;
    }

    /** Creates a new account after checking every field. */
    public synchronized Student register(String rollNo, String name, String password, String confirm)
            throws InvalidInputException {
        String roll = requireText(rollNo, "Roll number").toUpperCase();
        // Unit 2 (String methods): roll number must be letters/digits only, 4-15 chars
        if (!roll.matches("[A-Z0-9]{4,15}")) {
            throw new InvalidInputException("Roll number must be 4 to 15 letters or digits, with no spaces.");
        }
        if (students.exists(roll)) {
            throw new InvalidInputException("That roll number already has an account. Log in instead.");
        }
        String cleanName = requireText(name, "Name");
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new InvalidInputException("Password must be at least " + MIN_PASSWORD_LENGTH + " characters.");
        }
        if (!password.equals(confirm)) {
            throw new InvalidInputException("The two passwords do not match.");
        }
        Student student = new Student(roll, cleanName);
        student.setPassword(password);
        students.save(student);
        logActivity(student.getName() + " joined");
        return student;
    }

    public Student getStudent(String rollNo) {
        return rollNo == null ? null : students.findById(rollNo).orElse(null);
    }

    public String nameOf(String rollNo) {
        Student s = getStudent(rollNo);
        return s == null ? rollNo : s.getName();
    }

    // ------------------------------------------------------------------ listings

    public synchronized Book addBook(String sellerRoll, String title, String author, String subject,
                                     String semesterText, String condition, String typeText,
                                     String priceText, String wantsInReturn) throws InvalidInputException {
        int semester = parseIntInRange(semesterText, "Semester", 1, MAX_SEMESTER);
        ListingType type;
        try {
            type = ListingType.valueOf(requireText(typeText, "Listing type"));
        } catch (IllegalArgumentException e) { // unchecked exception from valueOf
            throw new InvalidInputException("Choose sale, exchange, or both.");
        }

        double price = 0;
        if (type.allowsSale()) {
            try {
                price = Double.parseDouble(requireText(priceText, "Price")); // wrapper class parsing
            } catch (NumberFormatException e) {
                throw new InvalidInputException("Price must be a number, for example 250.");
            }
            if (price <= 0 || price > 10000) {
                throw new InvalidInputException("Price must be between 1 and 10000.");
            }
        }

        String cleanSubject = toTitleCase(requireText(subject, "Subject"));
        Book book = new Book(requireText(title, "Title"), requireText(author, "Author"), cleanSubject,
                semester, requireText(condition, "Condition"), type, price,
                wantsInReturn == null ? "" : wantsInReturn.trim(), sellerRoll);
        books.save(book);
        subjects.add(cleanSubject);
        logActivity(nameOf(sellerRoll) + " listed \"" + book.getTitle() + "\"");
        return book;
    }

    public Book getBook(int id) throws BookNotFoundException {
        return books.findById(id).orElseThrow(() -> new BookNotFoundException(id));
    }

    /** Seller removes their own listing (only if no exchange is in progress). */
    public synchronized void removeBook(int bookId, String actorRoll) throws ExchangeException {
        Book book = getBook(bookId);
        if (!book.getSellerRoll().equals(actorRoll)) {
            throw new NotAllowedException("You can only remove your own listings.");
        }
        boolean inProgress = requests.findAll().stream()
                .anyMatch(r -> r.getBookId() == bookId && r.getStatus() == ExchangeStatus.ACCEPTED);
        if (inProgress) {
            throw new NotAllowedException("This book has an accepted exchange. Complete or cancel it first.");
        }
        // Unit 4 (Iterator): cancel open requests for this book while walking the list safely
        Iterator<ExchangeRequest> it = requests.findAll().iterator();
        while (it.hasNext()) {
            ExchangeRequest r = it.next();
            if (r.getBookId() == bookId && r.getStatus() == ExchangeStatus.REQUESTED) {
                r.setStatus(ExchangeStatus.CANCELLED);
                removeFromQueue(r);
            }
        }
        books.delete(bookId);
    }

    /**
     * Unit 7 (Stream pipeline): filter -> sort -> collect.
     * Every filter is optional; an empty field means "any".
     */
    public List<Book> search(String subject, String semesterText, String author, String title,
                             String sort, boolean onlyAvailable) {
        Stream<Book> stream = books.findAll().stream();

        if (onlyAvailable) {
            stream = stream.filter(Book::isAvailable);
        }
        if (notBlank(subject)) {
            stream = stream.filter(b -> b.getSubject().equalsIgnoreCase(subject.trim()));
        }
        if (notBlank(semesterText)) {
            try {
                int sem = Integer.parseInt(semesterText.trim());
                stream = stream.filter(b -> b.getSemester() == sem);
            } catch (NumberFormatException ignored) {
                // bad semester in the URL: ignore that filter instead of failing the page
            }
        }
        if (notBlank(author)) {
            String a = author.trim().toLowerCase();
            stream = stream.filter(b -> b.getAuthor().toLowerCase().contains(a));
        }
        if (notBlank(title)) {
            String t = title.trim().toLowerCase();
            stream = stream.filter(b -> b.getTitle().toLowerCase().contains(t));
        }
        return stream.sorted(comparatorFor(sort)).collect(Collectors.toList());
    }

    /** Unit 4 (Comparator) + Unit 7 (lambdas / method references). */
    private Comparator<Book> comparatorFor(String sort) {
        if ("price".equals(sort)) {
            return Comparator.comparingDouble(Book::getPrice);
        }
        if ("semester".equals(sort)) {
            return Comparator.comparingInt(Book::getSemester).thenComparing(Comparator.naturalOrder());
        }
        if ("title".equals(sort)) {
            return Comparator.naturalOrder(); // uses Book.compareTo (Comparable)
        }
        if ("rating".equals(sort)) {
            return Comparator.comparingDouble((Book b) -> sellerRating(b.getSellerRoll())).reversed();
        }
        // default: newest first
        return Comparator.comparingLong(Book::getCreatedAt).reversed();
    }

    public Set<String> getSubjects() {
        return subjects;
    }

    public List<Book> booksOf(String sellerRoll) {
        return books.filter(b -> b.getSellerRoll().equals(sellerRoll));
    }

    /** Unit 4 (TreeMap): number of available books per semester, in semester order. */
    public TreeMap<Integer, Long> availableBySemester() {
        return books.findAll().stream()
                .filter(Book::isAvailable)
                .collect(Collectors.groupingBy(Book::getSemester, TreeMap::new, Collectors.counting()));
    }

    /**
     * Unit 2 (2D array): rows = semester 1..8, columns = SALE / EXCHANGE / BOTH.
     * counts[2][1] = number of semester-3 books offered for exchange only.
     */
    public int[][] listingMatrix() {
        int[][] counts = new int[MAX_SEMESTER][ListingType.values().length];
        for (Book b : books.findAll()) {
            if (b.isAvailable()) {
                counts[b.getSemester() - 1][b.getType().ordinal()]++;
            }
        }
        return counts;
    }

    // ------------------------------------------------------------------ requests

    public synchronized ExchangeRequest sendRequest(int bookId, String buyerRoll, String mode, String offer)
            throws ExchangeException {
        Book book = getBook(bookId);
        if (!book.isAvailable()) {
            throw new BookNotAvailableException(book.getTitle());
        }
        if (book.getSellerRoll().equals(buyerRoll)) {
            throw new NotAllowedException("You cannot request your own book.");
        }
        boolean alreadyAsked = requests.findAll().stream().anyMatch(r ->
                r.getBookId() == bookId && r.getBuyerRoll().equals(buyerRoll) && !r.getStatus().isFinal());
        if (alreadyAsked) {
            throw new NotAllowedException("You already have an open request for this book.");
        }

        boolean wantsToBuy = "BUY".equals(mode);
        if (wantsToBuy && !book.getType().allowsSale()) {
            throw new NotAllowedException("This book is exchange only.");
        }
        if (!wantsToBuy && !book.getType().allowsExchange()) {
            throw new NotAllowedException("This book is for sale only.");
        }
        if (!wantsToBuy && !notBlank(offer)) {
            throw new InvalidInputException("Say which book you will give in exchange.");
        }

        ExchangeRequest req = new ExchangeRequest(bookId, buyerRoll, book.getSellerRoll(), wantsToBuy,
                offer == null ? "" : offer.trim());
        requests.save(req);
        enqueue(req);
        logActivity(nameOf(buyerRoll) + " requested \"" + book.getTitle() + "\"");
        return req;
    }

    /**
     * Moves a request to a new status after checking who is allowed to do it.
     * Seller: ACCEPT, DECLINE.  Buyer: CANCEL.  Either side: COMPLETE (after accepting), CANCEL accepted.
     */
    public synchronized void updateStatus(int requestId, String actorRoll, ExchangeStatus next)
            throws ExchangeException {
        ExchangeRequest req = requests.findById(requestId)
                .orElseThrow(() -> new InvalidInputException("Request not found."));
        boolean isSeller = req.getSellerRoll().equals(actorRoll);
        boolean isBuyer = req.getBuyerRoll().equals(actorRoll);
        if (!isSeller && !isBuyer) {
            throw new NotAllowedException("This request is not yours.");
        }
        if (!req.getStatus().canMoveTo(next)) {
            throw new NotAllowedException("A " + req.getStatus().name().toLowerCase()
                    + " request cannot be marked " + next.name().toLowerCase() + ".");
        }
        if ((next == ExchangeStatus.ACCEPTED || next == ExchangeStatus.DECLINED) && !isSeller) {
            throw new NotAllowedException("Only the seller can accept or decline.");
        }

        Book book = books.findById(req.getBookId()).orElse(null);

        if (next == ExchangeStatus.ACCEPTED) {
            if (book == null || !book.isAvailable()) {
                throw new BookNotAvailableException(book == null ? "This book" : book.getTitle());
            }
            book.setAvailable(false);
            // every other open request for the same book is declined automatically
            for (ExchangeRequest other : requests.findAll()) {
                if (other != req && other.getBookId() == req.getBookId()
                        && other.getStatus() == ExchangeStatus.REQUESTED) {
                    other.setStatus(ExchangeStatus.DECLINED);
                    removeFromQueue(other);
                }
            }
        }
        if (next == ExchangeStatus.CANCELLED && req.getStatus() == ExchangeStatus.ACCEPTED && book != null) {
            book.setAvailable(true); // deal fell through, book goes back on the shelf
        }
        if (next == ExchangeStatus.COMPLETED) {
            Student seller = getStudent(req.getSellerRoll());
            if (seller != null) {
                seller.incrementCompletedTrades();
            }
        }

        req.setStatus(next);
        removeFromQueue(req);
        logActivity(nameOf(actorRoll) + " marked a request " + next.name().toLowerCase());
    }

    /** Incoming requests for a seller: pending ones first in queue (FIFO) order, then the rest. */
    public List<ExchangeRequest> incoming(String sellerRoll) {
        List<ExchangeRequest> result = new ArrayList<>();
        Queue<Integer> queue = pendingBySeller.getOrDefault(sellerRoll, new LinkedList<>());
        for (Integer id : queue) {
            requests.findById(id).ifPresent(result::add);
        }
        requests.findAll().stream()
                .filter(r -> r.getSellerRoll().equals(sellerRoll) && r.getStatus() != ExchangeStatus.REQUESTED)
                .sorted(Comparator.comparingLong(ExchangeRequest::getUpdatedAt).reversed())
                .forEach(result::add);
        return result;
    }

    public List<ExchangeRequest> outgoing(String buyerRoll) {
        return requests.findAll().stream()
                .filter(r -> r.getBuyerRoll().equals(buyerRoll))
                .sorted(Comparator.comparingLong(ExchangeRequest::getUpdatedAt).reversed())
                .collect(Collectors.toList());
    }

    public int pendingCount(String sellerRoll) {
        Queue<Integer> q = pendingBySeller.get(sellerRoll);
        return q == null ? 0 : q.size();
    }

    private void enqueue(ExchangeRequest req) {
        pendingBySeller.computeIfAbsent(req.getSellerRoll(), k -> new LinkedList<>()).offer(req.getId());
    }

    private void removeFromQueue(ExchangeRequest req) {
        Queue<Integer> q = pendingBySeller.get(req.getSellerRoll());
        if (q != null) {
            q.remove(req.getId());
        }
    }

    // ------------------------------------------------------------------ ratings

    public synchronized void rateSeller(int requestId, String raterRoll, String starsText, String comment)
            throws ExchangeException {
        ExchangeRequest req = requests.findById(requestId)
                .orElseThrow(() -> new InvalidInputException("Request not found."));
        if (!req.getBuyerRoll().equals(raterRoll)) {
            throw new NotAllowedException("Only the buyer can rate this exchange.");
        }
        if (req.getStatus() != ExchangeStatus.COMPLETED) {
            throw new InvalidRatingException("You can rate only after the exchange is completed.");
        }
        if (req.isRated()) {
            throw new InvalidRatingException("You have already rated this exchange.");
        }
        int stars;
        try {
            stars = Integer.parseInt(requireText(starsText, "Stars"));
        } catch (NumberFormatException e) {
            throw new InvalidRatingException("Stars must be a whole number from 1 to 5.");
        }
        if (stars < 1 || stars > 5) {
            throw new InvalidRatingException("Stars must be from 1 to 5.");
        }
        Rating rating = new Rating(requestId, req.getSellerRoll(), raterRoll, stars,
                comment == null ? "" : comment.trim(), System.currentTimeMillis());
        addRatingInternal(rating);
        req.markRated();
        logActivity(nameOf(raterRoll) + " rated " + nameOf(req.getSellerRoll()) + " " + stars + "/5");
    }

    public double sellerRating(String sellerRoll) {
        Student s = getStudent(sellerRoll);
        return s == null ? 0 : s.getAverageRating();
    }

    /** Unit 4 (PriorityQueue with Comparator): highest average first, ties broken by trade count. */
    public List<Student> topSellers(int limit) {
        Comparator<Student> best = Comparator.comparingDouble(Student::getAverageRating)
                .thenComparingInt(Student::getCompletedTrades)
                .reversed();
        PriorityQueue<Student> heap = new PriorityQueue<>(best);
        for (Student s : students.findAll()) {
            if (s.getRatingCount() > 0 || s.getCompletedTrades() > 0) {
                heap.offer(s);
            }
        }
        List<Student> top = new ArrayList<>();
        while (!heap.isEmpty() && top.size() < limit) {
            top.add(heap.poll()); // poll() always removes the current best
        }
        return top;
    }

    // ------------------------------------------------------------------ activity

    private void logActivity(String text) {
        recentActivity.push(text);            // stack: newest on top
        while (recentActivity.size() > 8) {
            recentActivity.removeLast();      // keep only the latest 8
        }
    }

    public synchronized List<String> getRecentActivity() {
        return new ArrayList<>(recentActivity);
    }

    // ------------------------------------------------------------------ used by CsvStore

    public synchronized List<Student> allStudents() { return students.findAll(); }
    public synchronized List<Book> allBooks() { return books.findAll(); }
    public synchronized List<ExchangeRequest> allRequests() { return requests.findAll(); }
    public synchronized List<Rating> allRatings() { return new ArrayList<>(ratings); }

    public synchronized void restoreStudent(Student s) { students.save(s); }

    public synchronized void restoreBook(Book b) {
        books.save(b);
        subjects.add(b.getSubject());
    }

    public synchronized void restoreRequest(ExchangeRequest r) {
        requests.save(r);
        if (r.getStatus() == ExchangeStatus.REQUESTED) {
            enqueue(r);
        }
    }

    public synchronized void restoreRating(Rating r) { addRatingInternal(r); }

    private void addRatingInternal(Rating rating) {
        ratings.add(rating);
        Student seller = getStudent(rating.getSellerRoll());
        if (seller != null) {
            seller.addRating(rating);
        }
    }

    // ------------------------------------------------------------------ small helpers

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String requireText(String value, String field) throws InvalidInputException {
        if (!notBlank(value)) {
            throw new InvalidInputException(field + " is required.");
        }
        return value.trim();
    }

    private static int parseIntInRange(String text, String field, int min, int max) throws InvalidInputException {
        try {
            int n = Integer.parseInt(requireText(text, field));
            if (n < min || n > max) {
                throw new InvalidInputException(field + " must be between " + min + " and " + max + ".");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new InvalidInputException(field + " must be a number.");
        }
    }

    /** Unit 2 (StringBuilder): "data structures" -> "Data Structures" so subjects group together. */
    static String toTitleCase(String text) {
        StringBuilder sb = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                String rest = word.substring(1);
                // keep short all-caps words like "DBMS" or "OS" as they are
                sb.append(word.equals(word.toUpperCase()) && word.length() <= 5 ? rest : rest.toLowerCase());
            }
        }
        return sb.toString();
    }
}
