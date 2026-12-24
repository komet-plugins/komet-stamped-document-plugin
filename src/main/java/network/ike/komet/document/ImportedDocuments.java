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

import dev.ikm.komet.layout.storage.KlFileImportProvider;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.terms.EntityProxy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Importing IKE Documents from a file: one {@code .adoc} file, or the zip of a library of them, the
 * artifact a documents repository releases (stage 2 of
 * {@code plan-2026-12-23-documents-as-an-artifact}; decisions 6 to 9, settled by KEC on 2026-12-23).
 *
 * <p>An imported document keeps the identity its file names with {@code :document-id:}. It is
 * written as a document saved only in this knowledge base, a local document, under that identity
 * and not under a new one as <em>Copy into This Knowledge Base</em> gives. So a set of answers that
 * names a questionnaire's document by its identity still names it in every knowledge base the two
 * are imported into, and a second import finds the document it is a later text of.
 *
 * <p>A second import of a document whose text differs is a new version of that document: the
 * difference is read as an edit, as a file changed outside Komet is read, and saved. The text the
 * document had stays in its history. Nothing the knowledge base has is changed before the one
 * question of {@link Plan#changed()} is answered with yes.
 *
 * <p>A file whose header names no identity is refused. A copy of one's own is made with
 * <em>Copy into This Knowledge Base</em>.
 *
 * <p>After the text, the import writes what the blocks state for the kinds that say so
 * ({@link StructuredBlockKind#writeOnImport}): a complex concept and its specification, unpublished,
 * as <em>Propose</em> writes them.
 */
final class ImportedDocuments {

    private static final Logger LOG = LoggerFactory.getLogger(ImportedDocuments.class);

    /** The file name ending of an IKE Document. */
    static final String ADOC = ".adoc";

    /** The manifest of a library of documents in its zip: {@code META-INF/ike/<group>/<artifact>/manifest.yaml}. */
    private static final Pattern LIBRARY_MANIFEST = Pattern.compile("META-INF/ike/[^/]+/[^/]+/manifest\\.yaml");

    /** A document's title line. */
    private static final Pattern TITLE = Pattern.compile("^=[ \\t]+(.*\\S)[ \\t]*$");

    /** A text larger than this is not a document a person wrote, and is not read. */
    private static final long LARGEST_DOCUMENT = 8L * 1024 * 1024;

    /** The refusal in a knowledge base kept only in memory. */
    /** {@link #MEMORY_ONLY} in one short line. */
    static final String MEMORY_ONLY_BRIEF = "Nothing was imported: this knowledge base is kept only in memory.";

    static final String MEMORY_ONLY = "Nothing was imported. This knowledge base is kept only in memory, so the documents would be lost"
            + " when Komet quits. Open a knowledge base that is saved in a folder, and import there.";

    private ImportedDocuments() {
    }

    // ── what a file has ───────────────────────────────────────────────────────

    /**
     * One document as its file has it.
     *
     * @param name  its file name, the path it records, where a later move to a file would start
     * @param where where it was read from, for a message: the file's name, or its path in the zip
     * @param lines its lines
     */
    record Source(String name, String where, List<String> lines) {

        /** Copies the lines. */
        Source {
            lines = List.copyOf(lines);
        }

        /** @return the title its title line gives, or its file name without the ending */
        String title() {
            for (String line : lines) {
                if (line.isBlank()) {
                    continue;
                }
                Matcher titled = TITLE.matcher(line);
                if (titled.matches() && !line.startsWith("==")) {
                    return titled.group(1).replaceAll("\\s+", " ");
                }
                break;                                              // the title is the first line with text, or there is none
            }
            return name.toLowerCase(Locale.ROOT).endsWith(ADOC) ? name.substring(0, name.length() - ADOC.length()) : name;
        }
    }

    /**
     * Whether a file is one this import reads: an {@code .adoc} file, or the zip of a library.
     *
     * @param file the file
     * @return whether it is
     */
    static boolean reads(Path file) {
        String name = String.valueOf(file.getFileName()).toLowerCase(Locale.ROOT);
        if (name.endsWith(ADOC)) {
            return Files.isRegularFile(file);
        }
        if (!name.endsWith(".zip") || !Files.isRegularFile(file)) {
            return false;
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                if (LIBRARY_MANIFEST.matcher(entries.nextElement().getName()).matches()) {
                    return true;
                }
            }
            return false;
        } catch (IOException notAZip) {
            return false;
        }
    }

    /**
     * Reads the documents of a file: the one document of an {@code .adoc} file, or every
     * {@code .adoc} entry of a library's zip but those under {@code META-INF}, in the order of
     * their paths.
     *
     * @param file the file
     * @return the documents, none when a zip has none
     * @throws IOException when the file cannot be read, or a document in it is too large to be one
     */
    static List<Source> sources(Path file) throws IOException {
        String name = String.valueOf(file.getFileName());
        if (name.toLowerCase(Locale.ROOT).endsWith(ADOC)) {
            if (Files.size(file) > LARGEST_DOCUMENT) {
                throw new IOException(name + " is too large to be an IKE Document");
            }
            return List.of(new Source(name, name, lines(Files.readAllBytes(file))));
        }
        List<Source> sources = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<? extends ZipEntry> entries = zip.stream()
                    .filter(entry -> !entry.isDirectory() && entry.getName().toLowerCase(Locale.ROOT).endsWith(ADOC)
                            && !entry.getName().startsWith("META-INF/"))
                    .sorted(Comparator.comparing(ZipEntry::getName)).toList();
            for (ZipEntry entry : entries) {
                String path = entry.getName();
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] bytes = in.readNBytes((int) LARGEST_DOCUMENT + 1);
                    if (bytes.length > LARGEST_DOCUMENT) {
                        throw new IOException(path + " in " + name + " is too large to be an IKE Document");
                    }
                    sources.add(new Source(path.substring(path.lastIndexOf('/') + 1), path, lines(bytes)));
                }
            }
        }
        return sources;
    }

    /** A text's lines: UTF-8, without a byte order mark, whatever ends its lines. */
    private static List<String> lines(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        return text.lines().toList();
    }

    // ── what importing would do ───────────────────────────────────────────────

    /** How a document of a file stands to this knowledge base. */
    enum State {
        /** The knowledge base has no document of its identity: it is written. */
        NEW,
        /** The knowledge base has the document with this text: nothing of its text is written. */
        SAME,
        /** The knowledge base has the document with other text: the file's text is saved as a new version, after a yes. */
        CHANGED,
        /** It is not imported; {@link Item#reason} says why. */
        REFUSED
    }

    /**
     * One document of the file, with what importing it would do.
     *
     * @param source   the document as the file has it
     * @param title    its title
     * @param identity the identity its header names, or null when it names none
     * @param state    how it stands to this knowledge base
     * @param anchor   the anchor of the document the knowledge base has of that identity, or null
     * @param reason   why it is refused, a sentence that begins with its name; empty unless refused
     * @param why      the same in a few words that follow "was not imported: ", for a line as short as a
     *                 toast shows; empty unless refused
     */
    record Item(Source source, String title, UUID identity, State state, PublicId anchor, String reason, String why) {

        static Item refused(Source source, UUID identity, String why, String reason) {
            return new Item(source, source.title(), identity, State.REFUSED, null, reason, why);
        }
    }

    /**
     * What importing a file would do. Nothing is written by making it.
     *
     * @param file  the file's name
     * @param items its documents, in the order they were read
     */
    record Plan(String file, List<Item> items) {

        /** Copies the items. */
        Plan {
            items = List.copyOf(items);
        }

        /** @return the documents in a state */
        List<Item> in(State state) {
            return items.stream().filter(item -> item.state() == state).toList();
        }

        /** @return the documents the knowledge base has with other text, which a yes saves a new version of */
        List<Item> changed() {
            return in(State.CHANGED);
        }

        /** @return whether no document of the file can be imported or is here already */
        boolean nothingToImport() {
            return items.stream().allMatch(item -> item.state() == State.REFUSED);
        }
    }

    /**
     * Reads what importing a file's documents would do.
     *
     * @param file    the file's name, for the report
     * @param sources its documents
     * @return the plan
     */
    static Plan plan(String file, List<Source> sources) {
        Map<UUID, List<Source>> byIdentity = new HashMap<>();
        Map<Source, UUID> identities = new LinkedHashMap<>();
        for (Source source : sources) {
            Optional<UUID> declared = DocumentIdentity.declared(source.lines());
            identities.put(source, declared.orElse(null));
            declared.ifPresent(identity -> byIdentity.computeIfAbsent(identity, _ -> new ArrayList<>()).add(source));
        }
        List<Item> items = new ArrayList<>();
        for (Source source : sources) {
            UUID identity = identities.get(source);
            String name = "“" + source.title() + "” (" + source.where() + ")";
            if (identity == null) {
                boolean none = DocumentIdentity.entryLine(source.lines()) < 0;
                items.add(Item.refused(source, null, none ? "it has no document ID" : "its document ID is not a UUID", name + (none
                        ? " has no :" + DocumentIdentity.ATTRIBUTE + ": line in its header, so Komet cannot tell which document it is."
                        : " has a :" + DocumentIdentity.ATTRIBUTE + ": line that names no UUID, so Komet cannot tell which document it is.")
                        + " For a copy of your own, open the file and choose More › Copy into This Knowledge Base."));
                continue;
            }
            List<Source> sharing = byIdentity.get(identity);
            if (sharing.size() > 1) {
                Source other = sharing.stream().filter(s -> s != source).findFirst().orElseThrow();
                items.add(Item.refused(source, identity, "another document of the file has its document ID",
                        name + " and " + other.where() + " name one document ID, " + identity
                        + ", so Komet cannot tell which is the document."));
                continue;
            }
            items.add(standing(source, identity, name));
        }
        return new Plan(file, items);
    }

    /** How a document with an identity stands to this knowledge base. */
    private static Item standing(Source source, UUID identity, String name) {
        Optional<DocumentIdentity.Found> found = DocumentIdentity.found(identity);
        if (found.isPresent() && !found.get().absent().isEmpty()) {
            return Item.refused(source, identity, "the document is in the Trash", name + " is not imported: " + found.get().absent()
                    + " of this knowledge base. Put it back from the Trash, or empty the Trash, and import again.");
        }
        // A document that was deleted from here leaves its public id behind, with nothing under it: it is new again.
        if (found.isEmpty() || GitDocumentMaterializer.load(found.get().anchor(), true).isEmpty()) {
            if (somethingElse(identity)) {
                return Item.refused(source, identity, "its document ID is the id of something else here", name + " names the document ID " + identity
                        + ", which is the id of something else in this knowledge base and not of a document.");
            }
            return new Item(source, source.title(), identity, State.NEW, null, "", "");
        }
        PublicId anchor = found.get().anchor();
        if (!SharedDocuments.keptHereOnly(anchor)) {
            return Item.refused(source, identity, "this knowledge base reads the document from a file",
                    name + " is not imported: this knowledge base reads that document from "
                    + (found.get().path().isEmpty() ? "a file" : "the file " + found.get().path())
                    + ", and its file is its record. Change the file instead.");
        }
        if (DocumentEditor.pending(anchor).isPresent()) {
            return Item.refused(source, identity, "the document has an edit here that is not saved",
                    name + " is not imported: the document has an edit here that is neither saved nor"
                    + " discarded. Save or discard it on its card, and import again.");
        }
        List<String> here = GitDocumentExporter.export(anchor, false).map(GitDocumentExporter.Exported::lines).orElse(List.of());
        return new Item(source, source.title(), identity, here.equals(source.lines()) ? State.SAME : State.CHANGED, anchor, "", "");
    }

    /**
     * Whether an identity is the id of something in this knowledge base that is not a document's own
     * module. A document saved only here is written under a module of that id, a kind of Local module,
     * and a document deleted from here may leave that module behind; any other concept, pattern or
     * semantic of the id would become the module of the imported document, which it is not.
     */
    private static boolean somethingElse(UUID identity) {
        PublicId id = PublicIds.of(identity);
        if (GitStampVocabulary.entityAbsent(EntityProxy.Concept.make("", id))) {
            return false;
        }
        return ModuleResidence.resolve(EntityService.get().nidForPublicId(id)).residence() != Residence.LOCAL;
    }

    // ── importing ─────────────────────────────────────────────────────────────

    /** What was done with a document. */
    enum Did {
        /** Written as a new document. */
        IMPORTED,
        /** The file's text was saved as a new version of the document the knowledge base had. */
        VERSIONED,
        /** The knowledge base had the document with this text. */
        ALREADY,
        /** Not imported, or not changed; {@link Done#reason} says why. */
        NOT
    }

    /**
     * What an import wrote of what one block states.
     *
     * @param kind   the name of the block's kind, as "complex concept"
     * @param stated what the kind said of it
     */
    record BlockStated(String kind, StructuredBlockKind.Stated stated) { }

    /**
     * One document after the import.
     *
     * @param item   the document
     * @param did    what was done
     * @param anchor the document's anchor in this knowledge base, or null when it has none
     * @param reason why nothing was done, a sentence; empty otherwise
     * @param stated what its blocks state that the import wrote, had already, or could not write
     */
    record Done(Item item, Did did, PublicId anchor, String reason, List<BlockStated> stated) {

        /** Copies what was stated. */
        Done {
            stated = List.copyOf(stated);
        }
    }

    /**
     * How an import went.
     *
     * @param plan what was to be done
     * @param each every document of the file, in the plan's order
     */
    record Imported(Plan plan, List<Done> each) {

        /** Copies the documents. */
        Imported {
            each = List.copyOf(each);
        }

        /** @return how many documents something was done with in a way */
        int count(Did did) {
            return (int) each.stream().filter(done -> done.did() == did).count();
        }

        /** @return every document's blocks' statements together */
        List<BlockStated> stated() {
            return each.stream().flatMap(done -> done.stated().stream()).toList();
        }

        /** @return whether every document of the file is in the knowledge base as the file has it, with what its blocks state */
        boolean complete() {
            return count(Did.NOT) == 0 && stated().stream().allMatch(block -> block.stated().stands());
        }
    }

    /**
     * Imports the documents of a plan, as the person: the new ones are written, those with other
     * text get a new version, and the blocks of both, and of the ones already here, have what they
     * state written where their kind says an import writes it.
     *
     * @param plan what to do, with the yes to its question given when it has documents to change
     * @param view the view the knowledge base is read under
     * @param edit the edit coordinate of the person, who is the author of what is written
     * @return what was done
     * @throws KeptHereDocuments.Refused in a knowledge base kept only in memory
     */
    static Imported run(Plan plan, ViewCalculator view, EditCoordinate edit) {
        return run(plan, view, edit, PrimitiveData.get().memoryOnly());
    }

    /** As {@link #run(Plan, ViewCalculator, EditCoordinate)}, with whether the knowledge base is kept only in memory given. */
    static synchronized Imported run(Plan plan, ViewCalculator view, EditCoordinate edit, boolean memoryOnly) {
        if (memoryOnly) {
            throw new KeptHereDocuments.Refused(MEMORY_ONLY);
        }
        List<Done> each = new ArrayList<>();
        for (Item item : plan.items()) {
            try {
                each.add(switch (item.state()) {
                    case NEW -> written(item, view, edit);
                    case SAME -> new Done(item, Did.ALREADY, item.anchor(), "", stated(item.anchor(), Map.of(), view, edit));
                    case CHANGED -> versioned(item, view, edit);
                    case REFUSED -> new Done(item, Did.NOT, null, item.reason(), List.of());
                });
            } catch (RuntimeException failed) {
                LOG.warn("Importing {} failed", item.source().where(), failed);
                each.add(new Done(item, Did.NOT, item.anchor(), "“" + item.title() + "” (" + item.source().where() + ") was not imported: "
                        + failed.getMessage(), List.of()));
            }
        }
        Imported imported = new Imported(plan, each);
        each.forEach(done -> LOG.info("Import of {}: {} {}{}", plan.file(), done.did(), done.item().source().where(),
                done.reason().isEmpty() ? "" : " (" + done.reason() + ")"));
        return imported;
    }

    /** Writes a document the knowledge base has none of, under the identity its file names. */
    private static Done written(Item item, ViewCalculator view, EditCoordinate edit) {
        GitDocumentMaterializer.Result written = VertexMaterializer.writeHere(item.identity(), item.title(), item.source().name(),
                item.source().lines(), _ -> null, EntityProxy.Concept.make(edit.getAuthorNidForChanges()), System.currentTimeMillis());
        return new Done(item, Did.IMPORTED, written.anchor(), "", stated(written.anchor(), Map.of(), view, edit));
    }

    /** Saves the file's text as a new version of the document the knowledge base has. */
    private static Done versioned(Item item, ViewCalculator view, EditCoordinate edit) {
        PublicId anchor = item.anchor();
        String name = "“" + item.title() + "” (" + item.source().where() + ")";
        Map<Long, String> before = structured(anchor, false);
        WorkingTreeEdit.Read read = WorkingTreeEdit.read(anchor, item.source().lines(), edit);
        return switch (read.outcome()) {
            case SAME -> new Done(item, Did.ALREADY, anchor, "", stated(anchor, Map.of(), view, edit));
            case PENDING -> new Done(item, Did.NOT, anchor, name + " was not changed: the document has an edit here that is neither"
                    + " saved nor discarded. Save or discard it on its card, and import again.", List.of());
            case UNREAD -> new Done(item, Did.NOT, anchor, name + " was not changed: Komet cannot write its new text as an edit of the"
                    + " document it has (" + read.reason() + "). The document is as it was.", List.of());
            case READ -> {
                List<BlockStated> stated = stated(anchor, before, view, edit);
                DocumentFiles.saveHere(anchor);
                yield new Done(item, Did.VERSIONED, anchor, "", stated);
            }
        };
    }

    /** The text of each structured block of a document, by the block's nid. */
    private static Map<Long, String> structured(PublicId anchor, boolean pending) {
        Map<Long, String> texts = new LinkedHashMap<>();
        GitDocumentMaterializer.load(anchor, pending).ifPresent(document -> new DocumentOutline(document).nodes().forEach(node -> {
            if (StructuredBlocks.kindOf(node.block()).isPresent()) {
                texts.put(node.block().nid(), String.join("\n", StructuredBlocks.source(document, node.block()).lines()));
            }
        }));
        return texts;
    }

    /**
     * Writes what the blocks of a document state, for the kinds an import writes for.
     *
     * @param anchor the document's anchor
     * @param before the text each structured block had before this import, by its nid; a block not in it is new
     * @return what each such block's kind said of it, in document order
     */
    private static List<BlockStated> stated(PublicId anchor, Map<Long, String> before, ViewCalculator view, EditCoordinate edit) {
        List<BlockStated> stated = new ArrayList<>();
        Optional<GitDocumentMaterializer.StoredDocument> loaded = GitDocumentMaterializer.load(anchor, true);
        if (loaded.isEmpty()) {
            return stated;
        }
        GitDocumentMaterializer.StoredDocument document = loaded.get();
        for (DocumentOutline.Node node : new DocumentOutline(document).nodes()) {
            Optional<StructuredBlockKind> kind = StructuredBlocks.kindOf(node.block());
            if (kind.isEmpty()) {
                continue;
            }
            try {
                kind.get().writeOnImport(StructuredBlocks.source(document, node.block()), node.block().nid(),
                        Optional.ofNullable(before.get(node.block().nid())), view, edit)
                        .ifPresent(said -> stated.add(new BlockStated(kind.get().name(), said)));
            } catch (RuntimeException failed) {
                LOG.warn("Writing what a {} block of {} states failed", kind.get().name(), anchor, failed);
                stated.add(new BlockStated(kind.get().name(), new StructuredBlockKind.Stated(false, false,
                        "What a " + kind.get().name() + " block states was not written: " + failed.getMessage())));
            }
        }
        return stated;
    }

    // ── the words for the person ──────────────────────────────────────────────

    /**
     * The one question before an import changes documents the knowledge base has.
     *
     * @param plan the plan
     * @return the question; empty when the plan changes no document that is here
     */
    static Optional<KlFileImportProvider.Question> question(Plan plan) {
        List<Item> changed = plan.changed();
        if (changed.isEmpty()) {
            return Optional.empty();
        }
        boolean one = changed.size() == 1;
        String header = one
                ? "This knowledge base already has “" + changed.getFirst().title() + "”, with other text. Save the file's text as a new version of it?"
                : "This knowledge base already has " + changed.size() + " of these documents, with other text. Save the file's text as a new"
                + " version of each?";
        StringBuilder detail = new StringBuilder();
        if (!one) {
            int listed = Math.min(changed.size(), 8);
            for (int i = 0; i < listed; i++) {
                detail.append("• ").append(changed.get(i).title()).append('\n');
            }
            if (changed.size() > listed) {
                detail.append("• and ").append(changed.size() - listed).append(" more\n");
            }
            detail.append('\n');
        }
        detail.append(one ? "The text it has now stays in its history." : "The text each has now stays in its history.");
        int fresh = plan.in(State.NEW).size();
        if (fresh > 0) {
            detail.append('\n').append(counted(fresh, "document that is new here is", "documents that are new here are")).append(" imported with ")
                    .append(one ? "it" : "them").append('.');
        }
        detail.append("\nCancel imports nothing.");
        return Optional.of(new KlFileImportProvider.Question(header, detail.toString(), one ? "Save New Version" : "Save New Versions"));
    }

    /**
     * Why nothing of a file is imported, when nothing can be.
     *
     * @param plan the plan
     * @return the sentences for the person, or empty when a document can be imported or is here already
     */
    static Optional<String> refusal(Plan plan) {
        if (plan.items().isEmpty()) {
            return Optional.of("Nothing was imported: " + plan.file() + " has no IKE Document in it.");
        }
        if (!plan.nothingToImport()) {
            return Optional.empty();
        }
        return Optional.of("Nothing was imported from " + plan.file() + ". " + reasons(plan.in(State.REFUSED).stream().map(Item::reason).toList()));
    }

    /** Where the full account of an import is, said at the end of a short line that leaves something out. */
    static final String MORE = "Warnings and Errors has ";

    /**
     * Why nothing of a file is imported, in one short line; the reasons themselves are in {@link #refusal}.
     *
     * @param plan the plan
     * @return the line, or empty when something can be imported
     */
    static Optional<String> refusalBrief(Plan plan) {
        if (plan.items().isEmpty()) {
            return refusal(plan);
        }
        if (!plan.nothingToImport()) {
            return Optional.empty();
        }
        List<Item> refused = plan.in(State.REFUSED);
        return Optional.of(refused.size() == 1
                ? "Nothing was imported from " + plan.file() + ": " + refused.getFirst().why() + ". " + MORE + "more."
                : "Nothing was imported from " + plan.file() + ". " + MORE + "the reasons.");
    }

    /**
     * What an import did, in one short line: how many documents, how many statements of their blocks,
     * and whether anything was left undone. The line is shown as the import ends; {@link #report} is the
     * full account.
     *
     * @param imported the import
     * @return the line
     */
    static String brief(Imported imported) {
        int fresh = imported.count(Did.IMPORTED);
        int versioned = imported.count(Did.VERSIONED);
        int already = imported.count(Did.ALREADY);
        int not = imported.count(Did.NOT);
        Map<String, Integer> wrote = new LinkedHashMap<>();
        int lacking = 0;
        for (BlockStated block : imported.stated()) {
            if (block.stated().wrote()) {
                wrote.merge(block.kind(), 1, Integer::sum);
            } else if (!block.stated().stands()) {
                lacking++;
            }
        }
        StringBuilder brief = new StringBuilder();
        if (fresh + versioned == 0) {
            brief.append(already == 0 ? "Nothing was imported from " + imported.plan().file() + "."
                    : "Nothing was written: this knowledge base already has " + (already == 1 ? "the document" : "the " + already + " documents")
                    + " with this text.");
        } else {
            List<String> parts = new ArrayList<>();
            if (fresh > 0) {
                parts.add(counted(fresh, "document", "documents"));
            }
            if (versioned > 0) {
                parts.add(counted(versioned, "new version", "new versions"));
            }
            brief.append("Imported ").append(String.join(" and ", parts)).append('.');
        }
        if (!wrote.isEmpty()) {
            int all = wrote.values().stream().mapToInt(Integer::intValue).sum();
            brief.append(' ').append(kinds(wrote)).append(all == 1 ? " was" : " were").append(" written, unpublished.");
        }
        if (not + lacking > 0) {
            brief.append(' ').append(MORE).append("what was not done.");
        }
        return brief.toString();
    }

    /**
     * What an import did, in sentences for the person.
     *
     * @param imported the import
     * @return the report
     */
    static String report(Imported imported) {
        int fresh = imported.count(Did.IMPORTED);
        int versioned = imported.count(Did.VERSIONED);
        int already = imported.count(Did.ALREADY);
        List<String> not = imported.each().stream().filter(done -> done.did() == Did.NOT).map(Done::reason).toList();
        StringBuilder report = new StringBuilder();
        if (fresh + versioned == 0) {
            report.append(already == 0 ? "Nothing was imported from " + imported.plan().file() + "."
                    : "Nothing was written: this knowledge base already has " + (already == 1 ? "the document" : "the " + already + " documents")
                    + " of " + imported.plan().file() + " with this text.");
        } else {
            List<String> parts = new ArrayList<>();
            if (fresh > 0) {
                parts.add(counted(fresh, "document", "documents") + (versioned + already > 0 ? " new here" : ""));
            }
            if (versioned > 0) {
                parts.add(counted(versioned, "new version", "new versions") + " of " + (versioned == 1 ? "a document" : "documents")
                        + " this knowledge base had");
            }
            report.append("Imported from ").append(imported.plan().file()).append(": ").append(String.join(", ", parts)).append('.');
            if (already > 0) {
                report.append(' ').append(counted(already, "document was", "documents were")).append(" here already with this text.");
            }
            report.append(fresh + versioned == 1 ? " It is saved only in this knowledge base, and the Documents tray lists it under "
                            : " They are saved only in this knowledge base, and the Documents tray lists them under ")
                    .append(DocumentNavigatorTray.KEPT_GROUP).append('.');
        }
        // what the blocks state: how many of each kind were written, in the order the kinds were met
        Map<String, Integer> wrote = new LinkedHashMap<>();
        Map<String, Integer> lacking = new LinkedHashMap<>();
        List<String> why = new ArrayList<>();
        for (BlockStated block : imported.stated()) {
            if (block.stated().wrote()) {
                wrote.merge(block.kind(), 1, Integer::sum);
            } else if (!block.stated().stands()) {
                lacking.merge(block.kind(), 1, Integer::sum);
                why.add(block.stated().message());
            }
        }
        if (!wrote.isEmpty()) {
            int all = wrote.values().stream().mapToInt(Integer::intValue).sum();
            report.append(' ').append(kinds(wrote)).append(all == 1 ? " was" : " were")
                    .append(" written, unpublished; Unpublished changes lists ").append(all == 1 ? "it." : "them.");
        }
        if (!lacking.isEmpty()) {
            int all = lacking.values().stream().mapToInt(Integer::intValue).sum();
            report.append(' ').append(kinds(lacking)).append(all == 1 ? " was" : " were").append(" not written. ").append(reasons(why));
        }
        if (!not.isEmpty()) {
            report.append(" For ").append(counted(not.size(), "document", "documents")).append(" nothing was done. ").append(reasons(not));
        }
        return report.toString();
    }

    /** The first reasons in full, and how many more there are: the log has each. */
    private static String reasons(List<String> reasons) {
        int told = Math.min(reasons.size(), 3);
        String text = String.join(" ", reasons.subList(0, told));
        return reasons.size() > told ? text + " And " + (reasons.size() - told) + " more, which the log has." : text;
    }

    /** Counts by kind, as "4 complex concepts and 1 decision tree". */
    private static String kinds(Map<String, Integer> counts) {
        List<String> parts = new ArrayList<>();
        counts.forEach((kind, n) -> parts.add(counted(n, kind, kind + "s")));
        return parts.size() < 2 ? String.join("", parts)
                : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.getLast();
    }

    private static String counted(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
