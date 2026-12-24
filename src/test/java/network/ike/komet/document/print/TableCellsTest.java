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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import network.ike.komet.document.print.TableCells.Cell;
import org.junit.jupiter.api.Test;

/** A table's body reads as Asciidoctor reads it, whatever its source lines. */
class TableCellsTest {

    private static List<List<String>> read(String parameters, String... lines) {
        return TableCells.rows(List.of(lines), parameters).stream()
                .map(row -> row.stream().map(Cell::text).toList()).toList();
    }

    @Test
    void aCellRunsOnAcrossLinesToTheNextBar() {
        assertEquals(List.of(List.of("Source", "The document as lines: one row per line."),
                        List.of("Reading", "One scroll axis.")),
                read("cols=\"1,3\"", "| Source", "| The document as lines:", "one row per line.", "| Reading", "| One scroll axis."));
    }

    @Test
    void rowsAreCutByTheColumnCountNotByLines() {
        assertEquals(List.of(List.of("a", "b"), List.of("c", "d"), List.of("e", "f")),
                read("cols=\"1,1\"", "| a | b | c", "| d", "| e | f"));
    }

    @Test
    void withoutColsTheFirstLineCountsTheColumns() {
        assertEquals(List.of(List.of("a", "b", "c"), List.of("d", "e", "f")),
                read("", "| a | b | c", "| d", "| e", "| f"));
    }

    @Test
    void aBareNumberInColsIsThatManyColumns() {
        assertEquals(List.of(List.of("a", "b", "c")), read("cols=\"3\"", "| a", "| b", "| c"));
    }

    @Test
    void aSpecBeforeABarStaysOutOfTheCellBeforeIt() {
        assertEquals(List.of(List.of("Case 2", "385", "Modest")), read("cols=\"3\"", "| Case 2 | 385 a| Modest"));
        assertEquals(List.of(List.of("x", "y"), List.of("z", "w")), read("cols=\"2\"", "a| x | y", ">.^s| z", "| w"));
    }

    @Test
    void aWordOfTheTextIsNoSpec() {
        assertEquals(List.of(List.of("a", "b")), read("cols=\"2\"", "|a|b"));
        assertEquals(List.of(List.of("see table 2", "b")), read("cols=\"2\"", "| see table 2 | b"));
    }

    @Test
    void anEscapedBarIsText() {
        assertEquals(List.of(List.of("a|b", "c")), read("cols=\"2\"", "| a\\|b | c"));
    }

    @Test
    void aDuplicatedCellFillsItsPlaces() {
        assertEquals(List.of(List.of("x", "x"), List.of("x", "y")), read("cols=\"2\"", "3*| x", "| y"));
    }

    @Test
    void aCellOverSeveralColumnsIsOneCellWithItsSpan() {
        List<List<TableCells.Cell>> rows = TableCells.rows(List.of("2+| wide | c", "| d | e | f", "3+| *A heading within the table*", "| g | h | i"), "cols=\"3\"");
        assertEquals(List.of(List.of("wide", "c"), List.of("d", "e", "f"), List.of("*A heading within the table*"), List.of("g", "h", "i")),
                rows.stream().map(row -> row.stream().map(TableCells.Cell::text).toList()).toList(),
                "the places a span covers are no cells of their own, and the cells after it keep their columns");
        assertEquals(List.of(List.of(2, 1), List.of(1, 1, 1), List.of(3), List.of(1, 1, 1)), rows.stream().map(TableCells::spans).toList());
        assertEquals(3, TableCells.columns(rows), "the table is as wide as its columns, however few cells a row has");
        assertEquals(List.of(5, 4), TableCells.weights(List.of(2, 1), List.of(2, 3, 4)), "a spanning cell is as wide as its columns together");
        assertEquals(List.of(9), TableCells.weights(List.of(3), List.of(2, 3, 4)));
    }

    @Test
    void aCellOverSeveralRowsLeavesAnEmptyCellBeneathIt() {
        assertEquals(List.of(List.of("tall", "b"), List.of("", "c"), List.of("d", "e")), read("cols=\"2\"", ".2+| tall | b", "| c", "| d | e"));
    }

    @Test
    void aShortLastRowKeepsItsCells() {
        assertEquals(List.of(List.of("a", "b"), List.of("c")), read("cols=\"2\"", "| a | b", "| c"));
        assertEquals(List.of(List.of("a", "b")), read("cols=\"2\"", "| a | b |"));
    }

    @Test
    void aTableThatOpensWithoutABarStillReads() {
        assertEquals(List.of(List.of("first line", "b")), read("cols=\"2\"", "first", "line", "| b"));
    }

    @Test
    void anEmptyCellKeepsItsPlace() {
        assertEquals(List.of(List.of("", "b"), List.of("c", "")), read("cols=\"2\"", "| | b", "| c |"));
    }

    @Test
    void theDrawnLinesSpellTheRowAsTheModelDoes() {
        List<List<String>> tables = List.of(
                List.of("| one", "two", "| three | four", "five"),
                List.of("| | b", "| | d"),
                List.of("| a |", "| | d"),
                List.of("| a | b"));
        for (List<String> lines : tables) {
            for (List<Cell> row : TableCells.rows(lines, "cols=\"2\"")) {
                String spelled = String.join(" ", TableCells.drawn(row).stream().map(TableCells.Piece::text).toList());
                assertEquals(String.join(TableCells.BAR, row.stream().map(Cell::text).toList()), spelled);
            }
        }
    }

