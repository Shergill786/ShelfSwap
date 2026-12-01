package bookexchange.model;

/** One buyer's request for one book. */
public class ExchangeRequest implements Identifiable<Integer> {
    private static int nextId = 1;

    private final int id;
    private final int bookId;
    private final String buyerRoll;
    private final String sellerRoll;
    private final boolean wantsToBuy;   // true = pay money, false = swap a book
    private final String offer;         // amount or the book being offered, plus a message
    private ExchangeStatus status;
    private boolean rated;
    private final long createdAt;
    private long updatedAt;

    public ExchangeRequest(int bookId, String buyerRoll, String sellerRoll, boolean wantsToBuy, String offer) {
        this(nextId++, bookId, buyerRoll, sellerRoll, wantsToBuy, offer,
             ExchangeStatus.REQUESTED, false, System.currentTimeMillis(), System.currentTimeMillis());
    }

    public ExchangeRequest(int id, int bookId, String buyerRoll, String sellerRoll, boolean wantsToBuy,
                           String offer, ExchangeStatus status, boolean rated, long createdAt, long updatedAt) {
        this.id = id;
        this.bookId = bookId;
        this.buyerRoll = buyerRoll;
        this.sellerRoll = sellerRoll;
        this.wantsToBuy = wantsToBuy;
        this.offer = offer;
        this.status = status;
        this.rated = rated;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        if (id >= nextId) {
            nextId = id + 1;
        }
    }

    @Override
    public Integer getId() { return id; }
    public int getBookId() { return bookId; }
    public String getBuyerRoll() { return buyerRoll; }
    public String getSellerRoll() { return sellerRoll; }
    public boolean isWantsToBuy() { return wantsToBuy; }
    public String getOffer() { return offer; }
    public ExchangeStatus getStatus() { return status; }
    public boolean isRated() { return rated; }
    public long getCreatedAt() { return createdAt; }
    public long getUpdatedAt() { return updatedAt; }

    public void setStatus(ExchangeStatus status) {
        this.status = status;
        this.updatedAt = System.currentTimeMillis();
    }

    public void markRated() {
        this.rated = true;
    }
}
