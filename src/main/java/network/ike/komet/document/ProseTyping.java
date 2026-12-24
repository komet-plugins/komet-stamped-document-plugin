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

import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.print.InlineText;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The source of one prose block while a person types in its text where they read it
 * (ike-lab-documents topic {@code dev-document-edit-menu}, "The words themselves").
 *
 * <p>What a person types in is the block as it is drawn: its words, with the markup read and
 * gone. What is saved is the block's source. So each change of the drawn text is written here in
 * the source, and the source is then read again as the view reads it, by the view's own
 * {@link Reader}: the change is kept only when the source then draws the text the change asked
 * for, word for word, and is still one block of the kind it was. Nothing is computed that is not
 * then checked this way, as {@link SourceSpan} finds a mark's place. A change that cannot be
 * written so, in a footnote's mark, in the value of an attribute, across a comment line, is
 * refused, and the block is as it was; <em>Edit block</em> opens its source for those.
 *
 * <p>What is typed is words: a character that the source would read as markup is written so
 * that it reads as itself, with a backslash before it where AsciiDoc takes one. A mark is put
 * over selected words by its command, not by typing its characters.
 *
 * <p>Space is the source's to keep. Two words have one space between them, and a line of the
 * source does not end in one. So a space typed before one that already stands there steps over
 * it, and the word typed next is written with a space after it, which comes to what a person
 * typing a word between two others expects; and a space typed at the end of the text is held
 * here, drawn and not yet written, until a word follows it.
 */
final class ProseTyping {

    /** How a block's lines are drawn: the view's own reading of them. */
    interface Reader {

        /**
         * @param lines the block's lines
         * @return how they are drawn, or {@code null} when they are not drawn as one paragraph
         */
        Read read(List<StoredLine> lines);
    }

    /**
     * A block's lines as drawn.
     *
     * @param raw     the lines as the block's kind draws them, before their inline markup is read: one paragraph
     * @param inlined the inline markup read
     * @param spec    what the control shows: the reading, each concept's reference drawn as its chip
     */
    record Read(LineRunModel.Spec raw, LineRunModel.Inlined inlined, LineRunModel.Spec spec) {

        LineRunModel.Reading reading() {
            return inlined.readings().getFirst();
        }

        /** @return the drawn text with every chip as the reference it stands for */
        String expanded() {
            return reading().inline().text().replace('\n', ' ');
        }

        /** @return the text the control shows */
        String shown() {
            return spec.plainText();
        }

        List<LineRunModel.Inline> chips() {
            return spec.paragraphs().getFirst().inlines();
        }
    }

    /**
     * What a change came to.
     *
     * @param spec  what to show, or {@code null} when the text is as it was
     * @param caret where the caret then stands, by offset in the shown text
     */
    record Change(LineRunModel.Spec spec, int caret) { }

    /**
     * A block's source parted in two at a place in its text.
     *
     * @param first  the lines that stay the block's
     * @param second the lines after the place
     */
    record Split(List<String> first, List<String> second) { }

    /** The characters AsciiDoc's inline marks are written with: what a removal of marked words takes with the words. */
    private static final String MARKS = "*_`#^~+";
    /** The characters that begin or end something the source reads as markup, any of which may be written to read as itself. */
    private static final String READ_AS_MARKUP = MARKS + "{[<";

    private final Reader reader;
    /** How many characters at the start of the shown text are the view's own: a list item's marker, an admonition's label. */
    private final int fixed;
    private final Function<List<String>, String> shape;
    private final String shapeAtStart;
    private List<StoredLine> lines;
    /** The block's lines as the store last had them. */
    private List<StoredLine> stored;
    private Read read;
    /** Whether a space typed at the end of the text is drawn there and not yet written. */
    private boolean tail;
    /** Where the caret stands after a space typed there stepped over the space that was there; -1 when none did. */
    private int stepped = -1;
    private String refusal = "";
    private int changes;

    private ProseTyping(Reader reader, List<StoredLine> lines, int fixed, Function<List<String>, String> shape, Read read) {
        this.reader = reader;
        this.fixed = Math.max(0, fixed);
        this.shape = shape;
        this.lines = List.copyOf(lines);
        this.stored = this.lines;
        this.read = read;
        this.shapeAtStart = shape.apply(texts(lines));
    }

