package bookexchange.model;

/** How a book is offered: for money, for another book, or either. */
public enum ListingType {
    SALE("For sale"),
    EXCHANGE("Exchange only"),
    BOTH("Sale or exchange");

    private final String label;

    ListingType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean allowsSale() {
        return this == SALE || this == BOTH;
    }

    public boolean allowsExchange() {
        return this == EXCHANGE || this == BOTH;
    }
}
