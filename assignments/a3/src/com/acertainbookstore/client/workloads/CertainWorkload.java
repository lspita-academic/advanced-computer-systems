/**
 *
 */
package com.acertainbookstore.client.workloads;

import com.acertainbookstore.business.CertainBookStore;
import com.acertainbookstore.client.BookStoreHTTPProxy;
import com.acertainbookstore.client.StockManagerHTTPProxy;
import com.acertainbookstore.interfaces.BookStore;
import com.acertainbookstore.interfaces.StockManager;
import com.acertainbookstore.utils.BookStoreConstants;
import com.acertainbookstore.utils.BookStoreException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 *
 * CertainWorkload class runs the workloads by different workers concurrently.
 * It configures the environment for the workers using WorkloadConfiguration
 * objects and reports the metrics
 *
 */
public class CertainWorkload {

    private static final int NUM_CLIENTS = 10;
    private static final int N_INITIAL_BOOKS = 10;

    /**
     * @param args
     */
    public static void main(String[] args) throws Exception {
        int numConcurrentWorkloadThreads;
        try {
            String envWorkloadThreads = System.getenv().get(
                "NUM_CLIENTS"
            );
            numConcurrentWorkloadThreads = Integer.parseInt(envWorkloadThreads);
        } catch (Exception e) {
            numConcurrentWorkloadThreads = NUM_CLIENTS;
        }

        String serverAddress = "http://localhost:8081";
        boolean localTest = true;
        List<WorkerRunResult> workerRunResults =
            new ArrayList<WorkerRunResult>();
        List<Future<WorkerRunResult>> runResults = new ArrayList<
            Future<WorkerRunResult>
        >();

        // Initialize the RPC interfaces if its not a localTest, the variable is
        // overriden if the property is set
        String localTestProperty = System.getProperty(
            BookStoreConstants.PROPERTY_KEY_LOCAL_TEST
        );
        localTest =
            localTestProperty != null
                ? Boolean.parseBoolean(localTestProperty)
                : localTest;

        BookStore bookStore = null;
        StockManager stockManager = null;
        if (localTest) {
            CertainBookStore store = new CertainBookStore();
            bookStore = store;
            stockManager = store;
        } else {
            stockManager = new StockManagerHTTPProxy(serverAddress + "/stock");
            bookStore = new BookStoreHTTPProxy(serverAddress);
        }

        // Generate data in the bookstore before running the workload
        initializeBookStoreData(bookStore, stockManager);

        ExecutorService exec = Executors.newFixedThreadPool(
            numConcurrentWorkloadThreads
        );

        for (int i = 0; i < numConcurrentWorkloadThreads; i++) {
            WorkloadConfiguration config = new WorkloadConfiguration(
                bookStore,
                stockManager
            );
            Worker workerTask = new Worker(config);
            // Keep the futures to wait for the result from the thread
            runResults.add(exec.submit(workerTask));
        }

        // Get the results from the threads using the futures returned
        for (Future<WorkerRunResult> futureRunResult : runResults) {
            WorkerRunResult runResult = futureRunResult.get(); // blocking call
            workerRunResults.add(runResult);
        }

        exec.shutdownNow(); // shutdown the executor

        // Finished initialization, stop the clients if not localTest
        if (!localTest) {
            ((BookStoreHTTPProxy) bookStore).stop();
            ((StockManagerHTTPProxy) stockManager).stop();
        }

        reportMetric(workerRunResults);
    }

    /**
     * Computes the metrics and prints them.
     *
     * Throughput is the sum over workers of each worker's successful customer
     * interactions divided by the time of its actual runs. The per-type counters
     * only include successful interactions. Latency is approximated by the
     * average time per successful interaction of any type.
     *
     * @param workerRunResults
     */
    public static void reportMetric(
        List<WorkerRunResult> workerRunResults
    ) throws Exception {
        long totalRuns = 0;
        long successfulRuns = 0;
        long customerRuns = 0;
        long elapsedTimeInNanoSecs = 0;
        double throughput = 0;

        for (WorkerRunResult r : workerRunResults) {
            totalRuns += r.getTotalRuns();
            successfulRuns += r.getSuccessfulInteractions();
            customerRuns += r.getTotalFrequentBookStoreInteractionRuns();
            elapsedTimeInNanoSecs += r.getElapsedTimeInNanoSecs();

            if (r.getElapsedTimeInNanoSecs() > 0) {
                throughput +=
                    r.getTotalFrequentBookStoreInteractionRuns() /
                    (r.getElapsedTimeInNanoSecs() / 1e9);
            }
        }

        if (customerRuns == 0) {
            throw new IllegalStateException(
                "No successful customer interactions, nothing to measure"
            );
        }
        double latencyInMillis = elapsedTimeInNanoSecs / 1e6 / successfulRuns;
        double successRatio = (double) successfulRuns / totalRuns;
        double customerRatio = (double) customerRuns / successfulRuns;

        System.out.println("Clients: " + workerRunResults.size());
        System.out.printf("Throughput: %.2f interactions/s%n", throughput);
        System.out.printf("Approx. latency: %.4f ms%n", latencyInMillis);
        System.out.printf("Successful runs: %.2f %%%n", 100 * successRatio);
        System.out.printf(
            "Customer interactions: %.2f %%%n",
            100 * customerRatio
        );

        if (successRatio < 0.99) {
            throw new Exception("1% or more of the interactions failed");
        }
        if (Math.abs(customerRatio - 0.60) > 0.1) {
            throw new Exception("Customer interactions are not close to 60%");
        }
    }

    /**
     * Generate the data in bookstore before the workload interactions are run
     *
     * Ignores the serverAddress if its a localTest
     *
     */
    public static void initializeBookStoreData(
        BookStore bookStore,
        StockManager stockManager
    ) throws BookStoreException {
        BookSetGenerator bookSetGenerator = new BookSetGenerator();
        stockManager.removeAllBooks(); // the server keeps books between runs
        stockManager.addBooks(
            bookSetGenerator.nextSetOfStockBooks(N_INITIAL_BOOKS)
        );
    }
}
