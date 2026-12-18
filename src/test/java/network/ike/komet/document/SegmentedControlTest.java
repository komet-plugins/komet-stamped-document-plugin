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

import javafx.application.Platform;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The segmented control's selection, with its real toggles on the FX thread: a control always has
 * one segment selected, but for one made to stand unanswered, which has none until one is chosen
 * and none again once it is cleared.
 */
class SegmentedControlTest {

    @BeforeAll
    static void startFx() throws Exception {
        HeadlessFx.select();
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            started.countDown();
        }
        assertTrue(started.await(30, TimeUnit.SECONDS), "the FX toolkit started");
    }

    private static <T> T onFx(Supplier<T> work) throws Exception {
        CompletableFuture<T> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(work.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(30, TimeUnit.SECONDS);
    }

    private static ToggleButton segment(SegmentedControl<String> control, String id) {
        return (ToggleButton) control.lookup("#" + id);
    }

    @Test
    void aControlAlwaysHasOneSegmentSelected() throws Exception {
        List<String> seen = onFx(() -> {
            List<String> values = new ArrayList<>();
            SegmentedControl<String> control = new SegmentedControl<>(List.of("yes", "no"), each -> each, each -> null, each -> "seg-" + each);
            values.add(control.getValue());
            segment(control, "seg-no").fire();
            values.add(control.getValue());
            // a click on the selected segment, and a clear, leave it selected
            segment(control, "seg-no").fire();
            values.add(control.getValue());
            control.clear();
            values.add(control.getValue());
            values.add(String.valueOf(segment(control, "seg-no").isSelected()));
            return values;
        });

        assertEquals(List.of("yes", "no", "no", "no", "true"), seen);
    }

    @Test
    void anUnansweredControlHasNoSelectionUntilOneIsChosenAndNoneOnceCleared() throws Exception {
        List<String> seen = onFx(() -> {
            List<String> values = new ArrayList<>();
            List<String> changes = new ArrayList<>();
            SegmentedControl<String> control = SegmentedControl.unanswered(List.of("yes", "no", "unknown"), each -> each,
                    each -> null, each -> "seg-" + each);
            control.valueProperty().addListener((obs, was, is) -> changes.add(String.valueOf(is)));
            values.add(String.valueOf(control.getValue()));
            values.add(String.valueOf(control.selectedToggle()));
            segment(control, "seg-no").fire();
            values.add(control.getValue());
            // a click on the selected segment does not take the answer away
            segment(control, "seg-no").fire();
            values.add(control.getValue());
            control.clear();
            values.add(String.valueOf(control.getValue()));
            values.add(String.valueOf(segment(control, "seg-no").isSelected()));
            control.select("unknown");
            values.add(control.getValue());
            values.add(String.join(",", changes));
            return values;
        });

        assertEquals(List.of("null", "null", "no", "no", "null", "false", "unknown", "no,null,unknown"), seen);
    }

    @Test
    void clearingAnUnansweredControlWithNothingChosenChangesNothing() throws Exception {
        assertNull(onFx(() -> {
            SegmentedControl<String> control = SegmentedControl.unanswered(List.of("yes", "no"), each -> each, each -> null, each -> "seg-" + each);
            control.clear();
            return control.getValue();
        }));
    }
}
