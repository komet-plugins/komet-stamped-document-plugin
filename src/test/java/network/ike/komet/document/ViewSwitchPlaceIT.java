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
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.Image;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Switching views keeps the reader's place (KEC, 2026-12-04: "having each of the views centered
 * in the same place ... so the user easily remains oriented when switching between views"): the
 * line at the middle of the view left, or the selection's first line while it is in view, stands
 * where it stood in the view switched to. A book long enough that its blocks are built as they
 * are read, shown in a window, as {@link SourceLedgerIT} shows it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ViewSwitchPlaceIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final int TOPICS = 45;
    private static final double WINDOW_HEIGHT = 600;
    /** About one row of the Reading view's text, as a share of the window: how far a place may stand from where it stood. */
    private static final double ROW = 24 / WINDOW_HEIGHT;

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
        environment();
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute();
    }

    @AfterAll
    void teardown() {
        PrimitiveData.stop();
    }

    @Test
    void theLineAtTheMiddleOfReadingStandsThereInSourceAndBack() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("middle")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        onFx(() -> {
            surface.revealBlock(surface.blockCount() * 2 / 3);
            return null;
        });
        settle(surface);

        ViewPlaces places = new ViewPlaces();                       // what the card carries from view to view
        LinePlace reading = onFx(() -> places.take(view.linePlace()).orElseThrow());
        double readingTop = onFx(() -> view.heightOf(reading.ordinal()));
        String words = words(assembly, reading.ordinal());
        assertTrue(reading.height() > LinePlace.MIDDLE - 2 * ROW && reading.height() <= LinePlace.MIDDLE + 0.001,
                "the place is the point at the middle: " + reading + " '" + words + "'");
        assertTrue(readingTop <= reading.height() + 0.001, "in the line whose row begins at or above it: " + readingTop);
        diagnose("middle, Reading first", view, surface, reading.ordinal());

        switchTo(view, surface, DocumentSurfaceView.View.SOURCE, reading, places);
        double inSource = onFx(() -> view.heightOf(reading.ordinal()));
        diagnose("middle, in Source", view, surface, reading.ordinal());
        System.out.printf("[view-switch] Reading -> Source: '%s' (line %d, %.2f of its extent) at %.4f; its row begins at %.4f in Source (%.1f points apart)%n",
                words, reading.ordinal(), reading.within(), reading.height(), inSource, Math.abs(inSource - reading.height()) * WINDOW_HEIGHT);
        assertEquals(reading.height(), inSource, ROW, "in the Source view '" + words + "' stands where it stood in the Reading view");
        LinePlace sourceReads = onFx(() -> view.linePlace().orElseThrow());
        assertTrue(Math.abs(sourceReads.ordinal() - reading.ordinal()) <= 1,
                "the Source view's own reading of its middle is that line or the next: " + sourceReads + " for " + reading);

        LinePlace carried = onFx(() -> places.take(view.linePlace()).orElseThrow());
        assertEquals(reading, carried, "the reader has not moved, so the place carried out of the Source view is the place carried in");
        switchTo(view, surface, DocumentSurfaceView.View.READING, carried, places);
        double back = onFx(() -> view.heightOf(reading.ordinal()));
        LinePlace again = onFx(() -> view.linePlace().orElseThrow());
        diagnose("middle, Reading after the round trip", view, surface, reading.ordinal());
        System.out.printf("[view-switch] Source -> Reading: the row of '%s' began at %.4f first and at %.4f after the round trip (%.1f points apart); place %s, then %s%n",
                words, readingTop, back, Math.abs(back - readingTop) * WINDOW_HEIGHT, reading, again);
        assertEquals(readingTop, back, 2 / WINDOW_HEIGHT, "back in the Reading view the line stands where it stood before the round trip, within two points");
        assertEquals(reading.ordinal(), again.ordinal(), "and the place read there is the place the round trip began with");
        assertEquals(reading.within(), again.within(), 0.05);

        // the reader moves in the Source view: the place carried out is then what the view reads
        switchTo(view, surface, DocumentSurfaceView.View.SOURCE, carried, places);
        onFx(() -> {
            surface.revealBlock(surface.blockCount() / 3);
            return null;
        });
        settle(surface);
        LinePlace moved = onFx(() -> places.take(view.linePlace()).orElseThrow());
        assertNotEquals(reading.ordinal(), moved.ordinal(), "after a scroll the place is the Source view's own");
        switchTo(view, surface, DocumentSurfaceView.View.READING, moved, places);
        double movedInReading = onFx(() -> view.heightOf(moved.ordinal()));
        System.out.printf("[view-switch] after a scroll in Source: line %d at %.4f there, its row begins at %.4f in Reading%n",
                moved.ordinal(), moved.height(), movedInReading);
        assertTrue(Double.isNaN(movedInReading) || Math.abs(movedInReading - moved.height()) <= 2 * ROW,
                "and the Reading view puts it where it stood (a line Reading does not draw is stood in for)");
    }

    @Test
    void aSelectionInViewIsThePlaceASwitchKeeps() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("selection")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        int chosen = ordinalOf(assembly, "Paragraph 5 of topic 30 says one thing,");
        onFx(() -> {
            view.select(new LineSelection(chosen, chosen));
            return null;
        });
        settle(surface);
        // the reader has the selection in view, well above the middle
        place(view, surface, new LinePlace(chosen, 0.2));
        double selected = onFx(() -> view.heightOf(chosen));
        assertEquals(0.2, selected, 0.01, "the selection stands in view, well above the middle");

        LinePlace place = onFx(() -> view.linePlace().orElseThrow());
        assertEquals(chosen, place.ordinal(), "the selection, not the line at the middle, is the place");
        assertEquals(selected, place.height(), 0.001);

        switchTo(view, surface, DocumentSurfaceView.View.SOURCE, place);
        double inSource = onFx(() -> view.heightOf(chosen));
        System.out.printf("[view-switch] selected line %d stood at %.4f in Reading, stands at %.4f in Source%n", chosen, selected, inSource);
        assertEquals(selected, inSource, ROW, "in the Source view the selected line stands where it stood");
    }

    @Test
    void aLineTheReadingViewDoesNotDrawIsStoodInForByTheLineBeforeIt() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("unread")));
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = shown(surface, assembly);
        // a topic's :keywords: line is an attribute: the Source view draws it, the Reading view does not
        int keywords = ordinalOf(assembly, ":keywords: ", 20);
        switchTo(view, surface, DocumentSurfaceView.View.SOURCE, new LinePlace(keywords, LinePlace.MIDDLE));
        double inSource = onFx(() -> view.heightOf(keywords));
        assertEquals(LinePlace.MIDDLE, inSource, 0.01, "the Source view puts the keywords line at the middle");
        LinePlace source = new LinePlace(keywords, inSource);

        switchTo(view, surface, DocumentSurfaceView.View.READING, source);
        assertTrue(Double.isNaN(onFx(() -> view.heightOf(keywords))), "the Reading view draws no keywords line");
        int before = ordinalOf(assembly, "Paragraph 7 of topic 20 says one thing,") + 1;      // the topic's last paragraph's second line
        assertEquals("and then says another on a second line.", words(assembly, before));
        assertTrue(before < keywords, "the last line before the keywords line that the Reading view draws");
        double stands = onFx(() -> view.heightOf(before));
        diagnose("stand-in, Reading", view, surface, before);
        System.out.printf("[view-switch] keywords line %d at %.4f in Source; line %d before it stands at %.4f in Reading%n",
                keywords, source.height(), before, stands);
        assertEquals(source.height(), stands, ROW, "the last line before it stands in its place");
    }

    @Test
    void theGraphPutsALineWhereItStoodAndReadsItBack() throws Exception {
        DocumentAssembly assembly = book(Files.createDirectories(root.resolve("graph")));
        int line = ordinalOf(assembly, "and then says another on a second line.", 30);
        GraphHost host = new GraphHost();
        DocumentGraphView graph = onFx(() -> {
            DocumentGraphView g = new DocumentGraphView(host);
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(g.node()), 700, WINDOW_HEIGHT));
            stage.show();
            g.show(assembly);
            return g;
        });
        onFx(() -> {
            graph.placeLine(new LinePlace(line, LinePlace.MIDDLE), null);
            return null;
        });
        Optional<LinePlace> middle = await(graph, place -> place.ordinal() == line);
        System.out.println("[view-switch] Graph: line " + line + " put at the middle, read back as " + middle);
        assertTrue(middle.isPresent(), "the tree is laid out and says where the reader is");
        assertEquals(line, middle.get().ordinal(), "put at the middle, the line's row is the row at the middle");
        assertEquals(LinePlace.MIDDLE, middle.get().height(), 0.001, "with its top there");

        // put higher up, the line is not at the middle; selected, it is the place, at its own height
        onFx(() -> {
            graph.placeLine(new LinePlace(line, 0.3), null);
            return null;
        });
        host.selection = new LineSelection(line, line);
        Optional<LinePlace> selected = await(graph, place -> Math.abs(place.height() - 0.3) < 0.001);
        assertEquals(line, selected.orElseThrow().ordinal(), "a selection in view is the place");
        assertEquals(0.3, selected.get().height(), 0.001, "where its row stands");
        host.selection = new LineSelection(0, 0);
        assertNotEquals(0, onFx(() -> graph.linePlace().orElseThrow()).ordinal(), "and a selection out of view is not");
    }

    /** Asks the graph for the reader's place until the answer is the one looked for, a few seconds at most; the last answer. */
    private static Optional<LinePlace> await(DocumentGraphView graph, java.util.function.Predicate<LinePlace> looked) throws Exception {
        Optional<LinePlace> read = Optional.empty();
        for (int i = 0; i < 100 && (read.isEmpty() || !looked.test(read.get())); i++) {
            Thread.sleep(50);
            read = onFx(graph::linePlace);
        }
        return read;
    }

    // ── fixture ───────────────────────────────────────────────────────────────

    /** Shows the book's Reading view in a window and waits for it to settle. */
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
        assertTrue(onFx(surface::blockCount) > 80, "long enough to be built as it is read: " + onFx(surface::blockCount));
        return view;
    }

    /** Switches the view as the card does, carrying a place, and waits for the place to be put and the stack to settle. */
    private static void switchTo(DocumentSurfaceView view, DocumentSurface surface, DocumentSurfaceView.View to, LinePlace place) throws Exception {
        switchTo(view, surface, to, place, null);
    }

    /** As {@link #switchTo(DocumentSurfaceView, DocumentSurface, DocumentSurfaceView.View, LinePlace)}, telling the carrier the place is put, as the card does. */
    private static void switchTo(DocumentSurfaceView view, DocumentSurface surface, DocumentSurfaceView.View to, LinePlace place,
                                 ViewPlaces places) throws Exception {
        onFx(() -> {
            view.setView(to);
            return null;
        });
        place(view, surface, place, places);
    }

    /** Puts a place in the view shown and waits for it to be put and the stack to settle. */
    private static void place(DocumentSurfaceView view, DocumentSurface surface, LinePlace place) throws Exception {
        place(view, surface, place, null);
    }

    private static void place(DocumentSurfaceView view, DocumentSurface surface, LinePlace place, ViewPlaces places) throws Exception {
        CountDownLatch placed = new CountDownLatch(1);
        onFx(() -> {
            Runnable carried = places == null ? () -> { } : places.putting(place, view::linePlace);
            view.placeLine(place, () -> {
                carried.run();
                placed.countDown();
            });
            return null;
        });
        assertTrue(placed.await(30, TimeUnit.SECONDS), "the place is put in the " + onFx(view::view) + " view");
        settle(surface);
    }

    private static String words(DocumentAssembly assembly, int ordinal) {
        return assembly.lines().get(ordinal).text();
    }

    // ── diagnostics ───────────────────────────────────────────────────────────
    // Two tests of this class failed on TeamCity's agent (Reactor Test 395 to 397) and passed on the same
    // machine as a person, slowed down or with an empty home. These lines say what the agent lays out, so
    // the next run on the agent shows the difference. Take them out once it is found.

    /** What the toolkit and the machine give the test: screen, scale, fonts and the properties that pick them. */
    private static void environment() {
        try {
            String screen = onFx(() -> {
                javafx.stage.Screen primary = javafx.stage.Screen.getPrimary();
                return primary.getBounds() + " visual " + primary.getVisualBounds() + " dpi " + primary.getDpi()
                        + " outputScale " + primary.getOutputScaleX() + "x" + primary.getOutputScaleY();
            });
            List<String> families = onFx(javafx.scene.text.Font::getFamilies);
            String noto = families.stream().filter(f -> f.startsWith("Noto")).sorted().toList().toString();
            System.out.printf("[view-switch-diag] screen %s%n", screen);
            System.out.printf("[view-switch-diag] %d font families; Noto: %s; default font %s%n", families.size(), noto,
                    onFx(javafx.scene.text.Font::getDefault));
            for (String key : List.of("glass.platform", "monocle.platform", "headless.geometry", "prism.order", "prism.text",
                    "prism.lcdtext", "javafx.version", "java.version", "java.vm.version", "os.version", "user.name", "user.home",
                    "java.io.tmpdir", "file.encoding", "user.language", "user.country", "java.awt.headless")) {
                System.out.printf("[view-switch-diag] %s=%s%n", key, System.getProperty(key));
            }
            for (String key : List.of("LANG", "LC_ALL", "LC_CTYPE", "TMPDIR", "HOME", "DISPLAY")) {
                System.out.printf("[view-switch-diag] env %s=%s%n", key, System.getenv(key));
            }
        } catch (Exception e) {
            System.out.printf("[view-switch-diag] environment not read: %s%n", e);
        }
    }

    /**
     * Where the lines around one stand, how the surface is scrolled, the blocks around the top of the
     * viewport with their tops and heights, and the fonts the visible text is drawn in.
     */
    private static void diagnose(String label, DocumentSurfaceView view, DocumentSurface surface, int ordinal) {
        try {
            String report = onFx(() -> {
                StringBuilder out = new StringBuilder();
                out.append(String.format("[view-switch-diag] %s: view %s, window %.0fx%.0f, surface %.1fx%.1f, scroll %.6f, body %.1f, top block %d of %d%n",
                        label, view.view(), surface.getScene().getWindow().getWidth(), surface.getScene().getWindow().getHeight(),
                        surface.getWidth(), surface.getHeight(), surface.scrollPositionProperty().get(), surface.bodyHeight(),
                        surface.topBlockIndex(), surface.blockCount()));
                out.append("[view-switch-diag] ").append(label).append(": lines");
                for (int o = Math.max(0, ordinal - 6); o <= ordinal + 3; o++) {
                    out.append(String.format(" %d@%.4f", o, view.heightOf(o)));
                }
                out.append(String.format("; place read %s%n", view.linePlace().map(Object::toString).orElse("none")));
                int top = surface.topBlockIndex();
                out.append("[view-switch-diag] ").append(label).append(": blocks");
                for (int b = Math.max(0, top - 2); b < Math.min(surface.blockCount(), top + 10); b++) {
                    Node node = surface.block(b).stackNode();
                    out.append(String.format(" %d%s(y %.1f h %.1f)", b, surface.block(b).isRealized() ? "" : "*",
                            node.getBoundsInParent().getMinY(), node.getBoundsInParent().getHeight()));
                }
                out.append(" (* not built)\n");
                java.util.Map<String, Integer> fonts = new java.util.TreeMap<>();
                collectFonts(surface, fonts);
                out.append("[view-switch-diag] ").append(label).append(": fonts ").append(fonts).append('\n');
                return out.toString();
            });
            System.out.print(report);
        } catch (Exception e) {
            System.out.printf("[view-switch-diag] %s: not read: %s%n", label, e);
        }
    }

    /** Counts the fonts of the visible text runs under a node, by name and size. */
    private static void collectFonts(Node node, java.util.Map<String, Integer> fonts) {
        if (!node.isVisible()) {
            return;
        }
        if (node instanceof javafx.scene.text.Text text && !text.getText().isBlank()) {
            javafx.scene.text.Font font = text.getFont();
            fonts.merge(font.getName() + " " + font.getSize(), 1, Integer::sum);
        }
        if (node instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                collectFonts(child, fonts);
            }
        }
    }

    private static int ordinalOf(DocumentAssembly assembly, String text) {
        return ordinalOf(assembly, text, -1);
    }

    /** The ordinal of the first line that begins with the text, in the topic given (any topic for -1). */
    private static int ordinalOf(DocumentAssembly assembly, String text, int topic) {
        List<StoredLine> lines = assembly.lines();
        boolean inTopic = topic < 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).text();
            if (!inTopic && line.equals("= Topic " + topic)) {
                inTopic = true;
            }
            if (inTopic && line.startsWith(text)) {
                return i;
            }
        }
        throw new AssertionError("no line '" + text + "' in topic " + topic);
    }

    /** A book of {@link #TOPICS} included topics, committed and materialized, as the assembly the card would show. */
    private static DocumentAssembly book(Path dir) throws Exception {
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "author");
        git(dir, "config", "user.email", "author@example.test");
        Files.createDirectories(dir.resolve("topics"));
        String name = dir.getFileName().toString();
        StringBuilder book = new StringBuilder(":topic-id: " + name + "-book\n= A Book of Many Topics\n\nWhat the book is for.\n\n");
        for (int t = 0; t < TOPICS; t++) {
            StringBuilder topic = new StringBuilder(":topic-id: " + name + "-topic-" + t + "\n= Topic " + t + "\n\n");
            int paragraphs = t == 3 ? 90 : 8;
            for (int p = 0; p < paragraphs; p++) {
                topic.append("Paragraph ").append(p).append(" of topic ").append(t).append(" says one thing,\n")
                        .append("and then says another on a second line.\n\n");
            }
            topic.append(":keywords: ").append("a keyword that runs on, ".repeat(12)).append("\n");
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
        DocumentAssembly assembly = DocumentAssembly.of(document, "book.adoc",
                path -> GitDocumentMaterializer.load(GitDocumentMaterializer.documentAnchor(dir, path), true));
        assertEquals(TOPICS, assembly.children().size(), "every include is resolved");
        return assembly;
    }

    /** Waits for the window's own pulses to build what is near the viewport and for the blocks' places to stop moving. */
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

    /** The card as the Graph view sees it: a selection the test sets, no layers, nothing done. */
    private static final class GraphHost implements DocumentGraphView.Host {
        volatile LineSelection selection;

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
