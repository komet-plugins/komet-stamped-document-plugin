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
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import network.ike.komet.document.DocumentAssembly.Include;
import network.ike.komet.document.DocumentAssembly.Member;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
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
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A document included by its identity, wherever it is kept (decision 9 of
 * {@code plan-2026-11-28-documents-kept-only-here}, with KEC's rulings of 2026-11-29): documents
 * saved only in this knowledge base include each other and files, and a file includes them, by
 * {@code include::k:uuid=<id>[…]}. The scratch repositories run no hooks, and the names in them are
 * invented.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IncludeByIdentityIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path root;

    private EditCoordinateRecord edit;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });                             // the Trash tells its listeners on it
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

    @Test
    void documentsSavedHereIncludeEachOtherAndAFileByTheirIdentities() throws Exception {
        PublicId talk = KeptHereDocuments.newDocument("Talk for the teaching conference", edit, false).anchor();
        PublicId teachingCase = KeptHereDocuments.newDocument("Case for the teaching conference", edit, false).anchor();
        long caseRoot = GitDocumentMaterializer.load(teachingCase, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(teachingCase, caseRoot, Block.Kind.PARAGRAPH, "The case, as it was presented.", edit);
        DocumentFiles.saveHere(teachingCase);

        UUID notesId = UUID.randomUUID();
        Path dir = repository("notes");
        Files.writeString(dir.resolve("notes.adoc"), "= Speaker notes\n:document-id: " + notesId + "\n\nSlow down here.\n");
        commit(dir, "Write the notes");
        PublicId notes = GitDocumentMaterializer.materialize(dir, dir.resolve("notes.adoc")).anchor();

        // Insert › Include Document… writes the line as a block of its own, after the title
        UUID caseId = MoveToFile.identity(teachingCase);
        long talkRoot = GitDocumentMaterializer.load(talk, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(talk, talkRoot, Block.Kind.OPAQUE, IncludeResolver.includeLine(caseId, "Case for the teaching conference"), edit);
        long caseLine = blockOf(talk, IncludeResolver.includeLine(caseId, "Case for the teaching conference"));
        DocumentEditor.addBlock(talk, caseLine, Block.Kind.OPAQUE, IncludeResolver.includeLine(notesId, "Speaker notes"), edit);
        // after the title of a document that holds blocks, a new block is the first under the title
        DocumentEditor.addBlock(talk, talkRoot, Block.Kind.PARAGRAPH, "Opening words.", edit);
        assertEquals(List.of("= Talk for the teaching conference", "", "Opening words.", "",
                IncludeResolver.includeLine(caseId, "Case for the teaching conference"), "", IncludeResolver.includeLine(notesId, "Speaker notes")),
                lines(talk));
        DocumentFiles.saveHere(talk);

        DocumentAssembly assembly = assembly(talk, "");
        List<Member> children = assembly.children();
        assertEquals(2, children.size(), "both are shown in place: " + assembly.includes());
        assertTrue(children.get(0).savedHereOnly());
        assertEquals("Case for the teaching conference", children.get(0).label());
        assertEquals(teachingCase, children.get(0).document().anchor());
        assertEquals("notes.adoc", children.get(1).path(), "a file keeps its path");
        assertEquals(notes, children.get(1).document().anchor());
        List<String> shown = assembly.lines().stream().map(StoredLine::text).toList();
        assertTrue(shown.containsAll(List.of("The case, as it was presented.", "Slow down here.")), shown.toString());
        assertFalse(DocumentIdentity.includable(talk).stream().anyMatch(i -> i.anchor().equals(talk)), "a document is not offered to itself");
        assertTrue(DocumentIdentity.includable(talk).stream().anyMatch(i -> i.anchor().equals(teachingCase) && i.where().equals(DocumentIdentity.KEPT_WHERE)));
        assertTrue(DocumentIdentity.includable(talk).stream().anyMatch(i -> i.anchor().equals(notes) && i.where().equals("notes.adoc")));

        // in the Trash, it is not shown, and the line says where it is
        DocumentTrash.moveToTrash(teachingCase);
        Include gone = assembly(talk, "").includes().getFirst();
        assertFalse(gone.resolved());
        assertEquals("Case for the teaching conference is in the Trash", gone.note());
        assertTrue(DocumentIdentity.includable(talk).stream().noneMatch(i -> i.anchor().equals(teachingCase)), "nor offered");
        DocumentTrash.putBack(teachingCase);
        assertTrue(assembly(talk, "").includes().getFirst().resolved(), "put back, it is shown again");

        SharedDocuments.delete(List.of(talk, teachingCase), "Ada");
        DocumentScopes.dropForRebuild(notes);
    }

    @Test
    void aFileIncludesADocumentSavedHereAndAFileOfItsRepositoryByTheirIdentities() throws Exception {
        PublicId brief = KeptHereDocuments.newDocument("Brief kept here", edit, false).anchor();
        long briefRoot = GitDocumentMaterializer.load(brief, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(brief, briefRoot, Block.Kind.PARAGRAPH, "Written only in Komet.", edit);
        DocumentFiles.saveHere(brief);
        UUID briefId = MoveToFile.identity(brief);

        UUID partId = UUID.randomUUID();
        Path dir = repository("guide");
        Files.createDirectories(dir.resolve("parts"));
        Files.writeString(dir.resolve("parts/part.adoc"), "= Part\n:document-id: " + partId + "\n\nA part found by its identity.\n");
        Files.writeString(dir.resolve("guide.adoc"), "= Guide\n\n" + IncludeResolver.includeLine(briefId, "Brief kept here") + "\n\n"
                + IncludeResolver.includeLine(partId, "Part") + "\n\nThe end.\n");
        commit(dir, "Write the guide");

        // materializing the guide takes the file it names by identity along; the document saved here needs no writing
        GitDocumentMaterializer.AssemblyResult result = GitDocumentMaterializer.materializeAssembly(dir, dir.resolve("guide.adoc"));
        assertEquals(2, result.documents().size(), "the guide and its part: " + result.documents());
        assertTrue(result.unresolved().isEmpty(), "an identity the files do not name is the knowledge base's: " + result.unresolved());
        PublicId guide = GitDocumentMaterializer.documentAnchor(dir, "guide.adoc");
        PublicId part = DocumentIdentity.rootOf(VertexMaterializer.keptHereKey(partId));

        DocumentAssembly assembly = assembly(guide, "guide.adoc");
        assertEquals(List.of(IncludeResolver.BY_IDENTITY + briefId, "parts/part.adoc"), assembly.children().stream().map(Member::path).toList());
        assertTrue(assembly.lines().stream().map(StoredLine::text).toList().containsAll(List.of("Written only in Komet.", "A part found by its identity.")));

        // the guide cannot be shared: what it includes saved only here would not go with it
        DocumentFiles.remember(guide, dir, "guide.adoc", Files.readAllLines(dir.resolve("guide.adoc")));
        assertEquals(List.of(brief, part), SharedDocuments.includedBy(guide).stream().sorted((a, b) -> a.equals(brief) ? -1 : 1).toList());
        SharedDocuments.Refused refused = assertThrows(SharedDocuments.Refused.class,
                () -> SharedDocuments.share(List.of(guide), edit, Files.createDirectories(root.resolve("shared"))));
        assertTrue(refused.getMessage().contains("Brief kept here, which is saved only in this knowledge base"), refused.getMessage());

        SharedDocuments.delete(List.of(brief), "Ada");
        DocumentScopes.dropForRebuild(guide);
        DocumentScopes.dropForRebuild(part);
    }

    @Test
    void aFileOfTheLibraryTheStoreHasNotReadIsReadInWhenADocumentIncludesIt() throws Exception {
        Path library = Files.createDirectories(root.resolve("library"));
        String before = System.getProperty(DocumentLibrary.LOCATION_PROPERTY);
        System.setProperty(DocumentLibrary.LOCATION_PROPERTY, library.toString());
        try {
            UUID handoutId = UUID.randomUUID();
            Path dir = Files.createDirectories(library.resolve("handouts"));
            git(dir, "init", "-q", "-b", "main");
            git(dir, "config", "commit.gpgsign", "false");
            git(dir, "config", "core.hooksPath", "/dev/null");
            git(dir, "config", "user.name", "Rita Reviewer");
            git(dir, "config", "user.email", "rita@example.test");
            Files.writeString(dir.resolve("handout.adoc"), "= Handout\n:document-id: " + handoutId + "\n\nTake one.\n");
            commit(dir, "Write the handout");
            UUID loose = UUID.randomUUID();
            Path folder = Files.createDirectories(library.resolve("loose"));
            Files.writeString(folder.resolve("sheet.adoc"), "= Sign-up sheet\n:document-id: " + loose + "\n\nName, date.\n");

            PublicId talk = KeptHereDocuments.newDocument("Talk with handouts", edit, false).anchor();
            assertTrue(DocumentIdentity.found(handoutId).isEmpty(), "the store has not read the file");
            List<DocumentIdentity.Includable> offered = DocumentIdentity.includable(talk);
            assertTrue(offered.stream().anyMatch(i -> i.identity().equals(handoutId) && i.anchor() == null && i.title().equals("Handout")
                    && i.where().equals("handouts/handout.adoc")), "the chooser offers it from the library: " + offered);
            assertTrue(offered.stream().anyMatch(i -> i.identity().equals(loose) && i.where().equals("loose/sheet.adoc")));

            DocumentIdentity.Found handout = DocumentIdentity.readIn(handoutId, edit.getAuthorNidForChanges()).orElseThrow();
            assertEquals("handout.adoc", handout.path(), "read from its history, at its path in its repository");
            assertEquals(List.of("= Handout", ":document-id: " + handoutId, "", "Take one."),
                    GitDocumentMaterializer.load(handout.anchor()).orElseThrow().lines().stream().map(StoredLine::text).toList());
            DocumentIdentity.Found sheet = DocumentIdentity.readIn(loose, edit.getAuthorNidForChanges()).orElseThrow();
            assertEquals(DocumentIdentity.rootOf(VertexMaterializer.keptHereKey(loose)), sheet.anchor(), "a file without git, as one version");
            assertTrue(DocumentIdentity.readIn(UUID.randomUUID(), edit.getAuthorNidForChanges()).isEmpty(), "an identity nothing names");

            SharedDocuments.delete(List.of(talk), "Ada");
            DocumentScopes.dropForRebuild(handout.anchor());
            DocumentScopes.dropForRebuild(sheet.anchor());
        } finally {
            if (before == null) {
                System.clearProperty(DocumentLibrary.LOCATION_PROPERTY);
            } else {
                System.setProperty(DocumentLibrary.LOCATION_PROPERTY, before);
            }
        }
    }

    /** The assembly of a stored document as the card reads it: includes by path through the store's recorded paths, by identity through the store. */
    private static DocumentAssembly assembly(PublicId anchor, String path) {
        StoredDocument host = GitDocumentMaterializer.load(anchor).orElseThrow();
        return DocumentAssembly.of(host, path,
                wanted -> GitDocumentMaterializer.storedDocumentsByPath().getOrDefault(wanted, List.of()).stream().filter(other -> !other.equals(anchor))
                        .findFirst().flatMap(GitDocumentMaterializer::load),
                rest -> List.of(), List.of(), DocumentIdentity.storeLookup());
    }

    /** A document's lines, its pending edit among them. */
    private static List<String> lines(PublicId anchor) {
        return GitDocumentMaterializer.load(anchor, true).orElseThrow().lines().stream().map(StoredLine::text).toList();
    }

    /** The block whose one line is this text, in the pending text. */
    private static long blockOf(PublicId anchor, String text) {
        StoredDocument document = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long line = document.lines().stream().filter(l -> l.text().equals(text)).findFirst().orElseThrow().nid();
        return document.blocks().values().stream().filter(b -> b.members().contains(line) && b.nid() != document.root().nid())
                .findFirst().orElseThrow().nid();
    }

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "core.hooksPath", "/dev/null");
        git(dir, "config", "user.name", "Rita Reviewer");
        git(dir, "config", "user.email", "rita@example.test");
        return dir;
    }

    private static void commit(Path dir, String message) throws Exception {
        git(dir, "add", "--all", ".");
        git(dir, "commit", "-q", "-m", message);
        Thread.sleep(1100);                                                    // git keeps seconds
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes()).strip();
        assertEquals(0, process.waitFor(), out);
    }
}
