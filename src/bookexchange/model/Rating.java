package bookexchange.model;

/** A buyer's star rating of a seller after a completed exchange. */
public class Rating {
    private final int requestId;
    private final String sellerRoll;
    private final String raterRoll;
    private final int stars;
    private final String comment;
    private final long createdAt;

    public Rating(int requestId, String sellerRoll, String raterRoll, int stars, String comment, long createdAt) {
        this.requestId = requestId;
        this.sellerRoll = sellerRoll;
        this.raterRoll = raterRoll;
        this.stars = stars;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public int getRequestId() { return requestId; }
    public String getSellerRoll() { return sellerRoll; }
    public String getRaterRoll() { return raterRoll; }
    public int getStars() { return stars; }
    public String getComment() { return comment; }
    public long getCreatedAt() { return createdAt; }
}
