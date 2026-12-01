package bookexchange.model;

/**
 * Unit 1 (interfaces) + Unit 7 (generics):
 * anything stored in a Repository must be able to tell us its key.
 */
public interface Identifiable<K> {
    K getId();
}
