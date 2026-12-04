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
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import network.ike.komet.document.surface.print.settings.PrintSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The Page layout's sheets two to a row, as a book lies open: the first page alone on the right, then each
 * pair side by side; a pair wider than its room drawn smaller to fit; the reader kept at their page when
 * the sheets are stood the other way.
 */
class PageStackTwoAcrossTest {

    private static final double PAGE_WIDTH = 612;
    private static final double PAGE_HEIGHT = 792;
    /** Where each page's one line stands, from the page's top. */
    private static final double LINE_TOP = 72;

    @BeforeAll
    static void startJavaFx() {
        try {
            Class.forName("com.sun.glass.ui.monocle.MonoclePlatformFactory");
            System.setProperty("glass.platform", "Monocle");
            System.setProperty("monocle.platform", "Headless");
            System.setProperty("prism.order", "sw");
            System.setProperty("prism.text", "t2k");
            System.setProperty("java.awt.headless", "true");
        } catch (ClassNotFoundException ignored) {
            // the default toolkit
        }
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyRunning) {
            // started by another test
        }
    }

    /** A document of so many pages, each with one line. */
    private static PageStackView.Content pages(int count) {
        return new PageStackView.Content() {
            @Override
            public int pageCount() {
                return count;
            }

            @Override
            public List<PageStackView.Placed> lines(int page) {
                Region line = new Region();
                return List.of(new PageStackView.Placed(line, 72, LINE_TOP + 10, 10, 468, 14, false));
            }

            @Override
            public List<PageStackView.Place> places(int page) {
                return List.of(new PageStackView.Place(page, 0, LINE_TOP));
            }

            @Override
            public List<PageStackView.Mark> marginalia(int page) {
                return List.of();
            }

            @Override
            public String section(int page) {
                return "";
            }
        };
    }

    private static PageStackView stack(double roomWidth, int pageCount, boolean two) throws Exception {
        PageStackView made = onFx(() -> {
            PageStackView stack = new PageStackView(PrintSettings.DEFAULT, PAGE_WIDTH, PAGE_HEIGHT, "A document");
            new Scene(stack, roomWidth, 900);
            stack.setTwoAcross(two);
            stack.show(pages(pageCount));
            return stack;
        });
        settle(made);
        return made;
    }

    /** Where a page's sheet stands in the window. */
    private static Bounds sheet(PageStackView stack, int page) throws Exception {
        return onFx(() -> {
            Node sheet = stack.lookup("#stampedDocumentPage" + (page + 1));
            return sheet.localToScene(sheet.getBoundsInLocal());
        });
    }

    @Test
    void oneToARowTheSheetsStandOneUnderAnother() throws Exception {
        PageStackView stack = stack(1400, 6, false);
        Bounds first = sheet(stack, 0);
        Bounds second = sheet(stack, 1);
        assertEquals(first.getMinX(), second.getMinX(), 0.5, "in one column");
        assertEquals(first.getMaxY() + PageStackView.GAP, second.getMinY(), 0.5, "with the gap between them");
        assertEquals(PAGE_WIDTH, first.getWidth(), 0.5, "at a point per pixel");
        assertEquals(OptionalInt.empty(), onFx(() -> stack.facing(1)), "no page stands beside another");
    }

    @Test
    void twoToARowTheFirstPageStandsAloneOnTheRightAndThenThePairs() throws Exception {
        PageStackView stack = stack(1400, 6, true);
        Bounds first = sheet(stack, 0);
        Bounds second = sheet(stack, 1);
        Bounds third = sheet(stack, 2);
        Bounds fourth = sheet(stack, 3);
        assertEquals(1, onFx(stack::zoom), 0.0001, "room for a pair: a point per pixel");
        assertEquals(third.getMinX(), first.getMinX(), 0.5, "the first page is on the right, where the odd pages are");
        assertEquals(second.getMinY(), third.getMinY(), 0.5, "the second and third pages share a row");
        assertEquals(second.getMaxX() + PageStackView.SPINE, third.getMinX(), 0.5, "meeting at the spine");
        assertEquals(first.getMaxY() + PageStackView.GAP, second.getMinY(), 0.5, "under the first page's row");
        assertEquals(second.getMinX(), fourth.getMinX(), 0.5, "the fourth page is on the left of the next row");
        assertEquals(second.getMaxY() + PageStackView.GAP, fourth.getMinY(), 0.5);
        assertEquals(700, (second.getMinX() + third.getMaxX()) / 2, 8, "the pair stands in the middle of the room");
        assertEquals(OptionalInt.empty(), onFx(() -> stack.facing(0)), "the first page stands alone");
        assertEquals(OptionalInt.of(2), onFx(() -> stack.facing(1)));
        assertEquals(OptionalInt.of(1), onFx(() -> stack.facing(2)));
        assertEquals(OptionalInt.empty(), onFx(() -> stack.facing(5)), "a last even page has none beside it");
    }

    @Test
    void aPairWiderThanItsRoomIsDrawnSmallerToFit() throws Exception {
        PageStackView stack = stack(1000, 6, true);
        double zoom = onFx(stack::zoom);
        assertTrue(zoom < 1 && zoom > PageStackView.LEAST_ZOOM, "drawn smaller, not as small as it may be: " + zoom);
        Bounds second = sheet(stack, 1);
        Bounds third = sheet(stack, 2);
        assertEquals(PAGE_WIDTH * zoom, second.getWidth(), 0.5, "each sheet at the stack's zoom");
        assertTrue(second.getMinX() >= 0 && third.getMaxX() <= 1000, "the pair is within the room: " + second.getMinX() + " to " + third.getMaxX());
        assertFalse(onFx(() -> stack.lookupAll(".scroll-bar").stream()
                .anyMatch(bar -> bar instanceof javafx.scene.control.ScrollBar b
                        && b.getOrientation() == javafx.geometry.Orientation.HORIZONTAL && b.isVisible())),
                "so nothing scrolls sideways");
    }

    @Test
    void inVeryLittleRoomAPairIsDrawnNoSmallerThanItMayBe() throws Exception {
        PageStackView stack = stack(400, 6, true);
        assertEquals(PageStackView.LEAST_ZOOM, onFx(stack::zoom), 0.0001);
    }

    @Test
    void oneToARowASheetIsNeverDrawnSmaller() throws Exception {
        PageStackView stack = stack(400, 6, false);
        assertEquals(1, onFx(stack::zoom), 0.0001, "one page in a narrow room scrolls sideways, as on a card");
    }

    @Test
    void theReaderStaysAtTheirPageWhenTheSheetsAreStoodTheOtherWay() throws Exception {
        PageStackView stack = stack(1000, 12, false);
        onFx(() -> {
            stack.scrollToPage(7);
            return null;
        });
        settle(stack);
        assertEquals(7, onFx(() -> stack.currentPageProperty().get()), "at the eighth page first");
        PageStackView.Anchor before = onFx(() -> stack.anchor().orElseThrow());

        onFx(() -> {
            stack.setTwoAcross(true);
            return null;
        });
        settle(stack);
        assertEquals(7, onFx(() -> stack.currentPageProperty().get()), "the eighth page is the left of its pair, and still under the eye");
        PageStackView.Anchor two = onFx(() -> stack.anchor().orElseThrow());
        assertEquals(before.unit(), two.unit(), "the same line is at the top");
        assertEquals(before.offset(), two.offset(), 1.5, "as far from the top as it was");
        assertTrue(onFx(() -> stack.isBuilt(7) && stack.isBuilt(8)), "both pages of the pair in view are built");
        assertFalse(onFx(() -> stack.isBuilt(0)), "and a page far above is not");

        onFx(() -> {
            stack.setTwoAcross(false);
            return null;
        });
        settle(stack);
        assertEquals(7, onFx(() -> stack.currentPageProperty().get()), "and back");
        assertEquals(before.unit(), onFx(() -> stack.anchor().orElseThrow()).unit());
    }

    /** A few pulses, for the stack to lay out and to answer what the layout found. */
    private static void settle(PageStackView stack) throws Exception {
        for (int i = 0; i < 6; i++) {
            onFx(() -> {
                stack.applyCss();
                stack.layout();
                return null;
            });
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> body) throws Exception {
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
