/*
 * Copyright © 2025 Integrated Knowledge Management (support@ikm.dev)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document.surface;

/**
 * The widths the cards of a decision open at, in ems of their base size. A line of prose reads
 * best at about 66 characters, about 33 ems, so that is the document's eight-track {@code body}
 * and its twelve-track grid is 50 ems; the assistant beside it holds a single column of
 * conversation, about 30 ems. Two cards at their measures are the "double wide" pair.
 */
public final class ReadingMeasure {

    /** The document's twelve-track grid, in ems. */
    static final double DOCUMENT_EMS = 50;
    /** The conversation's single column, in ems. */
    static final double ASSISTANT_EMS = 30;
    /** What a window takes from its surface: its border, 8, and the surface's scroll bar, 14. */
    private static final double CHROME = 22;

    private ReadingMeasure() {
    }

    /**
     * The width of a document card's window.
     *
     * @param base the surface's base font size
     * @return the window's width, in points
     */
    public static double documentWindow(double base) {
        return DOCUMENT_EMS * base + CHROME;
    }

    /**
     * The width of a document's surface on a card: its twelve-track grid. It is the least a document is
     * laid out for at the grid's own proportions; in room wider than this its body and its margins share
     * the further room ({@link #shares}).
     *
     * @param base the surface's base font size
     * @return the surface's width, in points
     */
    public static double documentSurface(double base) {
        return DOCUMENT_EMS * base;
    }

    /**
     * Of the room a document is given beyond its measure, the part its two margins take between them. The
     * body takes the rest, so the text grows with the window and the margins grow less: room for a comment
     * beside the text, without the text giving up most of what the window added.
     */
    public static final double MARGIN_SHARE = 0.25;

    /**
     * How a document's room is shared across it, in points from left to right: the clear room at the left,
     * the left margin's column, the body's, the right margin's, and the clear room at the right. The gaps
     * between the columns are counted in the columns.
     *
     * @param leftSide  what is kept clear at the left of the blocks
     * @param left      the left margin's column, 0 when the document has none
     * @param body      the body's column
     * @param right     the right margin's column, 0 when the document has none
     * @param rightSide what is kept clear at the right of the blocks
     */
    public record Shares(double leftSide, double left, double body, double right, double rightSide) {

        /** @return the blocks' row: the two margins and the body */
        public double row() {
            return left + body + right;
        }

        /** @return the left margin's part of the row, in hundredths */
        public double leftPercent() {
            return row() <= 0 ? 0 : 100 * left / row();
        }

        /** @return the body's part of the row, in hundredths */
        public double bodyPercent() {
            return row() <= 0 ? 100 : 100 * body / row();
        }

        /** @return the right margin's part of the row, in hundredths */
        public double rightPercent() {
            return row() <= 0 ? 0 : 100 * right / row();
        }
    }

    /**
     * Shares a document's room between its body and its margins. In room no wider than the measure, or with
     * no measure, the blocks take the room less a little at either side, and the margins are the tracks of
     * the twelve-track grid they were given. In room wider than the measure the grid stands as it does at
     * the measure and the further room is shared: {@link #MARGIN_SHARE} of it to the two margins, half
     * each, and the rest to the body. A side with no margin column takes its half as clear room, so the
     * body stands where it would with the column there.
     *
     * @param room        the width the document is given
     * @param measure     the document's measure, the room at the blocks' sides included; not positive for none
     * @param side        what the blocks keep clear at either side
     * @param tracks      the grid's track count
     * @param leftTracks  the left margin's tracks, 0 for none
     * @param rightTracks the right margin's tracks, 0 for none
     * @return the shares, which add up to the room
     */
    public static Shares shares(double room, double measure, double side, int tracks, int leftTracks, int rightTracks) {
        int bodyTracks = tracks - leftTracks - rightTracks;
        if (measure <= 0 || room <= measure) {
            // a room not yet laid out is given a row all the same, so its columns have the grid's proportions
            double row = Math.max(tracks, room - 2 * side);
            return new Shares(side, row * leftTracks / tracks, row * bodyTracks / tracks, row * rightTracks / tracks, side);
        }
        double grid = measure - 2 * side;
        double further = room - measure;
        double margin = Math.floor(further * MARGIN_SHARE / 2);
        double left = leftTracks > 0 ? grid * leftTracks / tracks + margin : 0;
        double right = rightTracks > 0 ? grid * rightTracks / tracks + margin : 0;
        double leftSide = side + (leftTracks > 0 ? 0 : margin);
        double rightSide = side + (rightTracks > 0 ? 0 : margin);
        return new Shares(leftSide, left, room - leftSide - left - right - rightSide, right, rightSide);
    }

    /**
     * The width of an assistant card's window beside a document.
     *
     * @param base the surface's base font size
     * @return the window's width, in points
     */
    public static double assistantWindow(double base) {
        return ASSISTANT_EMS * base + CHROME;
    }
}
