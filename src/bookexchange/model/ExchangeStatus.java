package bookexchange.model;

/**
 * Unit 1 (enums inside OOP): the life cycle of one exchange request.
 *
 *   REQUESTED --> ACCEPTED --> COMPLETED
 *       |             |
 *       +--> DECLINED +--> CANCELLED
 *       +--> CANCELLED
 */
public enum ExchangeStatus {
    REQUESTED, ACCEPTED, DECLINED, CANCELLED, COMPLETED;

    /** Returns true if moving from this status to 'next' is allowed. */
    public boolean canMoveTo(ExchangeStatus next) {
        switch (this) {
            case REQUESTED:
                return next == ACCEPTED || next == DECLINED || next == CANCELLED;
            case ACCEPTED:
                return next == COMPLETED || next == CANCELLED;
            default:
                return false; // DECLINED, CANCELLED, COMPLETED are final
        }
    }

    public boolean isFinal() {
        return this == DECLINED || this == CANCELLED || this == COMPLETED;
    }
}
