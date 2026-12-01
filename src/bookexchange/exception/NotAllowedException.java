package bookexchange.exception;

/** Thrown when a student tries something they are not allowed to do
 *  (requesting their own book, accepting someone else's request, etc.). */
public class NotAllowedException extends ExchangeException {
    public NotAllowedException(String message) {
        super(message);
    }
}
