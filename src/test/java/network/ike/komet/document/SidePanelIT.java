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
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TreeItem;
import network.ike.komet.document.DocumentLists.Entry;
import network.ike.komet.document.DocumentLists.Kind;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.surface.BlockFactory;
import network.ike.komet.document.surface.DocumentBlock;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The side panel over a real document (KEC, 2026-12-04, "Yes, one side panel"): its contents,
 * tables and index as the document reads them, each going to its line in the Reading and the
 * Source views; a shared bookmark's anchor read from the text and drawn as nothing; the one-line
 * edit sharing writes; the margin's bookmark mark; the panel's filter and its following of the
 * reader.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SidePanelIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String TEXT = """
            :topic-id: side-panel
            = Side Panel
            :sectnums:

            The opening paragraph, before any section. indexterm:[Device]

            == Introduction

            [[scope,Scope of the study]]The study enrolled forty sites.
            It ran for two years. ((Hazard))

            === Limits

            Only adults were enrolled. indexterm:[Hazard, rupture]

            == Results

            .Outcomes by site
            |===
            | Site | Outcome
            | One | Good
            |===

            * The first finding
            * The second finding

            == Discussion

            The last paragraph.
            """;

    @TempDir
    Path root;

    /** What the view saved, as the card would save it: the block's lines as text. */
    private final List<String> saved = new ArrayList<>();
    /** The bookmarks the host names, by the nid of the line each begins on. */
    private final Map<Long, String> bookmarked = new HashMap<>();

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
    void theListsGoToTheirLinesAndABookmarkIsMarkedAndShared() throws Exception {
        DocumentAssembly assembly = materialized();
        List<StoredLine> lines = assembly.lines();
        int heading = ordinalOf(lines, "== Introduction");
        int limits = ordinalOf(lines, "=== Limits");
        int twoYears = ordinalOf(lines, "It ran for two years.");
        int adults = ordinalOf(lines, "Only adults were enrolled.");
        int anchored = ordinalOf(lines, "[[scope,Scope of the study]]");
        int tableRow = ordinalOf(lines, "| One | Good");
        bookmarked.put(lines.get(twoYears).nid(), "Two years");

        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = onFx(() -> {
            // shown in a window, where the surface builds its blocks' rows and fills their margins
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setScene(new javafx.scene.Scene(surface, 900, 700));
            stage.show();
            DocumentSurfaceView made = new DocumentSurfaceView(host(), surface);
            made.show(assembly);
            return made;
        });

        // Contents: the headings as the document numbers them, each going to its own line, Limits under Introduction
        List<Entry> contents = onFx(() -> DocumentLists.contents(view.panelHeadings()));
        assertEquals(List.of("Introduction", "Results", "Discussion"), contents.stream().map(e -> words(e.text())).toList(), "the top sections: " + contents);
        Entry introduction = contents.getFirst();
        assertTrue(introduction.text().startsWith("1"), "numbered, as :sectnums: asks: " + introduction.text());
        assertEquals(heading, introduction.first());
        assertEquals(List.of("Limits"), introduction.children().stream().map(e -> words(e.text())).toList());
        assertEquals(limits, introduction.children().getFirst().first());

        // Tables: the titled table by its numbered caption, going to its block
        List<DocumentLists.Captioned> tables = onFx(() -> view.panelCaptions(Captions.Kind.TABLE));
        assertEquals(1, tables.size());
        assertEquals("Table 1. Outcomes by site", tables.getFirst().text());
        assertTrue(lines.get(tables.getFirst().ordinal()).text().startsWith(".Outcomes") || lines.get(tables.getFirst().ordinal()).text().startsWith("|"),
                "the caption goes to its table: " + lines.get(tables.getFirst().ordinal()).text());
        assertEquals(List.of(), onFx(() -> view.panelCaptions(Captions.Kind.FIGURE)));

        // Index: every term, its subterm, and the sections they stand in
        List<Entry> index = onFx(() -> DocumentLists.index(view.panelIndexTerms()));
        assertEquals(List.of("Device", "Hazard"), index.stream().map(Entry::text).toList());
        Entry hazard = index.get(1);
        assertEquals("Introduction", hazard.note(), "the term alone stands in one section; its subterm in another");
        assertEquals(twoYears, hazard.first());
        assertEquals(List.of("rupture"), hazard.children().stream().map(Entry::text).toList());
        assertEquals("Limits", hazard.children().getLast().note());
        assertEquals(adults, hazard.children().getLast().first());

        // a shared bookmark is the anchor among its line's words, and the Reading view draws it as nothing
        List<DocumentBookmarks.Placed> placed = DocumentBookmarks.place(List.of(),
                lines.stream().map(l -> new DocumentBookmarks.Line(null, l.text())).toList());
        assertEquals(1, placed.size());
        assertEquals("Scope of the study", placed.getFirst().name());
        assertEquals(anchored, placed.getFirst().first());
        String study = onFx(() -> drawn(saying(blocks(surface), "The study enrolled forty sites.")));
        assertTrue(study.contains("The study enrolled forty sites."), study);
        assertFalse(study.contains("[[") || study.contains("Scope of the study"), "the anchor prints nothing: " + study);

        // the margin marks the line a bookmark begins on, and names it
        List<Label> marks = List.of();
        for (int i = 0; i < 100 && marks.isEmpty(); i++) {
            Thread.sleep(50);
            marks = onFx(() -> {
                List<Label> found = new ArrayList<>();
                for (int b = 0; b < surface.blockCount(); b++) {
                    surface.block(b).stackNode().lookupAll(".stamped-document-bookmark-mark").stream()
                            .filter(Node::isVisible).map(Label.class::cast).forEach(found::add);
                }
                return found;
            });
        }
        List<Label> shownMarks = marks;
        assertEquals(1, marks.size(), "one block holds a bookmarked line");
        assertEquals("Two years", onFx(() -> shownMarks.getFirst().getTooltip().getText()));

        // going to a line selects it, in the Reading view and in the Source view
        onFx(() -> {
            view.goTo(limits, limits);
            return null;
        });
        assertEquals(new LineSelection(limits, limits), onFx(() -> view.selection().orElseThrow()));
        onFx(() -> {
            view.setView(DocumentSurfaceView.View.SOURCE);
            view.goTo(adults, adults);
            return null;
        });
        assertEquals(new LineSelection(adults, adults), onFx(() -> view.selection().orElseThrow()));
        assertEquals("Limits", onFx(() -> view.sectionAt(adults)));
        assertEquals("Only adults were enrolled.", onFx(() -> view.wordsAt(adults)), "the index term prints nothing");
        onFx(() -> {
            view.setView(DocumentSurfaceView.View.READING);
            return null;
        });

        // sharing writes the anchor into the line, as an edit of its block; a table's row is not a line it can take
        boolean wrote = onFx(() -> view.editLine(adults, text -> DocumentBookmarks.anchored(text, "adults", "Adults only")));
        assertTrue(wrote);
        assertEquals(1, saved.size());
        assertTrue(saved.getFirst().contains("[[adults,Adults only]]Only adults were enrolled. indexterm:[Hazard, rupture]"), saved.getFirst());
        assertFalse(onFx(() -> view.editLine(tableRow, text -> text + "!")), "a table row's cell is edited with Edit block");
        assertEquals(1, saved.size());
    }

    @Test
    void thePanelListsFiltersAndFollowsTheReader() throws Exception {
        DocumentAssembly assembly = materialized();
        List<StoredLine> lines = assembly.lines();
        int limits = ordinalOf(lines, "=== Limits");
        DocumentSurface surface = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        DocumentSurfaceView view = onFx(() -> {
            DocumentSurfaceView made = new DocumentSurfaceView(host(), surface);
            made.show(assembly);
            return made;
        });
        List<Entry> gone = new ArrayList<>();
        DocumentSidePanel panel = onFx(() -> new DocumentSidePanel(new DocumentSidePanel.Host() {
            @Override
            public List<Entry> entries(Kind kind) {
                return switch (kind) {
                    case CONTENTS -> DocumentLists.contents(view.panelHeadings());
                    case FIGURES -> DocumentLists.captions(view.panelCaptions(Captions.Kind.FIGURE));
                    case TABLES -> DocumentLists.captions(view.panelCaptions(Captions.Kind.TABLE));
                    case INDEX -> DocumentLists.index(view.panelIndexTerms());
                    case BOOKMARKS -> List.of();
                };
            }

            @Override
            public void goTo(Entry entry) {
                gone.add(entry);
            }

            @Override
            public void stepBookmark(boolean forward) {
            }

            @Override
            public void renameBookmark(DocumentBookmarks.Placed bookmark) {
            }

            @Override
            public void shareBookmark(DocumentBookmarks.Placed bookmark) {
            }

            @Override
            public void moveBookmark(DocumentBookmarks.Placed bookmark) {
            }

            @Override
            public void removeBookmark(DocumentBookmarks.Placed bookmark) {
            }

            @Override
            public boolean hasSelection() {
                return false;
            }

            @Override
            public void listChosen(Kind kind) {
            }

            @Override
            public void widthChosen(double width) {
            }
        }, Kind.CONTENTS, 0));

        assertEquals(List.of("Introduction", "Results", "Discussion"),
                onFx(() -> panel.tree().getRoot().getChildren().stream().map(i -> words(i.getValue().text())).toList()));
        // following the reader selects the section being read, opened to it, and goes nowhere
        onFx(() -> {
            panel.readingAt(limits + 2);
            return null;
        });
        assertEquals("Limits", onFx(() -> words(panel.tree().getSelectionModel().getSelectedItem().getValue().text())));
        assertTrue(gone.isEmpty(), "following the reader is not a click");

        // the index, filtered to a subterm, keeps the term that leads to it
        onFx(() -> {
            panel.choose(Kind.INDEX);
            panel.filter().setText("rupt");
            return null;
        });
        TreeItem<Entry> term = onFx(() -> panel.tree().getRoot().getChildren().getFirst());
        assertEquals("Hazard", term.getValue().text());
        assertEquals(List.of("rupture"), onFx(() -> term.getChildren().stream().map(i -> i.getValue().text()).toList()));
        assertTrue(onFx(term::isExpanded), "a filtered list stands open");

        // an empty list says what would fill it
        onFx(() -> {
            panel.filter().setText("");
            panel.choose(Kind.FIGURES);
            return null;
        });
        String said = onFx(() -> ((Label) panel.lookup("#stampedDocumentSideEmpty")).getText());
        assertTrue(said.startsWith("The document has no figures"), said);
    }

    /** The document, committed and materialized, as the assembly the card would show. */
    private DocumentAssembly materialized() throws Exception {
        Path dir = Files.createTempDirectory(root, "side-panel");
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "author");
        git(dir, "config", "user.email", "author@example.test");
        Path file = dir.resolve("side-panel.adoc");
        Files.writeString(file, TEXT.replace("side-panel\n", dir.getFileName() + "\n"));
        git(dir, "add", "side-panel.adoc");
        git(dir, "commit", "-q", "--no-gpg-sign", "--date", "2026-12-04T10:00:00", "-m", "The document");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        StoredDocument document = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        return DocumentAssembly.single(document, "side-panel.adoc");
    }

    /** A heading's words, its number left out. */
    private static String words(String heading) {
        return heading.replaceFirst("^[\\d.]+\\s+", "");
    }

    private static int ordinalOf(List<StoredLine> lines, String start) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).text().startsWith(start)) {
                return i;
            }
        }
        throw new AssertionError("no line starts “" + start + "”");
    }

    private static List<DocumentBlock> blocks(DocumentSurface surface) {
        List<DocumentBlock> blocks = new ArrayList<>();
        for (int i = 0; i < surface.blockCount(); i++) {
            blocks.add(surface.block(i));
        }
        return blocks;
    }

    /** What a block draws: its control's text, not its source. */
    private static String drawn(DocumentBlock block) {
        jfx.incubator.scene.control.richtext.RichTextArea area = block.richText();
        StringBuilder text = new StringBuilder();
        for (int p = 0; area != null && p < area.getParagraphCount(); p++) {
            text.append(area.getPlainText(p)).append('\n');
        }
        return text.toString();
    }

    private static DocumentBlock saying(List<DocumentBlock> blocks, String words) {
        return blocks.stream().filter(block -> block.plainText().contains(words)).findFirst()
                .orElseThrow(() -> new AssertionError("no block says “" + words + "”"));
    }

    private DocumentSurfaceView.Host host() {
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
                saved.add(text);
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

            @Override
            public Map<Long, String> bookmarkedLines() {
                return bookmarked;
            }
        };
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
