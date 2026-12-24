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
 * Typing where the document is read, on a whole IKE Document card in a window: keys typed in a
 * paragraph, a list item or an admonition of the Reading view change the block's source, which is
 * saved as the person's pending edit when they rest; Enter begins a paragraph and Backspace at the
 * start joins two; and Undo and Redo take an edit back and make it again, whatever made it.
 *
 * <p>The keys are key events fired at the text that has the keyboard, which is how a key reaches it.
 * What a headless screen cannot show is that a pointer's click puts the caret there: the caret is
 * put by the text's own selection, as a click puts it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TypingInPlaceIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String READ_AT = "network.ike.komet.document.readAt.";

    private static final String TEXT = """
            = %s

            The opening paragraph.

            A second paragraph, with *bold* words
            on two lines.

            * The first item
            * The second item

            NOTE: Keep it short.

            == A section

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
        windows = KometPreferencesImpl.getConfigurationRootPreferences().node("typing-in-place-" + UUID.randomUUID());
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
    void wordsTypedInAParagraphAreItsSourceAndSavedWhenThePersonRests() throws Exception {
        StampedDocumentCard card = open(repository("words"));
        RichTextArea text = text(card, "The opening paragraph.");
        assertTrue(onFx(text::isEditable), "a paragraph of the Reading view is typed in where it stands");
        caret(text, "The opening ".length());
        type(text, "first ");
        assertEquals("The opening first paragraph.", onFx(() -> text.getPlainText(0)), "each key shows at once");
        assertEquals("The opening first ".length(), caretOf(text));
        assertFalse(source(card).contains("The opening first paragraph."), "nothing is saved while the person types");

        await("the words are saved as a pending edit once the person rests", () -> source(card).contains("The opening first paragraph."));
        settle();
        assertSame(text, text(card, "The opening first paragraph."), "the document is read again around the text typed in: it is the same control");
        assertEquals("The opening first ".length(), caretOf(text), "the caret stays where it stood");
        assertTrue(onFx(text::isFocused), "and the text keeps the keyboard");
        assertTrue(onFx(() -> pendingEdit(card)), "the edit is pending, to be saved to the file and committed as any other");

        // keys typed on, across a save that is on its way, are all kept
        type(text, "very ");
        await("the next words are saved", () -> source(card).contains("The opening first very paragraph."));
        type(text, "short ");
        settle();
        type(text, "and plain ");
        await("words typed while a save was read back are saved in their turn",
                () -> source(card).contains("The opening first very short and plain paragraph."));
        settle();
        assertEquals("The opening first very short and plain paragraph.", onFx(() -> text.getPlainText(0)));
        assertEquals("The opening first very short and plain ".length(), caretOf(text));

        // Backspace and Delete take characters out of the source
        press(text, KeyCode.BACK_SPACE);
        press(text, KeyCode.BACK_SPACE);
        assertEquals("The opening first very short and plaiparagraph.", onFx(() -> text.getPlainText(0)));
        type(text, "n ");
        await("the source has the text as it stands", () -> source(card).contains("The opening first very short and plain paragraph."));
    }

    @Test
    void marksStayAroundTheirWordsAndAMarkersCharacterIsTypedAsItself() throws Exception {
        StampedDocumentCard card = open(repository("marks"));
        RichTextArea text = text(card, "A second paragraph, with bold words on two lines.");
        caret(text, "A second paragraph, with bold".length());
        type(text, "er");
        caret(text, "A second paragraph, with bolder words on two".length());
        type(text, " *");
        type(text, "short* ");
        await("the words are saved", () -> source(card).stream().anyMatch(line -> line.startsWith("on two")) && pendingEdit(card));
        settle();
        List<String> source = source(card);
        assertTrue(source.contains("A second paragraph, with *bolder* words"), "typing at the end of marked words goes on in the mark: " + source);
        assertEquals("A second paragraph, with bolder words on two *short* lines.", onFx(() -> text.getPlainText(0)),
                "stars typed are stars, not a mark: " + source);
        String second = source.stream().filter(line -> line.startsWith("on two")).findFirst().orElseThrow();
        assertFalse(second.equals("on two *short* lines."), "the source is written so that it reads as typed: " + second);
    }

    @Test
    void aListItemAndAnAdmonitionAreTypedInPastTheirMarkerAndLabel() throws Exception {
        StampedDocumentCard card = open(repository("kinds"));
        RichTextArea item = onFx(() -> texts(card).stream().filter(t -> t.getPlainText(0).endsWith("The first item")).findFirst().orElseThrow());
        String marker = onFx(() -> item.getPlainText(0)).replace("The first item", "");
        caret(item, 0);
        type(item, "Now: ");
        assertEquals(marker + "Now: The first item", onFx(() -> item.getPlainText(0)), "typed before the marker, the words begin the item");
        press(item, KeyCode.HOME);
        RichTextArea note = onFx(() -> texts(card).stream().filter(t -> t.getPlainText(0).endsWith("Keep it short.")).findFirst().orElseThrow());
        String label = onFx(() -> note.getPlainText(0)).replace("Keep it short.", "");
        caret(note, onFx(() -> note.getPlainText(0)).length());
        type(note, " Always.");
        await("both blocks are saved", () -> source(card).contains("* Now: The first item") && source(card).contains("NOTE: Keep it short. Always."));
        settle();
        assertEquals(label + "Keep it short. Always.", onFx(() -> note.getPlainText(0)));
        assertEquals(marker + "Now: The first item", onFx(() -> item.getPlainText(0)));
    }

    @Test
    void undoTakesAnEditBackAndRedoMakesItAgain() throws Exception {
        StampedDocumentCard card = open(repository("undo"));
        List<String> committed = source(card);
        RichTextArea opening = text(card, "The opening paragraph.");
        caret(opening, "The opening".length());
        type(opening, " first");
        await("the first edit is saved", () -> source(card).contains("The opening first paragraph."));
        settle();
        List<String> first = source(card);

        RichTextArea last = text(card, "The last paragraph.");
        caret(last, "The last".length());
        type(last, " and final");
        await("the second edit is saved", () -> source(card).contains("The last and final paragraph."));
        settle();
        List<String> second = source(card);

        undo(card, last);
        await("Undo takes the second edit back", () -> source(card).equals(first));
        settle();
        assertEquals("The last paragraph.", onFx(() -> text(card, "The last paragraph.").getPlainText(0)));
        onFx(() -> {
            card.undoEdit();
            return null;
        });
        await("and then the first", () -> source(card).equals(committed));
        settle();
        assertFalse(onFx(() -> pendingEdit(card)), "with every edit taken back nothing is pending: there is nothing to commit");
        onFx(() -> {
            card.undoEdit();
            return null;
        });
        settle();
        assertTrue(status(card).startsWith("Nothing to undo"), status(card));
        assertEquals(committed, source(card));

        onFx(() -> {
            card.redoEdit();
            return null;
        });
        await("Redo makes the first edit again", () -> source(card).equals(first));
        settle();
        onFx(() -> {
            card.redoEdit();
            return null;
        });
        await("and the second", () -> source(card).equals(second));
        settle();
        assertEquals("The last and final paragraph.", onFx(() -> text(card, "The last and final paragraph.").getPlainText(0)));

        // an edit made after an Undo leaves nothing to redo
        onFx(() -> {
            card.undoEdit();
            return null;
        });
        await("the second edit is taken back", () -> source(card).equals(first));
        settle();
        RichTextArea again = text(card, "The opening first paragraph.");
        caret(again, 0);
        type(again, "Now ");
        await("the new edit is saved", () -> source(card).contains("Now The opening first paragraph."));
        settle();
        onFx(() -> {
            card.redoEdit();
            return null;
        });
        settle();
        assertTrue(status(card).startsWith("Nothing to redo"), status(card));
        assertTrue(source(card).contains("Now The opening first paragraph.") && source(card).contains("The last paragraph."), source(card).toString());
    }

    @Test
    void savedAtOnceTheWordsTypedAreInTheFileAndUndoPutsTheFileBackToo() throws Exception {
        boolean breaks = DocumentLineBreaks.onSave();
        DocumentLineBreaks.setOnSave(false);                       // Save writes the text as typed: this is about the file, not the form
        try {
            StampedDocumentCard card = open(repository("saved"));
            Path file = onFx(card::repoRoot).resolve("saved.adoc");
            List<String> committed = source(card);
            assertEquals(committed, Files.readAllLines(file));
            RichTextArea last = text(card, "The last paragraph.");
            caret(last, "The last".length());
            type(last, " and final");
            onFx(() -> {
                card.savePending();                                // at once, before the person has rested
                return null;
            });
            await("the file has the words typed a moment before Save", () -> Files.readAllLines(file).contains("The last and final paragraph."));
            settle();
            assertTrue(onFx(() -> pendingEdit(card)), "saved to its file, the edit is still pending until it is committed");

            onFx(() -> {
                card.undoEdit();
                return null;
            });
            await("Undo takes the edit back", () -> source(card).equals(committed));
            settle();
            assertFalse(onFx(() -> pendingEdit(card)), "with every edit taken back nothing is pending: there is nothing to commit");
            assertEquals(committed, Files.readAllLines(file), "and the file reads as committed, as after Discard");
            assertFalse(onFx(() -> card.fxObject().lookup("#stampedDocumentPendingBar").isVisible()), "the bar that offers Commit is gone");

            onFx(() -> {
                card.redoEdit();
                return null;
            });
            await("Redo makes the edit again", () -> source(card).contains("The last and final paragraph."));
            settle();
            assertTrue(onFx(() -> pendingEdit(card)), "and it is pending again");
        } finally {
            DocumentLineBreaks.setOnSave(breaks);
        }
    }

    @Test
    void wordsTypedAMomentBeforeTheCardClosesOrKometQuitsAreSaved() throws Exception {
        StampedDocumentCard card = open(repository("closing"));
        PublicId anchor = onFx(() -> card.shown().orElseThrow().anchor());
        RichTextArea last = text(card, "The last paragraph.");
        caret(last, "The last".length());
        type(last, " and final");
        new DocumentFilesLifecycle().beforeShutdown();             // as Komet quits, called off the application thread
        assertTrue(GitDocumentExporter.export(anchor, true).map(GitDocumentExporter.Exported::lines).orElseThrow()
                .contains("The last and final paragraph."), "the words are in the edit that quitting saves, with no wait");
        assertTrue(Files.readAllLines(onFx(card::repoRoot).resolve("closing.adoc")).stream().anyMatch(line -> line.contains("and final")),
                "and in the file");

        type(last, " one");
        onFx(() -> {
            card.knowledgeLayoutUnbind();                           // the card closes with the words just typed
            card.fxObject().getScene().getWindow().hide();
            return null;
        });
        cards.remove(card);
        assertTrue(GitDocumentExporter.export(anchor, true).map(GitDocumentExporter.Exported::lines).orElseThrow()
                .contains("The last and final one paragraph."), "words typed a moment before the card closed are saved too");
    }

    @Test
    void enterBeginsAParagraphAndBackspaceAtTheStartJoinsTwo() throws Exception {
        StampedDocumentCard card = open(repository("paragraphs"));
        List<String> committed = source(card);
        RichTextArea opening = text(card, "The opening paragraph.");
        caret(opening, "The opening ".length());
        press(opening, KeyCode.ENTER);
        await("the paragraph is parted where the caret stood", () -> {
            List<String> now = source(card);
            int at = now.indexOf("The opening");
            return at >= 0 && now.get(at + 1).isEmpty() && now.get(at + 2).equals("paragraph.");
        });
        settle();
        RichTextArea second = text(card, "paragraph.");
        await("the new paragraph has the keyboard", () -> second.isFocused());
        assertEquals(0, caretOf(second), "with the caret before its first word");

        type(second, "A new ");
        await("words typed in the new paragraph are saved", () -> source(card).contains("A new paragraph."));
        settle();

        // Backspace at the start joins it to the paragraph before
        RichTextArea joined = text(card, "A new paragraph.");
        caret(joined, 0);
        press(joined, KeyCode.BACK_SPACE);
        await("the two are one paragraph again", () -> {
            List<String> now = source(card);
            int at = now.indexOf("The opening");
            return at >= 0 && now.get(at + 1).equals("A new paragraph.") && now.stream().filter(String::isEmpty).count() == committed.stream().filter(String::isEmpty).count();
        });
        settle();
        RichTextArea one = text(card, "The opening A new paragraph.");
        await("the joined paragraph has the keyboard", () -> one.isFocused());
        assertEquals("The opening ".length(), caretOf(one), "with the caret where the two met");

        // Enter at the end begins a new paragraph, its placeholder selected to be typed over
        caret(one, "The opening A new paragraph.".length());
        press(one, KeyCode.ENTER);
        await("a paragraph is added after it", () -> source(card).contains(DocumentInserts.PLACEHOLDER));
        settle();
        RichTextArea added = text(card, DocumentInserts.PLACEHOLDER);
        await("the added paragraph has the keyboard", () -> added.isFocused());
        SelectionSegment selected = onFx(added::getSelection);
        assertEquals(DocumentInserts.PLACEHOLDER.length(), Math.abs(selected.getCaret().offset() - selected.getAnchor().offset()), "its placeholder is selected");
        type(added, "More.");
        await("what is typed takes the placeholder's place", () -> source(card).contains("More.") && !source(card).contains(DocumentInserts.PLACEHOLDER));
        settle();

        // a block left without words is removed by Backspace
        RichTextArea more = text(card, "More.");
        onFx(() -> {
            more.requestFocus();
            more.select(TextPos.ofLeading(0, 0), TextPos.ofLeading(0, 5));
            return null;
        });
        press(more, KeyCode.BACK_SPACE);
        assertEquals("", onFx(() -> more.getPlainText(0)).strip());
        press(more, KeyCode.BACK_SPACE);
        await("the empty block is gone", () -> !source(card).contains("More.") && source(card).contains("A new paragraph.")
                && source(card).stream().filter(String::isEmpty).count() == committed.stream().filter(String::isEmpty).count());
        settle();
        assertTrue(onFx(() -> texts(card).stream().noneMatch(t -> t.getPlainText(0).isBlank())), "no empty text is left in the view");

        // every one of these is taken back by Undo, down to the document as committed
        for (int i = 0; i < 12 && !source(card).equals(committed); i++) {
            List<String> before = source(card);
            onFx(() -> {
                card.undoEdit();
                return null;
            });
            await("Undo changes the document", () -> !source(card).equals(before) || status(card).startsWith("Nothing to undo"));
            settle();
        }
        assertEquals(committed, source(card), "Undo, pressed until nothing is left, gives the committed text back");
    }

    @Test
    void aParagraphsTitleAndItsLineOfAttributesAreNotDrawnInItsWordsAndStayInItsSource() throws Exception {
        StampedDocumentCard card = open(repository("titled", """
                = titled

                The opening paragraph.

                .A unit of measure
                [model-class=UCUMUnit]
                What one unit is.
                """));
        RichTextArea text = text(card, "What one unit is.");
        caret(text, "What one ".length());
        type(text, "small ");
        await("the words are saved", () -> source(card).contains("What one small unit is."));
        settle();
        List<String> source = source(card);
        int at = source.indexOf(".A unit of measure");
        assertEquals(List.of("[model-class=UCUMUnit]", "What one small unit is."), source.subList(at + 1, at + 3), "the two lines stand as they stood");

        RichTextArea typed = text(card, "What one small unit is.");
        caret(typed, 0);
        press(typed, KeyCode.BACK_SPACE);
        settle();
        assertTrue(status(card).contains("this block is not joined to the one before"), status(card));
        assertEquals(source, source(card), "a title and a line of attributes cannot stand inside the paragraph before");
    }

    @Test
    void aBlockLeftWithoutWordsHasItsWordsBack() throws Exception {
        StampedDocumentCard card = open(repository("emptied"));
        List<String> committed = source(card);
        RichTextArea last = text(card, "The last paragraph.");
        onFx(() -> {
            last.requestFocus();
            last.select(TextPos.ofLeading(0, 0), TextPos.ofLeading(0, "The last paragraph.".length()));
            return null;
        });
        press(last, KeyCode.DELETE);
        assertEquals("", onFx(() -> last.getPlainText(0)).strip(), "the words go as they are deleted");
        RichTextArea opening = text(card, "The opening paragraph.");
        caret(opening, 3);
        await("the block left without words has them back", () -> last.getPlainText(0).equals("The last paragraph."));
        settle();
        assertEquals(committed, source(card), "and nothing was saved");
    }

    // ── the text ──────────────────────────────────────────────────────────────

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
        return repository(name, TEXT.formatted(name));
    }

    private Path repository(String name, String text) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "writer");
        git(dir, "config", "user.email", "writer@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "core.hooksPath", "/dev/null");
        Files.writeString(dir.resolve(name + ".adoc"), ":topic-id: typing-in-place-" + name + "\n" + text);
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
