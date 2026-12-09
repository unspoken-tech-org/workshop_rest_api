package com.tproject.workshop.utils;

import java.util.OptionalInt;

/** Decides whether two catalog names look alike, and how far apart they are. */
public final class CatalogSimilarity {

    private static final int MIN_KEY_LENGTH = 4;
    private static final int LONG_KEY_LENGTH = 7;

    private CatalogSimilarity() {}

    /** A catalog name with its {@code name_key}. */
    public record KeyedName(String name, String key) {

        public static KeyedName of(String name) {
            return new KeyedName(name, CatalogName.nameKey(name));
        }
    }

    /**
     * Distance between two similar names, or empty when they are not similar. The same words in
     * another order are at distance 0; otherwise the keys may differ by one edit (shorter key with
     * 4 to 6 characters) or two (7 or more).
     */
    public static OptionalInt distance(KeyedName a, KeyedName b) {
        if (a.key().isEmpty() || b.key().isEmpty()) {
            return OptionalInt.empty();
        }
        // Reordering words keeps the key length, so most pairs skip the word comparison.
        if (a.key().length() == b.key().length()
                && CatalogName.sortedWords(a.name()).equals(CatalogName.sortedWords(b.name()))) {
            return OptionalInt.of(0);
        }
        int limit = maxDistance(Math.min(a.key().length(), b.key().length()));
        if (limit == 0 || Math.abs(a.key().length() - b.key().length()) > limit) {
            return OptionalInt.empty();
        }
        int distance = editDistance(a.key(), b.key());
        return distance <= limit ? OptionalInt.of(distance) : OptionalInt.empty();
    }

    /** Model numbers tell products apart: "turbo 30" and "turbo 40" are different models. */
    public static boolean hasSameDigits(KeyedName a, KeyedName b) {
        return digits(a.key()).equals(digits(b.key()));
    }

    private static String digits(String key) {
        return key.replaceAll("[^0-9]", "");
    }

    private static int maxDistance(int shorterKeyLength) {
        if (shorterKeyLength < MIN_KEY_LENGTH) {
            return 0;
        }
        return shorterKeyLength < LONG_KEY_LENGTH ? 1 : 2;
    }

    /** Optimal string alignment: substitute, insert, delete or swap adjacent characters. */
    private static int editDistance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= b.length(); j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(d[i - 1][j - 1] + cost, Math.min(d[i - 1][j], d[i][j - 1]) + 1);
                if (i > 1
                        && j > 1
                        && a.charAt(i - 1) == b.charAt(j - 2)
                        && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return d[a.length()][b.length()];
    }
}
