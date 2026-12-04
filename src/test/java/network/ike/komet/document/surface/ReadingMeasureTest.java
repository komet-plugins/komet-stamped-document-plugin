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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How a document's room is shared between its body and its margins: at the grid's proportions up to the
 * document's measure, and beyond it the body taking most of the further room and the margins the rest.
 */
class ReadingMeasureTest {

    private static final double MEASURE = 650;
    private static final double SIDE = 10;
    private static final int TRACKS = 12;

    private static ReadingMeasure.Shares shares(double room, int left, int right) {
        return ReadingMeasure.shares(room, MEASURE, SIDE, TRACKS, left, right);
    }

    private static double sum(ReadingMeasure.Shares s) {
        return s.leftSide() + s.left() + s.body() + s.right() + s.rightSide();
    }

    @Test
    void atTheMeasureTheMarginsAreTheirTracksOfTheGrid() {
        ReadingMeasure.Shares at = shares(MEASURE, 2, 2);
        assertEquals(630, at.row(), 0.001, "the row is the measure less its sides");
        assertEquals(105, at.left(), 0.001, "two tracks of twelve");
        assertEquals(420, at.body(), 0.001, "eight tracks of twelve");
        assertEquals(105, at.right(), 0.001);
        assertEquals(MEASURE, sum(at), 0.001);
    }

    @Test
    void inLessRoomThanTheMeasureTheGridKeepsItsProportions() {
        ReadingMeasure.Shares narrow = shares(500, 2, 2);
        assertEquals(480, narrow.row(), 0.001);
        assertEquals(100.0 * 2 / 12, narrow.leftPercent(), 0.001);
        assertEquals(100.0 * 8 / 12, narrow.bodyPercent(), 0.001);
        assertEquals(100.0 * 2 / 12, narrow.rightPercent(), 0.001);
    }

    @Test
    void beyondTheMeasureTheBodyTakesMostOfTheFurtherRoomAndTheMarginsTheRest() {
        ReadingMeasure.Shares at = shares(MEASURE, 2, 2);
        ReadingMeasure.Shares wide = shares(MEASURE + 800, 2, 2);
        assertEquals(100, wide.left() - at.left(), 0.001, "an eighth of the further room to each margin");
        assertEquals(100, wide.right() - at.right(), 0.001);
        assertEquals(600, wide.body() - at.body(), 0.001, "three quarters of it to the body");
        assertEquals(SIDE, wide.leftSide(), 0.001, "a side with a margin column keeps no further room clear");
        assertEquals(MEASURE + 800, sum(wide), 0.001, "the shares are the whole room");
        assertTrue(wide.left() / wide.body() < at.left() / at.body(), "the margins grow less than the body does");
    }

    @Test
    void aSideWithNoMarginColumnTakesItsShareAsClearRoom() {
        ReadingMeasure.Shares none = shares(MEASURE + 800, 0, 0);
        assertEquals(SIDE + 100, none.leftSide(), 0.001);
        assertEquals(SIDE + 100, none.rightSide(), 0.001);
        assertEquals(0, none.left(), 0.001);
        assertEquals(630 + 600, none.body(), 0.001, "the grid at its measure, and three quarters of the further room");

        ReadingMeasure.Shares rightOnly = shares(MEASURE + 800, 0, 2);
        assertEquals(SIDE + 100, rightOnly.leftSide(), 0.001, "the left has no column: its share is clear room");
        assertEquals(SIDE, rightOnly.rightSide(), 0.001);
        assertEquals(105 + 100, rightOnly.right(), 0.001, "the right margin has its tracks and its share");
        assertEquals(MEASURE + 800, sum(rightOnly), 0.001);
    }

    @Test
    void withNoMeasureTheGridTakesTheRoomAtItsOwnProportions() {
        ReadingMeasure.Shares free = ReadingMeasure.shares(1400, -1, SIDE, TRACKS, 2, 2);
        assertEquals(1380, free.row(), 0.001);
        assertEquals(100.0 * 8 / 12, free.bodyPercent(), 0.001);
        assertEquals(SIDE, free.leftSide(), 0.001);
    }

    @Test
    void aRoomNotYetLaidOutStillHasTheGridsProportions() {
        ReadingMeasure.Shares unknown = shares(0, 2, 2);
        assertEquals(100.0 * 2 / 12, unknown.leftPercent(), 0.001);
        assertEquals(100.0 * 8 / 12, unknown.bodyPercent(), 0.001);
    }
}
