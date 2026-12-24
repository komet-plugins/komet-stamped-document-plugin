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
package network.ike.komet.document.print;

import java.util.List;
import java.util.Set;

/**
 * What marks an item of a list: its bullet, or its number in the list's numbering style, as
 * AsciiDoc names the styles and as Asciidoctor chooses one for a list that names none.
 */
public final class ListMarks {

    /** The numbering a numbered list takes by how deep it is nested, when it names none. */
    private static final List<String> BY_DEPTH = List.of("arabic", "loweralpha", "lowerroman", "upperalpha", "upperroman");

    /** The styles that leave a list's items with no mark. */
    private static final Set<String> NO_MARK = Set.of("none", "no-bullet", "unstyled", "unnumbered");

    private static final String[] ROMAN = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
    private static final int[] ROMAN_VALUES = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};

    private ListMarks() {
    }

    /**
     * Whether a style leaves a list's items with no mark.
     *
     * @param style the list's style, or {@code null} for none
     * @return whether its items stand unmarked
     */
    public static boolean unmarked(String style) {
        return style != null && NO_MARK.contains(style);
    }

    /**
     * The bullet of an item of a bulleted list.
     *
     * @param style the list's style, or {@code null} when it names none
     * @param level how deep the list is among the lists it is within, 1 for a list in no other: a list that names no
     *              style takes its bullet by it, as a browser draws one
     * @return the bullet; empty for a list with no marks
     */
    public static String bullet(String style, int level) {
        if (unmarked(style)) {
            return "";
        }
        String named = style == null ? "" : style;
        return switch (named) {
            case "disc" -> "•";
            case "circle" -> "◦";
            case "square" -> "▪";
            default -> level <= 1 ? "•" : level == 2 ? "◦" : "▪";
        };
    }

    /**
     * The numbering a numbered list takes when it names none.
     *
     * @param level how deep the list is among numbered lists, 1 for the outermost
     * @return the style's name
     */
    public static String numbering(int level) {
        return BY_DEPTH.get(Math.clamp(level, 1, BY_DEPTH.size()) - 1);
    }

    /**
     * The number of an item of a numbered list, as its style writes it.
     *
     * @param style the list's style; one that is no numbering counts in arabic numerals
     * @param n     the item's number, from 1
     * @return the number with its full stop; empty for a list with no marks
     */
    public static String number(String style, int n) {
        if (unmarked(style)) {
            return "";
        }
        String named = style == null ? "" : style;
        String written = switch (named) {
            case "loweralpha" -> letters(n, 'a');
            case "upperalpha" -> letters(n, 'A');
            case "lowerroman" -> roman(n);
            case "upperroman" -> roman(n).toUpperCase(java.util.Locale.ROOT);
            case "lowergreek" -> n >= 1 && n <= 24 ? String.valueOf((char) ('α' + (n <= 17 ? n - 1 : n))) : Integer.toString(n);
            case "decimal" -> n < 10 && n >= 0 ? "0" + n : Integer.toString(n);
            default -> Integer.toString(n);
        };
        return written + ".";
    }

    /** A number in letters: a to z, then aa, ab and on. */
    private static String letters(int n, char first) {
        if (n < 1) {
            return Integer.toString(n);
        }
        StringBuilder out = new StringBuilder();
        for (int left = n; left > 0; left = (left - 1) / 26) {
            out.insert(0, (char) (first + (left - 1) % 26));
        }
        return out.toString();
    }

    private static String roman(int n) {
        if (n < 1 || n > 3999) {
            return Integer.toString(n);
        }
        StringBuilder out = new StringBuilder();
        int left = n;
        for (int i = 0; i < ROMAN.length; i++) {
            while (left >= ROMAN_VALUES[i]) {
                out.append(ROMAN[i]);
                left -= ROMAN_VALUES[i];
            }
        }
        return out.toString();
    }
}
