/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The words a reader had selected when they switched views, carried with their place
 * ({@link LinePlace}) so the view switched to can mark them where they stand in it: a word in
 * the middle of a sentence in the Reading view is inside markup in the Source view, on another
 * row of a page, in a row of its own in the Graph view.
 *
 * @param words the words as they were drawn where they were selected; empty for none
 * @param to    the ordinal of the last line the selection touched, -1 when there are no words
 */
record PlaceWords(String words, int to) {

    /** No words: the place is a line. */
    static final PlaceWords NONE = new PlaceWords("", -1);

    /** The shortest word of a phrase that is looked for on its own, when the phrase is not found whole. */
    private static final int SHORTEST_WORD = 3;

    PlaceWords {
        words = words == null ? "" : words.strip();
    }

    /** @return whether there are words to mark */
    boolean any() {
        return !words.isEmpty();
    }

    /**
     * Where the words stand in a line's text as a view draws it: each place the phrase stands
     * whole, ignoring case and runs of spaces; where it stands nowhere whole — it runs onto the
     * next line, or markup stands between its words, as in the Source view — each place one of
     * its words of three letters or more stands.
     *
     * @param drawn the line's text as drawn
     * @param words the words
     * @return {@code {from, to}} offsets in {@code drawn}, in order; none when nothing is found
     */
    static List<int[]> ranges(String drawn, String words) {
        if (drawn == null || drawn.isEmpty() || words == null || words.isBlank()) {
            return List.of();
        }
        String text = drawn.toLowerCase(Locale.ROOT);
        String phrase = words.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        List<int[]> found = occurrences(text, phrase);
        if (!found.isEmpty()) {
            return found;
        }
        List<int[]> each = new ArrayList<>();
        for (String word : phrase.split("[^\\p{L}\\p{N}]+")) {
            if (word.length() >= SHORTEST_WORD) {
                each.addAll(occurrences(text, word));
            }
        }
        each.sort(Comparator.comparingInt(range -> range[0]));
        return each;
    }

    private static List<int[]> occurrences(String text, String wanted) {
        List<int[]> found = new ArrayList<>();
        for (int at = text.indexOf(wanted); at >= 0 && !wanted.isEmpty(); at = text.indexOf(wanted, at + wanted.length())) {
            found.add(new int[] {at, at + wanted.length()});
        }
        return found;
    }
}
