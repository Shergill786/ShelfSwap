package bookexchange.model;

/**
 * Unit 1 (abstraction + inheritance): common data for every person in the system.
 * It is abstract because we never create a plain "User", only a Student.
 */
public abstract class User implements Identifiable<String> {
    protected final String rollNo;
    protected String name;

    protected User(String rollNo, String name) {
        this.rollNo = rollNo;   // 'this' separates the field from the parameter
        this.name = name;
    }

    @Override
    public String getId() {
        return rollNo;
    }

    public String getRollNo() {
        return rollNo;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /** Polymorphism: every subclass describes its own role. */
    public abstract String getRole();

    @Override
    public String toString() {
        return getRole() + " " + name + " (" + rollNo + ")";
    }
}
