package bookexchange.exception;

/** Thrown when a form field is missing or out of range (input validation). */
public class InvalidInputException extends ExchangeException {
    public InvalidInputException(String message) {
        super(message);
    }
}
