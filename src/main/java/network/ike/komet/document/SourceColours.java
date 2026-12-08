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
import network.ike.docs.coloring.Token;
import network.ike.docs.coloring.TokenKind;
import network.ike.docs.coloring.TokenStyle;
import network.ike.docs.coloring.Tokenizer;
import network.ike.docs.coloring.Tokenizers;
import network.ike.docs.coloring.Tokens;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The colours of the Source view: a document's lines read as AsciiDoc, each listing in the
 * language its block names, by the tokenizers the doc build colours listings with
 * (IKE-Network/ike-issues#1442). A line reads the same in Komet as its listing does on a page.
 *
 * <p>The lines are read together, in the order the view shows them, an include line followed
 * by the lines of what it includes, as Asciidoctor reads an included file in the place of its
 * include line. A listing that includes its code is coloured in the code's language.
 */
final class SourceColours {

    private static final Tokenizer ASCIIDOC = Tokenizers.forLanguage("asciidoc").orElseThrow();

    /** How each kind of token is drawn: the colours of its style, read once. */
    private static final Map<TokenKind, Look> LOOKS = looks();

    private SourceColours() {
    }

    /**
     * Colours lines of AsciiDoc.
     *
     * @param lines the lines, in the order they are read, none containing a line end
     * @return for each line, its tokens' colours by offset in the line, ascending; none for a line with no token
     */
    static List<List<LineRunModel.Colour>> of(List<String> lines) {
        String text = String.join("\n", lines);
        List<List<Token>> byLine = Tokens.byLine(text, ASCIIDOC.tokens(text));
        List<List<LineRunModel.Colour>> out = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            List<Token> tokens = i < byLine.size() ? byLine.get(i) : List.of();
            if (tokens.isEmpty()) {
                out.add(List.of());
                continue;
            }
            List<LineRunModel.Colour> colours = new ArrayList<>(tokens.size());
            for (Token token : tokens) {
                Look look = LOOKS.get(token.kind());
                colours.add(new LineRunModel.Colour(token.start(), token.end(), look.text(), look.background(), look.bold(), look.italic()));
            }
            out.add(List.copyOf(colours));
        }
        return out;
    }

    /** A kind's style in JavaFX's colours. */
    private record Look(Color text, Color background, boolean bold, boolean italic) { }

    private static Map<TokenKind, Look> looks() {
        Map<TokenKind, Look> looks = new EnumMap<>(TokenKind.class);
        for (TokenKind kind : TokenKind.values()) {
            TokenStyle style = kind.style();
            looks.put(kind, new Look(colour(style.color()), colour(style.background()), style.bold(), style.italic()));
        }
        return Map.copyOf(looks);
    }

    private static Color colour(String css) {
        return css == null ? null : Color.web(css);
    }
}
