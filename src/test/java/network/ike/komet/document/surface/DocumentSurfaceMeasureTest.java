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

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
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
 * A document in room wider than its measure grows with the room: its body takes most of the further room
 * and its margins the rest, so a document that fills a journal's window has longer lines and more room
 * beside them in a wider window. With no measure, or in room no wider than the measure, the blocks take
 * the room at the grid's own proportions.
 */
class DocumentSurfaceMeasureTest {

    private static final double MEASURE = 650;
    /** What the stacked blocks keep clear at either side, inside the measure. */
    private static final double SIDES = 20;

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

    private static DocumentSurface surface(double roomWidth) throws Exception {
        return surface(roomWidth, 0, 0);
    }

    /** A surface of five blocks, each with a mark in either margin when the surface is given margin tracks. */
    private static DocumentSurface surface(double roomWidth, int leftTracks, int rightTracks) throws Exception {
        return onFx(() -> {
            DocumentSurface s = new DocumentSurface(null);
            List<DocumentBlock> blocks = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                Region body = new Region();
                body.setPrefHeight(40);
                body.setMinHeight(40);
                body.setMaxWidth(Double.MAX_VALUE);
                DocumentBlock block = DocumentBlock.of(body, "block " + i).withEstimatedHeight(40);
                if (leftTracks > 0 || rightTracks > 0) {
                    block = block.withMarginalia(mark(), mark());
                }
                blocks.add(block);
            }
            new Scene(s, roomWidth, 500);
            s.setMarginTracks(leftTracks, rightTracks);
            s.setBlocks(blocks);
            return s;
        });
    }

    /** A margin's mark, as wide as its margin. */
    private static Region mark() {
        Region mark = new Region();
        mark.setMinHeight(10);
        mark.setMaxWidth(Double.MAX_VALUE);
        javafx.scene.layout.GridPane.setFillWidth(mark, true);
        javafx.scene.layout.GridPane.setHgrow(mark, javafx.scene.layout.Priority.ALWAYS);
        return mark;
    }

    /** Where a node stands in the window. */
    private static Bounds inWindow(javafx.scene.Node node) throws Exception {
        return onFx(() -> node.localToScene(node.getBoundsInLocal()));
    }

    /** Where the first block stands in the window. */
    private static Bounds firstBlock(DocumentSurface surface) throws Exception {
        return onFx(() -> {
            javafx.scene.Node node = surface.block(0).stackNode();
            return node.localToScene(node.getBoundsInLocal());
        });
    }

    @Test
    void inAWideRoomTheBlocksGrowAndKeepRoomAtEitherSide() throws Exception {
        DocumentSurface surface = surface(1400);
        onFx(() -> {
            surface.setMeasure(MEASURE);
            return null;
        });
        settle(surface);
        double room = onFx(() -> ((javafx.scene.control.ScrollPane) surface.bodyRegion()).getViewportBounds().getWidth());
        ReadingMeasure.Shares shares = ReadingMeasure.shares(room, MEASURE, SIDES / 2, DocumentSurface.TRACKS, 0, 0);
        Bounds block = firstBlock(surface);
        assertEquals(shares.body(), block.getWidth(), 2, "the blocks are as wide as the body's share of the room");
        assertTrue(block.getWidth() > MEASURE, "which is wider than the measure");
        assertTrue(block.getWidth() < room - SIDES - 100, "and leaves room at either side");
        assertEquals(shares.leftSide(), block.getMinX(), 2, "the room at their left is the margin's share");
    }

    @Test
    void inAWideRoomTheMarginsGrowLessThanTheBody() throws Exception {
        DocumentSurface atMeasure = surface(MEASURE, 2, 2);
        DocumentSurface wide = surface(1400, 2, 2);
        for (DocumentSurface surface : List.of(atMeasure, wide)) {
            onFx(() -> {
                surface.setMeasure(MEASURE);
                return null;
            });
            settle(surface);
        }
        double bodyAt = inWindow(onFx(() -> atMeasure.block(0).node())).getWidth();
        double bodyWide = inWindow(onFx(() -> wide.block(0).node())).getWidth();
        double marginAt = inWindow(onFx(() -> atMeasure.block(0).rightMarginalia())).getWidth();
        double marginWide = inWindow(onFx(() -> wide.block(0).rightMarginalia())).getWidth();
        double leftAt = inWindow(onFx(() -> atMeasure.block(0).leftMarginalia())).getWidth();
        double leftWide = inWindow(onFx(() -> wide.block(0).leftMarginalia())).getWidth();
        assertTrue(bodyWide > bodyAt + 400, "the body takes most of the further room: " + bodyAt + " to " + bodyWide);
        assertTrue(marginWide > marginAt + 60, "the right margin grows too: " + marginAt + " to " + marginWide);
        assertTrue(leftWide > leftAt + 60, "and the left: " + leftAt + " to " + leftWide);
        assertTrue(marginWide - marginAt < (bodyWide - bodyAt) / 4, "each margin by much less than the body");
        assertTrue(marginWide / bodyWide < marginAt / bodyAt, "so the margins are a smaller part of a wider row");
    }

    @Test
    void inARoomNoWiderThanTheMeasureTheBlocksTakeTheRoom() throws Exception {
        DocumentSurface surface = surface(600);
        onFx(() -> {
            surface.setMeasure(MEASURE);
            return null;
        });
        settle(surface);
        assertEquals(600 - SIDES, firstBlock(surface).getWidth(), 4, "the blocks take the room, less its sides");
    }

    @Test
    void withNoMeasureTheBlocksTakeTheRoom() throws Exception {
        DocumentSurface surface = surface(1400);
        settle(surface);
        assertEquals(1400 - SIDES, firstBlock(surface).getWidth(), 4, "no measure was set: the blocks take the room");
    }

    @Test
    void aMeasureTakenAwayGivesTheRoomBack() throws Exception {
        DocumentSurface surface = surface(1400);
        onFx(() -> {
            surface.setMeasure(MEASURE);
            return null;
        });
        settle(surface);
        assertTrue(firstBlock(surface).getWidth() < 1400 - SIDES - 100, "with room kept at either side first");
        onFx(() -> {
            surface.setMeasure(-1);
            return null;
        });
        settle(surface);
        assertEquals(1400 - SIDES, firstBlock(surface).getWidth(), 4, "a view that takes the window, as the source lines do");
    }

    /** A few pulses, for the surface to lay out and the measure to be applied to what the layout found. */
    private static void settle(DocumentSurface surface) throws Exception {
        for (int i = 0; i < 6; i++) {
            onFx(() -> {
                surface.applyCss();
                surface.layout();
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
