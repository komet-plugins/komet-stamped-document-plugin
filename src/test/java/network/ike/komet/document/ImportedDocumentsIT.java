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
import dev.ikm.komet.layout.storage.KlFileImportProvider;
import dev.ikm.komet.layout.storage.KlStorage;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.terms.KernelConcept;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Importing IKE Documents from a file: the identity an imported document keeps, a second import as
 * a new version, and what is refused (stage 2 of {@code plan-2026-12-23-documents-as-an-artifact};
 * decisions 6, 7 and 9, settled by KEC on 2026-12-23). Each test has documents of its own, each with
 * an identity of its own, since the class has one knowledge base.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ImportedDocumentsIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path folder;

    private EditCoordinateRecord edit;
    private ViewCalculator view;

    /** The style of this test's kind of block. */
    private static final String STYLE = "import-trial";
    /** What an import asked this test's kind to write: each block's content, and the text the block had before. */
    private final List<String> asked = new CopyOnWriteArrayList<>();
    /** What this test's kind has written. */
    private final Set<String> has = ConcurrentHashMap.newKeySet();

    /** A kind an import writes for: it keeps what it is asked, writes a content once, and refuses one that says so. */
    private final StructuredBlockKind kind = new StructuredBlockKind() {
        @Override
        public String style() {
            return STYLE;
        }

        @Override
        public String name() {
            return "trial statement";
        }

        @Override
        public Node view(Source source, Context context) {
            return new Label(source.content());
        }

        @Override
        public Optional<Editor> editor(Source source, Context context) {
            return Optional.empty();
        }

        @Override
        public Optional<Stated> writeOnImport(Source source, long block, Optional<String> previous, ViewCalculator view, EditCoordinate edit) {
            asked.add(source.content() + " <- " + previous.orElse("(none)"));
            if (source.content().startsWith("refuse")) {
                return Optional.of(new Stated(false, false, "A trial statement that begins with refuse is not written."));
            }
            boolean wrote = has.add(source.content());
            return Optional.of(new Stated(true, wrote, wrote ? "written" : "here already"));
        }
    };

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });                             // the provider tells the cards and the trays on it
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
        view = Calculators.View.Default();
        StructuredBlocks.register(kind);
    }

    @AfterAll
    void teardownDatabase() {
        StructuredBlocks.unregister(STYLE);
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    // ── the identity ──────────────────────────────────────────────────────────

    @Test
    void anImportedDocumentKeepsTheIdentityItsFileNamesAndIsSavedOnlyHere() {
        UUID identity = UUID.randomUUID();
        List<String> text = document("Mock form for the identity", identity, "A paragraph of the form.", "", "Its second paragraph.");
        ImportedDocuments.Plan plan = ImportedDocuments.plan("mock-form.adoc", List.of(source("mock-form.adoc", text)));
        ImportedDocuments.Item item = plan.items().getFirst();
        assertEquals(ImportedDocuments.State.NEW, item.state());
        assertEquals(identity, item.identity());
        assertEquals("Mock form for the identity", item.title());
        assertTrue(ImportedDocuments.question(plan).isEmpty(), "nothing here would change, so nothing is asked");
        assertTrue(ImportedDocuments.refusal(plan).isEmpty());

        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        ImportedDocuments.Done done = imported.each().getFirst();
        assertEquals(ImportedDocuments.Did.IMPORTED, done.did());
        PublicId anchor = done.anchor();
        assertEquals(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex:document:" + identity + ":document")), anchor,
                "its anchor is made from the identity in its file, with no folder or path in it");
        assertEquals(text, texts(anchor), "its text as the file has it, the :document-id: line too, so an export of it can be imported again");
        assertTrue(SharedDocuments.keptHereOnly(anchor), "saved only in this knowledge base");
        assertEquals(Residence.LOCAL, SharedDocuments.residence(anchor), "a local document: Exchange does not carry it");
        assertEquals(identity, StructuredBlocks.identityOf(anchor).orElseThrow(), "what a set of answers names it by");
        assertEquals(anchor, StructuredBlocks.documentOf(identity).orElseThrow().anchor(), "and finds it by");
        assertEquals("mock-form.adoc", GitDocumentMaterializer.recordedPath(anchor).orElseThrow(), "the file name a later move to a file starts from");
        assertEquals("Mock form for the identity", KeptHereDocuments.title(anchor));
        GitDocumentMaterializer.StoredLine first = GitDocumentMaterializer.load(anchor).orElseThrow().lines().getFirst();
        assertEquals(edit.getAuthorNidForChanges(), first.latest().authorNid(), "written by the person who imported it");
        assertEquals(identity, PrimitiveData.publicId(first.latest().moduleNid()).asUuidArray()[0], "under its own module, whose id is the identity");
        assertTrue(KeptHereDocuments.list().stream().anyMatch(kept -> PublicId.equals(kept.anchor(), anchor)),
                "the Documents tray lists it under In this knowledge base");
        assertTrue(imported.complete());
        assertEquals("Imported from mock-form.adoc: 1 document. It is saved only in this knowledge base, and the Documents tray lists it"
                + " under In this knowledge base.", ImportedDocuments.report(imported));
        assertEquals("Imported 1 document.", ImportedDocuments.brief(imported), "the line a toast shows");
    }

    @Test
    void theSameTextImportedAgainWritesNothing() {
        UUID identity = UUID.randomUUID();
        List<String> text = document("Imported twice with one text", identity, "The only paragraph.");
        PublicId anchor = imported("twice.adoc", text);
        int versions = DocumentEditor.versions(anchor).size();

        ImportedDocuments.Plan again = ImportedDocuments.plan("twice.adoc", List.of(source("twice.adoc", text)));
        assertEquals(ImportedDocuments.State.SAME, again.items().getFirst().state());
        assertEquals(anchor, again.items().getFirst().anchor(), "the document the knowledge base has, not a second one");
        assertTrue(ImportedDocuments.question(again).isEmpty());
        ImportedDocuments.Imported second = ImportedDocuments.run(again, view, edit, false);
        assertEquals(ImportedDocuments.Did.ALREADY, second.each().getFirst().did());
        assertEquals(versions, DocumentEditor.versions(anchor).size(), "no version was written");
        assertEquals(1, KeptHereDocuments.list().stream().filter(kept -> kept.title().equals("Imported twice with one text")).count());
        assertEquals("Nothing was written: this knowledge base already has the document of twice.adoc with this text.",
                ImportedDocuments.report(second));
        assertEquals("Nothing was written: this knowledge base already has the document with this text.", ImportedDocuments.brief(second));
    }

    // ── a second import ───────────────────────────────────────────────────────

    @Test
    void aSecondImportWithOtherTextIsANewVersionAndTheEarlierTextStaysInItsHistory() throws Exception {
        UUID identity = UUID.randomUUID();
        List<String> first = document("Release notes of the examples", identity, "The first release has one form.", "",
                "[listing]", "----", "entry: one", "----");
        PublicId anchor = imported("release.adoc", first);
        int versions = DocumentEditor.versions(anchor).size();
        Thread.sleep(20);
        long between = System.currentTimeMillis();
        Thread.sleep(20);

        List<String> second = document("Release notes of the examples", identity, "The second release has two forms.", "",
                "[listing]", "----", "entry: one", "entry: two", "----", "", "A paragraph the first release did not have.");
        ImportedDocuments.Plan plan = ImportedDocuments.plan("examples.zip", List.of(source("release.adoc", second)));
        ImportedDocuments.Item item = plan.items().getFirst();
        assertEquals(ImportedDocuments.State.CHANGED, item.state());
        assertEquals(anchor, item.anchor());
        KlFileImportProvider.Question question = ImportedDocuments.question(plan).orElseThrow();
        assertEquals("This knowledge base already has “Release notes of the examples”, with other text. Save the file's text as a new"
                + " version of it?", question.header());
        assertEquals("The text it has now stays in its history.\nCancel imports nothing.", question.detail());
        assertEquals("Save New Version", question.yes());
        assertEquals(first, texts(anchor), "nothing is changed by reading the file or by asking");

        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        assertEquals(ImportedDocuments.Did.VERSIONED, imported.each().getFirst().did(), imported.each().getFirst().reason());
        assertEquals(anchor, imported.each().getFirst().anchor(), "the same document");
        assertEquals(second, texts(anchor), "with the file's text");
        assertTrue(DocumentEditor.pending(anchor).isEmpty(), "saved, not left as an edit to save");
        assertTrue(DocumentEditor.versions(anchor).size() > versions, "as a new version");
        assertEquals(first, GitDocumentMaterializer.load(anchor, false, between).orElseThrow().lines().stream()
                .map(GitDocumentMaterializer.StoredLine::text).toList(), "and the text it had is what it shows as of an earlier time");
        assertEquals(identity, StructuredBlocks.identityOf(anchor).orElseThrow(), "a set of answers to it is still a set of answers to it");
        assertEquals("Imported from examples.zip: 1 new version of a document this knowledge base had. It is saved only in this"
                + " knowledge base, and the Documents tray lists it under In this knowledge base.", ImportedDocuments.report(imported));
    }

    @Test
    void oneQuestionIsAskedForEveryDocumentThatWouldChange() {
        Map<String, UUID> identities = new LinkedHashMap<>();
        List<ImportedDocuments.Source> changed = new ArrayList<>();
        for (String name : List.of("Asked about together A", "Asked about together B", "Asked about together C")) {
            UUID identity = UUID.randomUUID();
            identities.put(name, identity);
            imported(name + ".adoc", document(name, identity, "As first released."));
            changed.add(source(name + ".adoc", document(name, identity, "As released later.")));
        }
        changed.add(source("new.adoc", document("New with the later release", UUID.randomUUID(), "It was not here.")));
        ImportedDocuments.Plan plan = ImportedDocuments.plan("examples.zip", changed);
        assertEquals(3, plan.changed().size());
        KlFileImportProvider.Question question = ImportedDocuments.question(plan).orElseThrow();
        assertEquals("This knowledge base already has 3 of these documents, with other text. Save the file's text as a new version of each?",
                question.header());
        assertEquals("""
                • Asked about together A
                • Asked about together B
                • Asked about together C

                The text each has now stays in its history.
                1 document that is new here is imported with them.
                Cancel imports nothing.""", question.detail());
        assertEquals("Save New Versions", question.yes());

        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        assertEquals(3, imported.count(ImportedDocuments.Did.VERSIONED));
        assertEquals(1, imported.count(ImportedDocuments.Did.IMPORTED));
        assertEquals("Imported from examples.zip: 1 document new here, 3 new versions of documents this knowledge base had. They are saved"
                + " only in this knowledge base, and the Documents tray lists them under In this knowledge base.", ImportedDocuments.report(imported));
        assertEquals("Imported 1 document and 3 new versions.", ImportedDocuments.brief(imported));
    }

    @Test
    void aNewTextWithAnotherSectionIsSavedAsANewVersion() {
        UUID identity = UUID.randomUUID();
        List<String> first = document("A document that gets a section", identity, "Its one paragraph.");
        PublicId anchor = imported("sectioned.adoc", first);
        int versions = DocumentEditor.versions(anchor).size();

        // a section begun is no edit of one block: the blocks are written as the file's text has them
        List<String> second = document("A document that gets a section", identity, "Its one paragraph.", "", "== A new section", "",
                "With a paragraph in it.");
        ImportedDocuments.Plan plan = ImportedDocuments.plan("sectioned.adoc", List.of(source("sectioned.adoc", second)));
        assertEquals(ImportedDocuments.State.CHANGED, plan.items().getFirst().state());
        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        ImportedDocuments.Done done = imported.each().getFirst();
        assertEquals(ImportedDocuments.Did.VERSIONED, done.did(), done.reason());
        assertEquals(second, texts(anchor), "with the file's text");
        GitDocumentMaterializer.StoredBlock section = GitDocumentMaterializer.load(anchor).orElseThrow().blocks().values().stream()
                .filter(block -> block.kind() == Block.Kind.SECTION && block.title().equals("A new section")).findFirst().orElseThrow();
        assertFalse(section.members().isEmpty(), "and the section contains its paragraph");
        assertTrue(DocumentEditor.pending(anchor).isEmpty(), "saved, not left as an edit to save");
        assertTrue(DocumentEditor.versions(anchor).size() > versions, "as a new version");
        assertTrue(imported.complete());
    }

    @Test
    void aDocumentThatGetsAnEditHereBeforeTheImportRunsIsLeftAsItWas() {
        UUID identity = UUID.randomUUID();
        List<String> first = document("A document edited here as its import runs", identity, "Its one paragraph.");
        PublicId anchor = imported("meanwhile.adoc", first);
        List<String> second = document("A document edited here as its import runs", identity, "Its one paragraph, as released later.");
        ImportedDocuments.Plan plan = ImportedDocuments.plan("meanwhile.adoc", List.of(source("meanwhile.adoc", second)));
        assertEquals(ImportedDocuments.State.CHANGED, plan.items().getFirst().state());

        // the question is still open when the person begins an edit on the document's card
        long root = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        assertTrue(new AddDocumentBlock().perform(AddDocumentBlock.input(root, Block.Kind.PARAGRAPH, "A paragraph written here."), view, edit)
                .completed());
        int versions = DocumentEditor.versions(anchor).size();

        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        ImportedDocuments.Done done = imported.each().getFirst();
        assertEquals(ImportedDocuments.Did.NOT, done.did());
        assertEquals("“A document edited here as its import runs” (meanwhile.adoc) was not changed: the document has an edit here that is"
                + " neither saved nor discarded. Save or discard it on its card, and import again.", done.reason());
        assertEquals(first, texts(anchor), "what is saved of it is as it was");
        assertTrue(DocumentEditor.pending(anchor).isPresent(), "and the edit begun here is still the person's to save or discard");
        assertEquals(versions, DocumentEditor.versions(anchor).size());
        assertFalse(imported.complete(), "so the import is reported as a warning");
        assertTrue(ImportedDocuments.report(imported).startsWith("Nothing was imported from meanwhile.adoc. For 1 document nothing was done. “A document edited here as its import runs” (meanwhile.adoc) was not changed: "),
                ImportedDocuments.report(imported));
        assertEquals("Nothing was imported from meanwhile.adoc. Warnings and Errors has what was not done.", ImportedDocuments.brief(imported),
                "the short line says where the reason is");
        DocumentEditor.cancel(anchor);
    }

    // ── what the blocks state ─────────────────────────────────────────────────

    @Test
    void whatABlockStatesIsWrittenOnImportAndALaterTextOfItWithTheTextItHad() {
        UUID identity = UUID.randomUUID();
        List<String> first = document("States a thing in a block", identity, "Before the block.", "",
                "[" + STYLE + "]", "----", "thing: one", "----", "", "After the block.");
        ImportedDocuments.Imported imported = ImportedDocuments.run(
                ImportedDocuments.plan("stated.adoc", List.of(source("stated.adoc", first))), view, edit, false);
        assertEquals(List.of("thing: one <- (none)"), askedAbout("thing: "), "asked once, of a block the document did not have");
        assertEquals(List.of(new ImportedDocuments.BlockStated("trial statement", new StructuredBlockKind.Stated(true, true, "written"))),
                imported.each().getFirst().stated());
        assertTrue(imported.complete());
        assertEquals("Imported from stated.adoc: 1 document. It is saved only in this knowledge base, and the Documents tray lists it under"
                + " In this knowledge base. 1 trial statement was written, unpublished; Unpublished changes lists it.",
                ImportedDocuments.report(imported));
        PublicId anchor = imported.each().getFirst().anchor();

        // the same text again: the kind is asked, so that a statement that is missing would be written, and it has it
        asked.clear();
        ImportedDocuments.Imported again = ImportedDocuments.run(
                ImportedDocuments.plan("stated.adoc", List.of(source("stated.adoc", first))), view, edit, false);
        assertEquals(ImportedDocuments.Did.ALREADY, again.each().getFirst().did());
        assertEquals(List.of("thing: one <- (none)"), askedAbout("thing: "));
        assertTrue(again.complete());
        assertEquals("Nothing was written: this knowledge base already has the document of stated.adoc with this text.",
                ImportedDocuments.report(again), "nothing is said of a statement the knowledge base had");

        // a later text of the block: the kind gets the text the block had, as a save of the block in Komet gives it
        asked.clear();
        List<String> second = document("States a thing in a block", identity, "Before the block.", "",
                "[" + STYLE + "]", "----", "thing: two", "----", "", "After the block.");
        ImportedDocuments.Imported later = ImportedDocuments.run(
                ImportedDocuments.plan("stated.adoc", List.of(source("stated.adoc", second))), view, edit, false);
        assertEquals(ImportedDocuments.Did.VERSIONED, later.each().getFirst().did(), later.each().getFirst().reason());
        assertEquals(List.of("thing: two <- [" + STYLE + "]\n----\nthing: one\n----"), askedAbout("thing: "));
        assertEquals(second, texts(anchor));
        assertEquals("Imported from stated.adoc: 1 new version of a document this knowledge base had. It is saved only in this knowledge"
                + " base, and the Documents tray lists it under In this knowledge base. 1 trial statement was written, unpublished;"
                + " Unpublished changes lists it.", ImportedDocuments.report(later));
    }

    @Test
    void aDocumentWhoseBlockIsNotWrittenIsStillImportedAndTheReportSaysWhichWasNot() {
        UUID identity = UUID.randomUUID();
        List<String> text = document("States two things, one refused", identity,
                "[" + STYLE + "]", "----", "refuse: this one", "----", "",
                "[" + STYLE + "]", "----", "kept: that one", "----", "",
                "[listing]", "----", "a listing of no kind an import writes for", "----");
        ImportedDocuments.Imported imported = ImportedDocuments.run(
                ImportedDocuments.plan("two.adoc", List.of(source("two.adoc", text))), view, edit, false);
        assertEquals(ImportedDocuments.Did.IMPORTED, imported.each().getFirst().did());
        assertEquals(text, texts(imported.each().getFirst().anchor()));
        assertEquals(2, imported.stated().size(), "the two blocks of the kind, in document order, and not the plain listing");
        assertFalse(imported.complete(), "so the import is reported as a warning");
        assertEquals("Imported from two.adoc: 1 document. It is saved only in this knowledge base, and the Documents tray lists it under"
                + " In this knowledge base. 1 trial statement was written, unpublished; Unpublished changes lists it. 1 trial statement was"
                + " not written. A trial statement that begins with refuse is not written.", ImportedDocuments.report(imported));
        assertEquals("Imported 1 document. 1 trial statement was written, unpublished. Warnings and Errors has what was not done.",
                ImportedDocuments.brief(imported));
    }

    // ── what is refused ───────────────────────────────────────────────────────

    @Test
    void aFileThatNamesNoIdentityIsRefusedWithTheWayToACopy() {
        List<String> text = List.of("= A file with no identity", ":description: It was never given one.", "", "Its paragraph.");
        ImportedDocuments.Plan plan = ImportedDocuments.plan("no-id.adoc", List.of(source("no-id.adoc", text)));
        ImportedDocuments.Item item = plan.items().getFirst();
        assertEquals(ImportedDocuments.State.REFUSED, item.state());
        assertNull(item.identity());
        assertEquals("Nothing was imported from no-id.adoc. “A file with no identity” (no-id.adoc) has no :document-id: line in its header,"
                + " so Komet cannot tell which document it is. For a copy of your own, open the file and choose More › Copy into This"
                + " Knowledge Base.", ImportedDocuments.refusal(plan).orElseThrow());
        assertEquals("Nothing was imported from no-id.adoc: it has no document ID. Warnings and Errors has more.",
                ImportedDocuments.refusalBrief(plan).orElseThrow(), "the line a toast shows");

        List<String> notAUuid = List.of("= A file whose identity is a word", ":document-id: not-a-uuid", "", "Its paragraph.");
        ImportedDocuments.Plan worded = ImportedDocuments.plan("worded.adoc", List.of(source("worded.adoc", notAUuid)));
        assertTrue(worded.items().getFirst().reason().contains("has a :document-id: line that names no UUID"), worded.items().getFirst().reason());

        // an identity below the header is prose, not the document's identity
        List<String> below = List.of("= A file with the line in its text", "", ":document-id: " + UUID.randomUUID());
        assertEquals(ImportedDocuments.State.REFUSED, ImportedDocuments.plan("below.adoc", List.of(source("below.adoc", below))).items().getFirst().state());
    }

    @Test
    void twoFilesWithOneIdentityAreBothRefusedAndTheOthersAreImported() {
        UUID shared = UUID.randomUUID();
        UUID own = UUID.randomUUID();
        ImportedDocuments.Plan plan = ImportedDocuments.plan("library.zip", List.of(
                new ImportedDocuments.Source("a.adoc", "network.ike.examples/one/a.adoc", document("Copied file A", shared, "One.")),
                new ImportedDocuments.Source("b.adoc", "network.ike.examples/two/b.adoc", document("Copied file B", shared, "Two.")),
                new ImportedDocuments.Source("c.adoc", "network.ike.examples/two/c.adoc", document("A file of its own", own, "Three."))));
        assertEquals(List.of(ImportedDocuments.State.REFUSED, ImportedDocuments.State.REFUSED, ImportedDocuments.State.NEW),
                plan.items().stream().map(ImportedDocuments.Item::state).toList());
        assertEquals("“Copied file A” (network.ike.examples/one/a.adoc) and network.ike.examples/two/b.adoc name one document ID, " + shared
                + ", so Komet cannot tell which is the document.", plan.items().getFirst().reason());
        assertTrue(ImportedDocuments.refusal(plan).isEmpty(), "the third can be imported");

        ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit, false);
        assertEquals(1, imported.count(ImportedDocuments.Did.IMPORTED));
        assertEquals(2, imported.count(ImportedDocuments.Did.NOT));
        assertTrue(DocumentIdentity.found(shared).isEmpty(), "neither was written");
        assertTrue(DocumentIdentity.found(own).isPresent());
        assertFalse(imported.complete());
        assertTrue(ImportedDocuments.report(imported).startsWith("Imported from library.zip: 1 document. It is saved only in this knowledge"
                + " base, and the Documents tray lists it under In this knowledge base. For 2 documents nothing was done. “Copied file A”"),
                ImportedDocuments.report(imported));
        assertEquals("Imported 1 document. Warnings and Errors has what was not done.", ImportedDocuments.brief(imported));
    }

    @Test
    void aDocumentWithAnEditPendingOrInTheTrashIsNotImportedOver() {
        UUID edited = UUID.randomUUID();
        PublicId anchor = imported("edited.adoc", document("Edited here since its import", edited, "As imported."));
        long root = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        assertTrue(new AddDocumentBlock().perform(AddDocumentBlock.input(root, Block.Kind.PARAGRAPH, "A paragraph written here."), view, edit)
                .completed());
        assertTrue(DocumentEditor.pending(anchor).isPresent());
        ImportedDocuments.Item pending = ImportedDocuments.plan("edited.adoc",
                List.of(source("edited.adoc", document("Edited here since its import", edited, "As released later.")))).items().getFirst();
        assertEquals(ImportedDocuments.State.REFUSED, pending.state());
        assertEquals("“Edited here since its import” (edited.adoc) is not imported: the document has an edit here that is neither saved nor"
                + " discarded. Save or discard it on its card, and import again.", pending.reason());
        DocumentEditor.cancel(anchor);

        UUID trashed = UUID.randomUUID();
        PublicId inTrash = imported("trashed.adoc", document("Moved to the Trash since its import", trashed, "As imported."));
        DocumentTrash.move(List.of(inTrash));
        ImportedDocuments.Item item = ImportedDocuments.plan("trashed.adoc",
                List.of(source("trashed.adoc", document("Moved to the Trash since its import", trashed, "As released later.")))).items().getFirst();
        assertEquals(ImportedDocuments.State.REFUSED, item.state());
        assertEquals("“Moved to the Trash since its import” (trashed.adoc) is not imported: Moved to the Trash since its import is in the"
                + " Trash of this knowledge base. Put it back from the Trash, or empty the Trash, and import again.", item.reason());
        DocumentTrash.putBack(inTrash);
    }

    @Test
    void aDocumentDeletedFromHereIsNewWhenItIsImportedAgain() {
        UUID identity = UUID.randomUUID();
        List<String> text = document("Deleted and imported again", identity, "Its paragraph.");
        PublicId anchor = imported("again.adoc", text);
        DocumentTrash.move(List.of(anchor));
        DocumentTrash.Emptied emptied = DocumentTrash.delete(List.of(anchor));
        assertEquals(1, emptied.deleted(), emptied.problems().toString());

        ImportedDocuments.Plan plan = ImportedDocuments.plan("again.adoc", List.of(source("again.adoc", text)));
        assertEquals(ImportedDocuments.State.NEW, plan.items().getFirst().state(), plan.items().getFirst().reason());
        ImportedDocuments.Done done = ImportedDocuments.run(plan, view, edit, false).each().getFirst();
        assertEquals(ImportedDocuments.Did.IMPORTED, done.did(), done.reason());
        assertEquals(anchor, done.anchor(), "the same document, by its identity");
        assertEquals(text, texts(anchor));
        assertTrue(SharedDocuments.keptHereOnly(anchor));
        assertEquals(identity, StructuredBlocks.identityOf(anchor).orElseThrow());
    }

    @Test
    void anIdentityThatIsSomethingElseHereIsRefused() {
        UUID concept = KernelConcept.USER.publicId().asUuidArray()[0];
        ImportedDocuments.Item item = ImportedDocuments.plan("borrowed.adoc",
                List.of(source("borrowed.adoc", document("A file with a concept's id", concept, "A paragraph.")))).items().getFirst();
        assertEquals(ImportedDocuments.State.REFUSED, item.state());
        assertEquals("“A file with a concept's id” (borrowed.adoc) names the document ID " + concept
                + ", which is the id of something else in this knowledge base and not of a document.", item.reason());
    }

    @Test
    void nothingIsImportedIntoAKnowledgeBaseKeptOnlyInMemory() {
        UUID identity = UUID.randomUUID();
        ImportedDocuments.Plan plan = ImportedDocuments.plan("memory.adoc",
                List.of(source("memory.adoc", document("Not kept in a knowledge base in memory", identity, "A paragraph."))));
        KeptHereDocuments.Refused refused = assertThrows(KeptHereDocuments.Refused.class, () -> ImportedDocuments.run(plan, view, edit));
        assertEquals(ImportedDocuments.MEMORY_ONLY, refused.getMessage());
        assertTrue(DocumentIdentity.found(identity).isEmpty(), "nothing was written");
    }

    // ── the files ─────────────────────────────────────────────────────────────

    @Test
    void oneDocumentFileAndALibrarysZipAreReadAndAnyOtherZipIsNot() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Path one = folder.resolve("One Document.ADOC");
        Files.write(one, ("\uFEFF" + String.join("\r\n", document("A file from another computer", first, "Its paragraph.")) + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
        assertTrue(ImportedDocuments.reads(one));
        List<ImportedDocuments.Source> single = ImportedDocuments.sources(one);
        assertEquals(1, single.size());
        assertEquals(document("A file from another computer", first, "Its paragraph."), single.getFirst().lines(),
                "its lines, whatever ends them, without the byte order mark");
        assertEquals("One Document.ADOC", single.getFirst().name());

        Path library = folder.resolve("example-documents-1-adoc.zip");
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("network.ike.examples/tour/z-last.adoc", String.join("\n", document("Last by its path", second, "Its paragraph.")) + "\n");
        entries.put("META-INF/ike/network.ike.examples/example-documents/manifest.yaml", "coordinates: network.ike.examples:example-documents\n");
        entries.put("META-INF/ike/network.ike.examples/example-documents/notes.adoc", "= Not a document of the library\n");
        entries.put("network.ike.examples/cde/a-first.adoc", String.join("\n", document("First by its path", first, "Its paragraph.")) + "\n");
        entries.put("network.ike.examples/cde/picture.png", "not text");
        zip(library, entries);
        assertTrue(ImportedDocuments.reads(library));
        List<ImportedDocuments.Source> read = ImportedDocuments.sources(library);
        assertEquals(List.of("network.ike.examples/cde/a-first.adoc", "network.ike.examples/tour/z-last.adoc"),
                read.stream().map(ImportedDocuments.Source::where).toList(), "its documents by path, and nothing under META-INF");
        assertEquals(List.of("a-first.adoc", "z-last.adoc"), read.stream().map(ImportedDocuments.Source::name).toList());
        assertEquals("First by its path", read.getFirst().title());

        Path dataSet = folder.resolve("a-data-set.zip");
        zip(dataSet, Map.of("readme.adoc", "= A note inside a data set\n", "data.pb", "not a library"));
        assertFalse(ImportedDocuments.reads(dataSet), "a zip that is not a library of documents is a data set, as before");
        Path text = folder.resolve("notes.txt");
        Files.writeString(text, "= Not a document");
        assertFalse(ImportedDocuments.reads(text));
        assertFalse(ImportedDocuments.reads(folder.resolve("gone.adoc")), "a file that is not there");

        Path empty = folder.resolve("empty-library.zip");
        zip(empty, Map.of("META-INF/ike/g/a/manifest.yaml", "coordinates: g:a\n"));
        assertEquals("Nothing was imported: empty-library.zip has no IKE Document in it.",
                ImportedDocuments.refusal(ImportedDocuments.plan("empty-library.zip", ImportedDocuments.sources(empty))).orElseThrow());
    }

    @Test
    void theImportDialogFindsTheProviderForADocumentAndForALibrary() throws Exception {
        Path one = folder.resolve("found-by-the-dialog.adoc");
        UUID identity = UUID.randomUUID();
        Files.write(one, document("Found by the dialog", identity, "Its paragraph."));
        KlFileImportProvider provider = KlStorage.fileImporter(one).orElseThrow();
        assertEquals(DocumentFileImport.class, provider.getClass());
        assertEquals("IKE Documents", provider.kindName());
        assertEquals(List.of(".adoc"), provider.extensions());
        KlFileImportProvider.Reading reading = provider.read(one);
        assertTrue(reading.question().isEmpty());
        // this test's knowledge base is kept only in memory, and the dialog's import says so before anything is written
        assertEquals(ImportedDocuments.MEMORY_ONLY, reading.refusal().orElseThrow().report());
        assertEquals("Nothing was imported: this knowledge base is kept only in memory.", reading.refusal().orElseThrow().brief());
        assertFalse(reading.refusal().orElseThrow().done());
        assertTrue(DocumentIdentity.found(identity).isEmpty());

        Path dataSet = folder.resolve("still-a-data-set.zip");
        zip(dataSet, Map.of("data.pb", "not a library"));
        assertTrue(KlStorage.fileImporter(dataSet).isEmpty(), "a data set is loaded as before");
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    /** A document's lines: its title, its identity in the header, then its body. */
    private static List<String> document(String title, UUID identity, String... body) {
        List<String> lines = new ArrayList<>(List.of("= " + title, ":document-id: " + identity, ""));
        lines.addAll(List.of(body));
        return lines;
    }

    /** What the import asked this test's kind about blocks whose content begins so. */
    private List<String> askedAbout(String start) {
        return asked.stream().filter(line -> line.startsWith(start)).toList();
    }

    private static ImportedDocuments.Source source(String name, List<String> lines) {
        return new ImportedDocuments.Source(name, name, lines);
    }

    /** Imports one new document and returns its anchor. */
    private PublicId imported(String name, List<String> lines) {
        ImportedDocuments.Plan plan = ImportedDocuments.plan(name, List.of(source(name, lines)));
        assertEquals(ImportedDocuments.State.NEW, plan.items().getFirst().state(), plan.items().getFirst().reason());
        ImportedDocuments.Done done = ImportedDocuments.run(plan, view, edit, false).each().getFirst();
        assertEquals(ImportedDocuments.Did.IMPORTED, done.did(), done.reason());
        assertNotEquals(null, done.anchor());
        return done.anchor();
    }

    private static List<String> texts(PublicId anchor) {
        return GitDocumentMaterializer.load(anchor).orElseThrow().lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
    }

    private static void zip(Path file, Map<String, String> entries) throws Exception {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }
}
