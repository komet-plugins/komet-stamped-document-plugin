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

import javafx.scene.paint.Color;
import network.ike.komet.document.LineRunModel.Colour;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Source view's colours: a document's lines read as AsciiDoc, a listing in its own language. */
class SourceColoursTest {

    private static final List<String> DOCUMENT = List.of(
            "= A Document",
            ":toc: left",
            "",
            "// a comment",
            "== Part One",
            "",
            "Some *strong* words and a `mono` one.",
            "",
            "[source,java]",
            "----",
            "public class A { }",
            "----",
            "",
            "include::part.adoc[]",
            "Prose of the part.");

    @Test
    void eachLineHasTheColoursOfItsTokens() {
        List<List<Colour>> colours = SourceColours.of(DOCUMENT);

        assertEquals(DOCUMENT.size(), colours.size(), "one list of colours per line");
        assertEquals(List.of(new Colour(0, 12, Color.web("#000080"), null, true, false)), colours.get(0), "the title, navy and bold");
        assertEquals(List.of(new Colour(0, 12, Color.web("#999988"), null, false, true)), colours.get(3), "a comment, grey and italic");
        assertEquals(List.of(new Colour(0, 11, Color.web("#000080"), null, true, false)), colours.get(4), "a section title");
        assertTrue(colours.get(2).isEmpty(), "an empty line has none");
        assertTrue(colours.get(14).isEmpty(), "plain prose has none");

        List<Colour> strong = colours.get(6);
        assertEquals(2, strong.size(), "the strong phrase and the mono one: " + strong);
        assertEquals(5, strong.get(0).from());
        assertEquals(13, strong.get(0).to());
        assertTrue(strong.get(0).bold());
        assertEquals(26, strong.get(1).from());
        assertEquals(Color.web("#b12146"), strong.get(1).text());
    }

    @Test
    void aListingIsColouredInItsLanguage() {
        List<Colour> code = SourceColours.of(DOCUMENT).get(10);

        assertEquals(new Colour(0, 6, Color.web("#000000"), null, true, false), code.get(0), "public, a Java keyword");
        assertEquals(new Colour(7, 12, Color.web("#000000"), null, true, false), code.get(1), "class, another");
        assertEquals(new Colour(13, 14, Color.web("#445588"), null, false, false), code.get(2), "A, a type");
    }

    @Test
    void anIncludeIsReadAsADirectiveAndWhatFollowsItAsDocument() {
        List<List<Colour>> colours = SourceColours.of(DOCUMENT);

        List<Colour> include = colours.get(13);
        assertEquals(0, include.getFirst().from());
        assertEquals(Color.web("#557799"), include.getFirst().text(), "the directive's colour");
        assertFalse(include.stream().anyMatch(c -> c.to() > DOCUMENT.get(13).length()), "no colour runs past its line");
    }

    @Test
    void aHighlightStandsOnItsColour() {
        List<Colour> marked = SourceColours.of(List.of("A #marked# phrase.")).getFirst();

        assertEquals(1, marked.size());
        assertEquals(Color.web("#fff3a3"), marked.getFirst().background());
    }

    @Test
    void noLinesHaveNoColours() {
        assertEquals(List.of(List.of()), SourceColours.of(List.of("")));
        assertEquals(List.of(), SourceColours.of(List.of()));
    }
}
