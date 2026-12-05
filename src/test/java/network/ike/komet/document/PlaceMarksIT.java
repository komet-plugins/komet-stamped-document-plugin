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

import design.knowledge.stamp.adoc.model.AnnotationKind;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.StoredNodeFacts.NodeFacts;
import network.ike.komet.document.surface.BlockFactory;
import network.ike.komet.document.surface.DocumentSurface;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What marks the place a switch of view kept (KEC, 2026-12-04: an eye "and or some type of
 * temporary highlighting to orient to the same line/view"): the kept lines and the words carried
 * with them are marked in the view switched to, the eye stands beside the line, and the figure,
 * table and section numbers the document works out are shown in the Source and Graph views,
 * which do not draw them.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlaceMarksIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final int TOPICS = 24;
    private static final double WINDOW_HEIGHT = 600;
    private static final String TABLE_TITLE = ".Paragraphs and lines in the topic";

    @TempDir
    Path root;

    @BeforeAll
    void setup() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
        } catch (RuntimeException | Error noToolkit) {
            Assumptions.abort("no JavaFX toolkit here: " + noToolkit.getMessage());
        }
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute();
    }

    @AfterAll
    void teardown() {
        HeadlessFx.hideWindows();                                  // no window may lay itself out against a stopped store
        PrimitiveData.stop();
    }

    @Test
    void theNumbersTheSourceDoesNotSayStandBesideTheLinesThatTitleThem() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("numbers")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        int title = ordinalOf(assembly, TABLE_TITLE);
        int part = ordinalOf(assembly, "== Part 2");
        onFx(() -> {
            view.setView(DocumentSurfaceView.View.SOURCE);
            return null;
        });
        settle(surface);
        String table = onFx(() -> view.sourceLabel(title));
        String heading = onFx(() -> view.sourceLabel(part));
        System.out.println("[place-marks] Source labels: table title '" + table + "', '== Part 2' '" + heading + "'");
        assertEquals("Table 1", table, "the table's title line is labelled with the number the document gives the table");
        assertTrue(heading.matches("\\d+(\\.\\d+)*"), "a numbered heading's line is labelled with its section number: '" + heading + "'");
        assertEquals("", onFx(() -> view.sourceLabel(title + 1)), "a line that titles nothing has no label");
    }

    @Test
    void theKeptLinesAndTheWordsCarriedWithThemAreMarkedInTheViewSwitchedTo() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("words")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        int line = ordinalOf(assembly, "Paragraph 4 of topic 15 says one thing,");
        String chosen = "Paragraph 4 of topic 15 says";
        assertTrue(onFx(() -> view.selectWords(chosen, 0)), "the words are selected in the Reading view");
        settle(surface);
        String words = onFx(view::selectedWords);
        assertEquals(chosen, words, "the words selected, as the Reading view draws them");
        assertEquals(line, onFx(() -> view.selection().orElseThrow().min()), "and the lines they touch are the selection");

        onFx(() -> {
            view.setView(DocumentSurfaceView.View.SOURCE);
            view.markLines(line, line, words);
            return null;
        });
        settle(surface);
        String drawn = onFx(() -> view.drawnLine(line));
        List<int[]> found = PlaceWords.ranges(drawn, words);
        System.out.println("[place-marks] in Source the line reads '" + drawn + "'; the words stand at "
                + found.stream().map(r -> r[0] + ".." + r[1]).toList());
        assertEquals(1, found.size(), "the words stand once in the Source view's line");
        assertEquals(chosen, drawn.substring(found.getFirst()[0], found.getFirst()[1]));
        assertEquals(line, onFx(view::markedLines)[0], "the line is marked");

        onFx(() -> {
            view.clearMarkedLines();
            return null;
        });
        assertNull(onFx(view::markedLines), "a click past takes the marks away");
    }

    @Test
    void whereALineIsDrawnFollowsWhereItWasPut() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("drawn")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        int line = ordinalOf(assembly, "Paragraph 6 of topic 12 says one thing,");
        onFx(() -> {
            view.setView(DocumentSurfaceView.View.SOURCE);
            return null;
        });
        place(view, surface, new LinePlace(line, 0.25));
        Bounds high = onFx(() -> view.lineInScene(line).orElseThrow());
        place(view, surface, new LinePlace(line, 0.75));
        Bounds low = onFx(() -> view.lineInScene(line).orElseThrow());
        double moved = low.getMinY() - high.getMinY();
        System.out.printf("[place-marks] the line put at 0.25 then 0.75 is drawn at y %.1f then %.1f (%.1f points apart)%n",
                high.getMinY(), low.getMinY(), moved);
        assertTrue(moved > 0.45 * (WINDOW_HEIGHT - 80) && moved < 0.5 * WINDOW_HEIGHT + 2,
                "half a viewport apart: " + moved);
        assertTrue(high.getMinX() >= 0 && high.getMinX() < 60, "at the left of the ledger's column: " + high.getMinX());
    }

    @Test
    void theEyeStandsLeftOfTheLineItMarksUntilItIsTakenAway() throws Exception {
        PlaceEye eye = onFx(PlaceEye::new);
        onFx(() -> {
            Region page = new Region();
            page.setPrefSize(700, 500);
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(page, eye.layer()), 700, 500));
            stage.show();
            return null;
        });
        Thread.sleep(200);
        onFx(() -> {
            eye.show(new BoundingBox(200, 150, 1, 18), new PlaceEye.Info("The line's words", "1.2 A section", "Table 1"));
            return null;
        });
        Bounds at = onFx(() -> eye.eye().localToScene(eye.eye().getBoundsInLocal()));
        System.out.println("[place-marks] the eye for a line at x 200, y 150..168 stands at " + at);
        assertTrue(onFx(eye::showing), "the eye is shown");
        assertTrue(at.getMaxX() <= 197 && at.getMaxX() > 150, "left of where the line's text begins: " + at);
        assertEquals(159, (at.getMinY() + at.getMaxY()) / 2, 2, "on the line's row");
        assertEquals(PlaceEye.ID, onFx(() -> eye.eye().getId()));

        onFx(() -> {
            eye.hide();
            return null;
        });
        assertFalse(onFx(eye::showing), "taken away");
        onFx(() -> {
            eye.show(new BoundingBox(200, 900, 1, 18), new PlaceEye.Info("", "", ""));
            return null;
        });
        assertFalse(onFx(eye::showing), "a line out of the view gets no eye at the view's edge");

        // what a hover shows stands as tall as its text: a wrapping label given no width once made it as tall as the screen
        double[] size = onFx(() -> {
            javafx.scene.layout.VBox shows = PlaceEye.content(new PlaceEye.Info(
                    "[decision-tree, model=rda-rupture-model, health-price=100000, cohort=1000, title=\"What a rupture leads to, counted out for 1,000 ruptures\"]",
                    "The same decision as a tree, with its arithmetic", "Figure 13"));
            new Scene(new StackPane(shows));
            shows.applyCss();
            return new double[] {shows.prefWidth(-1), shows.prefHeight(-1)};
        });
        System.out.printf("[place-marks] a hover's text stands %.0f by %.0f%n", size[0], size[1]);
        assertTrue(size[0] <= 450, "no wider than its wrapping width: " + size[0]);
        assertTrue(size[1] > 50 && size[1] < 120, "as tall as its few lines, the words on more than one: " + size[1]);
    }

    @Test
    void theGraphNumbersABlockAndMarksTheKeptRows() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("graph")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        int title = ordinalOf(assembly, TABLE_TITLE);
        GraphHost host = new GraphHost(view);
        DocumentGraphView graph = onFx(() -> {
            DocumentGraphView g = new DocumentGraphView(host);
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(g.node()), 700, WINDOW_HEIGHT));
            stage.show();
            g.show(assembly);
            return g;
        });
        CountDownLatch placed = new CountDownLatch(1);
        onFx(() -> {
            graph.placeLine(new LinePlace(title, LinePlace.MIDDLE), placed::countDown);
            return null;
        });
        assertTrue(placed.await(10, TimeUnit.SECONDS), "the table's title line is put at the middle");
        List<String> numbers = List.of();
        for (int i = 0; i < 60 && !numbers.contains("Table 1"); i++) {
            Thread.sleep(50);
            numbers = onFx(() -> graph.tree().lookupAll(".stamped-document-graph-number").stream()
                    .map(node -> ((Label) node).getText()).toList());
        }
        System.out.println("[place-marks] numbers drawn in the Graph view's rows in view: " + numbers);
        assertTrue(numbers.contains("Table 1"), "the table's row says the table's number: " + numbers);

        onFx(() -> {
            graph.markLines(title, title, "");
            return null;
        });
        int shownMarks = 0;
        for (int i = 0; i < 60 && shownMarks == 0; i++) {
            Thread.sleep(50);
            shownMarks = onFx(() -> graph.tree().lookupAll("." + DocumentGraphView.KEPT_MARK).size());
        }
        assertTrue(onFx(graph::markedRows) > 0, "the title line's rows are marked");
        assertTrue(shownMarks > 0, "and drawn marked, as Show marks");
        Optional<Bounds> row = onFx(() -> graph.rowInScene(title));
        assertTrue(row.isPresent() && Math.abs(row.get().getMinY() / WINDOW_HEIGHT - LinePlace.MIDDLE) < 0.1,
                "the marked row is drawn at the middle, where it was put: " + row);
        onFx(() -> {
            graph.clearMarks();
            return null;
        });
        assertEquals(0, onFx(graph::markedRows));
    }

    // ── fixture ───────────────────────────────────────────────────────────────

    private DocumentSurfaceView shown(DocumentSurface surface, DocumentAssembly assembly) throws Exception {
        DocumentSurfaceView view = onFx(() -> {
            Stage stage = new Stage();
            stage.setScene(new Scene(surface, 700, WINDOW_HEIGHT));
            stage.show();
            DocumentSurfaceView v = new DocumentSurfaceView(host(), surface);
            v.show(assembly);
            return v;
        });
        settle(surface);
        return view;
    }

    private static void place(DocumentSurfaceView view, DocumentSurface surface, LinePlace place) throws Exception {
        CountDownLatch placed = new CountDownLatch(1);
        onFx(() -> {
            view.placeLine(place, placed::countDown);
            return null;
        });
        assertTrue(placed.await(30, TimeUnit.SECONDS), "the place is put");
        settle(surface);
    }

    private static int ordinalOf(DocumentAssembly assembly, String text) {
        List<StoredLine> lines = assembly.lines();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).text().startsWith(text)) {
                return i;
            }
        }
        throw new AssertionError("no line '" + text + "'");
    }

    /** A book of {@link #TOPICS} included topics with numbered sections, one of them with a titled table. */
    private static DocumentAssembly book(Path dir) throws Exception {
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "author");
        git(dir, "config", "user.email", "author@example.test");
        Files.createDirectories(dir.resolve("topics"));
        String name = dir.getFileName().toString();
        StringBuilder book = new StringBuilder(":topic-id: " + name + "-book\n= A Book of Many Topics\n:sectnums:\n\nWhat the book is for.\n\n");
        for (int t = 0; t < TOPICS; t++) {
            StringBuilder topic = new StringBuilder(":topic-id: " + name + "-topic-" + t + "\n= Topic " + t + "\n\n");
            for (int p = 0; p < 8; p++) {
                topic.append("Paragraph ").append(p).append(" of topic ").append(t).append(" says one thing,\n")
                        .append("and then says another on a second line.\n\n");
            }
            if (t == 10) {
                topic.append(TABLE_TITLE).append("\n|===\n| Paragraphs | Lines\n\n| 8 | 16\n|===\n\n");
            }
            Files.writeString(dir.resolve("topics/topic-" + t + ".adoc"), topic);
            book.append("== Part ").append(t).append("\n\nWhat part ").append(t).append(" holds.\n\n")
                    .append("include::topics/topic-").append(t).append(".adoc[leveloffset=+1]\n\n");
        }
        Path file = dir.resolve("book.adoc");
        Files.writeString(file, book);
        git(dir, "add", ".");
        git(dir, "commit", "-q", "--no-gpg-sign", "-m", "The book");
        GitDocumentMaterializer.AssemblyResult made = GitDocumentMaterializer.materializeAssembly(dir, file);
        assertEquals(TOPICS + 1, made.documents().size(), "the book and its topics: " + made.unresolved());
        StoredDocument document = GitDocumentMaterializer.load(GitDocumentMaterializer.documentAnchor(dir, "book.adoc"), true).orElseThrow();
        return DocumentAssembly.of(document, "book.adoc",
                path -> GitDocumentMaterializer.load(GitDocumentMaterializer.documentAnchor(dir, path), true));
    }

    private static void settle(DocumentSurface surface) throws Exception {
        int same = 0;
        String was = "";
        for (int i = 0; i < 400 && same < 10; i++) {
            Thread.sleep(50);
            String is = onFx(() -> {
                StringBuilder places = new StringBuilder();
                for (int b = 0; b < surface.blockCount(); b++) {
                    Node node = surface.block(b).stackNode();
                    places.append(surface.block(b).isRealized() ? 'b' : '-').append(Math.round(node.getBoundsInParent().getMinY())).append(' ');
                }
                return places.toString();
            });
            same = is.equals(was) ? same + 1 : 0;
            was = is;
        }
    }

    private static DocumentSurfaceView.Host host() {
        return new DocumentSurfaceView.Host() {
            @Override
            public ViewCalculator view() {
                return Calculators.View.Default();
            }

            @Override
            public CommitSummaries summaries() {
                return CommitSummaries.NONE;
            }

            @Override
            public void status(String text) {
            }

            @Override
            public void annotate(AnnotationKind kind) {
            }

            @Override
            public void saveEdit(StoredBlock edited, String text) {
            }

            @Override
            public void showHistory() {
            }

            @Override
            public void selectionChanged() {
            }

            @Override
            public void showingMember(DocumentAssembly.Member member) {
            }
        };
    }

    /** The card as the Graph view sees it: the numbers the surface's reading gives the blocks, and nothing else. */
    private static final class GraphHost implements DocumentGraphView.Host {
        private final DocumentSurfaceView numbers;
        private LineSelection selection;

        GraphHost(DocumentSurfaceView numbers) {
            this.numbers = numbers;
        }

        @Override
        public Optional<String> numberOf(long block) {
            return numbers.numberOf(block);
        }

        @Override
        public ViewCalculator view() {
            return Calculators.View.Default();
        }

        @Override
        public CommitSummaries summaries() {
            return CommitSummaries.NONE;
        }

        @Override
        public Optional<NodeFacts> facts(DocumentGraph.Node node) {
            return Optional.empty();
        }

        @Override
        public DocumentHistory history(DocumentAssembly.Member member) {
            return DocumentHistory.NONE;
        }

        @Override
        public void highlightCommit(long stampNid) {
        }

        @Override
        public void status(String text) {
        }

        @Override
        public Image identicon(StampEntity<?> stamp) {
            return null;
        }

        @Override
        public boolean layer(DocumentSurfaceView.Layer layer) {
            return false;
        }

        @Override
        public Optional<LineSelection> selection() {
            return Optional.ofNullable(selection);
        }

        @Override
        public void select(LineSelection wanted) {
            selection = wanted;
        }

        @Override
        public void clearSelection() {
            selection = null;
        }

        @Override
        public void annotate(AnnotationKind kind) {
        }

        @Override
        public void showHistory() {
        }

        @Override
        public void editSelectedBlock() {
        }

        @Override
        public void editSentence(long sentence, String text) {
        }

        @Override
        public void showingMember(DocumentAssembly.Member member) {
        }
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return work.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }
}
