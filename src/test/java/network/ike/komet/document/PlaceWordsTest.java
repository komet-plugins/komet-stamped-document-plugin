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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where words a reader selected in one view stand in a line's text as another view draws it. */
class PlaceWordsTest {

    @Test
    void aPhraseIsFoundWholeWhateverItsCaseAndSpacing() {
        List<int[]> found = PlaceWords.ranges("The share who are Left Dependent after a rupture", "left   dependent");
        assertEquals(1, found.size());
        assertArrayEquals(new int[] {18, 32}, found.getFirst());
    }

    @Test
    void everyPlaceThePhraseStandsIsFound() {
        List<int[]> found = PlaceWords.ranges("a rupture, then a rupture", "rupture");
        assertEquals(2, found.size());
        assertArrayEquals(new int[] {2, 9}, found.get(0));
        assertArrayEquals(new int[] {18, 25}, found.get(1));
    }

    @Test
    void whereMarkupStandsBetweenTheWordsEachWordIsFoundOnItsOwn() {
        // read as "people left dependent", written in the source with its markup
        String source = "count = [1,1] k:Dependents[people left dependent] @id=rda-rupture-dependents";
        assertFalse(PlaceWords.ranges(source, "people left dependent").isEmpty(), "the phrase stands whole here");
        List<int[]> words = PlaceWords.ranges("The *dependence* share is 25%", "the dependence share");
        assertTrue(words.size() >= 3, "each of the three words is found: " + words.size());
        assertEquals("dependence", "The *dependence* share is 25%".substring(words.get(1)[0], words.get(1)[1]));
    }

    @Test
    void wordsShorterThanThreeLettersAreNotLookedForOnTheirOwn() {
        assertTrue(PlaceWords.ranges("of a to be", "a * of").isEmpty());
    }

    @Test
    void noWordsMarkNothing() {
        assertTrue(PlaceWords.ranges("some text", "").isEmpty());
        assertTrue(PlaceWords.ranges("", "text").isEmpty());
        assertFalse(PlaceWords.NONE.any());
        assertTrue(new PlaceWords(" text ", 3).any());
        assertEquals("text", new PlaceWords(" text ", 3).words());
    }
}
