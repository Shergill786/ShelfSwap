package bookexchange.exception;

public class BookNotAvailableException extends ExchangeException {
    public BookNotAvailableException(String title) {
        super("\"" + title + "\" is no longer available.");
    }
}
// comment added 

