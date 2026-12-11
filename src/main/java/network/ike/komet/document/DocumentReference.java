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

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A reference to a place in a document, as AsciiDoc writes one (IKE-Network/ike-issues#1456): a
 * document and a {@link DocumentPlace} in it.
 *
 * <p>The document is named as an include names one: by a path, which is resolved as an include's
 * target is ({@link IncludeResolver}: through the attribute entries of the file the reference is
 * read from, from that file's folder and under the AsciiDoc roots), or by its identity,
 * {@code k:uuid=<id>}. A path that names no file that way is read as a path in the repository,
 * which is how an annotation names the file its lines are in. With no document, the reference is
 * to the document it is read from.
 *
 * <p>The forms {@link #parse} reads:
 *
 * <pre>
 * topics/scope.adoc                     the document's beginning
 * topics/scope.adoc#exclusions          an anchor, as xref:topics/scope.adoc#exclusions[] names it
 * #exclusions   or   exclusions         an anchor of the document the reference is read from
 * topics/scope.adoc[tag=brief]          a tagged region, as include::topics/scope.adoc[tag=brief] names it
 * topics/scope.adoc[lines=14..22]       lines of the file as last committed
 * topics/scope.adoc:14-22               the same
 * topics/scope.adoc:14-22@3f2a91c#a1b2c3  lines as an annotation names them, at their commit
 * k:uuid=&lt;id&gt;#exclusions               a document by its identity, wherever its file is
 * </pre>
 *
 * <p>A reference may be given as the document writes it, with its macro around it:
 * {@code xref:…[text]}, {@code <<…,text>>} or {@code include::…[…]}. The text of a cross
 * reference is not part of what it names and is dropped.
 *
 * @param document the document as written: a path, {@code k:uuid=<id>}, or empty for the document the reference is read from
 * @param place    the place in it
 */
public record DocumentReference(String document, DocumentPlace place) {

    /** {@code path:14-22@rev#hash}, with columns or further fragments: what {@link LineRange#parse} reads. */
    private static final Pattern ANNOTATED_LINES = Pattern.compile("^.+:\\d[\\d.+-]*@[0-9a-fA-F]+#[0-9a-fA-F]+$");
    /** {@code path:14}, {@code path:14-22}, {@code path:14-22@rev}, {@code path:14-22@rev#hash}; the path may be empty. */
    private static final Pattern PLAIN_LINES = Pattern.compile("^(.*?):(\\d+)(?:-(\\d+))?(?:@([0-9a-fA-F]+)(?:#([0-9a-fA-F]+))?)?$");
    /** An include's {@code lines=14..22}, or {@code lines=14}. */
    private static final Pattern LINES_PARAMETER = Pattern.compile("(?:^|,)\\s*lines\\s*=\\s*\"?(\\d+)(?:\\.\\.(\\d+))?\"?\\s*(?:,|$)");

    /** Keeps the document's name as a path with forward slashes, and never null. */
    public DocumentReference {
        document = document == null ? "" : document.strip().replace('\\', '/');
        java.util.Objects.requireNonNull(place, "place");
    }

    /**
     * A reference to a place in the document it is read from.
     *
     * @param place the place
     * @return the reference
     */
    public static DocumentReference here(DocumentPlace place) {
        return new DocumentReference("", place);
    }

    /**
     * A reference to a place in a file.
     *
     * @param file  the file, as an include would name it
     * @param place the place
     * @return the reference
     */
    public static DocumentReference of(Path file, DocumentPlace place) {
        return new DocumentReference(file.toString(), place);
    }

    /** @return whether the reference is to the document it is read from */
    public boolean here() {
        return document.isEmpty();
    }

    /** @return the identity the reference names its document by, when it names it by {@code k:uuid=<id>} */
    public Optional<UUID> identity() {
        return IncludeResolver.identity(document);
    }

    /** @return the reference as text, which {@link #parse} reads back */
    public String written() {
        return document + place.written();
    }

    /**
     * Reads a reference.
     *
     * @param written the reference, in one of the forms this record's description lists
     * @return the reference
     * @throws IllegalArgumentException when the text names nothing: it is blank, or its lines are no lines
     */
    public static DocumentReference parse(String written) {
        if (written == null || written.isBlank()) {
            throw new IllegalArgumentException("A reference names a document or a place in one");
        }
        String text = written.strip();
        boolean crossReference = false;
        if (text.startsWith("<<") && text.endsWith(">>")) {
            text = text.substring(2, text.length() - 2);
            int comma = text.indexOf(',');
            text = (comma < 0 ? text : text.substring(0, comma)).strip();
        } else if (text.startsWith("xref:")) {
            text = text.substring("xref:".length());
            crossReference = true;
        } else if (text.startsWith("include::")) {
            text = text.substring("include::".length());
        }
        String parameters = "";
        if (text.endsWith("]")) {
            int open = text.indexOf('[');                          // the first: a cross reference's text may hold brackets of its own
            if (open >= 0) {
                parameters = text.substring(open + 1, text.length() - 1);
                text = text.substring(0, open).strip();
            }
        }
        if (crossReference) {
            parameters = "";                                       // a cross reference's brackets hold its text
        }
        text = text.replace("%20", " ");
        if (!parameters.isBlank()) {
            Matcher lines = LINES_PARAMETER.matcher(parameters);
            if (lines.find()) {
                int from = Integer.parseInt(lines.group(1));
                return new DocumentReference(text, new DocumentPlace.Lines(from, lines.group(2) == null ? from : Integer.parseInt(lines.group(2)), "", ""));
            }
            Optional<IncludeTags> tags = IncludeTags.of(parameters);
            if (tags.isPresent()) {
                String named = tags.get().written();
                return new DocumentReference(text, new DocumentPlace.Tag(named.substring(named.indexOf('=') + 1)));
            }
        }
        if (ANNOTATED_LINES.matcher(text).matches()) {
            try {
                LineRange range = LineRange.parse(text);
                return new DocumentReference(range.file().toString(), DocumentPlace.lines(range));
            } catch (RuntimeException notARange) {
                // read below as what else it may be
            }
        }
        Matcher plain = PLAIN_LINES.matcher(text);
        // an anchor's id may hold a colon and end in digits, sec:12: lines are read only after a document's name, or after none
        if (plain.matches() && (plain.group(1).isEmpty() || namesDocument(plain.group(1)))) {
            int from = Integer.parseInt(plain.group(2));
            return new DocumentReference(plain.group(1), new DocumentPlace.Lines(from, plain.group(3) == null ? from : Integer.parseInt(plain.group(3)),
                    plain.group(4), plain.group(5)));
        }
        int hash = text.lastIndexOf('#');
        if (hash >= 0) {
            String id = text.substring(hash + 1).strip();
            String document = text.substring(0, hash).strip();
            return new DocumentReference(document, id.isEmpty() ? DocumentPlace.top() : DocumentPlace.anchor(id));
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("A reference names a document or a place in one: " + written.strip());
        }
        return namesDocument(text) ? new DocumentReference(text, DocumentPlace.top()) : here(DocumentPlace.anchor(text));
    }

    /**
     * Whether a target with no fragment names a document rather than an anchor: AsciiDoc reads one
     * that ends with a document's extension as a path, and here one that holds a folder or names a
     * document by its identity is a document too.
     */
    private static boolean namesDocument(String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        return IncludeResolver.byIdentity(target) || target.indexOf('/') >= 0
                || lower.endsWith(".adoc") || lower.endsWith(".asciidoc") || lower.endsWith(".asc") || lower.endsWith(".ad");
    }
}