    /**
     * Begins typing in a block, when the reader draws its lines as the control shows them: only
     * then does a change of the shown text say what the source should come to.
     *
     * @param reader how the view draws the block's lines
     * @param lines  the block's lines
     * @param fixed  how many characters at the start of the shown text are the view's own
     * @param shape  the blocks a text is read as, so that a change which would make the block another kind is refused
     * @param shown  the text the control shows
     * @return the typing, or empty when the block's text is not typed in where it stands
     */
    static Optional<ProseTyping> begin(Reader reader, List<StoredLine> lines, int fixed, Function<List<String>, String> shape, String shown) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        Read read = one(reader.read(lines));
        if (read == null || !read.shown().equals(shown)) {
            return Optional.empty();
        }
        return Optional.of(new ProseTyping(reader, lines, fixed, shape, read));
    }

    private static Read one(Read read) {
        return read == null || read.raw().paragraphs().size() != 1 || read.inlined().readings().size() != 1
                || read.spec().paragraphs().size() != 1 ? null : read;
    }

    // ── what the surface reads ────────────────────────────────────────────────

    /** @return the block's lines as they now stand: the stored lines' identities, the text as typed */
    List<StoredLine> lines() {
        return lines;
    }

    /** @return the block's source as it now stands */
    String text() {
        return String.join("\n", texts(lines));
    }

    /** @return what the control shows: the source as drawn, with a space typed at its end */
    LineRunModel.Spec spec() {
        return tail ? withTail(read.spec()) : read.spec();
    }

    /** @return whether the source differs from what was last saved */
    boolean dirty() {
        return !texts(lines).equals(texts(stored));
    }

    /** @return whether the block has no words left: a text that is not saved, since a block keeps at least one */
    boolean empty() {
        return content(read.expanded()).isEmpty();
    }

    /** @return why the last change was refused, as a sentence for the person; empty when nothing need be said */
    String refusal() {
        return refusal;
    }

    /** @return how many changes were made, so that what was asked after one can tell whether another followed */
    int changes() {
        return changes;
    }

    /** @return how many characters at the start of the shown text are not the block's words */
    int fixed() {
        return Math.min(fixed, shownLength());
    }

    /** @return the length of the text the block's words are drawn as, without a space held at its end; 0 when it has none */
    int shownLength() {
        return read.expanded().isBlank() ? 0 : read.shown().length();
    }

    /** @return the block's lines as the store last had them */
    List<StoredLine> stored() {
        return stored;
    }

    /**
     * The block was read again from the store: its lines are the stored ones. Words typed since
     * the text was last sent to be saved are kept over them, to be saved in their turn.
     *
     * @param read      the block's lines as stored
     * @param keepTyped whether words were typed that the stored lines were not sent with
     * @return whether the typing goes on over the stored lines; false when they are not drawn as one paragraph
     */
    boolean rebase(List<StoredLine> read, boolean keepTyped) {
        List<StoredLine> now = List.copyOf(read);
        if (keepTyped) {
            List<StoredLine> typed = new ArrayList<>();
            for (StoredLine line : lines) {
                StoredLine same = read.stream().filter(s -> s.nid() == line.nid()).findFirst().orElse(line);
                typed.add(new StoredLine(same.nid(), line.text(), same.introduced(), same.latest(), same.annotations()));
            }
            if (!texts(typed).equals(texts(read))) {
                now = List.copyOf(typed);
            }
        }
        Read again = drawnOrNull(now);
        if (again == null) {
            return false;
        }
        lines = now;
        stored = List.copyOf(read);
        this.read = again;
        tail = tail && !again.expanded().isBlank() && !again.expanded().endsWith(" ");
        return true;
    }

    /**
     * The caret stands at a place of the shown text: a space stepped over counts only for what is typed right there.
     *
     * @param at the place, by offset in the shown text
     */
    void caretAt(int at) {
        if (at != stepped) {
            stepped = -1;
        }
    }

    /** What was sent to be saved is what the store has, though it was not read back: the words are not owed any more. */
    void kept() {
        stored = lines;
    }

    /**
     * Takes the source back to what the store has: the words typed since are gone.
     *
     * @return whether it was taken back
     */
    boolean revert() {
        Read again = drawnOrNull(stored);
        if (again == null) {
            return false;
        }
        lines = stored;
        read = again;
        tail = false;
        stepped = -1;
        changes++;
        return true;
    }

    /**
     * Takes on the text typed in another typing of the same block, whose lines these are.
     *
     * @param typed the block's lines as typed there
     * @return whether the text was taken; false when its lines are not this block's, or are not drawn as one paragraph
     */
    boolean take(List<StoredLine> typed) {
        List<StoredLine> now = new ArrayList<>();
        for (StoredLine line : typed) {
            StoredLine same = lines.stream().filter(s -> s.nid() == line.nid()).findFirst().orElse(null);
            if (same == null) {
                return false;
            }
            now.add(retexted(same, line.text()));
        }
        Read again = now.isEmpty() ? null : drawnOrNull(now);
        if (again == null) {
            return false;
        }
        lines = List.copyOf(now);
        read = again;
        stepped = -1;
        changes++;
        return true;
    }

    private Read drawnOrNull(List<StoredLine> candidate) {
        try {
            return one(reader.read(candidate));
        } catch (RuntimeException unread) {
            return null;
        }
    }

    // ── typing ────────────────────────────────────────────────────────────────

    /**
     * Puts text into the block at a place in its shown text.
     *
     * @param at    the place, by offset in the shown text
     * @param typed the text
     * @return what it came to, or {@code null} when it cannot be written in the source
     */
    Change insert(int at, String typed) {
        refusal = "";
        int steppedAt = stepped;
        stepped = -1;
        String text = typed == null ? "" : typed.replaceAll("\\s+", " ");
        int length = shownLength();
        boolean atTail = tail && at > length;
        int m = Math.clamp(at, fixed(), length);
        if (text.isEmpty()) {
            return new Change(null, atTail ? length + 1 : m);
        }
        String before = read.expanded();
        int e = read.expanded().isBlank() ? 0 : expand(read, m);
        if (!before.isBlank() && before.length() < fixed && e >= before.length()) {
            // a block whose words are all gone draws its marker without the space after it
            before = before + " ".repeat(fixed - before.length());
            e = fixed;
        }
        String lead = atTail && !text.startsWith(" ") ? " " : "";
        // a word typed where a space was stepped over stands between two words: it is written with a space after it
        String trail = steppedAt == m && !atTail && text.length() == 1 && text.charAt(0) != ' ' && e > 0 && e < before.length()
                && before.charAt(e - 1) == ' ' && before.charAt(e) != ' ' ? " " : "";
        String expected = before.substring(0, e) + lead + text + trail + before.substring(e);
        int caret = e + lead.length() + text.length();
        if (squash(expected).equals(squash(before))) {
            // a space where one already stands, or where the source keeps none
            if (atTail) {
                return new Change(null, length + 1);
            }
            if (e < before.length() && before.charAt(e) == ' ') {
                stepped = m + 1;
                return new Change(null, m + 1);                    // steps over the space that is there
            }
            if (e >= before.length() && !before.isBlank() && !before.endsWith(" ")) {
                tail = true;
                changes++;
                return new Change(spec(), length + 1);
            }
            return new Change(null, m);
        }
        List<int[]> places = places(e);
        for (boolean escaped : new boolean[] {false, true}) {
            for (int[] place : places) {
                String line = lines.get(place[0]).text();
                for (String made : written(line, place[1], lead, text, trail, escaped)) {
                    List<StoredLine> next = replaced(place[0], made);
                    Read drawn = verified(next, expected);
                    if (drawn != null) {
                        return accept(next, drawn, expected, caret);
                    }
                }
            }
        }
        if (content(before).isBlank() && !text.isBlank()) {
            // the block has no words, so what is left of its source is the marks of its kind, a heading's or a list
            // item's: its first word is written after them and a space, as the kind is written
            for (int[] place : places) {
                String line = lines.get(place[0]).text();
                if (line.isEmpty() || line.endsWith(" ")) {
                    continue;
                }
                for (String made : written(line + " ", line.length() + 1, "", text, "", false)) {
                    List<StoredLine> next = replaced(place[0], made);
                    Read drawn = verified(next, expected);
                    if (drawn != null) {
                        return accept(next, drawn, expected, caret);
                    }
                }
            }
        }
        if (text.length() > 1) {
            return each(at, text);
        }
        refusal = "That cannot be typed here: the source reads it as markup at this place. Edit block opens the source.";
        return null;
    }

    /** Text that does not go in whole, pasted text with markup characters in it, goes in a character at a time, each written to read as itself. */
    private Change each(int at, String text) {
        List<StoredLine> linesBefore = lines;
        Read readBefore = read;
        boolean tailBefore = tail;
        Change last = null;
        int caret = at;
        for (int i = 0; i < text.length(); i++) {
            Change one = insert(caret, text.substring(i, i + 1));
            if (one == null) {
                lines = linesBefore;
                read = readBefore;
                tail = tailBefore;
                refusal = "That text cannot be pasted here as words: the source reads part of it as markup. Edit block opens the source.";
                return null;
            }
            caret = one.caret();
            last = one;
        }
        return last == null ? null : new Change(spec(), caret);
    }

    /**
     * Takes characters out of the block's shown text.
     *
     * @param from the first, by offset in the shown text
     * @param to   the offset after the last
     * @return what it came to, or {@code null} when they cannot be taken out of the source
     */
    Change remove(int from, int to) {
        refusal = "";
        stepped = -1;
        int length = shownLength();
        boolean tailGoes = false;
        if (tail && to > length) {
            if (from >= length) {
                tail = false;
                changes++;
                return new Change(spec(), length);
            }
            to = length;
            tailGoes = true;
        }
        int floor = fixed();
        if (to <= floor || read.expanded().isBlank()) {
            return null;                                           // the marker or the label is the block's kind, not its words
        }
        from = Math.max(from, floor);
        to = Math.min(to, length);
        if (from >= to) {
            return null;
        }
        String before = read.expanded();
        int e1 = expand(read, from);
        int e2 = expand(read, to);
        String expected = before.substring(0, e1) + before.substring(e2);
        if (squash(expected).equals(squash(before))) {
            return new Change(null, from);
        }
        for (List<StoredLine> next : removals(e1, e2)) {
            Read drawn = verified(next, expected);
            if (drawn != null) {
                if (tailGoes) {
                    tail = false;
                }
                return accept(next, drawn, expected, e1);
            }
        }
        refusal = "Those characters cannot be taken out here: they are not words of this block's source, or a mark would be left half open."
                + " Edit block opens the source.";
        return null;
    }

    /**
     * Parts the block's source at a place in its shown text, for a new paragraph to begin there.
     *
     * @param at the place, by offset in the shown text
     * @return the two parts, or empty when the place is the text's start or end, or stands inside marked words
     */
    Optional<Split> split(int at) {
        if (read.expanded().isBlank()) {
            return Optional.empty();
        }
        int m = Math.clamp(at, fixed(), shownLength());
        int e = expand(read, m);
        String before = read.expanded();
        String head = before.substring(0, e);
        String rest = before.substring(e);
        if (content(head).isEmpty() || rest.isBlank()) {
            return Optional.empty();
        }
        for (int[] place : places(e)) {
            String line = lines.get(place[0]).text();
            String left = line.substring(0, place[1]).stripTrailing();
            String right = line.substring(place[1]).stripLeading();
            List<StoredLine> first = new ArrayList<>(lines.subList(0, place[0]));
            if (!left.isBlank()) {
                first.add(retexted(lines.get(place[0]), left));
            }
            List<StoredLine> second = new ArrayList<>();
            if (!right.isBlank()) {
                second.add(retexted(lines.get(place[0]), right));
            }
            second.addAll(lines.subList(place[0] + 1, lines.size()));
            if (first.isEmpty() || second.isEmpty() || verified(first, head) == null) {
                continue;
            }
            Read after;
            try {
                after = one(reader.read(second));
            } catch (RuntimeException unread) {
                continue;
            }
            if (after == null) {
                continue;
            }
            String drawn = after.expanded();
            if (squash(drawn.substring(Math.min(fixed, drawn.length()))).equals(squash(rest))) {
                return Optional.of(new Split(texts(first), texts(second)));
            }
        }
        return Optional.empty();
    }

    /**
     * Whether lines are drawn by a reader as a text, spaces aside: how a block joined to another is checked.
     *
     * @param reader   how the block is drawn
     * @param lines    the lines
     * @param expected the text they should draw, every chip as its reference
     * @return whether they draw it
     */
    static boolean draws(Reader reader, List<StoredLine> lines, String expected) {
        try {
            Read read = one(reader.read(lines));
            return read != null && squash(read.expanded()).equals(squash(expected));
        } catch (RuntimeException unread) {
            return false;
        }
    }

    /** @return the text a reader draws lines as, every chip as its reference; empty when they are not one paragraph */
    static Optional<String> drawn(Reader reader, List<StoredLine> lines) {
        try {
            return Optional.ofNullable(one(reader.read(lines))).map(Read::expanded);
        } catch (RuntimeException unread) {
            return Optional.empty();
        }
    }

    // ── a change, checked ─────────────────────────────────────────────────────

    /** The lines as drawn, when they draw the text expected, spaces aside, and are still the block they were; else null. */
    private Read verified(List<StoredLine> candidate, String expected) {
        if (candidate.isEmpty()) {
            return null;
        }
        Read made;
        try {
            made = one(reader.read(candidate));
        } catch (RuntimeException unread) {
            return null;
        }
        if (made == null || !squash(made.expanded()).equals(squash(expected))) {
            return null;
        }
        // a block left with no words is not saved, so what its source would be read as is not asked
        if (!content(made.expanded()).isEmpty() && !shape.apply(texts(candidate)).equals(shapeAtStart)) {
            return null;
        }
        return made;
    }

    private Change accept(List<StoredLine> next, Read made, String expected, int caretInExpected) {
        lines = List.copyOf(next);
        read = made;
        changes++;
        String now = made.expanded();
        // a space the person left at the text's end is drawn, though the source does not keep it
        tail = caretInExpected >= expected.length() && expected.endsWith(" ") && !now.isBlank() && !now.endsWith(" ");
        if (now.isBlank()) {
            return new Change(spec(), 0);
        }
        int caret = tail ? shownLength() + 1 : Math.max(fixed(), collapse(made, locate(expected, caretInExpected, now)));
        return new Change(spec(), caret);
    }

    // ── from the drawn text to the source ─────────────────────────────────────

    /**
     * Where in the source text typed at a place of the drawn text may be written: each a line's
     * index and a column in it, the likeliest first. Between two drawn characters the source may
     * hold markup, so there may be several: the place right after what drew the character before
     * comes first, so that typing at the end of marked words goes on in the mark.
     */
    private List<int[]> places(int e) {
        List<int[]> out = new ArrayList<>();
        LineRunModel.Reading reading = read.reading();
        String source = reading.source();
        InlineText inline = reading.inline();
        List<Integer> at = new ArrayList<>();
        if (!read.expanded().isBlank()) {
            int first = -1;
            int last = -1;
            int below = -1;
            int above = -1;
            for (int s = 0; s <= source.length(); s++) {
                int d = inline.drawnAt(s);
                if (d == e) {
                    if (first < 0) {
                        first = s;
                    }
                    last = s;
                } else if (d < e) {
                    below = s;
                } else if (above < 0) {
                    above = s;
                }
            }
            if (first >= 0) {
                at.add(first);
                if (last != first) {
                    at.add(last);
                }
                for (int s = first + 1; s < last && at.size() < 8; s++) {
                    at.add(s);
                }
            } else {
                if (above >= 0) {
                    at.add(above);
                }
                if (below >= 0) {
                    at.add(below);
                }
            }
        }
        int[] starts = reading.starts();
        List<LineRunModel.Line> drawn = read.raw().paragraphs().getFirst().lines();
        for (int s : at) {
            int i = lineAt(starts, s);
            int k = indexOf(drawn.get(i).line().nid());
            if (k < 0) {
                continue;
            }
            String stored = lines.get(k).text();
            String shown = lineText(source, starts, i);
            int[] src = align(stored, shown);
            int r = s - starts[i];
            if (r > 0 && r <= src.length && src[r - 1] >= 0) {
                add(out, k, src[r - 1] + 1);
            }
            if (r < src.length && src[r] >= 0) {
                add(out, k, src[r]);
            }
        }
        if (e >= read.expanded().stripTrailing().length()) {
            // after the last word: the end of the last line that is drawn
            int k = Math.max(0, indexOf(drawn.getLast().line().nid()));
            add(out, k, lines.get(k).text().length());
        }
        return out;
    }

    /**
     * The line as it may be written with text put in at a column, the plainest first. Text that
     * the source would read as markup is then written to read as itself: a backslash before the
     * character, or before the character it would pair with, or the character passed through.
     * What is typed may also complete markup that characters already there begin, as a space
     * after a second star does: one of those characters is then written to read as itself.
     */
    private static List<String> written(String line, int c, String lead, String text, String trail, boolean escaped) {
        String left = line.substring(0, c);
        String right = line.substring(c);
        List<String> out = new ArrayList<>();
        if (!escaped) {
            out.add(joined(left, lead + text + trail, right));
            if (right.isBlank() && lead.isEmpty() && trail.isEmpty() && !left.isEmpty() && !left.endsWith(" ") && !text.startsWith(" ")) {
                // after what is not drawn at the line's end, a label's colon: the words begin after a space
                out.add(left + " " + text);
            }
            return out;
        }
        if (text.length() != 1) {
            return out;
        }
        char ch = text.charAt(0);
        if (!Character.isLetterOrDigit(ch) && ch != ' ') {
            out.add(joined(left, lead + "\\" + ch + trail, right));
            for (char opener : openers(ch)) {
                int j = left.lastIndexOf(opener);
                if (j >= 0) {
                    out.add(joined(left.substring(0, j) + "\\" + left.substring(j), lead + ch + trail, right));
                    if (opener == '[') {
                        // a macro is its name and its brackets: the backslash stands before the name
                        int w = j;
                        while (w > 0 && (Character.isLetterOrDigit(left.charAt(w - 1)) || ":-_./#".indexOf(left.charAt(w - 1)) >= 0)) {
                            w--;
                        }
                        if (w < j) {
                            out.add(joined(left.substring(0, w) + "\\" + left.substring(w), lead + ch + trail, right));
                        }
                    }
                }
            }
            if (ch != '+') {
                out.add(joined(left, lead + "+" + ch + "+" + trail, right));
            }
        }
        // the nearest characters that the source may now read as markup, each in its turn written to read as itself
        int tried = 0;
        for (int j = left.length() - 1; j >= 0 && tried < 4; j--) {
            if (READ_AS_MARKUP.indexOf(left.charAt(j)) >= 0 && (j == 0 || left.charAt(j - 1) != '\\')) {
                out.add(joined(left.substring(0, j) + "\\" + left.substring(j), lead + text + trail, right));
                tried++;
            }
        }
        tried = 0;
        for (int j = 0; j < right.length() && tried < 4; j++) {
            if (READ_AS_MARKUP.indexOf(right.charAt(j)) >= 0 && (j == 0 ? !left.endsWith("\\") : right.charAt(j - 1) != '\\')) {
                out.add(joined(left, lead + text + trail, right.substring(0, j) + "\\" + right.substring(j)));
                tried++;
            }
        }
        return out;
    }

    private static char[] openers(char ch) {
        return switch (ch) {
            case '}' -> new char[] {'{'};
            case ']' -> new char[] {'['};
            case '>' -> new char[] {'<'};
            case ')' -> new char[] {'('};
            default -> new char[] {ch};
        };
    }

    /** Three parts of a line as one, with one space where two would meet and none left at the line's end. */
    private static String joined(String left, String middle, String right) {
        if (middle.startsWith(" ") && (left.endsWith(" ") || left.isEmpty())) {
            middle = middle.substring(1);
        }
        if (middle.endsWith(" ") && right.startsWith(" ")) {
            middle = middle.substring(0, middle.length() - 1);
        }
        String made = left + middle + right;
        return right.isBlank() ? made.stripTrailing() : made;
    }

    /**
     * The source as it may stand with a stretch of the drawn text taken out, the likeliest first:
     * the characters that drew the stretch and nothing else; then those with the marks that stood
     * around them, which would otherwise be left with nothing between them. A line whose words
     * all go is taken out with them.
     */
    private List<List<StoredLine>> removals(int e1, int e2) {
        List<List<StoredLine>> out = new ArrayList<>();
        LineRunModel.Reading reading = read.reading();
        String source = reading.source();
        InlineText inline = reading.inline();
        int[] starts = reading.starts();
        int s1 = 0;
        int s2 = source.length();
        for (int s = 0; s <= source.length(); s++) {
            if (inline.drawnAt(s) <= e1) {
                s1 = s;
            }
        }
        for (int s = source.length(); s >= 0; s--) {
            if (inline.drawnAt(s) >= e2) {
                s2 = s;
            }
        }
        if (s2 < s1) {
            return out;
        }
        int lines3 = starts.length - 1;
        int i1 = lineAt(starts, s1);
        int i2 = lineAt(starts, s2);
        // every word of its lines: the break after them goes too, or the one before when they are the last
        if (s1 == starts[i1] && s2 == lineEnd(source, starts, i2)) {
            if (i2 + 1 < lines3) {
                addRemoval(out, s1, s2 + 1);
            } else if (i1 > 0) {
                addRemoval(out, s1 - 1, s2);
            }
        }
        addRemoval(out, s1, s2);
        int w1 = s1;
        while (w1 > starts[lineAt(starts, s1)] && MARKS.indexOf(source.charAt(w1 - 1)) >= 0) {
            w1--;
        }
        int w2 = s2;
        while (w2 < lineEnd(source, starts, i2) && MARKS.indexOf(source.charAt(w2)) >= 0) {
            w2++;
        }
        if (w1 < s1 && w2 > s2) {
            // as many on each side: the marks that open and close around the words
            int around = Math.min(s1 - w1, w2 - s2);
            addRemoval(out, s1 - around, s2 + around);
            if (around != s1 - w1 || around != w2 - s2) {
                addRemoval(out, w1, w2);
            }
        }
        return out;
    }

    /** One removal from the source as read, {@code [s1, s2)}, written in the stored lines: with the spaces at the join tidied, then as it falls. */
    private void addRemoval(List<List<StoredLine>> out, int s1, int s2) {
        LineRunModel.Reading reading = read.reading();
        String source = reading.source();
        int[] starts = reading.starts();
        List<LineRunModel.Line> drawn = read.raw().paragraphs().getFirst().lines();
        int i1 = lineAt(starts, s1);
        int i2 = lineAt(starts, s2);
        int k1 = indexOf(drawn.get(i1).line().nid());
        int k2 = indexOf(drawn.get(i2).line().nid());
        if (k1 < 0 || k2 < k1) {
            return;
        }
        for (int k = k1 + 1; k < k2; k++) {
            long nid = lines.get(k).nid();
            if (drawn.stream().noneMatch(line -> line.line().nid() == nid)) {
                return;                                            // a line between them that is not drawn, a comment, would go unseen
            }
        }
        String first = lines.get(k1).text();
        String last = lines.get(k2).text();
        int[] src1 = align(first, lineText(source, starts, i1));
        int[] src2 = k2 == k1 ? src1 : align(last, lineText(source, starts, i2));
        int r1 = s1 - starts[i1];
        int r2 = s2 - starts[i2];
        int c1;
        if (r1 < src1.length) {
            c1 = src1[r1] >= 0 ? src1[r1] : r1 > 0 && src1[r1 - 1] >= 0 ? src1[r1 - 1] + 1 : -1;
        } else {
            // from the line's end, where its break is taken out: the line stays whole, with whatever it holds that is not drawn
            c1 = k2 > k1 ? first.length() : r1 > 0 && src1[r1 - 1] >= 0 ? src1[r1 - 1] + 1 : first.length();
        }
        int c2;
        if (r2 > 0) {
            c2 = src2[r2 - 1] >= 0 ? src2[r2 - 1] + 1 : r2 < src2.length && src2[r2] >= 0 ? src2[r2] : -1;
        } else {
            // to the line's start, where the break before it is taken out: the line stays whole
            c2 = k2 > k1 ? 0 : src2.length > 0 && src2[0] >= 0 ? src2[0] : firstAligned(src2);
        }
        if (c1 < 0 || c2 < 0 || (k1 == k2 && c2 < c1)) {
            return;
        }
        String left = first.substring(0, c1);
        String right = k2 > k1 && c2 == 0 ? last.stripLeading() : last.substring(c2);
        for (boolean tidy : new boolean[] {true, false}) {
            String made = tidy ? tidied(left, right) : left + right;
            List<StoredLine> next = new ArrayList<>(lines.subList(0, k1));
            if (!made.isBlank() || lines.size() - (k2 - k1) == 1) {
                next.add(retexted(lines.get(k1), made.isBlank() ? "" : made));
            }
            next.addAll(lines.subList(k2 + 1, lines.size()));
            if (out.stream().noneMatch(have -> texts(have).equals(texts(next)))) {
                out.add(next);
            }
        }
    }

    private static int firstAligned(int[] src) {
        for (int at : src) {
            if (at >= 0) {
                return at;
            }
        }
        return 0;
    }

    /** Two parts of a line as one, where words were taken from between them: one space between two words, none beside a mark or at an end. */
    private static String tidied(String left, String right) {
        for (int pass = 0; pass < 2; pass++) {
            Character a = left.isEmpty() ? null : left.charAt(left.length() - 1);
            Character b = right.isEmpty() ? null : right.charAt(0);
            if (b != null && b == ' ' && (a == null || a == ' ' || MARKS.indexOf(a) >= 0 && opens(left))) {
                right = right.substring(1);
            } else if (a != null && a == ' ' && (b == null || MARKS.indexOf(b) >= 0 && closes(right))) {
                left = left.substring(0, left.length() - 1);
            } else {
                break;
            }
        }
        String made = left + right;
        return left.isBlank() ? made.stripLeading() : right.isBlank() ? made.stripTrailing() : made;
    }

    /** Whether the marks a text ends with open a marked phrase: they stand at its start or after a space. */
    private static boolean opens(String left) {
        int at = left.length();
        while (at > 0 && MARKS.indexOf(left.charAt(at - 1)) >= 0) {
            at--;
        }
        return at == 0 || left.charAt(at - 1) == ' ';
    }

    /** Whether the marks a text begins with close a marked phrase: they stand at its end or before a space or a point. */
    private static boolean closes(String right) {
        int at = 0;
        while (at < right.length() && MARKS.indexOf(right.charAt(at)) >= 0) {
            at++;
        }
        return at == right.length() || !Character.isLetterOrDigit(right.charAt(at));
    }

    private List<StoredLine> replaced(int k, String text) {
        List<StoredLine> next = new ArrayList<>(lines);
        next.set(k, retexted(lines.get(k), text));
        return next;
    }

    private static StoredLine retexted(StoredLine line, String text) {
        return new StoredLine(line.nid(), text, line.introduced(), line.latest(), line.annotations());
    }

    private int indexOf(long nid) {
        for (int k = 0; k < lines.size(); k++) {
            if (lines.get(k).nid() == nid) {
                return k;
            }
        }
        return -1;
    }

    private static void add(List<int[]> places, int k, int c) {
        if (places.stream().noneMatch(p -> p[0] == k && p[1] == c)) {
            places.add(new int[] {k, c});
        }
    }

    /** The line of the source as read that an offset of it stands on: the end of a line is that line's. */
    private static int lineAt(int[] starts, int s) {
        int i = 0;
        while (i + 2 < starts.length && starts[i + 1] <= s) {
            i++;
        }
        return i;
    }

    private static int lineEnd(String source, int[] starts, int i) {
        return i + 2 < starts.length ? starts[i + 1] - 1 : source.length();
    }

    private static String lineText(String source, int[] starts, int i) {
        return source.substring(starts[i], Math.max(starts[i], lineEnd(source, starts, i)));
    }

    // ── chips: one character shown for a reference written ────────────────────

    /** The offset in the text with every chip as its reference, of an offset in the shown text. */
    private static int expand(Read read, int m) {
        int e = m;
        for (LineRunModel.Inline chip : read.chips()) {
            if (chip.at() < m) {
                e += chip.source().length() - 1;
            }
        }
        return Math.clamp(e, 0, read.expanded().length());
    }

    /** The offset in the shown text of an offset in the text with every chip as its reference: one inside a reference is after its chip. */
    private static int collapse(Read read, int e) {
        int grown = 0;
        for (LineRunModel.Inline chip : read.chips()) {
            int start = chip.at() + grown;
            int length = chip.source().length();
            if (e >= start + length) {
                grown += length - 1;
            } else if (e > start) {
                return chip.at() + 1;
            } else {
                break;
            }
        }
        return Math.clamp(e - grown, 0, read.shown().length());
    }

    // ── text ──────────────────────────────────────────────────────────────────

    private String content(String expanded) {
        return expanded.substring(Math.min(fixed, expanded.length())).strip();
    }

    private static List<String> texts(List<StoredLine> lines) {
        return lines.stream().map(StoredLine::text).toList();
    }

    /** A text with each run of space as one space and none at its ends: what two texts are compared as, the source keeping space its own way. */
    static String squash(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    /**
     * Where a place of one text stands in another that differs from it only in space: after as
     * many characters that are not space, and after the space that follows them when the place
     * was after one.
     */
    static int locate(String expected, int place, String actual) {
        int solid = 0;
        for (int i = 0; i < Math.min(place, expected.length()); i++) {
            if (!Character.isWhitespace(expected.charAt(i))) {
                solid++;
            }
        }
        boolean afterSpace = place > 0 && place <= expected.length() && Character.isWhitespace(expected.charAt(place - 1));
        int at = 0;
        int seen = 0;
        while (at < actual.length() && seen < solid) {
            if (!Character.isWhitespace(actual.charAt(at))) {
                seen++;
            }
            at++;
        }
        if (afterSpace && solid > 0 && at < actual.length() && Character.isWhitespace(actual.charAt(at))) {
            at++;
        }
        return at;
    }

    private static LineRunModel.Spec withTail(LineRunModel.Spec spec) {
        LineRunModel.Paragraph p = spec.paragraphs().getFirst();
        List<LineRunModel.Line> shown = new ArrayList<>(p.lines());
        LineRunModel.Line last = shown.getLast();
        shown.set(shown.size() - 1, new LineRunModel.Line(last.line(), last.text() + " "));
        return new LineRunModel.Spec(List.of(new LineRunModel.Paragraph(shown, p.separator(), p.style(), p.runs(), p.inlines(), p.colours())));
    }

    /**
     * Which character of a stored line each character of the line as read came from, or -1 for one
     * the reading put there: a marker drawn for the one written, an attribute's value. The two
     * are matched by what they share at their ends, then by the longest stretch they share
     * between, and so on within what is left, which keeps a word to the place it is written at
     * when the same word also stands in something the reading leaves out.
     *
     * @param stored the line as stored
     * @param shown  the line as read, before its inline markup is
     * @return for each character of {@code shown}, its index in {@code stored} or -1
     */
    static int[] align(String stored, String shown) {
        int[] src = new int[shown.length()];
        Arrays.fill(src, -1);
        match(stored, 0, stored.length(), shown, 0, shown.length(), src);
        return src;
    }

    private static void match(String l, int l0, int l1, String r, int r0, int r1, int[] src) {
        while (l0 < l1 && r0 < r1 && l.charAt(l0) == r.charAt(r0)) {
            src[r0++] = l0++;
        }
        while (l0 < l1 && r0 < r1 && l.charAt(l1 - 1) == r.charAt(r1 - 1)) {
            src[--r1] = --l1;
        }
        if (l0 >= l1 || r0 >= r1 || (long) (l1 - l0) * (r1 - r0) > 4_000_000L) {
            return;                                                // nothing left to match, or too much to compare at a keystroke
        }
        int best = 0;
        int bestL = 0;
        int bestR = 0;
        int[] above = new int[r1 - r0 + 1];
        int[] row = new int[r1 - r0 + 1];
        for (int i = l0; i < l1; i++) {
            for (int j = r0; j < r1; j++) {
                int run = l.charAt(i) == r.charAt(j) ? above[j - r0] + 1 : 0;
                row[j - r0 + 1] = run;
                if (run > best) {
                    best = run;
                    bestL = i - run + 1;
                    bestR = j - run + 1;
                }
            }
            int[] swap = above;
            above = row;
            row = swap;
        }
        if (best == 0) {
            return;
        }
        for (int t = 0; t < best; t++) {
            src[bestR + t] = bestL + t;
        }
        match(l, l0, bestL, r, r0, bestR, src);
        match(l, bestL + best, l1, r, bestR + best, r1, src);
    }
}
