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

import design.knowledge.stamp.adoc.dialect.Block;
import dev.ikm.tinkar.common.id.PublicIds;
import network.ike.komet.document.DocumentAssembly.Identified;
import network.ike.komet.document.DocumentAssembly.Include;
import network.ike.komet.document.DocumentAssembly.Member;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Includes that name a document by its identity, {@code include::k:uuid=<id>[…]} (decision 9 of
 * {@code plan-2026-11-28-documents-kept-only-here}): a document saved only in the knowledge base
 * and a file alike are shown in place, in a document saved only here and in a file.
 */
class DocumentAssemblyByIdentityTest {

    private static long nextNid = 5000;

    private static final UUID TALK = UUID.fromString("6a1c0e3e-8d0b-4b8e-9b51-0f3c2d7e4a11");
    private static final UUID CASE = UUID.fromString("0b7f9a52-3c41-4d0e-9f6a-2a1d5e7c8b90");
    private static final UUID NOTES = UUID.fromString("3e2b7c1d-5a4f-4e6b-8c9d-1f0a2b3c4d5e");

    /** A document of those lines, with an anchor, and a root whose title is the first line's when it is a title. */
    private static StoredDocument document(UUID anchor, String... texts) {
        List<StoredLine> lines = new ArrayList<>();
        for (String text : texts) {
            lines.add(new StoredLine(nextNid++, text, null, null, List.of()));
        }
        StoredBlock root = null;
        Map<Long, StoredBlock> blocks = new HashMap<>();
        if (texts.length > 0 && texts[0].startsWith("= ")) {
            root = new StoredBlock(nextNid++, Block.Kind.DOCUMENT, 0, texts[0].substring(2), "",
                    lines.stream().map(StoredLine::nid).toList(), null, lines.stream().map(StoredLine::nid).toList());
            blocks.put(root.nid(), root);
        }
        return new StoredDocument(PublicIds.of(anchor), "abc1234", lines, 1, List.of(), root, blocks, Map.of());
    }

    private static String include(UUID identity) {
        return "include::" + IncludeResolver.BY_IDENTITY + identity + "[leveloffset=+1,title=\"x\"]";
    }

    @Test
    void aDocumentSavedHereIncludesAnotherAndAFileByTheirIdentities() {
        StoredDocument talk = document(TALK, "= Talk", "", "Opening.", "", include(CASE), "", include(NOTES), "", "include::other.adoc[]", "", "Closing.");
        StoredDocument teachingCase = document(CASE, "= Case for the teaching conference", "", "The case.");
        StoredDocument notes = document(NOTES, "= Notes", "", "A note.");
        Map<UUID, Identified> store = Map.of(
                CASE, Identified.of(teachingCase, ""),                         // saved only in the knowledge base
                NOTES, Identified.of(notes, "docs/notes.adoc"));               // a file whose header names it

        DocumentAssembly assembly = DocumentAssembly.of(talk, "", path -> Optional.empty(), rest -> List.of(), List.of(),
                id -> Optional.ofNullable(store.get(id)));

        List<Member> children = assembly.children();
        assertEquals(2, children.size(), "both includes by identity are followed in a document with no folder");
        Member kept = children.get(0);
        assertTrue(kept.savedHereOnly());
        assertEquals(IncludeResolver.BY_IDENTITY + CASE, kept.path(), "known by its identity, having no path");
        assertEquals("Case for the teaching conference", kept.label(), "and named by its title");
        assertEquals("Case for the teaching conference", kept.fileName());
        Member file = children.get(1);
        assertFalse(file.savedHereOnly());
        assertEquals("docs/notes.adoc", file.path(), "a file found by its identity keeps its path");
        assertTrue(assembly.includes().stream().noneMatch(i -> i.target().equals("other.adoc")),
                "a path names nothing from a document with no folder: the line stays a line, as it always has");
        assertTrue(assembly.lines().stream().map(StoredLine::text).toList().containsAll(List.of("The case.", "A note.")));
    }

