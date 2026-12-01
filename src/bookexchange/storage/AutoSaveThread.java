package bookexchange.storage;

import bookexchange.service.BookExchangeService;

import java.io.IOException;

/**
 * Unit 5 (multithreading):
 *   - extends Thread and overrides run()
 *   - sleep() pauses between saves
 *   - interrupt() is how Main asks it to stop; we catch InterruptedException and exit the loop
 *   - setDaemon(true) means this thread will not keep the program alive on its own
 */
public class AutoSaveThread extends Thread {
    private final BookExchangeService service;
    private final CsvStore store;
    private final long intervalMillis;

    public AutoSaveThread(BookExchangeService service, CsvStore store, long intervalMillis) {
        super("auto-save");
        this.service = service;
        this.store = store;
        this.intervalMillis = intervalMillis;
        setDaemon(true);
    }

    @Override
    public void run() {
        while (!isInterrupted()) {
            try {
                Thread.sleep(intervalMillis);   // thread state: TIMED_WAITING
                saveNow();
            } catch (InterruptedException e) {
                break; // asked to stop
            }
        }
    }

    /** Called by this thread and by the shutdown hook. */
    public void saveNow() {
        try {
            // lock the service so no request changes data halfway through a save
            synchronized (service) {
                store.saveAll(service);
            }
        } catch (IOException e) {
            System.err.println("Auto-save failed: " + e.getMessage());
        }
    }
}
