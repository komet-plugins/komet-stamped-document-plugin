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

import network.ike.komet.document.DocumentLists.Entry;
import network.ike.komet.document.DocumentLists.Heading;
import network.ike.komet.document.DocumentLists.Kind;
import network.ike.komet.document.DocumentLists.Term;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The side panel's lists: the contents as a tree, the index gathered, a filter, and the entry being read. */
class DocumentListsTest {

    @Test
    void theContentsNestEachHeadingUnderTheNearestHigherOneBeforeIt() {
        List<Entry> contents = DocumentLists.contents(List.of(
                new Heading(1, "1 Introduction", 3),
                new Heading(2, "1.1 Scope", 7),
                new Heading(3, "1.1.1 Limits", 9),
                new Heading(2, "1.2 Terms", 12),
                new Heading(1, "2 Methods", 20),
                new Heading(3, "A deeper heading with no parent between", 22)));
        assertEquals(List.of("1 Introduction", "2 Methods"), contents.stream().map(Entry::text).toList());
        Entry introduction = contents.getFirst();
        assertEquals(List.of("1.1 Scope", "1.2 Terms"), introduction.children().stream().map(Entry::text).toList());
        assertEquals("1.1.1 Limits", introduction.children().getFirst().children().getFirst().text());
        assertEquals(9, introduction.children().getFirst().children().getFirst().first());
        assertEquals("A deeper heading with no parent between", contents.get(1).children().getFirst().text());
    }

    @Test
    void indexTermsAreReadAsAsciiDocWritesThem() {
        assertEquals(List.of(List.of("Hazard", "rupture"), List.of("Device"), List.of("Risk", "acceptable, as defined", "residual"), List.of("Implant")),
                DocumentLists.terms("indexterm:[Hazard, rupture]The (((Device))) is indexterm:[Risk, \"acceptable, as defined\", residual] an ((Implant))."));
        assertEquals(List.of(List.of("Shown")), DocumentLists.terms("A indexterm2:[Shown] term."));
        assertEquals(List.of(), DocumentLists.terms("Plain words (with a parenthesis) and no terms."));
        assertEquals(List.of(), DocumentLists.terms(null));
    }

    @Test
    void theIndexListsTermsInOrderWithTheSectionsTheyStandIn() {
        List<Entry> index = DocumentLists.index(List.of(
                new Term(List.of("risk"), 10, "Methods"),
                new Term(List.of("Hazard"), 4, "Introduction"),
                new Term(List.of("Hazard"), 5, "Introduction"),
                new Term(List.of("Hazard"), 30, "Results"),
                new Term(List.of("Hazard", "rupture"), 31, "Results"),
                new Term(List.of("device"), 2, "")));
        assertEquals(List.of("device", "Hazard", "risk"), index.stream().map(Entry::text).toList(), "alphabetical, whatever the case");
        Entry device = index.getFirst();
        assertEquals("Before the first section", device.note());
        assertEquals(2, device.first());
        assertTrue(device.children().isEmpty(), "one place: the term goes there itself");
        Entry hazard = index.get(1);
        assertEquals("2 sections", hazard.note());
        assertEquals(4, hazard.first(), "the first place it stands");
        assertEquals(List.of("Introduction", "Results", "rupture"), hazard.children().stream().map(Entry::text).toList(),
                "each section once, at its first place, then the subterms");
        assertEquals(4, hazard.children().getFirst().first());
        assertEquals("Results", hazard.children().get(2).note());
    }

    @Test
    void theFilterKeepsWhatHoldsItsWordsAndTheEntriesThatLeadThere() {
        List<Entry> contents = DocumentLists.contents(List.of(new Heading(1, "Introduction", 1), new Heading(2, "Scope", 2),
                new Heading(2, "Terms", 3), new Heading(1, "Methods", 4)));
        List<Entry> kept = DocumentLists.filter(contents, "scop");
        assertEquals(1, kept.size());
        assertEquals("Introduction", kept.getFirst().text());
        assertEquals(List.of("Scope"), kept.getFirst().children().stream().map(Entry::text).toList());
        assertEquals(contents, DocumentLists.filter(contents, " "));
        assertEquals(List.of("Methods"), DocumentLists.filter(contents, "METHODS").stream().map(Entry::text).toList());
    }

    @Test
    void theEntryBeingReadIsTheLastAtOrBeforeTheLine() {
        List<Entry> contents = DocumentLists.contents(List.of(new Heading(1, "Introduction", 1), new Heading(2, "Scope", 5),
                new Heading(1, "Methods", 20)));
        assertEquals("Scope", DocumentLists.reading(Kind.CONTENTS, contents, 12).orElseThrow().text());
        assertEquals("Methods", DocumentLists.reading(Kind.CONTENTS, contents, 20).orElseThrow().text());
        assertTrue(DocumentLists.reading(Kind.CONTENTS, contents, 0).isEmpty(), "before the first heading");
        assertTrue(DocumentLists.reading(Kind.INDEX, contents, 12).isEmpty(), "a term stands in many places");
    }
}
