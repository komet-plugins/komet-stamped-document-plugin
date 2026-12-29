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
import design.knowledge.stamp.adoc.identity.GitIdentityAdapter;
import design.knowledge.stamp.adoc.identity.Uuid5;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.komet.actions.KometActionResult;
import dev.ikm.komet.kview.storage.ExportToFile;
import dev.ikm.komet.kview.storage.ImportFromFile;
import dev.ikm.komet.layout.trash.KlTrash;
import dev.ikm.komet.layout.trash.KlTrashItem;
import dev.ikm.tinkar.coordinate.Calculators;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starting a document kept only in the knowledge base: New Document, Copy into This Knowledge Base,
 * the identity each gets, and the refusal in a knowledge base kept only in memory
 * (IKE-Network/ike-issues#1313; decisions 3, 4 and 11 of {@code plan-2026-11-28-documents-kept-only-here},
 * settled by KEC on 2026-11-28).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KeptHereDocumentsIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path root;

    private EditCoordinateRecord edit;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });                             // the cards and the tray follow the Trash on it
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
        } catch (RuntimeException | Error noToolkit) {
            Assumptions.abort("no JavaFX toolkit here: " + noToolkit.getMessage());
        }
        Platform.setImplicitExit(false);
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
        edit = Coordinates.Edit.Default();
    }

    @AfterAll
    void teardownDatabase() {
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    /**
     * A document made from a text, as a command that brings one in from elsewhere makes it: its
     * lines are read back as they were given, a very long line and a line with tabs among them,
     * and another document finds it by the identity it keeps for good.
     */
    @Test
    void aDocumentMadeFromATextIsReadBackAsGivenAndFoundByItsIdentity() {
        String longLine = "<element>" + "<name>a value of the record</name>".repeat(900) + "</element>";
        List<String> given = List.of("= Record as received: a form", ":kept-for: an export", "", "A paragraph.", "",
                "[source,xml]", "----", longLine, "\t<indented>with a tab</indented>", "----");
        KeptHereDocuments.Made made = KeptHereDocuments.newDocument(" Record as received:  a form ", given, edit, false);
        PublicId anchor = made.anchor();
        assertEquals("Record as received: a form", made.title(), "on one line");
        assertEquals(given, KeptHereDocuments.lines(anchor).orElseThrow(), "the lines as given, none wrapped or trimmed");
        assertEquals(given, texts(anchor));
        assertEquals("Record as received: a form", KeptHereDocuments.titleOf(anchor));
        assertTrue(SharedDocuments.keptHereOnly(anchor));

        UUID identity = KeptHereDocuments.identity(anchor).orElseThrow();
        assertEquals(anchor, KeptHereDocuments.find(identity).orElseThrow(), "found by the identity another document names it by");
        assertTrue(KeptHereDocuments.find(UUID.randomUUID()).isEmpty(), "and no document by an identity nothing has");

        KeptHereDocuments.Made second = KeptHereDocuments.newDocument("Record as received: a form", given, edit, false);
        assertNotEquals(identity, KeptHereDocuments.identity(second.anchor()).orElseThrow(), "a second document has an identity of its own");

        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.newDocument(" ", given, edit, false), "a title is asked for");
        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.newDocument("With no lines", List.of(), edit, false));
        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.newDocument("In memory only", given, edit, true),
                "a knowledge base kept only in memory keeps no document");
    }

    /** The header alone, for a search of many documents by an attribute: what is after the first blank line, or not saved, is not in it. */
    @Test
    void theHeaderAloneIsReadToTheFirstBlankLine() throws Exception {
        List<String> given = List.of("= A form", ":cde-record: nih-cde:abc", ":kept-for: an export", "", ":not-in-the-header: no", "", "A paragraph.");
        PublicId anchor = KeptHereDocuments.newDocument("A form", given, edit, false).anchor();
        assertEquals(given.subList(0, 3), KeptHereDocuments.header(anchor));

        long root = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(anchor, root, Block.Kind.PARAGRAPH, "Not saved yet.", edit);
        assertEquals(given.subList(0, 3), KeptHereDocuments.header(anchor), "as last saved");
        assertTrue(DocumentEditor.cancel(anchor));

        PublicId titleAlone = KeptHereDocuments.newDocument("A title alone", edit, false).anchor();
        assertEquals(List.of("= A title alone"), KeptHereDocuments.header(titleAlone));

        Path dir = repository("header-of-a-file");
        Files.writeString(dir.resolve("filed.adoc"), "= Filed\n:cde-record: nih-cde:abc\n\nA line.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        System.setProperty(VertexMaterializer.MODEL_PROPERTY, "prose");
        PublicId prose;
        try {
            prose = GitDocumentMaterializer.materialize(dir, dir.resolve("filed.adoc")).anchor();
        } finally {
            System.clearProperty(VertexMaterializer.MODEL_PROPERTY);
        }
        PublicId vertex = GitDocumentMaterializer.materialize(dir, dir.resolve("filed.adoc")).anchor();
        assertFalse(VertexReader.isVertexDocument(prose), "a document stored in the way before this one");
        for (PublicId file : List.of(prose, vertex)) {
            assertEquals(List.of("= Filed", ":cde-record: nih-cde:abc"), KeptHereDocuments.header(file));
        }
    }

    @Test
    void aNewDocumentHasItsTitleAloneAndAnIdentityOfItsOwn() {
        long before = System.currentTimeMillis();
        KeptHereDocuments.Made made = KeptHereDocuments.newDocument("  Case for the   teaching conference ", edit, false);
        PublicId anchor = made.anchor();
        assertEquals("Case for the teaching conference", made.title(), "on one line");
        assertEquals("Case for the teaching conference is saved only in this knowledge base, not in a separate file.", made.report());
        assertEquals(List.of("= Case for the teaching conference"), texts(anchor), "nothing in it yet but its title");
        assertTrue(SharedDocuments.keptHereOnly(anchor));
        assertFalse(DocumentEditor.committable(GitDocumentMaterializer.load(anchor, true).orElseThrow()),
                "an edit of it is kept with Save: it has no git to commit to, so its card's bar has no Commit, and nobody is told to commit");
        assertEquals(Residence.LOCAL, SharedDocuments.residence(anchor));
        assertFalse(SharedDocuments.readOnly(anchor), "edited here");
        assertTrue(DocumentFiles.rootOf(anchor).isEmpty(), "no file anywhere");
        assertEquals("case-for-the-teaching-conference.adoc", GitDocumentMaterializer.recordedPath(anchor).orElseThrow());
        assertEquals("Case for the teaching conference", KeptHereDocuments.title(anchor));
        assertEquals("Case for the teaching conference", DocumentScopes.name(anchor), "messages name it by its title, having no file");

        GitDocumentMaterializer.StoredLine title = GitDocumentMaterializer.load(anchor).orElseThrow().lines().getFirst();
        assertEquals(edit.getAuthorNidForChanges(), title.latest().authorNid(), "the person's");
        assertTrue(title.latest().time() >= before);
        long module = title.latest().moduleNid();
        assertEquals(Residence.LOCAL, ModuleResidence.resolve(module).residence(), "its own module, a kind of Local module");
        assertEquals(Residence.LOCAL, EntityBoundaries.residenceOf(module), "written under itself, so it goes with the document");
        assertEquals("Case for the teaching conference", PrimitiveData.text(module), "named by the title");
        UUID identity = PrimitiveData.publicId(module).asUuidArray()[0];
        assertEquals(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex:document:" + identity + ":document")), anchor,
                "its identity is its module's, with no folder or path in it");

        KeptHereDocuments.Made again = KeptHereDocuments.newDocument("Case for the teaching conference", edit, false);
        assertNotEquals(anchor, again.anchor(), "a second document of one title is a document of its own");
        assertTrue(GitDocumentMaterializer.load(again.anchor()).orElseThrow().lines().getFirst().nid() != title.nid(),
                "with lines of its own");
        List<PublicId> listed = KeptHereDocuments.list().stream().map(KeptHereDocuments.Kept::anchor).toList();
        assertTrue(listed.contains(anchor) && listed.contains(again.anchor()), "the tray lists both: " + listed);
        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.newDocument("  ", edit, false), "a title is asked for");

        // written as any document is: a first paragraph after the title, by Insert's action on the root, then Save
        long rootBlock = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        assertEquals(EntityService.get().nidForPublicId(anchor), rootBlock, "the root stands for the header");
        dev.ikm.komet.actions.KometActionResult inserted = new AddDocumentBlock().perform(
                AddDocumentBlock.input(rootBlock, Block.Kind.PARAGRAPH, "A first paragraph."), dev.ikm.tinkar.coordinate.Calculators.View.Default(), edit);
        assertTrue(inserted.completed(), String.valueOf(inserted));
        assertEquals("a paragraph of 1 line added; pending until you save the document with Save: it has no git history here, "
                + "so there is no commit to make.", inserted.message(),
                "the result, which the card shows as its status and the assistant is given, says Save: the card has no Commit for it");
        assertFalse(DocumentEditor.committable(anchor));
        assertEquals("saved or discarded", DocumentEditor.settledBy(anchor), "what a refusal says settles a pending edit of it");
        assertEquals("Saved edits stay pending in Komet until you save the document, with Save in the bar at the bottom.",
                DocumentEditor.savedEditsHint(GitDocumentMaterializer.load(anchor, true).orElseThrow()), "the hint beside a block editor's Save");
        assertEquals(DocumentFiles.Outcome.SAVED_HERE, DocumentFiles.saveHere(anchor).outcome());
        assertEquals(List.of("= Case for the teaching conference", "", "A first paragraph."), texts(anchor));
        List<StampEntity<?>> versions = DocumentEditor.versions(anchor);
        assertEquals(2, versions.size(), "made, then saved");

        SharedDocuments.delete(List.of(anchor, again.anchor()), "Ada");
        assertEquals(Residence.UBIQUITOUS, SharedDocuments.residence(anchor), "gone");
    }

    @Test
    void aDocumentStartedWithOneBlockIsSavedAndFoundByItsPublicId() {
        String listing = "[questionnaire-answers, id=complications-answers]\n----\nquestionnaire: \"Complications\" block=complications\n----\n";

        PublicId anchor = StructuredBlocks.newDocumentWith("Answers to Complications", listing, Calculators.View.Default(), edit, false);

        assertEquals(List.of("= Answers to Complications", "", "[questionnaire-answers, id=complications-answers]", "----",
                "questionnaire: \"Complications\" block=complications", "----"), texts(anchor));
        assertTrue(DocumentEditor.pending(anchor).isEmpty(), "saved: no edit is pending");
        assertTrue(SharedDocuments.keptHereOnly(anchor));
        // another document names it by its public id, and finds it by that
        UUID identity = StructuredBlocks.identityOf(anchor).orElseThrow();
        assertEquals(anchor, StructuredBlocks.documentOf(identity).orElseThrow().anchor());
        assertEquals("Answers to Complications", StructuredBlocks.titleOf(anchor));
        GitDocumentMaterializer.StoredDocument stored = StructuredBlocks.documentOf(identity).orElseThrow();
        assertEquals(1, stored.blocks().values().stream().filter(block -> block.kind() == Block.Kind.LISTING).count());

        // a second document of that title is told from the first by a number
        assertEquals("Answers to Complications 2", StructuredBlocks.titleNotInUse("Answers to Complications"));
        assertEquals("Answers to Something Else", StructuredBlocks.titleNotInUse(" Answers to Something Else "));
        StructuredBlocks.newDocumentWith("answers to complications 2", listing, Calculators.View.Default(), edit, false);
        assertEquals("Answers to Complications 3", StructuredBlocks.titleNotInUse("Answers to Complications"));

        assertThrows(KeptHereDocuments.Refused.class,
                () -> StructuredBlocks.newDocumentWith("Answers to Complications", listing, Calculators.View.Default(), edit, true),
                "a knowledge base kept only in memory keeps no document");
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> StructuredBlocks.newDocumentWith("Not one block", "one paragraph\n\nand another\n", Calculators.View.Default(), edit, false));
        assertTrue(refused.getMessage().startsWith("Not one block was made with its title alone: "), refused.getMessage());

        // a document in the Trash is not found by its public id
        SharedDocuments.delete(List.of(anchor), "Ada");
        assertEquals(java.util.Optional.empty(), StructuredBlocks.documentOf(identity));
    }

    @Test
    void aCopyKeepsEachLinesAuthorAndDateAndLeavesItsDocumentAsItIs() throws Exception {
        Path dir = repository("copied");
        Path file = dir.resolve("topics").resolve("note.adoc");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "= Note\n\nAda's line.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        Files.writeString(file, "= Note\n\nAda's line.\n\nGrace's line.\n");
        commit(dir, "Add a line", "Grace Hopper", "grace@example.test");
        PublicId source = GitDocumentMaterializer.materialize(dir, file).anchor();
        List<GitDocumentMaterializer.StoredLine> original = GitDocumentMaterializer.load(source).orElseThrow().lines();

        KeptHereDocuments.Made made = KeptHereDocuments.copy(source, edit, false);
        PublicId copy = made.anchor();
        assertNotEquals(source, copy);
        assertEquals("Note", made.title());
        assertTrue(SharedDocuments.keptHereOnly(copy));
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(source), "the document of the file stays as it is");
        assertEquals(original.stream().map(GitDocumentMaterializer.StoredLine::text).toList(), texts(copy));
        assertEquals("note.adoc", GitDocumentMaterializer.recordedPath(copy).orElseThrow(), "the file's name, where a move starts");
        List<GitDocumentMaterializer.StoredLine> copied = GitDocumentMaterializer.load(copy).orElseThrow().lines();
        List<Long> authors = new ArrayList<>();
        for (int i = 0; i < original.size(); i++) {
            assertNotEquals(original.get(i).nid(), copied.get(i).nid(), "new identities");
            assertEquals(original.get(i).latest().authorNid(), copied.get(i).latest().authorNid(), "the author of " + copied.get(i).text());
            assertEquals(original.get(i).latest().time(), copied.get(i).latest().time(), "the date of " + copied.get(i).text());
            assertEquals(Residence.LOCAL, EntityBoundaries.residenceOf(copied.get(i).nid()), copied.get(i).text());
            authors.add(copied.get(i).latest().authorNid());
        }
        assertEquals(2, authors.stream().distinct().count(), "Ada's and Grace's");
        assertTrue(DocumentEditor.versions(copy).size() >= 3, "each writer's lines, and the copy itself");

        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.copy(copy, edit, false), "kept here already");
        DocumentEditor.editBlock(source, paragraph(source, "Ada's line."), "An edit.\n", edit);
        KeptHereDocuments.Refused pending = assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.copy(source, edit, false));
        assertTrue(pending.getMessage().contains("pending"), pending.getMessage());
        DocumentEditor.cancel(source);

        SharedDocuments.delete(List.of(copy), "Ada");
    }

    @Test
    void bothAreRefusedInAKnowledgeBaseKeptOnlyInMemory() throws Exception {
        assertTrue(PrimitiveData.get().memoryOnly(), "the test's store is held in memory");
        assertEquals(KeptHereDocuments.MEMORY_ONLY, KeptHereDocuments.refusedHere().orElseThrow());
        KeptHereDocuments.Refused made = assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.newDocument("Lost", edit));
        assertEquals("This knowledge base is kept only in memory, so the document would be lost when Komet quits. Save it in a folder instead.",
                made.getMessage());
        Path dir = repository("refused");
        Files.writeString(dir.resolve("kept.adoc"), "= Kept\n\nA line.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        PublicId source = GitDocumentMaterializer.materialize(dir, dir.resolve("kept.adoc")).anchor();
        assertThrows(KeptHereDocuments.Refused.class, () -> KeptHereDocuments.copy(source, edit));
        assertTrue(KeptHereDocuments.list().stream().noneMatch(kept -> kept.title().equals("Lost") || kept.title().equals("Kept")),
                "nothing was written");
    }

    @Test
    void aDocumentMovedToTheTrashIsHiddenThenPutBackOrErased() {
        PublicId anchor = KeptHereDocuments.newDocument("Trashed case", edit, false).anchor();
        SharedDocuments.Done moved = DocumentTrash.move(List.of(anchor));
        assertEquals("Moved \u201cTrashed case\u201d to the Trash.", moved.report());
        assertTrue(DocumentTrash.contains(anchor));
        assertEquals(Residence.LOCAL, SharedDocuments.residence(anchor), "kept in the knowledge base until the Trash is emptied");
        assertTrue(KeptHereDocuments.list().stream().noneMatch(kept -> kept.anchor().equals(anchor)), "the tray leaves it out");
        assertFalse(StampedDocumentCard.chooserDocuments().containsValue(anchor), "so does the card's chooser");

        DocumentTrashProvider provider = new DocumentTrashProvider();
        KlTrashItem item = trashed(provider, "Trashed case");
        assertEquals(DocumentTrashProvider.KIND, item.kind());
        provider.putBack(List.of(item));
        assertFalse(DocumentTrash.contains(anchor));
        assertTrue(KeptHereDocuments.list().stream().anyMatch(kept -> kept.anchor().equals(anchor)), "Put Back lists it again");
        assertTrue(StampedDocumentCard.chooserDocuments().containsValue(anchor));

        // Delete document, the action a person performs and the assistant offers, moves it to the Trash too
        KometActionResult deleted = new DeleteDocument().perform(DeleteDocument.input(List.of(anchor)), Calculators.View.Default(), edit);
        assertTrue(deleted.completed(), String.valueOf(deleted));
        assertTrue(DocumentTrash.contains(anchor));
        KlTrash.Deleted erased = provider.delete(List.of(trashed(provider, "Trashed case")));
        assertEquals(1, erased.deleted(), erased.problems().toString());
        assertEquals(Residence.UBIQUITOUS, SharedDocuments.residence(anchor), "emptying the Trash erases it");
        assertFalse(DocumentTrash.contains(anchor));
        assertTrue(provider.items().stream().noneMatch(i -> i.name().equals("Trashed case")));
    }

    @Test
    void onlyDocumentsKeptHereWithNoEditPendingGoToTheTrash() throws Exception {
        Path dir = repository("not-trashed");
        Files.writeString(dir.resolve("filed.adoc"), "= Filed\n\nA line.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        PublicId filed = GitDocumentMaterializer.materialize(dir, dir.resolve("filed.adoc")).anchor();
        PublicId kept = KeptHereDocuments.newDocument("Kept with a file", edit, false).anchor();
        SharedDocuments.Refused mixed = assertThrows(SharedDocuments.Refused.class, () -> DocumentTrash.move(List.of(kept, filed)));
        assertTrue(mixed.getMessage().contains("Only those go to the Trash"), mixed.getMessage());
        assertFalse(DocumentTrash.contains(kept), "all or nothing");

        long rootBlock = GitDocumentMaterializer.load(kept, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(kept, rootBlock, Block.Kind.PARAGRAPH, "Not saved yet.", edit);
        SharedDocuments.Refused pending = assertThrows(SharedDocuments.Refused.class, () -> DocumentTrash.move(List.of(kept)));
        assertTrue(pending.getMessage().contains("pending"), pending.getMessage());
        assertTrue(DocumentEditor.cancel(kept));
        SharedDocuments.delete(List.of(kept), "Ada");
    }

    @Test
    void anEditedDocumentExportedAndImportedKeepsItsIdentityVersionsAndAuthors() {
        PublicId anchor = KeptHereDocuments.newDocument("Exported case", edit, false).anchor();
        long rootBlock = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(anchor, rootBlock, Block.Kind.PARAGRAPH, "Written before the export.", edit);
        assertEquals(DocumentFiles.Outcome.SAVED_HERE, DocumentFiles.saveHere(anchor).outcome());
        List<GitDocumentMaterializer.StoredLine> before = GitDocumentMaterializer.load(anchor).orElseThrow().lines();
        List<PublicId> lineIds = before.stream().map(line -> PrimitiveData.publicId(line.nid())).toList();
        int versions = DocumentEditor.versions(anchor).size();
        UUID identity = PrimitiveData.publicId(before.getFirst().latest().moduleNid()).asUuidArray()[0];

        Path file = root.resolve("exported-case.komet-export.zip");
        KometActionResult exported = new ExportToFile().perform(ExportToFile.input(anchor, file), Calculators.View.Default(), edit);
        assertTrue(exported.completed(), String.valueOf(exported));
        DocumentTrash.move(List.of(anchor));
        DocumentTrash.Emptied emptied = DocumentTrash.delete(List.of(anchor));
        assertEquals(1, emptied.deleted(), emptied.problems().toString());
        assertEquals(Residence.UBIQUITOUS, SharedDocuments.residence(anchor), "erased here, as in a colleague's knowledge base before the import");

        KometActionResult imported = new ImportFromFile().perform(ImportFromFile.input(file, false), Calculators.View.Default(), edit);
        assertTrue(imported.completed(), String.valueOf(imported));
        assertTrue(imported.message().contains("Exported case"), imported.message());
        assertTrue(SharedDocuments.keptHereOnly(anchor), "the same document, kept only here");
        List<GitDocumentMaterializer.StoredLine> after = GitDocumentMaterializer.load(anchor).orElseThrow().lines();
        assertEquals(before.stream().map(GitDocumentMaterializer.StoredLine::text).toList(), after.stream().map(GitDocumentMaterializer.StoredLine::text).toList());
        for (int i = 0; i < before.size(); i++) {
            assertEquals(lineIds.get(i), PrimitiveData.publicId(after.get(i).nid()), "the line's identity: its public id, the nid being the store's own");
            assertEquals(before.get(i).latest().authorNid(), after.get(i).latest().authorNid(), "the author of " + after.get(i).text());
            assertEquals(before.get(i).latest().time(), after.get(i).latest().time(), "the date of " + after.get(i).text());
        }
        assertEquals(versions, DocumentEditor.versions(anchor).size(), "each version");
        assertEquals(identity, PrimitiveData.publicId(after.getFirst().latest().moduleNid()).asUuidArray()[0], "its identity");
        assertEquals("Exported case", KeptHereDocuments.title(anchor));

        // read in again over a copy that was in the Trash: the copy read in is not in the Trash
        DocumentTrash.move(List.of(anchor));
        KometActionResult replaced = new ImportFromFile().perform(ImportFromFile.input(file, true), Calculators.View.Default(), edit);
        assertTrue(replaced.completed(), String.valueOf(replaced));
        assertFalse(DocumentTrash.contains(anchor));
        assertTrue(KeptHereDocuments.list().stream().anyMatch(kept -> kept.anchor().equals(anchor)));
        SharedDocuments.delete(List.of(anchor), "Ada");
    }

    @Test
    void aDocumentKeptHereIsAffirmedRefutedAndCommentedOnInTheKnowledgeBase() throws Exception {
        PublicId anchor = KeptHereDocuments.newDocument("Reviewed case", edit, false).anchor();
        long rootBlock = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(anchor, rootBlock, Block.Kind.PARAGRAPH, "A finding to review.", edit);
        assertEquals(DocumentFiles.Outcome.SAVED_HERE, DocumentFiles.saveHere(anchor).outcome());
        long line = lineNid(anchor, "A finding to review.");

        PublicId affirmation = SharedDocuments.annotate(anchor, design.knowledge.stamp.adoc.model.AnnotationKind.AFFIRMATION, List.of(line), "", edit);
        GitDocumentMaterializer.StoredLine affirmed = storedLine(anchor, "A finding to review.");
        assertEquals(1, affirmed.affirmers().size(), "an affirmation needs no words");
        assertEquals(edit.getAuthorNidForChanges(), affirmed.affirmers().getFirst().authorNid(), "the person's");
        assertEquals(Residence.LOCAL, EntityBoundaries.residenceOf(EntityService.get().nidForPublicId(affirmation)),
                "written under the document's own module, so it goes where the document goes");
        assertEquals(DocumentEditor.versions(anchor).getFirst().nid(), affirmed.inForce().getFirst().reviewedStamp(), "of the version last saved");

        assertThrows(SharedDocuments.Refused.class, () -> SharedDocuments.annotate(anchor,
                design.knowledge.stamp.adoc.model.AnnotationKind.REFUTATION, List.of(line), " ", edit), "a refutation says why");
        SharedDocuments.annotate(anchor, design.knowledge.stamp.adoc.model.AnnotationKind.REFUTATION, List.of(line), "The cough was shorter.", edit);
        SharedDocuments.annotate(anchor, design.knowledge.stamp.adoc.model.AnnotationKind.COMMENT, List.of(line), "Ask the clinician.", edit);
        GitDocumentMaterializer.StoredLine reviewed = storedLine(anchor, "A finding to review.");
        assertEquals(1, reviewed.refuters().size());
        assertTrue(reviewed.affirmers().isEmpty(), "a person's latest judgment stands, as for any document");
        assertEquals(2, reviewed.inForce().size(), "the refutation and the comment");

        // an edit not yet saved is not annotated
        DocumentEditor.editBlock(anchor, paragraphOf(anchor, "A finding to review."), "A finding, edited.\n", edit);
        long pendingLine = GitDocumentMaterializer.load(anchor, true).orElseThrow().lines().stream()
                .filter(l -> l.text().equals("A finding, edited.")).findFirst().orElseThrow().nid();
        SharedDocuments.Refused pending = assertThrows(SharedDocuments.Refused.class, () -> SharedDocuments.annotate(anchor,
                design.knowledge.stamp.adoc.model.AnnotationKind.AFFIRMATION, List.of(pendingLine), "", edit));
        assertTrue(pending.getMessage().contains("not yet saved"), pending.getMessage());
        assertTrue(DocumentEditor.cancel(anchor));

        // Retract… withdraws it: it stays in the history, withdrawn by the person
        GitDocumentMaterializer.StoredAnnotation toWithdraw = storedLine(anchor, "A finding to review.").inForce().stream()
                .filter(a -> a.kind() == design.knowledge.stamp.adoc.model.AnnotationKind.REFUTATION).findFirst().orElseThrow();
        assertEquals(1, SharedDocuments.retractHere(anchor, List.of(toWithdraw), edit));
        GitDocumentMaterializer.StoredLine after = storedLine(anchor, "A finding to review.");
        assertTrue(after.refuters().isEmpty(), "withdrawn");
        assertTrue(after.affirmers().isEmpty(), "the judgment it had replaced does not come back");
        GitDocumentMaterializer.StoredAnnotation withdrawn = after.annotations().stream()
                .filter(a -> a.kind() == design.knowledge.stamp.adoc.model.AnnotationKind.REFUTATION).findFirst().orElseThrow();
        assertTrue(withdrawn.retracted());
        assertEquals(edit.getAuthorNidForChanges(), withdrawn.retractedBy().authorNid());
        assertEquals(1, after.inForce().size(), "the comment stands");

        // a document saved in a file is annotated by commits in its repository
        Path dir = repository("annotated-in-git");
        Files.writeString(dir.resolve("filed.adoc"), "= Filed\n\nA line.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        PublicId filed = GitDocumentMaterializer.materialize(dir, dir.resolve("filed.adoc")).anchor();
        assertThrows(SharedDocuments.Refused.class, () -> SharedDocuments.annotate(filed,
                design.knowledge.stamp.adoc.model.AnnotationKind.AFFIRMATION, List.of(lineNid(filed, "A line.")), "", edit));
        SharedDocuments.delete(List.of(anchor), "Ada");
    }

    private static long lineNid(PublicId anchor, String text) {
        return storedLine(anchor, text).nid();
    }

    private static GitDocumentMaterializer.StoredLine storedLine(PublicId anchor, String text) {
        return GitDocumentMaterializer.load(anchor).orElseThrow().lines().stream().filter(l -> l.text().equals(text)).findFirst().orElseThrow();
    }

    private static long paragraphOf(PublicId anchor, String firstLine) {
        return paragraph(anchor, firstLine);
    }

    private static KlTrashItem trashed(DocumentTrashProvider provider, String name) {
        return provider.items().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
    }

    private static List<String> texts(PublicId anchor) {
        return GitDocumentMaterializer.load(anchor).orElseThrow().lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
    }

    private static long paragraph(PublicId anchor, String firstLine) {
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long line = document.lines().stream().filter(l -> l.text().equals(firstLine)).findFirst().orElseThrow().nid();
        return document.blocks().values().stream()
                .filter(b -> b.kind() == Block.Kind.PARAGRAPH && !b.members().isEmpty() && b.members().getFirst() == line)
                .findFirst().orElseThrow().nid();
    }

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "commit.gpgsign", "false");
        return dir;
    }

    private static void commit(Path dir, String message, String name, String email) throws Exception {
        git(dir, "add", "--all", ".");
        git(dir, "-c", "user.name=" + name, "-c", "user.email=" + email, "commit", "-q", "-m", message);
        Thread.sleep(1100);                                                    // git keeps seconds
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes()).strip();
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
    }
}
