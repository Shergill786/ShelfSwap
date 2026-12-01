package bookexchange.model;

/** Unit 1 (abstraction / interfaces): something that can receive star ratings. */
public interface Rateable {
    void addRating(Rating rating);

    double getAverageRating();

    int getRatingCount();
}
