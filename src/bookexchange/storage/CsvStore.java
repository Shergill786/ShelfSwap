package bookexchange.storage;

import bookexchange.model.Book;
import bookexchange.model.ExchangeRequest;
import bookexchange.model.ExchangeStatus;
import bookexchange.model.ListingType;
import bookexchange.model.Rating;
import bookexchange.model.Student;
import bookexchange.service.BookExchangeService;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Unit 8 (file handling + collections integration):
 * saves every collection to a CSV file and loads it back on start-up.
 *
 *   data/students.csv   data/books.csv   data/requests.csv   data/ratings.csv
 *
 * Every file is opened with try-with-resources, so it is closed even if an exception happens.
 * A broken line is skipped (and reported) instead of stopping the whole load.
 */
public class CsvStore {
    private final File folder;

    public CsvStore(String folderName) {
        this.folder = new File(folderName);
    }

    /** True once the site has saved at least once (books.csv exists in this folder). */
    public boolean hasData() {
        return new File(folder, "books.csv").exists();
    }

    // ------------------------------------------------------------------ save

    public void saveAll(BookExchangeService service) throws IOException {
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException("Could not create folder " + folder.getAbsolutePath());
        }

        List<String[]> rows = new ArrayList<>();
        for (Student s : service.allStudents()) {
            rows.add(new String[]{s.getRollNo(), s.getName(), String.valueOf(s.getCompletedTrades()),
                    s.getPasswordSalt(), s.getPasswordHash()});
        }
        write("students.csv", "roll,name,completedTrades,passwordSalt,passwordHash", rows);

        rows = new ArrayList<>();
        for (Book b : service.allBooks()) {
            rows.add(new String[]{String.valueOf(b.getId()), b.getTitle(), b.getAuthor(), b.getSubject(),
                    String.valueOf(b.getSemester()), b.getCondition(), b.getType().name(),
                    String.valueOf(b.getPrice()), b.getWantsInReturn(), b.getSellerRoll(),
                    String.valueOf(b.isAvailable()), String.valueOf(b.getCreatedAt())});
        }
        write("books.csv", "id,title,author,subject,semester,condition,type,price,wants,seller,available,createdAt", rows);

        rows = new ArrayList<>();
        for (ExchangeRequest r : service.allRequests()) {
            rows.add(new String[]{String.valueOf(r.getId()), String.valueOf(r.getBookId()), r.getBuyerRoll(),
                    r.getSellerRoll(), String.valueOf(r.isWantsToBuy()), r.getOffer(), r.getStatus().name(),
                    String.valueOf(r.isRated()), String.valueOf(r.getCreatedAt()), String.valueOf(r.getUpdatedAt())});
        }
        write("requests.csv", "id,bookId,buyer,seller,wantsToBuy,offer,status,rated,createdAt,updatedAt", rows);

        rows = new ArrayList<>();
        for (Rating r : service.allRatings()) {
            rows.add(new String[]{String.valueOf(r.getRequestId()), r.getSellerRoll(), r.getRaterRoll(),
                    String.valueOf(r.getStars()), r.getComment(), String.valueOf(r.getCreatedAt())});
        }
        write("ratings.csv", "requestId,seller,rater,stars,comment,createdAt", rows);

        rows = new ArrayList<>();
        for (java.util.Map.Entry<String, java.util.Set<Integer>> e : service.allWishlists().entrySet()) {
            for (Integer bookId : e.getValue()) {
                rows.add(new String[]{e.getKey(), String.valueOf(bookId)});
            }
        }
        write("wishlist.csv", "roll,bookId", rows);
    }

    private void write(String fileName, String header, List<String[]> rows) throws IOException {
        // write to a temp file first, then rename, so a crash never leaves a half-written file
        File tmp = new File(folder, fileName + ".tmp");
        try (BufferedWriter out = new BufferedWriter(new FileWriter(tmp))) {
            out.write(header);
            out.newLine();
            for (String[] row : rows) {
                out.write(toCsvLine(row));
                out.newLine();
            }
        }
        File target = new File(folder, fileName);
        if (target.exists() && !target.delete()) {
            throw new IOException("Could not replace " + target.getName());
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("Could not save " + target.getName());
        }
    }

    // ------------------------------------------------------------------ load

    /** Loads all four files. Order matters: students first, ratings last. */
    public void loadAll(BookExchangeService service) {
        for (String[] f : read("students.csv")) {
            Student s = new Student(f[0], f[1]);
            s.setCompletedTrades(Integer.parseInt(f[2]));
            if (f.length >= 5 && !f[3].isEmpty() && !f[4].isEmpty()) {
                s.setPasswordHash(f[3], f[4]);
            } else {
                // sample students in the seed folder have no password yet: give them the sample one
                s.setPassword(BookExchangeService.SAMPLE_PASSWORD);
            }
            service.restoreStudent(s);
        }
        for (String[] f : read("books.csv")) {
            service.restoreBook(new Book(Integer.parseInt(f[0]), f[1], f[2], f[3], Integer.parseInt(f[4]), f[5],
                    ListingType.valueOf(f[6]), Double.parseDouble(f[7]), f[8], f[9],
                    Boolean.parseBoolean(f[10]), Long.parseLong(f[11])));
        }
        for (String[] f : read("requests.csv")) {
            service.restoreRequest(new ExchangeRequest(Integer.parseInt(f[0]), Integer.parseInt(f[1]), f[2], f[3],
                    Boolean.parseBoolean(f[4]), f[5], ExchangeStatus.valueOf(f[6]), Boolean.parseBoolean(f[7]),
                    Long.parseLong(f[8]), Long.parseLong(f[9])));
        }
        for (String[] f : read("ratings.csv")) {
            service.restoreRating(new Rating(Integer.parseInt(f[0]), f[1], f[2], Integer.parseInt(f[3]),
                    f[4], Long.parseLong(f[5])));
        }
        for (String[] f : read("wishlist.csv")) {
            service.restoreWish(f[0], Integer.parseInt(f[1]));
        }
    }

    /** Reads one CSV file into rows. Missing file = empty list (first run). */
    private List<String[]> read(String fileName) {
        List<String[]> rows = new ArrayList<>();
        File file = new File(folder, fileName);
        if (!file.exists()) {
            return rows;
        }
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            String line = in.readLine(); // skip header
            int lineNo = 1;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.trim().isEmpty()) {
                    continue;
                }
                try {
                    rows.add(parseCsvLine(line));
                } catch (IllegalArgumentException e) {
                    System.err.println("Skipping " + fileName + " line " + lineNo + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Could not read " + fileName + ": " + e.getMessage());
        }
        return rows;
    }

    // ------------------------------------------------------------------ CSV helpers

    /** Wraps a value in quotes if it contains a comma, quote or newline. */
    static String toCsvLine(String[] values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            String v = values[i] == null ? "" : values[i].replace("\r", " ").replace("\n", " ");
            if (v.contains(",") || v.contains("\"")) {
                sb.append('"').append(v.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(v);
            }
        }
        return sb.toString();
    }

    /** Splits one CSV line, respecting quoted values like "Cormen, Thomas". */
    static String[] parseCsvLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (c == '"') {
                    inQuotes = false;
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                values.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (inQuotes) {
            throw new IllegalArgumentException("unclosed quote");
        }
        values.add(current.toString());
        return values.toArray(new String[0]);
    }
}
