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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the body of an AsciiDoc table the way Asciidoctor does. A bar opens a cell, a cell runs on
 * to the next bar across any number of lines, and rows are cut from the cells by the column count:
 * neither a source line nor a blank line ends a row. The count comes from {@code cols}, or else from
 * the cells on the table's first line.
 *
 * <p>A cell that spans columns, {@code 2+|}, is one cell with its span: a row is its cells, each as
 * wide as the columns it takes, and the places a span covers are no cells of their own. A cell
 * that spans rows, {@code .2+|}, takes its one place, and the places beneath it are empty cells,
 * which keeps every later cell in its column.
 *
 * <p>A cell's text is one or more blocks. In a cell of text a blank line parts two paragraphs. In
 * a cell of blocks, {@code a|}, the text is AsciiDoc of its own: paragraphs and lists. A cell
 * keeps them apart as its {@linkplain Cell#parts() parts}; {@link Cell#text()} is still all of the
 * cell's blocks as one run, an item led by its mark, for a reader that sets a cell as one text.
 */
public final class TableCells {

    /** What stands between two cells of a row in the text a page draws for it. */
    public static final String BAR = "  │  ";

    /** How far, in ems, an item of a list in a cell stands in for each list its own list is within. */
    public static final double LIST_STEP = 1.3;

    /** How far, in ems, a paragraph joined to an item of a list stands in from the item's mark, under the item's text. */
    public static final double ITEM_HANG = 1.0;

    /** A cell spec: duplication or spans, alignment, style. */
    private static final String CELL_SPEC = "(?:(\\d+)?(?:\\.(\\d+))?([*+]))?[<^>]?(?:\\.[<^>])?([adehlmsv])?$";

    /** A spec that is all of a line before its first bar. */
    private static final Pattern LINE_SPEC = Pattern.compile("^[ \\t]*" + CELL_SPEC);

    /** A spec that ends a cell's text: it stands off from the text by a space, or it is the text. */
    private static final Pattern TEXT_SPEC = Pattern.compile("(?<=[ \\t])" + CELL_SPEC);

    private TableCells() {
    }

    /**
     * A stretch of a cell's text.
     *
     * @param line the index of the source line it comes from
     * @param text its text, stripped, escaped bars plain
     */
    public record Piece(int line, String text) { }

    /**
     * One block of a cell's text: a paragraph, or an item of a list.
     *
     * @param item   whether it is an item of a list
     * @param depth  how deep it stands in a list: 0 for a paragraph of the cell, 1 for an item of a list of the cell,
     *               2 for an item of a list within that item; a paragraph joined to an item has the item's depth
     * @param marker what marks an item, its bullet or its number; empty for a paragraph, and for an item of a list
     *               that has no marks
     * @param pieces its text, a piece for each source line it reaches, an item's own marker taken off
     */
    public record Part(boolean item, int depth, String marker, List<Piece> pieces) {

        /** @return the block's text, its lines joined by a space */
        public String text() {
            return String.join(" ", pieces.stream().map(Piece::text).filter(t -> !t.isEmpty()).toList());
        }

        /** @return how far the block stands in from the cell's edge, in ems: an item by the lists its list is within */
        public double left() {
            return depth == 0 ? 0 : (depth - 1) * LIST_STEP + (item ? 0 : ITEM_HANG);
        }

        /**
         * Whether the block stands close under the block before it: both are within a list, an
         * item under an item. A list stands off from a paragraph as a paragraph does from another.
         *
         * @param before the block before it in the cell, {@code null} for the cell's first
         * @return whether the two are blocks of a list
         */
        public boolean closeUnder(Part before) {
            return before != null && before.depth > 0 && depth > 0;
        }

        /** @return the block's text as it is drawn, by source line: an item's mark leads its first line */
        public List<Piece> drawn() {
            if (marker.isEmpty() || pieces.isEmpty()) {
                return pieces;
            }
            List<Piece> out = new ArrayList<>(pieces);
            Piece first = pieces.getFirst();
            out.set(0, new Piece(first.line(), first.text().isEmpty() ? marker : marker + " " + first.text()));
            return List.copyOf(out);
        }
    }

    /**
     * One cell.
     *
     * @param pieces its text as one run draws it, a piece for each source line it reaches: in a cell of blocks an item's
     *               mark leads the item, and a line that only styles a list is no piece; none for a place a row span
     *               leaves empty
     * @param span   how many columns it takes, 1 for a cell of one column
     * @param parts  the blocks its text is read as, in order; none for a cell with no text
     */
    public record Cell(List<Piece> pieces, int span, List<Part> parts) {

        /** A cell of text over a number of columns: a blank line parts its paragraphs. */
        public Cell(List<Piece> pieces, int span) {
            this(pieces, span, CellParts.text(pieces));
        }

        /** A cell of text, of one column. */
        public Cell(List<Piece> pieces) {
            this(pieces, 1);
        }

        /** The empty cell under a cell that spans rows. */
        private static final Cell EMPTY = new Cell(List.of());

        /** @return the cell's text, its lines joined by a space */
        public String text() {
            return String.join(" ", pieces.stream().map(Piece::text).filter(t -> !t.isEmpty()).toList());
        }
    }

    /** A cell as written, before it is placed. */
    private static final class Written {
        final List<Piece> pieces = new ArrayList<>();
        final int line;
        final int repeat;
        final int columnSpan;
        final int rowSpan;
        /** Whether the cell's text is blocks of AsciiDoc, the {@code a} style. */
        final boolean blocks;

        Written(int line, int repeat, int columnSpan, int rowSpan) {
            this(line, repeat, columnSpan, rowSpan, false);
        }

        Written(int line, int repeat, int columnSpan, int rowSpan, boolean blocks) {
            this.line = line;
            this.repeat = repeat;
            this.columnSpan = columnSpan;
            this.rowSpan = rowSpan;
            this.blocks = blocks;
        }

        void add(int at, String text) {
            String t = text.strip().replace("\\|", "|");
            if (!t.isEmpty()) {
                pieces.add(new Piece(at, t));
            }
        }

        /** @return the cell over a number of columns, opening on its line even when empty */
        Cell cell(int span) {
            List<Piece> own = pieces.isEmpty() ? List.of(new Piece(line, "")) : List.copyOf(pieces);
            if (!blocks) {
                return new Cell(own, Math.max(1, span), CellParts.text(own));
            }
            // a cell of blocks is drawn as its blocks read: a list's marks in place of the markers it is written with
            List<Part> parts = CellParts.blocks(own);
            List<Piece> drawn = parts.stream().flatMap(part -> part.drawn().stream()).toList();
            return new Cell(drawn.isEmpty() ? List.of(new Piece(line, "")) : drawn, Math.max(1, span), parts);
        }

        /** @return how many columns it fills, its copies counted */
        int places() {
            return repeat * columnSpan;
        }
    }

    /**
     * Reads a table's rows.
     *
     * @param lines      the table's body lines, in order, a blank line where the source has one: it parts a cell's paragraphs
     * @param parameters the table's block parameters, for {@code cols}
     * @return the rows; a last row left short keeps its cells, unless they are all empty, as a closing bar leaves one
     */
    public static List<List<Cell>> rows(List<String> lines, String parameters) {
        List<Written> written = written(lines);
        int columns = StoredDocumentModel.namedColumns(parameters);
        if (columns == 0 && !written.isEmpty()) {
            int first = written.getFirst().line;
            columns = written.stream().filter(c -> c.line == first).mapToInt(Written::places).sum();
        }
        columns = Math.max(1, columns);
        List<List<Cell>> rows = new ArrayList<>();
        List<Cell> row = new ArrayList<>();
        int filled = 0;                                          // how many of the row's columns its cells take so far
        int[] held = new int[columns];                           // how many more rows a row span keeps each column
        for (Written cell : written) {
            for (int copy = 0; copy < cell.repeat; copy++) {
                while (filled < columns && held[filled] > 0) {
                    held[filled++]--;
                    row.add(Cell.EMPTY);
                }
                if (filled == columns) {
                    rows.add(row);
                    row = new ArrayList<>();
                    filled = 0;
                    while (filled < columns && held[filled] > 0) {
                        held[filled++]--;
                        row.add(Cell.EMPTY);
                    }
                }
                int end = Math.min(columns, filled + cell.columnSpan);
                row.add(cell.cell(end - filled));
                Arrays.fill(held, filled, end, cell.rowSpan - 1);
                filled = end;
                if (filled == columns) {
                    rows.add(row);
                    row = new ArrayList<>();
                    filled = 0;
                }
            }
        }
        if (row.stream().anyMatch(cell -> !cell.text().isEmpty())) {
            rows.add(row);
        }
        return List.copyOf(rows);
    }

    /** The cells as written, in order, specs read and taken out of the text they end. */
    private static List<Written> written(List<String> lines) {
        List<Written> cells = new ArrayList<>();
        Written open = null;
        for (int l = 0; l < lines.size(); l++) {
            String text = lines.get(l);
            if (text.isBlank()) {
                continue;
            }
            int at = 0;
            for (int bar = text.indexOf('|'); bar >= 0; bar = text.indexOf('|', bar + 1)) {
                if (bar > 0 && text.charAt(bar - 1) == '\\') {
                    continue;
                }
                String before = text.substring(at, bar);
                Matcher spec = at == 0 ? LINE_SPEC.matcher(before) : TEXT_SPEC.matcher(before);
                boolean found = spec.find();
                if (!found && at == 0) {
                    spec = TEXT_SPEC.matcher(before);
                    found = spec.find();
                }
                if (open != null) {
                    open.add(l, found ? before.substring(0, spec.start()) : before);
                } else if (found ? spec.start() > 0 : !before.isBlank()) {
                    Written lead = new Written(l, 1, 1, 1);      // a table that opens with text, not a bar
                    lead.add(l, found ? before.substring(0, spec.start()) : before);
                    cells.add(lead);
                }
                open = found ? opened(spec, l) : new Written(l, 1, 1, 1);
                cells.add(open);
                at = bar + 1;
            }
            if (open == null) {
                open = new Written(l, 1, 1, 1);                  // a table that opens without a bar
                cells.add(open);
            }
            open.add(l, text.substring(at));
        }
        return cells;
    }

    private static Written opened(Matcher spec, int line) {
        boolean repeats = "*".equals(spec.group(3));
        boolean spans = "+".equals(spec.group(3));
        int first = spec.group(1) == null ? 1 : Math.max(1, Integer.parseInt(spec.group(1)));
        int second = spec.group(2) == null ? 1 : Math.max(1, Integer.parseInt(spec.group(2)));
        return new Written(line, repeats ? first : 1, spans ? first : 1, spans ? second : 1, "a".equals(spec.group(4)));
    }

    /**
     * A row's text by source line, for a renderer that keeps each line's provenance.
     *
     * @param row a row's cells
     * @return a piece for each source line it reaches, which joined by a space spell the row's
     *         cells joined by {@link #BAR}
     */
    public static List<Piece> drawn(List<Cell> row) {
        List<Piece> lines = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        int line = -1;
        for (int c = 0; c < row.size(); c++) {
            if (c > 0) {
                text.append(BAR);
            }
            for (Piece piece : row.get(c).pieces()) {
                if (line >= 0 && piece.line() != line) {
                    lines.add(new Piece(line, flushed(text)));
                    text.setLength(0);
                }
                line = piece.line();
                text.append(piece.text());
            }
        }
        if (line >= 0) {
            lines.add(new Piece(line, text.toString()));
        }
        return List.copyOf(lines);
    }

    /** A line's text, less the space the join to the next line will put back. */
    private static String flushed(StringBuilder text) {
        int end = text.length();
        return end > 0 && text.charAt(end - 1) == ' ' ? text.substring(0, end - 1) : text.toString();
    }

    /** @return the rows' width in columns, the widest row's */
    public static int columns(List<List<Cell>> rows) {
        return rows.stream().mapToInt(row -> row.stream().mapToInt(Cell::span).sum()).max().orElse(1);
    }

    /** @return how many columns each cell of a row takes */
    public static List<Integer> spans(List<Cell> row) {
        return row.stream().map(Cell::span).toList();
    }

    /**
     * The relative widths of a row's cells: a cell that spans columns is as wide as they are together.
     *
     * @param spans  how many columns each cell takes, in order
     * @param widths the table's relative column widths
     * @return a width for each cell
     */
    public static List<Integer> weights(List<Integer> spans, List<Integer> widths) {
        List<Integer> out = new ArrayList<>(spans.size());
        int column = 0;
        for (int span : spans) {
            int weight = 0;
            for (int c = column; c < column + Math.max(1, span); c++) {
                weight += c < widths.size() ? widths.get(c) : 1;
            }
            out.add(weight);
            column += Math.max(1, span);
        }
        return out;
    }
}
