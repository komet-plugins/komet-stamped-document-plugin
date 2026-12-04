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

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Carries the reader's place ({@link LinePlace}) from view to view, so switching back and forth
 * without moving returns to the same place, however differently the views draw it.
 *
 * <p>A view reads a place from what is at the middle of its viewport. Read again in a view the
 * place was just put in, it can come out a line off: the Source view has rows the Reading view
 * lacks (blank lines, markup, attributes) and the Reading view draws a few lines as a tall
 * figure. So the place carried into a view is kept, and is the place carried out of it again,
 * for as long as the view still reads what it read once the place was put there: until the
 * reader scrolls or selects. From then on the view's own reading is the place.
 *
 * <p>Used on the JavaFX application thread.
 */
final class ViewPlaces {

    /** How far a view's reading may move, as a share of the viewport, and still be the place put there: a few points. */
    private static final double STILL = 0.005;
    /** How far down a line's extent a reading may move and still be the place put there. */
    private static final double STILL_WITHIN = 0.02;

    /** The place last carried into a view, or null. */
    private LinePlace carried;
    /** Whether that place now stands in the view: until it does, the view's own reading means nothing. */
    private boolean placed;
    /** What the view read as its place once the place stood there; null when it read nothing. */
    private LinePlace placedReads;

    /**
     * The place to carry out of the view shown.
     *
     * @param read what the view reads as its place now
     * @return the place carried into the view while the reader has not moved since, else the view's reading
     */
    Optional<LinePlace> take(Optional<LinePlace> read) {
        if (carried == null) {
            return read;
        }
        if (!placed || read.isEmpty()) {
            return Optional.of(carried);
        }
        return placedReads != null && near(read.get(), placedReads) ? Optional.of(carried) : read;
    }

    /**
     * Says a place is being put in a view.
     *
     * @param place  the place
     * @param reader what the view reads as its place, asked once the place stands there
     * @return what to run once the place stands in the view
     */
    Runnable putting(LinePlace place, Supplier<Optional<LinePlace>> reader) {
        carried = place;
        placed = false;
        placedReads = null;
        return () -> {
            if (carried == place) {
                placed = true;
                placedReads = reader.get().orElse(null);
            }
        };
    }

    /** Forgets the place carried: another document is shown. */
    void forget() {
        carried = null;
        placed = false;
        placedReads = null;
    }

    private static boolean near(LinePlace a, LinePlace b) {
        return a.ordinal() == b.ordinal() && Math.abs(a.height() - b.height()) <= STILL && Math.abs(a.within() - b.within()) <= STILL_WITHIN;
    }
}
