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

import network.ike.komet.document.print.TableCells.Part;
import network.ike.komet.document.print.TableCells.Piece;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cuts a table cell's text into the blocks it is read as, the way Asciidoctor reads a cell.
 *
 * <p>In a cell of text a blank line ends a paragraph, and nothing else is a block. In a cell of
 * blocks, the {@code a} style, the text is AsciiDoc of its own, and this reads the part of it a
 * drug label or a guide puts in a cell: paragraphs, bulleted and numbered lists nested in one
 * another, a list's style line, and a paragraph joined to an item by a {@code +}. A block of
 * another kind, a picture or a table within the cell, stays the lines it is written as.
 */
final class CellParts {

    /** An item of a bulleted list: its marker, then its text. */
    private static final Pattern BULLETED = Pattern.compile("^(-|\\*{1,5}|\u2022)[ \\t]+(.*)$");

    /** An item of a numbered list: its marker, then its text. */
    private static final Pattern NUMBERED = Pattern.compile("^(\\.{1,5}|\\d+\\.|[a-zA-Z]\\.|[IVXivx]+\\))[ \\t]+(.*)$");

    /** A line of block attributes, or a block's anchor: it draws nothing, and the block after it is a new one. */
    private static final Pattern ATTRIBUTES = Pattern.compile("^\\[(?:|[\\p{Alpha}\\p{Digit}_.#%{,\"'].*|\\[[^\\]]*\\])\\]$");

    /** A block's style, the first of its attributes: a name, which a role, an id or an option may be written onto. */
    private static final Pattern STYLE = Pattern.compile("^([\\p{Alpha}][\\w-]*)[^=]*$");

    /** The number a numbered list starts at. */
    private static final Pattern START = Pattern.compile("(?:^|,)\\s*start\\s*=\\s*\"?(\\d+)\"?");

    private CellParts() {
    }

    /** A block as it is gathered: an item or a paragraph, and the lines of its text so far. */
    private static final class Gathered {
        final boolean item;
        final int depth;
        final String marker;
        final List<Piece> pieces = new ArrayList<>();

        Gathered(boolean item, int depth, String marker) {
            this.item = item;
            this.depth = depth;
            this.marker = marker;
        }

        Part part() {
            return new Part(item, depth, marker, List.copyOf(pieces));
        }
    }

    /** A list that is open: the marker its items are written with, how it marks them, and how many it has. */
    private static final class Listed {
        final String written;
        final boolean numbered;
        final String style;
        int count;

        Listed(String written, boolean numbered, String style, int before) {
            this.written = written;
            this.numbered = numbered;
            this.style = style;
            this.count = before;
        }
    }

    /**
     * A cell of text: its paragraphs.
     *
     * @param pieces the cell's text by source line
     * @return a paragraph for each run of lines with no blank line in it
     */
    static List<Part> text(List<Piece> pieces) {
        List<Gathered> gathered = new ArrayList<>();
        Gathered open = null;
        int before = -1;
        for (Piece piece : pieces) {
            if (piece.text().isEmpty()) {
                continue;
            }
            if (open == null || piece.line() > before + 1) {
                open = new Gathered(false, 0, "");
                gathered.add(open);
            }
            open.pieces.add(piece);
            before = piece.line();
        }
        return gathered.stream().map(Gathered::part).toList();
    }

