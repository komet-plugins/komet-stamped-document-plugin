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
import dev.ikm.tinkar.common.id.PublicIds;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Finds where a {@link DocumentPlace} stands in an assembly as it is shown: the lines a go-to
 * selects and puts in view (IKE-Network/ike-issues#1456). Every way of naming a place ends in
 * the same thing, a first and a last line of the surface, since each view is drawn from the
 * stored lines.
 *
 * <p>Nothing here reads the store or a repository: what a place needs from them is asked of the
 * caller, so the rules can be read and tested on an assembly alone.
 */
final class DocumentPlaces {

    /** A block anchor or a block attribute line: a line of a block that no view draws as text. */
    private static final Pattern UNDRAWN = Pattern.compile("^\\[.*\\]$");

    private DocumentPlaces() { }

    /** What became of looking for a place. */
    enum Outcome {
        /** The place stands in the assembly shown. */
        FOUND,
        /** The assembly shows no file of the path the place was asked for in. */
        NOT_THIS_DOCUMENT,
        /** The file is shown, in part, and the part shown leaves the place out: the file itself has it. */
        NOT_SHOWN_HERE,
        /** The document has no such place. */
        NOT_FOUND
    }

    /**
     * Where a place stands, or why it does not.
     *
     * @param outcome what became of looking
     * @param first   the ordinal of the first line, or -1
     * @param last    the ordinal of the last line, or -1
     * @param said    what to tell the reader: why the place was not found, or what is to be known of where it was; may be empty
     */
    record Found(Outcome outcome, int first, int last, String said) {

        static Found at(int first, int last) {
            return new Found(Outcome.FOUND, first, last, "");
        }

        static Found at(int first, int last, String said) {
            return new Found(Outcome.FOUND, first, last, said);
        }

        static Found not(Outcome outcome, String said) {
            return new Found(outcome, -1, -1, said);
        }

        /** @return whether the place stands in the assembly */
        boolean found() {
            return outcome == Outcome.FOUND;
        }
    }

    /** The ordinal of a committed line of a showing's file, by its 1-based number; -1 when the showing does not read it. */
    @FunctionalInterface
    interface Numbers {
        int ordinal(DocumentAssembly.Member member, int number);
    }

    /** The lines of a showing's file as it stood at a commit, in order; empty when that commit is not known for the file. */
    @FunctionalInterface
    interface History {
        Optional<List<StoredLine>> linesAt(DocumentAssembly.Member member, String revision);
    }

    /** The nid the store has for a public id; empty when it has none. Never makes one. */
    @FunctionalInterface
    interface Components {
        OptionalLong nid(PublicId id);
    }

    /**
     * Finds a place.
     *
     * @param assembly   the assembly shown
     * @param path       the repository-relative path of the file the place is in; empty for the host
     * @param place      the place
     * @param numbers    the committed line numbers
     * @param history    the file as it stood at a commit
     * @param components the store's nids
     * @return where it stands, or why it does not
     */
    static Found find(DocumentAssembly assembly, String path, DocumentPlace place, Numbers numbers, History history, Components components) {
        List<DocumentAssembly.Member> showings = path == null || path.isEmpty() ? List.of(assembly.host())
                : assembly.showings(path.replace('\\', '/'));
        if (showings.isEmpty()) {
            return Found.not(Outcome.NOT_THIS_DOCUMENT, "This document shows no file " + path + ".");
        }
        return switch (place) {
            case DocumentPlace.Top top -> top(assembly, showings);
            case DocumentPlace.Anchor anchor -> anchor(assembly, anchor.id(), components);
            case DocumentPlace.Component component -> component(assembly, component.id(), components);
            case DocumentPlace.Tag tag -> tag(assembly, showings, tag);
            case DocumentPlace.Lines lines -> lines(assembly, showings, lines, numbers, history);
        };
    }

    /** The first line a showing reads. */
    private static Found top(DocumentAssembly assembly, List<DocumentAssembly.Member> showings) {
        for (DocumentAssembly.Member member : showings) {
            for (StoredLine line : member.shown().lines()) {
                int ordinal = assembly.ordinal(member, line.nid());
                if (ordinal >= 0) {
                    return Found.at(ordinal, ordinal);
                }
            }
        }
        return Found.not(Outcome.NOT_FOUND, "The document has no lines.");
    }

    /** An anchor's block, wherever in the assembly it is first read; else the block or line whose public id the id is. */
    private static Found anchor(DocumentAssembly assembly, String id, Components components) {
        Optional<DocumentTargets.Target> target = assembly.targets().of(id);
        if (target.isPresent()) {
            return block(assembly, target.get().member(), target.get().block());
        }
        try {
            Found component = component(assembly, PublicIds.of(UUID.fromString(id)), components);
            if (component.found()) {
                return component;
            }
        } catch (IllegalArgumentException notAnId) {
            // an anchor's id that no anchor has
        }
        return Found.not(Outcome.NOT_FOUND, "The document has no anchor " + id + ".");
    }

    /** A block or a line by its public id, in whichever showing reads it first. */
    private static Found component(DocumentAssembly assembly, PublicId id, Components components) {
        OptionalLong nid = components.nid(id);
        if (nid.isPresent()) {
            for (DocumentAssembly.Member member : assembly.members()) {
                StoredDocument read = assembly.read(member);
                if (read.blocks().containsKey(nid.getAsLong())) {
                    Found block = block(assembly, member, nid.getAsLong());
                    if (block.found()) {
                        return block;
                    }
                }
                int ordinal = assembly.ordinal(member, nid.getAsLong());
                if (ordinal >= 0) {
                    return Found.at(ordinal, ordinal);
                }
            }
        }
        return Found.not(Outcome.NOT_FOUND, "The document has no block or line with the id " + id.asUuidArray()[0] + ".");
    }

    /**
     * A block's own lines: the lines it begins with, before the first block inside it, so a section is
     * its heading and a paragraph is the whole of it. The anchor and attribute lines a block opens with
     * are left out, since no view draws them as text.
     */
    private static Found block(DocumentAssembly assembly, DocumentAssembly.Member member, long blockNid) {
        StoredDocument read = assembly.read(member);
        List<StoredLine> own = ownLines(read, read.blocks().get(blockNid), 0);
        int from = 0;
        while (from < own.size() - 1 && UNDRAWN.matcher(own.get(from).text().strip()).matches()) {
            from++;
        }
        if (!own.isEmpty() && UNDRAWN.matcher(own.get(from).text().strip()).matches()) {
            // every line the block opens with is one no view draws, as the anchor of a file that has no title:
            // the place is what follows them
            List<StoredLine> following = following(read, own.getLast());
            if (!following.isEmpty()) {
                own = following;
                from = 0;
            }
        }
        int first = -1;
        int last = -1;
        for (int i = from; i < own.size(); i++) {
            int ordinal = assembly.ordinal(member, own.get(i).nid());
            if (ordinal >= 0) {
                first = first < 0 ? ordinal : first;
                last = ordinal;
            }
        }
        return first < 0 ? Found.not(Outcome.NOT_SHOWN_HERE, "This document does not show that block.") : Found.at(first, last);
    }

    /** The own lines of the block that begins at the first line drawn after a line, or that line alone; empty when none follows. */
    private static List<StoredLine> following(StoredDocument document, StoredLine after) {
        List<StoredLine> lines = document.lines();
        int at = 0;
        while (at < lines.size() && lines.get(at).nid() != after.nid()) {
            at++;
        }
        at++;
        while (at < lines.size() && (lines.get(at).text().isBlank() || UNDRAWN.matcher(lines.get(at).text().strip()).matches())) {
            at++;
        }
        if (at >= lines.size()) {
            return List.of();
        }
        StoredLine next = lines.get(at);
        for (StoredBlock block : document.blocks().values()) {
            if (!block.members().isEmpty() && block.members().getFirst() == next.nid()) {
                return ownLines(document, block, 0);
            }
        }
        return List.of(next);
    }

    private static List<StoredLine> ownLines(StoredDocument document, StoredBlock block, int depth) {
        List<StoredLine> lines = new ArrayList<>();
        if (block == null || depth > 64) {
            return lines;
        }
        for (long nid : block.members()) {
            Optional<StoredLine> line = document.line(nid);
            if (line.isPresent()) {
                lines.add(line.get());
            } else if (lines.isEmpty()) {
                List<StoredLine> inside = ownLines(document, document.blocks().get(nid), depth + 1);
                if (!inside.isEmpty()) {
                    return inside;                                // a block that begins with a block begins with that block's lines
                }
            } else {
                break;
            }
        }
        return lines;
    }

    /** The lines between a file's tag lines, in the first showing that reads them. */
    private static Found tag(DocumentAssembly assembly, List<DocumentAssembly.Member> showings, DocumentPlace.Tag tag) {
        Optional<IncludeTags> tags = IncludeTags.of(tag.parameters());
        if (tags.isEmpty()) {
            return Found.not(Outcome.NOT_FOUND, "No tag is named by " + tag.name() + ".");
        }
        boolean inFile = false;
        for (DocumentAssembly.Member member : showings) {
            List<StoredLine> lines = member.document().lines();
            IncludeTags.Region region = tags.get().select(lines.stream().map(StoredLine::text).toList());
            if (region.shown().isEmpty()) {
                continue;
            }
            inFile = true;
            int first = -1;
            int last = -1;
            for (int index : region.shown()) {
                int ordinal = assembly.ordinal(member, lines.get(index).nid());
                if (ordinal >= 0) {
                    first = first < 0 ? ordinal : first;
                    last = ordinal;
                }
            }
            if (first >= 0) {
                return Found.at(first, last);
            }
        }
        return inFile ? Found.not(Outcome.NOT_SHOWN_HERE, "This document does not show the lines tagged " + tag.name() + ".")
                : Found.not(Outcome.NOT_FOUND, "The file has no lines tagged " + tag.name() + ".");
    }

    /** Lines by number: of the file as last committed, or of the file as it stood at a commit. */
    private static Found lines(DocumentAssembly assembly, List<DocumentAssembly.Member> showings, DocumentPlace.Lines lines, Numbers numbers,
                               History history) {
        String asked = lines.from() == lines.to() ? "line " + lines.from() : "lines " + lines.from() + " to " + lines.to();
        boolean partial = false;
        for (DocumentAssembly.Member member : showings) {
            partial |= !member.whole();
            Optional<List<StoredLine>> then = lines.atRevision() ? history.linesAt(member, lines.revision()) : Optional.empty();
            Found found = then.isPresent() ? atRevision(assembly, member, lines, then.get(), asked) : asCommitted(member, lines, numbers);
            if (found.found()) {
                String said = found.said();
                if (lines.atRevision() && then.isEmpty()) {
                    said = "The knowledge base has no commit " + lines.revision() + " of this file: shown is " + asked + " of the file as last committed.";
                } else if (said.isEmpty() && !lines.hash().isEmpty() && !lines.hash().equalsIgnoreCase(hashOf(assembly, found))) {
                    said = "The text of " + asked + " has changed since commit " + lines.revision() + ".";
                }
                return Found.at(found.first(), found.last(), said);
            }
        }
        return Found.not(partial ? Outcome.NOT_SHOWN_HERE : Outcome.NOT_FOUND,
                partial ? "This document does not show " + asked + " of the file." : "The file has no " + asked + ".");
    }

    private static Found asCommitted(DocumentAssembly.Member member, DocumentPlace.Lines lines, Numbers numbers) {
        int first = -1;
        int last = -1;
        for (int number = lines.from(); number <= lines.to() && number - lines.from() < 100_000; number++) {
            int ordinal = numbers.ordinal(member, number);
            if (ordinal >= 0) {
                first = first < 0 ? ordinal : first;
                last = ordinal;
            } else if (first >= 0) {
                break;                                             // past the file's last line
            }
        }
        return first < 0 ? Found.not(Outcome.NOT_FOUND, "") : Found.at(first, last);
    }

    /**
     * The stored lines that were lines {@code from} to {@code to} of the file at a commit, where they
     * stand now. Lines that are gone leave the others; when all are gone, the place is the nearest
     * line before them that is still there.
     */
    private static Found atRevision(DocumentAssembly assembly, DocumentAssembly.Member member, DocumentPlace.Lines lines, List<StoredLine> then,
                                    String asked) {
        int first = -1;
        int last = -1;
        for (int index = lines.from() - 1; index < Math.min(lines.to(), then.size()); index++) {
            int ordinal = assembly.ordinal(member, then.get(index).nid());
            if (ordinal >= 0) {
                first = first < 0 ? ordinal : first;
                last = Math.max(last, ordinal);
            }
        }
        if (first >= 0) {
            return Found.at(Math.min(first, last), Math.max(first, last));
        }
        for (int index = Math.min(lines.from() - 2, then.size() - 1); index >= 0; index--) {
            int ordinal = assembly.ordinal(member, then.get(index).nid());
            if (ordinal >= 0) {
                return Found.at(ordinal, ordinal, "The text of " + asked + " at commit " + lines.revision()
                        + " is no longer in the document: this is where it stood.");
            }
        }
        return Found.not(Outcome.NOT_FOUND, "");
    }

    /** The hash an annotation's range would carry over the lines found, as they read now. */
    private static String hashOf(DocumentAssembly assembly, Found found) {
        List<String> text = new ArrayList<>();
        for (int ordinal = found.first(); ordinal <= found.last() && ordinal < assembly.lines().size(); ordinal++) {
            text.add(assembly.lines().get(ordinal).text());
        }
        return LineRange.hashOf(text);
    }
}
