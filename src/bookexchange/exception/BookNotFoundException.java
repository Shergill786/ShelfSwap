package bookexchange.exception;

public class BookNotFoundException extends ExchangeException {
    public BookNotFoundException(int bookId) {
        super("No book found with id " + bookId + ".");
    }
}
