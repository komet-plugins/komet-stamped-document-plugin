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

import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;

/**
 * Where a text position's row is drawn in a {@link RichTextArea}. The incubator's control says
 * which position is drawn at a point ({@link RichTextArea#getTextPosition}) but not where a
 * position is drawn, so the row is found by asking at heights down the text's left edge, where
 * each row answers with its first position: the rows' positions only grow down the text, so a
 * halving search finds the row holding a position, then the height where that row begins.
 *
 * <p>The text must be laid out and in a window, since the control answers in screen
 * coordinates. Call on the JavaFX application thread.
 */
final class TextRows {

    /** How finely the search reads heights, in the text's own points. */
    private static final double STEP = 0.5;

    private TextRows() {
    }

    /**
     * The top of the row a position is drawn in.
     *
     * @param text   the text, laid out and in a window
     * @param target the position
     * @return the row's top edge in the text's own coordinates; NaN when the text cannot say,
     *         being empty, not laid out, or in no window
     */
    static double rowTop(RichTextArea text, TextPos target) {
        double height = text.getHeight();
        if (height <= 0 || target == null) {
            return Double.NaN;
        }
        double x = leftEdge(text);
        TextPos first = at(text, x, 0);
        if (first == null) {
            return Double.NaN;
        }
        if (first.compareTo(target) >= 0) {
            return 0;
        }
        // the lowest height whose row begins at or before the target: the target's row
        double lo = 0;
        double hi = height - STEP;
        TextPos last = at(text, x, hi);
        if (last == null) {
            return Double.NaN;
        }
        if (last.compareTo(target) <= 0) {
            lo = hi;
        } else {
            while (hi - lo > STEP) {
                double mid = (lo + hi) / 2;
                TextPos p = at(text, x, mid);
                if (p == null) {
                    return Double.NaN;
                }
                if (p.compareTo(target) <= 0) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
        }
        // that row's top: the highest height that answers with the row's first position
        TextPos rowStart = at(text, x, lo);
        if (rowStart == null) {
            return Double.NaN;
        }
        double a = 0;
        double b = lo;
        while (b - a > STEP) {
            double mid = (a + b) / 2;
            TextPos p = at(text, x, mid);
            if (p == null) {
                return Double.NaN;
            }
            if (p.compareTo(rowStart) >= 0) {
                b = mid;
            } else {
                a = mid;
            }
        }
        return b;
    }

    /**
     * The position drawn at a height of the text, at its left edge: the first position of the row there.
     *
     * @param text the text, laid out and in a window
     * @param y    the height, in the text's own coordinates
     * @return the position; {@code null} when the text is in no window
     */
    static TextPos rowAt(RichTextArea text, double y) {
        return at(text, leftEdge(text), Math.clamp(y, 0, Math.max(0, text.getHeight() - STEP)));
    }

    /** Just right of the column a ledger draws its line numbers in, and of the text's own padding: where every row's first character stands. */
    private static double leftEdge(RichTextArea text) {
        double x = 1;
        Node column = text.lookup(".left-side");
        if (column != null && column.isVisible()) {
            Bounds bounds = text.sceneToLocal(column.localToScene(column.getBoundsInLocal()));
            if (bounds != null) {
                x = Math.max(x, bounds.getMaxX() + 1);
            }
        }
        Insets padding = text.getContentPadding();
        return x + (padding == null ? 0 : padding.getLeft());
    }

    private static TextPos at(RichTextArea text, double x, double y) {
        Point2D screen = text.localToScreen(x, y);
        return screen == null ? null : text.getTextPosition(screen.getX(), screen.getY());
    }
}
