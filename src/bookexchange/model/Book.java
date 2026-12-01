package bookexchange.model;

/**
 * Unit 1 (class, constructor, this, static) + Unit 4 (Comparable).
 * Natural ordering of books is alphabetical by title.
 */
public class Book implements Identifiable<Integer>, Comparable<Book> {

    // static: one counter shared by ALL Book objects, so every book gets a unique id
    private static int nextId = 1;

    private final int id;
    private String title;
    private String author;
    private String subject;
    private int semester;
    private String condition;
    private ListingType type;
    private double price;          // used when type allows sale
    private String wantsInReturn;  // used when type allows exchange
    private final String sellerRoll;
    private boolean available = true;
    private final long createdAt;

    /** Constructor for a brand-new listing: id is generated automatically. */
    public Book(String title, String author, String subject, int semester, String condition,
                ListingType type, double price, String wantsInReturn, String sellerRoll) {
        this(nextId++, title, author, subject, semester, condition, type, price,
             wantsInReturn, sellerRoll, true, System.currentTimeMillis());
    }

    /** Constructor used when loading from a file: id is already known (constructor chaining). */
    public Book(int id, String title, String author, String subject, int semester, String condition,
                ListingType type, double price, String wantsInReturn, String sellerRoll,
                boolean available, long createdAt) {
        this.id = id;
        this.title = title;
        this.author = author;
        this.subject = subject;
        this.semester = semester;
        this.condition = condition;
        this.type = type;
        this.price = price;
        this.wantsInReturn = wantsInReturn;
        this.sellerRoll = sellerRoll;
        this.available = available;
        this.createdAt = createdAt;
        if (id >= nextId) {
            nextId = id + 1; // keep the counter ahead of loaded ids
        }
    }

    @Override
    public int compareTo(Book other) {
        return this.title.compareToIgnoreCase(other.title);
    }

    @Override
    public Integer getId() {
        return id; // autoboxing int -> Integer (wrapper class)
    }

    public String getTitle() { return title; }
    public String getAuthor() { return author; }
    public String getSubject() { return subject; }
    public int getSemester() { return semester; }
    public String getCondition() { return condition; }
    public ListingType getType() { return type; }
    public double getPrice() { return price; }
    public String getWantsInReturn() { return wantsInReturn; }
    public String getSellerRoll() { return sellerRoll; }
    public boolean isAvailable() { return available; }
    public long getCreatedAt() { return createdAt; }

    public void setAvailable(boolean available) { this.available = available; }

    /** Unit 2 (StringBuilder + formatting): one-line summary of the offer. */
    public String getOfferSummary() {
        StringBuilder sb = new StringBuilder();
        if (type.allowsSale()) {
            sb.append(String.format("Rs %.0f", price));
        }
        if (type == ListingType.BOTH) {
            sb.append(" or ");
        }
        if (type.allowsExchange()) {
            sb.append(type == ListingType.EXCHANGE ? "Swap for " : "swap for ")
              .append(wantsInReturn.isEmpty() ? "any book" : wantsInReturn);
        }
        return sb.toString();
    }
}
