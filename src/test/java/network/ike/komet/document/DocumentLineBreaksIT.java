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

import dev.ikm.komet.actions.KometActions;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import network.ike.docs.linebreak.DocumentForm;
import network.ike.docs.linebreak.asciidoctor.AsciidoctorProse;
import network.ike.foundation.ike.bindings.IkeConcept;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Semantic line breaks in Komet (IKE-Network/ike-issues#1439): a document's prose is put in the one form as edits of
 * its blocks, and the lines Komet ends with are the lines the documentation build's tool makes of the same file.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentLineBreaksIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    /** Prose written a paragraph to a line, a list, a bibliography, a listing and an admonition. */
    private static final String UNBROKEN = """
            :topic-id: dev-line-breaks-%s
            = The jaw implant

            In 1983 the FDA cleared an implant for the jaw joint without asking its manufacturer to test how it wore. Its bearing surface was a thin film of fluorinated ethylene propylene over a porous composite.

            The film wore through in patients, the implant broke up, and the tissue around the joint reacted to the particles.

            * Warnings about the particles had been in print for twenty years, and they concerned hips.
            * The submission concerned a jaw.

            NOTE: The record of the implant is real and published, while the findings against its materials are a mock.

            ----
            a listing, which is not prose, keeps its line, however long it is and whatever commas it has, as it is
            ----

            [bibliography]
            * Leidholt, J.D., & Gorman, H.A. (1965). Teflon hip prostheses in dogs. _Journal of Bone and Joint Surgery_, 47(7).
            """;

    @TempDir
    Path root;
    /**
     * Each run's documents are new to Komet: a document is known by its folder's name and path, and Save remembers
     * its file in preferences under target/, which a build without clean keeps, so a fixed folder name would meet
     * the file saved by the run before.
     */
    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private EditCoordinateRecord edit;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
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
    void theProseIsPutInTheFormAsAPendingEditWithTheLinesTheDocumentationBuildMakes() throws Exception {
        Path dir = repository("form");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        List<String> committed = lines(anchor, false);

        DocumentLineBreaks.Outcome outcome = DocumentLineBreaks.apply(anchor, Calculators.View.Default(), edit);

        assertTrue(outcome.refusal().isEmpty(), outcome.refusal().orElse(""));
        assertEquals(4, outcome.changed(), "two paragraphs, the first list item and the note; the second item is in the form: " + outcome);
        List<String> expected;
        try (AsciidoctorProse asciidoctor = new AsciidoctorProse()) {
            expected = DocumentForm.apply(committed, asciidoctor.in(dir)).lines();
        }
        assertEquals(expected, lines(anchor, true), "the pending edit is what the documentation build's tool makes of the file");
        List<String> pending = lines(anchor, true);
        assertTrue(pending.containsAll(List.of("In 1983 the FDA cleared an implant for the jaw joint",
                "without asking its manufacturer to test how it wore.", "The film wore through in patients,",
                "the implant broke up,", "and the tissue around the joint reacted to the particles.")), String.join("\n", pending));
        assertTrue(pending.contains("a listing, which is not prose, keeps its line, however long it is and whatever commas it has, as it is"),
                "a listing keeps its line");
        assertTrue(pending.stream().anyMatch(l -> l.startsWith("* Leidholt, J.D., & Gorman, H.A. (1965). Teflon hip prostheses in dogs.")),
                "a bibliography entry keeps its line");
        assertEquals(committed, lines(anchor, false), "the committed document is as git has it");
        assertEquals(edit.getAuthorNidForChanges(), DocumentEditor.pendingAuthor(anchor).orElseThrow(),
                "the person Komet opens as made the edit");

        DocumentLineBreaks.Outcome again = DocumentLineBreaks.apply(anchor, Calculators.View.Default(), edit);
        assertEquals(0, again.changed(), "prose in the form is left as it is");
        assertEquals(expected, lines(anchor, true));
        DocumentEditor.cancel(anchor);
    }

    @Test
    void saveWritesTheFormIntoTheFileAndAnotherEditStaysInIt() throws Exception {
        Path dir = repository("save");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        long paragraph = paragraph(anchor, "The film wore through in patients, the implant broke up, and the tissue around the joint reacted to the particles.");
        assertTrue(KometActions.expect(KometConcept.EDIT_DOCUMENT_BLOCK).perform(EditDocumentBlock.input(paragraph,
                "The film wore through in patients, the implant broke up, and the tissue around the joint reacted to its particles."),
                Calculators.View.Default(), edit).completed());

        // what Save does while the preference is on: the file it writes is put in the form first
        DocumentLineBreaks.Outcome outcome = DocumentLineBreaks.apply(anchor, Calculators.View.Default(), edit);
        assertEquals(DocumentFiles.Outcome.SAVED, DocumentFiles.save(anchor, dir).outcome());

        List<String> file = Files.readAllLines(dir.resolve("note.adoc"));
        assertEquals(lines(anchor, true), file, "the file is the pending edit");
        assertTrue(file.contains("and the tissue around the joint reacted to its particles."), "the person's own edit is in it");
        assertTrue(file.contains("without asking its manufacturer to test how it wore."), "the paragraph not edited is in the form too");
        assertEquals(4, outcome.changed(), outcome.toString());
        DocumentEditor.cancel(anchor);
    }

    @Test
    void aDocumentWhosePendingEditIsSomeoneElsesIsLeftAsItIs() throws Exception {
        Path dir = repository("other-author");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();
        long paragraph = paragraph(anchor, "The film wore through in patients, the implant broke up, and the tissue around the joint reacted to the particles.");
        EditCoordinateRecord assistant = EditCoordinateRecord.make(IkeConcept.KOMET_ASSISTANT.nid(),
                edit.getDefaultModuleNid(), edit.getDefaultPathNid());
        assertTrue(KometActions.expect(KometConcept.EDIT_DOCUMENT_BLOCK).perform(EditDocumentBlock.input(paragraph,
                "The film wore through."), Calculators.View.Default(), assistant).completed());
        List<String> pending = lines(anchor, true);

        DocumentLineBreaks.Outcome outcome = DocumentLineBreaks.apply(anchor, Calculators.View.Default(), edit);

        assertTrue(outcome.refusal().isPresent(), outcome.toString());
        assertEquals(pending, lines(anchor, true), "nothing was written over the pending edit");
        assertTrue(DocumentLineBreaks.report(List.of(outcome)).contains("was not changed"), DocumentLineBreaks.report(List.of(outcome)));
        DocumentEditor.cancel(anchor);
    }

    @Test
    void savePutsFilesInTheFormUntilThePersonTurnsItOff() {
        boolean was = DocumentLineBreaks.onSave();
        try {
            DocumentLineBreaks.setOnSave(false);
            assertFalse(DocumentLineBreaks.onSave());
            DocumentLineBreaks.setOnSave(true);
            assertTrue(DocumentLineBreaks.onSave());
        } finally {
            DocumentLineBreaks.setOnSave(was);
        }
    }

    private static List<String> lines(PublicId anchor, boolean pending) {
        return GitDocumentExporter.export(anchor, pending).orElseThrow().lines();
    }

    /** The paragraph whose first line is the given text. */
    private static long paragraph(PublicId anchor, String firstLine) {
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long line = document.lines().stream().filter(l -> l.text().equals(firstLine)).findFirst().orElseThrow().nid();
        return document.blocks().values().stream()
                .filter(b -> !b.members().isEmpty() && b.members().getFirst() == line)
                .findFirst().orElseThrow().nid();
    }

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name + "-" + run));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "Rita Reviewer");
        git(dir, "config", "user.email", "rita@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        Files.writeString(dir.resolve("note.adoc"), UNBROKEN.formatted(name));
        git(dir, "add", "note.adoc");
        ProcessBuilder commit = new ProcessBuilder("git", "commit", "-q", "-m", "Write note.adoc",
                "--date", "2026-11-22T10:00:00Z").directory(dir.toFile()).redirectErrorStream(true);
        commit.environment().put("GIT_COMMITTER_DATE", "2026-11-22T10:00:00Z");
        Process p = commit.start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git commit failed: " + out);
        }
        return dir;
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
    }
}
