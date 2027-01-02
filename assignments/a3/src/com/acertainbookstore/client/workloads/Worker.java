/**
 *
 */
package com.acertainbookstore.client.workloads;

import com.acertainbookstore.business.Book;
import com.acertainbookstore.business.BookCopy;
import com.acertainbookstore.business.StockBook;
import com.acertainbookstore.interfaces.BookStore;
import com.acertainbookstore.interfaces.StockManager;
import com.acertainbookstore.utils.BookStoreException;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

/**
 *
 * Worker represents the workload runner which runs the workloads with
 * parameters using WorkloadConfiguration and then reports the results
 *
 */
public class Worker implements Callable<WorkerRunResult> {

    private WorkloadConfiguration configuration = null;
    private int numSuccessfulFrequentBookStoreInteraction = 0;
    private int numTotalFrequentBookStoreInteraction = 0;

    public Worker(WorkloadConfiguration config) {
        configuration = config;
    }

    /**
     * Run the appropriate interaction while trying to maintain the configured
     * distributions
     *
     * Updates the counts of total runs and successful runs for customer
     * interaction
     *
     * @param chooseInteraction
     * @return
     */
    private boolean runInteraction(float chooseInteraction) {
        try {
            float percentRareStockManagerInteraction =
                configuration.getPercentRareStockManagerInteraction();
            float percentFrequentStockManagerInteraction =
                configuration.getPercentFrequentStockManagerInteraction();

            if (chooseInteraction < percentRareStockManagerInteraction) {
                runRareStockManagerInteraction();
            } else if (
                chooseInteraction <
                percentRareStockManagerInteraction +
                    percentFrequentStockManagerInteraction
            ) {
                runFrequentStockManagerInteraction();
            } else {
                numTotalFrequentBookStoreInteraction++;
                runFrequentBookStoreInteraction();
                numSuccessfulFrequentBookStoreInteraction++;
            }
        } catch (BookStoreException ex) {
            return false;
        }
        return true;
    }

    /**
     * Run the workloads trying to respect the distributions of the interactions
     * and return result in the end
     */
    public WorkerRunResult call() throws Exception {
        int count = 1;
        long startTimeInNanoSecs = 0;
        long endTimeInNanoSecs = 0;
        int successfulInteractions = 0;
        long timeForRunsInNanoSecs = 0;

        Random rand = new Random();
        float chooseInteraction;

        // Perform the warmup runs
        while (count++ <= configuration.getWarmUpRuns()) {
            chooseInteraction = rand.nextFloat() * 100f;
            runInteraction(chooseInteraction);
        }

        count = 1;
        numTotalFrequentBookStoreInteraction = 0;
        numSuccessfulFrequentBookStoreInteraction = 0;

        // Perform the actual runs
        startTimeInNanoSecs = System.nanoTime();
        while (count++ <= configuration.getNumActualRuns()) {
            chooseInteraction = rand.nextFloat() * 100f;
            if (runInteraction(chooseInteraction)) {
                successfulInteractions++;
            }
        }
        endTimeInNanoSecs = System.nanoTime();
        timeForRunsInNanoSecs += endTimeInNanoSecs - startTimeInNanoSecs;
        return new WorkerRunResult(
            successfulInteractions,
            timeForRunsInNanoSecs,
            configuration.getNumActualRuns(),
            numSuccessfulFrequentBookStoreInteraction,
            numTotalFrequentBookStoreInteraction
        );
    }

    /**
     * Runs the new stock acquisition interaction
     *
     * @throws BookStoreException
     */
    private void runRareStockManagerInteraction() throws BookStoreException {
        StockManager stockManager = configuration.getStockManager();
        Set<Integer> existingIsbns = stockManager
            .getBooks()
            .stream()
            .map(Book::getISBN)
            .collect(Collectors.toSet());

        BookSetGenerator generator = configuration.getBookSetGenerator();
        int n = configuration.getNumBooksToAdd();
        while (n > 0) {
            Set<StockBook> newBooks = generator.nextSetOfStockBooks(n);
            newBooks.removeIf(b -> existingIsbns.contains(b.getISBN()));
            stockManager.addBooks(newBooks);
            existingIsbns.addAll(newBooks.stream().map(Book::getISBN).toList());
            n -= newBooks.size();
        }
    }

    /**
     * Runs the stock replenishment interaction
     *
     * @throws BookStoreException
     */
    private void runFrequentStockManagerInteraction() throws BookStoreException {
        StockManager stockManager = configuration.getStockManager();
        int k = configuration.getNumBooksWithLeastCopies();
        int numCopies = configuration.getNumBooksToAdd();

        Set<BookCopy> candidates = stockManager
            .getBooks()
            .stream()
            .sorted((b1, b2) ->
                Integer.compare(b1.getNumCopies(), b2.getNumCopies())
            )
            .limit(k)
            .map(b -> new BookCopy(b.getISBN(), numCopies))
            .collect(Collectors.toSet());

        stockManager.addCopies(candidates);
    }

    /**
     * Runs the customer interaction
     *
     * @throws BookStoreException
     */
    private void runFrequentBookStoreInteraction() throws BookStoreException {
        BookStore bookStore = configuration.getBookStore();
        BookSetGenerator bookSetGenerator = configuration.getBookSetGenerator();
        int numEditorPicks = configuration.getNumEditorPicksToGet();
        int numBooksToBuy = configuration.getNumBooksToBuy();
        int numCopiesToBuy = configuration.getNumBookCopiesToBuy();

        Set<Integer> editorPicksIsbns = bookStore
            .getEditorPicks(numEditorPicks)
            .stream()
            .map(Book::getISBN)
            .collect(Collectors.toSet());
        Set<BookCopy> booksToBuy = bookSetGenerator
            .sampleFromSetOfISBNs(editorPicksIsbns, numBooksToBuy)
            .stream()
            .map(isbn -> new BookCopy(isbn, numCopiesToBuy))
            .collect(Collectors.toSet());
        bookStore.buyBooks(booksToBuy);
    }
}
