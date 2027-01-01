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
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.SemanticEntity;
import network.ike.komet.document.LocalConcepts;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The structured block kinds the surface knows, by style (IKE-Network/ike-issues#1312): the kinds
 * the module path provides, plus any a host or a test registers. A block is structured when it is
 * a listing block whose style a registered kind names; any other block renders and edits as it
 * always has.
 */
public final class StructuredBlocks {

    private static final Map<String, StructuredBlockKind> REGISTERED = new ConcurrentHashMap<>();
    private static volatile List<StructuredBlockKind> provided;

    private StructuredBlocks() {
    }

    /**
     * Registers a kind beside the provided ones; a registered kind wins over a provided kind of
     * the same style.
     *
     * @param kind the kind
     */
    public static void register(StructuredBlockKind kind) {
        REGISTERED.put(key(kind.style()), kind);
    }

    /**
     * Removes a registered kind.
     *
     * @param style the kind's style
     */
    public static void unregister(String style) {
        REGISTERED.remove(key(style));
    }

    private static String key(String style) {
        return style.strip().toLowerCase(Locale.ROOT);
    }

    private static List<StructuredBlockKind> provided() {
        List<StructuredBlockKind> kinds = provided;
        if (kinds == null) {
            List<StructuredBlockKind> loaded = new ArrayList<>();
            ServiceLoader.load(StructuredBlockKind.class, StructuredBlocks.class.getClassLoader())
                    .stream().forEach(provider -> loaded.add(provider.get()));
            kinds = List.copyOf(loaded);
            provided = kinds;
        }
        return kinds;
    }

    /**
     * The style of a block's attribute line: its first positional attribute, without a leading
     * role or id shorthand. {@code [anf,type=performance]} has style {@code anf};
     * {@code [source,java]} has style {@code source}.
     *
     * @param parameters the block's attribute line, verbatim
     * @return the style, or empty when the line names none
     */
    public static Optional<String> style(String parameters) {
        if (parameters == null) {
            return Optional.empty();
        }
        String line = parameters.strip();
        if (!line.startsWith("[") || !line.endsWith("]")) {
            return Optional.empty();
        }
        String first = line.substring(1, line.length() - 1).split(",", 2)[0].strip();
        int shorthand = first.indexOf('.') >= 0 ? first.indexOf('.') : -1;
        int id = first.indexOf('#');
        int cut = shorthand < 0 ? id : id < 0 ? shorthand : Math.min(shorthand, id);
        if (cut >= 0) {
            first = first.substring(0, cut);
        }
        if (first.isEmpty() || first.contains("=") || first.startsWith("\"")) {
            return Optional.empty();
        }
        return Optional.of(first);
    }

    /**
     * Every kind the surface knows, for the Insert menu: the registered kinds, then the provided
     * ones a registered kind of the same style has not replaced, in the order they are provided.
     *
     * @return the kinds
     */
    public static List<StructuredBlockKind> kinds() {
        List<StructuredBlockKind> kinds = new ArrayList<>(REGISTERED.values());
        for (StructuredBlockKind kind : provided()) {
            if (!REGISTERED.containsKey(key(kind.style()))) {
                kinds.add(kind);
            }
        }
        return List.copyOf(kinds);
    }

    /**
     * The kind of a block, when it is structured: a listing block whose style a kind names.
     *
     * @param block the block
     * @return the kind
     */
    public static Optional<StructuredBlockKind> kindOf(StoredBlock block) {
        // a listing, ----, or an open block, --, the form the ANF blocks of the lab documents take; a diagram, [graphviz] over ----
        if (block == null || (block.kind() != Block.Kind.LISTING && block.kind() != Block.Kind.OPEN && block.kind() != Block.Kind.DIAGRAM)) {
            return Optional.empty();
        }
        return style(block.parameters()).flatMap(StructuredBlocks::kindFor);
    }

    /**
     * The kind a style names.
     *
     * @param style a block style
     * @return the kind
     */
    public static Optional<StructuredBlockKind> kindFor(String style) {
        String key = key(style);
        StructuredBlockKind registered = REGISTERED.get(key);
        if (registered != null) {
            return Optional.of(registered);
        }
        return provided().stream().filter(kind -> key(kind.style()).equals(key)).findFirst();
    }

    /**
     * A structured block's source: its attribute line and its lines in document order. The
     * attribute line is read from the lines when they hold one, since an edit of the block's text
     * changes the lines, a write back's health price among them, and not the parameters stored
     * when the block was materialized.
     *
     * @param document the document holding the block
     * @param block    the block
     * @return the source
     */
    public static StructuredBlockKind.Source source(StoredDocument document, StoredBlock block) {
        List<String> lines = lines(document, block).stream().map(StoredLine::text).toList();
        String parameters = StructuredBlockKind.Source.of(String.join("\n", lines)).parameters();
        return new StructuredBlockKind.Source(parameters.isEmpty() ? block.parameters() : parameters, lines);
    }

    /**
     * The line of its file that a block begins on, as the Source view numbers the file's lines.
     *
     * @param document the document the block is in
     * @param block    the block
     * @return the line, counted from 1; 0 for a block with no line
     */
    static int firstLine(StoredDocument document, StoredBlock block) {
        List<StoredLine> lines = lines(document, block);
        if (lines.isEmpty()) {
            return 0;
        }
        for (int i = 0; i < document.lines().size(); i++) {
            if (document.lines().get(i).nid() == lines.getFirst().nid()) {
                return i + 1;
            }
        }
        return 0;
    }

    /**
     * The text a block had at each commit of its document, the latest first. A kind reads by it
     * what a block stated before an edit left it with a mistake, since what the block stated
     * then is what a repair revises. Each text is read when it is asked for.
     *
     * @param block the nid of the block's element semantic
     * @return the texts, each different from the one before it; none for a block never committed
     */
    public static Stream<String> committedTexts(long block) {
        if (!(EntityHandle.get(block).orNull() instanceof SemanticEntity<?> element)) {
            return Stream.empty();
        }
        PublicId anchor = PrimitiveData.publicId(element.referencedComponentNid());
        Optional<StoredDocument> latest = GitDocumentMaterializer.load(anchor, false);
        if (latest.isEmpty()) {
            return Stream.empty();
        }
        String[] before = {null};
        return Stream.concat(Stream.of(latest),
                        DocumentHistory.load(latest.get(), false).times().stream().map(time -> GitDocumentMaterializer.load(anchor, false, time)))
                .flatMap(document -> document.flatMap(d -> Optional.ofNullable(d.blocks().get(block))
                        .map(stored -> String.join("\n", source(d, stored).lines()))).stream())
                .filter(text -> {
                    boolean another = !text.equals(before[0]);
                    before[0] = text;
                    return another;
                });
    }

    /**
     * How a block stands to its document, for what it writes: whether the document is paired, and
     * what its blocks call their concepts, since a symbol ties a tree's label to the complex concept
     * that defines it.
     *
     * @param block    the nid of the block's element semantic
     * @param previous the block's text before this edit, empty for a new block
     * @return the context
     */
    public static LocalConcepts.Context context(long block, Optional<String> previous) {
        if (!(EntityHandle.get(block).orNull() instanceof SemanticEntity<?> element)) {
            return new LocalConcepts.Context(false, LocalConcepts.Names.NONE, previous);
        }
        PublicId anchor = PrimitiveData.publicId(element.referencedComponentNid());
        return new LocalConcepts.Context(DocumentPairing.paired(anchor), GitDocumentMaterializer.load(anchor, true)
                .map(StructuredBlocks::names).orElse(LocalConcepts.Names.NONE), previous);
    }

    /**
     * The document a block's element semantic belongs to, as the store holds it with pending edits.
     *
     * @param block the nid of the block's element semantic
     * @return the document, when the block is one of a stored document's
     */
    public static Optional<StoredDocument> documentOf(long block) {
        if (!(EntityHandle.get(block).orNull() instanceof SemanticEntity<?> element)) {
            return Optional.empty();
        }
        return GitDocumentMaterializer.load(PrimitiveData.publicId(element.referencedComponentNid()), true);
    }

    /**
     * The document of a public id, as the store contains it with pending edits. The id is the one a
     * document's header names by {@code :document-id:} and the one a document made in this
     * knowledge base has, by which an include names a document as {@code k:uuid=…}
     * ({@link IncludeResolver#identity(String)}). A block of one document names another document
     * it works with the same way, so the two keep each other when either is renamed or moved.
     *
     * @param identity the document's public id
     * @return the document; empty when the store contains no document of that id, and for one in the Trash
     */
    public static Optional<StoredDocument> documentOf(UUID identity) {
        return DocumentIdentity.found(identity).filter(found -> found.absent().isEmpty())
                .flatMap(found -> GitDocumentMaterializer.load(found.anchor(), true));
    }

    /**
     * The public id other documents name a document by ({@link #documentOf(UUID)}).
     *
     * @param anchor the document's anchor
     * @return its public id; empty for a file with no {@code :document-id:}, which is known by its
     *         folder and path, and for an anchor the store does not contain
     */
    public static Optional<UUID> identityOf(PublicId anchor) {
        try {
            UUID identity = MoveToFile.identity(anchor);
            return PublicId.equals(DocumentIdentity.rootOf(VertexMaterializer.keptHereKey(identity)), anchor)
                    ? Optional.of(identity) : Optional.empty();
        } catch (RuntimeException unread) {
            return Optional.empty();
        }
    }

    /**
     * A document's title, as a chooser of documents names it.
     *
     * @param anchor the document's anchor
     * @return its title, or the name it is otherwise known by
     */
    public static String titleOf(PublicId anchor) {
        return KeptHereDocuments.title(anchor);
    }

    /**
     * A title that no document kept only in this knowledge base has: the title given, or the
     * title with the first number from 2 that makes it one, as "Answers to Complications 2". It
     * reads the knowledge base, so it is not called on the JavaFX application thread.
     *
     * @param title the title wanted
     * @return the title to give a new document
     */
    public static String titleNotInUse(String title) {
        java.util.Set<String> used = new java.util.HashSet<>();
        KeptHereDocuments.list().forEach(kept -> used.add(kept.title().strip().toLowerCase(java.util.Locale.ROOT)));
        String wanted = title.strip();
        if (!used.contains(wanted.toLowerCase(java.util.Locale.ROOT))) {
            return wanted;
        }
        int number = 2;
        while (used.contains((wanted + " " + number).toLowerCase(java.util.Locale.ROOT))) {
            number++;
        }
        return wanted + " " + number;
    }

    /**
     * Makes a document kept only in this knowledge base that contains its title and one listing
     * block, and saves it: how a block of one document starts a document that works with it, such
     * as a set of answers to a questionnaire, whose block names the first document by its public
     * id ({@link #identityOf(PublicId)}). It writes to the knowledge base, so it is not called on
     * the JavaFX application thread.
     *
     * @param title   the new document's title
     * @param listing the block's text, its attribute line and fences included
     * @param view    the view the block is added under
     * @param edit    whose document it is
     * @return the new document's anchor
     * @throws IllegalStateException with the reason as a sentence: in a knowledge base kept only
     *                               in memory, with no title, or when the text is not one listing block
     */
    public static PublicId newDocumentWith(String title, String listing, dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator view,
                                           dev.ikm.tinkar.coordinate.edit.EditCoordinate edit) {
        return newDocumentWith(title, listing, view, edit, PrimitiveData.get().memoryOnly());
    }

    /** As {@link #newDocumentWith(String, String, dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator, dev.ikm.tinkar.coordinate.edit.EditCoordinate)}, with whether the knowledge base is kept only in memory given. */
    static PublicId newDocumentWith(String title, String listing, dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator view,
                                    dev.ikm.tinkar.coordinate.edit.EditCoordinate edit, boolean memoryOnly) {
        KeptHereDocuments.Made made = KeptHereDocuments.newDocument(title, edit, memoryOnly);
        long root = GitDocumentMaterializer.load(made.anchor(), true).orElseThrow().root().nid();
        dev.ikm.komet.actions.KometActionResult added = new AddDocumentBlock()
                .perform(AddDocumentBlock.input(root, Block.Kind.LISTING, listing), view, edit);
        if (!added.completed()) {
            throw new IllegalStateException(made.title() + " was made with its title alone: " + added.message());
        }
        DocumentFiles.saveHere(made.anchor());
        return made.anchor();
    }

    /**
     * Shows a document on a card of its own in the journal of the card that shows another
     * document, in the Reading view, so the two stand side by side; a document that a card
     * already shows is brought into view there. Called on the JavaFX application thread.
     *
     * @param beside   the anchor of a document a card shows
     * @param document the anchor of the document to show
     * @return false when no card on screen shows the first document, and nothing was shown
     */
    public static boolean showBeside(PublicId beside, PublicId document) {
        return StampedDocumentCard.showBeside(beside, document);
    }

    /**
     * The module a block is written in: the module of its element semantic's latest version in a
     * view, which is the module a statement about the block, or a model it states, is written in.
     *
     * @param block the nid of the block's element semantic
     * @param view  the view
     * @return the module's nid, when a version of the block is visible
     */
    public static java.util.OptionalLong moduleOf(long block, dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator view) {
        if (!(EntityHandle.get(block).orNull() instanceof SemanticEntity<?> element)) {
            return java.util.OptionalLong.empty();
        }
        var latest = view.latest(element.nid());
        return latest.isPresent() ? java.util.OptionalLong.of(latest.get().stamp().moduleNid()) : java.util.OptionalLong.empty();
    }

    /**
     * @param document a document
     * @return what its structured blocks call their concepts
     */
    public static LocalConcepts.Names names(StoredDocument document) {
        List<String> blocks = new ArrayList<>();
        for (StoredBlock block : document.blocks().values()) {
            if (kindOf(block).isPresent()) {
                blocks.add(source(document, block).content());
            }
        }
        return LocalConcepts.Names.of(blocks);
    }

    /**
     * The lines between a block's fences, which is what it says: the block's source without its
     * attribute line, its title or the fences themselves.
     *
     * @param document the block's document
     * @param block    the block
     * @return the lines
     */
    public static List<StoredLine> content(StoredDocument document, StoredBlock block) {
        List<StoredLine> all = lines(document, block);
        int first = -1;
        int last = -1;
        for (int i = 0; i < all.size(); i++) {
            if (StructuredBlockKind.Source.isFence(all.get(i).text())) {
                first = first < 0 ? i : first;
                last = i;
            }
        }
        return first < 0 ? all : all.subList(first + 1, last > first ? last : all.size());
    }

    /**
     * The blocks of a block's kind that stand directly before it among its parent's members, with
     * nothing but blank lines between: the run the block continues, which a kind that
     * {@link StructuredBlockKind#readsAsRun() reads as a run} draws it by. A paragraph, a
     * heading or a block of another kind ends the run.
     *
     * @param document the block's document
     * @param block    the block
     * @return the sources of the blocks before it in document order, the nearest last; empty for
     *         a block that begins a run or is not structured
     */
    public static List<StructuredBlockKind.Source> runBefore(StoredDocument document, StoredBlock block) {
        Optional<StructuredBlockKind> kind = kindOf(block);
        StoredBlock parent = kind.isEmpty() ? null : parents(document).get(block.nid());
        if (parent == null) {
            return List.of();
        }
        List<Long> members = parent.members();
        List<StructuredBlockKind.Source> before = new ArrayList<>();
        for (int i = members.indexOf(block.nid()) - 1; i >= 0; i--) {
            long member = members.get(i);
            StoredBlock earlier = document.blocks().get(member);
            if (earlier == null) {
                // a line of the parent's own between two blocks: a blank one parts nothing
                if (document.line(member).map(line -> line.text().isBlank()).orElse(false)) {
                    continue;
                }
                break;
            }
            if (kindOf(earlier).filter(kind.get()::equals).isEmpty()) {
                break;
            }
            before.addFirst(source(document, earlier));
        }
        return before;
    }

    /** The block each member is in, for the document asked of last: one document is asked of many times over. */
    private record Parents(java.lang.ref.WeakReference<StoredDocument> document, Map<Long, StoredBlock> byMember) {
    }

    private static volatile Parents parents;

    private static Map<Long, StoredBlock> parents(StoredDocument document) {
        Parents known = parents;
        if (known != null && known.document().get() == document) {
            return known.byMember();
        }
        Map<Long, StoredBlock> byMember = new java.util.HashMap<>();
        for (StoredBlock parent : document.blocks().values()) {
            for (long member : parent.members()) {
                byMember.put(member, parent);
            }
        }
        if (document.root() != null) {
            for (long member : document.root().members()) {
                byMember.put(member, document.root());
            }
        }
        parents = new Parents(new java.lang.ref.WeakReference<>(document), byMember);
        return byMember;
    }

    /**
     * Every line of a block in document order, its children's included, the members being in
     * document order: an open block's content is read as AsciiDoc, so its lines sit in child
     * blocks, while a listing holds its own.
     *
     * @param document the block's document
     * @param block    the block
     * @return the lines
     */
    public static List<StoredLine> lines(StoredDocument document, StoredBlock block) {
        List<StoredLine> lines = new ArrayList<>();
        for (long member : block.members()) {
            Optional<StoredLine> line = document.line(member);
            if (line.isPresent()) {
                lines.add(line.get());
            } else {
                StoredBlock child = document.blocks().get(member);
                if (child != null) {
                    lines.addAll(lines(document, child));
                }
            }
        }
        return lines;
    }
}
