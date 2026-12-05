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

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The bookmarks of an IKE document (KEC, 2026-12-04: "so we can easily mark and locate parts of
 * the document"; "Yes, as recommended"). A bookmark is a name on a line of the document, or on a
 * run of lines. It is the reader's own unless it is shared:
 *
 * <ul>
 *   <li>A <b>local</b> bookmark is kept in the card's preferences, under the document's public
 *       id, by the public ids of the lines it marks; never by a nid, which belongs to one
 *       knowledge base. Only its reader sees it.</li>
 *   <li>A <b>shared</b> bookmark is an AsciiDoc anchor written into the line,
 *       {@code [[id,name]]}: it travels with the document to every reader, a cross-reference can
 *       point at it, and it prints nothing. An anchor on a line of its own is a block's id for
 *       cross-references, as documents have long written them, and is not a bookmark.</li>
 * </ul>
 *
 * <p>A line's identity is the commit that introduced it, its file and its place there, so a line
 * edited since is another line. A bookmark also keeps a digest of its first line's text, which
 * finds a line moved unchanged; a bookmark whose line is found neither way is <em>gone</em>, and
 * stays listed with the section it was in until its reader removes or moves it.
 *
 * <p>Pure: what the card shows is worked out here from lines' ids and texts, so it is tested
 * without a store.
 */
final class DocumentBookmarks {

    private DocumentBookmarks() {
    }

    /** The longest name a bookmark is given by default, in characters. */
    static final int DEFAULT_NAME_LENGTH = 60;

    /**
     * A local bookmark, as the card keeps it.
     *
     * @param first   the public id of the first line it marks
     * @param last    the public id of the last line it marks; the first's for one line
     * @param name    what its reader calls it
     * @param section the section it was made in, said of it when its line is gone
     * @param digest  a digest of the first line's text when it was made ({@link #digest})
     */
    record Bookmark(UUID first, UUID last, String name, String section, String digest) {

        Bookmark {
            name = oneLine(name);
            section = oneLine(section);
            digest = digest == null ? "" : digest;
        }

        /** @return the bookmark renamed */
        Bookmark named(String wanted) {
            return new Bookmark(first, last, wanted, section, digest);
        }

        /** @return the key the card keeps it under: its first line's public id */
        String key() {
            return first.toString();
        }

        /**
         * @return the value the card keeps under {@link #key}: the last line, the name, the section and the digest, each
         *         URL-encoded and separated by a space, so the preferences' XML never meets a character it cannot hold
         */
        String encode() {
            return String.join(" ", encoded(last.toString()), encoded(name), encoded(section), encoded(digest));
        }

        /**
         * Reads a bookmark the card kept.
         *
         * @param key   the key it was kept under
         * @param value the value
         * @return the bookmark, or nothing for a key or value that is not one
         */
        static Optional<Bookmark> decode(String key, String value) {
            try {
                String[] parts = value == null ? new String[0] : value.split(" ", -1);
                if (parts.length < 4) {
                    return Optional.empty();
                }
                return Optional.of(new Bookmark(UUID.fromString(key), UUID.fromString(decoded(parts[0])), decoded(parts[1]),
                        decoded(parts[2]), decoded(parts[3])));
            } catch (IllegalArgumentException notOne) {
                return Optional.empty();
            }
        }
    }

    /**
     * A bookmark as the shown document has it.
     *
     * @param name    what it is called
     * @param first   the ordinal of its first line, or -1 when it is gone
     * @param last    the ordinal of its last line, or -1 when it is gone
     * @param section the section it was made in, for a local bookmark; empty for a shared one
     * @param local   the local bookmark, or {@code null} for a shared one
     * @param id      a shared bookmark's anchor id; empty for a local one
     */
    record Placed(String name, int first, int last, String section, Bookmark local, String id) {

        /** @return whether its line is no longer in the document */
        boolean gone() {
            return first < 0;
        }

        /** @return whether it is written into the document, for every reader */
        boolean shared() {
            return local == null;
        }
    }

    /** A line of the shown document: its public id and its text, in reading order, so its place is its ordinal. */
    record Line(UUID id, String text) { }

    /**
     * Where each bookmark is in the shown document, local and shared together, in reading order;
     * the gone ones after the rest, in the order they were made.
     *
     * @param local the reader's bookmarks
     * @param lines the shown document's lines in reading order
     * @return the bookmarks as the document has them
     */
    static List<Placed> place(Collection<Bookmark> local, List<Line> lines) {
        Map<UUID, Integer> byId = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).id() != null) {
                byId.putIfAbsent(lines.get(i).id(), i);
            }
        }
        return place(local, id -> byId.getOrDefault(id, -1), lines.stream().map(Line::text).toList());
    }

    /**
     * Where each bookmark is in the shown document, local and shared together, in reading order;
     * the gone ones after the rest, in the order they were made. A local bookmark's lines are
     * looked up by their ids alone, so a long document costs no more than its bookmarks do; its
     * text is read only for a bookmark whose line is not found by its id.
     *
     * @param local     the reader's bookmarks
     * @param ordinalOf the ordinal at which the shown document first reads a line, by its public id; -1 for a line it does not read
     * @param texts     the shown document's lines' texts in reading order
     * @return the bookmarks as the document has them
     */
    static List<Placed> place(Collection<Bookmark> local, java.util.function.ToIntFunction<UUID> ordinalOf, List<String> texts) {
        Map<String, Integer> byDigest = new HashMap<>();
        List<Placed> here = new ArrayList<>();
        List<Placed> gone = new ArrayList<>();
        for (Bookmark bookmark : local) {
            int first = ordinalOf.applyAsInt(bookmark.first());
            if (first < 0 && !bookmark.digest().isEmpty()) {
                if (byDigest.isEmpty()) {
                    for (int i = 0; i < texts.size(); i++) {
                        byDigest.putIfAbsent(digest(texts.get(i)), i);
                    }
                }
                first = byDigest.getOrDefault(bookmark.digest(), -1);
            }
            if (first < 0) {
                gone.add(new Placed(bookmark.name(), -1, -1, bookmark.section(), bookmark, ""));
                continue;
            }
            int last = ordinalOf.applyAsInt(bookmark.last());
            int to = last < first ? first : last;
            here.add(new Placed(bookmark.name(), first, to, bookmark.section(), bookmark, ""));
        }
        for (int i = 0; i < texts.size(); i++) {
            for (Shared shared : shared(texts.get(i))) {
                here.add(new Placed(shared.name(), i, i, "", null, shared.id()));
            }
        }
        here.sort(java.util.Comparator.comparingInt(Placed::first));
        here.addAll(gone);
        return List.copyOf(here);
    }

    // ── shared bookmarks: anchors written in a line ─────────────────────────

    /** An anchor in a line's text, not a bibliography entry's {@code [[[id]]]}: {@code [[id]]} or {@code [[id,name]]}. */
    private static final Pattern INLINE_ANCHOR = Pattern.compile("(?<!\\[)\\[\\[([A-Za-z_][\\w:.-]*)(?:,\\s*([^\\]]*))?\\]\\](?!\\])");
    /** A line that is an anchor and nothing else: a block's id for cross-references. */
    private static final Pattern ANCHOR_LINE = Pattern.compile("^\\s*\\[\\[[^\\]]*\\]\\]\\s*$");
    /** What opens a line before its words: a heading's, a list item's, a table cell's marker. */
    private static final Pattern LEAD = Pattern.compile("^(\\s*(?:=+|\\*+|-|\\.+|\\d+\\.|\\|)\\s+|\\s*\\|)");

    /** An anchor written in a line: its id, and the name it reads as (its id when it has none). */
    record Shared(String id, String name) { }

    /**
     * The shared bookmarks a line holds: the anchors written among its words.
     *
     * @param text the line's text
     * @return the anchors, in the order written; none for a line that is an anchor alone
     */
    static List<Shared> shared(String text) {
        if (text == null || text.indexOf("[[") < 0 || ANCHOR_LINE.matcher(text).matches()) {
            return List.of();
        }
        List<Shared> found = new ArrayList<>();
        Matcher m = INLINE_ANCHOR.matcher(text);
        while (m.find()) {
            String name = m.group(2) == null || m.group(2).isBlank() ? m.group(1) : m.group(2).strip();
            found.add(new Shared(m.group(1), name));
        }
        return found;
    }

    /**
     * A line with a shared bookmark written into it: {@code [[id,name]]} before its words, after a
     * heading's, a list item's or a table cell's marker, where AsciiDoc reads an anchor and prints
     * nothing.
     *
     * @param text the line's text
     * @param id   the anchor's id ({@link #idFor})
     * @param name what it is called
     * @return the line with the anchor
     */
    static String anchored(String text, String id, String name) {
        String anchor = "[[" + id + "," + cleanName(name) + "]]";
        Matcher lead = LEAD.matcher(text);
        if (lead.find()) {
            return text.substring(0, lead.end()) + anchor + text.substring(lead.end());
        }
        int words = 0;
        while (words < text.length() && Character.isWhitespace(text.charAt(words))) {
            words++;
        }
        return text.substring(0, words) + anchor + text.substring(words);
    }

    /**
     * A line with a shared bookmark renamed where it stands.
     *
     * @param text the line's text
     * @param id   the anchor's id, which stays
     * @param name the new name
     * @return the line with the anchor renamed
     */
    static String renamed(String text, String id, String name) {
        Matcher m = INLINE_ANCHOR.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1).equals(id) ? "[[" + id + "," + cleanName(name) + "]]" : m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** A name as an anchor can hold it: one line, no closing bracket. */
    private static String cleanName(String name) {
        return name.replace("]", "").replace("\n", " ").strip();
    }

    /**
     * A line with a shared bookmark taken out of it.
     *
     * @param text the line's text
     * @param id   the anchor's id
     * @return the line without that anchor
     */
    static String unanchored(String text, String id) {
        Matcher m = INLINE_ANCHOR.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, m.group(1).equals(id) ? "" : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * An anchor id made from a bookmark's name, unlike every id the document has already: its
     * words in lower case joined by hyphens, as AsciiDoc makes a section's id.
     *
     * @param name  the bookmark's name
     * @param taken the ids the document already uses
     * @return the id
     */
    static String idFor(String name, Set<String> taken) {
        String base = name == null ? "" : java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (base.isEmpty()) {
            base = "bookmark";
        } else if (!Character.isLetter(base.charAt(0))) {
            base = "bookmark-" + base;
        }
        if (base.length() > 48) {
            base = base.substring(0, 48).replaceAll("-+$", "");
        }
        String id = base;
        for (int n = 2; taken.contains(id); n++) {
            id = base + "-" + n;
        }
        return id;
    }

    /** The ids the lines' anchors and block attributes already use, which a new anchor must not repeat. */
    static Set<String> ids(List<String> texts) {
        Set<String> ids = new java.util.HashSet<>();
        Pattern any = Pattern.compile("\\[\\[\\[?([\\w:.-]+)|^\\[[^\\]]*#([\\w:-]+)|(?:^\\[|,)\\s*id\\s*=\\s*\"?([\\w:.-]+)");
        for (String text : texts) {
            Matcher m = any.matcher(text == null ? "" : text.strip());
            while (m.find()) {
                for (int g = 1; g <= 3; g++) {
                    if (m.group(g) != null) {
                        ids.add(m.group(g));
                    }
                }
            }
        }
        return ids;
    }

    // ── names and digests ───────────────────────────────────────────────────

    /**
     * The name a new bookmark is offered: its section's heading and the first words of its line,
     * {@code Methods — The study enrolled…}, as long as {@link #DEFAULT_NAME_LENGTH} at most.
     *
     * @param section the heading of the section the line is in; may be blank
     * @param words   the line as it reads
     * @return the name
     */
    static String defaultName(String section, String words) {
        String text = oneLine(words).replaceAll("\\s+", " ").strip();
        String head = oneLine(section).strip();
        String name = head.isEmpty() || head.equals(text) ? text : text.isEmpty() ? head : head + " — " + text;
        if (name.length() > DEFAULT_NAME_LENGTH) {
            int cut = name.lastIndexOf(' ', DEFAULT_NAME_LENGTH);
            name = name.substring(0, cut > DEFAULT_NAME_LENGTH / 2 ? cut : DEFAULT_NAME_LENGTH).strip() + "…";
        }
        return name.isEmpty() ? "Bookmark" : name;
    }

    /**
     * A digest of a line's text, its words alone: the same line moved unchanged has the same one.
     *
     * @param text the line's text
     * @return sixteen hexadecimal digits
     */
    static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((text == null ? "" : text.strip()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException never) {
            throw new IllegalStateException(never);
        }
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace('\n', ' ').replace('\r', ' ');
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static String decoded(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }
}
