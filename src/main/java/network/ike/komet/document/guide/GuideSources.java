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
package network.ike.komet.document.guide;

import network.ike.komet.document.DecisionFigure;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * An IKE Document as the export of an HL7 guide reads it: the document a card shows and every
 * document it includes, each as its lines, with where each include line leads and what each
 * drawn block is drawn as. The card makes one from the knowledge base, so the export reads the
 * lines a person sees and needs no file of the document.
 *
 * @param members  the documents, the one the person opened first, then each included document
 *                 once, in the order the includes name them
 * @param includes each include line of a member and the member it shows
 * @param drawn    the drawn blocks of a member, by the member's path: none for a member whose
 *                 blocks are all text
 * @param concepts the knowledge base, as the export asks it about a concept that a document names
 */
public record GuideSources(List<Member> members, List<Include> includes, Function<String, List<Drawn>> drawn, GuideConcepts concepts) {

    /**
     * One document.
     *
     * @param path  its path in its working tree, with forward slashes; a document saved only in
     *              the knowledge base has the name it is listed by
     * @param lines its lines, whole, as its file has them
     */
    public record Member(String path, List<String> lines) {

        /** Makes one; the lines are copied. */
        public Member {
            lines = List.copyOf(lines);
        }

        /** @return the document as the text of a file: each line with a line end after it */
        public String text() {
            return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
        }
    }

    /**
     * One include line.
     *
     * @param in     the path of the member the line is in
     * @param line   the number of the line in that member, from 1
     * @param target the target as the line writes it, before its brackets
     * @param child  the path of the member the line shows, or null when the line shows none
     */
    public record Include(String in, int line, String target, String child) { }

    /**
     * One block that Komet shows as a figure: a picture from a file, a block whose text Komet
     * draws, a diagram or a decision tree, or a block Komet numbers as a figure and shows as its
     * text.
     *
     * @param first   the number of the block's first line in its member, from 1, the line of its
     *                attributes or its title when it has one
     * @param last    the number of its last line
     * @param kind    what the block is, in a word for a message: {@code picture}, {@code diagram}
     * @param label   the label Komet gives the block's caption, {@code Figure 2}; empty for a
     *                block with no caption, and where the document turns the labels off
     * @param figures the figures the block is drawn as, in order, with no caption among their
     *                marks; empty for a picture from a file and for a block shown as its text
     * @param picture the file of a picture, or null for a block drawn from its text and for a
     *                picture whose file is not found
     */
    public record Drawn(int first, int last, String kind, String label, List<DecisionFigure> figures, Path picture) {

        /** Makes one; the figures are copied. */
        public Drawn {
            label = label == null ? "" : label;
            figures = List.copyOf(figures);
        }
    }

    /** Makes one; the lists are copied, and a knowledge base that is null has no concept. */
    public GuideSources {
        members = List.copyOf(members);
        includes = List.copyOf(includes);
        concepts = concepts == null ? GuideConcepts.NONE : concepts;
    }

    /**
     * A document read with no knowledge base open.
     *
     * @param members  the documents, the one the person opened first
     * @param includes each include line and the member it shows
     * @param drawn    the drawn blocks of a member, by the member's path
     */
    public GuideSources(List<Member> members, List<Include> includes, Function<String, List<Drawn>> drawn) {
        this(members, includes, drawn, GuideConcepts.NONE);
    }

    /**
     * A document with no drawn block, read with no knowledge base open.
     *
     * @param members  the documents, the one the person opened first
     * @param includes each include line and the member it shows
     */
    public GuideSources(List<Member> members, List<Include> includes) {
        this(members, includes, path -> List.of());
    }

    /** @return the document the person opened */
    public Member host() {
        return members.getFirst();
    }

    /**
     * The member of a path.
     *
     * @param path the path
     * @return the member, or empty when no member has the path
     */
    public Optional<Member> member(String path) {
        return members.stream().filter(member -> member.path().equals(path)).findFirst();
    }
}
