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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lines a change of headings gives a file, and the changes that are refused with their reason. */
class HeadingChangesTest {

    private static final List<String> FILE = List.of(
            "= Title",                              // 0
            "",
            "Opening words.",                       // 2
            "",
            "== Method",                            // 4
            "",
            "First sentence.",                      // 6
            "Second sentence, the one. And more.",  // 7
            "Third sentence.",                      // 8
            "",
            "* an item",                            // 10
            "* another",                            // 11
            "",
            "=== Detail",                           // 13
            "",
            "A detail.",                            // 15
            "",
            "==== Finer",                           // 17
            "",
            "Finer still.",                         // 19
            "",
            "== Results",                           // 21
            "",
            "What was found.");                     // 23

    @Test
    void aWholeParagraphBecomesOneHeadingLine() {
        HeadingChanges.Change made = HeadingChanges.toHeading(FILE, 6, 9, 2);
        assertEquals("", made.refusal());
        assertEquals("=== First sentence. Second sentence, the one. And more. Third sentence.", made.lines().get(made.line()));
        assertEquals(FILE.size() - 2, made.lines().size(), "three lines became one");
        assertEquals("", made.lines().get(made.line() - 1));
        assertEquals("", made.lines().get(made.line() + 1));
        assertEquals("* an item", made.lines().get(made.line() + 2));
    }

    @Test
    void aSentencePartsItsParagraph() {
        HeadingChanges.Change made = HeadingChanges.toHeading(FILE, 6, 9, 7, 0, 7, "Second sentence, the one.".length(), 2);
        assertEquals("", made.refusal());
        assertEquals(List.of("First sentence.", "", "=== Second sentence, the one.", "", "And more.", "Third sentence.", ""), made.lines().subList(6, 13));
        assertEquals(8, made.line());

        HeadingChanges.Change stop = HeadingChanges.toHeading(FILE, 6, 9, 8, 0, 8, "Third sentence".length(), 2);
        assertEquals(List.of("First sentence.", "Second sentence, the one. And more.", "", "=== Third sentence.", "", "* an item"), stop.lines().subList(6, 12),
                "the full stop left over goes with its sentence");

        HeadingChanges.Change across = HeadingChanges.toHeading(FILE, 6, 9, 6, 6, 7, 15, 2);
        assertEquals(List.of("First", "", "=== sentence. Second sentence", "", ", the one. And more.", "Third sentence.", ""), across.lines().subList(6, 13));
    }

    @Test
    void aHeadingBecomesAParagraphAndBack() {
        HeadingChanges.Change made = HeadingChanges.toParagraph(FILE, 21);
        assertEquals("", made.refusal());
        assertEquals("Results", made.lines().get(21));
        assertEquals(FILE.size(), made.lines().size());
        assertEquals(FILE, HeadingChanges.toHeading(made.lines(), 21, 22, 1).lines());
        assertTrue(HeadingChanges.toParagraph(FILE, 0).refusal().contains("title"));
        assertTrue(HeadingChanges.toParagraph(FILE, 2).refused());
    }

    @Test
    void aLevelThatSkipsOneIsRefusedWithItsReason() {
        assertEquals("“Opening words.” would be a subsection straight under the document's title, with no section above it:"
                + " a heading stands one level below the heading it is under.", HeadingChanges.toHeading(FILE, 2, 3, 2).refusal());
        assertEquals("", HeadingChanges.toHeading(FILE, 2, 3, 1).refusal());
        String alone = HeadingChanges.level(FILE, 13, 1).refusal();
        assertTrue(alone.startsWith("“Finer” would be a level 3 heading under “Detail”, which is a section:"), alone);
        assertTrue(alone.endsWith("Raise level and Lower level move a heading together with its subsections."), alone);
        assertTrue(HeadingChanges.toParagraph(FILE, 4).refusal().startsWith("“Detail” would be a subsection straight under the document's title"));
        assertEquals("", HeadingChanges.level(FILE, 21, 2).refusal(), "Results becomes a subsection of Method");
        assertEquals("=== Results", HeadingChanges.level(FILE, 21, 2).lines().get(21));
        assertEquals("", HeadingChanges.level(FILE, 17, 2).refusal(), "Finer becomes a subsection beside Detail");
    }

    @Test
    void aHeadingIsRaisedAndLoweredWithItsSubsections() {
        HeadingChanges.Change raised = HeadingChanges.shift(FILE, 13, -1);
        assertEquals("", raised.refusal());
        assertEquals("== Detail", raised.lines().get(13));
        assertEquals("=== Finer", raised.lines().get(17));
        assertEquals("== Results", raised.lines().get(21), "the next section is not part of it");
        assertEquals(FILE, HeadingChanges.shift(raised.lines(), 13, 1).lines());

        HeadingChanges.Change lowered = HeadingChanges.shift(FILE, 21, 1);
        assertEquals("=== Results", lowered.lines().get(21));
        assertTrue(HeadingChanges.shift(FILE, 4, -1).refusal().contains("“Method” is not raised"));
        assertTrue(HeadingChanges.shift(FILE, 4, 1).refusal().contains("straight under the document's title"));
        assertTrue(HeadingChanges.shift(FILE, 0, 1).refusal().contains("title"));
        assertTrue(HeadingChanges.shift(FILE, 6, 1).refused());
        List<String> deep = new java.util.ArrayList<>(FILE);
        deep.addAll(List.of("", "=== A", "", "==== B", "", "===== C", "", "====== D", "", "Words."));
        assertTrue(HeadingChanges.shift(deep, 25, 1).refusal().contains("“D” would be deeper than level 5"));
    }

    @Test
    void aHeadingIsBegunAfterTheWholeBlockAtItsSectionsLevel() {
        HeadingChanges.Change inList = HeadingChanges.begin(FILE, 10);
        assertEquals("", inList.refusal());
        assertEquals(List.of("* an item", "* another", "", "== Heading", "", "=== Detail"), inList.lines().subList(10, 16), "after the whole list, beside Method");
        HeadingChanges.Change inDetail = HeadingChanges.begin(FILE, 15);
        assertEquals(List.of("A detail.", "", "=== Heading", "", "==== Finer"), inDetail.lines().subList(15, 20));
        HeadingChanges.Change atEnd = HeadingChanges.begin(FILE, 23);
        assertEquals(List.of("What was found.", "", "== Heading"), atEnd.lines().subList(23, 26));
        HeadingChanges.Change opening = HeadingChanges.begin(FILE, 2);
        assertEquals(List.of("Opening words.", "", "== Heading", "", "== Method"), opening.lines().subList(2, 7));
        HeadingChanges.Change onHeading = HeadingChanges.begin(FILE, 13);
        assertEquals(List.of("=== Detail", "", "=== Heading", "", "A detail."), onHeading.lines().subList(13, 18), "after a heading, a heading of its level");
    }

    @Test
    void wordsInsideABlockAreNotMadeAHeading() {
        List<String> file = List.of("= Title", "", "====", "Words in an example.", "====", "", ".A title", "Words with a title.");
        HeadingChanges.Change inside = HeadingChanges.toHeading(file, 3, 4, 1);
        assertTrue(inside.refused(), String.valueOf(inside.lines()));
        assertTrue(inside.refusal().contains("inside a block"), inside.refusal());
        assertTrue(HeadingChanges.toHeading(file, 6, 8, 1).refusal().contains("title of its own"));
        assertFalse(HeadingChanges.begin(file, 3).refused());
        assertEquals(List.of("====", "", "== Heading", "", ".A title"), HeadingChanges.begin(file, 3).lines().subList(4, 9), "after the whole example");
    }
}
