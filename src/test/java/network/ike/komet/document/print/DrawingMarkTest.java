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

import network.ike.docs.bpmn.BpmnFigures;
import network.ike.docs.bpmn.BpmnText;
import network.ike.docs.figure.Figure;
import network.ike.komet.document.DecisionFigure;
import network.ike.komet.document.DecisionFigureSvg;
import network.ike.komet.document.DecisionFigureTypst;
import network.ike.komet.document.TextFigure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A drawing made outside Komet, as the page and the print take it. */
class DrawingMarkTest {

    private static Figure process() {
        return BpmnFigures.figure(BpmnText.read("""
                process: k:Small[Small] @id=small
                  main pool a: Office
                    start go: Go
                      then work when "yes & no"
                    user task work: Do "it"
                layout:
                  a at 0,0 size 400x120
                  go at 40,42
                  work at 180,18
                  go then work: 76,60 180,60
                """).diagram(), anchor -> false);
    }

    @Test
    void isTheOneMarkOfAFigureOfItsSize() {
        Figure drawing = process();
        DecisionFigure figure = DecisionFigure.of(drawing);
        assertEquals(drawing.width(), figure.width());
        assertEquals(drawing.height(), figure.height());
        assertEquals("bpmn-diagram", figure.role());
        assertEquals(1, figure.marks().size());
    }

    @Test
    void aTitleOverItMovesItDown() {
        DecisionFigure titled = TextFigure.titled("A title", DecisionFigure.of(process()));
        DecisionFigure.Drawing drawing = (DecisionFigure.Drawing) titled.marks().getLast();
        assertEquals(titled.height() - process().height(), drawing.top(), 1e-9);
    }

    @Test
    void isWellFormedSvg() throws Exception {
        String svg = DecisionFigureSvg.write(DecisionFigure.of(process()));
        var document = DocumentBuilderFactory.newDefaultInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, document.getElementsByTagName("svg").getLength());
        assertTrue(svg.contains("yes &amp; no"), svg);
    }

    @Test
    void compilesAsTypst(@TempDir Path folder) throws Exception {
        assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        Path source = Files.writeString(folder.resolve("drawing.typ"),
                DecisionFigureTypst.write(TextFigure.titled("A title", DecisionFigure.of(process()))));
        TypstCompiler.Result result = TypstCompiler.compile(folder, source, folder.resolve("drawing.pdf"));
        assertTrue(Files.isRegularFile(folder.resolve("drawing.pdf")), result.report());
    }
}
