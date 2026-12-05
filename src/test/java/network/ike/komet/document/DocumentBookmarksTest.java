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

import network.ike.komet.document.DocumentBookmarks.Bookmark;
import network.ike.komet.document.DocumentBookmarks.Line;
import network.ike.komet.document.DocumentBookmarks.Placed;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bookmark kept, found again, named, and written into a line and taken out of it. */
class DocumentBookmarksTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();

    @Test
    void aBookmarkIsKeptAndReadBackWhateverItsNameHolds() {
        Bookmark kept = new Bookmark(A, B, "Methods — 50% of “cases” & more\u0007", "2.1 Scope, and | bars", DocumentBookmarks.digest("The line."));
        String value = kept.encode();
        assertFalse(value.chars().anyMatch(c -> c < 0x20), "no control character reaches the preferences' XML: " + value);
        assertEquals(kept, Bookmark.decode(kept.key(), value).orElseThrow());
        assertTrue(Bookmark.decode("not a uuid", value).isEmpty());
        assertTrue(Bookmark.decode(A.toString(), "too few").isEmpty());
    }

    @Test
    void aBookmarkIsFoundByItsLineThenByItsTextAndOtherwiseIsGone() {
        List<Line> lines = List.of(new Line(UUID.randomUUID(), "= Title"), new Line(A, "First."), new Line(C, "Moved unchanged."),
                new Line(B, "Last."));
        Bookmark byId = new Bookmark(A, B, "By id", "", "");
        Bookmark byText = new Bookmark(UUID.randomUUID(), UUID.randomUUID(), "By text", "", DocumentBookmarks.digest("  Moved unchanged. "));
        Bookmark gone = new Bookmark(UUID.randomUUID(), UUID.randomUUID(), "Gone", "Results", DocumentBookmarks.digest("Edited away."));
        List<Placed> placed = DocumentBookmarks.place(List.of(gone, byText, byId), lines);
        assertEquals(List.of("By id", "By text", "Gone"), placed.stream().map(Placed::name).toList(), "in reading order, the gone one last");
        assertEquals(1, placed.get(0).first());
        assertEquals(3, placed.get(0).last());
        assertEquals(2, placed.get(1).first());
        assertEquals(2, placed.get(1).last(), "a run's last line not found: the bookmark is its first line");
        assertTrue(placed.get(2).gone());
        assertEquals("Results", placed.get(2).section());
        assertFalse(placed.get(0).shared());
    }

    @Test
    void anAnchorAmongALinesWordsIsASharedBookmarkAndOneOnItsOwnLineIsNot() {
        assertEquals(List.of(new DocumentBookmarks.Shared("scope", "Scope of the study")),
                DocumentBookmarks.shared("[[scope,Scope of the study]]The study enrolled 40 sites."));
        assertEquals(List.of(new DocumentBookmarks.Shared("later", "later")), DocumentBookmarks.shared("Words then [[later]] more words."));
        assertEquals(List.of(), DocumentBookmarks.shared("[[section-id]]"), "a block's id for cross-references");
        assertEquals(List.of(), DocumentBookmarks.shared("* [[[iso]]] ISO 14971"), "a bibliography entry");
        assertEquals(List.of(), DocumentBookmarks.shared("See <<scope>> and nothing more."));
        List<Placed> placed = DocumentBookmarks.place(List.of(), List.of(new Line(null, "[[x]]"), new Line(null, "[[y,Why]]Words.")));
        assertEquals(1, placed.size());
        assertTrue(placed.getFirst().shared());
        assertEquals("y", placed.getFirst().id());
        assertEquals(1, placed.getFirst().first());
    }

    @Test
    void sharingWritesTheAnchorWhereAsciiDocReadsItAndRemovingTakesOnlyIt() {
        assertEquals("[[scope,Scope]]The study enrolled.", DocumentBookmarks.anchored("The study enrolled.", "scope", "Scope"));
        assertEquals("  [[scope,Scope]]Indented words.", DocumentBookmarks.anchored("  Indented words.", "scope", "Scope"));
        assertEquals("* [[item,An item]]The first item", DocumentBookmarks.anchored("* The first item", "item", "An item"));
        assertEquals(". [[step,Step]]Do this", DocumentBookmarks.anchored(". Do this", "step", "Step"));
        assertEquals("== [[methods,Methods]]Methods", DocumentBookmarks.anchored("== Methods", "methods", "Methods"));
        assertEquals("| [[cell,A cell]]Hazard", DocumentBookmarks.anchored("| Hazard", "cell", "A cell"));
        assertEquals("[[x,No bracket here]]Words", DocumentBookmarks.anchored("Words", "x", "No ]bracket here]"));
        String both = "[[a,Ay]]Words [[b,Bee]]more.";
        assertEquals("Words [[b,Bee]]more.", DocumentBookmarks.unanchored(both, "a"));
        assertEquals("[[a,Ay]]Words more.", DocumentBookmarks.unanchored(both, "b"));
        assertEquals("[[a,New name]]Words [[b,Bee]]more.", DocumentBookmarks.renamed(both, "a", "New name"));
    }

    @Test
    void anIdIsTheNameInWordsAndNeverOneTheDocumentHas() {
        Set<String> taken = DocumentBookmarks.ids(List.of("[[scope]]", "[#methods]", "[source,java,id=\"code\"]", "* [[[iso]]] ISO", "[[shared,Shared]]Words"));
        assertEquals(Set.of("scope", "methods", "code", "iso", "shared"), taken);
        assertEquals("scope-2", DocumentBookmarks.idFor("Scope", taken));
        assertEquals("methods-materials", DocumentBookmarks.idFor("Méthods & Materials!", taken));
        assertEquals("bookmark-2026-results", DocumentBookmarks.idFor("2026 results", taken));
        assertEquals("bookmark", DocumentBookmarks.idFor("— !", taken));
    }

    @Test
    void aNewBookmarkIsOfferedItsSectionAndItsFirstWords() {
        assertEquals("Methods — The study enrolled forty sites.", DocumentBookmarks.defaultName("Methods", "The study enrolled forty sites."));
        assertEquals("The study.", DocumentBookmarks.defaultName("", "The study."));
        assertEquals("Methods", DocumentBookmarks.defaultName("Methods", "Methods"), "a heading is not named twice");
        String long_ = DocumentBookmarks.defaultName("A rather long section heading", "and a sentence that goes on well past the length a name should have");
        assertTrue(long_.length() <= DocumentBookmarks.DEFAULT_NAME_LENGTH + 1 && long_.endsWith("…"), long_);
        assertEquals("Bookmark", DocumentBookmarks.defaultName("", " "));
    }
}
