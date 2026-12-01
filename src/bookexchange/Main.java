package bookexchange;

import bookexchange.service.BookExchangeService;
import bookexchange.storage.AutoSaveThread;
import bookexchange.storage.CsvStore;
import bookexchange.web.WebServer;

import java.io.IOException;

/**
 * Starts ShelfSwap, the student book exchange.
 *
 *   1. load saved data from the data/ folder (CSV files)
 *   2. start the auto-save thread (every 30 seconds)
 *   3. start the web server on http://localhost:8080
 *   4. on Ctrl+C, a shutdown hook saves one last time
 */
public class Main {

    public static void main(String[] args) {
        int port = 8080;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("Port must be a number. Using 8080.");
            }
        }

        BookExchangeService service = new BookExchangeService();
        CsvStore store = new CsvStore("data");
        if (store.hasData()) {
            store.loadAll(service);
        } else {
            // first run: start with the 80 sample books in the seed folder (10 per semester).
            // From now on everything is saved to and loaded from the data folder.
            new CsvStore("seed").loadAll(service);
            System.out.println("First run: loaded sample books from the seed folder.");
        }
        System.out.println("Loaded " + service.allStudents().size() + " students and "
                + service.allBooks().size() + " books.");

        AutoSaveThread autoSave = new AutoSaveThread(service, store, 30_000);
        autoSave.start();

        try {
            WebServer web = new WebServer(service, port);
            web.start();

            // Runs when you press Ctrl+C: stop the threads, then save everything
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("Saving and shutting down...");
                autoSave.interrupt();
                web.stop();
                autoSave.saveNow();
            }));

            System.out.println("ShelfSwap running at http://localhost:" + port);
            System.out.println("Press Ctrl+C to stop.");
        } catch (IOException e) {
            System.err.println("Could not start the server on port " + port + ": " + e.getMessage());
            System.err.println("Another program may be using it. Try: java -cp out bookexchange.Main 8081");
        }
    }
}
