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
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import network.ike.komet.document.surface.print.settings.PrintSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The Page layout's part of keeping the reader's place across views ({@link LinePlace}): the
 * stack puts a unit's line at a height in its viewport, and reads back the line at a height,
 * one page to a row and two.
 */
class PageStackLinePlaceTest {

    private static final double PAGE_WIDTH = 612;
    private static final double PAGE_HEIGHT = 792;
    private static final double WINDOW_HEIGHT = 900;
    /** Each page's lines: the first at 72 points from the page's top, one every 20 points, to the foot margin. */
    private static final double FIRST_LINE = 72;
    private static final double PITCH = 20;
    private static final int LINES = 32;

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

    @Test
    void aLinePutAtTheMiddleIsTheLineReadAtTheMiddle() throws Exception {
        PageStackView stack = stack(12, false);
        int unit = unit(5, 10);
        onFx(() -> {
            stack.placeLine(unit, 0, LinePlace.MIDDLE);
            return null;
        });
        settle(stack);
        PageStackView.Anchor read = onFx(() -> stack.anchorAt(LinePlace.MIDDLE).orElseThrow());
        assertEquals(unit, read.unit(), "the line put at the middle is read there");
        assertEquals(LinePlace.MIDDLE, onFx(() -> stack.heightOf(read)), 1 / WINDOW_HEIGHT, "with its top at the middle");
        assertEquals(LinePlace.MIDDLE, onFx(() -> stack.heightOf(unit, 0)), 1 / WINDOW_HEIGHT);
        assertEquals(5, onFx(() -> stack.currentPageProperty().get()), "on its page");
    }

    @Test
    void aHeightBetweenTwoLinesReadsTheLineAboveIt() throws Exception {
        PageStackView stack = stack(12, false);
        int unit = unit(3, 4);
        onFx(() -> {
            stack.placeLine(unit, 0, 0.25);
            return null;
        });
        settle(stack);
        double below = 0.25 + (PITCH / 2) / WINDOW_HEIGHT;
        assertEquals(unit, onFx(() -> stack.anchorAt(below).orElseThrow()).unit(), "half a line below a line's top is still that line's row");
        assertTrue(onFx(() -> stack.heightOf(unit(3, 5), 0)) > below, "and the next line begins below it");
    }

    @Test
    void twoPagesToARowTheLeftPageIsRead() throws Exception {
        PageStackView stack = stack(12, true);
        int unit = unit(7, 12);                          // the eighth and ninth pages share a row, the eighth on the left
        onFx(() -> {
            stack.placeLine(unit, 0, 0.4);
            return null;
        });
        settle(stack);
        PageStackView.Anchor read = onFx(() -> stack.anchorAt(0.4).orElseThrow());
        assertEquals(unit, read.unit(), "the line put there is read there");
        assertEquals(0.4, onFx(() -> stack.heightOf(read)), 1 / WINDOW_HEIGHT);
    }

    @Test
    void aHeightInTheGapBetweenPagesReadsTheLastLineAboveIt() throws Exception {
        PageStackView stack = stack(12, false);
        int last = unit(2, LINES - 1);
        onFx(() -> {
            stack.placeLine(last, 0, 0.2);
            return null;
        });
        settle(stack);
        // below the page's last line and its foot margin, in the gap before the next sheet
        double gap = 0.2 + (PAGE_HEIGHT - (FIRST_LINE + (LINES - 1) * PITCH) + PageStackView.GAP / 2) / WINDOW_HEIGHT;
        assertEquals(last, onFx(() -> stack.anchorAt(gap).orElseThrow()).unit(), "the page's last line is still the place");
    }

    /** A unit for each line of each page: the page's lines are numbered on from the last page's. */
    private static int unit(int page, int line) {
        return page * LINES + line;
    }

    /** A document of so many pages, each of {@link #LINES} lines, each line a unit of its own. */
    private static PageStackView.Content pages(int count) {
        return new PageStackView.Content() {
            @Override
            public int pageCount() {
                return count;
            }

            @Override
            public List<PageStackView.Placed> lines(int page) {
                List<PageStackView.Placed> lines = new ArrayList<>();
                for (int i = 0; i < LINES; i++) {
                    lines.add(new PageStackView.Placed(new Region(), 72, FIRST_LINE + i * PITCH + 12, 12, 468, 16, false));
                }
                return lines;
            }

            @Override
            public List<PageStackView.Place> places(int page) {
                List<PageStackView.Place> places = new ArrayList<>();
                for (int i = 0; i < LINES; i++) {
                    places.add(new PageStackView.Place(unit(page, i), 0, FIRST_LINE + i * PITCH));
                }
                return places;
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

    private static PageStackView stack(int pageCount, boolean two) throws Exception {
        PageStackView made = onFx(() -> {
            PageStackView stack = new PageStackView(PrintSettings.DEFAULT, PAGE_WIDTH, PAGE_HEIGHT, "A document");
            new Scene(stack, 1400, WINDOW_HEIGHT);
            stack.setTwoAcross(two);
            stack.show(pages(pageCount));
            return stack;
        });
        settle(made);
        assertEquals(1, onFx(made::zoom), 0.0001, "drawn at a point per pixel, so a page point is a window point");
        return made;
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
