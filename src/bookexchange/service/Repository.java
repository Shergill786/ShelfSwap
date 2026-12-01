package bookexchange.service;

import bookexchange.model.Identifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Unit 7 (generics): ONE storage class reused for books, students and requests.
 *   K = key type (Integer for books, String for students)
 *   T = item type, which must be Identifiable<K>  (bounded type parameter)
 *
 * Unit 4: LinkedHashMap gives O(1) lookup by key AND remembers insertion order.
 */
public class Repository<K, T extends Identifiable<K>> {
    private final Map<K, T> items = new LinkedHashMap<>(); // diamond operator

    public void save(T item) {
        items.put(item.getId(), item);
    }

    public Optional<T> findById(K id) {
        return Optional.ofNullable(items.get(id));
    }

    public boolean exists(K id) {
        return items.containsKey(id);
    }

    public List<T> findAll() {
        return new ArrayList<>(items.values());
    }

    /** Unit 7 (lambdas + streams): pass any condition, e.g. b -> b.getSemester() == 3 */
    public List<T> filter(Predicate<T> condition) {
        return items.values().stream().filter(condition).collect(Collectors.toList());
    }

    public boolean delete(K id) {
        return items.remove(id) != null;
    }

    public int size() {
        return items.size();
    }
}
