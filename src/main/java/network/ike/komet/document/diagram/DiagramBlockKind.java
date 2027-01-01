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
package network.ike.komet.document.diagram;

import network.ike.komet.document.DecisionFigure;
import network.ike.komet.document.DecisionFigureText;
import network.ike.komet.document.StructuredBlockKind;
import network.ike.komet.document.print.FittedFigureNode;

import java.util.List;
import java.util.Optional;
import javafx.scene.Node;

/**
 * The {@code [graphviz]} block as a diagram of the document's own: the DOT it holds is read as
 * boxes and arrows ({@link DotGraph}) and drawn as a figure ({@link DiagramFigure}) that the
 * Reading view shows and the pages print, where the block was shown as its source. The block is
 * edited as its text.
 */
public final class DiagramBlockKind implements StructuredBlockKind {

    /** The block style, as the documents write it. */
    public static final String STYLE = "graphviz";

    @Override
    public String style() {
        return STYLE;
    }

    @Override
    public String name() {
        return "diagram";
    }

    @Override
    public Node view(Source source, Context context) {
        DecisionFigure figure = DiagramFigure.of(DotGraph.parse(source.content()));
        // the Reading view's face is a sans, the one the figure's text was measured for
        FittedFigureNode node = new FittedFigureNode(figure, "Helvetica");
        node.getStyleClass().add("stamped-document-diagram");
        return node;
    }

    @Override
    public Optional<Editor> editor(Source source, Context context) {
        return Optional.empty();
    }

    /** The diagram on a page: the same figure, measured for the page's face. */
    @Override
    public List<DecisionFigure> figures(Source source, Context context) {
        try {
            DotGraph graph = DotGraph.parse(source.content());
            return List.of(DecisionFigureText.inSerif(() -> DiagramFigure.of(graph)));
        } catch (IllegalArgumentException unreadable) {
            return List.of();                                            // the page prints the source, as before
        }
    }
}
