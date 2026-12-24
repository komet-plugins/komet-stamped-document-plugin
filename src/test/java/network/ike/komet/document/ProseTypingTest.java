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

import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import network.ike.komet.document.print.InlineText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typing in a block's text where it is read: each change of the drawn text is written in the
 * block's source, and kept only when the source then draws the text the change asked for.
 */
class ProseTypingTest {

    private static final StyleAttributeMap PROSE = StyleAttributeMap.builder().setFontSize(14).build();
    private static final Pattern ITEM = Pattern.compile("^\\s*(\\*+|-|\\.+|\\d+\\.)\\s+");
    private static final Pattern CHIP = Pattern.compile("c:\\d+");

    private static List<StoredLine> lines(String... texts) {
        List<StoredLine> lines = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            lines.add(new StoredLine(i + 1, texts[i], null, null, List.of()));
        }
        return lines;
    }

    private static ProseTyping.Read read(List<LineRunModel.Line> drawn) {
        LineRunModel.Spec raw = new LineRunModel.Spec(List.of(new LineRunModel.Paragraph(drawn, " ", PROSE)));
        LineRunModel.Inlined inlined = raw.inlined(new InlineText.Numbering());
        return new ProseTyping.Read(raw, inlined, inlined.spec().withInlines(text -> {
            List<LineRunModel.Token> tokens = new ArrayList<>();
            Matcher m = CHIP.matcher(text);
            while (m.find()) {
                tokens.add(new LineRunModel.Token(m.start(), m.end(), () -> null));
            }
            return tokens;
        }));
    }

    /** A paragraph as the Reading view draws it: its lines joined by a space, a comment line drawing nothing. */
    private static ProseTyping.Reader paragraph() {
        return lines -> {
            List<LineRunModel.Line> drawn = new ArrayList<>();
            for (StoredLine line : lines) {
                if (!line.text().strip().startsWith("//") && !line.text().isBlank()) {
                    drawn.add(new LineRunModel.Line(line, line.text()));
                }
            }
            if (drawn.isEmpty()) {
                lines.forEach(line -> drawn.add(new LineRunModel.Line(line, "")));
            }
            return read(drawn);
        };
    }

    /** A list item: its marker drawn as a bullet, then its words. */
    private static ProseTyping.Reader item() {
        return lines -> {
            List<LineRunModel.Line> drawn = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String text = ITEM.matcher(lines.get(i).text()).replaceFirst("").strip();
                drawn.add(new LineRunModel.Line(lines.get(i), i == 0 ? "• " + text : text));
            }
            return read(drawn);
        };
    }

    /** An admonition written on a line of its own words: its label, then its words. */
    private static ProseTyping.Reader note() {
        return lines -> {
            List<LineRunModel.Line> drawn = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String text = lines.get(i).text().strip();
                drawn.add(new LineRunModel.Line(lines.get(i), i == 0 ? "Note — " + text.replaceFirst("^NOTE:\\s*", "") : text));
            }
            return read(drawn);
        };
    }

    private static ProseTyping begin(ProseTyping.Reader reader, int fixed, String... texts) {
        List<StoredLine> lines = lines(texts);
        String shown = reader.read(lines).shown();
        return ProseTyping.begin(reader, lines, fixed, DocumentSurfaceView::shapeOf, shown).orElseThrow();
    }

    private static String shown(ProseTyping typing) {
        return typing.spec().plainText();
    }

    /** Types text a character at a time from a place, as keys do, and returns where the caret then stands. */
    private static int type(ProseTyping typing, int at, String text) {
        int caret = at;
        for (int i = 0; i < text.length(); i++) {
            ProseTyping.Change change = typing.insert(caret, text.substring(i, i + 1));
            assertNotNull(change, () -> "typing is refused: " + typing.refusal());
            caret = change.caret();
        }
        return caret;
    }

    @Test
    void wordsTypedInTheTextAreWrittenOnTheLineTheyStandOn() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.");
        assertEquals("One claim. A second.", shown(typing));
        assertFalse(typing.dirty());

        int caret = type(typing, 4, "big ");
        assertEquals(8, caret);
        assertEquals("One big claim. A second.", shown(typing));
        assertEquals("One big claim.\nA second.", typing.text());
        assertTrue(typing.dirty());

        caret = type(typing, shown(typing).indexOf("second"), "clear ");
        assertEquals("One big claim. A clear second.", shown(typing));
        assertEquals("One big claim.\nA clear second.", typing.text());
        assertEquals(shown(typing).indexOf("second"), caret);
        assertEquals(List.of(1L, 2L), typing.lines().stream().map(StoredLine::nid).toList(), "the lines keep their identities");
    }

    @Test
    void textPutInWholeIsWrittenAsItIsTyped() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.");
        ProseTyping.Change change = typing.insert(4, "bold  new\n");
        assertNotNull(change);
        assertEquals("One bold new claim.", shown(typing), "space in what is pasted is one space");
        assertEquals("One bold new claim.", typing.text());
        assertEquals("One bold new ".length(), change.caret());
    }

    @Test
    void aSpaceAtTheEndIsDrawnAndWrittenWhenAWordFollows() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.");
        int end = shown(typing).length();

        ProseTyping.Change space = typing.insert(end, " ");
        assertNotNull(space);
        assertEquals("One claim. A second. ", shown(typing), "the space is drawn");
        assertEquals(end + 1, space.caret());
        assertEquals("One claim.\nA second.", typing.text(), "and the source's line does not end in one");
        assertFalse(typing.dirty());

        ProseTyping.Change again = typing.insert(end + 1, " ");
        assertNotNull(again);
        assertNull(again.spec(), "a second space changes nothing");
        assertEquals(end + 1, again.caret());

        int caret = type(typing, end + 1, "Now");
        assertEquals("One claim. A second. Now", shown(typing));
        assertEquals("One claim.\nA second. Now", typing.text());
        assertEquals(shown(typing).length(), caret);
    }

    @Test
    void theSpaceHeldAtTheEndGoesWithBackspace() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.");
        typing.insert(10, " ");
        assertEquals("One claim. ", shown(typing));
        ProseTyping.Change back = typing.remove(10, 11);
        assertNotNull(back);
        assertEquals("One claim.", shown(typing));
        assertEquals(10, back.caret());
        assertFalse(typing.dirty());
    }

    @Test
    void aSpaceTypedWhereOneStandsStepsOverIt() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.");
        ProseTyping.Change change = typing.insert(3, " ");
        assertNotNull(change);
        assertNull(change.spec(), "the text is as it was");
        assertEquals(4, change.caret());
        assertFalse(typing.dirty());
    }

    @Test
    void aWordTypedAfterASpaceThatSteppedOverOneStandsBetweenTwoWords() {
        // the caret stands after "One", before the space: a person types " big" and expects a word between two
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.");
        int caret = type(typing, 3, " big");
        assertEquals("One big claim. A second.", shown(typing));
        assertEquals("One big claim.\nA second.", typing.text());
        assertEquals("One big".length(), caret, "the caret stands after the word, before the space that follows it");

        // the same where the space is the break between two lines of the source
        caret = type(typing, "One big claim.".length(), " Then");
        assertEquals("One big claim. Then A second.", shown(typing));
        assertEquals("One big claim. Then".length(), caret);
        assertEquals("One big claim. Then A second.", paragraph().read(typing.lines()).shown());

        // a caret put there by a click, not by the space, types as it always does
        ProseTyping clicked = begin(paragraph(), 0, "One claim.");
        clicked.insert(3, " ");
        clicked.caretAt(7);
        clicked.caretAt(4);
        type(clicked, 4, "x");
        assertEquals("One xclaim.", shown(clicked));
    }

    @Test
    void aSpaceThatWouldCompleteAMarkLeavesTheCharactersAsTyped() {
        ProseTyping typing = begin(paragraph(), 0, "on two lines.");
        int caret = type(typing, "on two".length(), " *short* ");
        assertEquals("on two *short* lines.", shown(typing));
        assertEquals("on two *short* ".length(), caret);
        assertEquals("on two *short* lines.", paragraph().read(typing.lines()).shown(), "the source reads as the text typed: " + typing.text());

        ProseTyping end = begin(paragraph(), 0, "A word");
        type(end, 6, " _so_ it is");
        assertEquals("A word _so_ it is", shown(end));
        assertEquals("A word _so_ it is", paragraph().read(end.lines()).shown(), end.text());
    }

    @Test
    void typingAtTheEndOfMarkedWordsGoesOnInTheMark() {
        ProseTyping typing = begin(paragraph(), 0, "A *bold* word.");
        assertEquals("A bold word.", shown(typing));
        int caret = type(typing, 6, "er");
        assertEquals("A bolder word.", shown(typing));
        assertEquals("A *bolder* word.", typing.text());
        assertEquals(8, caret);
    }

    @Test
    void aCharacterTheSourceWouldReadAsMarkupIsWrittenToReadAsItself() {
        ProseTyping typing = begin(paragraph(), 0, "One claim here.");
        int open = type(typing, 4, "*");
        assertEquals("One *claim here.", shown(typing));
        int close = type(typing, open + "claim".length(), "*");
        assertEquals("One *claim* here.", shown(typing), "two stars typed are two stars, not a mark");
        assertEquals(open + "claim".length() + 1, close);
        assertNotEquals("One *claim* here.", typing.text());
        assertEquals("One *claim* here.", paragraph().read(typing.lines()).shown(), "the source reads as the text typed");
    }

    private static void assertNotEquals(String unexpected, String actual) {
        assertFalse(unexpected.equals(actual), () -> "the source is written so that it reads as typed, not as " + unexpected);
    }

    @Test
    void anAttributeReferenceTypedIsNotLeftToBeRead() {
        ProseTyping typing = begin(paragraph(), 0, "The value.");
        int caret = type(typing, 4, "{name} ");
        assertEquals("The {name} value.", shown(typing));
        assertEquals("The {name} ".length(), caret);
        assertEquals("The {name} value.", paragraph().read(typing.lines()).shown());
    }

    @Test
    void charactersAreTakenOutOfTheLineThatWroteThem() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.");
        ProseTyping.Change change = typing.remove(0, 4);
        assertNotNull(change);
        assertEquals("claim. A second.", shown(typing));
        assertEquals("claim.\nA second.", typing.text());
        assertEquals(0, change.caret());

        change = typing.remove(5, 6);
        assertNotNull(change);
        assertEquals("claim A second.", shown(typing));
        assertEquals("claim\nA second.", typing.text());
        assertEquals(5, change.caret());
    }

    @Test
    void markedWordsTakenOutTakeTheirMarksWithThem() {
        ProseTyping typing = begin(paragraph(), 0, "A *bold* word.");
        ProseTyping.Change change = typing.remove(2, 6);
        assertNotNull(change, typing::refusal);
        assertEquals("A word.", shown(typing));
        assertEquals("A word.", typing.text());
        assertEquals(2, change.caret());
    }

    @Test
    void partOfMarkedWordsTakenOutLeavesTheMark() {
        ProseTyping typing = begin(paragraph(), 0, "A *bold* word.");
        ProseTyping.Change change = typing.remove(4, 6);
        assertNotNull(change, typing::refusal);
        assertEquals("A bo word.", shown(typing));
        assertEquals("A *bo* word.", typing.text());
    }

    @Test
    void aRemovalAcrossTwoLinesJoinsThem() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.");
        ProseTyping.Change change = typing.remove(4, 13);
        assertNotNull(change, typing::refusal);
        assertEquals("One second.", shown(typing));
        assertEquals("One second.", typing.text());
        assertEquals(List.of(1L), typing.lines().stream().map(StoredLine::nid).toList());
        assertEquals(4, change.caret());
    }

    @Test
    void aLineWhoseWordsAllGoIsTakenOut() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "A second.", "Third.");
        ProseTyping.Change change = typing.remove(11, 20);
        assertNotNull(change, typing::refusal);
        assertEquals("One claim. Third.", shown(typing));
        assertEquals("One claim.\nThird.", typing.text());
    }

    @Test
    void aRemovalAcrossALineThatIsNotDrawnIsRefused() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.", "// a note to the author", "A second.");
        assertEquals("One claim. A second.", shown(typing));
        String before = typing.text();
        assertNull(typing.remove(4, 13), "the comment between them would go unseen");
        assertFalse(typing.refusal().isEmpty());
        assertEquals(before, typing.text());
        assertEquals("One claim. A second.", shown(typing));

        // within one of the lines, typing and removing go on as ever
        assertNotNull(typing.remove(0, 4));
        assertEquals("claim.\n// a note to the author\nA second.", typing.text());
    }

    @Test
    void aListItemsMarkerIsNotItsWords() {
        ProseTyping typing = begin(item(), 2, "* First item");
        assertEquals("• First item", shown(typing));
        assertNull(typing.remove(0, 2), "the marker stays");
        assertEquals("* First item", typing.text());

        int caret = type(typing, 0, "A");
        assertEquals("• AFirst item", shown(typing), "typed before the marker, it is typed at the first word");
        assertEquals("* AFirst item", typing.text());
        assertEquals(3, caret);

        ProseTyping.Change change = typing.remove(0, 3);
        assertNotNull(change, "a removal that takes in the marker takes the words alone");
        assertEquals("• First item", shown(typing));
        assertEquals(2, change.caret());
    }

    @Test
    void aBlockLeftWithoutWordsIsTypedInAgain() {
        ProseTyping typing = begin(item(), 2, "* First item");
        ProseTyping.Change change = typing.remove(2, 12);
        assertNotNull(change, typing::refusal);
        assertTrue(typing.empty());
        assertEquals("•", shown(typing).strip());
        assertEquals(2, Math.max(2, change.caret()));

        int caret = type(typing, change.caret(), "New");
        assertFalse(typing.empty());
        assertEquals("• New", shown(typing));
        assertEquals("* New", typing.text());
        assertEquals(5, caret);
    }

    @Test
    void aParagraphLeftWithoutWordsIsTypedInAgain() {
        ProseTyping typing = begin(paragraph(), 0, "Gone.");
        ProseTyping.Change change = typing.remove(0, 5);
        assertNotNull(change, typing::refusal);
        assertTrue(typing.empty());
        assertEquals(0, change.caret());
        assertEquals("", shown(typing).strip(), "a paragraph without words is drawn as one space, so that it has a place for the caret");

        int caret = type(typing, 0, "Back");
        assertEquals("Back", shown(typing));
        assertEquals("Back", typing.text());
        assertEquals(4, caret);
        assertFalse(typing.empty());
    }

    @Test
    void anAdmonitionsLabelIsNotItsWords() {
        ProseTyping typing = begin(note(), 7, "NOTE: Keep it short.");
        assertEquals("Note — Keep it short.", shown(typing));
        assertNull(typing.remove(0, 7));
        int caret = type(typing, 7, "Do ");
        assertEquals("Note — Do Keep it short.", shown(typing));
        assertEquals("NOTE: Do Keep it short.", typing.text());
        assertEquals(10, caret);
    }

    @Test
    void aChipIsOneCharacterOfTheTextAndItsReferenceInTheSource() {
        ProseTyping typing = begin(paragraph(), 0, "Give c:12345 daily.");
        String shown = shown(typing);
        assertEquals("Give c:12345 daily.".length() - "c:12345".length() + 1, shown.length(), "the reference is drawn as one character");

        int caret = type(typing, 7, "twice ");                   // after the chip and its space
        assertEquals("Give c:12345 twice daily.", typing.text());
        assertEquals(13, caret);

        ProseTyping.Change change = typing.remove(5, 6);          // the chip
        assertNotNull(change, typing::refusal);
        assertEquals("Give twice daily.", typing.text());
        assertEquals("Give twice daily.", shown(typing));
    }

    @Test
    void aChangeThatWouldMakeTheBlockAnotherKindIsNotWritten() {
        ProseTyping typing = begin(paragraph(), 0, "Text here.");
        String shape = DocumentSurfaceView.shapeOf(List.of("Text here."));
        ProseTyping.Change change = typing.insert(0, ".");
        if (change == null) {
            assertFalse(typing.refusal().isEmpty(), "a refusal says why");
            assertEquals("Text here.", typing.text());
        } else {
            assertEquals(".Text here.", shown(typing));
            assertEquals(shape, DocumentSurfaceView.shapeOf(typing.lines().stream().map(StoredLine::text).toList()),
                    "the source is still one paragraph, not a title");
        }

        ProseTyping list = begin(paragraph(), 0, "item one");
        int caret = type(list, 0, "*");
        ProseTyping.Change space = list.insert(caret, " ");
        if (space != null && space.spec() != null) {
            assertEquals(DocumentSurfaceView.shapeOf(List.of("item one")),
                    DocumentSurfaceView.shapeOf(list.lines().stream().map(StoredLine::text).toList()), "a star and a space typed do not make a list");
            assertEquals("* item one", shown(list));
        }
    }

    @Test
    void aBlockIsPartedWhereANewParagraphBegins() {
        ProseTyping one = begin(paragraph(), 0, "One claim. A second.");
        ProseTyping.Split split = one.split(11).orElseThrow();
        assertEquals(List.of("One claim."), split.first());
        assertEquals(List.of("A second."), split.second());

        ProseTyping two = begin(paragraph(), 0, "One claim.", "A second.", "Third.");
        split = two.split(11).orElseThrow();
        assertEquals(List.of("One claim."), split.first());
        assertEquals(List.of("A second.", "Third."), split.second());

        assertTrue(two.split(0).isEmpty(), "nothing is before the start");
        assertTrue(two.split(shown(two).length()).isEmpty(), "and nothing after the end");
        assertTrue(begin(paragraph(), 0, "A *bold word* here.").split(6).isEmpty(), "marked words are not parted");
    }

    @Test
    void whatWasTypedIsKeptOverALaterReadingOfTheBlock() {
        ProseTyping typing = begin(paragraph(), 0, "One claim.");
        type(typing, 10, " More");
        assertEquals("One claim. More", typing.text());
        String sent = typing.text();
        type(typing, 15, " yet");                                // typed after the save was sent

        // the store has what was sent; what was typed since is still owed
        assertTrue(typing.rebase(lines(sent), true));
        assertEquals("One claim. More yet", typing.text());
        assertTrue(typing.dirty());
        assertEquals("One claim. More yet", shown(typing));

        assertTrue(typing.rebase(lines("One claim. More yet"), false));
        assertFalse(typing.dirty());

        type(typing, 0, "X");
        assertTrue(typing.revert());
        assertEquals("One claim. More yet", typing.text());
        assertFalse(typing.dirty());
    }

    @Test
    void aLineAsReadIsAlignedWithTheLineAsStored() {
        assertArrayEquals(new int[] {-1, 1, 2, 3, 4, 5, 6}, ProseTyping.align("* First", "• First"));
        assertArrayEquals(new int[] {0, 1, 2, 3, -1, -1, -1, 10, 11, 12, 13}, ProseTyping.align("See {name} now", "See Bob now"),
                "an attribute's value is the reading's, not the line's");
        assertArrayEquals(new int[] {0, 1, 2}, ProseTyping.align("abc", "abc"));
        assertArrayEquals(new int[0], ProseTyping.align("abc", ""));
    }

    @Test
    void aPlaceIsFoundAgainInATextThatDiffersOnlyInSpace() {
        assertEquals(4, ProseTyping.locate("One  claim", 5, "One claim"));
        assertEquals(3, ProseTyping.locate("One claim", 3, "One claim"));
        assertEquals(0, ProseTyping.locate("  One", 0, "One"));
        assertEquals("a b", ProseTyping.squash("  a \n b "));
    }

    /** Every change is either written so that the source draws what was asked for, or not written at all: whatever is typed, wherever. */
    @Test
    void whateverIsTypedTheSourceDrawsTheTextOrIsLeftAsItWas() {
        String[][] blocks = {
                {"One claim.", "A second, and a third."},
                {"A *bold* word and an _italic one_, then `code` and a^sup^ here."},
                {"See <<other,the other section>> and https://example.org[a site] for more.", "// kept for the author", "The end."},
                {"Value footnote:[A note, with *words*.] follows; H~2~O and {undefined} stay."},
                {"Give c:12345 daily (and c:6 weekly)."},
                {"x"},
        };
        String typed = "ab *_`#^~+{}[]<>()\\'\".:;-=|!/ 1";
        Random random = new Random(20261223L);
        for (String[] block : blocks) {
            ProseTyping typing = begin(paragraph(), 0, block);
            String shape = DocumentSurfaceView.shapeOf(List.of(block));
            for (int step = 0; step < 400; step++) {
                String before = typing.text();
                String shownBefore = shown(typing);
                int length = shownBefore.length();
                boolean wasEmpty = typing.empty();
                ProseTyping.Change change;
                String what;
                if (random.nextInt(3) == 0 && length > 0) {
                    int from = random.nextInt(length);
                    int to = Math.min(length, from + 1 + random.nextInt(random.nextInt(4) == 0 ? 12 : 2));
                    what = "remove " + from + ".." + to + " of [" + shownBefore + "] in [" + before + "]";
                    change = typing.remove(from, to);
                } else {
                    int at = random.nextInt(length + 1);
                    String text = String.valueOf(typed.charAt(random.nextInt(typed.length())));
                    what = "insert [" + text + "] at " + at + " of [" + shownBefore + "] in [" + before + "]";
                    change = typing.insert(at, text);
                }
                if (change == null) {
                    assertEquals(before, typing.text(), what + ": a change refused leaves the source as it was");
                    assertEquals(shownBefore, shown(typing), what);
                    continue;
                }
                String after = shown(typing);
                assertTrue(change.caret() >= 0 && change.caret() <= after.length(), what + ": the caret stands in the text, at " + change.caret());
                if (change.spec() == null) {
                    assertEquals(before, typing.text(), what + ": nothing is said to change, and nothing has");
                    continue;
                }
                Optional<String> drawn = ProseTyping.drawn(paragraph(), typing.lines());
                assertTrue(drawn.isPresent(), what + ": the source is still drawn as one paragraph");
                if (!typing.empty()) {
                    assertEquals(shape, DocumentSurfaceView.shapeOf(typing.lines().stream().map(StoredLine::text).toList()),
                            what + ": the source is still the block it was, now [" + typing.text() + "]");
                } else {
                    assertFalse(wasEmpty && !before.equals(typing.text()), what + ": a block without words stays as it is until words are typed");
                }
            }
        }
    }
}
