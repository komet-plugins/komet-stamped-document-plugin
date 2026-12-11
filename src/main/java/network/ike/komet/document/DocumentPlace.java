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

import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.tinkar.common.id.PublicId;

/**
 * A place in a document that a go-to goes to (IKE-Network/ike-issues#1456). A place is named in
 * one of the ways AsciiDoc and the stamped document already name a part of a file, so a link, a
 * cross reference and another plugin can all ask for it the same way:
 *
 * <ul>
 *   <li>{@link Top}: the document's beginning;</li>
 *   <li>{@link Anchor}: an anchor the document writes, as {@code xref:file.adoc#id[]} names one;</li>
 *   <li>{@link Tag}: a tagged region, as {@code include::file.adoc[tag=name]} names one;</li>
 *   <li>{@link Lines}: lines of the file by number, as last committed, or as an annotation names
 *       them, with the commit they were read at ({@link LineRange});</li>
 *   <li>{@link Component}: a stored block or line by its public id, which an edit does not move.</li>
 * </ul>
 *
 * <p>Line numbers alone are the least lasting of these: an edit above them moves the text they
 * meant. A caller that keeps a place for later keeps an anchor, a tag, a public id, or lines
 * with their commit.
 */
public sealed interface DocumentPlace {

    /** The beginning of the document. */
    record Top() implements DocumentPlace {

        @Override
        public String written() {
            return "";
        }
    }

    /**
     * An anchor the document writes: {@code [[id]]}, {@code [#id]}, {@code [id=name]}, or the anchor
     * that opens a bibliography entry. An id that is a UUID and that no anchor has names the block or
     * the line with that public id.
     *
     * @param id the anchor's id
     */
    record Anchor(String id) implements DocumentPlace {

        /** Refuses an id that is no id. */
        public Anchor {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("An anchor needs an id");
            }
            id = id.strip();
        }

        @Override
        public String written() {
            return "#" + id;
        }
    }

    /**
     * A tagged region of the file: the lines between its {@code tag::name[]} and {@code end::name[]}
     * lines, as an include shows them.
     *
     * @param name the tag's name, or several as an include's {@code tags=} writes them, {@code a;b}
     */
    record Tag(String name) implements DocumentPlace {

        /** Refuses a name that is no name. */
        public Tag {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("A tag needs a name");
            }
            name = name.strip();
        }

        /** @return the tag as an include's parameters write it: {@code tag=brief}, or {@code tags=a;b} */
        public String parameters() {
            return (name.contains(";") || name.contains(",") ? "tags=" : "tag=") + name;
        }

        @Override
        public String written() {
            return "[" + parameters() + "]";
        }
    }

    /**
     * Lines of the file, 1-based and inclusive. With no revision they are lines of the file as last
     * committed. With a revision they are lines of the file as it stood at that commit, and the
     * go-to finds the same stored lines wherever they stand now.
     *
     * @param from     the first line
     * @param to       the last line
     * @param revision the commit the numbers were read at, whole or shortened; empty for the file as last committed
     * @param hash     the six hex digits an annotation's range carries over the lines' text; empty when none is known
     */
    record Lines(int from, int to, String revision, String hash) implements DocumentPlace {

        /** Puts the ends in order and refuses a line before the first. */
        public Lines {
            if (from < 1 || to < 1) {
                throw new IllegalArgumentException("Lines are counted from 1: " + from + "-" + to);
            }
            if (to < from) {
                int swap = from;
                from = to;
                to = swap;
            }
            revision = revision == null ? "" : revision.strip();
            hash = hash == null ? "" : hash.strip();
        }

        /** @return whether the lines are of the file as it stood at a commit */
        public boolean atRevision() {
            return !revision.isEmpty();
        }

        @Override
        public String written() {
            return ":" + from + (to == from ? "" : "-" + to) + (revision.isEmpty() ? "" : "@" + revision + (hash.isEmpty() ? "" : "#" + hash));
        }
    }

    /**
     * A stored block or a stored line, by its public id: what a link copied from a block carries.
     *
     * @param id the block's or the line's public id
     */
    record Component(PublicId id) implements DocumentPlace {

        /** Refuses no id. */
        public Component {
            java.util.Objects.requireNonNull(id, "id");
        }

        @Override
        public String written() {
            return "#" + id.asUuidArray()[0];
        }
    }

    /**
     * The place as a reference writes it after the document's name: nothing for the top,
     * {@code #id}, {@code [tag=name]}, {@code :14-22} or {@code :14-22@3f2a91c#a1b2c3}.
     *
     * @return the place as text, which {@link DocumentReference#parse} reads back
     */
    String written();

    /** @return the document's beginning */
    static DocumentPlace top() {
        return new Top();
    }

    /**
     * @param id an anchor's id
     * @return the anchor
     */
    static DocumentPlace anchor(String id) {
        return new Anchor(id);
    }

    /**
     * @param name a tag's name
     * @return the tagged region
     */
    static DocumentPlace tag(String name) {
        return new Tag(name);
    }

    /**
     * @param from the first line of the file as last committed, 1-based
     * @param to   the last line, inclusive
     * @return the lines
     */
    static DocumentPlace lines(int from, int to) {
        return new Lines(from, to, "", "");
    }

    /**
     * @param range lines as an annotation names them, with the commit they were read at
     * @return the lines
     */
    static DocumentPlace lines(LineRange range) {
        return new Lines(range.from(), range.to(), range.revision(), range.hash());
    }

    /**
     * @param id the public id of a stored block or line
     * @return the block or the line
     */
    static DocumentPlace component(PublicId id) {
        return new Component(id);
    }
}
