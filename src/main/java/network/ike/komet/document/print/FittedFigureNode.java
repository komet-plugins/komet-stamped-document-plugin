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
package network.ike.komet.document.print;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import network.ike.komet.document.DecisionFigure;
import network.ike.komet.document.surface.DocumentSurface;

/**
 * A figure drawn at its natural size when the column has room for it, and scaled down to the
 * column otherwise, never wider than what it is given and what the margins beside it lend.
 */
public final class FittedFigureNode extends Region {
    private final DecisionFigure figure;
    private final String family;
    private Pane drawn;
    private double drawnScale = -1;

    /**
     * Draws a figure.
     *
     * @param figure the figure
     * @param family the font family of its text, the one the figure's text was measured for
     */
    public FittedFigureNode(DecisionFigure figure, String family) {
        this.figure = figure;
        this.family = family;
        setMinWidth(0);
        redraw(1);
    }

    private void redraw(double scale) {
        if (drawnScale == scale) {
            return;
        }
        drawnScale = scale;
        drawn = FigureNode.of(figure, scale, family);
        getChildren().setAll(drawn);
    }

    private double scaleAt(double width) {
        if (width <= 0 || figure.width() <= 0) {
            return 1;
        }
        Insets bleed = DocumentSurface.bleedBeside(this, width);
        double available = width + bleed.getLeft() + bleed.getRight();
        return Math.min(1, available / figure.width());
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefWidth(double height) {
        return figure.width();
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefHeight(double width) {
        return Math.ceil(figure.height() * scaleAt(width));
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected void layoutChildren() {
        double width = getWidth();
        double scale = scaleAt(width);
        redraw(scale);
        double drawnWidth = figure.width() * scale;
        // a figure that fits stays with the column; a wider one stands into the margins evenly
        double over = drawnWidth - width;
        Insets bleed = DocumentSurface.bleedBeside(this, width);
        double x = over > 0 ? -Math.min(bleed.getLeft(), over / 2) : 0;
        drawn.resizeRelocate(x, 0, drawnWidth, figure.height() * scale);
    }
}
