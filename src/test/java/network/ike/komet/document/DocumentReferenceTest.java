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

import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.print.InlineText;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A reference to a place in a document is read the way AsciiDoc writes one
 * (IKE-Network/ike-issues#1456): the document as an include names it, and the place by an
 * anchor, a tag or lines. On screen a reference to another document is a link a click
 * follows; a page prints its words.
 */
class DocumentReferenceTest {

    private static final String ID = "3f2a91c0-5d6e-4f70-8a9b-0c1d2e3f4a5b";

    @Test
    void aDocumentAloneIsItsBeginning() {
        DocumentReference reference = DocumentReference.parse("topics/scope.adoc");
        assertEquals("topics/scope.adoc", reference.document());
        assertEquals(DocumentPlace.top(), reference.place());
        assertFalse(reference.here());
        assertEquals(new DocumentReference("k:uuid=" + ID, DocumentPlace.top()), DocumentReference.parse("k:uuid=" + ID));
        assertEquals(UUID.fromString(ID), DocumentReference.parse("k:uuid=" + ID + "#exclusions").identity().orElseThrow(),
                "a document is named by its identity as an include names it");
    }

    @Test
    void anAnchorIsNamedAsACrossReferenceNamesIt() {
        DocumentReference expected = new DocumentReference("topics/scope.adoc", DocumentPlace.anchor("exclusions"));
        assertEquals(expected, DocumentReference.parse("topics/scope.adoc#exclusions"));
        assertEquals(expected, DocumentReference.parse("xref:topics/scope.adoc#exclusions[the [listed] exclusions]"), "the macro's text is not what it names");
        assertEquals(expected, DocumentReference.parse("<<topics/scope.adoc#exclusions,the exclusions>>"));
        assertEquals(expected, DocumentReference.parse("  topics\\scope.adoc#exclusions "), "a path is kept with forward slashes");

        DocumentReference here = DocumentReference.here(DocumentPlace.anchor("exclusions"));
        assertEquals(here, DocumentReference.parse("#exclusions"));
        assertEquals(here, DocumentReference.parse("exclusions"), "a bare id is an anchor of the document the reference is read from");
        assertEquals(here, DocumentReference.parse("<<exclusions>>"));
        assertEquals(here, DocumentReference.parse("xref:exclusions[]"));
        assertTrue(here.here());
        assertEquals(DocumentReference.here(DocumentPlace.anchor("sec:12")), DocumentReference.parse("sec:12"),
                "an id may hold a colon and end in digits: lines are read only after a document's name");
    }

    @Test
    void aTagIsNamedAsAnIncludeNamesIt() {
        assertEquals(new DocumentReference("topics/scope.adoc", DocumentPlace.tag("brief")), DocumentReference.parse("topics/scope.adoc[tag=brief]"));
        DocumentReference several = DocumentReference.parse("include::topics/scope.adoc[tags=brief;terms,leveloffset=+1]");
        assertEquals(new DocumentReference("topics/scope.adoc", DocumentPlace.tag("brief;terms")), several);
        assertEquals("tags=brief;terms", ((DocumentPlace.Tag) several.place()).parameters());
        assertEquals("tag=brief", new DocumentPlace.Tag("brief").parameters());
        assertEquals(new DocumentReference("topics/scope.adoc", DocumentPlace.top()), DocumentReference.parse("include::topics/scope.adoc[leveloffset=+1]"),
                "an include with no part named is the whole document");
    }

    @Test
    void linesAreNamedByNumberAndByTheCommitTheyWereReadAt() {
        DocumentReference plain = new DocumentReference("topics/scope.adoc", DocumentPlace.lines(14, 22));
        assertEquals(plain, DocumentReference.parse("topics/scope.adoc:14-22"));
        assertEquals(plain, DocumentReference.parse("topics/scope.adoc[lines=14..22]"), "as an include's lines attribute writes them");
        assertEquals(new DocumentReference("topics/scope.adoc", DocumentPlace.lines(14, 14)), DocumentReference.parse("topics/scope.adoc:14"));
        assertEquals(DocumentReference.here(DocumentPlace.lines(14, 22)), DocumentReference.parse(":14-22"));
        assertEquals(DocumentPlace.lines(14, 22), new DocumentPlace.Lines(22, 14, null, null), "the ends are put in order");

        DocumentReference annotated = DocumentReference.parse("topics/scope.adoc:14-22@3f2a91c#a1b2c3");
        assertEquals(new DocumentReference("topics/scope.adoc", new DocumentPlace.Lines(14, 22, "3f2a91c", "a1b2c3")), annotated,
                "as an annotation names lines: with the commit they were read at and the hash of their text");
        assertTrue(((DocumentPlace.Lines) annotated.place()).atRevision());
        assertEquals(new DocumentReference("topics/scope.adoc", new DocumentPlace.Lines(14, 22, "3f2a91c", "")),
                DocumentReference.parse("topics/scope.adoc:14-22@3f2a91c"));
        assertThrows(IllegalArgumentException.class, () -> DocumentPlace.lines(0, 3), "lines are counted from 1");
    }

    @Test
    void aReferenceIsReadBackFromWhatItWrites() {
        for (DocumentReference reference : List.of(
                new DocumentReference("topics/scope.adoc", DocumentPlace.top()),
                new DocumentReference("topics/scope.adoc", DocumentPlace.anchor("exclusions")),
                new DocumentReference("topics/scope.adoc", DocumentPlace.tag("brief")),
                new DocumentReference("topics/scope.adoc", DocumentPlace.tag("brief;terms")),
                new DocumentReference("topics/scope.adoc", DocumentPlace.lines(14, 22)),
                new DocumentReference("topics/scope.adoc", DocumentPlace.lines(14, 14)),
                new DocumentReference("topics/scope.adoc", new DocumentPlace.Lines(14, 22, "3f2a91c", "a1b2c3")),
                new DocumentReference("k:uuid=" + ID, DocumentPlace.anchor("exclusions")),
                DocumentReference.here(DocumentPlace.anchor("exclusions")),
                DocumentReference.here(DocumentPlace.tag("brief")),
                DocumentReference.here(DocumentPlace.lines(14, 22)),
                DocumentReference.here(new DocumentPlace.Lines(14, 22, "3f2a91c", "a1b2c3")))) {
            assertEquals(reference, DocumentReference.parse(reference.written()), reference.written());
        }
    }

    @Test
    void whatNamesNothingIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> DocumentReference.parse("  "));
        assertThrows(IllegalArgumentException.class, () -> DocumentReference.parse(null));
        assertThrows(IllegalArgumentException.class, () -> DocumentPlace.anchor(" "));
        assertThrows(IllegalArgumentException.class, () -> DocumentPlace.tag(""));
    }

    // ── on screen a reference to another document is a link; a page prints its words ───────────

    @Test
    void onScreenAReferenceToAnotherDocumentIsALinkAndAPagePrintsItsWords() {
        String line = "See xref:topics/scope.adoc#exclusions[the exclusions] and <<missing>> for more.";
        InlineText screen = InlineText.onScreen(line, new InlineText.Numbering());
        assertEquals("See the exclusions and missing for more.", screen.text());
        assertEquals(List.of(InlineText.REFERENCE + "topics/scope.adoc#exclusions"),
                screen.runs().stream().map(InlineText.Run::href).filter(java.util.Objects::nonNull).toList(),
                "the reference that names a document is a link to it; one to an anchor the document lacks stays words");

        InlineText page = InlineText.of(line, new InlineText.Numbering());
        assertEquals(screen.text(), page.text());
        assertTrue(page.runs().stream().allMatch(run -> run.href() == null), "a page has nowhere to follow it: it prints as it always has");
    }

    @Test
    void theReadingViewFindsTheReferenceUnderThePointer() {
        String text = "See xref:topics/scope.adoc#exclusions[the exclusions] for more.";
        StyleAttributeMap screen = StyleAttributeMap.builder().setFontSize(14).set(LineRunModel.SCREEN, Boolean.TRUE).build();
        LineRunModel model = new LineRunModel.Spec(List.of(new LineRunModel.Paragraph(List.of(
                new LineRunModel.Line(new StoredLine(1, text, null, null, List.of()), text)), " ", screen)))
                .inlined(new InlineText.Numbering()).spec().build(LineRunModel.Decoration.NONE);
        String drawn = model.getPlainText(0);
        assertEquals("See the exclusions for more.", drawn);
        assertEquals("topics/scope.adoc#exclusions", model.referenceAt(TextPos.ofLeading(0, drawn.indexOf("exclusions"))).orElseThrow());
        assertTrue(model.referenceAt(TextPos.ofLeading(0, 1)).isEmpty(), "plain words are no reference");
        assertTrue(model.internalLinkAt(TextPos.ofLeading(0, drawn.indexOf("exclusions"))).isEmpty(), "and it is no link into the document shown");
        assertEquals(new DocumentReference("topics/scope.adoc", DocumentPlace.anchor("exclusions")),
                DocumentReference.parse(model.referenceAt(TextPos.ofLeading(0, drawn.indexOf("exclusions"))).orElseThrow()));
    }
}
