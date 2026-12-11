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

import javafx.animation.AnimationTimer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DocumentGoToIT} in a window that is laid out four times a second.
 *
 * <p>A card is given a place as soon as it is made, and a busy machine lays a new window out late: the place
 * is then put, and a test reads the view, before the window's first layout pass. At sixty passes a second that
 * order came up about one run in twenty-five, and more often on a build agent (Reactor Test 429 and 430,
 * 2026-12-10 and 12-11). At four it comes up on every run, so what goes wrong before the first pass fails here
 * each time: a place put against a viewport that has no bounds yet, a link looked for below controls that have
 * no skins yet.
 *
 * <p>JavaFX reads the rate once, as its toolkit starts, and each test class has a JVM of its own.
 */
class DocumentGoToSlowPassesIT extends DocumentGoToIT {

    /** Layout passes a second. */
    private static final int PASSES = 4;

    static {
        System.setProperty("javafx.animation.pulse", Integer.toString(PASSES));
    }

    @Test
    void theWindowIsLaidOutFourTimesASecond() throws Exception {
        int[] pulses = {0};
        AnimationTimer counter = new AnimationTimer() {
            @Override
            public void handle(long now) {
                pulses[0]++;
            }
        };
        onFx(() -> {
            counter.start();
            return null;
        });
        Thread.sleep(2000);
        int counted = onFx(() -> {
            counter.stop();
            return pulses[0];
        });
        assertTrue(counted > 0 && counted <= 3 * PASSES, "the toolkit took the rate asked for: " + counted + " pulses in two seconds");
    }
}
