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

import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.terms.EntityProxy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Starting a document kept only in this knowledge base (IKE-Network/ike-issues#1313; decisions 3, 4
 * and 11 of {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28). There
 * are two ways: <em>New Document</em>, from a title, and <em>Copy into This Knowledge Base</em>,
 * from a document opened from a file, whose lines keep each line's author and date.
 *
 * <p>Either way the document gets an identity of its own, a new UUID, which it keeps for good: it
 * is the public id of the document's own module, a kind of Local module, under which everything of
 * the document is written, and every other identity of the document is made from it. No folder or
 * path is part of it, so export and import keep it, and so will a move to a file and any rename of
 * that file. The module is the document's concept, and its name is the document's title.
 *
 * <p>Both are refused in a knowledge base kept only in memory, where the document would be lost
 * when Komet quits with no other copy anywhere.
 */
public final class KeptHereDocuments {

    /** The refusal in a knowledge base kept only in memory, in the words KEC settled on 2026-11-28. */
    public static final String MEMORY_ONLY = "This knowledge base is kept only in memory, so the document would be lost when Komet quits."
            + " Save it in a folder instead.";

    private KeptHereDocuments() {
    }

    /** Why no document was made, in words for the person. Nothing was written. */
    public static final class Refused extends IllegalStateException {
        Refused(String reason) {
            super(reason);
        }
    }

    /**
     * A document made here.
     *
     * @param anchor its root vertex
     * @param title  its title
     * @param report what was done, a sentence for the person
     */
    public record Made(PublicId anchor, String title, String report) { }

    /**
     * A document kept only in this knowledge base, as the Documents tray lists it.
     *
     * @param anchor its root vertex
     * @param title  its title
     */
    public record Kept(PublicId anchor, String title) { }

    // ── New Document ──────────────────────────────────────────────────────────

    /**
     * Makes a new document kept only in this knowledge base, with nothing in it yet but its title.
     *
     * @param title the title the person gave
     * @param edit  the edit coordinate of the person, who is its author
     * @return what was made
     * @throws Refused in a knowledge base kept only in memory, or with no title
     */
    public static Made newDocument(String title, EditCoordinate edit) {
        return newDocument(title, edit, PrimitiveData.get().memoryOnly());
    }

    /** As {@link #newDocument(String, EditCoordinate)}, with whether the knowledge base is kept only in memory given. */
    static Made newDocument(String title, EditCoordinate edit, boolean memoryOnly) {
        requireKept(memoryOnly);
        String named = oneLine(title);
        if (named.isEmpty()) {
            throw new Refused("A new document needs a title.");
        }
        UUID identity = UUID.randomUUID();
        GitDocumentMaterializer.Result written = VertexMaterializer.writeHere(identity, named, fileName(named), List.of("= " + named),
                line -> null, EntityProxy.Concept.make(edit.getAuthorNidForChanges()), System.currentTimeMillis());
        return new Made(written.anchor(), named, named + " is saved only in this knowledge base, not in a separate file.");
    }

    // ── a document from a text ────────────────────────────────────────────────

    /**
     * Makes a new document kept only in this knowledge base from a text, as a command that brings
     * a document in from elsewhere does. Every line is written under the person and now.
     *
     * @param title the document's title, the name of its module
     * @param lines its lines, the first of them its title line
     * @param edit  the edit coordinate of the person, who is its author
     * @return what was made
     * @throws Refused in a knowledge base kept only in memory, with no title, or with no line
     */
    public static Made newDocument(String title, List<String> lines, EditCoordinate edit) {
        return newDocument(title, lines, edit, PrimitiveData.get().memoryOnly());
    }

    /** As {@link #newDocument(String, List, EditCoordinate)}, with whether the knowledge base is kept only in memory given. */
    static Made newDocument(String title, List<String> lines, EditCoordinate edit, boolean memoryOnly) {
        requireKept(memoryOnly);
        String named = oneLine(title);
        if (named.isEmpty()) {
            throw new Refused("A new document needs a title.");
        }
        if (lines.isEmpty()) {
            throw new Refused(named + " has no lines.");
        }
        UUID identity = UUID.randomUUID();
        GitDocumentMaterializer.Result written = VertexMaterializer.writeHere(identity, named, fileName(named), List.copyOf(lines),
                line -> null, EntityProxy.Concept.make(edit.getAuthorNidForChanges()), System.currentTimeMillis());
        return new Made(written.anchor(), named, named + " is saved only in this knowledge base, not in a separate file.");
    }

    /**
     * The public id that a document saved only in this knowledge base keeps for good, which another
     * document names it by.
     *
     * @param anchor the document's anchor
     * @return its identity, or empty for a document that is known by its folder and path
     */
    public static Optional<UUID> identity(PublicId anchor) {
        try {
            UUID identity = MoveToFile.identity(anchor);
            return PublicId.equals(DocumentIdentity.rootOf(VertexMaterializer.keptHereKey(identity)), anchor) ? Optional.of(identity) : Optional.empty();
        } catch (RuntimeException unread) {
            return Optional.empty();
        }
    }

    /**
     * The document of an identity that this knowledge base has, but one in the Trash.
     *
     * @param identity the identity another document names it by
     * @return its anchor, or empty when the knowledge base has no such document to show
     */
    public static Optional<PublicId> find(UUID identity) {
        return DocumentIdentity.found(identity).filter(found -> found.absent().isEmpty()).map(DocumentIdentity.Found::anchor);
    }

    /**
     * The title of a document of this knowledge base.
     *
     * @param anchor the document's anchor
     * @return its title, or the path it records when it has none
     */
    public static String titleOf(PublicId anchor) {
        return title(anchor);
    }

    /**
     * The lines of a document as last saved.
     *
     * @param anchor the document's anchor
     * @return them, or empty when the knowledge base has no text of the document
     */
    public static Optional<List<String>> lines(PublicId anchor) {
        return GitDocumentExporter.export(anchor, false).map(GitDocumentExporter.Exported::lines);
    }

    /**
     * The lines of a document's header as last saved, from its title to the line before the first
     * blank one, read without the rest of the document.
     *
     * @param anchor the document's anchor
     * @return them, empty when the knowledge base has no text of the document
     */
    public static List<String> header(PublicId anchor) {
        return VertexReader.isVertexDocument(anchor) ? VertexReader.header(anchor)
                : lines(anchor).orElse(List.of()).stream().takeWhile(line -> !line.isBlank()).toList();
    }

    // ── Copy into This Knowledge Base ─────────────────────────────────────────

    /**
     * Copies a document into this knowledge base as a document of its own: each line as last
     * committed, with the author and date of the version it has. The document and its file stay
     * as they are, and its comments stay with it.
     *
     * @param source the document's anchor
     * @param edit   the edit coordinate of the person, who is the author of the copy's structure
     * @return what was made
     * @throws Refused in a knowledge base kept only in memory, for a document kept only here already, or while
     *                 an edit of it is pending
     */
    public static Made copy(PublicId source, EditCoordinate edit) {
        return copy(source, edit, PrimitiveData.get().memoryOnly());
    }

    /** As {@link #copy(PublicId, EditCoordinate)}, with whether the knowledge base is kept only in memory given. */
    static Made copy(PublicId source, EditCoordinate edit, boolean memoryOnly) {
        requireKept(memoryOnly);
        String title = title(source);
        if (SharedDocuments.keptHereOnly(source)) {
            throw new Refused(title + " is kept only in this knowledge base already.");
        }
        if (DocumentEditor.pending(source).isPresent()) {
            throw new Refused("An edit of " + title + " is pending. Commit, save or discard it first, so each line of the copy"
                    + " keeps the author and date it was written with.");
        }
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(source)
                .orElseThrow(() -> new Refused("The knowledge base holds no text of " + title + " to copy."));
        List<GitDocumentMaterializer.StoredLine> lines = new ArrayList<>(document.lines());
        if (lines.isEmpty()) {
            throw new Refused(title + " has no lines to copy.");
        }
        // the copy is a document of its own: the identity the file names is not the copy's
        int named = DocumentIdentity.entryLine(lines.stream().map(GitDocumentMaterializer.StoredLine::text).toList());
        if (named >= 0) {
            lines.remove(named);
        }
        List<String> text = lines.stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        String path = GitDocumentMaterializer.recordedPath(source).map(KeptHereDocuments::lastSegment).orElse(fileName(title));
        UUID identity = UUID.randomUUID();
        GitDocumentMaterializer.Result written = VertexMaterializer.writeHere(identity, title, path, text, i -> {
            StampEntity<?> latest = lines.get(i).latest();
            return latest == null ? null : new VertexMaterializer.Provenance(latest.authorNid(), latest.time());
        }, EntityProxy.Concept.make(edit.getAuthorNidForChanges()), System.currentTimeMillis());
        return new Made(written.anchor(), title, "Copied " + title + " into this knowledge base, as a document of its own, with each line's"
                + " author and date. The file stays as it is.");
    }

    // ── what the knowledge base holds ─────────────────────────────────────────

    /**
     * Every document kept only in this knowledge base, by title, but those in the Trash.
     *
     * @return them, sorted by title
     */
    public static List<Kept> list() {
        List<Kept> kept = new ArrayList<>();
        GitDocumentMaterializer.storedDocumentsByPath().values().forEach(anchors -> anchors.stream()
                .filter(anchor -> SharedDocuments.keptHereOnly(anchor) && !DocumentTrash.contains(anchor))
                .forEach(anchor -> kept.add(new Kept(anchor, title(anchor)))));
        kept.sort(Comparator.comparing(Kept::title, String.CASE_INSENSITIVE_ORDER));
        return kept;
    }

    /**
     * A document's title: its text's, as last committed, else the name of its own pattern, else its
     * recorded path, else its id.
     *
     * @param anchor the document's anchor
     * @return the title
     */
    static String title(PublicId anchor) {
        try {
            Optional<String> titled = GitDocumentMaterializer.load(anchor).map(document -> document.root() == null ? null : document.root().title())
                    .filter(t -> !t.isBlank());
            if (titled.isPresent()) {
                return titled.get().strip();
            }
            if (PrimitiveData.get().hasPublicId(anchor)
                    && EntityHandle.get(EntityService.get().nidForPublicId(anchor)).entity().orElse(null) instanceof SemanticEntity<?> root) {
                String named = PrimitiveData.text(root.patternNid());
                if (named != null && !named.isBlank()) {
                    return named;
                }
            }
        } catch (RuntimeException unread) {
            // named by its path below
        }
        return GitDocumentMaterializer.recordedPath(anchor).orElse(anchor.idString());
    }

    /**
     * Whether the documents of this knowledge base can be kept only in it: not when it is kept only in memory.
     *
     * @return the refusal's words, or empty when they can
     */
    public static Optional<String> refusedHere() {
        return PrimitiveData.get().memoryOnly() ? Optional.of(MEMORY_ONLY) : Optional.empty();
    }

    private static void requireKept(boolean memoryOnly) {
        if (memoryOnly) {
            throw new Refused(MEMORY_ONLY);
        }
    }

    /** A title on one line, its runs of white space one space. */
    private static String oneLine(String title) {
        return title == null ? "" : title.strip().replaceAll("\\s+", " ");
    }

    /**
     * The file name a document of a title would have: its words in lower case joined by hyphens, as
     * the path the document records, where a later move to a file starts.
     */
    static String fileName(String title) {
        String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("(^-+)|(-+$)", "");
        if (slug.length() > 60) {
            slug = slug.substring(0, 60).replaceAll("-+$", "");
        }
        return (slug.isEmpty() ? "document" : slug) + ".adoc";
    }

    private static String lastSegment(String path) {
        String normal = path.replace('\\', '/');
        return normal.substring(normal.lastIndexOf('/') + 1);
    }
}
