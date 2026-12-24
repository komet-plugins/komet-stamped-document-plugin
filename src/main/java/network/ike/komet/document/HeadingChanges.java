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

import design.knowledge.stamp.adoc.dialect.Block;
import design.knowledge.stamp.adoc.dialect.Document;
import design.knowledge.stamp.adoc.dialect.IkeDialectParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lines a change of headings gives a document's file (IKE-Network/ike-issues#1307): a
 * paragraph, or a sentence of one, made a heading; a heading made a paragraph; a heading given
 * another level, alone or with its subsections; a heading begun after a block.
 *
 * <p>Each takes the file's lines and gives the lines the file is to have, which the store reads
 * as a pending edit ({@link WorkingTreeEdit#rewrite}). What a heading contains is AsciiDoc's to
 * say, everything after it up to the next heading of its level or a higher one, so nothing is
 * decided here about that: the lines are written, the parser reads them, and a result that is
 * not what was asked for, a heading that is not read as one, a level that skips one, is refused
 * with its reason and the file is left as it was.
 *
 * <p>Lines are counted from 0, as a list has them.
 */
final class HeadingChanges {

    /** The deepest level a heading has: six marks. */
    static final int DEEPEST = 5;

    /** The words a heading begun with <em>Insert</em> has until its own are typed. */
    static final String PLACEHOLDER = "Heading";

    private static final Pattern HEADING = Pattern.compile("^(={1,6})\\s+(\\S.*)$");
    private static final Pattern ATTRIBUTES = Pattern.compile("^\\[.*\\]\\s*$");
    private static final Pattern BLOCK_TITLE = Pattern.compile("^\\.[^\\s.].*$");
    private static final Pattern CLOSING = Pattern.compile("^[.,;:!?]+$");

    private HeadingChanges() {
    }

    /**
     * The lines a change gives, or why it is not made.
     *
     * @param lines   the file's lines after the change; {@code null} when it is refused
     * @param line    the line the change is about in them, the heading made or the paragraph left; -1 when refused
     * @param refusal why the change is not made, as a sentence for the person; empty when it is
     */
    record Change(List<String> lines, int line, String refusal) {

        static Change refused(String why) {
            return new Change(null, -1, why);
        }

        boolean refused() {
            return lines == null;
        }
    }

    /** @return the level of a line that is written as a heading, 0 for a document's title; empty for any other line */
    static OptionalInt levelOf(String line) {
        Matcher heading = HEADING.matcher(line);
        return heading.matches() ? OptionalInt.of(heading.group(1).length() - 1) : OptionalInt.empty();
    }

    /** @return what a heading of a level is called in a menu: Section, Subsection, then the level's number */
    static String label(int level) {
        return switch (level) {
            case 0 -> "Paragraph";
            case 1 -> "Section";
            case 2 -> "Subsection";
            default -> "Level " + level + " heading";
        };
    }

    /** @return a heading of a level as a sentence names it: a section, a subsection, a level 3 heading */
    static String named(int level) {
        return level == 0 ? "the document's title" : "a " + label(level).toLowerCase(java.util.Locale.ROOT);
    }

    private static String heading(int level, String words) {
        return "=".repeat(level + 1) + " " + words;
    }

    // ── a paragraph made a heading ──────────────────────────────────────────

    /**
     * A whole paragraph made a heading: its lines become one, its words after the level's marks.
     *
     * @param file  the file's lines
     * @param from  the paragraph's first line
     * @param to    the line after its last
     * @param level the heading's level, 1 for a section
     * @return the lines, with the heading's line
     */
    static Change toHeading(List<String> file, int from, int to, int level) {
        return toHeading(file, from, to, -1, 0, -1, 0, level);
    }

    /**
     * Words of a paragraph made a heading: the words before them stay a paragraph before the
     * heading, and the words after them a paragraph after it. A full stop left alone after the
     * words goes with them.
     *
     * @param file     the file's lines
     * @param from     the paragraph's first line
     * @param to       the line after its last
     * @param first    the line the words begin in; -1 for the whole paragraph
     * @param fromChar where they begin in it
     * @param last     the line they end in
     * @param toChar   where they end in it
     * @param level    the heading's level, 1 for a section
     * @return the lines, with the heading's line
     */
    static Change toHeading(List<String> file, int from, int to, int first, int fromChar, int last, int toChar, int level) {
        if (level < 1 || level > DEEPEST) {
            return Change.refused("A heading has a level from 1, a section, to " + DEEPEST + ".");
        }
        if (from < 0 || to > file.size() || from >= to) {
            return Change.refused("The paragraph's lines were not found in its file.");
        }
        int text = from;
        while (text < to && ATTRIBUTES.matcher(file.get(text)).matches()) {
            text++;                                                 // an anchor or a role stays above what it was written for
        }
        if (text < to && BLOCK_TITLE.matcher(file.get(text)).matches()) {
            return Change.refused("This paragraph has a title of its own, the line that begins with a full stop, and a heading has none:"
                    + " take the title out first, in Edit block.");
        }
        // the place is read in the file as it is: the parser is never given a heading inside a block, which it does not finish reading
        Place place = text < to ? Place.of(file, text) : null;
        if (place == null || place.block() == null || place.block().kind() != Block.Kind.PARAGRAPH) {
            return Change.refused(INSIDE);
        }
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        StringBuilder words = new StringBuilder();
        if (first < 0) {
            for (int i = text; i < to; i++) {
                add(words, file.get(i));
            }
        } else {
            if (first < text || last >= to || last < first || fromChar < 0 || fromChar > file.get(first).length()
                    || toChar < 0 || toChar > file.get(last).length() || first == last && toChar < fromChar) {
                return Change.refused("The words selected were not found in the paragraph's source.");
            }
            before.addAll(file.subList(text, first));
            String head = file.get(first).substring(0, fromChar).stripTrailing();
            if (!head.isBlank()) {
                before.add(head);
            }
            if (first == last) {
                add(words, file.get(first).substring(fromChar, toChar));
            } else {
                add(words, file.get(first).substring(fromChar));
                for (int i = first + 1; i < last; i++) {
                    add(words, file.get(i));
                }
                add(words, file.get(last).substring(0, toChar));
            }
            String tail = file.get(last).substring(toChar).strip();
            if (CLOSING.matcher(tail).matches()) {
                words.append(tail);                                 // the sentence's full stop is not left as a paragraph of its own
            } else if (!tail.isEmpty()) {
                after.add(tail);
            }
            after.addAll(file.subList(last + 1, to));
        }
        if (words.isEmpty()) {
            return Change.refused("There are no words here to make a heading of.");
        }
        List<String> out = new ArrayList<>(file.subList(0, from));
        if (before.isEmpty()) {
            parted(out);
            out.addAll(file.subList(from, text));
        } else {
            out.addAll(file.subList(from, text));
            out.addAll(before);
            out.add("");
        }
        int line = out.size();
        out.add(heading(level, words.toString()));
        if (!after.isEmpty()) {
            out.add("");
            out.addAll(after);
        } else if (to < file.size() && !file.get(to).isBlank()) {
            out.add("");
        }
        out.addAll(file.subList(to, file.size()));
        return checked(file, out, line, level, false);
    }

    private static void add(StringBuilder words, String part) {
        String stripped = part.strip();
        if (stripped.endsWith(" +")) {
            stripped = stripped.substring(0, stripped.length() - 2).stripTrailing();    // a line break written in the paragraph
        }
        if (!stripped.isEmpty()) {
            words.append(words.isEmpty() ? "" : " ").append(stripped);
        }
    }

    /** Ends lines with a blank one, so that what follows begins a block. */
    private static void parted(List<String> lines) {
        if (!lines.isEmpty() && !lines.getLast().isBlank()) {
            lines.add("");
        }
    }

    // ── a heading made a paragraph, or given another level ──────────────────

    /**
     * A heading made a paragraph: its words stay, its marks go. What it contained then belongs
     * to the section its words are in.
     *
     * @param file the file's lines
     * @param line the heading's line
     * @return the lines, with the paragraph's line
     */
    static Change toParagraph(List<String> file, int line) {
        Matcher heading = headingAt(file, line);
        if (heading == null) {
            return Change.refused(notAHeading(file, line));
        }
        List<String> out = new ArrayList<>(file);
        out.set(line, heading.group(2));
        if (line + 1 < out.size() && !out.get(line + 1).isBlank()) {
            out.add(line + 1, "");                                  // its words stay a block of their own
        }
        return checked(file, out, line, 0, false);
    }

    /**
     * A heading given another level, alone: the headings after it keep theirs.
     *
     * @param file  the file's lines
     * @param line  the heading's line
     * @param level the level it is to have
     * @return the lines, with the heading's line
     */
    static Change level(List<String> file, int line, int level) {
        Matcher heading = headingAt(file, line);
        if (heading == null) {
            return Change.refused(notAHeading(file, line));
        }
        if (level < 1 || level > DEEPEST) {
            return Change.refused("A heading has a level from 1, a section, to " + DEEPEST + ".");
        }
        List<String> out = new ArrayList<>(file);
        out.set(line, heading(level, heading.group(2)));
        return checked(file, out, line, level, true);
    }

    /**
     * A heading raised or lowered together with the headings of its subsections, so that the
     * section stays what it was, a level higher or deeper.
     *
     * @param file the file's lines
     * @param line the heading's line
     * @param by   how many levels deeper; negative for higher
     * @return the lines, with the heading's line
     */
    static Change shift(List<String> file, int line, int by) {
        Block section = sections(IkeDialectParser.parse(file).root()).stream().filter(s -> s.headingLine() == line + 1).findFirst().orElse(null);
        if (section == null) {
            return Change.refused(notAHeading(file, line));
        }
        List<String> out = new ArrayList<>(file);
        for (Block each : sections(section)) {
            Matcher heading = HEADING.matcher(file.get(each.headingLine() - 1));
            if (!heading.matches()) {
                return Change.refused("The heading “" + each.title() + "” is not written with the marks of its level, so it is changed in Edit block.");
            }
            int level = heading.group(1).length() - 1 + by;
            if (level < 1) {
                return Change.refused("A section is the highest heading under the document's title, so “" + each.title() + "” is not raised.");
            }
            if (level > DEEPEST) {
                return Change.refused("“" + each.title() + "” would be deeper than level " + DEEPEST + ", the deepest a heading goes.");
            }
            out.set(each.headingLine() - 1, heading(level, heading.group(2)));
        }
        return checked(file, out, line, section.level() + by, false);
    }

    // ── a heading begun ─────────────────────────────────────────────────────

    /**
     * A heading begun after a block: after the whole of the list, table or other block the line
     * given is in, at the level of the section that block is in, so that the new section stands
     * beside it. Its words are {@link #PLACEHOLDER} until the person's are typed.
     *
     * @param file  the file's lines
     * @param after a line of the block the heading comes after
     * @return the lines, with the heading's line
     */
    static Change begin(List<String> file, int after) {
        if (after < 0 || after >= file.size()) {
            return Change.refused("The block the heading comes after was not found in its file.");
        }
        Place place = Place.of(file, after);
        int level = place.level();
        int end = Math.max(after + 1, place.end());
        List<String> out = new ArrayList<>(file.subList(0, end));
        parted(out);
        int line = out.size();
        out.add(heading(level, PLACEHOLDER));
        if (end < file.size() && !file.get(end).isBlank()) {
            out.add("");
        }
        out.addAll(file.subList(end, file.size()));
        return checked(file, out, line, level, false);
    }

    // ── what the parser reads ───────────────────────────────────────────────

    private static final String INSIDE = "A heading cannot stand here: the place is inside a block, such as a list, a table or an example,"
            + " and a heading stands between blocks.";

    /**
     * Where a line stands among a file's sections.
     *
     * @param block the block the line is in that stands straight under a section or the document, the whole list or
     *              table; {@code null} for a heading's own line or a line between blocks
     * @param level the level of the section the line is in, 1 when it is in none
     * @param end   the line after that block's last, counted from 0; 0 when the line is in none
     */
    private record Place(Block block, int level, int end) {

        static Place of(List<String> file, int line) {
            Document parsed = IkeDialectParser.parse(file);
            Map<Block, int[]> spans = new HashMap<>();
            VertexMaterializer.spanOf(parsed.root(), spans);
            int level = 1;
            Block within = parsed.root();
            while (true) {
                Block covering = null;
                for (Block child : within.children()) {
                    int[] span = spans.get(child);
                    if (span != null && span[1] > 0 && line + 1 >= span[0] && line + 1 <= span[1]) {     // the parser counts lines from 1
                        covering = child;
                        break;
                    }
                }
                if (covering == null) {
                    return new Place(null, level, 0);
                }
                if (covering.kind() != Block.Kind.SECTION) {
                    return new Place(covering, level, spans.get(covering)[1]);
                }
                level = Math.max(1, covering.level());
                within = covering;
            }
        }
    }

    /** A heading's line as the parser reads the file, its marks and its words; {@code null} for the title or any other line. */
    private static Matcher headingAt(List<String> file, int line) {
        if (line < 0 || line >= file.size()) {
            return null;
        }
        Matcher heading = HEADING.matcher(file.get(line));
        boolean read = heading.matches() && heading.group(1).length() > 1
                && sections(IkeDialectParser.parse(file).root()).stream().anyMatch(s -> s.headingLine() == line + 1);
        return read ? heading : null;
    }

    private static String notAHeading(List<String> file, int line) {
        return line >= 0 && line < file.size() && levelOf(file.get(line)).orElse(-1) == 0
                ? "The document's title stays its title." : "That line is not a heading.";
    }

    /** A heading that stands more than one level below the heading it is under. */
    private record Skip(String title, int level, String under, int underLevel) { }

    /**
     * Reads the lines a change gives and refuses what was not asked for: the line that was to be
     * a heading of a level is one, the line that was to be a paragraph is none, and no heading
     * skips a level that did not before.
     */
    private static Change checked(List<String> file, List<String> out, int line, int level, boolean alone) {
        Document parsed = IkeDialectParser.parse(out);
        List<Block> sections = sections(parsed.root());
        boolean heading = sections.stream().anyMatch(s -> s.headingLine() == line + 1 && (level == 0 || s.level() == level));
        if (level > 0 && !heading) {
            return Change.refused(INSIDE);
        }
        if (level == 0 && heading) {
            return Change.refused("Those words would still be read as a heading.");
        }
        List<Skip> were = skips(IkeDialectParser.parse(file).root(), "", 0, new ArrayList<>());
        List<Skip> are = skips(parsed.root(), "", 0, new ArrayList<>());
        if (are.size() > were.size()) {
            Skip skip = are.stream().filter(s -> !were.contains(s)).findFirst().orElse(are.getFirst());
            String where = skip.underLevel() == 0 ? "straight under the document's title, with no section above it"
                    : "under “" + skip.under() + "”, which is " + named(skip.underLevel());
            return Change.refused("“" + skip.title() + "” would be " + named(skip.level()) + " " + where
                    + ": a heading stands one level below the heading it is under."
                    + (alone ? " Raise level and Lower level move a heading together with its subsections." : ""));
        }
        return new Change(List.copyOf(out), line, "");
    }

    /** A block's section headings and those beneath it, in reading order, itself first when it is one. */
    private static List<Block> sections(Block block) {
        List<Block> found = new ArrayList<>();
        collect(block, found);
        return found;
    }

    private static void collect(Block block, List<Block> into) {
        if (block.kind() == Block.Kind.SECTION && block.headingLine() > 0) {
            into.add(block);
        }
        if (block.kind() == Block.Kind.SECTION || block.kind() == Block.Kind.DOCUMENT) {
            block.children().forEach(child -> collect(child, into));
        }
    }

    private static List<Skip> skips(Block block, String under, int underLevel, List<Skip> into) {
        for (Block child : block.children()) {
            if (child.kind() != Block.Kind.SECTION) {
                continue;
            }
            if (child.level() > underLevel + 1) {
                into.add(new Skip(child.title(), child.level(), under, underLevel));
            }
            skips(child, child.title(), child.level(), into);
        }
        return into;
    }
}
