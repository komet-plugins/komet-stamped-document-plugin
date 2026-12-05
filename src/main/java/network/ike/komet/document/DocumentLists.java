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

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lists of an IKE document's side panel (KEC, 2026-12-04: "bring up any of the table of
 * contents on demand (list of tables, list of figures, index, ...)"; "Yes, one side panel"):
 * its contents, its figures, its tables, its index and its bookmarks, each a tree of entries that
 * go to a place in the document. What a document prints still follows its header
 * ({@code :toc:}, {@code :list-of-figures:}, {@code :list-of-tables:}); the panel offers every
 * list whether the document prints it or not.
 *
 * <p>Pure: the view hands in what it has read (headings, captions, index terms, bookmarks, each
 * with the ordinal of the line it goes to), and the lists are made, filtered and followed here.
 */
final class DocumentLists {

    private DocumentLists() {
    }

    /** The lists the panel offers, in the order its chooser names them. */
    enum Kind {
        CONTENTS("Contents"),
        FIGURES("Figures"),
        TABLES("Tables"),
        INDEX("Index"),
        BOOKMARKS("Bookmarks");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        /** @return the list's name, as the chooser shows it */
        String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * One entry of a list.
     *
     * @param text     what it reads
     * @param note     what stands beside it, quieter: an index place's section, a bookmark's when it is gone
     * @param first    the ordinal of the first line it goes to; -1 for an entry that goes nowhere
     * @param last     the ordinal of the last line it goes to
     * @param children the entries beneath it
     * @param bookmark the bookmark it is, in the Bookmarks list; {@code null} otherwise
     */
    record Entry(String text, String note, int first, int last, List<Entry> children, DocumentBookmarks.Placed bookmark) {

        Entry {
            children = List.copyOf(children);
        }

        /** An entry with nothing beneath it. */
        Entry(String text, String note, int first) {
            this(text, note, first, first, List.of(), null);
        }

        /** @return whether it goes to a place */
        boolean goes() {
            return first >= 0;
        }

        Entry withChildren(List<Entry> wanted) {
            return new Entry(text, note, first, last, wanted, bookmark);
        }
    }

    // ── Contents ────────────────────────────────────────────────────────────

    /**
     * A heading as the document reads it.
     *
     * @param level   how deep it stands: 0 for the document's title or an included document's at the top, 1 for a section
     * @param text    the heading as read, its number before its words when the document numbers its sections
     * @param ordinal the ordinal of its line
     */
    record Heading(int level, String text, int ordinal) { }

    /**
     * The document's headings as a tree: each beneath the nearest heading before it that stands
     * higher.
     *
     * @param headings the headings in reading order
     * @return the tree's top entries
     */
    static List<Entry> contents(List<Heading> headings) {
        record Open(int level, String text, int ordinal, List<Entry> children) { }
        List<Entry> top = new ArrayList<>();
        java.util.Deque<Open> open = new java.util.ArrayDeque<>();
        java.util.function.Consumer<Open> close = done -> {
            Entry entry = new Entry(done.text(), "", done.ordinal(), done.ordinal(), done.children(), null);
            if (open.isEmpty()) {
                top.add(entry);
            } else {
                open.peek().children().add(entry);
            }
        };
        for (Heading heading : headings) {
            while (!open.isEmpty() && open.peek().level() >= heading.level()) {
                close.accept(open.pop());
            }
            open.push(new Open(heading.level(), heading.text(), heading.ordinal(), new ArrayList<>()));
        }
        while (!open.isEmpty()) {
            close.accept(open.pop());
        }
        return List.copyOf(top);
    }

    // ── Figures and Tables ──────────────────────────────────────────────────

    /**
     * A figure's or a table's caption as the document reads it.
     *
     * @param text    the caption, {@code Figure 3. The control structure}
     * @param ordinal the ordinal of the block's first line
     */
    record Captioned(String text, int ordinal) { }

    /** @return the captions as a list, in reading order */
    static List<Entry> captions(List<Captioned> captions) {
        return captions.stream().map(c -> new Entry(c.text(), "", c.ordinal())).toList();
    }

    // ── Index ───────────────────────────────────────────────────────────────

    /** {@code indexterm:[a, b, c]} and {@code (((a, b, c)))}: terms that print nothing where they stand. */
    private static final Pattern CONCEALED = Pattern.compile("indexterm:\\[([^\\]]*)\\]|\\(\\(\\(([^)]*)\\)\\)\\)");
    /** {@code indexterm2:[term]} and {@code ((term))}: a term that is also the text. */
    private static final Pattern VISIBLE = Pattern.compile("indexterm2:\\[([^\\]]*)\\]|\\(\\(([^()]*)\\)\\)");
    /** One term of a list: a quoted one may hold a comma. */
    private static final Pattern TERM = Pattern.compile("\\s*(?:\"([^\"]*)\"|([^,]*))\\s*(?:,|$)");

    /**
     * Where an index term stands.
     *
     * @param terms   the term, then its secondary and tertiary terms, each at most once
     * @param ordinal the ordinal of the line it is written in
     * @param section the heading of the section that line is in
     */
    record Term(List<String> terms, int ordinal, String section) { }

