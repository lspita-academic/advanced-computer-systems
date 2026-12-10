package com.acertainbookstore.business;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.acertainbookstore.interfaces.BookStore;
import com.acertainbookstore.interfaces.StockManager;
import com.acertainbookstore.utils.AutoUnlock;
import com.acertainbookstore.utils.BookStoreConstants;
import com.acertainbookstore.utils.BookStoreException;
import com.acertainbookstore.utils.BookStoreUtility;

/** {@link TwoLevelLockingConcurrentCertainBookStore} implements the {@link BookStore} and
 * {@link StockManager} functionalities.
 *
 * @see BookStore
 * @see StockManager
 */
public class TwoLevelLockingConcurrentCertainBookStore implements BookStore, StockManager {
	/** The mapping of books from ISBN to {@link BookStoreBook}. */
	private Map<Integer, BookStoreBook> bookMap = null;

	private ReadWriteLock mapLock = null;
	private ReadWriteLock bookLocksLock = null;
	private Map<Integer, ReadWriteLock> bookLocks = null;

	/**
	 * Instantiates a new {@link CertainBookStore}.
	 */
	public TwoLevelLockingConcurrentCertainBookStore() {
		// Constructors are not synchronized
		bookMap = new HashMap<>();
		mapLock = new ReentrantReadWriteLock();
		bookLocksLock = new ReentrantReadWriteLock();
		bookLocks = new HashMap<>();
	}

	private AutoUnlock mapIS() {
        return AutoUnlock.lock(mapLock.readLock());
	}

	private AutoUnlock mapIX() {
	    // multiple transactions can have IX and IS at the same time
	    return AutoUnlock.lock(mapLock.readLock());
	}

	private AutoUnlock mapS() {
	    return AutoUnlock.lock(mapLock.readLock());
	}

	private AutoUnlock mapX() {
        return AutoUnlock.lock(mapLock.writeLock());
	}

	private AutoUnlock bookLocksS() {
	    return AutoUnlock.lock(bookLocksLock.readLock());
	}

	private AutoUnlock bookLocksX() {
        return AutoUnlock.lock(bookLocksLock.writeLock());
	}

	private AutoUnlock bookS(int isbn) {
        return AutoUnlock.lock(bookLocks.get(isbn).readLock());
	}

	private AutoUnlock bookX(int isbn) {
	    return AutoUnlock.lock(bookLocks.get(isbn).writeLock());
	}

	private List<AutoUnlock> lockBooksS(Collection<Integer> isbns) {
		return lockBooks(isbns, false);
	}

	private List<AutoUnlock> lockBooksX(Collection<Integer> isbns) {
		return lockBooks(isbns, true);
	}

	private List<AutoUnlock> lockBooks(Collection<Integer> isbns, boolean exclusive) {
		List<AutoUnlock> acquired = new ArrayList<>();
		try {
			// tree set removes duplicates (avoid double locking) and orders elements
			// (avoid deadlocks because everyone locks in the same order)
			for (Integer isbn : new TreeSet<>(isbns)) {
				acquired.add(exclusive ? bookX(isbn) : bookS(isbn));
			}
		} catch (RuntimeException e) {
			unlockBooks(acquired);
			throw e;
		}
		return acquired;
	}

	private void unlockBooks(List<AutoUnlock> locks) {
		if (locks == null) {
			return;
		}
		// unlock in reverse order
		for (AutoUnlock l : locks.reversed()) {
			l.close();
		}
	}

	// ------------------------------------------------------------------
	// Validation
	// ------------------------------------------------------------------

