package com.acertainbookstore.client.workloads;

import com.acertainbookstore.business.ImmutableStockBook;
import com.acertainbookstore.business.StockBook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Helper class to generate stockbooks and isbns modelled similar to Random
 * class
 */
public class BookSetGenerator {

    private static final int GENERATE_MAX_VALUE = 50;
    private Random rnd;

    public BookSetGenerator() {
        rnd = Random.from(RandomGenerator.getDefault());
    }

    /**
     * Returns num randomly selected isbns from the input set
     *
     * @param num
     * @return
     */
    public Set<Integer> sampleFromSetOfISBNs(Set<Integer> isbns, int num) {
        List<Integer> sample = new ArrayList<>(isbns);
        Collections.shuffle(sample);
        return sample.stream().limit(num).collect(Collectors.toSet());
    }

    private String generateString() {
        return generateString(1);
    }

    private String generateString(int minLenght) {
        char charRangeStart = 'a';
        char charRangeEnd = 'z';

        return rnd
            .ints(charRangeStart, charRangeEnd + 1)
            .limit(rnd.nextInt(minLenght, GENERATE_MAX_VALUE))
            .collect(
                StringBuilder::new,
                StringBuilder::appendCodePoint,
                StringBuilder::append
            )
            .toString();
    }

    private StockBook generateStockBook() {
        int isbn = rnd.nextInt(1, Integer.MAX_VALUE - 1);
        String title = generateString();
        String author = generateString();
        float price = rnd.nextFloat(Float.MAX_VALUE - 1);
        int numCopies = rnd.nextInt(1, GENERATE_MAX_VALUE);
        int numSaleMisses = rnd.nextInt(GENERATE_MAX_VALUE);
        int numTimesRated = rnd.nextInt(GENERATE_MAX_VALUE);
        int totalRating = rnd.ints(0, 5).limit(numTimesRated).sum();
        boolean editorPick = rnd.nextBoolean();

        return new ImmutableStockBook(
            isbn,
            title,
            author,
            price,
            numCopies,
            numSaleMisses,
            numTimesRated,
            totalRating,
            editorPick
        );
    }

    /**
     * Return num stock books. For now return an ImmutableStockBook
     *
     * @param num
     * @return
     */
    public Set<StockBook> nextSetOfStockBooks(int num) {
        return Stream.generate(this::generateStockBook)
            .limit(num)
            .collect(Collectors.toSet());
    }
}
