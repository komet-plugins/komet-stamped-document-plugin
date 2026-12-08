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
import design.knowledge.stamp.adoc.model.AnnotationKind;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.terms.EntityProxy;
import javafx.application.Platform;
import network.ike.foundation.ike.bindings.IkeConcept;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A document known by the {@code :document-id:} its file's header names, wherever the file is; Add
 * Document ID, which writes a new one; and Move to File…, which writes a document saved only in this
 * knowledge base into a file, a commit for each version (decisions 5 and 6 of
 * {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28, with the rulings of
 * 2026-11-29). The scratch repositories run no hooks, and the names in them are invented.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentIdentityIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    private static final CommitAuthors AUTHORS = new CommitAuthors(
            new CommitAuthors.Author("Ada Lovelace", "ada@example.test"),
            Optional.of(new CommitAuthors.Author("Ada's Assistant", "ada-assistant@example.test")));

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

    @Test
    void aFileNamingItsDocumentIdIsTheSameDocumentWhereverItIs() throws Exception {
        UUID identity = UUID.randomUUID();
        Path dir = repository("named");
        Files.createDirectories(dir.resolve("drafts"));
        Files.writeString(dir.resolve("drafts/case.adoc"), "= Case\n:document-id: " + identity + "\n\nA finding.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("drafts/case.adoc")).anchor();
        assertEquals(DocumentIdentity.rootOf("document:" + identity), anchor, "known by the identity, with no folder or path in it");
        assertEquals(anchor, GitDocumentMaterializer.documentAnchor(dir, "drafts/case.adoc"), "the file gives the same anchor");
        long module = storedLine(anchor, "A finding.").latest().moduleNid();
        assertEquals(identity, PrimitiveData.publicId(module).asUuidArray()[0], "its own module's public id is the identity");
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(anchor));

        // renamed and moved in git: the same document, at its new path, its lines keeping their identities
        long finding = storedLine(anchor, "A finding.").nid();
        Files.createDirectories(dir.resolve("cases"));
        git(dir, "mv", "drafts/case.adoc", "cases/case-for-the-conference.adoc");
        commit(dir, "Rename it", "Ada Lovelace", "ada@example.test");
        PublicId renamed = GitDocumentMaterializer.materialize(dir, dir.resolve("cases/case-for-the-conference.adoc"), true).anchor();
        assertEquals(anchor, renamed);
        assertEquals("cases/case-for-the-conference.adoc", GitDocumentMaterializer.recordedPath(anchor).orElseThrow(),
                "a rename alone records the new path");
        assertEquals(finding, storedLine(anchor, "A finding.").nid());
        assertEquals(List.of("= Case", ":document-id: " + identity, "", "A finding."), texts(anchor));

        // moved up out of its folder, a rename the history walk does not follow: still the same document, read afresh
        git(dir, "mv", "cases/case-for-the-conference.adoc", "case-for-the-conference.adoc");
        commit(dir, "Move it up", "Ada Lovelace", "ada@example.test");
        assertEquals(anchor, GitDocumentMaterializer.materialize(dir, dir.resolve("case-for-the-conference.adoc"), true).anchor());
        assertEquals("case-for-the-conference.adoc", GitDocumentMaterializer.recordedPath(anchor).orElseThrow());
        assertEquals(List.of("= Case", ":document-id: " + identity, "", "A finding."), texts(anchor), "no line written beside the copy's");

        // its folder renamed too: still the same document
        Path moved = Files.move(dir, root.resolve("named-elsewhere"));
        assertEquals(anchor, GitDocumentMaterializer.materialize(moved, moved.resolve("case-for-the-conference.adoc"), true).anchor());

        // a second file naming the same identity, while the first is where Komet read it, is refused
        DocumentFiles.remember(anchor, moved, "case-for-the-conference.adoc", Files.readAllLines(moved.resolve("case-for-the-conference.adoc")));
        Path other = repository("copied-by-hand");
        Files.writeString(other.resolve("copy.adoc"), "= Copy\n:document-id: " + identity + "\n\nAnother text.\n");
        commit(other, "Copy it", "Grace Hopper", "grace@example.test");
        IOException both = assertThrows(IOException.class, () -> GitDocumentMaterializer.materialize(other, other.resolve("copy.adoc")));
        assertTrue(both.getMessage().contains("both name the document ID"), both.getMessage());

        // a copy into this knowledge base is a document of its own, and leaves the identity out
        PublicId copy = KeptHereDocuments.copy(anchor, edit, false).anchor();
        assertEquals(List.of("= Case", "", "A finding."), texts(copy));
        assertNotEquals(identity, MoveToFile.identity(copy));
        SharedDocuments.delete(List.of(copy), "Ada");
        DocumentScopes.dropForRebuild(anchor);
    }

    @Test
    void addDocumentIdIsAnEditOfTheHeaderAndTheDocumentIsReadAgainUnderIt() throws Exception {
        Path dir = repository("given-an-id");
        Files.writeString(dir.resolve("note.adoc"), "= Note\n:toc: left\n\nA line to keep.\n");
        commit(dir, "Write it", "Ada Lovelace", "ada@example.test");
        PublicId before = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        assertEquals(DocumentIdentity.rootOf("document:given-an-id/note.adoc"), before, "known by its folder and path");

        DocumentIdentity.Heading heading = DocumentIdentity.withNewIdentity(before);
        assertEquals("= Note\n:toc: left\n:document-id: " + heading.identity(), heading.text(), "at the end of the header");
        // through the action the card's edits go through: the subject is the document's root, which stands for its header
        dev.ikm.komet.actions.KometActionResult added = new EditDocumentBlock().perform(EditDocumentBlock.input(heading.block().nid(), heading.text()),
                dev.ikm.tinkar.coordinate.Calculators.View.Default(), edit);
        assertTrue(added.completed(), String.valueOf(added));
        assertTrue(DocumentEditor.pending(before).isPresent(), "pending, like any edit, until Commit records it");
        assertEquals(List.of("= Note", ":toc: left", ":document-id: " + heading.identity(), "", "A line to keep."), lines(before, true));

        // Commit, as the card commits: the file written, one commit, the edit settled
        GitDocumentExporter.Exported pending = GitDocumentExporter.export(before, true).orElseThrow();
        Path file = GitDocumentExporter.writeTo(pending, dir);
        assertTrue(DocumentCommit.write(dir, "note.adoc", "Add a document ID", false, java.util.Map.of()).ok());
        GitDocumentMaterializer.materialize(dir, file, true);
        DocumentEditor.settle(before);
        PublicId after = DocumentIdentity.readAgain(before, dir, "note.adoc", EntityProxy.Concept.make(edit.getAuthorNidForChanges()));
        assertEquals(DocumentIdentity.rootOf("document:" + heading.identity()), after, "read again under the new identity at once");
        assertFalse(VertexReader.isVertexDocument(before), "the copy read under the folder and path is gone");
        assertEquals(after, DocumentIdentity.replacedBy(before).orElseThrow(), "a card that showed it follows it");
        assertEquals(List.of("= Note", ":toc: left", ":document-id: " + heading.identity(), "", "A line to keep."), texts(after));
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(after));
        assertEquals(after, GitDocumentMaterializer.documentAnchor(dir, "note.adoc"));
        SharedDocuments.Refused again = assertThrows(SharedDocuments.Refused.class, () -> DocumentIdentity.withNewIdentity(after));
        assertTrue(again.getMessage().contains("has a document ID already"), again.getMessage());

        // a file in a folder without git: Save records it, and the document is read again under it
        Path folder = Files.createDirectories(root.resolve("plain-folder"));
        Files.writeString(folder.resolve("plain.adoc"), "= Plain\n\nA line.\n");
        PublicId plain = VertexMaterializer.materializeVersion(folder, Path.of("plain.adoc"), EntityProxy.Concept.make(edit.getAuthorNidForChanges())).anchor();
        DocumentFiles.remember(plain, folder, "plain.adoc", Files.readAllLines(folder.resolve("plain.adoc")));
        DocumentIdentity.Heading plainHeading = DocumentIdentity.withNewIdentity(plain);
        DocumentEditor.editBlock(plain, plainHeading.block().nid(), plainHeading.text(), edit);
        assertEquals(DocumentFiles.Outcome.SAVED, DocumentFiles.save(plain, folder).outcome());
        PublicId plainAfter = DocumentIdentity.readAgain(plain, folder, "plain.adoc", EntityProxy.Concept.make(edit.getAuthorNidForChanges()));
        assertEquals(DocumentIdentity.rootOf("document:" + plainHeading.identity()), plainAfter);
        assertEquals(List.of("= Plain", ":document-id: " + plainHeading.identity(), "", "A line."), texts(plainAfter));

        // a document saved only here has its identity already
        PublicId kept = KeptHereDocuments.newDocument("Kept", edit, false).anchor();
        SharedDocuments.Refused keptHere = assertThrows(SharedDocuments.Refused.class, () -> DocumentIdentity.withNewIdentity(kept));
        assertTrue(keptHere.getMessage().contains("Move to File"), keptHere.getMessage());
        SharedDocuments.delete(List.of(kept), "Ada");
        DocumentScopes.dropForRebuild(after);
        DocumentScopes.dropForRebuild(plainAfter);
    }

    @Test
    void moveToFileMakesACommitForEachVersionByItsAuthorWithItsAnnotations() throws Exception {
        PublicId anchor = KeptHereDocuments.newDocument("Moved case", edit, false).anchor();
        UUID identity = MoveToFile.identity(anchor);
        long rootBlock = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(anchor, rootBlock, Block.Kind.PARAGRAPH, "A finding to review.", edit);
        assertEquals(DocumentFiles.Outcome.SAVED_HERE, DocumentFiles.saveHere(anchor).outcome());
        Thread.sleep(1100);
        EditCoordinateRecord assistant = EditCoordinateRecord.make(IkeConcept.KOMET_ASSISTANT.nid(), edit.getDefaultModuleNid(), edit.getDefaultPathNid());
        DocumentEditor.editBlock(anchor, paragraph(anchor, "A finding to review."), "A finding to review, as the assistant put it.\n", assistant);
        assertEquals(DocumentFiles.Outcome.SAVED_HERE, DocumentFiles.saveHere(anchor).outcome());
        Thread.sleep(1100);
        long line = storedLine(anchor, "A finding to review, as the assistant put it.").nid();
        SharedDocuments.annotate(anchor, AnnotationKind.COMMENT, List.of(line), "Ask the clinician.", edit);
        SharedDocuments.annotate(anchor, AnnotationKind.AFFIRMATION, List.of(line), "", edit);
        GitDocumentMaterializer.StoredAnnotation affirmation = storedLine(anchor, "A finding to review, as the assistant put it.").inForce().stream()
                .filter(a -> a.kind() == AnnotationKind.AFFIRMATION).findFirst().orElseThrow();
        assertEquals(1, SharedDocuments.retractHere(anchor, List.of(affirmation), edit));
        assertEquals(3, MoveToFile.versions(anchor).size(), "made, saved by the person, saved by the assistant");
        assertEquals(2, MoveToFile.notes(anchor).size());

        Path dir = repository("moved");
        Path file = dir.resolve("cases/moved-case.adoc");
        MoveToFile.Moved moved = MoveToFile.move(anchor, file, false, Optional.of(AUTHORS), edit.getAuthorNidForChanges());
        assertTrue(moved.moved(), moved.report());
        assertEquals(3, moved.commits());
        assertEquals(3, moved.annotations(), "the comment, the affirmation and its retraction");
        assertTrue(moved.report().startsWith("Moved Moved case to moved-case.adoc as 3 commits"), moved.report());
        assertFalse(VertexReader.isVertexDocument(anchor), "the copy saved here is removed");

        List<String> log = List.of(gitOut(dir, "log", "--reverse", "--format=%an|%cn|%at|%s").split("\n"));
        assertEquals(6, log.size(), String.join("\n", log));
        assertTrue(log.get(0).startsWith("Ada Lovelace|Ada Lovelace|") && log.get(0).endsWith("|Moved case, version 1: made"), log.get(0));
        assertTrue(log.get(1).endsWith("|Moved case, version 2: saved"), log.get(1));
        assertTrue(log.get(1).startsWith("Ada Lovelace|Ada Lovelace|"), log.get(1));
        assertTrue(log.get(2).startsWith("Ada's Assistant|Ada Lovelace|"), "the assistant as author, the person as committer: " + log.get(2));
        List<Long> times = log.stream().map(entry -> Long.parseLong(entry.split("\\|")[2])).toList();
        for (int i = 1; i < times.size(); i++) {
            assertTrue(times.get(i) > times.get(i - 1), "each at its own time, in order: " + times);
        }
        assertEquals(List.of("= Moved case", ":document-id: " + identity, "", "A finding to review, as the assistant put it."),
                Files.readAllLines(file));

        // opened, it is the same document, saved in the file now, with its annotations read from the commits
        PublicId opened = GitDocumentMaterializer.materialize(dir, file).anchor();
        assertEquals(anchor, opened, "the same anchor, under the same identity");
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(opened));
        assertFalse(SharedDocuments.keptHereOnly(opened));
        GitDocumentMaterializer.StoredLine annotated = storedLine(opened, "A finding to review, as the assistant put it.");
        assertEquals(1, annotated.inForce().size(), "the comment stands: " + annotated.inForce());
        assertEquals(AnnotationKind.COMMENT, annotated.inForce().getFirst().kind());
        long person = storedLine(opened, "= Moved case").introduced().authorNid();
        assertTrue(name(person).contains("Ada Lovelace"), "in git the person is the identity the authors file gives them: " + name(person));
        assertEquals(person, annotated.inForce().getFirst().stamp().authorNid(), "made by the person, as git has it");
        assertTrue(annotated.affirmers().isEmpty(), "the affirmation was withdrawn");
        assertTrue(name(annotated.introduced().authorNid()).contains("Ada's Assistant"), "git blame names the assistant: "
                + name(annotated.introduced().authorNid()));
        DocumentScopes.dropForRebuild(opened);
    }

    @Test
    void moveToAFolderWithoutGitWritesOneVersionAndKeepsNoAnnotations() throws Exception {
        PublicId anchor = KeptHereDocuments.newDocument("Plain case", edit, false).anchor();
        long rootBlock = GitDocumentMaterializer.load(anchor, true).orElseThrow().root().nid();
        DocumentEditor.addBlock(anchor, rootBlock, Block.Kind.PARAGRAPH, "A line.", edit);
        DocumentFiles.saveHere(anchor);
        SharedDocuments.annotate(anchor, AnnotationKind.COMMENT, List.of(storedLine(anchor, "A line.").nid()), "A note.", edit);
        Path folder = Files.createDirectories(root.resolve("no-git"));
        SharedDocuments.Refused refused = assertThrows(SharedDocuments.Refused.class,
                () -> MoveToFile.move(anchor, folder.resolve("plain-case.adoc"), false, Optional.of(AUTHORS), edit.getAuthorNidForChanges()));
        assertTrue(refused.getMessage().contains("keeps none"), refused.getMessage());
        assertTrue(SharedDocuments.keptHereOnly(anchor), "nothing was changed");

        PublicId unannotated = KeptHereDocuments.newDocument("Unannotated case", edit, false).anchor();
        MoveToFile.Moved moved = MoveToFile.move(unannotated, folder.resolve("unannotated-case.adoc"), false, Optional.of(AUTHORS),
                edit.getAuthorNidForChanges());
        assertTrue(moved.moved(), moved.report());
        assertEquals("Moved Unannotated case to unannotated-case.adoc, in a folder without git, as one version.", moved.report());
        PublicId opened = VertexMaterializer.materializeVersion(folder, Path.of("unannotated-case.adoc"),
                EntityProxy.Concept.make(edit.getAuthorNidForChanges())).anchor();
        assertEquals(unannotated, opened);
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(opened));
        assertThrows(SharedDocuments.Refused.class, () -> MoveToFile.move(anchor, folder.resolve("unannotated-case.adoc"), true,
                Optional.of(AUTHORS), edit.getAuthorNidForChanges()), "never over a file that is there");

        // a file that names the identity of a document saved only here is not read over it
        UUID identity = MoveToFile.identity(anchor);
        Files.writeString(folder.resolve("claims.adoc"), "= Claims\n:document-id: " + identity + "\n");
        IOException claimed = assertThrows(IOException.class, () -> VertexMaterializer.materializeVersion(folder, Path.of("claims.adoc"),
                EntityProxy.Concept.make(edit.getAuthorNidForChanges())));
        assertTrue(claimed.getMessage().contains("saved only in this knowledge base"), claimed.getMessage());
        SharedDocuments.delete(List.of(anchor), "Ada");
        DocumentScopes.dropForRebuild(opened);
    }

    private static String name(long nid) {
        return StampNames.name(dev.ikm.tinkar.coordinate.Calculators.View.Default(), nid);
    }

    private static GitDocumentMaterializer.StoredLine storedLine(PublicId anchor, String text) {
        return GitDocumentMaterializer.load(anchor).orElseThrow().lines().stream().filter(l -> l.text().equals(text)).findFirst().orElseThrow();
    }

    private static List<String> texts(PublicId anchor) {
        return lines(anchor, false);
    }

    private static List<String> lines(PublicId anchor, boolean pending) {
        return GitDocumentMaterializer.load(anchor, pending).orElseThrow().lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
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
        git(dir, "config", "core.hooksPath", "/dev/null");
        git(dir, "config", "user.name", "Rita Reviewer");
        git(dir, "config", "user.email", "rita@example.test");
        return dir;
    }

    private static void commit(Path dir, String message, String name, String email) throws Exception {
        git(dir, "add", "--all", ".");
        git(dir, "-c", "user.name=" + name, "-c", "user.email=" + email, "commit", "-q", "-m", message);
        Thread.sleep(1100);                                                    // git keeps seconds
    }

    private static void git(Path dir, String... args) throws Exception {
        String out = gitOut(dir, args);
        assertTrue(out != null);
    }

    private static String gitOut(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes()).strip();
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
        return out;
    }
}