	private void validate(StockBook book) throws BookStoreException {
		int isbn = book.getISBN();
		String bookTitle = book.getTitle();
		String bookAuthor = book.getAuthor();
		int noCopies = book.getNumCopies();
		float bookPrice = book.getPrice();

		if (BookStoreUtility.isInvalidISBN(isbn)) { // Check if the book has valid ISBN
			throw new BookStoreException(BookStoreConstants.ISBN + isbn + BookStoreConstants.INVALID);
		}

		if (BookStoreUtility.isEmpty(bookTitle)) { // Check if the book has valid title
			throw new BookStoreException(BookStoreConstants.BOOK + book.toString() + BookStoreConstants.INVALID);
		}

		if (BookStoreUtility.isEmpty(bookAuthor)) { // Check if the book has valid author
			throw new BookStoreException(BookStoreConstants.BOOK + book.toString() + BookStoreConstants.INVALID);
		}

		if (BookStoreUtility.isInvalidNoCopies(noCopies)) { // Check if the book has at least one copy
			throw new BookStoreException(BookStoreConstants.BOOK + book.toString() + BookStoreConstants.INVALID);
		}

		if (bookPrice < 0.0) { // Check if the price of the book is valid
			throw new BookStoreException(BookStoreConstants.BOOK + book.toString() + BookStoreConstants.INVALID);
		}

		if (bookMap.containsKey(isbn)) {// Check if the book is not in stock
			throw new BookStoreException(BookStoreConstants.ISBN + isbn + BookStoreConstants.DUPLICATED);
		}
	}

	private void validate(BookCopy bookCopy) throws BookStoreException {
		int isbn = bookCopy.getISBN();
		int numCopies = bookCopy.getNumCopies();

		validateISBNInStock(isbn); // Check if the book has valid ISBN and in stock

		if (BookStoreUtility.isInvalidNoCopies(numCopies)) { // Check if the number of the book copy is larger than zero
			throw new BookStoreException(BookStoreConstants.NUM_COPIES + numCopies + BookStoreConstants.INVALID);
		}
	}

	private void validate(BookEditorPick editorPickArg) throws BookStoreException {
		int isbn = editorPickArg.getISBN();
		validateISBNInStock(isbn); // Check if the book has valid ISBN and in stock
	}

