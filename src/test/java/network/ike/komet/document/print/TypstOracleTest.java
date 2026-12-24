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

import network.ike.komet.document.print.LayoutOracle.Geometry;
import network.ike.komet.document.print.LayoutOracle.Kind;
import network.ike.komet.document.print.LayoutOracle.Layout;
import network.ike.komet.document.print.LayoutOracle.Line;
import network.ike.komet.document.print.LayoutOracle.Unit;
import network.ike.komet.document.print.TypstOracle.Item;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The Typst oracle's reading of typst's answer: parsing, word alignment, lines and hyphenation points, mostly without typst. */
class TypstOracleTest {

    private static final Geometry LETTER = new Geometry(612, 792, 72, 72, 468, 648);
    /** Six points a character, so suffix widths are unambiguous. */
    private static final LayoutOracle.Measure WIDTH = (text, unit, mono, bold, italic) -> text.length() * 6.0;

    @Test
    void parsesEveryKindOfLabelValue() {
        String json = "[{\"v\":0,\"p\":1,\"x\":\"72pt\",\"y\":\"72pt\"},{\"v\":\"say \\\"hi\\\"\",\"p\":1,\"x\":\"72.5pt\",\"y\":\"80.57pt\"},"
                + "{\"v\":false,\"p\":2,\"x\":\"100pt\",\"y\":\"-1.5pt\"},{\"v\":null,\"p\":2,\"x\":\"72pt\",\"y\":\"300pt\"}]";

        List<Item> items = TypstOracle.parse(json);

        assertEquals(4, items.size());
        assertEquals(new Item(0, 0, 72, 72), items.get(0), "pages are 0-based in the oracle");
        assertEquals(new Item("say \"hi\"", 0, 72.5, 80.57), items.get(1));
        assertEquals(new Item(Boolean.FALSE, 1, 100, -1.5), items.get(2));
        assertEquals(new Item(null, 1, 72, 300), items.get(3));
    }

    /** A word's start and end labels on one line. */
    private static void word(List<Item> items, String text, int page, double x, double y, double endX) {
        items.add(new Item(text, page, x, y));
        items.add(new Item(Boolean.FALSE, page, endX, y));
    }

    @Test
    void readsLinesOffTheWordsAndSkipsMarkupOnlyTheUnitHas() {
        // Block 0: a heading; block 1: a paragraph holding marks only the unit has, as text Typst prints otherwise would.
        Unit heading = new Unit(0, 0, Kind.HEADING, "A heading", 18, true, 0, 0, 9, true);
        Unit prose = new Unit(1, 1, Kind.PARAGRAPH, "The *quick* brown fox jumps", 12, false, 0, 13, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 72));
        word(items, "A", 0, 72, 84, 78);
        word(items, "heading", 0, 89, 84, 157);
        items.add(new Item(1, 0, 72, 93));
        word(items, "The", 0, 72, 101.5, 90);
        word(items, "quick", 0, 97, 101.5, 129);
        word(items, "brown", 0, 133, 101.5, 171);
        word(items, "fox", 0, 540, 117.9, 90);
        word(items, "jumps", 0, 97, 117.9, 132);
        items.add(new Item(null, 0, 72, 130));

        Layout layout = TypstOracle.align(items, List.of(heading, prose), LETTER, WIDTH);

