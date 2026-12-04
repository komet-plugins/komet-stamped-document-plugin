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

/**
 * Where the reader is, in the one coordinate every view of a document shares: a point in a line
 * of the document, and how far down the viewport that point stands.
 *
 * <p>Each view keeps its own place in its own terms — the Reading and Source views a block and
 * how far down it, the Page layout a unit's line on a page, the Graph view a row of its tree —
 * and none of those means anything in another view. Every view is drawn from the same stored
 * lines, though, as a selection is, so a switch from one view to another carries this place:
 * the line the reader was looking at is put where it stood in the viewport, and the reader
 * finds it without looking for it.
 *
 * <p>A line can be drawn far taller in one view than in another: a tree, a chart or a table
 * written in four lines is a row each in the Source view and hundreds of points in the Reading
 * view. So the place says how far down the line's own extent the point is ({@code within}), and
 * a switch back and forth returns to the same point of the drawing rather than to the top of a
 * line's share of it.
 *
 * @param ordinal the line's ordinal in the shown assembly, as {@link LineSelection} counts lines;
 *                a line shown twice, in an abstract and in the body, has an ordinal for each
 * @param height  how far down the viewport the point stands: 0 at the top edge, 1 at the bottom
 * @param within  how far down the line's extent the point is: 0 the top of the row the line
 *                begins in, 1 the top of what follows it
 */
record LinePlace(int ordinal, double height, double within) {

    /** The middle of the viewport, where the line looked at is taken from when no selection is in view. */
    static final double MIDDLE = 0.5;

    /** A place is always in the viewport: a point above it is put at the top edge, one below it at the bottom. */
    LinePlace {
        height = Double.isNaN(height) ? MIDDLE : Math.clamp(height, 0, 1);
        within = Double.isNaN(within) ? 0 : Math.clamp(within, 0, 1);
    }

    /**
     * A place at the top of a line's row.
     *
     * @param ordinal the line
     * @param height  how far down the viewport the row's top stands
     */
    LinePlace(int ordinal, double height) {
        this(ordinal, height, 0);
    }

    /**
     * @param height a height in the viewport, 0 the top edge and 1 the bottom
     * @return whether that height is in the viewport, its edges included
     */
    static boolean inView(double height) {
        return !Double.isNaN(height) && height >= 0 && height <= 1;
    }
}
