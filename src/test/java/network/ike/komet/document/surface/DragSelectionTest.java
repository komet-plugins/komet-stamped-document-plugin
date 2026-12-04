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
package network.ike.komet.document.surface;

import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.SimpleViewOnlyStyledModel;
import network.ike.komet.document.HeadlessFx;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A selection dragged past the top or the bottom of the view scrolls the surface after it, and the
 * selection follows the scroll. Where the host asks, the selection runs from block to block, a
 * heading among them, and its text is all of theirs. Driven by a pointer, as a person drags, in a
 * window of the test's own.
 */
class DragSelectionTest {

    /** The room above the surface in the window, as a card's header is: a pointer above the view is still in the window. */
    private static final double ABOVE = 100;
    /** The room below it, as a compose box is. */
    private static final double BELOW = 150;
    /** A block before the text, and one after it: what a drag that stays in the text must not scroll through. */
    private static final double BEFORE = 300;
    private static final double AFTER = 2000;

    @BeforeAll
    static void startJavaFx() {
        HeadlessFx.select();
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyRunning) {
            // started by another test
        }
        Platform.setImplicitExit(false);                             // each test closes its window, and the next opens one
    }

    @BeforeEach
    void aPointerOfTheTestsOwn() {
        // a robot on a real screen would move the person's pointer
        Assumptions.assumeTrue("Monocle".equals(System.getProperty("glass.platform")), "a pointer of the test's own");
    }

    /** A surface in a showing window, and the text areas of its blocks in order. */
    private record Shown(Stage stage, DocumentSurface surface, ScrollPane scroll, List<RichTextArea> texts) {
        RichTextArea text(int index) {
            return texts.get(index);
        }
    }

    /** What a test stacks: made on the JavaFX thread, as every node is. */
    private interface Blocks {
        List<DocumentBlock> make();
    }

    private static Shown show(boolean across, Blocks blocks) throws Exception {
        Shown shown = onFx(() -> {
            DocumentSurface surface = new DocumentSurface(null);
            surface.setSelectAcrossBlocks(across);
            VBox root = new VBox(room(ABOVE), surface, room(BELOW));
            VBox.setVgrow(surface, Priority.ALWAYS);
            Stage stage = new Stage();
            stage.setX(0);
            stage.setY(0);
            stage.setScene(new Scene(root, 600, 650));
            stage.show();
            List<DocumentBlock> made = blocks.make();
            surface.setBlocks(made);
            List<RichTextArea> texts = new ArrayList<>();
            for (DocumentBlock block : made) {
                if (block.richText() != null) {
                    texts.add(block.richText());
                }
            }
            return new Shown(stage, surface, (ScrollPane) surface.lookup(".claude-doc-surface"), texts);
        });
        pulses();
        return shown;
    }

    private static DocumentBlock room(String name, double height) {
        return DocumentBlock.of(room(height), name);
    }

    private static Region room(double height) {
        Region room = new Region();
        room.setMinHeight(height);
        room.setPrefHeight(height);
        room.setMaxHeight(height);
        return room;
    }

    /** A block of text: {@code lines} lines, each "{@code name} line n". */
    private static DocumentBlock text(String name, int lines) {
        SimpleViewOnlyStyledModel model = new SimpleViewOnlyStyledModel();
        for (int i = 0; i < lines; i++) {
            model.addSegment(name + " line " + i);
            if (i < lines - 1) {
                model.nl();
            }
        }
        RichTextArea area = new RichTextArea();
        area.setEditable(false);
        area.setWrapText(true);
        area.setUseContentHeight(true);
        area.setModel(model);
        return DocumentBlock.prose(area, model, name);
    }

    private static DocumentBlock heading(String text) {
        return DocumentBlock.of(new Label(text), text).asHeading();
    }

    // ── Scrolling ─────────────────────────────────────────────────────────

    @Test
    void aDragBelowTheViewScrollsDownAndTheSelectionFollows() throws Exception {
        Shown shown = show(false, () -> List.of(room("before", BEFORE), text("reply", 300), room("after", AFTER)));
        try {
            RichTextArea area = shown.text(0);
            Bounds view = onFx(() -> view(shown));
            Point2D first = onFx(() -> area.localToScreen(40, 8));
            assertTrue(first.getY() < view.getMaxY(), "the text begins in view");
            press(first.getX(), first.getY());
            move(first.getX(), view.getMaxY() - 20);
            assertEquals(0, onFx(shown.scroll()::getVvalue), 0, "a drag within the view scrolls nothing");
            int within = onFx(() -> area.getCaretPosition().index());
            assertTrue(within > 0, "and selects down to the pointer: line " + within);

            // below the view, and still: the view comes down, and the selection with it
            move(first.getX(), view.getMaxY() + 60);
            waitFor(() -> shown.scroll().getVvalue() > 0, "the view scrolls down while the pointer is below it");
            int then = onFx(() -> area.getCaretPosition().index());
            waitFor(() -> area.getCaretPosition().index() > then + 5, "the selection grows as the text comes up under a pointer that is not moving");
            assertEquals(0, onFx(() -> area.getAnchorPosition().index()), "from where the drag began");

            // back in the view: the scroll stops there
            move(first.getX(), view.getMaxY() - 20);
            double stopped = onFx(shown.scroll()::getVvalue);
            Thread.sleep(300);
            assertEquals(stopped, onFx(shown.scroll()::getVvalue), 0, "the view stays where it is once the pointer is back in it");

            // below again, far: to the end of the text, and no further
            move(first.getX(), view.getMaxY() + 140);
            still(shown);
            TextPos caret = onFx(area::getCaretPosition);
            TextPos end = onFx(area::getDocumentEnd);
            assertTrue(caret.isSameInsertionIndex(end), "the selection runs to the text's last character: " + caret + " of " + end);
            double under = onFx(() -> view(shown).getMaxY() - onScreen(area).getMaxY());
            assertTrue(under >= 0 && under <= DocumentSurface.BLOCK_SPACING + 1,
                    "the view stops with the text's end at its foot, and does not run on through the block after it: " + under);

            release();
            assertEquals(0, onFx(() -> area.getAnchorPosition().index()), "the selection stands after the release");
            assertTrue(onFx(() -> area.getCaretPosition().isSameInsertionIndex(end)));
            assertNull(onFx(shown.surface()::selectedText), "a selection within one text is that text's own");
        } finally {
            close(shown);
        }
    }

    @Test
    void aDragAboveTheViewScrollsUpToTheStartOfTheText() throws Exception {
        Shown shown = show(false, () -> List.of(room("before", BEFORE), text("reply", 300), room("after", AFTER)));
        try {
            RichTextArea area = shown.text(0);
            // the text's last lines at the top of the view
            onFx(() -> {
                Region stack = (Region) shown.scroll().getContent();
                double range = stack.getHeight() - shown.scroll().getViewportBounds().getHeight();
                double foot = shown.surface().block(1).stackNode().getBoundsInParent().getMaxY();
                shown.scroll().setVvalue((foot - 250) / range);
                return null;
            });
            pulses();
            Bounds view = onFx(() -> view(shown));
            double x = onFx(() -> onScreen(area).getMinX() + 40);
            press(x, view.getMinY() + 200);
            move(x, view.getMinY() + 100);
            int began = onFx(() -> area.getAnchorPosition().index());
            assertTrue(began > 200, "the drag begins near the text's end: line " + began);
            double before = onFx(shown.scroll()::getVvalue);

            move(x, view.getMinY() - 80);
            waitFor(() -> shown.scroll().getVvalue() < before, "the view scrolls up while the pointer is above it");
            still(shown);
            TextPos caret = onFx(area::getCaretPosition);
            assertTrue(caret.isSameInsertionIndex(TextPos.ZERO), "the selection runs to the text's first character: " + caret);
            assertEquals(began, onFx(() -> area.getAnchorPosition().index()), "from where the drag began");
            double over = onFx(() -> onScreen(area).getMinY() - view(shown).getMinY());
            assertTrue(over >= 0 && over <= DocumentSurface.BLOCK_SPACING + 1,
                    "the view stops with the text's start at its head, and does not run on through the block before it: " + over);
            release();
        } finally {
            close(shown);
        }
    }

    @Test
    void aDragOutOfATextThatIsAllInViewScrollsNothingAndSelectsToItsEnd() throws Exception {
        Shown shown = show(false, () -> List.of(room("before", BEFORE), text("reply", 3), room("after", AFTER)));
        try {
            RichTextArea area = shown.text(0);
            Bounds view = onFx(() -> view(shown));
            Point2D first = onFx(() -> area.localToScreen(40, 8));
            press(first.getX(), first.getY());
            // in one move from the first line to below the view: the pointer is never over the last line
            move(first.getX(), view.getMaxY() + 80);
            Thread.sleep(400);
            assertEquals(0, onFx(shown.scroll()::getVvalue), 0, "there is no more of the text to show, so nothing scrolls");
            TextPos caret = onFx(area::getCaretPosition);
            TextPos end = onFx(area::getDocumentEnd);
            assertTrue(caret.isSameInsertionIndex(end), "the selection runs to the end of the text the pointer left: " + caret + " of " + end);
            release();
        } finally {
            close(shown);
        }
    }

    // ── From block to block ───────────────────────────────────────────────

    @Test
    void aDragFromOneTurnIntoTheNextSelectsThroughTheHeadingBetween() throws Exception {
        Shown shown = show(true, () -> List.of(heading("You: 9:42 am"), text("question", 3),
                heading("Komet Assistant: 9:43 am"), text("reply", 4), room("after", 100)));
        try {
            RichTextArea question = shown.text(0);
            RichTextArea reply = shown.text(1);
            Node between = onFx(() -> shown.surface().block(2).node());
            Point2D begin = onFx(() -> question.localToScreen(40, 8));
            Point2D into = onFx(() -> reply.localToScreen(60, 8));
            press(begin.getX(), begin.getY());
            move(into.getX(), into.getY());

            TextPos began = onFx(question::getAnchorPosition);
            assertEquals(0, began.index(), "the drag began in the question's first line");
            assertTrue(onFx(() -> question.getCaretPosition().isSameInsertionIndex(question.getDocumentEnd())), "the question is selected from there to its end");
            assertTrue(onFx(() -> between.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "the heading between is drawn as selected");
            TextPos reached = onFx(reply::getCaretPosition);
            assertTrue(onFx(() -> reply.getAnchorPosition().isSameInsertionIndex(TextPos.ZERO)), "the reply is selected from its start");
            assertTrue(reached.index() == 0 && reached.offset() > 0, "to the pointer: " + reached);
            assertEquals("question line 0".substring(began.offset()) + "\nquestion line 1\nquestion line 2"
                            + "\n\nKomet Assistant: 9:43 am\n" + "reply line 0".substring(0, reached.offset()),
                    onFx(shown.surface()::selectedText), "the text of the selection is all of it, the heading after an empty line");

            // Copy, as the reply's own key and menu ask for it
            onFx(() -> {
                reply.copy();
                return null;
            });
            assertEquals(onFx(shown.surface()::selectedText), onFx(() -> javafx.scene.input.Clipboard.getSystemClipboard().getString()),
                    "Copy puts all of it on the clipboard");

            // back up into the question: the selection draws back
            Point2D back = onFx(() -> question.localToScreen(40, onScreen(question).getHeight() - 6));
            move(back.getX(), back.getY());
            assertFalse(onFx(() -> between.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "the heading is let go");
            assertFalse(onFx(reply::hasNonEmptySelection), "and the reply");
            assertTrue(onFx(question::hasNonEmptySelection), "the question keeps what is between where the drag began and the pointer");
            assertNull(onFx(shown.surface()::selectedText), "a selection within one text is that text's own");

            // out again and released: it stands, until the next press
            move(into.getX(), into.getY());
            release();
            assertTrue(onFx(() -> between.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "the selection stands after the release");
            assertTrue(onFx(reply::hasNonEmptySelection));
            press(into.getX(), into.getY());
            release();
            assertFalse(onFx(() -> between.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "a press lets it go");
            assertFalse(onFx(question::hasNonEmptySelection), "in every block");
            assertNull(onFx(shown.surface()::selectedText));
        } finally {
            close(shown);
        }
    }

    @Test
    void aDragMayBeginOnAHeadingAndRunUpOrDown() throws Exception {
        Shown shown = show(true, () -> List.of(heading("You: 9:42 am"), text("question", 3),
                heading("Komet Assistant: 9:43 am"), text("reply", 4), room("after", 100)));
        try {
            RichTextArea question = shown.text(0);
            RichTextArea reply = shown.text(1);
            Node on = onFx(() -> shown.surface().block(2).node());
            Point2D begin = onFx(() -> on.localToScreen(20, 6));
            Point2D into = onFx(() -> reply.localToScreen(60, 8));
            press(begin.getX(), begin.getY());
            assertFalse(onFx(() -> on.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "a press on a heading selects nothing");
            move(into.getX(), into.getY());
            assertTrue(onFx(() -> on.getStyleClass().contains(DragSelection.HEADING_SELECTED)), "a drag from it selects it");
            TextPos reached = onFx(reply::getCaretPosition);
            assertEquals("Komet Assistant: 9:43 am\n" + "reply line 0".substring(0, reached.offset()), onFx(shown.surface()::selectedText));

            // up, into the question: from the pointer to the question's end, and the heading
            Point2D up = onFx(() -> question.localToScreen(40, 8));
            move(up.getX(), up.getY());
            assertFalse(onFx(reply::hasNonEmptySelection), "the reply is let go");
            TextPos from = onFx(question::getCaretPosition);
            assertEquals("question line 0".substring(from.offset()) + "\nquestion line 1\nquestion line 2\n\nKomet Assistant: 9:43 am",
                    onFx(shown.surface()::selectedText));
            release();
        } finally {
            close(shown);
        }
    }

    @Test
    void aDragAcrossBlocksScrollsOnThroughThemToTheDocumentsEnd() throws Exception {
        Shown shown = show(true, () -> List.of(heading("You: 9:42 am"), text("question", 60),
                heading("Komet Assistant: 9:43 am"), text("reply", 120)));
        try {
            RichTextArea question = shown.text(0);
            RichTextArea reply = shown.text(1);
            Bounds view = onFx(() -> view(shown));
            Point2D begin = onFx(() -> question.localToScreen(40, 8));
            press(begin.getX(), begin.getY());
            move(begin.getX(), view.getMaxY() + 140);
            waitFor(() -> shown.scroll().getVvalue() > 0, "the view scrolls down while the pointer is below it");
            still(shown);
            assertEquals(1, onFx(shown.scroll()::getVvalue), 0.001, "past the end of the block the drag began in, to the document's end");
            assertTrue(onFx(() -> question.getCaretPosition().isSameInsertionIndex(question.getDocumentEnd())), "the question is selected to its end");
            assertTrue(onFx(() -> reply.getCaretPosition().isSameInsertionIndex(reply.getDocumentEnd())), "and the reply to its end");
            String text = onFx(shown.surface()::selectedText);
            assertTrue(text.contains("question line 59\n\nKomet Assistant: 9:43 am\nreply line 0\n") && text.endsWith("reply line 119"),
                    "the text runs from the question through the heading to the reply's last line");
            release();
        } finally {
            close(shown);
        }
    }

    @Test
    void aConversationsHeadingsAreSelectedAndCopiedWithItsTurns() throws Exception {
        java.time.Instant asked = java.time.Instant.parse("2026-12-03T17:42:00Z");
        String first = "Open the sample document in an independent window.";
        String reply = "There is no window that is not a window of the journal.";
        String second = "Thanks. What about undocking?";
        Shown shown = onFx(() -> {
            // the blocks a conversation is made of: an exchange's header, the question, the reply's heading, the reply
            DocumentSurface surface = new DocumentSurface(new BlockFactory((dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator) null, 13));
            surface.setSelectAcrossBlocks(true);
            VBox root = new VBox(room(ABOVE), surface, room(BELOW));
            VBox.setVgrow(surface, Priority.ALWAYS);
            Stage stage = new Stage();
            stage.setX(0);
            stage.setY(0);
            stage.setScene(new Scene(root, 600, 650));
            stage.show();
            surface.setTurns(List.of(
                    new MarkdownRichText.Entry(MarkdownRichText.Role.USER, first, true, asked),
                    new MarkdownRichText.Entry(MarkdownRichText.Role.ASSISTANT, reply, true, asked.plusSeconds(60)),
                    new MarkdownRichText.Entry(MarkdownRichText.Role.USER, second, true, asked.plusSeconds(120)),
                    new MarkdownRichText.Entry(MarkdownRichText.Role.ASSISTANT, "The journal keeps the window.", true, asked.plusSeconds(180))));
            List<RichTextArea> texts = new ArrayList<>();
            for (int i = 0; i < surface.blockCount(); i++) {
                if (surface.block(i).richText() != null) {
                    texts.add(surface.block(i).richText());
                }
            }
            return new Shown(stage, surface, (ScrollPane) surface.lookup(".claude-doc-surface"), texts);
        });
        pulses();
        try {
            assertEquals(8, onFx(shown.surface()::blockCount), "a header and a text for each of the four turns");
            RichTextArea question = shown.text(0);
            RichTextArea next = shown.text(2);
            Point2D begin = onFx(() -> question.localToScreen(60, 8));
            Point2D into = onFx(() -> next.localToScreen(60, 8));
            press(begin.getX(), begin.getY());
            move(into.getX(), into.getY());
            int from = onFx(() -> question.getAnchorPosition().offset());
            int to = onFx(() -> next.getCaretPosition().offset());
            String heading = onFx(() -> shown.surface().block(2).plainText());
            String header = onFx(() -> shown.surface().block(4).selectionText());
            assertTrue(heading.startsWith("Komet Assistant: "), "the reply's heading says who and when: " + heading);
            assertTrue(header.startsWith("P2 " + second + " "), "the second exchange's header says its number, its title and when, and not its fold mark: " + header);
            assertEquals(first.substring(from) + "\n\n" + heading + "\n" + reply + "\n\n" + header + "\n" + second.substring(0, to),
                    onFx(shown.surface()::selectedText), "the turns between are copied with their headings");
            assertTrue(onFx(() -> shown.surface().block(2).node().getStyleClass().contains(DragSelection.HEADING_SELECTED)), "the reply's heading is drawn as selected");
            assertTrue(onFx(() -> shown.surface().block(4).node().getStyleClass().contains(DragSelection.HEADING_SELECTED)), "and the exchange's header");
            assertFalse(onFx(() -> shown.surface().block(0).node().getStyleClass().contains(DragSelection.HEADING_SELECTED)), "the header above where the drag began is not");
            release();
        } finally {
            close(shown);
        }
    }

    // ── The pointer, and waiting ──────────────────────────────────────────

    /** The view's place on the screen: the scroll pane's, less the bar at its side. */
    private static Bounds view(Shown shown) {
        ScrollPane scroll = shown.scroll();
        return scroll.localToScreen(new BoundingBox(scroll.snappedLeftInset(), scroll.snappedTopInset(),
                scroll.getViewportBounds().getWidth(), scroll.getViewportBounds().getHeight()));
    }

    /** A node's place on the screen, in view or not. */
    private static Bounds onScreen(Node node) {
        return node.localToScreen(node.getBoundsInLocal());
    }

    private static void press(double x, double y) throws Exception {
        onFx(() -> {
            Robot robot = new Robot();
            robot.mouseMove(x, y);
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        pulses();
    }

    private static void move(double x, double y) throws Exception {
        onFx(() -> {
            new Robot().mouseMove(x, y);
            return null;
        });
        pulses();
    }

    private static void release() throws Exception {
        onFx(() -> {
            new Robot().mouseRelease(MouseButton.PRIMARY);
            return null;
        });
        pulses();
    }

    private static void close(Shown shown) throws Exception {
        onFx(() -> {
            new Robot().mouseRelease(MouseButton.PRIMARY);
            shown.stage().close();
            return null;
        });
    }

    /** Waits for something that takes its time, as long as a slow machine needs. */
    private static void waitFor(Callable<Boolean> met, String what) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!onFx(met)) {
            if (System.nanoTime() > until) {
                fail("not within 20 seconds: " + what);
            }
            Thread.sleep(50);
        }
    }

    /** Waits until the view has stood still for half a second. */
    private static void still(Shown shown) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        double was = onFx(shown.scroll()::getVvalue);
        long since = System.nanoTime();
        while (System.nanoTime() - since < TimeUnit.MILLISECONDS.toNanos(500)) {
            if (System.nanoTime() > until) {
                fail("the view did not come to rest within a minute");
            }
            Thread.sleep(50);
            double is = onFx(shown.scroll()::getVvalue);
            if (is != was) {
                was = is;
                since = System.nanoTime();
            }
        }
    }

    private static void pulses() throws Exception {
        for (int i = 0; i < 8; i++) {
            Thread.sleep(40);
            onFx(() -> null);
        }
    }

    private static <T> T onFx(Callable<T> body) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(body.call());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        if (!done.await(30, TimeUnit.SECONDS)) {
            fail("the JavaFX thread did not answer");
        }
        if (failure.get() instanceof Exception e) {
            throw e;
        }
        if (failure.get() instanceof Error e) {
            throw e;
        }
        return result.get();
    }
}
