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

import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PluggableService;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.common.service.TrackingCallable;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.boundary.CommitBoundary;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.reasoner.service.ClassifierResults;
import dev.ikm.tinkar.reasoner.service.ReasonerService;
import dev.ikm.tinkar.terms.KernelPattern;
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
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A full reasoner run writes its results in a knowledge base that holds a document made by Copy into
 * This Knowledge Base, and the document read from a file that it was copied from.
 *
 * <p>Each document has a module of its own, stated to be a kind of the Local module or of the File
 * module, and so local data. Until 2026-12-18 the reasoner read those stated definitions and wrote
 * the modules' results as ubiquitous data, and the commit boundary refused the whole write: a
 * knowledge base with one such document took no reasoner run (found 2026-12-17 on a knowledge base
 * with three documents kept here). The reasoner now reads only a stated definition that is
 * ubiquitous data (KEC, 2026-12-18; IKE-Network/ike-issues#1313).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReasonerRunBesideKeptHereDocumentIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path root;

    private EditCoordinateRecord edit;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });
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
    void aFullRunWritesItsResultsWhenADocumentWasCopiedIntoTheKnowledgeBase() throws Exception {
        Path dir = Files.createDirectories(root.resolve("copied"));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "commit.gpgsign", "false");
        Files.writeString(dir.resolve("note.adoc"), "= Note\n\nAda's line.\n");
        git(dir, "add", "--all", ".");
        git(dir, "-c", "user.name=Ada Lovelace", "-c", "user.email=ada@example.test", "commit", "-q", "-m", "Write it");
        PublicId source = GitDocumentMaterializer.materialize(dir, dir.resolve("note.adoc")).anchor();

        KeptHereDocuments.Made made = KeptHereDocuments.copy(source, edit, false);
        assertTrue(SharedDocuments.keptHereOnly(made.anchor()));
        assertEquals(Residence.LOCAL, SharedDocuments.residence(made.anchor()));
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(source));
        long copyModule = moduleOf(made.anchor());
        long sourceModule = moduleOf(source);
        assertNotEquals(copyModule, sourceModule, "each document has a module of its own");
        assertTrue(CommitBoundary.active(), "commits are checked against the data boundary");
        assertEquals(CommitBoundary.Mode.FAIL, CommitBoundary.mode());

        ReasonerService reasoner = PluggableService.load(ReasonerService.class).stream().findFirst().orElseThrow().get();
        reasoner.init(Calculators.View.Default(), KernelPattern.EL_PLUS_PLUS_STATED_AXIOMS_PATTERN,
                KernelPattern.EL_PLUS_PLUS_INFERRED_AXIOMS_PATTERN);
        reasoner.extractData(quiet());
        reasoner.loadData(quiet());
        reasoner.computeInferences();
        reasoner.buildNecessaryNormalForm();
        assertFalse(reasoner.getReasonerConceptSet().contains(copyModule),
                "the copy's module, local data, is not part of the reasoner concept set");
        assertFalse(reasoner.getReasonerConceptSet().contains(sourceModule),
                "nor is the module of the document saved in a file");

        ClassifierResults results = reasoner.writeInferredResults();   // refused until 2026-12-18
        assertNotNull(results);
        for (long module : new long[] {copyModule, sourceModule}) {
            assertEquals(0, EntityService.get().semanticsForComponentOfPattern(module,
                    KernelPattern.INFERRED_NAVIGATION_PATTERN.nid()).count(), "no inferred navigation for a module");
            assertEquals(0, EntityService.get().semanticsForComponentOfPattern(module,
                    KernelPattern.EL_PLUS_PLUS_INFERRED_AXIOMS_PATTERN.nid()).count(), "no inferred definition for a module");
        }
        assertTrue(SharedDocuments.keptHereOnly(made.anchor()), "the copy is kept here as before");
        assertEquals(Residence.SAVED_IN_FILE, SharedDocuments.residence(source));
    }

    /** The module a document's anchor was first written under: the document's own module. */
    private static long moduleOf(PublicId anchor) {
        return EntityHandle.get(anchor).entity().orElseThrow().versions().stream()
                .map(version -> (EntityVersion) version)
                .min(Comparator.comparingLong(EntityVersion::time))
                .map(version -> EntityBoundaries.moduleOf(version.stampNid())).orElseThrow();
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

    private static TrackingCallable<Object> quiet() {
        return new TrackingCallable<>() {
            @Override
            protected Object compute() {
                return null;
            }
        };
    }
}