    /**
     * A cell of blocks: its paragraphs and the items of its lists, in order.
     *
     * @param pieces the cell's text by source line
     * @return the blocks; a line that only says how the next block is styled is in none
     */
    static List<Part> blocks(List<Piece> pieces) {
        List<Gathered> gathered = new ArrayList<>();
        List<Listed> lists = new ArrayList<>();                  // the lists that are open, the innermost last
        Gathered open = null;                                    // the block a line of text right under it runs on in
        String style = null;                                     // what a line of attributes says of the block after it
        int start = 0;
        boolean styled = false;
        boolean joined = false;                                  // a + stands before the next block
        int before = -1;
        for (Piece piece : pieces) {
            String text = piece.text();
            if (text.isEmpty()) {
                continue;
            }
            boolean blank = before >= 0 && piece.line() > before + 1;
            before = piece.line();
            if (text.equals("+") && !lists.isEmpty()) {
                joined = true;
                open = null;
                continue;
            }
            if (ATTRIBUTES.matcher(text).matches()) {
                String within = text.substring(1, text.length() - 1);
                int comma = within.indexOf(',');
                Matcher named = STYLE.matcher(comma < 0 ? within : within.substring(0, comma));
                style = named.matches() ? named.group(1) : null;
                Matcher from = START.matcher(within);
                start = from.find() ? Integer.parseInt(from.group(1)) : 0;
                styled = true;
                open = null;
                continue;
            }
            Matcher bulleted = BULLETED.matcher(text);
            Matcher numbered = NUMBERED.matcher(text);
            boolean item = bulleted.matches() || numbered.matches();
            // a marker right under a paragraph's line, with no list open, is the paragraph's own text
            if (item && !(lists.isEmpty() && open != null && !blank)) {
                Matcher marked = bulleted.matches() ? bulleted : numbered;
                boolean counts = marked == numbered;
                String written = counts ? kind(marked.group(1)) : marked.group(1);
                int at = lists.size() - 1;
                while (at >= 0 && !lists.get(at).written.equals(written)) {
                    at--;
                }
                Listed list;
                if (at >= 0 && !styled) {
                    lists.subList(at + 1, lists.size()).clear();
                    list = lists.get(at);
                } else {
                    if (at >= 0) {
                        lists.subList(at, lists.size()).clear();  // a list of its own, where one of its kind stood
                    }
                    list = new Listed(written, counts, counts ? numbering(style, marked.group(1)) : style,
                            counts ? Math.max(0, (start > 0 ? start : first(marked.group(1))) - 1) : 0);
                    lists.add(list);
                }
                list.count++;
                String marker = counts ? ListMarks.number(list.style, list.count)
                        : ListMarks.bullet(list.style, lists.size());
                open = new Gathered(true, lists.size(), marker);
                open.pieces.add(new Piece(piece.line(), marked.group(2).strip()));
                gathered.add(open);
            } else if (open != null && !blank) {
                open.pieces.add(piece);                          // the block's text runs on
            } else {
                // a paragraph after a blank line ends every list, unless a + joins it to the item before it
                if (blank && !joined) {
                    lists.clear();
                }
                open = new Gathered(false, lists.size(), "");
                open.pieces.add(piece);
                gathered.add(open);
            }
            style = null;
            start = 0;
            styled = false;
            joined = false;
        }
        return gathered.stream().map(Gathered::part).toList();
    }

    /** A numbered item's marker by its kind, so {@code 1.} and {@code 2.} are items of one list. */
    private static String kind(String marker) {
        char first = marker.charAt(0);
        if (first == '.') {
            return marker;
        }
        if (Character.isDigit(first)) {
            return "1.";
        }
        if (marker.endsWith(")")) {
            return Character.isLowerCase(first) ? "i)" : "I)";
        }
        return Character.isLowerCase(first) ? "a." : "A.";
    }

    /** The numbering of a list that opens: the one its style line names, else the one its marker stands for. */
    private static String numbering(String style, String marker) {
        if (style != null) {
            return style;
        }
        char first = marker.charAt(0);
        if (first == '.') {
            return ListMarks.numbering(marker.length());
        }
        if (Character.isDigit(first)) {
            return "arabic";
        }
        if (marker.endsWith(")")) {
            return Character.isLowerCase(first) ? "lowerroman" : "upperroman";
        }
        return Character.isLowerCase(first) ? "loweralpha" : "upperalpha";
    }

    /** The number a list's first item is written with, when it is written with one: the list counts on from it. */
    private static int first(String marker) {
        if (!Character.isDigit(marker.charAt(0))) {
            return 1;
        }
        try {
            return Integer.parseInt(marker.substring(0, marker.length() - 1));
        } catch (NumberFormatException e) {
            return 1;
        }
    }
}
