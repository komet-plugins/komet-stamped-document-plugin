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

import dev.ikm.komet.framework.view.ObservableViewNoOverride;
import dev.ikm.komet.framework.view.ViewProperties;
import dev.ikm.komet.layout.context.KlContext;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import network.ike.komet.document.DocumentLists.Entry;
import network.ike.komet.document.DocumentLists.Kind;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The side panel and bookmarks on a whole IKE Document card in a window (KEC, 2026-12-04): the
 * toolbar's button opens the panel and the card remembers it; an entry goes to its line and marks
 * its block; a bookmark is listed, marked in the margin, stepped to, and shared as an anchor
 * written into its line.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SidePanelCardIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String READ_AT = "network.ike.komet.document.readAt.";

    @TempDir
    static Path root;

    private String home;
    private ViewProperties viewProperties;
    private KometPreferences windows;
    private final List<StampedDocumentCard> cards = new ArrayList<>();

    @BeforeAll
    void setup() throws Exception {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
        } catch (RuntimeException | Error noToolkit) {
            Assumptions.abort("no JavaFX toolkit here: " + noToolkit.getMessage());
        }
        Platform.setImplicitExit(false);                            // a test's window closes before the next one's opens
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createDirectories(root.resolve("home")).toString());   // no document library, no file of authors
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
        System.setProperty(VertexMaterializer.MODEL_PROPERTY, "vertex");
        viewProperties = onFx(() -> new ObservableViewNoOverride(Coordinates.View.DefaultView()).makeOverridableViewProperties());
        windows = KometPreferencesImpl.getConfigurationRootPreferences().node("side-panel-card-" + UUID.randomUUID());
    }

    @AfterEach
    void closeTheCards() throws Exception {
        settle();
        onFx(() -> {
            for (StampedDocumentCard card : cards) {
                card.knowledgeLayoutUnbind();
                card.fxObject().getScene().getWindow().hide();
            }
            return null;
        });
        cards.clear();
    }

    @AfterAll
    void teardown() {
        try {
            windows.removeNode();
        } catch (Exception neverWritten) {
            // a node never flushed has no folder to delete
        }
        System.clearProperty(VertexMaterializer.MODEL_PROPERTY);
        ModuleResidence.clear();
        EntityBoundaries.clear();
        HeadlessFx.hideWindows();                                  // no window may lay itself out against a stopped store
        PrimitiveData.stop();
        System.setProperty("user.home", home);
    }

    @Test
    void theButtonOpensThePanelAndAnEntryGoesToItsLine() throws Exception {
        Path dir = repository("contents");
        StampedDocumentCard card = open(dir);
        ToggleButton button = onFx(() -> (ToggleButton) card.fxObject().lookup("#stampedDocumentSidePanelButton"));
        onFx(() -> {
            button.fire();
            return null;
        });
        DocumentSidePanel panel = onFx(() -> card.sidePanel().orElseThrow());
        await("the panel stands in the card", () -> panel.getScene() != null);
        assertTrue(card.preferences().getBoolean("network.ike.komet.document.sidePanel", false), "the card remembers it is open");
        assertEquals(List.of("Introduction", "Results", "Discussion"),
                onFx(() -> panel.tree().getRoot().getChildren().stream().map(i -> words(i.getValue().text())).toList()));

        // Return on an entry goes to its line: the line is selected, and its block marked until a click
        int limits = ordinalOf(card, "=== Limits");
        onFx(() -> {
            TreeItem<Entry> item = panel.tree().getRoot().getChildren().getFirst().getChildren().getFirst();
            panel.tree().getSelectionModel().select(item);
            panel.tree().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("the heading's line is selected", () -> card.lineSelection().map(s -> s.min() == limits).orElse(false));
        await("its block is marked", () -> !card.fxObject().lookupAll(".stamped-document-shown").isEmpty());
        settle();
        Thread.sleep(300);                                          // the scroll's pulses, after which the view says what is read
        assertEquals("Limits", onFx(() -> words(panel.tree().getSelectionModel().getSelectedItem().getValue().text())),
                "the entry gone to stays selected once the view has settled, though the foot of the block above shows over it");

        // the button closes it again
        onFx(() -> {
            button.fire();
            return null;
        });
        await("the panel is gone", () -> panel.getScene() == null);
        assertFalse(card.preferences().getBoolean("network.ike.komet.document.sidePanel", true));
    }

    @Test
    void aBookmarkIsListedMarkedSteppedToAndShared() throws Exception {
        Path dir = repository("bookmarks");
        StampedDocumentCard card = open(dir);
        onFx(() -> {
            card.showSideList(Kind.BOOKMARKS);
            return null;
        });
        DocumentSidePanel panel = onFx(() -> card.sidePanel().orElseThrow());
        await("the panel stands in the card", () -> panel.getScene() != null);
        assertTrue(onFx(() -> ((Label) panel.lookup("#stampedDocumentSideEmpty")).getText()).startsWith("No bookmarks yet"));

        int twoYears = ordinalOf(card, "It ran for two years.");
        int last = ordinalOf(card, "The last paragraph.");
        assertTrue(onFx(() -> card.addBookmark(twoYears, twoYears, "Two years")));
        assertTrue(onFx(() -> card.addBookmark(last, last, "The end")));
        assertEquals(List.of("Two years", "The end"), onFx(() -> panel.tree().getRoot().getChildren().stream().map(i -> i.getValue().text()).toList()));
        assertEquals(2, onFx(() -> card.bookmarks().stream().filter(b -> !b.shared() && !b.gone()).count()));
        await("the margin marks the bookmarked line", () -> card.fxObject().lookupAll(".stamped-document-bookmark-mark").stream()
                .filter(Node::isVisible).count() == 2);

        // Next and Previous go from the selected line
        int opening = ordinalOf(card, "The opening paragraph.");
        assertTrue(onFx(() -> card.selectLines(opening + 1, opening + 1)), "a single document's line is its ordinal plus one");
        onFx(() -> {
            card.stepBookmark(true);
            return null;
        });
        assertEquals(twoYears, onFx(() -> card.lineSelection().orElseThrow().min()));
        onFx(() -> {
            card.stepBookmark(true);
            return null;
        });
        assertEquals(last, onFx(() -> card.lineSelection().orElseThrow().min()));
        onFx(() -> {
            card.stepBookmark(false);
            return null;
        });
        assertEquals(twoYears, onFx(() -> card.lineSelection().orElseThrow().min()));

        // a card opened again on the document has them: they are kept in its preferences by public ids
        assertTrue(card.preferences().node("bookmarks").node(onFx(() -> card.shown().orElseThrow().anchor().asUuidArray()[0].toString())).keys().length == 2);

        // shared: written into its line as an anchor, the local one forgotten, read back from the text
        DocumentBookmarks.Placed two = onFx(() -> card.bookmarks().getFirst());
        onFx(() -> {
            card.shareBookmark(two);
            return null;
        });
        await("the document is read again with the anchor in the line", () -> card.shown().orElseThrow().lines().stream()
                .anyMatch(l -> l.text().startsWith("[[two-years,Two years]]It ran for two years.")));
        await("the shared bookmark is listed in place of the local one", () -> card.bookmarks().stream()
                .anyMatch(b -> b.shared() && b.name().equals("Two years") && b.id().equals("two-years"))
                && card.bookmarks().stream().noneMatch(b -> !b.shared() && b.name().equals("Two years")));
        assertEquals(List.of("Two years", "The end"), onFx(() -> panel.tree().getRoot().getChildren().stream().map(i -> i.getValue().text()).toList()));
    }

    private static final String TEXT = """
            = %s
            :sectnums:

            The opening paragraph.

            == Introduction

            The study enrolled forty sites.
            It ran for two years.

            === Limits

            Only adults were enrolled.

            == Results

            Most sites did well.

            == Discussion

            The last paragraph.
            """;

    /** A heading's words, its number left out. */
    private static String words(String heading) {
        return heading.replaceFirst("^[\\d.]+\\s+", "");
    }

    private static int ordinalOf(StampedDocumentCard card, String start) throws Exception {
        List<StoredLine> lines = onFx(() -> card.shown().orElseThrow().lines());
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).text().startsWith(start)) {
                return i;
            }
        }
        throw new AssertionError("no line starts “" + start + "”");
    }

    // ── the card ──────────────────────────────────────────────────────────────

    /** A card in a shown window, on no document, in the Reading view. */
    private StampedDocumentCard card() throws Exception {
        StampedDocumentCard card = onFx(() -> {
            StampedDocumentCard made = (StampedDocumentCard) new StampedDocumentCard.Factory()
                    .createCard(windows.node("card-" + UUID.randomUUID()), UUID.randomUUID());
            made.preferences().put("network.ike.komet.document.view", "READING");
            Stage stage = new Stage();
            stage.setScene(new Scene((Parent) made.fxObject(), 1100, 800));
            stage.show();
            made.setSeedParentContext(KlContext.overView(made, viewProperties.nodeView(), "Test journal"));
            made.realize();
            return made;
        });
        cards.add(card);
        return card;
    }

    /** A card on the repository's document, which has the repository's name. */
    private StampedDocumentCard open(Path dir) throws Exception {
        StampedDocumentCard card = card();
        onFx(() -> {
            card.open(dir.resolve(dir.getFileName() + ".adoc"));
            return null;
        });
        await("the document is shown", () -> card.shown().isPresent() && status(card).startsWith("Materialized "));
        String key = READ_AT + onFx(() -> card.shown().orElseThrow().anchor().asUuidArray()[0]);
        String head = git(dir, "rev-parse", "HEAD");
        await("the card has seen where the repository stands", () -> {
            String read = card.preferences().get(key, "");
            return !read.isEmpty() && head.startsWith(read);
        });
        settle();
        return card;
    }

    private static String status(StampedDocumentCard card) {
        return ((Label) card.fxObject().lookup("#stampedDocumentStatus")).getText();
    }

    // ── git ───────────────────────────────────────────────────────────────────

    private int day;

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "reader");
        git(dir, "config", "user.email", "reader@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "core.hooksPath", "/dev/null");
        Files.writeString(dir.resolve(name + ".adoc"), ":topic-id: side-panel-card-" + name + "\n" + TEXT.formatted(name));
        git(dir, "add", name + ".adoc");
        git(dir, "commit", "-q", "--no-gpg-sign", "--date=2026-05-" + String.format("%02d", ++day) + "T12:00:00", "-m", "Add the " + name + " document");
        return dir;
    }

    private static String git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
        return out;
    }

    // ── JavaFX ────────────────────────────────────────────────────────────────

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!onFx(condition)) {
            if (System.nanoTime() > until) {
                throw new AssertionError("not so after 30 seconds: " + what + openSaying());
            }
            Thread.sleep(20);
        }
    }

    /** Lets what a card reads off the FX thread, and what it then shows and reads in turn, come to an end. */
    private static void settle() throws Exception {
        for (int i = 0; i < 6; i++) {
            assertTrue(ForkJoinPool.commonPool().awaitQuiescence(30, TimeUnit.SECONDS), "the card is still reading");
            onFx(() -> null);
        }
    }

    private static String openSaying() throws Exception {
        return onFx(() -> {
            StringBuilder said = new StringBuilder();
            for (Window window : Window.getWindows()) {
                if (window.getScene() != null && window.getScene().getRoot().lookup("#stampedDocumentStatus") instanceof Label status) {
                    said.append("; the card says: ").append(status.getText());
                }
            }
            return said.toString();
        });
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