    /**
     * The index terms written in a line, each a term and its subterms.
     *
     * @param text the line's text
     * @return the terms, in the order written; a term's own words never empty
     */
    static List<List<String>> terms(String text) {
        if (text == null || text.indexOf("indexterm") < 0 && text.indexOf("((") < 0) {
            return List.of();
        }
        List<List<String>> found = new ArrayList<>();
        Matcher concealed = CONCEALED.matcher(text);
        StringBuilder rest = new StringBuilder();
        while (concealed.find()) {
            List<String> terms = split(concealed.group(1) != null ? concealed.group(1) : concealed.group(2));
            if (!terms.isEmpty()) {
                found.add(terms);
            }
            concealed.appendReplacement(rest, " ");
        }
        concealed.appendTail(rest);
        Matcher visible = VISIBLE.matcher(rest);
        while (visible.find()) {
            String term = (visible.group(1) != null ? visible.group(1) : visible.group(2)).strip();
            if (!term.isEmpty()) {
                found.add(List.of(term));
            }
        }
        return found;
    }

    private static List<String> split(String written) {
        List<String> terms = new ArrayList<>();
        Matcher m = TERM.matcher(written);
        int at = 0;
        while (at < written.length() && m.find(at) && terms.size() < 3) {
            String term = (m.group(1) != null ? m.group(1) : m.group(2)).strip();
            if (term.isEmpty()) {
                break;
            }
            terms.add(term);
            if (m.end() == at) {
                break;
            }
            at = m.end();
        }
        return terms;
    }

    /**
     * The index: every term in alphabetical order, its subterms beneath it, and beneath each the
     * sections it is written in, once each, going to the first place there.
     *
     * @param terms the terms where they stand, in reading order
     * @return the index's top entries
     */
    static List<Entry> index(List<Term> terms) {
        Collator order = Collator.getInstance(Locale.getDefault());
        order.setStrength(Collator.SECONDARY);
        Node root = new Node(order);
        for (Term term : terms) {
            Node node = root;
            for (String word : term.terms()) {
                node = node.child(word);
            }
            node.places.putIfAbsent(term.section(), term.ordinal());
        }
        return root.entries();
    }

    /** A term of the index while it is gathered. */
    private static final class Node {
        final Collator order;
        final Map<String, Node> children;
        /** By section, in reading order: the first place the term stands in it. */
        final Map<String, Integer> places = new LinkedHashMap<>();
        String word = "";

        Node(Collator order) {
            this.order = order;
            this.children = new TreeMap<>(order);
        }

        Node child(String word) {
            Node child = children.computeIfAbsent(word, w -> new Node(order));
            if (child.word.isEmpty()) {
                child.word = word;
            }
            return child;
        }

        /**
         * The terms beneath this one as entries. A term written in one section goes there itself,
         * the section beside it; a term written in several has each section beneath it, then its
         * subterms; a term written only with subterms goes where the first of them does.
         */
        List<Entry> entries() {
            List<Entry> out = new ArrayList<>();
            for (Node child : children.values()) {
                List<Entry> subterms = child.entries();
                List<Entry> under = new ArrayList<>();
                String note;
                int first;
                if (child.places.size() == 1) {
                    Map.Entry<String, Integer> only = child.places.entrySet().iterator().next();
                    note = sectionName(only.getKey());
                    first = only.getValue();
                } else if (child.places.isEmpty()) {
                    note = "";
                    first = subterms.stream().filter(Entry::goes).map(Entry::first).findFirst().orElse(-1);
                } else {
                    note = child.places.size() + " sections";
                    first = child.places.values().iterator().next();
                    child.places.forEach((section, ordinal) -> under.add(new Entry(sectionName(section), "", ordinal)));
                }
                under.addAll(subterms);
                out.add(new Entry(child.word, note, first, first, under, null));
            }
            return out;
        }

        private static String sectionName(String section) {
            return section.isBlank() ? "Before the first section" : section;
        }
    }

    // ── Bookmarks ───────────────────────────────────────────────────────────

    /** @return the bookmarks as a list: in reading order, the gone ones last, saying the section they were in */
    static List<Entry> bookmarks(List<DocumentBookmarks.Placed> bookmarks) {
        return bookmarks.stream().map(b -> new Entry(b.name(),
                b.gone() ? "gone" + (b.section().isBlank() ? "" : ", was in " + b.section()) : b.shared() ? "shared" : "",
                b.first(), b.last(), List.of(), b)).toList();
    }

    // ── following the reader, and the filter ───────────────────────────────

    /**
     * The entry for what is being read: the last that goes to a line at or before it, in reading
     * order. The index has none, since a term stands in many places.
     *
     * @param kind    the list
     * @param entries its top entries
     * @param ordinal the ordinal of the line being read
     * @return the entry
     */
    static Optional<Entry> reading(Kind kind, List<Entry> entries, int ordinal) {
        if (kind == Kind.INDEX || ordinal < 0) {
            return Optional.empty();
        }
        Entry[] best = new Entry[1];
        walk(entries, entry -> {
            if (entry.goes() && entry.first() <= ordinal && (best[0] == null || entry.first() >= best[0].first())) {
                best[0] = entry;
            }
        });
        return Optional.ofNullable(best[0]);
    }

    /**
     * The entries whose words hold a text, with the entries above them that lead there; an entry
     * that holds it keeps everything beneath it.
     *
     * @param entries the top entries
     * @param text    the text; blank keeps every entry
     * @return the entries kept
     */
    static List<Entry> filter(List<Entry> entries, String text) {
        if (text == null || text.isBlank()) {
            return entries;
        }
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        List<Entry> kept = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.text().toLowerCase(Locale.ROOT).contains(wanted)) {
                kept.add(entry);
            } else {
                List<Entry> under = filter(entry.children(), text);
                if (!under.isEmpty()) {
                    kept.add(entry.withChildren(under));
                }
            }
        }
        return kept;
    }

    /** Visits every entry, each before those beneath it. */
    static void walk(List<Entry> entries, java.util.function.Consumer<Entry> visit) {
        for (Entry entry : entries) {
            visit.accept(entry);
            walk(entry.children(), visit);
        }
    }
}
