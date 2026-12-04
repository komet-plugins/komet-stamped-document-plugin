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

import javafx.animation.AnimationTimer;
import javafx.beans.binding.Bindings;
import javafx.event.EventTarget;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.effect.Blend;
import javafx.scene.effect.BlendMode;
import javafx.scene.effect.ColorInput;
import javafx.scene.effect.Effect;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Shape;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.SelectionSegment;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.DataFormatHandler;
import jfx.incubator.scene.control.richtext.model.StyledTextModel;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * A selection dragged on the surface: it scrolls the view when it is dragged past the top or the
 * bottom of it, and, where the host asks, it runs from block to block.
 *
 * <p><b>Scrolling.</b> A block's text area stands at the full height of its text. It has nothing
 * to scroll, so it scrolls nothing during a drag, and the surface's scroll pane, which does have
 * something to scroll, is told nothing of the drag. Left so, a selection ends where the view ended
 * when the drag began: a reply longer than the view cannot be selected in one drag. Here the
 * pointer's place is read on every drag, and while it is beyond the view the surface scrolls
 * towards it, faster the further beyond it is, as a text editor does. A scroll moves the text
 * under a pointer that is not moving, and a text area extends its selection only when the pointer
 * moves, so each step of the scroll also extends the selection to the text now nearest the pointer.
 *
 * <p><b>From block to block.</b> Each block's text is an area of its own, with a selection of its
 * own, and a block that is not text, a turn's heading for one, has none. With
 * {@link #setAcross} on, a drag that leaves the block it began in selects on: the rest of that
 * block, every block between whole, and the block under the pointer as far as the pointer. A block
 * that is not text is taken whole and drawn as selected. A drag may begin on a heading. Copy then
 * gives the text of all of it in reading order ({@link #text}). Such a selection stands until the
 * next press on the surface. Without it a selection stays in the area it began in, and the surface
 * scrolls no further than that area's end.
 *
 * <p>Where the drag is heard: a control consumes the mouse events that reach it, so nothing above
 * a text area hears of a drag in it on the way up, and a filter above it hears of every drag on
 * the way down, the ones a chip or a link then takes for itself included. So a handler is put on
 * each area the first time it is pressed: what reaches that has been through the area's own
 * handling, and is a drag that selects.
 */
final class DragSelection {

    /** The style class of a heading the selection takes whole: its labels are drawn as selected text is. */
    static final String HEADING_SELECTED = "doc-heading-selected";
    /** The property of any other block that is not text while the selection takes it whole: the effect it had before its tint. */
    static final String TINTED = "network.ike.komet.document.surface.DragSelection.tinted";
    /** Stands in {@link #TINTED} for a block that had no effect. */
    private static final Object NO_EFFECT = new Object();
    /** The fill of selected text where no area is at hand to read it from: the theme's own, at its usual accent. */
    private static final Color SELECTED_FILL = Color.rgb(132, 203, 232);

    /** How fast the surface scrolls, in px a second, for each px the pointer is beyond the view. */
    private static final double RATE = 10;
    /** The least speed, in px a second: a pointer just beyond the edge moves the text a few lines a second. */
    private static final double SLOWEST = 60;
    /** The greatest speed, in px a second. */
    private static final double FASTEST = 2400;
    /** The longest a step is taken to have lasted, in seconds, so a stalled thread is not made up for in one jump. */
    private static final double LONGEST_STEP = 0.1;
    private static final KeyCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);

    private final ScrollPane scroll;
    private final Region content;
    /** The surface's blocks, as the surface holds them: each one's stack node is a child of the content. */
    private final List<DocumentBlock> blocks;
    /** Whether every block is built: a selection runs from block to block only then. */
    private final BooleanSupplier builtWhole;
    private boolean across;

    /** Whether a drag is under way: a press that selects, not yet released. */
    private boolean dragging;
    /** The area the drag began in; {@code null} for a drag that began on a heading. */
    private RichTextArea area;
    /** Where in {@link #area} the drag began. */
    private TextPos anchorAt;
    /** The block the drag began in, when the selection may run on from it to other blocks; -1 when it may not. */
    private int anchor = -1;
    /** Where the pointer last was, on the screen. */
    private double screenX;
    private double screenY;
    /** How far the pointer is beyond the view, in the scroll pane's own px: negative above it, positive below, 0 within. */
    private double beyond;
    /** When the last step of the scroll ran, in nanoseconds; 0 before the first. */
    private long last;
    private boolean scrolling;
    private final AnimationTimer steps = new AnimationTimer() {
        @Override
        public void handle(long now) {
            step(now);
        }
    };

    /** The first and the last block of the selection that stands across blocks; -1 when none does. */
    private int from = -1;
    private int to = -1;

    /**
     * @param scroll     the surface's scroll pane
     * @param content    what it scrolls, holding the blocks' stack nodes
     * @param blocks     the surface's blocks, in order
     * @param builtWhole whether every block is built
     */
    DragSelection(ScrollPane scroll, Region content, List<DocumentBlock> blocks, BooleanSupplier builtWhole) {
        this.scroll = scroll;
        this.content = content;
        this.blocks = blocks;
        this.builtWhole = builtWhole;
        scroll.addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
        // a drag that began on a heading: a heading's labels consume it, so it is heard here, on the way down
        scroll.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (dragging && area == null && event.getButton() == MouseButton.PRIMARY && !event.isStillSincePress()) {
                scroll.requestFocus();                               // so Copy comes here, and not to where the keyboard was
                dragged(event);
            }
        });
        // whatever takes these afterwards, a release ends the drag, and a move with no button down shows that
        // it has ended, should its release have gone elsewhere
        scroll.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> released());
        scroll.addEventFilter(MouseEvent.MOUSE_MOVED, event -> released());
        scroll.sceneProperty().addListener((obs, was, is) -> released());
        // Copy with the keyboard on the scroll pane itself; an area with the keyboard has it by its own Copy function
        scroll.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (COPY.match(event) && copy()) {
                event.consume();
            }
        });
    }

    /**
     * Whether a selection runs from block to block.
     *
     * @param across whether a drag that leaves the block it began in selects on
     */
    void setAcross(boolean across) {
        if (!across) {
            clear();
        }
        this.across = across;
    }

    /** The surface's blocks are other blocks now: nothing is selected in them, and no drag is in them. */
    void forget() {
        released();
        from = -1;
        to = -1;
    }

    // ── The drag ──────────────────────────────────────────────────────────

    private void pressed(MouseEvent event) {
        released();
        if (event.getButton() != MouseButton.PRIMARY || event.isPopupTrigger() || !(event.getTarget() instanceof Node target)
                || !within(target)) {
            return;                                                  // the scroll bar, or a press that opens a menu on the selection
        }
        RichTextArea over = areaOf(target);
        if (across) {
            clear();
            // one selection on the surface: what an earlier drag left in another area goes too
            for (DocumentBlock block : blocks) {
                RichTextArea text = block.richText();
                if (text != null && text != over && text.hasNonEmptySelection() && showing(text)) {
                    text.select(TextPos.ZERO);
                }
            }
        }
        if (over != null) {
            follow(over);                                            // the area's own handler begins the drag, if the press gets that far
            return;
        }
        int at = acrossNow() ? blockOf(target) : -1;
        if (at >= 0 && blocks.get(at).isHeading()) {
            dragging = true;
            area = null;
            anchorAt = null;
            anchor = at;
        }
    }

    /** Hears the presses and the drags that an area handles as its own, and gives the area the surface's Copy. */
    private void follow(RichTextArea text) {
        if (text.getProperties().putIfAbsent(this, Boolean.TRUE) != null) {
            return;
        }
        text.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.PRIMARY && !event.isPopupTrigger()) {
                dragging = true;
                area = text;
                anchorAt = text.getAnchorPosition();
                anchor = acrossNow() ? blockOfText(text) : -1;
            }
        });
        text.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            if (dragging && area == text && event.getButton() == MouseButton.PRIMARY) {
                dragged(event);
            }
        });
        // the area's Copy, from its key and from its menu: all of a selection that stands across blocks, else its own
        text.getInputMap().registerFunction(RichTextArea.Tag.COPY, () -> {
            if (!copy()) {
                text.executeDefault(RichTextArea.Tag.COPY);
            }
        });
    }

    private void dragged(MouseEvent event) {
        Point2D at = showing(scroll) ? scroll.screenToLocal(event.getScreenX(), event.getScreenY()) : null;
        if (at == null || area != null && !showing(area)) {
            released();
            return;
        }
        screenX = event.getScreenX();
        screenY = event.getScreenY();
        double top = scroll.snappedTopInset();
        double bottom = top + scroll.getViewportBounds().getHeight();
        beyond = at.getY() < top ? at.getY() - top : at.getY() > bottom ? at.getY() - bottom : 0;
        extend();
        if (beyond == 0) {
            stopSteps();
        } else if (!scrolling) {
            scrolling = true;
            last = 0;
            steps.start();
        }
    }

    /** The drag is over; what it selected stands. */
    private void released() {
        stopSteps();
        dragging = false;
        area = null;
        anchorAt = null;
        anchor = -1;
        beyond = 0;
    }

    private boolean acrossNow() {
        return across && builtWhole.getAsBoolean();
    }

    private boolean within(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at == content) {
                return true;
            }
        }
        return false;
    }

    /** The text area a node is in, when it is one of the content's that stands at its text's height. */
    private RichTextArea areaOf(Node target) {
        for (Node node = target; node != null && node != content; node = node.getParent()) {
            if (node instanceof RichTextArea found) {
                return found.isUseContentHeight() ? found : null;    // an area with a height of its own scrolls itself
            }
        }
        return null;
    }

    /** The block a node of the content is in, or -1. */
    private int blockOf(Node target) {
        Node child = target;
        while (child != null && child.getParent() != content) {
            child = child.getParent();
        }
        for (int i = 0; child != null && i < blocks.size(); i++) {
            if (blocks.get(i).stackNode() == child) {
                return i;
            }
        }
        return -1;
    }

    /** The block whose text an area is, or -1 for an area that is something else: one in a table's cell, for one. */
    private int blockOfText(RichTextArea text) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).richText() == text) {
                return i;
            }
        }
        return -1;
    }

    private static boolean showing(Node node) {
        Scene scene = node.getScene();
        return scene != null && scene.getWindow() != null && scene.getWindow().isShowing();
    }

    /** Whether a block is laid out: not one folded away with its exchange. */
    private static boolean shown(DocumentBlock block) {
        Node node = block.stackNode();
        return node != null && node.isVisible() && node.isManaged();
    }

    // ── Scrolling ─────────────────────────────────────────────────────────

    /** One frame of the scroll: moves the view towards the pointer by what the time since the last frame allows. */
    private void step(long now) {
        if (!dragging || beyond == 0 || !showing(scroll) || area != null && !showing(area)) {
            released();
            return;
        }
        if (last == 0) {
            last = now;                                              // the first frame only starts the clock
            return;
        }
        double seconds = Math.min((now - last) / 1e9, LONGEST_STEP);
        last = now;
        double viewport = scroll.getViewportBounds().getHeight();
        double range = content.getHeight() - viewport;
        double more = anchor >= 0 ? Double.MAX_VALUE : moreOfArea(viewport);
        if (range <= 0 || more <= 0) {
            stopSteps();                                             // the area's end is in view: a later drag may ask again
            return;
        }
        double by = Math.min(Math.clamp(Math.abs(beyond) * RATE, SLOWEST, FASTEST) * seconds, more);
        double towards = Math.clamp(scroll.getVvalue() + Math.signum(beyond) * by / range, 0, 1);
        if (towards == scroll.getVvalue()) {
            stopSteps();                                             // the document's end
            return;
        }
        scroll.setVvalue(towards);
        extend();
    }

    /** How much of the area lies out of view on the side the pointer is beyond, in px, with the gap that sets it off. */
    private double moreOfArea(double viewport) {
        Bounds in = scroll.sceneToLocal(area.localToScene(area.getBoundsInLocal()));
        double top = scroll.snappedTopInset();
        return DocumentSurface.BLOCK_SPACING + (beyond < 0 ? top - in.getMinY() : in.getMaxY() - (top + viewport));
    }

    /** Stops the scroll; the drag may go on, and start it again. */
    private void stopSteps() {
        if (scrolling) {
            scrolling = false;
            steps.stop();
        }
    }

    // ── What is selected ──────────────────────────────────────────────────

    /** Brings the selection to where the pointer is. */
    private void extend() {
        if (anchor < 0) {
            // within the area it began in: to the text nearest the pointer, its first or its last for a pointer beyond
            // them, where the area itself leaves the selection as it was once the pointer is past its lines
            if (area != null && anchorAt != null) {
                select(area, anchorAt, area.getTextPosition(screenX, screenY));
            }
            return;
        }
        int over = blockAt();
        if (over < 0) {
            return;
        }
        int lo = Math.min(anchor, over);
        int hi = Math.max(anchor, over);
        for (int i = Math.max(from, 0); from >= 0 && i <= to && i < blocks.size(); i++) {
            if (i < lo || i > hi) {
                deselect(blocks.get(i));                             // the selection has drawn back from it
            }
        }
        for (int i = lo; i <= hi; i++) {
            DocumentBlock block = blocks.get(i);
            if (!shown(block)) {
                continue;
            }
            RichTextArea text = block.richText();
            if (i == anchor && area != null) {
                if (anchorAt != null) {
                    select(area, anchorAt, over == anchor ? area.getTextPosition(screenX, screenY)
                            : over > anchor ? area.getDocumentEnd() : TextPos.ZERO);
                }
            } else if (text == null) {
                mark(block, true);
            } else {
                follow(text);                                        // its Copy, from its menu, is the whole selection's
                if (i == over) {
                    select(text, over > anchor ? TextPos.ZERO : text.getDocumentEnd(), text.getTextPosition(screenX, screenY));
                } else {
                    select(text, TextPos.ZERO, text.getDocumentEnd());
                }
            }
        }
        from = lo;
        to = hi;
    }

    /** The block the pointer is in, or the one before the gap it is in; the first or the last for a pointer beyond them. */
    private int blockAt() {
        Point2D at = content.screenToLocal(screenX, screenY);
        if (at == null) {
            return -1;
        }
        int found = -1;
        for (int i = 0; i < blocks.size(); i++) {
            DocumentBlock block = blocks.get(i);
            if (!shown(block)) {
                continue;
            }
            if (found >= 0 && block.stackNode().getBoundsInParent().getMinY() > at.getY()) {
                break;
            }
            found = i;
        }
        return found;
    }

    private static void select(RichTextArea text, TextPos anchor, TextPos caret) {
        if (anchor == null || caret == null || !showing(text)) {
            return;                                                  // an area off its window fails at every layout once it has a selection
        }
        SelectionSegment is = text.getSelection();
        if (is == null || !anchor.isSameInsertionIndex(is.getAnchor()) || !caret.isSameInsertionIndex(is.getCaret())) {
            text.select(anchor, caret);
        }
    }

    private void deselect(DocumentBlock block) {
        RichTextArea text = block.richText();
        if (text == null) {
            mark(block, false);
        } else if (text.hasNonEmptySelection() && showing(text)) {
            text.select(TextPos.ZERO);
        }
    }

    /**
     * Draws a block that is not text as selected, or as not. A heading's labels are filled as selected
     * text is, by the style sheet. Any other block, a table or a tree, is tinted whole: its parts have
     * fills of their own, which a fill behind them would not show through.
     */
    private void mark(DocumentBlock block, boolean selected) {
        Node node = block.node();
        if (node == null) {
            return;
        }
        if (block.isHeading()) {
            if (selected != node.getStyleClass().contains(HEADING_SELECTED)) {
                if (selected) {
                    node.getStyleClass().add(HEADING_SELECTED);
                } else {
                    node.getStyleClass().remove(HEADING_SELECTED);
                }
            }
            return;
        }
        Object before = node.getProperties().get(TINTED);
        if (selected && before == null) {
            ColorInput fill = new ColorInput();
            fill.setPaint(selectedFill());
            fill.xProperty().bind(Bindings.createDoubleBinding(() -> node.getLayoutBounds().getMinX(), node.layoutBoundsProperty()));
            fill.yProperty().bind(Bindings.createDoubleBinding(() -> node.getLayoutBounds().getMinY(), node.layoutBoundsProperty()));
            fill.widthProperty().bind(Bindings.createDoubleBinding(() -> node.getLayoutBounds().getWidth(), node.layoutBoundsProperty()));
            fill.heightProperty().bind(Bindings.createDoubleBinding(() -> node.getLayoutBounds().getHeight(), node.layoutBoundsProperty()));
            node.getProperties().put(TINTED, node.getEffect() == null ? NO_EFFECT : node.getEffect());
            node.setEffect(new Blend(BlendMode.MULTIPLY, null, fill));
        } else if (!selected && before != null) {
            node.getProperties().remove(TINTED);
            node.setEffect(before == NO_EFFECT ? null : (Effect) before);
        }
    }

    /** The fill behind selected text, read from a text area of the surface so a tinted block matches it under any theme. */
    private Paint selectedFill() {
        for (DocumentBlock block : blocks) {
            RichTextArea text = block.richText();
            if (text != null && text.lookup(".selection-highlight") instanceof Shape highlight && highlight.getFill() != null) {
                return highlight.getFill();
            }
        }
        return SELECTED_FILL;
    }

    /** Lets go of the selection that stands across blocks. */
    void clear() {
        for (int i = Math.max(from, 0); from >= 0 && i <= to && i < blocks.size(); i++) {
            deselect(blocks.get(i));
        }
        from = -1;
        to = -1;
    }

    // ── Copy ──────────────────────────────────────────────────────────────

    /**
     * The text of the selection that stands across blocks, in reading order: each block on lines of
     * its own, a heading after an empty line. A block folded away gives nothing.
     *
     * @return the text, or {@code null} when no selection stands across blocks: one within a single
     *         area is that area's own
     */
    String text() {
        if (from < 0 || to >= blocks.size() || from == to && blocks.get(from).richText() != null) {
            return null;
        }
        StringBuilder all = new StringBuilder();
        for (int i = from; i <= to; i++) {
            DocumentBlock block = blocks.get(i);
            if (!shown(block)) {
                continue;
            }
            String piece = block.richText() == null ? block.selectionText() : selected(block.richText());
            piece = piece == null ? "" : piece.replaceAll("^[\\r\\n]+|[\\r\\n]+$", "");   // the breaks between blocks are put here
            if (piece.isBlank()) {
                continue;
            }
            if (!all.isEmpty()) {
                all.append(block.isHeading() ? "\n\n" : "\n");
            }
            all.append(piece);
        }
        return all.isEmpty() ? null : all.toString();
    }

    /** The text an area's own Copy would give for its selection. */
    private static String selected(RichTextArea text) {
        SelectionSegment is = text.getSelection();
        StyledTextModel model = text.getModel();
        if (is == null || model == null || !text.hasNonEmptySelection()) {
            return null;
        }
        try {
            DataFormatHandler plain = model.getDataFormatHandler(DataFormat.PLAIN_TEXT, true);
            return plain == null ? null : String.valueOf(plain.copy(model, null, is.getMin(), is.getMax()));
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    /** Puts the selection that stands across blocks on the clipboard; {@code false} when none does. */
    private boolean copy() {
        String text = text();
        if (text == null) {
            return false;
        }
        ClipboardContent on = new ClipboardContent();
        on.putString(text);
        Clipboard.getSystemClipboard().setContent(on);
        return true;
    }
}
