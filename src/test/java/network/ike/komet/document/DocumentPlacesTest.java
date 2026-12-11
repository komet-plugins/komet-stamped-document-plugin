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

import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import network.ike.komet.document.DocumentPlaces.Found;
import network.ike.komet.document.DocumentPlaces.Outcome;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every way of naming a place comes to lines of the assembly shown (IKE-Network/ike-issues#1456):
 * the beginning, an anchor, a tag, lines by number, lines at a commit, and a block or a line by
 * its public id, in the document itself and in a file it includes.
 */
class DocumentPlacesTest {

    private static final String HOST_PATH = "docs/host.adoc";
    private static final String PART_PATH = "docs/part.adoc";

    private static final String HOST = """
            = Host

            Opening line.

            [[scope]]
            == Scope

            The scope paragraph, line one.
            Line two of it.

            // tag::brief[]
            Brief line one.
            Brief line two.
            // end::brief[]

            include::part.adoc[tag=inner]

            == Closing

            The end.
            """;

    private static final String PART = """
            = Part

            Outside the tag.

            // tag::inner[]
            [#inner-anchor]
            Inside the tag.
            // end::inner[]

            After the tag.
            """;

    private final StoredDocument host = RegionFixture.parse(HOST, 0);
    private final StoredDocument part = RegionFixture.parse(PART, 10_000);
    private final DocumentAssembly assembly = DocumentAssembly.of(host, HOST_PATH, path -> PART_PATH.equals(path) ? Optional.of(part) : Optional.empty());

    /** The ordinal of the line that reads so. */
    private int at(String text) {
        for (int i = 0; i < assembly.lines().size(); i++) {
            if (assembly.lines().get(i).text().equals(text)) {
                return i;
            }
        }
        throw new AssertionError("no line reads “" + text + "”");
    }

    /** A file's lines are numbered as they stand in it. */
    private int numbered(DocumentAssembly.Member member, int number) {
        List<StoredLine> lines = member.document().lines();
        return number < 1 || number > lines.size() ? -1 : assembly.ordinal(member, lines.get(number - 1).nid());
    }

    private Found find(String path, DocumentPlace place) {
        return DocumentPlaces.find(assembly, path, place, this::numbered, (member, revision) -> Optional.empty(), id -> OptionalLong.empty());
    }

    private static void assertAt(int first, int last, Found found) {
        assertTrue(found.found(), found.said());
        assertEquals(List.of(first, last), List.of(found.first(), found.last()));
    }

    @Test
    void theIncludeShowsItsTaggedLinesInPlace() {
        assertEquals(List.of(HOST_PATH, PART_PATH), assembly.members().stream().map(DocumentAssembly.Member::path).toList());
        assertEquals(at("include::part.adoc[tag=inner]") + 2, at("Inside the tag."), "the fixture: the part's region follows its include line");
        assertFalse(assembly.lines().stream().anyMatch(line -> line.text().equals("Outside the tag.")));
    }

    @Test
    void theBeginningIsTheFirstLineOfTheFile() {
        assertAt(0, 0, find("", DocumentPlace.top()));
        assertAt(at("[#inner-anchor]"), at("[#inner-anchor]"), find(PART_PATH, DocumentPlace.top()));
    }

    @Test
    void anAnchorIsItsBlocksOwnLines() {
        assertAt(at("== Scope"), at("== Scope"), find("", DocumentPlace.anchor("scope")));
        assertAt(at("Inside the tag."), at("Inside the tag."), find("", DocumentPlace.anchor("inner-anchor")));
        assertAt(at("Inside the tag."), at("Inside the tag."), find(PART_PATH, DocumentPlace.anchor("inner-anchor")));
        Found none = find("", DocumentPlace.anchor("nowhere"));
        assertEquals(Outcome.NOT_FOUND, none.outcome());
        assertEquals("The document has no anchor nowhere.", none.said());
    }

    @Test
    void aTagIsTheLinesBetweenItsTagLines() {
        assertAt(at("Brief line one."), at("Brief line two."), find("", DocumentPlace.tag("brief")));
        assertAt(at("[#inner-anchor]"), at("Inside the tag."), find(PART_PATH, DocumentPlace.tag("inner")));
        Found none = find("", DocumentPlace.tag("nothing"));
        assertEquals(Outcome.NOT_FOUND, none.outcome());
        assertEquals("The file has no lines tagged nothing.", none.said());
    }

    @Test
    void linesAreTheFilesLinesAsLastCommitted() {
        assertAt(at("The scope paragraph, line one."), at("Line two of it."), find("", DocumentPlace.lines(8, 9)));
        assertAt(at("Inside the tag."), at("Inside the tag."), find(PART_PATH, DocumentPlace.lines(7, 7)));
        assertAt(at("The end."), at("The end."), find(HOST_PATH, DocumentPlace.lines(20, 400)), "a range that runs past the file's end is the lines it has");
        assertEquals(Outcome.NOT_FOUND, find("", DocumentPlace.lines(400, 401)).outcome());
    }

    @Test
    void aPlaceThePartShownLeavesOutIsInTheFileItself() {
        Found outside = find(PART_PATH, DocumentPlace.lines(3, 3));
        assertEquals(Outcome.NOT_SHOWN_HERE, outside.outcome(), "the include shows the tagged lines alone: the card opens the file for the rest");
        assertEquals("This document does not show line 3 of the file.", outside.said());
        assertEquals(Outcome.NOT_THIS_DOCUMENT, find("docs/other.adoc", DocumentPlace.top()).outcome());
    }

    @Test
    void linesAtACommitAreTheSameStoredLinesWhereTheyStandNow() {
        // the file as it stood at commit abc1234: before the opening line and the anchor were written, and with a line since removed
        List<StoredLine> then = new ArrayList<>();
        then.add(host.lines().get(0));                                           // 1  = Host
        then.add(host.lines().get(1));                                           // 2
        then.add(new StoredLine(999, "A line since removed.", null, null, List.of()));   // 3
        then.add(host.lines().get(5));                                           // 4  == Scope
        then.add(host.lines().get(6));                                           // 5
        then.add(host.lines().get(7));                                           // 6  The scope paragraph, line one.
        then.add(host.lines().get(8));                                           // 7  Line two of it.
        DocumentPlaces.History history = (member, revision) -> "abc1234".equals(revision) && member.host() ? Optional.of(then) : Optional.empty();

        Found same = DocumentPlaces.find(assembly, "", new DocumentPlace.Lines(6, 7, "abc1234", ""), this::numbered, history, id -> OptionalLong.empty());
        assertAt(at("The scope paragraph, line one."), at("Line two of it."), same);
        assertEquals("", same.said());

        String hash = LineRange.hashOf(List.of("The scope paragraph, line one.", "Line two of it."));
        Found unchanged = DocumentPlaces.find(assembly, "", new DocumentPlace.Lines(6, 7, "abc1234", hash), this::numbered, history, id -> OptionalLong.empty());
        assertEquals("", unchanged.said(), "the lines read as the annotation's hash says");
        Found changed = DocumentPlaces.find(assembly, "", new DocumentPlace.Lines(6, 7, "abc1234", "ffffff"), this::numbered, history, id -> OptionalLong.empty());
        assertAt(at("The scope paragraph, line one."), at("Line two of it."), changed);
        assertEquals("The text of lines 6 to 7 has changed since commit abc1234.", changed.said());

        Found gone = DocumentPlaces.find(assembly, "", new DocumentPlace.Lines(3, 3, "abc1234", ""), this::numbered, history, id -> OptionalLong.empty());
        assertAt(1, 1, gone);
        assertEquals("The text of line 3 at commit abc1234 is no longer in the document: this is where it stood.", gone.said());

        Found unknown = DocumentPlaces.find(assembly, "", new DocumentPlace.Lines(8, 9, "0000000", ""), this::numbered, history, id -> OptionalLong.empty());
        assertAt(at("The scope paragraph, line one."), at("Line two of it."), unknown);
        assertEquals("The knowledge base has no commit 0000000 of this file: shown is lines 8 to 9 of the file as last committed.", unknown.said());
    }

    @Test
    void aBlockOrALineIsFoundByItsPublicId() {
        PublicId line = PublicIds.of(UUID.randomUUID());
        PublicId section = PublicIds.of(UUID.randomUUID());
        PublicId stranger = PublicIds.of(UUID.randomUUID());
        long scope = host.blocks().values().stream().filter(block -> block.title().equals("Scope")).mapToLong(StoredBlock::nid).findFirst().orElseThrow();
        Map<PublicId, Long> nids = Map.of(line, host.lines().get(8).nid(), section, scope, stranger, 123_456_789L);
        DocumentPlaces.Components components = id -> nids.containsKey(id) ? OptionalLong.of(nids.get(id)) : OptionalLong.empty();

        assertAt(at("Line two of it."), at("Line two of it."),
                DocumentPlaces.find(assembly, "", DocumentPlace.component(line), this::numbered, (m, r) -> Optional.empty(), components));
        assertAt(at("== Scope"), at("== Scope"),
                DocumentPlaces.find(assembly, "", DocumentPlace.component(section), this::numbered, (m, r) -> Optional.empty(), components));
        assertAt(at("== Scope"), at("== Scope"),
                DocumentPlaces.find(assembly, "", DocumentPlace.anchor(section.asUuidArray()[0].toString()), this::numbered, (m, r) -> Optional.empty(), components),
                "an id no anchor has, that is a public id, names the block or the line with that id");
        assertEquals(Outcome.NOT_FOUND,
                DocumentPlaces.find(assembly, "", DocumentPlace.component(stranger), this::numbered, (m, r) -> Optional.empty(), components).outcome(),
                "a component of the knowledge base that is no part of this document");
        assertEquals(Outcome.NOT_FOUND, find("", DocumentPlace.component(PublicIds.of(UUID.randomUUID()))).outcome());
    }

    private static void assertAt(int first, int last, Found found, String why) {
        assertTrue(found.found(), why + ": " + found.said());
        assertEquals(List.of(first, last), List.of(found.first(), found.last()), why);
    }
}
