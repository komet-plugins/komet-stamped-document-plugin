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
import jfx.incubator.scene.control.richtext.StyleResolver;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import jfx.incubator.scene.control.richtext.model.StyleAttribute;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import jfx.incubator.scene.control.richtext.model.RichTextFormatHandler;
import jfx.incubator.scene.control.richtext.model.StyledTextModel;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.print.DocumentFonts;
import network.ike.komet.document.print.InlineText;
import network.ike.komet.document.print.TypstWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The view-only model of one prose block of a stamped document (ike-lab-documents topic
 * {@code dev-stamped-document-surface}; IKE-Network/ike-issues#1307): one styled segment per
 * source line, each carrying its {@link StoredLine} in the {@link #LINE} attribute, so the
 * line under any text position — the pointer's, the selection's — is a lookup away. A
 * paragraph of the model joins its lines with the separator AsciiDoc puts between them (a
 * space for prose, nothing for a ledger that shows one line per paragraph), so the block reads
 * as prose while every word keeps its line.
 *
 * <p>A model is read, not written: what the Provenance layer draws over it — commit tints, the
 * review-queue underline, the highlight of one commit's runs — is a {@link Decoration} given
 * at build time, and a surface that changes its layer builds the model again from the same
 * {@link Spec}.
 *
 * <p>The one exception is a model built with a {@link Typing}: the text of a prose block that a
 * person types in where they read it (ike-lab-documents topic {@code dev-document-edit-menu},
 * "The words themselves"). Such a model takes the control's edits, and each is given to its
 * {@link Typing}, which writes it in the block's source and answers with the spec the source
 * then draws; the model shows that spec. So what is drawn while a person types is at every
 * keystroke what their document reads as, never a second rendering of its own.
 */
public final class LineRunModel extends StyledTextModel {

    /** The character attribute that carries a segment's source line. */
    public static final StyleAttribute<LineRun> LINE = StyleAttribute.character("network.ike.komet.document.line", LineRun.class);

    /**
     * A paragraph style attribute of a page line: the paragraph is one line of a justified
     * paragraph that is not its last, so the model ends it with a filler wider than the page —
     * JavaFX justifies a line only when it wrapped, and the filler makes it wrap. The page clips
     * the filler's line away.
     */
    public static final StyleAttribute<Boolean> JUSTIFY_FILL = StyleAttribute.character("network.ike.komet.document.justifyFill", Boolean.class);

    /**
     * Marks a base style as the screen's, the Reading view's: an inline span over it is drawn in
     * faces the screen has. The app's body face has no italic, and asked for one JavaFX gives its
     * bold; and the pages' mono face is loaded only once a page is laid out.
     */
    public static final StyleAttribute<Boolean> SCREEN = StyleAttribute.character("network.ike.komet.document.screen", Boolean.class);
    /** The colour of a link into the document: a cross reference or a citation that found its target. */
    static final Color LINK = Color.web(TypstWriter.LINK_COLOUR);
    /** The colour a highlighted phrase stands on, as a marker pen leaves it. */
    static final Color MARKED = Color.web("#fff3a3");
    /** The screen's mono face, as the Reading view's listings have it, and its size beside the body's. */
    static final String SCREEN_MONO = "Menlo";
    static final double SCREEN_MONO_SCALE = 12.0 / 14.0;
    /** A face the app loads with an italic, close to its body face. */
    static final String SCREEN_ITALIC = "Open Sans";

    /**
     * One run of the model: the span of one source line in one paragraph.
     *
     * @param paragraph the paragraph index
     * @param start     the run's first character offset
     * @param end       the offset after its last character
     * @param line      the source line
     */
    public record LineRun(int paragraph, int start, int end, StoredLine line) {

        /** @return the line's nid */
        public long nid() {
            return line.nid();
        }

        /** @return the position of the run's first character */
        public TextPos startPos() {
            return TextPos.ofLeading(paragraph, start);
        }

        /** @return the position after the run's last character */
        public TextPos endPos() {
            return TextPos.ofLeading(paragraph, end);
        }

        /** @return whether the run holds the given offset of its paragraph */
        boolean covers(int offset) {
            return offset >= start && (offset < end || (start == end && offset == end));
        }
    }

    /**
     * A source line as a paragraph should read it: the stored line and the text drawn for it,
     * which may differ from the stored text (a list marker stripped, a trailing backslash gone).
     *
     * @param line the stored line
     * @param text the text the run draws
     */
    public record Line(StoredLine line, String text) { }

    /**
     * A stretch of text drawn as its kind of token is: the colour, weight and slant a source
     * line's tokenizer gives it, and the colour it stands on.
     *
     * @param from       the first character, by offset in the paragraph's drawn text
     * @param to         the character after the last
     * @param text       the text's colour, or {@code null} for the base style's
     * @param background the colour the text stands on, or {@code null} for none
     * @param bold       whether the text is bold
     * @param italic     whether the text is italic
     */
    public record Colour(int from, int to, Color text, Color background, boolean bold, boolean italic) { }

    /**
     * One paragraph to build: its lines, the separator between them and the base style.
     *
     * @param lines     the lines in order
     * @param separator what joins consecutive lines ({@code " "} for prose, {@code ""} for one line per paragraph)
     * @param style     the base style of every run
     * @param runs      the inline spans drawn over the base style, by offset in the paragraph's drawn text, ascending
     * @param inlines   the nodes drawn in the text, each in place of the one character at its offset, ascending
     * @param colours   the tokens of a Source view's line, drawn as their kinds are, by offset in the paragraph's drawn
     *                  text, ascending, none overlapping; drawn only in a paragraph with no inline spans or nodes
     */
    public record Paragraph(List<Line> lines, String separator, StyleAttributeMap style, List<InlineText.Run> runs, List<Inline> inlines,
                            List<Colour> colours) {

        public Paragraph {
            runs = List.copyOf(runs);
            inlines = List.copyOf(inlines);
            colours = List.copyOf(colours);
        }

        /** A paragraph of text, its inline spans and the nodes drawn in it. */
        public Paragraph(List<Line> lines, String separator, StyleAttributeMap style, List<InlineText.Run> runs, List<Inline> inlines) {
            this(lines, separator, style, runs, inlines, List.of());
        }

        /** A paragraph of one style. */
        public Paragraph(List<Line> lines, String separator, StyleAttributeMap style) {
            this(lines, separator, style, List.of(), List.of());
        }

        /** A paragraph of text alone, with its inline spans. */
        public Paragraph(List<Line> lines, String separator, StyleAttributeMap style, List<InlineText.Run> runs) {
            this(lines, separator, style, runs, List.of());
        }

        /**
         * Cuts a range of the drawn text at the changes of inline style.
         *
         * @param from the first character
         * @param to   the character after the last
         * @return the pieces in order, covering the range, each in one style
         */
        public List<StyledPiece> pieces(int from, int to) {
            List<StyledPiece> out = new ArrayList<>();
            int at = from;
            for (InlineText.Run run : runs) {
                if (run.to() <= at || run.from() >= to) {
                    continue;
                }
                if (run.from() > at) {
                    out.add(new StyledPiece(at, run.from(), style));
                    at = run.from();
                }
                int end = Math.min(run.to(), to);
                out.add(new StyledPiece(at, end, styled(run)));
                at = end;
            }
            if (at < to) {
                out.add(new StyledPiece(at, to, style));
            }
            return out;
        }

        /**
         * The base style with a span over it: on a page, inline raw in the mono font at the raw
         * size, as the Typst writer sets it; on the screen, in the screen's mono face, and an
         * italic in a face that has one.
         */
        private StyleAttributeMap styled(InlineText.Run run) {
            boolean screen = Boolean.TRUE.equals(style.get(SCREEN));
            StyleAttributeMap.Builder b = StyleAttributeMap.builder().merge(style);
            if (run.mono()) {
                b.setFontFamily(screen ? SCREEN_MONO : DocumentFonts.MONO);
                if (style.getFontSize() != null) {
                    b.setFontSize(style.getFontSize() * (screen ? SCREEN_MONO_SCALE : TypstWriter.RAW_SCALE));
                }
            }
            if (run.bold()) {
                b.setBold(true);
            }
            if (run.italic()) {
                b.setItalic(true);
                if (screen && !run.mono()) {
                    b.setFontFamily(SCREEN_ITALIC);
                }
            }
            if (run.underline()) {
                b.setUnderline(true);
            }
            if (run.strike()) {
                b.setStrikeThrough(true);
            }
            if (run.href() != null && (run.href().startsWith(InlineText.INTERNAL) || run.href().startsWith(InlineText.REFERENCE))) {
                b.setTextColor(LINK);                             // a link into the document, as the PDF colours it, or to another document
            }
            return b.build();
        }

        /**
         * The link a character of the drawn text is part of.
         *
         * @param offset the character's offset in the paragraph's drawn text
         * @return the link's target, or empty when the character is no link's
         */
        public Optional<String> linkAt(int offset) {
            for (InlineText.Run run : runs) {
                if (run.href() != null && run.from() <= offset && offset < run.to()) {
                    return Optional.of(run.href());
                }
            }
            return Optional.empty();
        }
    }

    /**
     * A node drawn in a paragraph's text, a concept's chip for one: it stands in place of one
     * character of the drawn text, {@link #PLACE}, which is what the control counts a node as.
     *
     * @param at     the offset of its character in the paragraph's drawn text
     * @param node   makes the node, each time the paragraph is drawn
     * @param source the text it stands for, as written
     */
    public record Inline(int at, java.util.function.Supplier<javafx.scene.Node> node, String source) { }

    /** The character a node takes in the drawn text: a space, as the control's own text of an inline node is. */
    public static final char PLACE = ' ';

    /**
     * A stretch of text to draw as a node.
     *
     * @param start its first character
     * @param end   the character after its last
     * @param node  makes the node
     */
    public record Token(int start, int end, java.util.function.Supplier<javafx.scene.Node> node) { }

    /** Finds what a text holds that is drawn as a node: the concept references of prose, resolved in the open store. */
    public interface Tokens {
        /** @return the tokens of the text, ascending, none overlapping */
        List<Token> find(String text);
    }

    /**
     * A stretch of a paragraph in one style.
     *
     * @param from  the first character
     * @param to    the character after the last
     * @param style its style
     */
    public record StyledPiece(int from, int to, StyleAttributeMap style) { }

    /**
     * A footnote read out of a spec's prose.
     *
     * @param line the source line its macro stands on
     * @param note the note
     */
    public record FootNote(StoredLine line, InlineText.Note note) { }

    /**
     * A spec with its inline markup read: what the pages draw.
     *
     * @param spec  the spec, its lines holding the drawn text and its paragraphs the inline spans
     * @param marks where its text marks footnotes, by offset in {@link Spec#plainText}
     * @param notes the footnotes it gives, in order; a repeated mark gives none
     * @param readings how each paragraph was read, in the spec's order
     */
    public record Inlined(Spec spec, List<InlineText.Mark> marks, List<FootNote> notes, List<Reading> readings) { }

    /**
     * How one paragraph's lines were read: what carries a place in the drawn text back to the
     * line it was read from.
     *
     * @param source the lines as their document reads them, joined by line breaks
     * @param starts where each line begins in the source, and the source's length last
     * @param inline the source's inline markup, read
     */
    public record Reading(String source, int[] starts, InlineText inline) { }

    /**
     * What a change typed in a model's text came to.
     *
     * @param spec  the spec the block's source now draws, or {@code null} when the text is as it was
     * @param caret where the caret then stands, by offset in the paragraph's drawn text
     */
    public record Typed(Spec spec, int caret) { }

    /**
     * What typing does to the text of a model that is typed in. Each method answers with the spec
     * the block's source draws once the change is written in it and where the caret then stands,
     * or {@code null} when the change cannot be written there, and then the model stays as it is.
     */
    public interface Typing {

        /**
         * Takes characters out of the drawn text.
         *
         * @param from the first character, by offset in the paragraph's drawn text
         * @param to   the character after the last
         * @return what it came to, or {@code null} to leave the text as it is
         */
        Typed removed(int from, int to);

        /**
         * Puts characters into the drawn text.
         *
         * @param at   the offset in the paragraph's drawn text
         * @param text the characters
         * @return what it came to, or {@code null} to leave the text as it is
         */
        Typed inserted(int at, String text);
    }

    /**
     * What to build a model from: the paragraphs in order. Kept by the surface so the model can
     * be rebuilt with another decoration.
     *
     * @param paragraphs the paragraphs
     */
    public record Spec(List<Paragraph> paragraphs) {

        /** @return a model over these paragraphs with the given decoration */
        public LineRunModel build(Decoration decoration) {
            return new LineRunModel(this, decoration, null);
        }

        /**
         * @param decoration the decoration
         * @param typing     what typing in the text does
         * @return a model over these paragraphs that is typed in
         */
        public LineRunModel build(Decoration decoration, Typing typing) {
            return new LineRunModel(this, decoration, typing);
        }

        /** @return the drawn text, paragraphs separated by {@code \n}: what a layout oracle's unit holds */
        public String plainText() {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < paragraphs.size(); i++) {
                if (i > 0) {
                    out.append('\n');
                }
                out.append(text(paragraphs.get(i)));
            }
            return out.toString();
        }

        /** @return the inline spans of every paragraph, by offset in {@link #plainText} */
        public List<InlineText.Run> runs() {
            List<InlineText.Run> all = new ArrayList<>();
            int at = 0;
            for (Paragraph p : paragraphs) {
                for (InlineText.Run run : p.runs()) {
                    all.add(run.over(run.from() + at, run.to() + at));
                }
                at += text(p).length() + 1;
            }
            return all;
        }

        /**
         * Reads the inline markup of a spec's paragraphs, a paragraph's lines read as one text, so
         * a span may cross them. Each line keeps the drawn characters from its own start to the
         * next line's, the space between included, so the paragraph needs no separator and a
         * line that draws nothing, all of it inside a note, simply has no share.
         *
         * @param numbering the document's footnote count
         * @return the spec as the pages draw it
         */
        public Inlined inlined(InlineText.Numbering numbering) {
            return inlined(numbering, null);
        }

        /**
         * Reads the inline markup of a spec's paragraphs, each line read first as its document reads
         * it ({@link DocumentReading}): its attribute references as their values, a reference that
         * opens a note closed by one on a later line of the paragraph, and its cross references by
         * what they find.
         *
         * @param numbering the document's footnote count
         * @param reading   how the lines are read, or {@code null} to leave every reference as written
         * @return the spec as the pages draw it
         */
        public Inlined inlined(InlineText.Numbering numbering, DocumentReading reading) {
            List<Paragraph> read = new ArrayList<>();
            List<InlineText.Mark> marks = new ArrayList<>();
            List<FootNote> notes = new ArrayList<>();
            List<Reading> readings = new ArrayList<>();
            int at = 0;
            for (Paragraph p : paragraphs) {
                StringBuilder source = new StringBuilder();
                int[] starts = new int[p.lines().size() + 1];
                DocumentReading.Block references = reading == null ? null : reading.block();
                for (int i = 0; i < p.lines().size(); i++) {
                    if (i > 0) {
                        source.append('\n');
                    }
                    starts[i] = source.length();
                    Line line = p.lines().get(i);
                    source.append(references == null ? drawn(p, line) : references.line(line.line().nid(), drawn(p, line)));
                }
                starts[p.lines().size()] = source.length();
                // the screen keeps a concept token as written, for its chip to take its place; a page prints its name
                InlineText inline = p.style() != null && Boolean.TRUE.equals(p.style().get(SCREEN))
                        ? InlineText.onScreen(source.toString(), numbering) : InlineText.of(source.toString(), numbering);
                readings.add(new Reading(source.toString(), starts, inline));
                String text = inline.text().replace('\n', ' ');
                List<Line> lines = new ArrayList<>();
                for (int i = 0; i < p.lines().size(); i++) {
                    int from = inline.drawnAt(starts[i]);
                    int to = inline.drawnAt(starts[i + 1]);
                    if (from < to || (i == 0 && p.lines().size() == 1)) {
                        lines.add(new Line(p.lines().get(i).line(), text.substring(from, to)));
                    }
                }
                if (lines.isEmpty()) {
                    lines.add(new Line(p.lines().getFirst().line(), ""));
                }
                read.add(new Paragraph(lines, "", p.style(), inline.runs()));
                marks.addAll(inline.marks(at));
                for (InlineText.Note note : inline.notes()) {
                    if (!note.repeat()) {
                        int line = 0;
                        while (line + 1 < p.lines().size() && starts[line + 1] <= note.source()) {
                            line++;
                        }
                        notes.add(new FootNote(p.lines().get(line).line(), note));
                    }
                }
                at += text.length() + 1;
            }
            return new Inlined(new Spec(read), marks, notes, readings);
        }

        /**
         * This spec with what a reader of tokens finds drawn as nodes: each token's text gives
         * way to one character, where its node stands, the line it starts on keeping it, and the
         * inline spans move with the text. A paragraph whose lines are joined by a separator is
         * read a line at a time, so a token is never taken across one.
         *
         * @param tokens finds the tokens of a text
         * @return the spec, this one when nothing is found
         */
        public Spec withInlines(Tokens tokens) {
            List<Paragraph> out = new ArrayList<>();
            boolean any = false;
            for (Paragraph p : paragraphs) {
                Paragraph read = p.separator().isEmpty() ? inlinesOver(p, tokens) : inlinesByLine(p, tokens);
                any |= read != p;
                out.add(read);
            }
            return any ? new Spec(out) : this;
        }

        /** A paragraph with no separator: its lines are shares of one text, which is read whole. */
        private static Paragraph inlinesOver(Paragraph p, Tokens tokens) {
            String text = text(p);
            List<Token> found = tokens.find(text);
            if (found.isEmpty()) {
                return p;
            }
            // where each offset of the text goes: a token's first character to its node's place, its others to just after it
            int[] to = new int[text.length() + 1];
            boolean[] kept = new boolean[text.length()];
            StringBuilder drawn = new StringBuilder();
            List<Inline> inlines = new ArrayList<>();
            int next = 0;
            for (int i = 0; i < text.length(); i++) {
                while (next < found.size() && found.get(next).end() <= i) {
                    next++;
                }
                Token token = next < found.size() && found.get(next).start() <= i ? found.get(next) : null;
                to[i] = drawn.length();
                if (token == null) {
                    kept[i] = true;
                    drawn.append(text.charAt(i));
                } else if (i == token.start()) {
                    kept[i] = true;
                    inlines.add(new Inline(drawn.length(), token.node(), text.substring(token.start(), token.end())));
                    drawn.append(PLACE);
                }
            }
            to[text.length()] = drawn.length();
            for (Inline before : p.inlines()) {
                inlines.add(new Inline(to[Math.min(before.at(), text.length())], before.node(), before.source()));
            }
            inlines.sort(java.util.Comparator.comparingInt(Inline::at));
            List<Line> lines = new ArrayList<>();
            int at = 0;
            for (Line line : p.lines()) {
                int length = drawn(p, line).length();
                StringBuilder share = new StringBuilder();
                for (int i = at; i < at + length; i++) {
                    if (kept[i]) {
                        share.append(drawn.charAt(to[i]));
                    }
                }
                at += length;
                if (share.length() > 0) {
                    lines.add(new Line(line.line(), share.toString()));       // a line wholly inside a token has no share
                }
            }
            if (lines.isEmpty()) {
                lines.add(new Line(p.lines().getFirst().line(), ""));
            }
            List<InlineText.Run> runs = new ArrayList<>();
            for (InlineText.Run run : p.runs()) {
                int from = to[Math.min(run.from(), text.length())];
                int end = to[Math.min(run.to(), text.length())];
                if (from < end) {
                    runs.add(run.over(from, end));
                }
            }
            return new Paragraph(lines, "", p.style(), runs, inlines);
        }

        /** A paragraph whose lines a separator joins: each line read on its own. */
        private static Paragraph inlinesByLine(Paragraph p, Tokens tokens) {
            if (!p.runs().isEmpty()) {
                return p;                                         // spans are by offset in the joined text: such a paragraph has no separator
            }
            List<Line> lines = new ArrayList<>();
            List<Inline> inlines = new ArrayList<>(p.inlines());
            boolean any = false;
            int at = 0;
            for (int i = 0; i < p.lines().size(); i++) {
                if (i > 0) {
                    at += p.separator().length();
                }
                Line line = p.lines().get(i);
                Paragraph one = inlinesOver(new Paragraph(List.of(new Line(line.line(), line.text())), "", p.style()), tokens);
                String text = one.lines().getFirst().text();
                for (Inline inline : one.inlines()) {
                    inlines.add(new Inline(inline.at() + at, inline.node(), inline.source()));
                    any = true;
                }
                lines.add(new Line(line.line(), text));
                at += text.length();
            }
            return any ? new Paragraph(lines, p.separator(), p.style(), List.of(), inlines) : p;
        }

        /** @return the drawn text of one paragraph: its lines' texts joined by the separator */
        public static String text(Paragraph p) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < p.lines().size(); i++) {
                if (i > 0) {
                    out.append(p.separator());
                }
                out.append(drawn(p, p.lines().get(i)));
            }
            return out.toString();
        }

        private static String drawn(Paragraph p, Line line) {
            return line.text().isEmpty() && p.lines().size() == 1 ? " " : line.text();
        }

        /**
         * One page line of this spec: the characters {@code [from, to)} of one paragraph's drawn
         * text as a spec of one paragraph, each source line keeping its share, so the page line
         * carries the provenance of every character it shows.
         *
         * @param paragraph  the paragraph index
         * @param from       the first character of the paragraph's text
         * @param to         the character after the last
         * @param hyphenated whether to end the line with a hyphen the layout inserted (drawn as part of the last source line's run)
         * @param fill       whether the line is justified: a line of a justified paragraph that is not the paragraph's last
         * @return the spec, of a paragraph with no lines when the range holds none
         */
        public Spec slice(int paragraph, int from, int to, boolean hyphenated, boolean fill) {
            if (paragraph < 0 || paragraph >= paragraphs.size()) {
                return new Spec(List.of());
            }
            Paragraph p = paragraphs.get(paragraph);
            List<Line> own = new ArrayList<>();
            int first = -1;
            int at = 0;
            for (int i = 0; i < p.lines().size(); i++) {
                if (i > 0) {
                    at += p.separator().length();
                }
                String text = drawn(p, p.lines().get(i));
                int start = at;
                int end = at + text.length();
                at = end;
                int s = Math.max(start, from);
                int e = Math.min(end, to);
                if (s < e || (text.isEmpty() && from <= start && start < to)) {
                    first = first < 0 ? s : first;
                    own.add(new Line(p.lines().get(i).line(), text.substring(s - start, Math.max(s, e) - start)));
                }
            }
            int end = to;
            if (hyphenated && !own.isEmpty() && !own.getLast().text().endsWith("-")) {
                // Typst adds the hyphen only where it broke inside a word; a break after a hyphen of the text's own adds none.
                Line last = own.getLast();
                own.set(own.size() - 1, new Line(last.line(), last.text() + "-"));
                end = to + 1;                                     // a hyphen takes the style of the word it breaks
            }
            List<InlineText.Run> runs = new ArrayList<>();
            for (InlineText.Run run : p.runs()) {
                int s = Math.max(run.from(), first);
                int e = Math.min(run.to() == to ? end : run.to(), end);
                if (s < e) {
                    runs.add(run.over(s - first, e - first));
                }
            }
            StyleAttributeMap.Builder style = StyleAttributeMap.builder().merge(p.style());
            if (fill) {
                style.set(JUSTIFY_FILL, Boolean.TRUE);
            } else if (p.style().getTextAlignment() == javafx.scene.text.TextAlignment.JUSTIFY) {
                style.setTextAlignment(javafx.scene.text.TextAlignment.LEFT);   // the last line of a justified paragraph is ragged
            }
            return new Spec(own.isEmpty() ? List.of() : List.of(new Paragraph(own, p.separator(), style.build(), runs)));
        }

        /** @return the stored lines in order, each once */
        public List<StoredLine> lines() {
            List<StoredLine> all = new ArrayList<>();
            for (Paragraph p : paragraphs) {
                for (Line l : p.lines()) {
                    all.add(l.line());
                }
            }
            return all;
        }
    }

    /** The Provenance layer's contribution to a run: a background tint, an underline, a highlight. */
    public interface Decoration {

        /** No decoration: the plain document. */
        Decoration NONE = new Decoration() { };

        /** @return the tint behind the run, or {@code null} for none */
        default Color tint(StoredLine line) {
            return null;
        }

        /** @return whether the run is underlined (in the review queue) */
        default boolean underline(StoredLine line) {
            return false;
        }

        /** @return whether the run is wavily underlined (refuted) */
        default boolean wavy(StoredLine line) {
            return false;
        }

        /** @return the highlight drawn over the run (a hovered commit's runs), or {@code null} */
        default Color highlight(StoredLine line) {
            return null;
        }

        /**
         * Parts of a run drawn on a highlight of their own, over the run's: the words a reader had
         * selected in another view, where they stand in this one ({@link LinePlace}).
         *
         * @param line  the run's line
         * @param drawn the run's text as drawn
         * @return {@code {from, to}} offsets in the drawn text; none by default
         */
        default List<int[]> marked(StoredLine line, String drawn) {
            return List.of();
        }

        /** @return the highlight of the {@link #marked} parts */
        default Color markedHighlight() {
            return Color.web("#F5B301", 0.55);
        }
    }

    private Spec spec;
    private final Decoration decoration;
    /** What typing in the text does; {@code null} for a model that is only read. */
    private final Typing typing;
    private final List<RichParagraph> paragraphs = new ArrayList<>();
    private final List<String> plain = new ArrayList<>();
    private final List<List<LineRun>> runsByParagraph = new ArrayList<>();
    private final List<LineRun> runs = new ArrayList<>();

    private LineRunModel(Spec spec, Decoration decoration, Typing typing) {
        registerDataFormatHandler(RichTextFormatHandler.getInstance(), true, false, 2000);
        this.decoration = decoration;
        this.typing = typing;
        if (typing != null) {
            // what is typed is taken back through the document's own steps, not the control's
            setUndoRedoEnabled(false);
            registerDataFormatHandler(PastedProse.INSTANCE, false, true, 0);
        }
        load(spec);
    }

    /** Draws a spec in place of the one the model shows. */
    private void load(Spec spec) {
        this.spec = spec;
        paragraphs.clear();
        plain.clear();
        runsByParagraph.clear();
        runs.clear();
        for (int index = 0; index < spec.paragraphs().size(); index++) {
            Paragraph p = spec.paragraphs().get(index);
            RichParagraph.Builder builder = RichParagraph.builder();
            // Alignment, a left indent and the space over a paragraph are paragraph attributes: a justified page paragraph, a
            // description's definition standing in from its term, and a block of a table cell standing off from the one over
            // it, set them on the paragraph, not its runs.
            if (p.style().contains(StyleAttributeMap.TEXT_ALIGNMENT) || p.style().contains(StyleAttributeMap.SPACE_LEFT)
                    || p.style().contains(StyleAttributeMap.SPACE_ABOVE)) {
                StyleAttributeMap.Builder paragraph = StyleAttributeMap.builder();
                if (p.style().contains(StyleAttributeMap.TEXT_ALIGNMENT)) {
                    paragraph.setTextAlignment(p.style().getTextAlignment());
                }
                if (p.style().contains(StyleAttributeMap.SPACE_LEFT)) {
                    paragraph.setSpaceLeft(p.style().getSpaceLeft());
                }
                if (p.style().contains(StyleAttributeMap.SPACE_ABOVE)) {
                    paragraph.setSpaceAbove(p.style().getSpaceAbove());
                }
                builder.setParagraphAttributes(paragraph.build());
            }
            StringBuilder text = new StringBuilder();
            List<LineRun> own = new ArrayList<>();
            for (int i = 0; i < p.lines().size(); i++) {
                Line line = p.lines().get(i);
                if (i > 0 && !p.separator().isEmpty()) {
                    builder.addSegment(p.separator(), p.style());
                    text.append(p.separator());
                }
                int start = text.length();
                String drawn = line.text().isEmpty() && p.lines().size() == 1 ? " " : line.text();
                LineRun run = new LineRun(index, start, start + drawn.length(), line.line());
                StyleAttributeMap.Builder style = StyleAttributeMap.builder().merge(p.style()).set(LINE, run);
                if (decoration.underline(line.line())) {
                    style.setUnderline(true);
                }
                StyleAttributeMap lineStyle = style.build();
                if (!p.inlines().isEmpty()) {
                    // a node stands in the text in place of its one character, in the style of the text around it
                    List<StyledPiece> pieces = p.runs().isEmpty() ? List.of(new StyledPiece(start, start + drawn.length(), null))
                            : p.pieces(start, start + drawn.length());
                    for (StyledPiece piece : pieces) {
                        StyleAttributeMap pieceStyle = piece.style() == null ? lineStyle : overlay(piece.style(), run, decoration.underline(line.line()));
                        int from = piece.from();
                        for (Inline inline : p.inlines()) {
                            if (inline.at() < from || inline.at() >= piece.to()) {
                                continue;
                            }
                            if (inline.at() > from) {
                                builder.addSegment(drawn.substring(from - start, inline.at() - start), pieceStyle);
                            }
                            builder.addInlineNode(inline.node(), pieceStyle);
                            from = inline.at() + 1;
                        }
                        if (from < piece.to()) {
                            builder.addSegment(drawn.substring(from - start, piece.to() - start), pieceStyle);
                        }
                    }
                } else if (p.runs().isEmpty() && p.colours().isEmpty()) {
                    builder.addSegment(drawn, lineStyle);
                } else if (p.runs().isEmpty()) {
                    coloured(builder, p.colours(), drawn, start, lineStyle);
                } else {
                    for (StyledPiece piece : p.pieces(start, start + drawn.length())) {
                        builder.addSegment(drawn.substring(piece.from() - start, piece.to() - start),
                                overlay(piece.style(), run, decoration.underline(line.line())));
                    }
                }
                Color tint = decoration.tint(line.line());
                if (tint != null && !drawn.isEmpty()) {
                    builder.addHighlight(start, drawn.length(), tint);
                }
                Color highlight = decoration.highlight(line.line());
                if (highlight != null && !drawn.isEmpty()) {
                    builder.addHighlight(start, drawn.length(), highlight);
                }
                for (int[] part : decoration.marked(line.line(), drawn)) {
                    int from = Math.clamp(part[0], 0, drawn.length());
                    int to = Math.clamp(part[1], from, drawn.length());
                    if (to > from) {
                        builder.addHighlight(start + from, to - from, decoration.markedHighlight());
                    }
                }
                if (decoration.wavy(line.line()) && !drawn.isEmpty()) {
                    builder.addWavyUnderline(start, drawn.length(), Color.web("#c62828"));
                }
                text.append(drawn);
                own.add(run);
                runs.add(run);
            }
            for (InlineText.Run run : p.runs()) {
                // a highlighted phrase stands on its colour, which is the paragraph's to draw behind the text
                if (run.highlight() && run.from() < text.length()) {
                    builder.addHighlight(run.from(), Math.min(run.to(), text.length()) - run.from(), MARKED);
                }
            }
            if (Boolean.TRUE.equals(p.style().get(JUSTIFY_FILL))) {
                // A line of a justified paragraph: a filler wider than any page makes JavaFX wrap after
                // the text, and so justify it; the page clips the filler's own line away.
                builder.addSegment(" ", p.style());
                text.append(' ');
                builder.addInlineNode(() -> {
                    javafx.scene.layout.Region filler = new javafx.scene.layout.Region();
                    filler.setMinSize(4000, 1);
                    filler.setPrefSize(4000, 1);
                    filler.setMaxSize(4000, 1);
                    return filler;
                });
            }
            paragraphs.add(builder.build());
            plain.add(text.toString());
            runsByParagraph.add(List.copyOf(own));
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(RichParagraph.builder().build());
            plain.add("");
            runsByParagraph.add(List.of());
        }
    }

    /**
     * Draws one line's text in the colours of its tokens: the text between them in the line's own
     * style, each token in that style with its colour, weight and slant, on its background where
     * it has one. Every piece keeps the line's style, so each carries the line's run.
     *
     * @param builder   the paragraph being built
     * @param colours   the paragraph's tokens, by offset in its drawn text
     * @param drawn     the line's drawn text
     * @param start     where the line's text begins in the paragraph's
     * @param lineStyle the line's style
     */
    private static void coloured(RichParagraph.Builder builder, List<Colour> colours, String drawn, int start, StyleAttributeMap lineStyle) {
        int end = start + drawn.length();
        int at = start;
        for (Colour colour : colours) {
            int from = Math.max(colour.from(), at);
            int to = Math.min(colour.to(), end);
            if (to <= from) {
                continue;
            }
            if (from > at) {
                builder.addSegment(drawn.substring(at - start, from - start), lineStyle);
            }
            StyleAttributeMap.Builder style = StyleAttributeMap.builder().merge(lineStyle);
            if (colour.text() != null) {
                style.setTextColor(colour.text());
            }
            if (colour.bold()) {
                style.setBold(true);
            }
            if (colour.italic()) {
                style.setItalic(true);
            }
            builder.addSegment(drawn.substring(from - start, to - start), style.build());
            if (colour.background() != null) {
                builder.addHighlight(from, to - from, colour.background());
            }
            at = to;
        }
        if (at < end) {
            builder.addSegment(drawn.substring(at - start), lineStyle);
        }
    }

    /** A span's style with what every piece of a source line carries: its run, and the review queue's underline. */
    private static StyleAttributeMap overlay(StyleAttributeMap style, LineRun run, boolean underline) {
        StyleAttributeMap.Builder b = StyleAttributeMap.builder().merge(style).set(LINE, run);
        if (underline) {
            b.setUnderline(true);
        }
        return b.build();
    }

    /**
     * The link into the document at a position: what a click there follows.
     *
     * @param pos the position
     * @return the key of the block the link points at, or empty when the position is on no such link
     */
    public Optional<String> internalLinkAt(TextPos pos) {
        if (pos == null || pos.index() < 0 || pos.index() >= spec.paragraphs().size()) {
            return Optional.empty();
        }
        return spec.paragraphs().get(pos.index()).linkAt(pos.offset())
                .filter(href -> href.startsWith(InlineText.INTERNAL)).map(href -> href.substring(InlineText.INTERNAL.length()));
    }

    /**
     * The reference to another document at a position: what a click there follows
     * (IKE-Network/ike-issues#1456).
     *
     * @param pos the position
     * @return the reference as written, {@code topics/scope.adoc#exclusions}, or empty when the position is on none
     */
    public Optional<String> referenceAt(TextPos pos) {
        if (pos == null || pos.index() < 0 || pos.index() >= spec.paragraphs().size()) {
            return Optional.empty();
        }
        return spec.paragraphs().get(pos.index()).linkAt(pos.offset())
                .filter(href -> href.startsWith(InlineText.REFERENCE)).map(href -> href.substring(InlineText.REFERENCE.length()));
    }

    /** @return the spec this model was built from */
    public Spec spec() {
        return spec;
    }

    /** @return every run in document order */
    public List<LineRun> runs() {
        return List.copyOf(runs);
    }

    /** @return the runs of one paragraph in order */
    public List<LineRun> runs(int paragraph) {
        return paragraph >= 0 && paragraph < runsByParagraph.size() ? runsByParagraph.get(paragraph) : List.of();
    }

    /**
     * The run holding a text position: the one whose span covers the offset, or, past the
     * paragraph's text, its last run. A position on the separator between two runs resolves to
     * the run before it.
     *
     * @param pos the position
     * @return the run, or empty when the paragraph has no runs
     */
    public Optional<LineRun> runAt(TextPos pos) {
        if (pos == null) {
            return Optional.empty();
        }
        List<LineRun> own = runs(pos.index());
        if (own.isEmpty()) {
            return Optional.empty();
        }
        LineRun before = null;
        for (LineRun run : own) {
            if (run.covers(pos.offset())) {
                return Optional.of(run);
            }
            if (run.end <= pos.offset()) {
                before = run;
            }
        }
        return Optional.of(before != null ? before : own.getLast());
    }

    /**
     * The runs a span touches, snapped to whole runs: from the run holding the span's start to
     * the run holding its end, in document order, whichever way round the two positions are.
     *
     * @param a one end of the span
     * @param b the other end
     * @return the runs, empty when neither end lands on one
     */
    public List<LineRun> runsBetween(TextPos a, TextPos b) {
        Optional<LineRun> first = runAt(a);
        Optional<LineRun> last = runAt(b);
        if (first.isEmpty() || last.isEmpty()) {
            return first.or(() -> last).map(List::of).orElse(List.of());
        }
        int from = runs.indexOf(first.get());
        int to = runs.indexOf(last.get());
        if (from > to) {
            int t = from;
            from = to;
            to = t;
        }
        return List.copyOf(runs.subList(from, to + 1));
    }

    /** @return the runs introduced by the STAMP with that nid */
    public List<LineRun> runsIntroducedBy(long stampNid) {
        return runs.stream().filter(r -> r.line().introduced() != null && r.line().introduced().nid() == stampNid).toList();
    }

    // ── StyledTextModel ───────────────────────────────────────────────────────

    @Override
    public int size() {
        return paragraphs.size();
    }

    @Override
    public String getPlainText(int index) {
        return plain.get(index);
    }

    @Override
    public RichParagraph getParagraph(int index) {
        return paragraphs.get(index);
    }

    @Override
    public StyleAttributeMap getStyleAttributeMap(StyleResolver resolver, TextPos pos, boolean forInsert) {
        return runAt(pos).map(run -> StyleAttributeMap.of(LINE, run)).orElse(StyleAttributeMap.EMPTY);
    }

    // ── typing ────────────────────────────────────────────────────────────────

    /** @return whether the model takes the control's edits: it was built with a {@link Typing} */
    @Override
    public boolean isWritable() {
        return typing != null;
    }

    /**
     * Shows another spec in the place of the model's own, as a control's edit of the text does:
     * for a text put back as it was, or carried over from the model the block was drawn with
     * before. The control draws the model's paragraphs again.
     *
     * @param next the spec to show
     */
    public void show(Spec next) {
        TextPos end = getDocumentEnd();
        load(next);
        fireChangeEvent(TextPos.ZERO, end, plain.isEmpty() ? 0 : plain.getFirst().length(), Math.max(0, plain.size() - 1),
                plain.size() > 1 ? plain.getLast().length() : 0);
    }

    /**
     * Shows another spec of the same text in the place of the model's own: the lines it is drawn
     * from were read again, and its runs are those lines' now. The caret stays where it is. A
     * spec of another text is shown as {@link #show} shows it.
     *
     * @param next the spec to show
     */
    public void restyle(Spec next) {
        if (!next.plainText().equals(spec.plainText())) {
            show(next);
            return;
        }
        TextPos end = getDocumentEnd();
        load(next);
        if (end.compareTo(TextPos.ZERO) > 0) {
            fireStyleChangeEvent(TextPos.ZERO, end);
        }
    }

    @Override
    protected void removeRange(TextPos start, TextPos end) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
        if (start.index() != 0 || end.index() != 0 || end.offset() <= start.offset()) {
            return;                                               // a typed text is one paragraph
        }
        Typed done = typing.removed(start.offset(), end.offset());
        if (done != null && done.spec() != null) {
            load(done.spec());
        }
    }

    @Override
    protected int insertTextSegment(int index, int offset, String text, StyleAttributeMap attrs) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
        if (index != 0 || text == null || text.isEmpty()) {
            return 0;
        }
        Typed done = typing.inserted(offset, text);
        if (done == null) {
            return 0;
        }
        if (done.spec() != null) {
            load(done.spec());
        }
        // what the control takes as the length put in is how far its caret goes on: to where the typing says it stands,
        // which is past a space that was stepped over and short of one the source did not keep
        return Math.max(0, done.caret() - offset);
    }

    /** A typed text is one paragraph: a line break typed in it is the surface's to act on, and one pasted is a space. */
    @Override
    protected void insertLineBreak(int index, int offset) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
    }

    @Override
    protected void insertParagraph(int index, java.util.function.Supplier<javafx.scene.layout.Region> generator) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
    }

    /** The styles are the source's to give: a mark is written in the source, and the text read again. */
    @Override
    protected void applyParagraphStyle(int index, StyleAttributeMap attributes) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
    }

    @Override
    protected void setParagraphStyle(int index, StyleAttributeMap attributes) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
    }

    @Override
    protected void applyStyle(int index, int start, int end, StyleAttributeMap attributes, boolean merge) {
        if (typing == null) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Text pasted into a typed paragraph: its words, on one line. A line break in what is pasted
     * would begin a paragraph, which a paste into one block's text does not.
     */
    private static final class PastedProse extends jfx.incubator.scene.control.richtext.model.DataFormatHandler {

        static final PastedProse INSTANCE = new PastedProse();

        private PastedProse() {
            super(javafx.scene.input.DataFormat.PLAIN_TEXT);
        }

        @Override
        public jfx.incubator.scene.control.richtext.model.StyledInput createStyledInput(Object input, StyleAttributeMap attributes) {
            String text = input == null ? "" : input.toString().strip().replaceAll("\\s*\\R\\s*", " ").replace('\t', ' ');
            return jfx.incubator.scene.control.richtext.model.StyledInput.of(text, attributes);
        }

        @Override
        public Object copy(StyledTextModel model, StyleResolver resolver, TextPos start, TextPos end) throws java.io.IOException {
            return jfx.incubator.scene.control.richtext.model.PlainTextFormatHandler.getInstance().copy(model, resolver, start, end);
        }

        @Override
        public void save(StyledTextModel model, StyleResolver resolver, TextPos start, TextPos end, java.io.OutputStream out)
                throws java.io.IOException {
            jfx.incubator.scene.control.richtext.model.PlainTextFormatHandler.getInstance().save(model, resolver, start, end, out);
        }
    }
}
