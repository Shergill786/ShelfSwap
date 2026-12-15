package bookexchange.exception;

/**
 * Unit 3 (custom checked exception): parent of every business-rule error.
 * Because it extends Exception (not RuntimeException) the compiler forces
 * callers to handle it with try/catch or declare it with 'throws'.
 */
public class ExchangeException extends Exception {
    public ExchangeException(String message) {
        super(message);
    }
}
// comment added 