    /** A cell's blocks, each as its depth, its mark in brackets when it is an item, and its text. */
    private static List<String> parts(String... lines) {
        Cell cell = TableCells.rows(List.of(lines), "cols=\"1\"").getFirst().getFirst();
        return cell.parts().stream().map(part -> part.depth() + (part.item() ? "[" + part.marker() + "] " : " ") + part.text()).toList();
    }

    @Test
    void aBlankLinePartsTheParagraphsOfACellOfText() {
        assertEquals(List.of("0 Take one tablet a day.", "0 Take it with water, at the same time each day."),
                parts("| Take one tablet a day.", "", "Take it with water,", "at the same time each day."));
        assertEquals(List.of("0 * not a list here"), parts("| * not a list here"),
                "a cell of text has no lists: the marker is the text's own");
        assertEquals("Take one tablet a day. Take it with water.",
                TableCells.rows(List.of("| Take one tablet a day.", "", "Take it with water."), "cols=\"1\"").getFirst().getFirst().text(),
                "and the cell's text is still all its lines as one run");
    }

    @Test
    void aCellOfBlocksIsReadAsParagraphsAndLists() {
        assertEquals(List.of("0 Do not take it if you:", "1[•] are allergic to it", "1[•] take any of these, with or without food:",
                        "2[◦] a first medicine", "2[◦] a second medicine", "3[▪] in any strength", "1[•] are pregnant", "0 Ask your doctor first."),
                parts("a|", "Do not take it if you:", "", "* are allergic to it", "* take any of these,", "with or without food:", "** a first medicine",
                        "** a second medicine", "*** in any strength", "* are pregnant", "", "Ask your doctor first."));
    }

    @Test
    void aNumberedListCountsItsItemsInItsStyle() {
        assertEquals(List.of("1[1.] Open the bottle", "2[a.] Press the cap", "2[b.] Turn it", "1[2.] Take one tablet", "2[◦] with water", "1[3.] Close the bottle"),
                parts("a|", ". Open the bottle", ".. Press the cap", ".. Turn it", ". Take one tablet", "* with water", ". Close the bottle"));
        assertEquals(List.of("1[iv.] fourth", "1[v.] fifth"), parts("a|", "[lowerroman,start=4]", ". fourth", ". fifth"));
        assertEquals(List.of("1[7.] seventh", "1[8.] eighth"), parts("a|", "7. seventh", "8. eighth"),
                "a list written with its numbers counts on from the first of them");
    }

    @Test
    void aStyleLineSaysHowTheListAfterItIsMarked() {
        assertEquals(List.of("1[] • a caption of the label's own", "1[] • another", "0 After the list.", "1[▪] squared"),
                parts("a|", "[none]", "* • a caption of the label's own", "* • another", "", "After the list.", "", "[square]", "* squared"));
        assertEquals(List.of("1[•] outer", "2[] inner, with no mark", "1[•] outer again"),
                parts("a|", "* outer", "[none]", "** inner, with no mark", "* outer again"));
    }

    @Test
    void aParagraphAfterABlankLineEndsTheListUnlessAPlusJoinsIt() {
        assertEquals(List.of("1[•] first", "1 More of the first item.", "1[•] second", "0 Not in the list.", "1[•] a list of its own"),
                parts("a|", "* first", "+", "More of the first item.", "* second", "", "Not in the list.", "", "* a list of its own"));
        assertEquals(List.of("1[•] first", "1[•] second, after a blank line"), parts("a|", "* first", "", "* second, after a blank line"),
                "a blank line between two items ends nothing");
        assertEquals(List.of("0 Words and * a marker under them"), parts("a|", "Words and", "* a marker under them"),
                "a marker right under a paragraph's line is the paragraph's text, as Asciidoctor reads it");
    }

    @Test
    void aCellOfBlocksIsOneRunWithItsListsMarks() {
        List<List<Cell>> rows = TableCells.rows(List.of("| Who? a|", "Do not take it if you:", "", "[square]", "* are allergic to it", "* take any of these,",
                "with or without food:", ". a first medicine", "+", "In any strength.", "", "Ask your doctor first."), "cols=\"1,3\"");
        Cell cell = rows.getFirst().get(1);
        assertEquals("Do not take it if you: ▪ are allergic to it ▪ take any of these, with or without food: 1. a first medicine In any strength. Ask your doctor first.",
                cell.text(), "a reader that sets the cell as one text has the marks the lists are drawn with, and no line that only styles or joins");
        assertEquals(List.of(1, 4, 5, 6, 7, 9, 11), cell.pieces().stream().map(TableCells.Piece::line).toList(), "each stretch of it knows its source line");
        assertEquals("Who?" + TableCells.BAR + cell.text(), String.join(" ", TableCells.drawn(rows.getFirst()).stream().map(TableCells.Piece::text).toList()));
        assertEquals(List.of(0.0, 0.0, 0.0, TableCells.LIST_STEP, TableCells.LIST_STEP + TableCells.ITEM_HANG, 0.0),
                cell.parts().stream().map(TableCells.Part::left).toList(), "an item of a list within a list stands in, a paragraph joined to it under its text");
    }

    @Test
    void aCellWithNoWordsHasNoBlocks() {
        assertEquals(List.of(), parts("a|"));
        assertEquals(List.of(), parts("|"));
    }

    @Test
    void aDrawnLineKnowsItsSource() {
        List<TableCells.Piece> drawn = TableCells.drawn(TableCells.rows(List.of("| a", "b | c", "| d"), "cols=\"2\"").getFirst());
        assertEquals(List.of(0, 1), drawn.stream().map(TableCells.Piece::line).toList());
    }
}