	private void validateISBNInStock(Integer ISBN) throws BookStoreException {
		if (BookStoreUtility.isInvalidISBN(ISBN)) { // Check if the book has valid ISBN
			throw new BookStoreException(BookStoreConstants.ISBN + ISBN + BookStoreConstants.INVALID);
		}
		if (!bookMap.containsKey(ISBN)) {// Check if the book is in stock
			throw new BookStoreException(BookStoreConstants.ISBN + ISBN + BookStoreConstants.NOT_AVAILABLE);
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see
	 * com.acertainbookstore.interfaces.StockManager#addBooks(java.util.Set)
	 */
	public void addBooks(Set<StockBook> bookSet) throws BookStoreException {
		if (bookSet == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		try (AutoUnlock x = mapX()) {
    		// Check if all are there
    		for (StockBook book : bookSet) {
    			validate(book);
    		}

    		try (AutoUnlock bookLocksX = bookLocksX()) {
                for (StockBook book : bookSet) {
        			int isbn = book.getISBN();
        			bookMap.put(isbn, new BookStoreBook(book));
                    bookLocks.put(isbn, new ReentrantReadWriteLock());
        		}
            }
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see
	 * com.acertainbookstore.interfaces.StockManager#addCopies(java.util.Set)
	 */
	public void addCopies(Set<BookCopy> bookCopiesSet) throws BookStoreException {
		int isbn;
		int numCopies;

		if (bookCopiesSet == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		// S to read the table to validate if the ISBN is in stock
		// IX for intention to write
		// X on each row we modify
		try (AutoUnlock s = mapS(); AutoUnlock ix = mapIX()) {
            for (BookCopy bookCopy : bookCopiesSet) {
     			validate(bookCopy);
      		}

			try (AutoUnlock bookLocksS = bookLocksS()) {
				List<AutoUnlock> booksX = lockBooksX(
						bookCopiesSet.stream().map(BookCopy::getISBN).toList());
				try {
					BookStoreBook book;

					// Update the number of copies
					for (BookCopy bookCopy : bookCopiesSet) {
						isbn = bookCopy.getISBN();
						numCopies = bookCopy.getNumCopies();

						book = bookMap.get(isbn);
						book.addCopies(numCopies);
					}
				} finally {
					unlockBooks(booksX);
				}
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.StockManager#getBooks()
	 */
	public List<StockBook> getBooks() {
		try (AutoUnlock is = mapIS(); AutoUnlock bookLocksS = bookLocksS()) {
			List<AutoUnlock> booksS = lockBooksS(bookMap.keySet());
			try {
				return bookMap.values().stream()
						.map(book -> book.immutableStockBook())
						.collect(Collectors.toList());
			} finally {
				unlockBooks(booksS);
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see
	 * com.acertainbookstore.interfaces.StockManager#updateEditorPicks(java.util
	 * .Set)
	 */
	public void updateEditorPicks(Set<BookEditorPick> editorPicks) throws BookStoreException {
		// Check that all ISBNs that we add/remove are there first.
		if (editorPicks == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		try (AutoUnlock s = mapS(); AutoUnlock ix = mapIX()) {
			for (BookEditorPick editorPickArg : editorPicks) {
				validate(editorPickArg);
			}

			try (AutoUnlock bookLocksS = bookLocksS()) {
				List<AutoUnlock> booksX = lockBooksX(
						editorPicks.stream().map(BookEditorPick::getISBN).toList());
				try {
					for (BookEditorPick editorPickArg : editorPicks) {
						bookMap.get(editorPickArg.getISBN()).setEditorPick(editorPickArg.isEditorPick());
					}
				} finally {
					unlockBooks(booksX);
				}
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.BookStore#buyBooks(java.util.Set)
	 */
	public void buyBooks(Set<BookCopy> bookCopiesToBuy) throws BookStoreException {
		if (bookCopiesToBuy == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		boolean saleMiss = false;
		Map<Integer, Integer> salesMisses = new HashMap<>();

		try (AutoUnlock s = mapS(); AutoUnlock ix = mapIX()) {
			// Structural validation only: needs the map lock, not the book locks.
			for (BookCopy bookCopyToBuy : bookCopiesToBuy) {
				validate(bookCopyToBuy);
			}

			try (AutoUnlock bookLocksS = bookLocksS()) {
				// Take the X locks BEFORE reading the stock, so that check and update
				// form one atomic step (otherwise: check-then-act race).
				List<AutoUnlock> booksX = lockBooksX(
						bookCopiesToBuy.stream().map(BookCopy::getISBN).toList());
				try {
					BookStoreBook book;

					for (BookCopy bookCopyToBuy : bookCopiesToBuy) {
						int isbn = bookCopyToBuy.getISBN();
						book = bookMap.get(isbn);

						if (!book.areCopiesInStore(bookCopyToBuy.getNumCopies())) {
							// If we cannot sell the copies of the book, it is a miss.
							salesMisses.put(isbn, bookCopyToBuy.getNumCopies() - book.getNumCopies());
							saleMiss = true;
						}
					}

					// We throw exception now since we want to see how many books in the
					// order incurred misses which is used by books in demand
					if (saleMiss) {
						for (Map.Entry<Integer, Integer> saleMissEntry : salesMisses.entrySet()) {
							book = bookMap.get(saleMissEntry.getKey());
							book.addSaleMiss(saleMissEntry.getValue());
						}
						throw new BookStoreException(BookStoreConstants.BOOK + BookStoreConstants.NOT_AVAILABLE);
					}

					// Then make the purchase.
					for (BookCopy bookCopyToBuy : bookCopiesToBuy) {
						book = bookMap.get(bookCopyToBuy.getISBN());
						book.buyCopies(bookCopyToBuy.getNumCopies());
					}
				} finally {
					unlockBooks(booksX);
				}
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see
	 * com.acertainbookstore.interfaces.StockManager#getBooksByISBN(java.util.
	 * Set)
	 */
	public List<StockBook> getBooksByISBN(Set<Integer> isbnSet) throws BookStoreException {
		if (isbnSet == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		// Map S instead of IS because we need to read the structure for validation
		try (AutoUnlock s = mapS(); AutoUnlock bookLocksS = bookLocksS()) {
			for (Integer ISBN : isbnSet) {
				validateISBNInStock(ISBN);
			}

			List<AutoUnlock> booksS = lockBooksS(isbnSet);
			try {
				return isbnSet.stream()
						.map(isbn -> bookMap.get(isbn).immutableStockBook())
						.collect(Collectors.toList());
			} finally {
				unlockBooks(booksS);
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.BookStore#getBooks(java.util.Set)
	 */
	public List<Book> getBooks(Set<Integer> isbnSet) throws BookStoreException {
		if (isbnSet == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		// Map S instead of IS because we need to read the structure for validation
		try (AutoUnlock s = mapS(); AutoUnlock bookLocksS = bookLocksS()) {
			// Check that all ISBNs that we rate are there to start with.
			for (Integer ISBN : isbnSet) {
				validateISBNInStock(ISBN);
			}

			List<AutoUnlock> booksS = lockBooksS(isbnSet);
			try {
				return isbnSet.stream()
						.map(isbn -> bookMap.get(isbn).immutableBook())
						.collect(Collectors.toList());
			} finally {
				unlockBooks(booksS);
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.BookStore#getEditorPicks(int)
	 */
	public List<Book> getEditorPicks(int numBooks) throws BookStoreException {
		if (numBooks < 0) {
			throw new BookStoreException("numBooks = " + numBooks + ", but it must be positive");
		}

		try (AutoUnlock is = mapIS(); AutoUnlock bookLocksS = bookLocksS()) {
			List<AutoUnlock> booksS = lockBooksS(bookMap.keySet());
			try {
				List<BookStoreBook> listAllEditorPicks = bookMap.entrySet().stream()
						.map(pair -> pair.getValue())
						.filter(book -> book.isEditorPick())
						.collect(Collectors.toList());

				// Find numBooks random indices of books that will be picked.
				Random rand = new Random();
				Set<Integer> tobePicked = new HashSet<>();
				int rangePicks = listAllEditorPicks.size();

				if (rangePicks <= numBooks) {

					// We need to add all books.
					for (int i = 0; i < listAllEditorPicks.size(); i++) {
						tobePicked.add(i);
					}
				} else {

					// We need to pick randomly the books that need to be returned.
					int randNum;

					while (tobePicked.size() < numBooks) {
						randNum = rand.nextInt(rangePicks);
						tobePicked.add(randNum);
					}
				}

				// Return all the books by the randomly chosen indices.
				return tobePicked.stream()
						.map(index -> listAllEditorPicks.get(index).immutableBook())
						.collect(Collectors.toList());
			} finally {
				unlockBooks(booksS);
			}
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.BookStore#getTopRatedBooks(int)
	 */
	@Override
	public List<Book> getTopRatedBooks(int numBooks) throws BookStoreException {
		throw new BookStoreException();
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.StockManager#getBooksInDemand()
	 */
	@Override
	public List<StockBook> getBooksInDemand() throws BookStoreException {
		throw new BookStoreException();
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.BookStore#rateBooks(java.util.Set)
	 */
	@Override
	public void rateBooks(Set<BookRating> bookRating) throws BookStoreException {
		throw new BookStoreException();
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see com.acertainbookstore.interfaces.StockManager#removeAllBooks()
	 */
	public void removeAllBooks() throws BookStoreException {
		try (AutoUnlock x = mapX(); AutoUnlock bookLocksX = bookLocksX()) {
			bookMap.clear();
			bookLocks.clear();
		}
	}

	/*
	 * (non-Javadoc)
	 *
	 * @see
	 * com.acertainbookstore.interfaces.StockManager#removeBooks(java.util.Set)
	 */
	public void removeBooks(Set<Integer> isbnSet) throws BookStoreException {
		if (isbnSet == null) {
			throw new BookStoreException(BookStoreConstants.NULL_INPUT);
		}

		try (AutoUnlock x = mapX()) {
			for (Integer ISBN : isbnSet) {
				if (BookStoreUtility.isInvalidISBN(ISBN)) {
					throw new BookStoreException(BookStoreConstants.ISBN + ISBN + BookStoreConstants.INVALID);
				}

				if (!bookMap.containsKey(ISBN)) {
					throw new BookStoreException(BookStoreConstants.ISBN + ISBN + BookStoreConstants.NOT_AVAILABLE);
				}
			}

			try (AutoUnlock bookLocksX = bookLocksX()) {
				for (int isbn : isbnSet) {
					bookMap.remove(isbn);
					bookLocks.remove(isbn);
				}
			}
		}
	}
}
