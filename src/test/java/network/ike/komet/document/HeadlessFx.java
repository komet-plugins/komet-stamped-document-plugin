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
 * Selects Monocle's headless JavaFX platform for a test that needs the FX thread and a scene
 * graph. Every JavaFX test in the working set selects it, the Page layout tests that compare
 * JavaFX's pages with Typst's included: they pass under Monocle's text as well (2026-11-28).
 * Call it before {@code Platform.startup}; each test class runs in a JVM of its own, so the
 * choice holds for that class alone.
 *
 * <p>Why: the native macOS toolkit started by a user with no login session (a TeamCity agent run
 * as a LaunchDaemon) makes macOS 26 print an {@code NSXPCSharedListener ... 'ClientCallsAuxiliary'}
 * error on stderr for every test JVM, which the build report counts as a warning. Monocle puts
 * nothing on the screen of a machine that has one, either.</p>
 *
 * <p>Keep a shown stage at one size. A stage made smaller and then larger again has the render
 * thread throw {@code IllegalArgumentException: Too small int buffer size} for the first larger
 * frame: JavaFX reuses the larger frame's pixel buffer for the smaller one and, when the stage
 * grows, takes it again at the smaller frame's length ({@code QueuedPixelSource.getUnusedPixels}).
 * It is on stderr only, and the build report counts each line of the stack trace as a warning. To
 * try a narrower card, put the node in a {@code StackPane} and set its max width, as
 * {@code TableStackIT} does.</p>
 *
 * <p>The native toolkit also starts a display link as its timer class loads, with no setting
 * to turn it off. On a build agent whose display is asleep, every JVM that started it printed
 * four {@code CVDisplayLink ... error: -6661} lines, until the Page layout tests moved to
 * Monocle too.</p>
 */
public final class HeadlessFx {

    /**
     * The headless screen, as Monocle's {@code headless.geometry} reads it: width, height and bits
     * a pixel. Monocle's own screen is 1280 by 800, and a window taller than its screen makes the
     * render thread throw {@code BufferOverflowException} from {@code UploadingPainter} on every
     * frame it draws: on stderr only, so no test fails, and the build report counts each line of
     * each stack trace as a warning. This screen holds the tallest scene a test here shows
     * (900 by 1400).
     */
    static final String SCREEN = "1600x1600-32";

    private HeadlessFx() {
    }

    /** Selects Monocle headless when it is on the class path; otherwise leaves the default toolkit. */
    public static void select() {
        try {
            Class.forName("com.sun.glass.ui.monocle.MonoclePlatformFactory");
        } catch (ClassNotFoundException noMonocle) {
            return;
        }
        System.setProperty("glass.platform", "Monocle");
        System.setProperty("monocle.platform", "Headless");
        System.setProperty("headless.geometry", SCREEN);
        System.setProperty("prism.order", "sw");
        System.setProperty("prism.text", "t2k");
        System.setProperty("java.awt.headless", "true");
    }

    /** How many times {@link #hideWindows} lets the JavaFX thread run what is queued after the windows are hidden. */
    private static final int DRAINS = 3;

    /**
     * Hides every window the toolkit shows, and returns once the JavaFX thread has run what was
     * queued behind it. A test class calls this before it stops the data store. A window left
     * showing is laid out again on the next pulse, and its rows may read the store: in
     * PlaceMarksIT the Graph view's tooltip asked for an author's name after the store had
     * stopped, and the exception it printed on the error output failed the build report's gate
     * in Reactor Test 398 to 401 (2026-12-04). A hidden window takes no pulse. The application
     * itself closes its windows before it stops its store.
     *
     * <p>Does nothing when the toolkit was never started, or when no window is left: a test that
     * hid its last window itself has, by the toolkit's default, ended the toolkit with it
     * (TableStackIT), and nothing is then laid out or run any more. Otherwise the toolkit is told
     * first not to end when the last window is hidden here, since it would then run nothing more
     * that is queued, and the wait for the queue would never end. The windows are counted from the
     * test's thread; the list changes only on the JavaFX thread, which a test has done with by then.
     *
     * @throws IllegalStateException when a window is showing and the JavaFX thread does not answer within ten seconds
     */
    public static void hideWindows() {
        if (javafx.stage.Window.getWindows().isEmpty()) {
            return;
        }
        javafx.application.Platform.setImplicitExit(false);
        for (int i = 0; i <= DRAINS; i++) {
            boolean hide = i == 0;
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            try {
                javafx.application.Platform.runLater(() -> {
                    try {
                        if (hide) {
                            for (javafx.stage.Window window : java.util.List.copyOf(javafx.stage.Window.getWindows())) {
                                window.hide();
                            }
                        }
                    } finally {
                        done.countDown();
                    }
                });
            } catch (IllegalStateException notStarted) {
                return;                                              // no toolkit: no window to hide
            }
            try {
                if (!done.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("the JavaFX thread did not answer within ten seconds");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while the windows were hidden", e);
            }
        }
    }
}