        assertTrue(layout.exact());
        assertEquals(1, layout.pages());
        assertEquals(List.of(new Line(0, 0, 72, 84, 0, 9, false)), layout.ofUnit(0));
        assertEquals(List.of(new Line(1, 0, 72, 101.5, 0, 17, false), new Line(1, 0, 72, 117.9, 18, 27, false)), layout.ofUnit(1),
                "the first line holds 'The *quick* brown' with its markers, the second 'fox jumps'");
        assertEquals("The *quick* brown", layout.ofUnit(1).get(0).text(prose));
        assertEquals("fox jumps", layout.ofUnit(1).get(1).text(prose));
        assertTrue(layout.notes().isEmpty(), layout.notes().toString());
    }

    @Test
    void anEntrysMarkIsALineInItsColumnAndItsTextStandsAfterIt() {
        // Block 1: a contents list of three entries; the second turns over after "Two", the third opens with no mark.
        // Marks of "0" and "0.0": columns of 6 + 9 and 18 + 9 points, the second depth under the first's text.
        Unit title = new Unit(0, 1, Kind.HEADING, "Contents", 18, true, 0, 0, 9, true);
        Unit one = new Unit(1, 1, Kind.ENTRY, "1 One", 12, false, 0, 13.2, 0, false);
        Unit two = new Unit(2, 1, Kind.ENTRY, "2.1 Two words", 12, false, 12, 7.8, 0, false);
        Unit three = new Unit(3, 1, Kind.ENTRY, "Preface", 12, false, 0, 7.8, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(1, 0, 72, 72));
        word(items, "Contents", 0, 72, 84, 150);
        // a mark is the last word of its cell: its start label is at the cell's top, its end label at the cell's
        // left edge on its baseline
        items.add(new Item("1", 0, 72, 95));
        items.add(new Item(Boolean.FALSE, 0, 72, 101.5));
        word(items, "One", 0, 87, 101.5, 105);
        items.add(new Item("2.1", 0, 87, 111.4));
        items.add(new Item(Boolean.FALSE, 0, 87, 117.9));
        word(items, "Two", 0, 114, 117.9, 132);
        // the entry's last word begins its second line: its start label is left at the first line's end, its end label
        // stands after it on its own line, where the leader's box follows it
        items.add(new Item("words", 0, 132, 117.9));
        items.add(new Item(Boolean.FALSE, 0, 144, 134.3));
        word(items, "Preface", 0, 87, 150.7, 129);
        items.add(new Item(null, 0, 72, 170));

        Layout layout = TypstOracle.align(items, List.of(title, one, two, three), LETTER, WIDTH);

        assertEquals(List.of(new Line(1, 0, 72, 101.5, 0, 1, false), new Line(1, 0, 72 + 15, 101.5, 2, 5, false)), layout.ofUnit(1),
                "the mark in its column, then the text on its baseline: the leader and the page are the renderer's");
        assertEquals(List.of(new Line(2, 0, 72 + 15, 117.9, 0, 3, false), new Line(2, 0, 72 + 15 + 27, 117.9, 4, 7, false),
                new Line(2, 0, 72 + 15 + 27, 134.3, 8, 13, false)), layout.ofUnit(2),
                "a second-level mark under the first level's text, and every line of its text after its own column");
        assertEquals(List.of(new Line(3, 0, 72 + 15, 150.7, 0, 7, false)), layout.ofUnit(3), "an entry with no mark begins where its depth's texts do");
        assertTrue(layout.notes().isEmpty(), layout.notes().toString());
    }

    @Test
    void aSplitWordBecomesAHyphenatedHeadAndATailOnTheNextLine() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "see internationalization now", 12, false, 0, 13, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "see", 0, 72, 101.5, 90);
        // The word begins a line (its start label was left at the end of the line before) and ends 13 characters
        // (78 pt) from the line's left edge, less than its own 20: its tail "tionalization" is on this line.
        items.add(new Item("internationalization", 0, 540, 101.5));
        items.add(new Item(Boolean.FALSE, 0, 72 + 13 * 6.0, 117.9));
        word(items, "now", 0, 155, 117.9, 173);

        Layout layout = TypstOracle.align(items, List.of(prose), LETTER, WIDTH);

        List<Line> lines = layout.ofUnit(0);
        assertEquals(2, lines.size());
        assertEquals(new Line(0, 0, 72, 101.5, 0, 11, true), lines.get(0));
        assertEquals("see interna-", lines.get(0).text(prose));
        assertEquals(new Line(0, 0, 72, 117.9, 11, 28, false), lines.get(1));
        assertEquals("tionalization now", lines.get(1).text(prose));
        assertFalse(layout.notes().stream().anyMatch(n -> n.contains("hyphenation")), "the tail's width named the suffix");
    }

    @Test
    void theHyphenationPointNearestTheTailNamesTheCut() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "see materialization now komet-claude the end", 12, false, 0, 13, 0, false)
                .withInline(List.of(new InlineText.Run(24, 36, true, false, false, null)), List.of(), 0);
        // ma|te|ri|al|iza|tion: suffixes of 13, 11, 9, 7 and 4 characters. A tail of 7.6 characters is nearest the cut
        // after "materia" by any character, but the point after "material" (7 characters, 3.6 pt off) names it.
        TypstOracle.Cut cut = TypstOracle.cutByTail(WIDTH, prose, "materialization", 4, 7.6 * 6);
        assertEquals(8, cut.at());
        assertTrue(cut.point());
        assertEquals(3.6, cut.distance(), 0.001);
        // A word with no point breaks only at a hyphen or slash of its own: "komet-|claude" in inline raw.
        cut = TypstOracle.cutByTail(WIDTH, prose, "komet-claude", prose.text().indexOf("komet"), 6 * 6);
        assertEquals(6, cut.at());
        assertFalse(cut.point());
        assertEquals(0, cut.distance(), 0.001);
        // A word with neither cannot be hyphenated, whatever its tail's width says.
        assertEquals(null, TypstOracle.cutByTail(WIDTH, prose, "the", prose.text().indexOf("the"), 6));
        assertArrayEquals(new int[] {5, 15}, TypstOracle.ownCuts("self-contained/x-1"), "after the hyphen and the slash, not before a digit");
        assertArrayEquals(new int[] {8, 15, 19}, TypstOracle.ownCuts("https://github.com/x"), "a link breaks at its pieces");
    }

    @Test
    void aWordWithoutAHyphenationPointStandsWholeOnTheNextLine() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "see the now", 12, false, 0, 13, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "see", 0, 72, 101.5, 90);
        // "the" begins the second line and its end label sits a character from the left edge — a width the tail of a
        // hyphenated word would have, but "the" has no hyphenation point: it stands whole.
        items.add(new Item("the", 0, 540, 101.5));
        items.add(new Item(Boolean.FALSE, 0, 72 + 6.0, 117.9));
        word(items, "now", 0, 94, 117.9, 112);

        Layout layout = TypstOracle.align(items, List.of(prose), LETTER, WIDTH);

        List<Line> lines = layout.ofUnit(0);
        assertEquals(2, lines.size());
        assertEquals(new Line(0, 0, 72, 101.5, 0, 3, false), lines.get(0));
        assertEquals("the now", lines.get(1).text(prose));
        assertTrue(lines.stream().noneMatch(Line::hyphenated));
    }

    @Test
    void theLastWordsEndLabelIsIgnored() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "one two three", 12, false, 0, 13, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "one", 0, 72, 101.5, 90);
        word(items, "two", 0, 94, 101.5, 112);
        items.add(new Item("three", 0, 116, 101.5));
        items.add(new Item(Boolean.FALSE, 0, 72, 123.7));            // typst leaves the paragraph's closing label at its end

        Layout layout = TypstOracle.align(items, List.of(prose), LETTER, WIDTH);

        assertEquals(List.of(new Line(0, 0, 72, 101.5, 0, 13, false)), layout.ofUnit(0), "one line, the last word on it");

        // The same paragraph with the last word starting a new line: its start label was left at the end of the line before.
        items.set(5, new Item("three", 0, 530, 101.5));
        layout = TypstOracle.align(items, List.of(prose), LETTER, WIDTH);
        assertEquals(List.of(new Line(0, 0, 72, 101.5, 0, 7, false), new Line(0, 0, 72, 101.5 + 12 * LayoutOracle.PITCH, 8, 13, false)),
                layout.ofUnit(0), "the last word did not fit after its start label: a line of its own, a pitch below");
    }

    @Test
    void aLastWordTypstKernedStaysOnItsLine() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "one two three", 12, false, 0, 13, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "one", 0, 72, 101.5, 90);
        word(items, "two", 0, 480, 101.5, 510);
        items.add(new Item("three", 0, 514, 101.5));                 // measured 30 wide it passes 540; Typst, kerning, fit it
        items.add(new Item(Boolean.FALSE, 0, 72, 123.7));

        Layout layout = TypstOracle.align(items, List.of(prose), LETTER, WIDTH);

        assertEquals(List.of(new Line(0, 0, 72, 101.5, 0, 13, false)), layout.ofUnit(0),
                "a line of its own would stand on the next block: this word collided with the heading after it");
    }

    @Test
    void wordsAtHardBreaksKeepTheirLines() {
        // A verbatim unit of three lines, labelled as typst labels a listing: every end label right after its word's
        // glyphs, a source line's last word's too; a start label before a line's first word at the line before's end,
        // and the closing label at the block's left edge on the last row.
        Unit raw = new Unit(0, 0, Kind.VERBATIM, "alpha beta\ngamma\ndelta epsilon", 10, false, 0, 0, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 100));
        items.add(new Item("alpha", 0, 80, 104));                    // the paragraph's top
        items.add(new Item(Boolean.FALSE, 0, 110, 110));
        word(items, "beta", 0, 113, 110, 137);
        items.add(new Item("gamma", 0, 137, 110));
        items.add(new Item(Boolean.FALSE, 0, 110, 124));
        items.add(new Item("delta", 0, 110, 124));
        items.add(new Item(Boolean.FALSE, 0, 110, 138));
        items.add(new Item("epsilon", 0, 113, 138));
        items.add(new Item(Boolean.FALSE, 0, 80, 138));

        Layout layout = TypstOracle.align(items, List.of(raw), LETTER, WIDTH);

        List<Line> lines = layout.ofUnit(0);
        assertEquals(3, lines.size(), lines.toString());
        assertEquals("alpha beta", lines.get(0).text(raw));
        assertEquals(110, lines.get(0).baseline());
        assertEquals("gamma", lines.get(1).text(raw));
        assertEquals(124, lines.get(1).baseline(), "a lone word on a line: its own end label's row");
        assertEquals("delta epsilon", lines.get(2).text(raw));
        assertEquals(138, lines.get(2).baseline());
        assertTrue(lines.stream().noneMatch(Line::hyphenated));
    }

    @Test
    void aListMarkerAlignsAndItsLinesHangUnderTheText() {
        Unit item = new Unit(0, 0, Kind.LIST_ITEM, "• first item that wraps", 12, false, 12, 0, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "•", 0, 84, 101.5, 90);
        word(items, "first", 0, 94, 101.5, 120);
        word(items, "item", 0, 124, 101.5, 148);
        word(items, "that", 0, 540, 117.9, 118);
        word(items, "wraps", 0, 122, 117.9, 155);

        Layout layout = TypstOracle.align(items, List.of(item), LETTER, WIDTH);

        List<Line> lines = layout.ofUnit(0);
        assertEquals(2, lines.size());
        assertEquals(84, lines.get(0).x(), "the first line starts at the marker");
        assertEquals(94, lines.get(1).x(), "the second hangs under the text");
        assertEquals("• first item", lines.get(0).text(item));
        assertEquals("that wraps", lines.get(1).text(item));
    }

    /** The listing the Stamped Document card lost characters from, as the card's unit carries it: delimiters included. */
    /** A character of Noto Sans Mono, in ems. */
    private static final double MONO_ADVANCE = 0.6;

    private static final String WRAPPED_LISTING = """
            ----
            concept: k:SiteInspectionDecision[Site inspection decision for a first-of-a-kind submission with a conduct concern from an inexperienced applicant] @id=bimo-site-decision
              expansion: focused k:InspectionDecision[Clinical site inspection decision] @id=bimo-inspection-decision
                prerequisite: k:FirstOfAKind[First-of-a-kind device] @id=bimo-first-of-a-kind
                  value = [1,1] k:Presence[presence] @id=bimo-presence
                prerequisite: k:ConductConcern[Concern about the conduct of the study] @id=bimo-conduct-concern
                  value = [1,1] k:Presence[presence] @id=bimo-presence
                prerequisite: k:PriorSubmissions[Marketing submissions the applicant has made before] @id=bimo-prior-submissions
                  value = [0,2] k:Count[count] @id=bimo-count
            ----""";

    /** The non-blank characters of a text: a row's break drops the spaces it falls on, and nothing else. */
    private static String ink(String text) {
        return text.replaceAll("\\s", "");
    }

    /** The unit's lines in source order, each asserted to stay within one source line and to add no hyphen. */
    private static List<Line> inSourceOrder(Layout layout, Unit unit) {
        List<Line> lines = new ArrayList<>(layout.ofUnit(unit.index()));
        lines.sort(Comparator.comparingInt(Line::from));
        for (Line line : lines) {
            assertFalse(line.text(unit).contains("\n"), "a row stays within a source line: " + line.text(unit));
            assertFalse(line.hyphenated(), "typst does not hyphenate raw text: " + line.text(unit));
        }
        return lines;
    }

    @Test
    void aWrappedListingKeepsEveryCharacterOnItsOwnRow() throws IOException {
        List<Item> items;
        try (InputStream labels = TypstOracleTest.class.getResourceAsStream("/print/wrapped-listing.labels.json")) {
            items = TypstOracle.parse(new String(labels.readAllBytes(), StandardCharsets.UTF_8));
        }
        Unit listing = new Unit(0, 5, Kind.VERBATIM, WRAPPED_LISTING, 8.16, false, 0, 0, 0, false);
        LayoutOracle.Measure javaFx = (text, unit, mono, bold, italic) -> text.length() * MONO_ADVANCE * unit.fontSize();

        Layout layout = TypstOracle.align(items, List.of(listing), LETTER, javaFx);

        List<Line> lines = inSourceOrder(layout, listing);
        assertEquals(List.of(
                "concept: k:SiteInspectionDecision[Site inspection decision for a first-of-a-kind submission",
                "with a conduct concern from an inexperienced applicant] @id=bimo-site-decision",
                "expansion: focused k:InspectionDecision[Clinical site inspection decision] @id=bimo-",
                "inspection-decision",
                "prerequisite: k:FirstOfAKind[First-of-a-kind device] @id=bimo-first-of-a-kind",
                "value = [1,1] k:Presence[presence] @id=bimo-presence",
                "prerequisite: k:ConductConcern[Concern about the conduct of the study] @id=bimo-conduct-",
                "concern",
                "value = [1,1] k:Presence[presence] @id=bimo-presence",
                "prerequisite: k:PriorSubmissions[Marketing submissions the applicant has made before]",
                "@id=bimo-prior-submissions",
                "value = [0,2] k:Count[count] @id=bimo-count"), lines.stream().map(l -> l.text(listing)).toList());
        assertEquals(List.of(480.79, 491.92, 503.05, 514.18, 525.31, 536.44, 547.57, 558.7, 569.83, 580.96, 592.09, 603.22),
                lines.stream().map(Line::baseline).toList(), "each row on Typst's own baseline");
        double[] x = {80, 80, 89.79, 80, 99.58, 109.38, 99.58, 80, 109.38, 99.58, 80, 109.38};
        for (int k = 0; k < x.length; k++) {
            assertEquals(x[k], lines.get(k).x(), 0.02, "a source line at its indent, a wrapped row at the block's edge: " + lines.get(k));
        }
    }

    /**
     * The labels of a paragraph that runs on to a second page: the first word of that page left
     * its start label at the end of the last line of the page before, and its end label follows
     * the folio of that page and the running head of the next.
     */
    private static Layout overAPage(Unit prose, String first, double firstEndX) {
        List<Item> items = new ArrayList<>();
        items.add(new Item(1, 0, 72, 690));
        word(items, "It", 0, 72, 706, 84);
        word(items, "is", 0, 90, 706, 102);
        word(items, "a", 0, 108, 706, 114);
        word(items, "reason", 0, 120, 706, 156);
        word(items, "to", 0, 162, 706, 174);
        word(items, "enforce", 0, 498, 706, 540);
        items.add(new Item(first, 0, 540, 706));                  // left at the end of the line before
        word(items, "59", 0, 300, 742, 312);                      // the folio of the page it leaves
        word(items, "Head", 1, 72, 37, 96);                       // the running head of the page it stands on
        items.add(new Item(Boolean.FALSE, 1, firstEndX, 81));     // its own end label, after them
        word(items, "rule", 1, firstEndX + 6, 81, firstEndX + 30);
        word(items, "by", 1, firstEndX + 36, 81, firstEndX + 48);
        word(items, "control.", 1, 540, 97, 120);
        items.add(new Item(null, 1, 72, 110));
        return TypstOracle.align(items, List.of(prose), LETTER, WIDTH);
    }

    @Test
    void theFirstWordOfAPageAParagraphRunsOnToStandsOnThatPage() {
        // "the" cannot be broken; before, its end label past the running head was taken for a hyphenated tail's, and the word left on the page before
        Unit prose = new Unit(0, 1, Kind.PARAGRAPH, "It is a reason to enforce the rule by control.", 12, false, 0, 13, 0, false);
        Layout layout = overAPage(prose, "the", 72 + 18);
        assertEquals(List.of("It is a reason to enforce", "the rule by", "control."), layout.ofUnit(0).stream().map(line -> line.text(prose)).toList());
        assertEquals(List.of(0, 1, 1), layout.ofUnit(0).stream().map(Line::page).toList());
        assertFalse(layout.ofUnit(0).getFirst().hyphenated());

        // "magnetic" can be broken, and was: "mag-" at the foot of the page, though all of it stands on the next
        Unit other = new Unit(0, 1, Kind.PARAGRAPH, "It is a reason to enforce magnetic rule by control.", 12, false, 0, 13, 0, false);
        layout = overAPage(other, "magnetic", 72 + 48);
        assertEquals(List.of("It is a reason to enforce", "magnetic rule by", "control."), layout.ofUnit(0).stream().map(line -> line.text(other)).toList());
        assertFalse(layout.ofUnit(0).getFirst().hyphenated());
    }

    @Test
    void aWordHyphenatedOverAPageKeepsItsHeadOnThePageBefore() {
        // the end label stands only the tail's width into the next page's first line: "netic", 30 points
        Unit prose = new Unit(0, 1, Kind.PARAGRAPH, "It is a reason to enforce magnetic rule by control.", 12, false, 0, 13, 0, false);
        Layout layout = overAPage(prose, "magnetic", 72 + 30);
        assertEquals(List.of("It is a reason to enforce mag-", "netic rule by", "control."), layout.ofUnit(0).stream().map(line -> line.text(prose)).toList());
        assertTrue(layout.ofUnit(0).getFirst().hyphenated());
    }

    /** The labels of a row that leads a page: its first word's start label stays on the row before, its end label follows the running head. */
    @Test
    void aRowThatLeadsAPageKeepsItsFirstWord() {
        Unit listing = new Unit(0, 0, Kind.VERBATIM, "one two\nthree four\nfive", 8, false, 0, 0, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 690));
        items.add(new Item("one", 0, 80, 700));
        items.add(new Item(Boolean.FALSE, 0, 94.4, 700));
        items.add(new Item("two", 0, 99.2, 700));
        items.add(new Item(Boolean.FALSE, 0, 113.6, 700));
        items.add(new Item("three", 0, 113.6, 700));              // left behind at the row before's end
        items.add(new Item("1", 0, 72, 741));                     // the folio
        items.add(new Item(Boolean.FALSE, 0, 72, 748));
        items.add(new Item("Head", 1, 72, 37));                   // the next page's running head
        items.add(new Item(Boolean.FALSE, 1, 96, 44));
        items.add(new Item(Boolean.FALSE, 1, 72, 44));            // the head's own closing label
        items.add(new Item(Boolean.FALSE, 1, 104, 86));           // the end of "three"
        items.add(new Item("four", 1, 108.8, 86));
        items.add(new Item(Boolean.FALSE, 1, 128, 86));
        items.add(new Item("five", 1, 80, 97));
        items.add(new Item(Boolean.FALSE, 1, 80, 97));            // the listing's closing label, at its left edge

        Layout layout = TypstOracle.align(items, List.of(listing), LETTER, (text, unit, mono, bold, italic) -> text.length() * 4.8);

        List<Line> lines = inSourceOrder(layout, listing);
        assertEquals(List.of("one two", "three four", "five"), lines.stream().map(l -> l.text(listing)).toList());
        assertEquals(List.of(0, 1, 1), lines.stream().map(Line::page).toList());
        assertEquals(List.of(700.0, 86.0, 97.0), lines.stream().map(Line::baseline).toList());
    }

    @Test
    void typstsOwnWrappingOfAListingLosesNoCharacter(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        String tail = "the quick brown fox jumps over the lazy dog and keeps going past the measure of the page until it wraps";
        StringBuilder text = new StringBuilder("""
                top: one
                    indented: two
                col0
                single
                    x
                  y
                """);
        text.append("  expansion: ").append(tail).append(" @id=a-hyphenated-identifier-that-must-break-at-its-own-hyphens-near-the-right-margin-of-the-page\n");
        text.append("    prerequisite: ").append(tail).append('\n');
        text.append("      value = [1,1]\n");
        text.append("aaa https://example.com/").append("some/long/path/".repeat(20)).append(" tail\n");
        text.append("    ").append("foo|bar|baz|qux|".repeat(14)).append('\n');
        text.append("  ").append("unbreakable".repeat(14)).append(" end\n\n");
        // Down to a page's foot, then over it.
        for (int i = 0; i < 26; i++) {
            text.append(i % 2 == 0 ? "    " : "  ").append("short ").append(i).append('\n');
        }
        for (int i = 0; i < 6; i++) {
            text.append(i % 2 == 0 ? "    " : "  ").append("line ").append(i).append(' ').append(tail).append(" @id=closing-identifier-").append(i).append('\n');
        }
        text.append("      last: https://example.com/").append("the/final/word/".repeat(10));
        DocumentModel model = new DocumentModel("T", List.of(new DocumentModel.Verbatim("", text.toString())));
        List<Unit> units = ModelUnits.of(model, 12);
        Unit listing = units.stream().filter(u -> u.kind() == Kind.VERBATIM).findFirst().orElseThrow();
        Path source = folder.resolve("layout.typ");
        Files.writeString(source, TypstWriter.write(model, TypstWriter.PageSetup.DEFAULT, TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);

        Layout layout = new TypstOracle(folder, source, null, (t, unit, mono, bold, italic) -> t.length() * MONO_ADVANCE * unit.fontSize()).layout(units, LETTER);

        assertTrue(layout.pages() > 1, "the listing crosses a page: " + layout.notes());
        List<Line> lines = inSourceOrder(layout, listing);
        double character = (lines.get(1).x() - lines.get(0).x()) / 4;   // "indented" stands four columns in from "top"
        assertEquals(listing.fontSize() * MONO_ADVANCE, character, 0.05, "typst sets a listing at the unit's size");
        double measure = LETTER.contentLeft() + LETTER.contentWidth() - TypstOracle.RAW_INSET;
        StringBuilder drawn = new StringBuilder();
        for (Line line : lines) {
            String row = line.text(listing);
            assertTrue(line.x() >= LETTER.contentLeft() && line.x() < LETTER.contentLeft() + 200, "a row starts at the block's edge or its indent: " + line);
            assertTrue(row.startsWith("unbreakable") || line.x() + row.length() * character <= measure + 1, "a row fits the measure: " + row);
            drawn.append(row);
        }
        assertEquals(ink(listing.text()), ink(drawn.toString()), "every character once, in order");
        for (int k = 1; k < lines.size(); k++) {
            Line above = lines.get(k - 1);
            Line below = lines.get(k);
            assertTrue(below.page() > above.page() || below.baseline() > above.baseline() + 5, "each row below the last: " + above + " then " + below);
        }
    }

    /** Prose of the given length with what a batch of words could disturb: quotes, hard breaks, words that hyphenate. */
    private static String prose(int words) {
        String[] cycle = {"The", "\"characteristically\"", "unmistakable", "well-known", "dog's", "uncopyrightable", "paragraph",
            "(runs", "over)", "3.5%", "of", "the", "\u2018measure\u2019,", "and", "keeps", "going."};
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < words; i++) {
            text.append(i == 0 ? "" : i % 41 == 0 ? " +\n" : " ").append(cycle[i % cycle.length]);
        }
        return text.toString();
    }

    /** A listing of the given length with what a batch of words could disturb: indents, inner runs of spaces, blank lines. */
    private static String listing(int words) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < words; i++) {
            if (i % 7 == 0) {
                text.append(i == 0 ? "" : i % 21 == 0 ? "\n\n" : "\n").append(i % 2 == 0 ? "    " : "  ");
            }
            text.append("word").append(i).append(i % 3 == 0 ? "   " : " ");
        }
        return text.toString().stripTrailing();
    }

    private static List<Line> linesOf(Path folder, String typst, List<Unit> units) throws IOException {
        Path source = folder.resolve("lines.typ");
        Files.writeString(source, typst, StandardCharsets.UTF_8);
        Layout layout = new TypstOracle(folder, source, null, (t, unit, mono, bold, italic) -> t.length() * MONO_ADVANCE * unit.fontSize()).layout(units, LETTER);
        assertFalse(layout.lines().isEmpty(), layout.notes().toString());
        return layout.lines();
    }

    @Test
    void batchingTheWordsMovesNoLine(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        // Past one batch and under Typst's limit, so the lines can be read with the rule and without it. A
        // description's closing label does move, to its word's true end when a nested list follows; nothing reads it.
        DocumentModel.ListBlock nested = new DocumentModel.ListBlock(DocumentModel.ListBlock.Kind.ORDERED, "", List.of(new DocumentModel.Item("", "A step.", List.of())));
        DocumentModel model = new DocumentModel("T", List.of(
                new DocumentModel.Paragraph(prose(420)),
                new DocumentModel.Verbatim("", listing(420)),
                new DocumentModel.ListBlock(DocumentModel.ListBlock.Kind.UNORDERED, "", List.of(
                        new DocumentModel.Item("", prose(300), List.of(new DocumentModel.Verbatim("", listing(300)))))),
                new DocumentModel.ListBlock(DocumentModel.ListBlock.Kind.DESCRIPTION, "", List.of(new DocumentModel.Item("Term", prose(300), List.of(nested)))),
                new DocumentModel.Table("", List.of(), 1, List.of(List.of("Head", "Other"), List.of(prose(300), "cell")))));
        List<Unit> units = ModelUnits.of(model, 12);
        String batched = TypstWriter.write(model, TypstWriter.PageSetup.DEFAULT, TypstWriter.Labels.WORDS);
        assertTrue(batched.contains(TypstOracle.RUN_RULE));

        assertEquals(linesOf(folder, batched.replace(TypstOracle.RUN_RULE, ""), units), linesOf(folder, batched, units));
    }

    @Test
    void aListingOfThousandsOfWordsHasItsLayout(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        // Typst stops a single rule at 512 words in a run; this is over that on many lines, and on one.
        String text = listing(6000) + "\n" + "word ".repeat(1500).strip() + "\nlast";
        DocumentModel model = new DocumentModel("T", List.of(new DocumentModel.Verbatim("", text)));
        List<Unit> units = ModelUnits.of(model, 12);
        Unit unit = units.stream().filter(u -> u.kind() == Kind.VERBATIM).findFirst().orElseThrow();
        Path source = folder.resolve("layout.typ");
        Files.writeString(source, TypstWriter.write(model, TypstWriter.PageSetup.DEFAULT, TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);

        Layout layout = new TypstOracle(folder, source, null, (t, u, mono, bold, italic) -> t.length() * 6.12).layout(units, LETTER);

        assertTrue(layout.pages() > 10, "the listing runs over many pages: " + layout.pages() + " " + layout.notes());
        List<Line> lines = inSourceOrder(layout, unit);
        StringBuilder drawn = new StringBuilder();
        for (int k = 0; k < lines.size(); k++) {
            drawn.append(lines.get(k).text(unit));
            if (k > 0) {
                Line above = lines.get(k - 1);
                Line below = lines.get(k);
                assertTrue(below.page() > above.page() || below.baseline() > above.baseline() + 5, "each row below the last: " + above + " then " + below);
            }
        }
        assertEquals(ink(unit.text()), ink(drawn.toString()), "every character once, in order");
    }

    @Test
    void aParagraphOfThousandsOfWordsHasItsLayout(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        DocumentModel model = new DocumentModel("T", List.of(new DocumentModel.Paragraph("word ".repeat(4000).strip())));
        List<Unit> units = ModelUnits.of(model, 12);
        Unit unit = units.stream().filter(u -> u.kind() == Kind.PARAGRAPH).findFirst().orElseThrow();
        Path source = folder.resolve("layout.typ");
        Files.writeString(source, TypstWriter.write(model, TypstWriter.PageSetup.DEFAULT, TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);

        Layout layout = new TypstOracle(folder, source, null, (t, u, mono, bold, italic) -> t.length() * 6.12).layout(units, LETTER);

        assertTrue(layout.pages() > 5, "the paragraph runs over pages: " + layout.pages() + " " + layout.notes());
        StringBuilder drawn = new StringBuilder();
        layout.ofUnit(unit.index()).stream().sorted(Comparator.comparingInt(Line::from)).forEach(line -> drawn.append(line.text(unit)));
        assertEquals(ink(unit.text()), ink(drawn.toString()), "every word once, in order");
    }

    @Test
    void aTableRowIsPlacedWholeAndAUnitWithoutWordsIsNoted() {
        Unit row = new Unit(0, 0, Kind.TABLE_ROW, "cell one  │  cell two", 12, false, 0, 0, 0, false);
        Unit image = new Unit(1, 1, Kind.OTHER, "🖼 image::diagram.svg[]", 12, false, 0, 0, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "cell", 0, 77, 105, 101);
        word(items, "one", 0, 103, 105, 121);
        word(items, "cell", 0, 200, 105, 222);
        word(items, "two", 0, 226, 105, 244);
        items.add(new Item(1, 0, 72, 150));

        Layout layout = TypstOracle.align(items, List.of(row, image), LETTER, WIDTH);

        assertEquals(List.of(new Line(0, 0, 77, 105, 0, row.text().length(), false)), layout.ofUnit(0),
                "a row sits on its first word's baseline, at that word's left");
        assertTrue(layout.ofUnit(1).isEmpty());
        assertEquals(List.of("1 unit(s) matched no word of typst's and are not placed: [1/OTHER '\uD83D\uDDBC image::diagram.svg[]']"), layout.notes());
    }

    @Test
    void aCaptionTypstPutsBeforeATableSkipsNoRow() {
        Unit header = new Unit(0, 0, Kind.TABLE_ROW, "Attribute  │  Value", 12, false, 0, 0, 0, false);
        Unit row = new Unit(1, 0, Kind.TABLE_ROW, "topic  │  Context -- Female", 12, false, 0, 0, 0, false);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 93));
        word(items, "Context", 0, 72, 100, 114);                   // the caption, which no unit draws
        word(items, "--", 0, 117, 100, 129);
        word(items, "Female", 0, 132, 100, 168);
        word(items, "Attribute", 0, 77, 120, 131);
        word(items, "Value", 0, 264, 120, 294);
        word(items, "topic", 0, 77, 140, 107);
        word(items, "Context", 0, 264, 140, 306);
        word(items, "--", 0, 309, 140, 321);
        word(items, "Female", 0, 324, 140, 360);

        Layout layout = TypstOracle.align(items, List.of(header, row), LETTER, WIDTH);

        assertEquals(1, layout.ofUnit(0).size(), "the header row is placed, not skipped for the caption");
        assertEquals(120, layout.ofUnit(0).getFirst().baseline());
        assertEquals(140, layout.ofUnit(1).getFirst().baseline());
        assertTrue(layout.notes().isEmpty(), layout.notes().toString());
    }

    /** A table of numbered rows that repeat the header's own words, so an alignment that reads a repeat as a row loses its place. */
    private static DocumentModel longTable(int rows) {
        List<List<String>> table = new ArrayList<>();
        table.add(List.of("Name", "Value"));
        for (int r = 0; r < rows; r++) {
            table.add(List.of("Name " + r, "Value of row " + r + ", which is long enough in its narrow column to run onto a second line"));
        }
        return new DocumentModel("T", List.of(new DocumentModel.Table("Rows", List.of(1, 3), 1, table)));
    }

    private static Layout layoutOf(Path folder, DocumentModel model, List<Unit> units) throws IOException {
        Path source = folder.resolve("table.typ");
        Files.writeString(source, TypstWriter.write(model, TypstWriter.PageSetup.DEFAULT, TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);
        return new TypstOracle(folder, source, null, WIDTH).layout(units, LETTER);
    }

    @Test
    void aTableTallerThanAPageKeepsEveryRowInsideThePages(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        DocumentModel model = longTable(90);
        List<Unit> units = ModelUnits.of(model, 12);
        List<Unit> rows = units.stream().filter(u -> u.kind() == Kind.TABLE_ROW).toList();

        Layout layout = layoutOf(folder, model, units);

        assertEquals(List.of(), layout.notes());
        assertTrue(layout.pages() > 2, "the table runs over pages: " + layout.pages());
        for (Line line : layout.lines()) {
            assertTrue(line.baseline() <= LETTER.contentBottom(), "inside the page: " + line);
        }
        for (Unit row : rows.subList(1, rows.size())) {
            assertEquals(1, layout.ofUnit(row.index()).size(), "one line for row " + row.text());
        }
        for (int r = 2; r < rows.size(); r++) {
            Line above = layout.ofUnit(rows.get(r - 1).index()).getFirst();
            Line below = layout.ofUnit(rows.get(r).index()).getFirst();
            assertTrue(below.page() > above.page() || below.baseline() > above.baseline(), "each row below the last: " + above + " then " + below);
        }
    }

    @Test
    void aTableRepeatsItsHeaderAtTheTopOfEveryPageItReaches(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        DocumentModel model = longTable(90);
        List<Unit> units = ModelUnits.of(model, 12);
        Unit header = units.stream().filter(u -> u.kind() == Kind.TABLE_ROW).findFirst().orElseThrow();

        Layout layout = layoutOf(folder, model, units);

        List<Line> own = layout.ofUnit(header.index());
        assertEquals(layout.pages(), own.size(), "one header a page: " + own);
        for (int k = 1; k < own.size(); k++) {
            assertEquals(k, own.get(k).page());
            int page = k;
            double firstOnPage = layout.onPage(page).stream().mapToDouble(Line::baseline).min().orElseThrow();
            assertEquals(firstOnPage, own.get(k).baseline(), "the page's first line");
            assertEquals(0, own.get(k).from());
            assertEquals(header.text().length(), own.get(k).to());
        }
        assertEquals(List.of(), layout.breaks().stream().filter(unit -> unit == header.index()).toList(), "a repeat begins no page");
    }

    @Test
    void aRowTallerThanAPageBreaksRatherThanRunOffIt(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        DocumentModel model = new DocumentModel("T", List.of(new DocumentModel.Table("", List.of(1, 1), 1,
                List.of(List.of("Head", "Other"), List.of("word ".repeat(1500).strip(), "cell"), List.of("After", "it")))));
        List<Unit> units = ModelUnits.of(model, 12);
        Unit after = units.getLast();

        Layout layout = layoutOf(folder, model, units);

        assertEquals(List.of(), layout.notes());
        assertTrue(layout.pages() > 2, "the row runs over pages: " + layout.pages());
        assertEquals(layout.pages() - 1, layout.ofUnit(after.index()).getFirst().page(), "the row after it follows its last page");
    }

    @Test
    void aCellOfBlocksHasALineForEachOfItsBlocks(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        String answer = "Do not take it if you: • are allergic to it • take any of these: ◦ a first medicine Ask your doctor first.";
        List<DocumentModel.Table.Cut> cuts = List.of(new DocumentModel.Table.Cut(0, 0, 0, false),
                new DocumentModel.Table.Cut(answer.indexOf("• are"), 0, 1, false), new DocumentModel.Table.Cut(answer.indexOf("• take"), 0, 1, true),
                new DocumentModel.Table.Cut(answer.indexOf("◦"), 1.3, 1, true), new DocumentModel.Table.Cut(answer.indexOf("Ask"), 0, 0, false));
        DocumentModel model = new DocumentModel("T", List.of(new DocumentModel.Table("", List.of(1, 3), 1,
                List.of(List.of("Question", "Answer"), List.of("Who should not take it?", answer), List.of("After", "it")), "", List.of(),
                List.of(List.of(), List.of(List.of(), cuts)))));
        List<Unit> units = ModelUnits.of(model, 12);
        List<Unit> rows = units.stream().filter(u -> u.kind() == Kind.TABLE_ROW).toList();
        Unit row = rows.get(1);

        Layout layout = layoutOf(folder, model, units);

        assertEquals(List.of(), layout.notes());
        List<LayoutOracle.CellLine> own = layout.cellsOf(row.index()).stream().filter(line -> line.cell() == 1).toList();
        assertEquals(List.of("Do not take it if you:", "• are allergic to it", "• take any of these:", "◦ a first medicine", "Ask your doctor first."),
                own.stream().map(line -> row.text().substring(line.from(), line.to())).toList(), "each block begins a line, an item with its mark");
        double pitch = own.get(2).baseline() - own.get(1).baseline();
        assertTrue(pitch > 12, "an item stands under the item before it: " + pitch);
        assertEquals(pitch, own.get(3).baseline() - own.get(2).baseline(), 0.01, "at one pitch through the list");
        assertTrue(own.get(1).baseline() - own.get(0).baseline() > pitch + 1, "the list stands off from the paragraph over it");
        assertTrue(own.get(4).baseline() - own.get(3).baseline() > pitch + 1, "and the paragraph under it from the list");
        assertEquals(own.get(0).baseline(), layout.ofUnit(row.index()).getFirst().baseline(), 0.01, "the row stands on its first block's line");
        assertTrue(layout.ofUnit(rows.get(2).index()).getFirst().baseline() > own.get(4).baseline() + 12, "the next row is under the cell's last block");
    }

    @Test
    void aCaptionIsNotLeftAtAPagesFootWithoutItsTable(@TempDir Path folder) throws IOException {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        // From room for the caption alone, line by line up to room for the table's head as well.
        for (int lines = 30; lines < 42; lines++) {
            List<String> rows = new ArrayList<>(List.of("Head", "Other"));
            DocumentModel model = new DocumentModel("T", List.of(
                    new DocumentModel.Paragraph("Filler. +\n".repeat(lines) + "Filler."),
                    new DocumentModel.Table("Caption", List.of(1, 1), 1, List.of(rows, List.of("One", "Two"), List.of("Three", "Four")))));
            List<Unit> units = ModelUnits.of(model, 12);
            Unit caption = units.stream().filter(u -> u.kind() == Kind.OTHER).findFirst().orElseThrow();
            Unit first = units.stream().filter(u -> u.kind() == Kind.TABLE_ROW).skip(1).findFirst().orElseThrow();

            Layout layout = layoutOf(folder, model, units);

            assertEquals(layout.pageOf(first.index()), layout.pageOf(caption.index()), "at " + lines + " lines above it");
        }
    }

    @Test
    void aRowsCellsHaveTheirOwnLinesAndAShortCellIsNotLost() {
        // "1.5" is a cell of three characters: matched four characters at a time past the bar, it was not placed at all
        Unit row = new Unit(0, 0, Kind.TABLE_ROW, "Lost per reaction  \u2502  1.5  \u2502  Treatment and revision; order of magnitude", 11, false, 0, 0, 0, false)
                .withColumns(List.of(3, 1, 3));
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 90));
        word(items, "Lost", 0, 77, 104, 100);
        word(items, "per", 0, 103, 104, 120);
        items.add(new Item("reaction", 0, 124, 104));
        items.add(new Item(Boolean.FALSE, 0, 77, 104));            // a cell's last word: its end label at the cell's left edge, on its own baseline
        items.add(new Item("1.5", 0, 274, 96));
        items.add(new Item(Boolean.FALSE, 0, 274, 104));
        word(items, "Treatment", 0, 349, 104, 400);
        word(items, "and", 0, 404, 104, 420);
        word(items, "revision;", 0, 424, 104, 470);
        word(items, "order", 0, 474, 104, 500);
        word(items, "of", 0, 504, 104, 514);
        items.add(new Item("magnitude", 0, 349, 120));
        items.add(new Item(Boolean.FALSE, 0, 349, 120.4));
        items.add(new Item(null, 0, 72, 130));

        Layout layout = TypstOracle.align(items, List.of(row), LETTER, WIDTH);

        assertEquals(1, layout.ofUnit(0).size(), "the row is one line of the page");
        assertEquals(List.of("0:Lost per reaction@104.0", "1:1.5@104.0", "2:Treatment and revision; order of@104.0", "2:magnitude@120.4"),
                layout.cellsOf(0).stream().map(c -> c.cell() + ":" + row.text().substring(c.from(), c.to()) + "@" + c.baseline()).toList(),
                "each cell's lines, where its words' end labels stand");
    }

    @Test
    void aRowBrokenOverAPageStandsOnBothAndTheHeaderAboveItsRestIsFound() {
        Unit header = new Unit(0, 0, Kind.TABLE_ROW, "Name  \u2502  Value", 11, true, 0, 0, 0, false).withColumns(List.of(1, 1));
        Unit row = new Unit(1, 0, Kind.TABLE_ROW, "One two  \u2502  three four", 11, false, 0, 0, 0, false).withColumns(List.of(1, 1));
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 690));
        word(items, "Name", 0, 77, 700, 100);
        word(items, "Value", 0, 311, 700, 340);
        // the row's first cell, both its lines, is answered before the header set again above its second
        word(items, "One", 0, 77, 716, 95);
        items.add(new Item("two", 0, 99, 716));                   // left at the end of the line before
        word(items, "59", 0, 300, 742, 312);                      // the folio and the running head between
        word(items, "Head", 1, 72, 37, 96);
        items.add(new Item(Boolean.FALSE, 1, 77, 96));
        word(items, "Name", 1, 77, 80, 100);                      // the header again, after a word of its own page
        word(items, "Value", 1, 311, 80, 340);
        word(items, "three", 0, 311, 716, 335);
        items.add(new Item("four", 0, 339, 716));
        items.add(new Item(Boolean.FALSE, 1, 311, 96));
        items.add(new Item(null, 1, 72, 110));

        Layout layout = TypstOracle.align(items, List.of(header, row), LETTER, WIDTH);

        assertEquals(List.of(0, 1), layout.ofUnit(0).stream().map(Line::page).toList(), "the header on its page and again on the next: " + layout.lines());
        assertEquals(List.of(0, 1), layout.ofUnit(1).stream().map(Line::page).toList(), "the row on each page it reaches");
        assertEquals(96, layout.ofUnit(1).get(1).baseline(), 0.01, "at the first baseline it has there");
        assertEquals(List.of("0:One@p0", "0:two@p1", "1:three@p0", "1:four@p1"),
                layout.cellsOf(1).stream().map(c -> c.cell() + ":" + row.text().substring(c.from(), c.to()) + "@p" + c.page()).toList());
    }

    @Test
    void aNotesLastWordAloneOnItsLastLineStaysAtTheFootOfItsPage() {
        Unit prose = new Unit(0, 0, Kind.PARAGRAPH, "A claim.\u00b9", 11, false, 0, 0, 0, false)
                .withInline(List.of(), List.of(new InlineText.Mark(8, 1)), 0);
        Unit note = new Unit(1, 0, Kind.FOOTNOTE, "\u00b9An estimate, open to revision from the team.", 11 * LayoutOracle.FOOTNOTE_SCALE, false, 0, 0, 0, false)
                .withInline(List.of(), List.of(), 1);
        List<Item> items = new ArrayList<>();
        items.add(new Item(0, 0, 72, 72));
        word(items, "A", 0, 72, 80, 80);
        word(items, "claim.", 0, 84, 80, 110);
        items.add(new Item(TypstOracle.NOTE_START, 0, 72, 700));
        word(items, "1", 0, 82, 708, 86);
        word(items, "An", 0, 86, 708, 98);
        word(items, "estimate,", 0, 101, 708, 140);
        word(items, "open", 0, 143, 708, 165);
        word(items, "to", 0, 168, 708, 178);
        word(items, "revision", 0, 181, 708, 215);
        word(items, "from", 0, 218, 708, 240);
        word(items, "the", 0, 243, 708, 258);
        items.add(new Item("team.", 0, 540, 708));                // alone on the last line, the last baseline of the page
        items.add(new Item(Boolean.FALSE, 0, 72, 720));
        items.add(new Item(TypstOracle.NOTE_END, 0, 72, 720));
        word(items, "1", 0, 110, 76, 114);
        items.add(new Item(null, 0, 72, 90));

        Layout layout = TypstOracle.align(items, List.of(prose, note), LETTER, WIDTH);

        assertEquals(List.of(0, 0), layout.ofUnit(1).stream().map(Line::page).toList(), "both lines of the note at the foot of its page: " + layout.lines());
        assertEquals("team.", layout.ofUnit(1).getLast().text(note));
    }

    @Test
    void aRepeatedHeaderIsTakenOutOfTheWordsOnlyAtAPagesTop() {
        Unit header = new Unit(0, 0, Kind.TABLE_ROW, "Name  \u2502  Value", 12, true, 0, 0, 0, false);
        TypstOracle.Word name = new TypstOracle.Word("Name", 0, 77, 80, 0, 100, 80);
        TypstOracle.Word value = new TypstOracle.Word("Value", 0, 200, 80, 0, 230, 80);
        TypstOracle.Word midPage = new TypstOracle.Word("Name", 0, 77, 100, 0, 100, 100);
        TypstOracle.Word midPageValue = new TypstOracle.Word("Value", 0, 200, 100, 0, 230, 100);
        TypstOracle.Word again = new TypstOracle.Word("Name", 1, 77, 80, 1, 100, 80);
        TypstOracle.Word againValue = new TypstOracle.Word("Value", 1, 200, 80, 1, 230, 80);
        TypstOracle.Word row = new TypstOracle.Word("Name", 1, 77, 100, 1, 100, 100);
        List<List<TypstOracle.Word>> repeats = new ArrayList<>();

        List<TypstOracle.Word> words = TypstOracle.withoutRepeats(List.of(name, value, midPage, midPageValue, again, againValue, row), List.of(header), repeats);

        assertEquals(List.of(name, value, midPage, midPageValue, row), words, "the header itself stays, and a row that reads like it");
        assertEquals(List.of(List.of(again, againValue)), repeats);
    }

    @Test
    void theLayoutsBreaksNameTheUnitEachPageStartsWith() {
        Layout layout = new Layout(3, List.of(
                new Line(0, 0, 72, 80, 0, 5, false),
                new Line(1, 1, 72, 80, 0, 5, false),
                new Line(1, 2, 72, 80, 6, 9, false)), true, 0, List.of());

        assertEquals(List.of(1, -1), layout.breaks());
        assertEquals(1, layout.pageOf(1));
        assertEquals(-1, layout.pageOf(7));
        assertEquals(new int[] {1, 2}[0], new Unit(0, 0, Kind.VERBATIM, "ab\ncd\nef", 10, false, 0, 0, 0, false).paragraphAt(5)[0]);
        assertEquals(2, new Unit(0, 0, Kind.VERBATIM, "ab\ncd\nef", 10, false, 0, 0, 0, false).paragraphAt(7)[0]);
        assertEquals(1, new Unit(0, 0, Kind.VERBATIM, "ab\ncd\nef", 10, false, 0, 0, 0, false).paragraphAt(7)[1]);
    }
}
