package com.acertainbookstore.client.tests;

import static org.junit.Assert.*;

import com.acertainbookstore.business.Book;
import com.acertainbookstore.business.BookCopy;
import com.acertainbookstore.business.ImmutableStockBook;
import com.acertainbookstore.business.SingleLockConcurrentCertainBookStore;
import com.acertainbookstore.business.StockBook;
import com.acertainbookstore.business.TwoLevelLockingConcurrentCertainBookStore;
import com.acertainbookstore.client.BookStoreHTTPProxy;
import com.acertainbookstore.client.StockManagerHTTPProxy;
import com.acertainbookstore.interfaces.BookStore;
import com.acertainbookstore.interfaces.StockManager;
import com.acertainbookstore.utils.BookStoreConstants;
import com.acertainbookstore.utils.BookStoreException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * {@link BookStoreTest} tests the {@link BookStore} interface.
 *
 * @see BookStore
 */
public class BookStoreTest {
    /** The Constant TEST_ISBN. */
    private static final int TEST_ISBN = 3044560;

    /** The Constant NUM_COPIES. */
    private static final int NUM_COPIES = 5;

    /** The local test. */
    private static boolean localTest = true;

    /** Single lock test */
    private static boolean singleLock = true;

    /** The store manager. */
    private static StockManager storeManager;

    /** The client. */
    private static BookStore client;

