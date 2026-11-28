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
}
