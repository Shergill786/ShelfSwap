package bookexchange.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Unit 1 (inheritance + interface implementation). */
public class Student extends User implements Rateable {
    private final List<Rating> ratings = new ArrayList<>();
    private int completedTrades;
    private String passwordSalt;   // random, different for every student
    private String passwordHash;   // PBKDF2(password + salt); the password itself is never stored

    public Student(String rollNo, String name) {
        super(rollNo, name); // calls the User constructor
    }

    @Override
    public String getRole() {
        return "Student";
    }

    @Override
    public void addRating(Rating rating) {
        ratings.add(rating);
    }

    @Override
    public double getAverageRating() {
        // Unit 7 (streams): average of all star values, 0 if none yet
        return ratings.stream().mapToInt(Rating::getStars).average().orElse(0.0);
    }

    @Override
    public int getRatingCount() {
        return ratings.size();
    }

    /** Read-only view so outside code cannot change the list (Collections utility). */
    public List<Rating> getRatings() {
        return Collections.unmodifiableList(ratings);
    }

    /** Saves a new password as salt + hash (see PasswordUtil). */
    public void setPassword(String password) {
        this.passwordSalt = bookexchange.service.PasswordUtil.newSalt();
        this.passwordHash = bookexchange.service.PasswordUtil.hash(password, passwordSalt);
    }

    /** Used when loading from students.csv, where only the salt and hash are kept. */
    public void setPasswordHash(String salt, String hash) {
        this.passwordSalt = salt;
        this.passwordHash = hash;
    }

    public boolean checkPassword(String password) {
        return bookexchange.service.PasswordUtil.matches(password, passwordSalt, passwordHash);
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public String getPasswordSalt() {
        return passwordSalt;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public int getCompletedTrades() {
        return completedTrades;
    }

    public void incrementCompletedTrades() {
        completedTrades++;
    }

    public void setCompletedTrades(int completedTrades) {
        this.completedTrades = completedTrades;
    }
}
