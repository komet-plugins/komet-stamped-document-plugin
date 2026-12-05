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

import dev.ikm.komet.framework.controls.MarkTooltip;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * The eye beside the line a switch of view kept ({@link LinePlace}): it says "this is where you
 * were". It stands in a layer over the card's centre, in the margin left of the line's text, for
 * as long as the place is carried — the card takes it away when the reader scrolls, moves by key,
 * clicks or resizes the card, so it never has to follow the text. A hover shows, and never edits,
 * what the line is: its words at reading size, the section it is in, and the number of the figure
 * or table it belongs to, which the Source and Graph views do not draw and the pages may draw too
 * small to read.
 */
final class PlaceEye {

    /**
     * What a hover on the eye says.
     *
     * @param words   the line's words as the Reading view reads them
     * @param section the section the line is in, empty for none
     * @param label   the number of the figure or table the line belongs to, {@code Figure 3}; empty for none
     */
    record Info(String words, String section, String label) {
    }

    /** The eye's id, for the card's automation and tests. */
    static final String ID = "stampedDocumentPlaceEye";
    /** The tallest row the eye centres itself on: a line drawn taller, a figure's share, has the eye at its top. */
    private static final double ROW = 22;
    private static final double GAP = 4;
    private static final double WIDTH = 24;
    private static final double HEIGHT = 18;

    private final Pane layer = new Pane();
    private final StackPane eye;
    private final Tooltip tooltip = new Tooltip();

    PlaceEye() {
        layer.setPickOnBounds(false);                            // the layer lets every press through but the eye's
        layer.getStyleClass().add("stamped-document-place-layer");
        FontIcon icon = new FontIcon("mdi2e-eye-outline");
        icon.setIconSize(14);
        icon.setIconColor(Color.web("#8a5a00"));
        eye = new StackPane(icon);
        eye.setId(ID);
        eye.getStyleClass().add("stamped-document-place-eye");
        eye.setStyle("-fx-background-color: #FFF3CD; -fx-background-radius: 9; -fx-border-color: #F5B301; -fx-border-radius: 9;");
        // one size, whatever its style has or has not been applied: it is placed by its size
        eye.setMinSize(WIDTH, HEIGHT);
        eye.setPrefSize(WIDTH, HEIGHT);
        eye.setMaxSize(WIDTH, HEIGHT);
        eye.resize(WIDTH, HEIGHT);
        eye.setManaged(false);
        eye.setVisible(false);
        layer.getChildren().add(eye);
        tooltip.setShowDelay(Duration.millis(250));
        tooltip.setShowDuration(Duration.INDEFINITE);
        MarkTooltip.install(eye, tooltip);
    }

    /** @return the layer to stand over the card's centre, topmost */
    Pane layer() {
        return layer;
    }

    /** @return the eye, for tests */
    Node eye() {
        return eye;
    }

    /** @return whether the eye is shown */
    boolean showing() {
        return eye.isVisible();
    }

    /**
     * Shows the eye beside a line: left of where its text begins, on its first row.
     *
     * @param line where the line is drawn, in the scene: its text's left edge and its row's top
     * @param info what a hover says
     */
    void show(Bounds line, Info info) {
        Point2D at = layer.sceneToLocal(line.getMinX(), line.getMinY());
        if (at == null) {
            hide();
            return;
        }
        double row = Math.min(line.getHeight(), ROW);
        double x = Math.max(2, at.getX() - WIDTH - GAP);
        double y = at.getY() + (row - HEIGHT) / 2;
        if (y + HEIGHT < 0 || y > layer.getHeight()) {
            hide();                                              // the line stands out of the view: an eye at the edge would point at nothing
            return;
        }
        eye.resizeRelocate(x, Math.clamp(y, 0, Math.max(0, layer.getHeight() - HEIGHT)), WIDTH, HEIGHT);
        tooltip.setGraphic(content(info));
        eye.setVisible(true);
    }

    /** Takes the eye away. */
    void hide() {
        eye.setVisible(false);
        tooltip.hide();
    }

    /** The widest a hover's text stands before it wraps. */
    private static final double TEXT_WIDTH = 440;

    /** What a hover on the eye shows; package-private for tests. */
    static VBox content(Info info) {
        VBox box = new VBox(4);
        String head = info.label().isEmpty() ? info.section() : info.section().isEmpty() ? info.label() : info.label() + " · " + info.section();
        if (!head.isEmpty()) {
            box.getChildren().add(wrapped(head, Font.font("System", FontWeight.BOLD, 12)));
        }
        box.getChildren().add(wrapped(info.words().isEmpty() ? "Where you were" : info.words(), Font.font("System", 14)));
        return box;
    }

    /**
     * A label that wraps at a width of its own: as wide as its text, up to {@link #TEXT_WIDTH}. A
     * wrapping label given no width is measured as if every word wrapped, and a tooltip then
     * stands as tall as the screen.
     */
    private static Label wrapped(String text, Font font) {
        javafx.scene.text.Text probe = new javafx.scene.text.Text(text);
        probe.setFont(font);
        double width = Math.min(TEXT_WIDTH, Math.ceil(probe.getLayoutBounds().getWidth()) + 2);
        probe.setWrappingWidth(width);
        double height = Math.ceil(probe.getLayoutBounds().getHeight()) + 2;  // as tall as the lines it wraps to, at that width
        Label label = new Label(text);
        label.setFont(font);
        label.setWrapText(true);
        label.setMinSize(width, height);
        label.setPrefSize(width, height);
        label.setMaxSize(width, height);
        return label;
    }
}
