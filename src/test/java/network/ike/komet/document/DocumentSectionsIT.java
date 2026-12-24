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
import design.knowledge.stamp.adoc.dialect.IkeDialectParser;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A change of a document's sections as a pending edit (IKE-Network/ike-issues#1307): a paragraph
 * made a heading, a heading given another level or made a paragraph again. The blocks after a
 * heading belong to it, so such a change moves blocks from one section into another; the store
 * then has the blocks the text has, the lines and the blocks that stay keep their identity, the
 * change is taken back like any other, and the person's commit settles it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentSectionsIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    private static final String ORIGINAL = """
            :topic-id: dev-sections-%s

            = Sections

            The opening paragraph.

            A heading to be.

            What the heading will contain.
            It has two lines.

            * the first item
            * the second item

            NOTE: A note in passing.

            == Method

            How it was done.

            ----
            a listing
            ----

            === Detail

            A detail of the method.

            == Results

            What was found.
            """;

    @TempDir
    Path root;

    private EditCoordinateRecord edit;
    private int day;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        try {
            HeadlessFx.select();
            javafx.application.Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
        }
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
        edit = Coordinates.Edit.Default();
    }

    @AfterAll
    void teardownDatabase() {
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    @Test
    void aParagraphMadeAHeadingContainsTheBlocksAfterItUpToTheNextHeadingOfItsLevel() throws Exception {
        Path dir = repository("heading");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        StoredDocument before = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long line = lineOf(before, "A heading to be.");
        long paragraph = block(before, Block.Kind.PARAGRAPH, "A heading to be.");
        long contained = block(before, Block.Kind.PARAGRAPH, "What the heading will contain.");
        long list = before.blocks().values().stream().filter(b -> b.kind() == Block.Kind.LIST).findFirst().orElseThrow().nid();
        long method = section(before, "Method");
        List<String> target = new ArrayList<>(committed);
        target.set(target.indexOf("A heading to be."), "== A heading to be.");

        DocumentEditor.Restructured done = DocumentEditor.restructure(anchor, target, edit);

        assertEquals(new DocumentEditor.Restructured(1, 0, 0, 0, 1, 1), done, "one line changed; the paragraph is gone and a section is new");
        assertEquals(target, lines(anchor, true), "the pending document is the text asked for");
        assertEquals(committed, lines(anchor, false), "the committed document is as git has it");
        assertAgrees(anchor);
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        assertEquals(line, lineOf(pending, "== A heading to be."), "the line is the same line, with other text");
        assertFalse(pending.blocks().containsKey(paragraph), "the paragraph is no block of the document now");
        StoredBlock made = pending.blocks().get(section(pending, "A heading to be."));
        assertEquals(1, made.level());
        assertEquals(List.of(contained, list), made.members().stream().filter(pending.blocks()::containsKey).limit(2).toList(),
                "the blocks after the heading are in its section, the blocks they were");
        assertEquals(3, made.members().stream().filter(pending.blocks()::containsKey).count(), "the two paragraphs' worth, the list and the note");
        assertTrue(pending.root().members().contains(method), "the next heading of its level ends it");
        assertFalse(made.members().contains(method));
        assertEquals(Long.MAX_VALUE, pending.line(line).orElseThrow().latest().time(), "the line is edited and not committed");
        assertEquals(1, pending.lines().stream().filter(l -> l.latest().time() == Long.MAX_VALUE).count(), "and it is the only one");

        assertTrue(DocumentEditor.cancel(anchor));
        assertEquals(committed, lines(anchor, true), "discarded, the document is as committed");
        assertAgrees(anchor);
    }

    @Test
    void aHeadingGivenAnotherLevelMovesWithTheBlocksItContains() throws Exception {
        Path dir = repository("level");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        StoredDocument before = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long method = section(before, "Method");
        long results = section(before, "Results");
        long found = block(before, Block.Kind.PARAGRAPH, "What was found.");
        List<String> target = new ArrayList<>(committed);
        target.set(target.indexOf("== Results"), "=== Results");

        DocumentEditor.Restructured done = DocumentEditor.restructure(anchor, target, edit);

        assertEquals(new DocumentEditor.Restructured(1, 0, 0, 1, 0, 0), done, "the heading's line and its section; no block is new or gone");
        assertEquals(target, lines(anchor, true));
        assertAgrees(anchor);
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        assertEquals(2, pending.blocks().get(results).level(), "the section is the block it was, a level lower");
        assertTrue(pending.blocks().get(method).members().contains(results), "inside the section before it");
        assertFalse(pending.root().members().contains(results));
        assertTrue(pending.blocks().get(results).members().contains(found), "with what it contained");

        // and back: a level higher again, which is the committed text
        assertEquals(new DocumentEditor.Restructured(1, 0, 0, 1, 0, 0), DocumentEditor.restructure(anchor, committed, edit));
        assertEquals(committed, lines(anchor, true));
        assertAgrees(anchor);
        assertTrue(DocumentEditor.cancelUnchanged(anchor), "the text is as committed, so nothing is left pending");
        assertTrue(DocumentEditor.pending(anchor).isEmpty());
    }

    @Test
    void aHeadingMadeAParagraphLeavesItsBlocksToTheSectionBeforeIt() throws Exception {
        Path dir = repository("paragraph");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        StoredDocument before = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long method = section(before, "Method");
        long results = section(before, "Results");
        long found = block(before, Block.Kind.PARAGRAPH, "What was found.");
        List<String> target = new ArrayList<>(committed);
        target.set(target.indexOf("== Results"), "Results");

        DocumentEditor.Restructured done = DocumentEditor.restructure(anchor, target, edit);

        assertEquals(new DocumentEditor.Restructured(1, 0, 0, 0, 1, 1), done);
        assertEquals(target, lines(anchor, true));
        assertAgrees(anchor);
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        assertFalse(pending.blocks().containsKey(results), "the section is gone");
        long detail = section(pending, "Detail");
        assertTrue(pending.blocks().get(detail).members().contains(found), "what it contained is in the section its words are now in");
        assertTrue(pending.blocks().get(detail).members().contains(block(pending, Block.Kind.PARAGRAPH, "Results")));
        assertTrue(pending.blocks().get(method).members().contains(detail));
        DocumentEditor.cancel(anchor);
    }

    @Test
    void aSentenceInAParagraphMadeAHeadingPartsTheParagraph() throws Exception {
        Path dir = repository("part");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        StoredDocument before = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long first = lineOf(before, "What the heading will contain.");
        long second = lineOf(before, "It has two lines.");
        long paragraph = block(before, Block.Kind.PARAGRAPH, "What the heading will contain.");
        List<String> target = new ArrayList<>(committed);
        int at = target.indexOf("It has two lines.");
        target.set(at, "== It has two lines.");
        target.add(at, "");

        DocumentEditor.Restructured done = DocumentEditor.restructure(anchor, target, edit);

        assertEquals(1, done.changed(), done.toString());
        assertEquals(1, done.added(), "the blank line that parts the heading from the words before it");
        assertEquals(target, lines(anchor, true));
        assertAgrees(anchor);
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        assertEquals(second, lineOf(pending, "== It has two lines."), "the sentence's line is the heading's line");
        assertEquals(List.of(first), pending.blocks().get(paragraph).members(), "the paragraph is the block it was, with the words before");
        assertNotEquals(Long.MAX_VALUE, pending.line(first).orElseThrow().latest().time(), "a line that did not change is not edited");
        DocumentEditor.cancel(anchor);
    }

    @Test
    void aChangeOfSectionsIsSettledByThePersonsCommit() throws Exception {
        Path dir = repository("settle");
        Path file = dir.resolve("note.adoc");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        List<String> target = new ArrayList<>(lines(anchor, false));
        target.set(target.indexOf("A heading to be."), "== A heading to be.");
        target.set(target.indexOf("=== Detail"), "== Detail");
        target.set(target.indexOf("== Results"), "=== Results");
        DocumentEditor.restructure(anchor, target, edit);
        assertEquals(target, lines(anchor, true));
        assertAgrees(anchor);

        Files.write(file, target);
        commit(dir, "bob", "Change the sections");
        GitDocumentMaterializer.materialize(dir, file);
        DocumentEditor.Settlement settlement = DocumentEditor.settle(anchor);

        assertTrue(settlement.settled() && settlement.carried(), settlement.toString());
        assertTrue(DocumentEditor.pending(anchor).isEmpty(), "nothing is left pending");
        assertEquals(target, lines(anchor, false), "the committed document is the commit");
        assertEquals(target, lines(anchor, true));
        assertEquals(0, DocumentEditingIT.pendingVersionsPerElement(anchor), "no provisional block or line remains");
        assertAgrees(anchor);
        assertEquals(List.of(), DocumentEditor.restorable(anchor), "a carried edit leaves nothing to restore");
    }

    @Test
    void aChangeOfSectionsAmongOtherEditsIsTakenBackAndTheEditingGoesOn() throws Exception {
        Path dir = repository("among");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        DocumentEditor.editBlock(anchor, block(GitDocumentMaterializer.load(anchor, true).orElseThrow(), Block.Kind.PARAGRAPH,
                "The opening paragraph."), "The opening paragraph, revised.", edit);
        List<String> edited = lines(anchor, true);
        List<String> target = new ArrayList<>(edited);
        target.set(target.indexOf("A heading to be."), "== A heading to be.");

        // the way Undo and Redo write a file's text: over whatever is pending
        WorkingTreeEdit.Read made = WorkingTreeEdit.rewrite(anchor, target, Calculators.View.Default(), edit);
        assertEquals(WorkingTreeEdit.Outcome.READ, made.outcome(), made.reason());
        assertEquals(target, lines(anchor, true));
        assertAgrees(anchor);

        WorkingTreeEdit.Read back = WorkingTreeEdit.rewrite(anchor, edited, Calculators.View.Default(), edit);
        assertEquals(WorkingTreeEdit.Outcome.READ, back.outcome(), back.reason());
        assertEquals(edited, lines(anchor, true), "the heading is a paragraph again and the other edit stands");
        assertAgrees(anchor);
        assertFalse(DocumentEditor.cancelUnchanged(anchor), "the other edit is still pending");

        // the paragraph that was a heading for a while is edited like any other
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        DocumentEditor.editBlock(anchor, block(pending, Block.Kind.PARAGRAPH, "A heading to be."), "Not a heading after all.", edit);
        List<String> expected = new ArrayList<>(edited);
        expected.set(expected.indexOf("A heading to be."), "Not a heading after all.");
        assertEquals(expected, lines(anchor, true));
        assertAgrees(anchor);
        // and a block inside the section is edited while the heading stands
        WorkingTreeEdit.rewrite(anchor, target, Calculators.View.Default(), edit);
        pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        DocumentEditor.editBlock(anchor, block(pending, Block.Kind.PARAGRAPH, "What the heading will contain."),
                "What the heading contains.\nIt has two lines.", edit);
        DocumentEditor.editBlock(anchor, section(pending, "A heading to be."), "== A heading", edit);
        List<String> last = new ArrayList<>(target);
        last.set(last.indexOf("What the heading will contain."), "What the heading contains.");
        last.set(last.indexOf("== A heading to be."), "== A heading");
        assertEquals(last, lines(anchor, true));
        assertAgrees(anchor);
        assertEquals(committed, lines(anchor, false));
        DocumentEditor.cancel(anchor);
    }

    @Test
    void aHeadingEditedToAnotherLevelInItsSourceIsWrittenAsTheTextHasIt() throws Exception {
        Path dir = repository("source");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        StoredDocument before = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long detail = section(before, "Detail");

        DocumentEditor.Edit done = DocumentEditor.editBlock(anchor, detail, "== Detail, on its own", edit);

        assertTrue(done.changedAnything());
        List<String> expected = new ArrayList<>(committed);
        expected.set(expected.indexOf("=== Detail"), "== Detail, on its own");
        assertEquals(expected, lines(anchor, true));
        assertAgrees(anchor);
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        assertEquals(1, pending.blocks().get(detail).level());
        assertTrue(pending.root().members().contains(detail), "the section stands beside the one it was in");
        DocumentEditor.cancel(anchor);
    }

    @Test
    void aFileWhoseSectionsChangedOutsideKometIsReadAsAnEdit() throws Exception {
        Path dir = repository("outside");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);
        List<String> file = new ArrayList<>(committed);
        int at = file.indexOf("== Results");
        file.addAll(at, List.of("== Discussion", "", "What it may mean.", "", "* one reading", "* another", ""));
        file.set(file.indexOf("=== Detail"), "== Detail");
        Files.write(dir.resolve("note.adoc"), file);

        WorkingTreeEdit.Read read = WorkingTreeEdit.readFile(anchor, dir, "note.adoc", edit);

        assertEquals(WorkingTreeEdit.Outcome.READ, read.outcome(), read.reason());
        assertEquals(file, lines(anchor, true), "the pending edit is the file, line for line");
        assertEquals(committed, lines(anchor, false));
        assertAgrees(anchor);
        DocumentEditor.cancel(anchor);
    }

    @Test
    void linesKeepTheirPlaceThroughAChangeOfHeadingMarks() {
        assertEquals("[0→0, 1→2, 2→4]", pairs(List.of("A.", "B.", "C."), List.of("A.", "", "== B.", "", "C.")));
        assertEquals("[0→0]", pairs(List.of("== B."), List.of("B.")), "the marks aside, the same words");
        assertEquals("[0→0]", pairs(List.of("A. B. C."), List.of("A.", "", "== B.", "", "C.")), "a line parted keeps its first part");
        assertEquals("[0→0, 2→1]", pairs(List.of("A.", "", "B."), List.of("One.", "Two.")), "a line of words is never a blank line's");
    }

    private static String pairs(List<String> before, List<String> after) {
        return DocumentEditor.pairLines(before, after).stream().sorted(java.util.Comparator.comparingInt(p -> p[0]))
                .map(p -> p[0] + "→" + p[1]).toList().toString();
    }

    // ── what the store has, against what the text has ───────────────────────────

    /** The stored blocks are the blocks the parser reads in the pending text: kinds, levels, titles and what contains what. */
    static void assertAgrees(PublicId anchor) {
        StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        List<String> text = pending.lines().stream().map(StoredLine::text).toList();
        StringBuilder parsed = new StringBuilder();
        shape(IkeDialectParser.parse(text).root(), "", parsed);
        StringBuilder stored = new StringBuilder();
        shape(pending, pending.root(), "", stored);
        assertEquals(parsed.toString(), stored.toString(), "the stored blocks are the text's");
        assertEquals(DocumentEditor.structural(IkeDialectParser.parse(text)).size(), new DocumentOutline(pending).nodes().size());
    }

    private static void shape(Block block, String indent, StringBuilder into) {
        into.append(indent).append(block.kind()).append(' ').append(block.level()).append(" '").append(block.title()).append("'\n");
        if (!DocumentEditor.structuredOpen(block.kind(), block.parameters())) {
            block.children().forEach(child -> shape(child, indent + "  ", into));
        }
    }

    private static void shape(StoredDocument document, StoredBlock block, String indent, StringBuilder into) {
        into.append(indent).append(block.kind()).append(' ').append(block.level()).append(" '").append(block.title()).append("'\n");
        if (StructuredBlocks.kindOf(block).isEmpty()) {
            for (long member : block.members()) {
                StoredBlock child = document.blocks().get(member);
                if (child != null) {
                    shape(document, child, indent + "  ", into);
                }
            }
        }
    }

    private static List<String> lines(PublicId anchor, boolean pending) {
        return GitDocumentMaterializer.load(anchor, pending).orElseThrow().lines().stream().map(StoredLine::text).toList();
    }

    private static long lineOf(StoredDocument document, String text) {
        return document.lines().stream().filter(l -> l.text().equals(text)).findFirst().orElseThrow().nid();
    }

    private static long block(StoredDocument document, Block.Kind kind, String firstLine) {
        return document.blocks().values().stream().filter(b -> b.kind() == kind && !b.members().isEmpty())
                .filter(b -> document.line(b.members().getFirst()).map(l -> l.text().equals(firstLine)).orElse(false))
                .findFirst().orElseThrow().nid();
    }

    private static long section(StoredDocument document, String title) {
        return document.blocks().values().stream().filter(b -> b.kind() == Block.Kind.SECTION && b.title().equals(title))
                .findFirst().orElseThrow().nid();
    }

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        Files.writeString(dir.resolve("note.adoc"), ORIGINAL.formatted(name));
        commit(dir, "alice", "Add the document");
        return dir;
    }

    private void commit(Path dir, String author, String message) throws Exception {
        git(dir, "add", "note.adoc");
        git(dir, "-c", "user.name=" + author, "-c", "user.email=" + author + "@example.test",
                "commit", "-q", "--no-gpg-sign", "--date=2026-03-" + String.format("%02d", ++day) + "T00:00:00Z", "-m", message);
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), out);
    }
}