    @Test
    void aFileIncludesADocumentSavedOnlyHere() {
        StoredDocument guide = document(UUID.randomUUID(), "= Guide", "", include(CASE), "", "include::part.adoc[]");
        StoredDocument teachingCase = document(CASE, "= Case for the teaching conference", "", "The case.");
        StoredDocument part = document(UUID.randomUUID(), "A part.");

        DocumentAssembly assembly = DocumentAssembly.of(guide, "docs/guide.adoc",
                path -> path.equals("docs/part.adoc") ? Optional.of(part) : Optional.empty(), rest -> List.of(), List.of(),
                id -> id.equals(CASE) ? Optional.of(Identified.of(teachingCase, "")) : Optional.empty());

        assertEquals(List.of(IncludeResolver.BY_IDENTITY + CASE, "docs/part.adoc"), assembly.children().stream().map(Member::path).toList(),
                "an include by identity and one by path, side by side");
    }

    @Test
    void anIdentityTheStoreDoesNotHoldStaysALineThatSaysSo() {
        UUID absent = UUID.randomUUID();
        StoredDocument talk = document(TALK, "= Talk", "", include(absent), "", include(CASE), "", "include::k:uuid=not-an-id[]");
        DocumentAssembly assembly = DocumentAssembly.of(talk, "", path -> Optional.empty(), rest -> List.of(), List.of(),
                id -> id.equals(CASE) ? Optional.of(Identified.absent("Case for the teaching conference is in the Trash")) : Optional.empty());

        List<String> notes = assembly.includes().stream().map(Include::note).toList();
        assertEquals(List.of("no document with ID " + absent + " is in this knowledge base", "Case for the teaching conference is in the Trash",
                "not resolved: not-an-id is not a document ID"), notes);
        assertTrue(assembly.children().isEmpty());
    }

    @Test
    void twoDocumentsThatIncludeEachOtherStopWhereTheyBegan() {
        StoredDocument talk = document(TALK, "= Talk", "", include(CASE));
        StoredDocument teachingCase = document(CASE, "= Case for the teaching conference", "", include(TALK));
        Map<UUID, Identified> store = Map.of(TALK, Identified.of(talk, ""), CASE, Identified.of(teachingCase, ""));

        DocumentAssembly assembly = DocumentAssembly.of(talk, "", path -> Optional.empty(), rest -> List.of(), List.of(),
                id -> Optional.ofNullable(store.get(id)));

        assertEquals(1, assembly.children().size());
        Include back = assembly.includes().get(1);
        assertFalse(back.resolved());
        assertEquals("a cycle: Talk is already being shown here, and would include itself", back.note());
    }

    @Test
    void anIncludeByIdentityShowsTheTaggedPassageAlone() {
        StoredDocument guide = document(UUID.randomUUID(), "= Guide", "",
                "include::" + IncludeResolver.BY_IDENTITY + CASE + "[tag=brief,title=\"Case\"]");
        StoredDocument teachingCase = document(CASE, "// tag::brief[]", "The brief.", "// end::brief[]", "", "The rest.");

        DocumentAssembly assembly = DocumentAssembly.of(guide, "docs/guide.adoc", path -> Optional.empty(), rest -> List.of(), List.of(),
                id -> Optional.of(Identified.of(teachingCase, "")));

        Member brief = assembly.children().getFirst();
        assertEquals("tag=brief", brief.tags());
        List<String> shown = brief.shown().lines().stream().map(StoredLine::text).toList();
        assertTrue(shown.contains("The brief.") && !shown.contains("The rest."), shown.toString());
    }

    @Test
    void theLineInsertWritesNamesTheIdentityAndTheTitle() {
        String line = IncludeResolver.includeLine(CASE, "Case \"for\" teaching [draft]");
        assertEquals("include::k:uuid=" + CASE + "[leveloffset=+1,title=\"Case 'for' teaching [draft)\"]", line);
        assertEquals(Optional.of(CASE), IncludeResolver.identity("k:uuid=" + CASE));
        assertEquals(Optional.empty(), IncludeResolver.identity("k:uuid=not-an-id"));
        assertTrue(IncludeResolver.byIdentity("k:uuid=not-an-id"));
        assertFalse(IncludeResolver.byIdentity("cases/teaching.adoc"));
        assertEquals(1, IncludeResolver.includes(List.of("= T", "", line)).size(), "the parser reads it as an include");
        assertTrue(DocumentEditor.insertable(Block.Kind.OPAQUE, line + "\n"), "Insert may add it as a block of its own");
        assertFalse(DocumentEditor.insertable(Block.Kind.OPAQUE, ":toc: left\n"), "but no other opaque line");
    }
}
