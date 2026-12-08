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

import design.knowledge.stamp.adoc.git.GitRepo;
import design.knowledge.stamp.adoc.identity.GitIdentityAdapter;
import design.knowledge.stamp.adoc.identity.Uuid5;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.boundary.Reach;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.EntityProxy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A document's lasting identity, named in its file's header by {@code :document-id:}
 * (decision 5 of {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28,
 * with the rulings of 2026-11-29 as step 5 started).
 *
 * <p>A file without the attribute is known by its folder's name and its path, as before, so
 * renaming either makes it another document. A file whose header has the attribute is known by the
 * identity it names, wherever the file is: its key is {@code document:<identity>}, the key a
 * document made in this knowledge base has ({@link VertexMaterializer#keptHereKey}), and its own
 * module's public id is the identity. Its pattern, root vertex, blocks and source are named by that
 * key, so a rename keeps the document, its anchor and what refers to it.
 *
 * <p>The identity is a UUID made at random: by New Document and Copy into This Knowledge Base for a
 * document made here, which Move to File… writes into the file it moves it to, and by
 * <em>Add Document ID</em> for a document read from a file (KEC, 2026-11-29: the module id a path
 * gives could be given again to a new file at a renamed file's old path). Komet never writes the
 * attribute into a file on its own.
 *
 * <p>The attribute is read from the file as committed at HEAD in a git working tree, since the
 * history is what a document is read from there, and from the file itself in a folder without git.
 */
final class DocumentIdentity {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentIdentity.class);

    /** The header attribute that names a document's identity. */
    static final String ATTRIBUTE = "document-id";

    private static final Pattern ENTRY = Pattern.compile("^:" + ATTRIBUTE + ":(?:[ \\t]+(.*?))?[ \\t]*$");

    /** How many lines a header is read for: enough for a title, an author and revision line and its attribute entries. */
    private static final int HEADER_LINES = 60;

    /** The documents read in again under a declared identity, by the anchor they had before, for a card that showed one. */
    private static final Map<PublicId, PublicId> REPLACED = new ConcurrentHashMap<>();

    private DocumentIdentity() {
    }

    // ── the documents an include can name ────────────────────────────────────

    /**
     * A document an include can name by its identity.
     *
     * @param anchor   its anchor, or {@code null} for a file of the document library the store has not read yet
     * @param identity its identity
     * @param title    its title
     * @param where    where it is kept: {@link #KEPT_WHERE}, or its file's path
     */
    record Includable(PublicId anchor, UUID identity, String title, String where) {
        @Override
        public String toString() {
            return title + " — " + where;
        }
    }

    /**
     * The documents the store holds that an include can name by their identity (decision 9 of
     * {@code plan-2026-11-28-documents-kept-only-here}): those saved only in this knowledge base,
     * and files whose header names {@code :document-id:}, but those in the Trash and the one given.
     * A file with no ID is known by its folder and path, and is included by its path.
     *
     * @param except the document the include goes in
     * @return them, by title
     */
    static List<Includable> includable(PublicId except) {
        List<Includable> found = new java.util.ArrayList<>();
        java.util.Set<PublicId> seen = new java.util.HashSet<>();
        GitDocumentMaterializer.storedDocumentsByPath().values().forEach(anchors -> anchors.forEach(anchor -> {
            if (!seen.add(anchor) || PublicId.equals(anchor, except) || DocumentTrash.contains(anchor)) {
                return;
            }
            try {
                UUID identity = MoveToFile.identity(anchor);
                if (!PublicId.equals(rootOf(VertexMaterializer.keptHereKey(identity)), anchor)) {
                    return;                                      // known by its folder and path, not by an identity
                }
                boolean here = SharedDocuments.keptHereOnly(anchor);
                found.add(new Includable(anchor, identity, KeptHereDocuments.title(anchor),
                        here ? KEPT_WHERE : GitDocumentMaterializer.recordedPath(anchor).orElse("a file")));
            } catch (RuntimeException unread) {
                LOG.debug("Reading the identity of {} failed: {}", anchor, unread.getMessage());
            }
        }));
        // the files of the document library whose header names an ID, which the store drops when it opens and reads again when one is opened
        java.util.Set<UUID> listed = new java.util.HashSet<>();
        found.forEach(includable -> listed.add(includable.identity()));
        Optional<UUID> own = Optional.ofNullable(except).flatMap(anchor -> {
            try {
                return Optional.of(MoveToFile.identity(anchor));
            } catch (RuntimeException unread) {
                return Optional.empty();
            }
        });
        Path library = DocumentLibrary.root();
        for (Map.Entry<Path, LibraryHeader> file : libraryHeaders(library).entrySet()) {
            Optional<UUID> identity = file.getValue().identity();
            if (identity.isPresent() && !identity.equals(own) && listed.add(identity.get())) {
                found.add(new Includable(null, identity.get(), file.getValue().title().isBlank() ? String.valueOf(file.getKey().getFileName())
                        : file.getValue().title(), library.relativize(file.getKey()).toString().replace('\\', '/')));
            }
        }
        found.sort(java.util.Comparator.comparing(Includable::title, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    /**
     * Where an include that names a document by its identity leads in the store.
     *
     * @param anchor the document's anchor
     * @param path   its recorded path, empty for a document saved only in this knowledge base
     * @param absent why it is not shown, as the include line's note; empty when it is shown
     */
    record Found(PublicId anchor, String path, String absent) { }

    /**
     * The store's document of an identity, as an include that names it finds it (decision 9 of
     * {@code plan-2026-11-28-documents-kept-only-here}): a document saved only in this knowledge
     * base, or a file whose header names it; one in the Trash is found and not shown.
     *
     * @param identity the identity the include names
     * @return where it leads, or empty when the store holds no document of that identity
     */
    static Optional<Found> found(UUID identity) {
        PublicId anchor = rootOf(VertexMaterializer.keptHereKey(identity));
        if (!dev.ikm.tinkar.common.service.PrimitiveData.get().hasPublicId(anchor)) {
            return Optional.empty();
        }
        if (DocumentTrash.contains(anchor)) {
            return Optional.of(new Found(anchor, "", KeptHereDocuments.title(anchor) + " is in the Trash"));
        }
        String path = SharedDocuments.keptHereOnly(anchor) ? "" : GitDocumentMaterializer.recordedPath(anchor).orElse("");
        return Optional.of(new Found(anchor, path, ""));
    }

    /**
     * A lookup of the store's documents by identity, read as last committed, for an assembly read
     * outside a card: the share's, and a test's.
     *
     * @return the lookup
     */
    static java.util.function.Function<UUID, Optional<DocumentAssembly.Identified>> storeLookup() {
        return identity -> found(identity).flatMap(found -> found.absent().isEmpty()
                ? GitDocumentMaterializer.load(found.anchor()).map(document -> DocumentAssembly.Identified.of(document, found.path()))
                : Optional.of(DocumentAssembly.Identified.absent(found.absent())));
    }

    /**
     * The store's document of an identity, read in first from the document library when the store
     * does not hold it: a file whose header names an ID is dropped from the store when the
     * knowledge base opens, and read again when it is opened, or now, when a document includes it.
     * A file in a git working tree is read from its history; one in a folder without git, as one
     * version by the person given.
     *
     * @param identity  the identity an include names
     * @param personNid the person Komet opens as, for a file in a folder without git
     * @return where it leads, or empty when neither the store nor the library has it
     */
    static Optional<Found> readIn(UUID identity, long personNid) {
        Optional<Found> held = found(identity);
        if (held.isPresent()) {
            return held;
        }
        Path library = DocumentLibrary.root();
        for (Map.Entry<Path, LibraryHeader> file : libraryHeaders(library).entrySet()) {
            if (!file.getValue().identity().filter(identity::equals).isPresent()) {
                continue;
            }
            Path absolute = file.getKey();
            try {
                Optional<Path> repository = GitRepo.findRoot(absolute);
                GitDocumentMaterializer.Result read;
                Path root;
                String relative;
                if (repository.isPresent()) {
                    root = repository.get();
                    relative = root.relativize(absolute).toString().replace('\\', '/');
                    if (!GitOperations.committed(root, Path.of(relative))) {
                        continue;                                // the history is what a file in git is read from
                    }
                    read = GitDocumentMaterializer.materialize(root, absolute);
                } else {
                    root = absolute.getParent();
                    relative = String.valueOf(absolute.getFileName());
                    read = VertexMaterializer.materializeVersion(root, Path.of(relative), EntityProxy.Concept.make(personNid));
                }
                if (DocumentEditor.pending(read.anchor()).isEmpty()) {
                    DocumentFiles.remember(read.anchor(), root, relative, Files.readAllLines(absolute));
                }
                LOG.info("Read {} in, since a document includes it by its ID {}", absolute, identity);
            } catch (IOException | RuntimeException failed) {
                LOG.warn("Reading {} in for the document ID {} failed: {}", absolute, identity, failed.getMessage());
            }
            held = found(identity);
            if (held.isPresent()) {
                return held;
            }
        }
        return Optional.empty();
    }

    /** One file's header as last read: when and how big the file was, the identity it names and its title. */
    record LibraryHeader(long modified, long size, Optional<UUID> identity, String title) { }

    /** The headers of the library's files, by path, read again only when a file has changed. */
    private static final Map<Path, LibraryHeader> HEADERS = new ConcurrentHashMap<>();

    /**
     * The AsciiDoc files of a folder and what their headers say, read from the files as they are
     * (a folder without git has nothing else); build output and hidden folders are left out.
     *
     * @param folder the folder, the document library
     * @return each file with its header, in path order
     */
    static Map<Path, LibraryHeader> libraryHeaders(Path folder) {
        Map<Path, LibraryHeader> headers = new java.util.TreeMap<>();
        if (folder == null || !Files.isDirectory(folder)) {
            return headers;
        }
        try {
            Files.walkFileTree(folder, new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes attrs) {
                    String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                    return !dir.equals(folder) && (name.startsWith(".") || name.equals("target") || name.equals("node_modules"))
                            ? java.nio.file.FileVisitResult.SKIP_SUBTREE : java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) {
                    String name = file.getFileName().toString();
                    if ((name.endsWith(".adoc") || name.endsWith(".asciidoc")) && attrs.isRegularFile()) {
                        Path absolute = file.toAbsolutePath().normalize();
                        long modified = attrs.lastModifiedTime().toMillis();
                        LibraryHeader known = HEADERS.get(absolute);
                        if (known == null || known.modified() != modified || known.size() != attrs.size()) {
                            known = header(absolute, modified, attrs.size());
                            HEADERS.put(absolute, known);
                        }
                        headers.put(absolute, known);
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult visitFileFailed(Path file, IOException failure) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException unreadable) {
            LOG.debug("Listing {} failed: {}", folder, unreadable.getMessage());
        }
        return headers;
    }

    /** A file's header: its first lines, to the first blank line. */
    private static LibraryHeader header(Path file, long modified, long size) {
        List<String> lines = new ArrayList<>();
        try (java.io.BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while (lines.size() < HEADER_LINES && (line = in.readLine()) != null) {
                lines.add(line);
                if (line.isBlank()) {
                    break;
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            return new LibraryHeader(modified, size, Optional.empty(), "");
        }
        String title = lines.stream().filter(l -> l.startsWith("= ")).findFirst().map(l -> l.substring(2).strip()).orElse("");
        Optional<UUID> identity = entryLine(lines) < 0 ? Optional.empty() : quietly(lines);
        return new LibraryHeader(modified, size, identity, title);
    }

    /** The identity a header names, with nothing logged for one that is not a UUID: a scan reads every file. */
    private static Optional<UUID> quietly(List<String> lines) {
        Matcher m = ENTRY.matcher(lines.get(entryLine(lines)));
        try {
            return Optional.of(UUID.fromString(m.matches() && m.group(1) != null ? m.group(1).strip() : ""));
        } catch (IllegalArgumentException notAUuid) {
            return Optional.empty();
        }
    }

    /** Where a document saved only in this knowledge base is, as the chooser says it. */
    static final String KEPT_WHERE = "in this knowledge base";

    // ── the attribute in a text ──────────────────────────────────────────────

    /**
     * The identity a text's header names.
     *
     * @param lines the file's lines
     * @return the identity, or empty when the header names none, or names something that is not a UUID
     */
    static Optional<UUID> declared(List<String> lines) {
        int at = entryLine(lines);
        if (at < 0) {
            return Optional.empty();
        }
        Matcher m = ENTRY.matcher(lines.get(at));
        String value = m.matches() && m.group(1) != null ? m.group(1).strip() : "";
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException notAUuid) {
            LOG.warn("The :{}: entry \"{}\" does not name a UUID; the file is known by its folder and path", ATTRIBUTE, value);
            return Optional.empty();
        }
    }

    /**
     * The 0-based line of the header's {@code :document-id:} entry.
     *
     * @param lines the file's lines
     * @return its index, or -1 when the header has none
     */
    static int entryLine(List<String> lines) {
        int end = headerEnd(lines);
        for (int i = 0; i < end; i++) {
            if (ENTRY.matcher(lines.get(i)).matches()) {
                return i;
            }
        }
        return -1;
    }

    /** The end of a text's header: its first blank line, or the end of what is read for it. */
    private static int headerEnd(List<String> lines) {
        int limit = Math.min(HEADER_LINES, lines.size());
        for (int i = 0; i < limit; i++) {
            if (lines.get(i).isBlank()) {
                return i;
            }
        }
        return limit;
    }

    /**
     * The 0-based line a {@code :document-id:} entry goes at in a text whose header has none: at the
     * end of the header, after its title, author and revision lines and its other attribute entries,
     * or first when the text has no header.
     *
     * @param lines the text
     * @return the index the entry is inserted at
     */
    static int entryPlace(List<String> lines) {
        if (lines.isEmpty() || !(lines.getFirst().startsWith("= ") || lines.getFirst().startsWith(":"))) {
            return 0;
        }
        return Math.min(headerEnd(lines), HEADER_LINES - 1);
    }

    /**
     * The text with its header naming an identity: the entry it has is given the identity, or one is
     * put at the end of the header, or first, with a blank line after it, when the text has no header.
     *
     * @param lines    the text
     * @param identity the identity
     * @return the text naming it
     */
    static List<String> naming(List<String> lines, UUID identity) {
        List<String> named = new ArrayList<>(lines);
        String entry = entry(identity);
        int at = entryLine(lines);
        if (at >= 0) {
            named.set(at, entry);
            return named;
        }
        int place = entryPlace(lines);
        named.add(place, entry);
        if (place == 0 && named.size() > 1 && !named.get(1).isBlank()) {
            named.add(1, "");                                   // a header of its own, apart from what follows
        }
        return named;
    }

    /**
     * The text without a {@code :document-id:} entry in its header, as Copy into This Knowledge Base
     * takes it, since the copy is a document of its own with an identity of its own.
     *
     * @param lines the text
     * @return the text, without the entry
     */
    static List<String> without(List<String> lines) {
        int at = entryLine(lines);
        if (at < 0) {
            return lines;
        }
        List<String> rest = new ArrayList<>(lines);
        rest.remove(at);
        return rest;
    }

    /** @return the attribute entry naming an identity */
    static String entry(UUID identity) {
        return ":" + ATTRIBUTE + ": " + identity;
    }

    // ── Add Document ID ──────────────────────────────────────────────────────

    /** What a person is told once a document is read again under the identity its file names. */
    static final String KNOWN_BY_IT = "The document is known by its document ID from now on, wherever its file is.";

    /** The help of the command that writes the attribute, as KEC settled its words on 2026-11-28. */
    static final String ADD_HELP = "Adds :document-id: to the file's header, so the document keeps its comments when the file is renamed or moved.";

    /**
     * What Add Document ID writes: the document's header, with a {@code :document-id:} entry naming
     * a new identity at its end, as an edit of the header like any other, so it stays pending until
     * Commit or Save records it.
     *
     * @param block    the block whose heading is the header: the document itself
     * @param text     the header's new text
     * @param identity the identity it names
     */
    record Heading(GitDocumentMaterializer.StoredBlock block, String text, UUID identity) { }

    /**
     * The header of a document saved in a file, with a new identity named at its end (decision 5 of
     * {@code plan-2026-11-28-documents-kept-only-here}; KEC, 2026-11-29: a new identity, made at
     * random, and not for a shared document in this step).
     *
     * @param anchor the document's anchor
     * @return the header to write
     * @throws SharedDocuments.Refused why there is nothing to add
     */
    static Heading withNewIdentity(PublicId anchor) {
        String name = DocumentScopes.name(anchor);
        if (!VertexReader.isVertexDocument(anchor)) {
            throw new SharedDocuments.Refused(name + " is stored as prose elements, which have no document ID. Rebuild it from git first.");
        }
        if (SharedDocuments.keptHereOnly(anchor)) {
            throw new SharedDocuments.Refused(name + " is saved only in this knowledge base, so it has its document ID already."
                    + " Move to File… writes it into the file.");
        }
        if (SharedDocuments.shared(anchor)) {
            throw new SharedDocuments.Refused(name + " is shared, so it keeps the identity everyone who syncs this knowledge base has"
                    + " it by. Add Document ID is not offered for a shared document yet.");
        }
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new SharedDocuments.Refused("The knowledge base holds no text of " + name + "."));
        List<String> all = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        Optional<UUID> has = declared(all);
        if (has.isPresent()) {
            throw new SharedDocuments.Refused(name + " has a document ID already: " + has.get() + ".");
        }
        GitDocumentMaterializer.StoredBlock root = document.root();
        if (root == null) {
            throw new SharedDocuments.Refused(name + " has no header to write the document ID in.");
        }
        List<Long> heading = DocumentEditor.headingLines(document, root).orElseGet(() -> root.tree().stream()
                .allMatch(member -> document.line(member).isPresent()) ? root.tree() : List.of());
        List<String> lines = new ArrayList<>(heading.stream().map(nid -> document.line(nid).orElseThrow().text()).toList());
        while (!lines.isEmpty() && lines.getLast().isBlank()) {
            lines.removeLast();
        }
        if (lines.isEmpty() || !(lines.getFirst().startsWith("= ") || lines.getFirst().startsWith(":"))) {
            throw new SharedDocuments.Refused(name + " has no header to write the document ID in. Give it a title first.");
        }
        UUID identity = UUID.randomUUID();
        return new Heading(root, String.join("\n", naming(lines, identity)), identity);
    }

    // ── the attribute in a file ──────────────────────────────────────────────

    /**
     * The identity a file's header names: as committed at HEAD in a git working tree, and as the
     * file stands in a folder without git. A file whose working copy names none is taken to name
     * none, without reading git.
     *
     * @param root the working tree or folder
     * @param path the file's path in it
     * @return the identity, or empty when it names none
     */
    static Optional<UUID> declaredIn(Path root, String path) {
        Path file = root.resolve(path);
        List<String> working;
        try {
            working = Files.isRegularFile(file) ? head(file) : List.of();
        } catch (IOException unread) {
            working = List.of();
        }
        if (declared(working).isEmpty()) {
            return Optional.empty();
        }
        if (GitRepo.findRoot(root).isEmpty()) {
            return declared(working);
        }
        try (GitRepo repo = GitRepo.open(GitRepo.findRoot(root).get())) {
            Path relative = repo.repoRoot().relativize(file.toAbsolutePath().normalize());
            return declared(repo.headLines(relative));
        } catch (IOException notCommitted) {
            return Optional.empty();                            // not in HEAD: known by its path until it is committed
        }
    }

    /** A file's first lines, enough for its header. */
    private static List<String> head(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while (lines.size() < HEADER_LINES && (line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (java.nio.charset.MalformedInputException notText) {
            return List.of();
        }
        return lines;
    }

    // ── the key a file is read under ─────────────────────────────────────────

    /**
     * How a file is identified in the knowledge base.
     *
     * @param key      the key its pattern, root vertex, blocks and source are named by
     * @param module   its own module when its header names its identity; {@code null} for the module its folder and path give
     * @param declared the identity its header names, when it names one
     * @param replaces the root vertex of the copy the knowledge base holds under the file's folder and path, read in
     *                 before the attribute was added, to drop before the file is read again; {@code null} when none
     */
    record Keyed(String key, ConceptFacade module, Optional<UUID> declared, PublicId replaces) {

        /** @return the root vertex the key names */
        PublicId root() {
            return rootOf(key);
        }
    }

    /**
     * The key a file is read under. A header that names an identity gives {@code document:<identity>}
     * and a module of that public id, named by the folder and path as any document's own module is.
     * A copy the knowledge base holds under the folder and path, read before the attribute was added,
     * is dropped and read again under the identity, unless it is shared or an edit of it is pending:
     * a shared document keeps the identity everyone who syncs has it by (KEC, 2026-11-29), and a
     * pending edit is never dropped, so those keep the key of their folder and path.
     *
     * @param component the working tree's or folder's name
     * @param path      the file's path in it
     * @param declared  the identity the file's header names
     * @return the key, and what it replaces
     */
    static Keyed keyed(String component, String path, Optional<UUID> declared) {
        String pathKey = GitIdentityAdapter.raw().document(component, path).key();
        if (declared.isEmpty()) {
            return new Keyed(pathKey, null, declared, null);
        }
        PublicId before = rootOf(pathKey);
        PublicId replaces = null;
        if (VertexReader.isVertexDocument(before)) {
            Residence residence = EntityBoundaries.residenceOf(DocumentScopes.rootNid(before));
            if (!residence.savedInFile() || DocumentEditor.pending(before).isPresent()) {
                LOG.info("{}/{} names the document ID {}, and it keeps the identity of its folder and path while it is {}", component, path,
                        declared.get(), residence.reach() == Reach.SHARED ? "shared" : !residence.savedInFile() ? "not saved in a file" : "being edited");
                return new Keyed(pathKey, null, Optional.empty(), null);
            }
            replaces = before;
        }
        ConceptFacade module = EntityProxy.Concept.make(DocumentModules.component(component, path), declared.get());
        return new Keyed(VertexMaterializer.keptHereKey(declared.get()), module, declared, replaces);
    }

    /**
     * Reads a document in again under the identity its file now names, once the Commit or Save that
     * wrote {@code :document-id:} into the file has settled the edit: the knowledge base's copy,
     * read under the file's folder and path, is dropped and the file read again, so the document is
     * known by its identity at once (KEC, 2026-11-29). Nothing is done for a file that names no
     * identity, a document already read under it, a shared one, or one with an edit still pending.
     *
     * @param anchor the document's anchor, as read under its folder and path
     * @param root   the working tree or folder that holds its file
     * @param path   the file's path in it
     * @param author the person Komet opens as, whom a file in a folder without git is read under
     * @return the document's anchor now
     * @throws IOException when the file or its repository cannot be read
     */
    static PublicId readAgain(PublicId anchor, Path root, String path, ConceptFacade author) throws IOException {
        Optional<UUID> declared = declaredIn(root, path);
        if (declared.isEmpty() || !VertexReader.isVertexDocument(anchor)) {
            return anchor;
        }
        PublicId own = rootOf(VertexMaterializer.keptHereKey(declared.get()));
        if (own.equals(anchor) || DocumentEditor.pending(anchor).isPresent()
                || !EntityBoundaries.savedInFile(DocumentScopes.rootNid(anchor))) {
            return anchor;
        }
        Path file = root.resolve(path);
        Optional<Path> repository = GitRepo.findRoot(root);
        GitDocumentMaterializer.Result read = repository.isPresent()
                ? GitDocumentMaterializer.materialize(repository.get(), file, true)
                : VertexMaterializer.materializeVersion(root, Path.of(path), author);
        if (!read.anchor().equals(anchor)) {
            REPLACED.putIfAbsent(anchor, read.anchor());
            DocumentFiles.remember(read.anchor(), repository.orElse(root), repository.map(r -> r.relativize(file.toAbsolutePath().normalize())
                    .toString().replace('\\', '/')).orElse(path), Files.readAllLines(file, StandardCharsets.UTF_8));
        }
        return read.anchor();
    }

    /** The root vertex a key names. */
    static PublicId rootOf(String key) {
        return PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex:" + key + ":document"));
    }

    /**
     * Drops the copy a file had under its folder and path, before it is read again under its
     * identity, and remembers which anchor took its place.
     *
     * @param keyed how the file is identified
     */
    static void replace(Keyed keyed) {
        if (keyed.replaces() == null) {
            return;
        }
        DocumentScopes.dropForRebuild(keyed.replaces());
        REPLACED.put(keyed.replaces(), keyed.root());
        LOG.info("Dropped the copy of the document known by its folder and path ({}); it is read again under its document ID {}",
                keyed.replaces().idString(), keyed.declared().map(UUID::toString).orElse(""));
    }

    /**
     * The anchor a document was read in again under, when its file was given a document ID.
     *
     * @param anchor the anchor it had
     * @return the anchor it has now, when it was replaced
     */
    static Optional<PublicId> replacedBy(PublicId anchor) {
        PublicId now = REPLACED.get(anchor);
        while (now != null && REPLACED.containsKey(now)) {
            now = REPLACED.get(now);
        }
        return Optional.ofNullable(now);
    }

    /**
     * Refuses to read a file under an identity the knowledge base already holds for something else:
     * a document saved only in this knowledge base, or another file that names the same identity.
     * A document of the identity whose recorded file is gone, or no longer names it, is this file
     * renamed or moved, and is read on as this file.
     *
     * @param keyed the file's key
     * @param file  the file, absolute
     * @throws IOException why it is not read
     */
    static void requireOwn(Keyed keyed, Path file) throws IOException {
        if (keyed.declared().isEmpty() || !VertexReader.isVertexDocument(keyed.root())) {
            return;
        }
        PublicId anchor = keyed.root();
        if (SharedDocuments.keptHereOnly(anchor)) {
            throw new IOException(file.getFileName() + " names the document ID " + keyed.declared().get() + ", which "
                    + DocumentScopes.name(anchor) + " has, and that document is saved only in this knowledge base. "
                    + "Move it to a file with More › Move to File… instead, or remove the :" + ATTRIBUTE + ": line from this file.");
        }
        Optional<Path> otherRoot = DocumentFiles.rootOf(anchor);
        Optional<String> otherPath = GitDocumentMaterializer.recordedPath(anchor);
        if (otherRoot.isEmpty() || otherPath.isEmpty()) {
            return;
        }
        Path other = otherRoot.get().resolve(otherPath.get()).toAbsolutePath().normalize();
        if (other.equals(file.toAbsolutePath().normalize()) || !Files.isRegularFile(other)) {
            return;
        }
        if (declaredIn(otherRoot.get(), otherPath.get()).equals(keyed.declared())) {
            throw new IOException(file.getFileName() + " and " + other + " both name the document ID " + keyed.declared().get()
                    + ", so Komet cannot tell which is the document. Remove the :" + ATTRIBUTE + ": line from the copy.");
        }
    }

    /**
     * The module a document's STAMPs are written under: its own when its header names its identity.
     *
     * @param stamp the STAMP its folder and path give
     * @param keyed how the file is identified
     * @return the STAMP to write under
     */
    static GitStampTerms.GitStamp underOwnModule(GitStampTerms.GitStamp stamp, Keyed keyed) {
        return keyed.module() == null ? stamp
                : new GitStampTerms.GitStamp(stamp.stamp(), stamp.state(), stamp.time(), stamp.author(), keyed.module(), stamp.path());
    }
}