    /**
     * Sets the up before class.
     */
    @BeforeClass
    public static void setUpBeforeClass() {
        try {
            String localTestProperty = System.getProperty(
                BookStoreConstants.PROPERTY_KEY_LOCAL_TEST
            );
            localTest =
                localTestProperty != null
                    ? Boolean.parseBoolean(localTestProperty)
                    : localTest;

            String singleLockProperty = System.getProperty(
                BookStoreConstants.PROPERTY_KEY_SINGLE_LOCK
            );
            singleLock =
                singleLockProperty != null
                    ? Boolean.parseBoolean(singleLockProperty)
                    : singleLock;

            if (localTest) {
                if (singleLock) {
                    SingleLockConcurrentCertainBookStore store =
                        new SingleLockConcurrentCertainBookStore();
                    storeManager = store;
                    client = store;
                } else {
                    TwoLevelLockingConcurrentCertainBookStore store =
                        new TwoLevelLockingConcurrentCertainBookStore();
                    storeManager = store;
                    client = store;
                }
            } else {
                storeManager = new StockManagerHTTPProxy(
                    "http://localhost:8081/stock"
                );
                client = new BookStoreHTTPProxy("http://localhost:8081");
            }

            storeManager.removeAllBooks();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Helper method to add some books.
     *
     * @param isbn
     *            the isbn
     * @param copies
     *            the copies
     * @throws BookStoreException
     *             the book store exception
     */
    public void addBooks(int isbn, int copies) throws BookStoreException {
        Set<StockBook> booksToAdd = new HashSet<StockBook>();
        StockBook book = new ImmutableStockBook(
            isbn,
            "Test of Thrones",
            "George RR Testin'",
            (float) 10,
            copies,
            0,
            0,
            0,
            false
        );
        booksToAdd.add(book);
        storeManager.addBooks(booksToAdd);
    }

    /**
     * Helper method to get the default book used by initializeBooks.
     *
     * @return the default book
     */
    public StockBook getDefaultBook() {
        return new ImmutableStockBook(
            TEST_ISBN,
            "Harry Potter and JUnit",
            "JK Unit",
            (float) 10,
            NUM_COPIES,
            0,
            0,
            0,
            false
        );
    }

    /**
     * Method to add a book, executed before every test case is run.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Before
    public void initializeBooks() throws BookStoreException {
        Set<StockBook> booksToAdd = new HashSet<StockBook>();
        booksToAdd.add(getDefaultBook());
        storeManager.addBooks(booksToAdd);
    }

    /**
     * Method to clean up the book store, execute after every test case is run.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @After
    public void cleanupBooks() throws BookStoreException {
        storeManager.removeAllBooks();
    }

    static class BookOperation {

        int isbn;
        int quantity;

        BookOperation(int isbn, int quantity) {
            this.isbn = isbn;
            this.quantity = quantity;
        }
    }

    /**
     * Test 1: Two clients C1 and C2, running in different threads, each invoke a fixed number
     * of operations, configured by a parameter, against the BookStore and StockManager
     * interfaces. Both C1 and C2 operate against the same set of books S. C1 calls
     * buyBooks, while C2 calls addCopies on S. The initial state should have a sufficient
     * number of copies in stock to execute the fixed number of operations. In the end, S
     * should end with the same number of copies in stock as they started. Otherwise, the test
     * fails, indicating that operations that perform conflicting writes to S were not atomic.
     *
     * @throws BookStoreException
     * @throws InterruptedException
     * @throws ExecutionException
     */
    @Test
    public void concurrentClientsTest1()
        throws BookStoreException, InterruptedException, ExecutionException
    {
        int nBooks = 5;
        int nOperations = 10000;

        cleanupBooks();

        Set<BookCopy> s = new HashSet<>();
        for (int isbn = 1; isbn <= nBooks; isbn++) {
            addBooks(isbn, nOperations); // enough even if C1 runs entirely first
            // buy or restock 1 of everything each time, to be sure to have conflicts
            s.add(new BookCopy(isbn, 1));
        }
        Map<Integer, Integer> expected = stockByIsbn();

        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Void> c1 = pool.submit(() -> {
                start.await();
                for (int i = 0; i < nOperations; i++) {
                    client.buyBooks(s);
                }
                return null;
            });
            Future<Void> c2 = pool.submit(() -> {
                start.await();
                for (int i = 0; i < nOperations; i++) {
                    storeManager.addCopies(s);
                }
                return null;
            });
            c1.get();
            c2.get();
        }

        assertEquals(expected, stockByIsbn());
    }

    private Map<Integer, Integer> stockByIsbn() throws BookStoreException {
        return storeManager
            .getBooks()
            .stream()
            .collect(
                Collectors.toMap(StockBook::getISBN, StockBook::getNumCopies)
            );
    }

    /**
     * Test 2: Two clients C1 and C2, running in different threads, continuously invoke oper-
     * ations against the BookStore and StockManager interfaces. C1 invokes buyBooks to
     * buy a given fixed collection of books (e.g., the Star Wars trilogy). C1 then invokes
     * addCopies to replenish the stock of the bought books. C2 continuously calls getBooks,
     * ensuring that the returned snapshot either has the quantities for all books in the given
     * collection as if they had just been bought or as if they had just been replenished. In
     * other words, the snapshots returned by getBooks must be consistent. The test fails
     * if an inconsistent snapshot is observed, and succeeds after a large enough number of
     * invocations of getBooks, configured as a parameter.
     *
     * @throws BookStoreException
     * @throws ExecutionException
     * @throws InterruptedException
     */
    @Test
    public void concurrentClientsTest2()
        throws BookStoreException, InterruptedException, ExecutionException
    {
        int nOperations = 10000;
        int initialCopies = 10;
        int nBooks = 3;

        cleanupBooks();

        Set<BookCopy> trilogy = new HashSet<>();
        for (int isbn = 1; isbn <= nBooks; isbn++) {
            addBooks(isbn, initialCopies);
            trilogy.add(new BookCopy(isbn, 1));
        }

        client.buyBooks(trilogy);
        Map<Integer, Integer> afterBuyStock = stockByIsbn();
        storeManager.addCopies(trilogy);
        Map<Integer, Integer> restockedStock = stockByIsbn();

        AtomicBoolean done = new AtomicBoolean(false);
        CyclicBarrier start = new CyclicBarrier(2);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Void> c1 = pool.submit(() -> {
                start.await();
                while (!done.get()) {
                    client.buyBooks(trilogy);
                    storeManager.addCopies(trilogy);
                }
                return null;
            });
            Future<Void> c2 = pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < nOperations; i++) {
                        Map<Integer, Integer> snapshot = stockByIsbn();
                        assertTrue("Inconsistent snapshot #" + i + ": " + snapshot,
                                snapshot.equals(afterBuyStock) || snapshot.equals(restockedStock));
                    }
                    return null;
                } finally {
                    done.set(true);
                }
            });

            c2.get();
            c1.get();
        }
    }

    @Test
    public void concurrentClientsTest3()
        throws BookStoreException, InterruptedException, ExecutionException
    {
        int isbn = TEST_ISBN;
        int initialCopies = 10;
        int nClients = 100;

        cleanupBooks();
        addBooks(isbn, initialCopies);

        Set<BookCopy> oneCopy = new HashSet<>();
        oneCopy.add(new BookCopy(isbn, 1));

        CyclicBarrier start = new CyclicBarrier(nClients);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(nClients)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < nClients; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        client.buyBooks(oneCopy);
                        successCount.incrementAndGet();
                    } catch (BookStoreException e) {
                        failureCount.incrementAndGet();
                    }
                    return null;
                }));
            }
            for (Future<Void> f : futures) {
                f.get();
            }
        }

        int s = successCount.get();
        int f = failureCount.get();
        System.out.println("Success: " + s + ", Failures: " + f);
        assertEquals(initialCopies, s);
        assertEquals(nClients - initialCopies, f);
        assertEquals(Integer.valueOf(0), stockByIsbn().get(isbn));
    }

    @Test
    public void concurrentClientsTest4()
        throws BookStoreException, InterruptedException, ExecutionException
    {
        int nClients = 50;
        int baseIsbn = 700000;
        int copiesPerBook = 7;

        cleanupBooks();

        CyclicBarrier start = new CyclicBarrier(nClients);

        try (ExecutorService pool = Executors.newFixedThreadPool(nClients)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < nClients; i++) {
                final int isbn = baseIsbn + i;
                futures.add(pool.submit(() -> {
                    start.await();
                    addBooks(isbn, copiesPerBook);
                    return null;
                }));
            }
            for (Future<Void> f : futures) {
                f.get();
            }
        }

        Map<Integer, Integer> stock = stockByIsbn();
        assertEquals(nClients, stock.size());
        for (int i = 0; i < nClients; i++) {
            assertEquals(Integer.valueOf(copiesPerBook), stock.get(baseIsbn + i));
        }
    }

    /**
     * Tests basic buyBook() functionality.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testBuyAllCopiesDefaultBook() throws BookStoreException {
        // Set of books to buy
        Set<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, NUM_COPIES));

        // Try to buy books
        client.buyBooks(booksToBuy);

        List<StockBook> listBooks = storeManager.getBooks();
        assertTrue(listBooks.size() == 1);
        StockBook bookInList = listBooks.get(0);
        StockBook addedBook = getDefaultBook();

        assertTrue(
            bookInList.getISBN() == addedBook.getISBN() &&
                bookInList.getTitle().equals(addedBook.getTitle()) &&
                bookInList.getAuthor().equals(addedBook.getAuthor()) &&
                bookInList.getPrice() == addedBook.getPrice() &&
                bookInList.getNumSaleMisses() == addedBook.getNumSaleMisses() &&
                bookInList.getAverageRating() == addedBook.getAverageRating() &&
                bookInList.getNumTimesRated() == addedBook.getNumTimesRated() &&
                bookInList.getTotalRating() == addedBook.getTotalRating() &&
                bookInList.isEditorPick() == addedBook.isEditorPick()
        );
    }

    /**
     * Tests that books with invalid ISBNs cannot be bought.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testBuyInvalidISBN() throws BookStoreException {
        List<StockBook> booksInStorePreTest = storeManager.getBooks();

        // Try to buy a book with invalid ISBN.
        HashSet<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, 1)); // valid
        booksToBuy.add(new BookCopy(-1, 1)); // invalid

        // Try to buy the books.
        try {
            client.buyBooks(booksToBuy);
            fail();
        } catch (BookStoreException ex) {}

        List<StockBook> booksInStorePostTest = storeManager.getBooks();

        // Check pre and post state are same.
        assertTrue(
            booksInStorePreTest.containsAll(booksInStorePostTest) &&
                booksInStorePreTest.size() == booksInStorePostTest.size()
        );
    }

    /**
     * Tests that books can only be bought if they are in the book store.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testBuyNonExistingISBN() throws BookStoreException {
        List<StockBook> booksInStorePreTest = storeManager.getBooks();

        // Try to buy a book with ISBN which does not exist.
        HashSet<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, 1)); // valid
        booksToBuy.add(new BookCopy(100000, 10)); // invalid

        // Try to buy the books.
        try {
            client.buyBooks(booksToBuy);
            fail();
        } catch (BookStoreException ex) {}

        List<StockBook> booksInStorePostTest = storeManager.getBooks();

        // Check pre and post state are same.
        assertTrue(
            booksInStorePreTest.containsAll(booksInStorePostTest) &&
                booksInStorePreTest.size() == booksInStorePostTest.size()
        );
    }

    /**
     * Tests that you can't buy more books than there are copies.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testBuyTooManyBooks() throws BookStoreException {
        List<StockBook> booksInStorePreTest = storeManager.getBooks();

        // Try to buy more copies than there are in store.
        HashSet<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, NUM_COPIES + 1));

        try {
            client.buyBooks(booksToBuy);
            fail();
        } catch (BookStoreException ex) {}

        List<StockBook> booksInStorePostTest = storeManager.getBooks();
        assertTrue(
            booksInStorePreTest.containsAll(booksInStorePostTest) &&
                booksInStorePreTest.size() == booksInStorePostTest.size()
        );
    }

    /**
     * Tests that you can't buy a negative number of books.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testBuyNegativeNumberOfBookCopies() throws BookStoreException {
        List<StockBook> booksInStorePreTest = storeManager.getBooks();

        // Try to buy a negative number of copies.
        HashSet<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, -1));

        try {
            client.buyBooks(booksToBuy);
            fail();
        } catch (BookStoreException ex) {}

        List<StockBook> booksInStorePostTest = storeManager.getBooks();
        assertTrue(
            booksInStorePreTest.containsAll(booksInStorePostTest) &&
                booksInStorePreTest.size() == booksInStorePostTest.size()
        );
    }

    /**
     * Tests that all books can be retrieved.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testGetBooks() throws BookStoreException {
        Set<StockBook> booksAdded = new HashSet<StockBook>();
        booksAdded.add(getDefaultBook());

        Set<StockBook> booksToAdd = new HashSet<StockBook>();
        booksToAdd.add(
            new ImmutableStockBook(
                TEST_ISBN + 1,
                "The Art of Computer Programming",
                "Donald Knuth",
                (float) 300,
                NUM_COPIES,
                0,
                0,
                0,
                false
            )
        );
        booksToAdd.add(
            new ImmutableStockBook(
                TEST_ISBN + 2,
                "The C Programming Language",
                "Dennis Ritchie and Brian Kerninghan",
                (float) 50,
                NUM_COPIES,
                0,
                0,
                0,
                false
            )
        );

        booksAdded.addAll(booksToAdd);

        storeManager.addBooks(booksToAdd);

        // Get books in store.
        List<StockBook> listBooks = storeManager.getBooks();

        // Make sure the lists equal each other.
        assertTrue(
            listBooks.containsAll(booksAdded) &&
                listBooks.size() == booksAdded.size()
        );
    }

    /**
     * Tests that a list of books with a certain feature can be retrieved.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testGetCertainBooks() throws BookStoreException {
        Set<StockBook> booksToAdd = new HashSet<StockBook>();
        booksToAdd.add(
            new ImmutableStockBook(
                TEST_ISBN + 1,
                "The Art of Computer Programming",
                "Donald Knuth",
                (float) 300,
                NUM_COPIES,
                0,
                0,
                0,
                false
            )
        );
        booksToAdd.add(
            new ImmutableStockBook(
                TEST_ISBN + 2,
                "The C Programming Language",
                "Dennis Ritchie and Brian Kerninghan",
                (float) 50,
                NUM_COPIES,
                0,
                0,
                0,
                false
            )
        );

        storeManager.addBooks(booksToAdd);

        // Get a list of ISBNs to retrieved.
        Set<Integer> isbnList = new HashSet<Integer>();
        isbnList.add(TEST_ISBN + 1);
        isbnList.add(TEST_ISBN + 2);

        // Get books with that ISBN.
        List<Book> books = client.getBooks(isbnList);

        // Make sure the lists equal each other
        assertTrue(
            books.containsAll(booksToAdd) && books.size() == booksToAdd.size()
        );
    }

    /**
     * Tests that books cannot be retrieved if ISBN is invalid.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @Test
    public void testGetInvalidIsbn() throws BookStoreException {
        List<StockBook> booksInStorePreTest = storeManager.getBooks();

        // Make an invalid ISBN.
        HashSet<Integer> isbnList = new HashSet<Integer>();
        isbnList.add(TEST_ISBN); // valid
        isbnList.add(-1); // invalid

        HashSet<BookCopy> booksToBuy = new HashSet<BookCopy>();
        booksToBuy.add(new BookCopy(TEST_ISBN, -1));

        try {
            client.getBooks(isbnList);
            fail();
        } catch (BookStoreException ex) {}

        List<StockBook> booksInStorePostTest = storeManager.getBooks();
        assertTrue(
            booksInStorePreTest.containsAll(booksInStorePostTest) &&
                booksInStorePreTest.size() == booksInStorePostTest.size()
        );
    }

    /**
     * Tear down after class.
     *
     * @throws BookStoreException
     *             the book store exception
     */
    @AfterClass
    public static void tearDownAfterClass() throws BookStoreException {
        storeManager.removeAllBooks();

        if (!localTest) {
            ((BookStoreHTTPProxy) client).stop();
            ((StockManagerHTTPProxy) storeManager).stop();
        }
    }
}
