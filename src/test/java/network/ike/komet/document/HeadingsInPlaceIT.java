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
import dev.ikm.komet.framework.view.ObservableViewNoOverride;
import dev.ikm.komet.framework.view.ViewProperties;
import dev.ikm.komet.layout.context.KlContext;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.SelectionSegment;
import jfx.incubator.scene.control.richtext.TextPos;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Headings made and moved where the document is read (IKE-Network/ike-issues#1307), on a whole
 * IKE Document card in a window: a paragraph, or a sentence of one, made a section; a heading
 * given another level, alone or with its subsections by Raise level and Lower level and their
 * keys; a heading made a paragraph again; a section begun by Insert; and a heading typed in as a
 * paragraph is. Each is a pending edit, which Undo takes back.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HeadingsInPlaceIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String READ_AT = "network.ike.komet.document.readAt.";

    private static final String TEXT = """
            = %s

            The opening paragraph.

            A second paragraph, with *bold* words
            on two lines.

            == A section

            Words of the section.

            === A subsection

            Words of the subsection.

            == Another section

            The last paragraph.
            """;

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
        viewProperties = onFx(() -> new ObservableViewNoOverride(Coordinates.View.DefaultView()).makeOverridableViewProperties());
        windows = KometPreferencesImpl.getConfigurationRootPreferences().node("headings-in-place-" + UUID.randomUUID());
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
        ModuleResidence.clear();
        EntityBoundaries.clear();
        HeadlessFx.hideWindows();                                  // no window may lay itself out against a stopped store
        PrimitiveData.stop();
        System.setProperty("user.home", home);
    }

    @Test
    void aParagraphIsMadeASectionAndUndoMakesItAParagraphAgain() throws Exception {
        StampedDocumentCard card = open(repository("made"));
        DocumentSurfaceView surface = card.surfaceView();
        List<String> committed = source(card);
        RichTextArea opening = text(card, "The opening paragraph.");
        caret(opening, 4);
        assertEquals(0, (int) onFx(surface::blockLevel), "the caret is in a paragraph");

        // a subsection straight under the title skips a level, and is refused with its reason
        onFx(() -> {
            surface.makeBlock(2);
            return null;
        });
        await("the level that skips one is refused", () -> status(card).contains("straight under the document's title"));
        assertEquals(committed, source(card));

        onFx(() -> {
            surface.makeBlock(1);
            return null;
        });
        await("the paragraph is a section", () -> source(card).contains("== The opening paragraph."));
        settle();
        RichTextArea heading = text(card, "The opening paragraph.");
        await("the heading has the keyboard", heading::isFocused);
        assertEquals(1, (int) onFx(surface::blockLevel), "the caret is in a section's heading");
        assertTrue(onFx(() -> pendingEdit(card)), "the change is a pending edit");
        Block section = DocumentEditor.structural(design.knowledge.stamp.adoc.dialect.IkeDialectParser.parse(source(card))).stream()
                .filter(b -> b.kind() == Block.Kind.SECTION && b.title().equals("The opening paragraph.")).findFirst().orElseThrow();
        assertEquals(1, section.children().size(), "it contains the paragraph after it, up to the next section");

        undo(card, heading);
        await("Undo makes it a paragraph again", () -> source(card).equals(committed));
        settle();
        assertFalse(onFx(() -> pendingEdit(card)), "and the text is as committed, so nothing is pending");
    }

    @Test
    void aSentenceSelectedBecomesTheHeadingAndTheWordsBeforeItStayAParagraph() throws Exception {
        StampedDocumentCard card = open(repository("sentence"));
        DocumentSurfaceView surface = card.surfaceView();
        assertTrue(onFx(() -> surface.selectWords("on two lines.", 0)));
        assertEquals(0, (int) onFx(surface::blockLevel));
        onFx(() -> {
            surface.makeBlock(1);
            return null;
        });
        await("the words selected are a section's heading", () -> source(card).contains("== on two lines."));
        settle();
        List<String> now = source(card);
        int at = now.indexOf("== on two lines.");
        assertEquals(List.of("A second paragraph, with *bold* words", "", "== on two lines.", ""), now.subList(at - 2, at + 2),
                "the words before them are a paragraph still");
        text(card, "A second paragraph, with bold words");
        text(card, "on two lines.");
    }

    @Test
    void aHeadingIsTypedInAndMovedALevelWithItsSubsectionsByItsKeys() throws Exception {
        StampedDocumentCard card = open(repository("levels"));
        DocumentSurfaceView surface = card.surfaceView();
        RichTextArea heading = text(card, "A subsection");
        assertTrue(onFx(heading::isEditable), "a heading of the Reading view is typed in where it stands");
        caret(heading, "A subsection".length());
        type(heading, " typed");
        await("the words typed in the heading are its source", () -> source(card).contains("=== A subsection typed"));
        settle();
        assertEquals(2, (int) onFx(surface::blockLevel));

        // raised with its key, the subsection is a section; lowered again, a subsection
        RichTextArea typed = text(card, "A subsection typed");
        level(typed, false);
        await("Raise level makes it a section", () -> source(card).contains("== A subsection typed"));
        settle();
        level(text(card, "A subsection typed"), true);
        await("Lower level makes it a subsection again", () -> source(card).contains("=== A subsection typed"));
        settle();

        // a section is lowered with the subsection it contains
        RichTextArea section = text(card, "A section");
        caret(section, 0);
        level(section, true);
        await("the first section is not lowered under the title", () -> status(card).contains("straight under the document's title"));
        RichTextArea another = text(card, "Another section");
        caret(another, 0);
        level(another, true);
        await("the last section is lowered under the one before it", () -> source(card).contains("=== Another section"));
        settle();
        caret(text(card, "A subsection typed"), 0);
        onFx(() -> {
            surface.makeBlock(0);
            return null;
        });
        await("a heading is made a paragraph again", () -> source(card).contains("A subsection typed") && !source(card).contains("=== A subsection typed"));
        settle();
        assertEquals(0, (int) onFx(surface::blockLevel));
    }

    @Test
    void insertBeginsASectionWhoseWordsAreTypedOverItsPlaceholder() throws Exception {
        StampedDocumentCard card = open(repository("begun"));
        DocumentSurfaceView surface = card.surfaceView();
        caret(text(card, "Words of the subsection."), 3);
        onFx(() -> {
            surface.insertSection();
            return null;
        });
        await("a heading is begun after the block", () -> source(card).contains("=== Heading"));
        settle();
        List<String> now = source(card);
        int at = now.indexOf("=== Heading");
        assertEquals(List.of("Words of the subsection.", "", "=== Heading", "", "== Another section"), now.subList(at - 2, at + 3),
                "at the level of the section the block is in");
        RichTextArea begun = text(card, "Heading");
        await("the new heading has the keyboard", begun::isFocused);
        assertEquals("Heading", onFx(() -> {
            SelectionSegment selection = begun.getSelection();
            return begun.getPlainText(0).substring(selection.getMin().offset(), selection.getMax().offset());
        }), "with its placeholder selected");
        type(begun, "F");
        type(begun, "indings");
        await("the words typed are the heading's", () -> source(card).contains("=== Findings"));
        settle();
        press(text(card, "Findings"), KeyCode.ENTER);
        await("Enter at its end begins a paragraph under it", () -> {
            List<String> lines = source(card);
            int heading = lines.indexOf("=== Findings");
            return heading >= 0 && lines.get(heading + 2).equals(DocumentInserts.PLACEHOLDER);
        });
    }

    /** Raise level or Lower level by its key, pressed in a text that has the keyboard. */
    private static void level(RichTextArea text, boolean lower) throws Exception {
        onFx(() -> {
            KeyCode arrow = lower ? KeyCode.RIGHT : KeyCode.LEFT;
            javafx.scene.input.KeyCombination key = lower ? DocumentSurfaceView.LOWER_LEVEL : DocumentSurfaceView.RAISE_LEVEL;
            KeyEvent mac = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", arrow, false, true, false, true);
            KeyEvent other = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", arrow, true, false, true, false);
            assertTrue(key.match(mac) || key.match(other), "the key is one of the two the platforms have");
            text.fireEvent(key.match(mac) ? mac : other);
            return null;
        });
    }

    private static List<RichTextArea> texts(StampedDocumentCard card) {
        List<RichTextArea> texts = new ArrayList<>();
        card.fxObject().lookupAll(".rich-text-area").forEach(node -> {
            if (node instanceof RichTextArea text && text.getModel() instanceof LineRunModel && text.getParagraphCount() == 1) {
                texts.add(text);
            }
        });
        return texts;
    }

    /** The text of the Reading view that reads as the words given. */
    private static RichTextArea text(StampedDocumentCard card, String words) throws Exception {
        return onFx(() -> {
            List<RichTextArea> found = texts(card).stream().filter(t -> t.getPlainText(0).equals(words)).toList();
            assertEquals(1, found.size(), "one text reads “" + words + "”: " + texts(card).stream().map(t -> t.getPlainText(0)).toList());
            return found.getFirst();
        });
    }

    /** Puts the caret in a text and gives it the keyboard, as a click does. */
    private static void caret(RichTextArea text, int at) throws Exception {
        onFx(() -> {
            text.requestFocus();
            text.select(TextPos.ofLeading(0, at));
            return null;
        });
        onFx(() -> null);
        assertTrue(onFx(text::isFocused), "the text has the keyboard");
    }

    private static int caretOf(RichTextArea text) throws Exception {
        return onFx(() -> {
            SelectionSegment selection = text.getSelection();
            assertTrue(selection != null && selection.isCollapsed(), "the caret stands at one place: " + selection);
            return selection.getCaret().offset();
        });
    }

    private static void type(RichTextArea text, String typed) throws Exception {
        for (int i = 0; i < typed.length(); i++) {
            String key = typed.substring(i, i + 1);
            onFx(() -> {
                text.fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, key, key, KeyCode.UNDEFINED, false, false, false, false));
                return null;
            });
        }
    }

    private static void press(RichTextArea text, KeyCode code) throws Exception {
        onFx(() -> {
            text.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            text.fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
            return null;
        });
    }

    /** Undo by its key, pressed in a text that has the keyboard. */
    private static void undo(StampedDocumentCard card, RichTextArea text) throws Exception {
        onFx(() -> {
            KeyEvent meta = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, false, false, true);
            KeyEvent key = meta.isShortcutDown() ? meta : new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, true, false, false);
            assertTrue(key.isShortcutDown(), "the platform's shortcut key is down");
            text.fireEvent(key);
            return null;
        });
    }

    /** The document's text as it stands in the knowledge base, the pending edit in it. */
    private static List<String> source(StampedDocumentCard card) throws Exception {
        PublicId anchor = onFx(() -> card.shown().orElseThrow().anchor());
        return GitDocumentExporter.export(anchor, true).map(GitDocumentExporter.Exported::lines).orElseThrow();
    }

    private static boolean pendingEdit(StampedDocumentCard card) {
        return DocumentEditor.pending(card.shown().orElseThrow().anchor()).isPresent();
    }

    // ── the card ──────────────────────────────────────────────────────────────

    /** A card in a shown window, on no document, in the Reading view. */
    private StampedDocumentCard card() throws Exception {
        StampedDocumentCard card = onFx(() -> {
            StampedDocumentCard made = (StampedDocumentCard) new StampedDocumentCard.Factory()
                    .createCard(windows.node("card-" + UUID.randomUUID()), UUID.randomUUID());
            made.preferences().put("network.ike.komet.document.view", "READING");
            Stage stage = new Stage();
            stage.setScene(new Scene((Parent) made.fxObject(), 1100, 900));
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

    // ── git ────────────────────────────────────────────────────────────────

    private int day;

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "writer");
        git(dir, "config", "user.email", "writer@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "core.hooksPath", "/dev/null");
        Files.writeString(dir.resolve(name + ".adoc"), ":topic-id: headings-in-place-" + name + "\n" + TEXT.formatted(name));
        git(dir, "add", name + ".adoc");
        git(dir, "commit", "-q", "--no-gpg-sign", "--date=2026-06-" + String.format("%02d", ++day) + "T12:00:00", "-m", "Add the " + name + " document");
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

    // ── JavaFX ───────────────────────────────────────────────────────────────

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
