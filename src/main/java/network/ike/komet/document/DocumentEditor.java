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

import dev.ikm.komet.terms.KometConcept;
import dev.ikm.komet.terms.KometPattern;
import dev.ikm.tinkar.common.id.LongIds;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.PublicIdentifierRecord;
import dev.ikm.tinkar.entity.RecordListBuilder;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.SemanticRecord;
import dev.ikm.tinkar.entity.SemanticRecordBuilder;
import dev.ikm.tinkar.entity.SemanticVersionRecord;
import dev.ikm.tinkar.entity.SemanticVersionRecordBuilder;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.transaction.Transaction;
import dev.ikm.tinkar.terms.State;
import design.knowledge.stamp.adoc.dialect.Block;
import design.knowledge.stamp.adoc.dialect.Document;
import design.knowledge.stamp.adoc.dialect.IkeDialectParser;
import design.knowledge.stamp.adoc.dialect.Recomposer;
import design.knowledge.stamp.adoc.dialect.Segmenter;
import design.knowledge.stamp.adoc.dialect.TextPairing;
import dev.ikm.tinkar.entity.graph.EntityVertex;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.EntityProxy;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import network.ike.komet.document.surface.DocumentVocabulary;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.ImmutableList;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Edits a materialized document in the graph, one block at a time, as uncommitted versions the
 * person settles by committing the file in git (ike-lab-documents topic {@code dev-komet-actions}:
 * an edit lands as uncommitted versions, like the activate and inactivate actions).
 *
 * <p>An edit replaces the lines of one block. The old and new lines are matched on their text:
 * an unchanged line keeps its element; a changed line gets a new version of its element with the
 * new text, keeping the identity git gave it; a new line gets a provisional element, since its
 * identity, {@code line:<sha>:<path>:<position>}, comes from a commit that does not exist yet; a removed
 * line leaves the manifest, and the commit retires it. The manifest and the block get new
 * versions listing the result.
 *
 * <p>Every edit to one document writes into one pending transaction, under one stamp, so editing
 * a block again replaces its pending versions rather than stacking a second set, and the whole
 * pending edit can be cancelled at once: when the person's commit is materialized, {@link #settle}
 * cancels the transaction, the commit's own lines stand in its place, and what the commit did not
 * carry is reported.
 */
public final class DocumentEditor {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(DocumentEditor.class);

    private DocumentEditor() { }

    /**
     * What one edit did.
     *
     * @param block   the edited block's nid
     * @param changed lines whose text changed
     * @param added   new lines, with provisional elements
     * @param removed lines that left the block
     */
    public record Edit(long block, int changed, int added, int removed) {

        /** @return whether the edit changed anything */
        public boolean changedAnything() {
            return changed + added + removed > 0;
        }
    }

    /**
     * Replaces the lines of one block with new text. A block that contains other blocks, a section
     * or the document, is edited as its heading ({@link #headingLines}): the text replaces the
     * heading's lines, and the blocks it contains stay as they are. A heading whose marks give its
     * section another level is written as {@link #restructure} writes the text: the section moves
     * with what it contains.
     *
     * @param anchor the document anchor's id
     * @param block  the nid of a block: one whose members are all lines (a paragraph, a listing), or
     *               one that contains other blocks, whose heading is edited
     * @param text   the block's new text, or its heading's; one line per line
     * @param edit   the edit coordinate whose author and path the edit is written under
     * @return what the edit did
     * @throws IllegalArgumentException when the block is not one of the document's, contains child
     *                                  blocks and has no heading, the new text is empty, or a new
     *                                  heading would add or remove a block
     */
    public static synchronized Edit editBlock(PublicId anchor, long block, String text, EditCoordinate edit) {
        SharedDocuments.requireEditable(anchor);
        return editBlock(anchor, block, text, edit.getAuthorNidForChanges(), edit.getDefaultPathNid());
    }

    /**
     * Replaces the text of one sentence of a document stored as vertices (IKE-Network/ike-issues#1313;
     * decision 6 of {@code design-2026-10-21-stored-text-segments}). The block's lines are
     * recomposed by {@link Recomposer}: the sentence goes on a line of its own, a fragment whose
     * text survives keeps its line, only changed text is broken anew; then the block is edited as
     * text, so the lines' versions are written as any block edit writes them, and the sentence, paired
     * with its new text, gets a new version under its own identity. Sentences never author a byte:
     * what a commit carries is the lines.
     *
     * @param anchor   the document anchor's id
     * @param sentence the nid of the sentence's vertex
     * @param text     the sentence's new text
     * @param edit     the edit coordinate whose author and path the edit is written under
     * @return what the edit did to the block's lines
     * @throws IllegalArgumentException when the sentence is not one of the document's, the new text is
     *                                  empty, or the recomposed lines would change the document's structure
     */
    public static synchronized Edit editSentence(PublicId anchor, long sentence, String text, EditCoordinate edit) {
        SharedDocuments.requireEditable(anchor);
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new IllegalArgumentException("The store holds no document " + anchor.idString()));
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("A sentence keeps some text; removing a sentence is an edit of its block");
        }
        long block = 0;
        int index = -1;
        for (Map.Entry<Long, List<GitDocumentMaterializer.StoredSentence>> e : document.sentences().entrySet()) {
            for (int i = 0; i < e.getValue().size(); i++) {
                if (e.getValue().get(i).nid() == sentence) {
                    block = e.getKey();
                    index = i;
                }
            }
        }
        if (index < 0) {
            throw new IllegalArgumentException("Sentence " + sentence + " is not a sentence of " + anchor.idString());
        }
        GitDocumentMaterializer.StoredBlock stored = document.blocks().get(block);
        List<Long> manifest = document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        int start = manifest.indexOf(stored.members().getFirst());
        int end = manifest.indexOf(stored.members().getLast());
        List<String> file = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        Document parsed = IkeDialectParser.parse(file);
        // the sentence as the text has it: the block's sentences in order, matched to the stored ones by text
        List<Segmenter.Sentence> found = Segmenter.of(parsed).sentences().stream()
                .filter(s -> s.note() < 0 && s.lines().getFirst() >= start + 1 && s.lines().getLast() <= end + 1).toList();
        String wanted = document.sentences().get(block).get(index).text();
        Segmenter.Sentence target = null;
        int seen = 0;
        for (Segmenter.Sentence candidate : found) {
            if (candidate.text().equals(wanted)) {
                long before = document.sentences().get(block).subList(0, index).stream().filter(x -> x.text().equals(wanted)).count();
                if (seen++ == before) {
                    target = candidate;
                    break;
                }
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("The stored sentence no longer matches the document's text; rebuild it from git");
        }
        List<String> recomposed = Recomposer.replace(file, target.flow(), target.start(), target.end(), text);
        List<Block.Kind> structure = parsed.blocks().stream().map(Block::kind).toList();
        if (!IkeDialectParser.parse(recomposed).blocks().stream().map(Block::kind).toList().equals(structure)) {
            throw new IllegalArgumentException("The new text would change the document's structure");
        }
        int grown = recomposed.size() - file.size();
        String blockText = String.join("\n", recomposed.subList(start, end + 1 + grown));
        return editBlock(anchor, block, blockText, edit.getAuthorNidForChanges(), edit.getDefaultPathNid());
    }

    // ── adding and deleting blocks (IKE-Network/ike-issues#806, #1300) ──────────

    /**
     * Inserts a new paragraph or listing after one block of a document, as the same kind of pending
     * edit a block edit is: the new lines are provisional elements, the new block a provisional block
     * holding them, and the parent block gets a pending version with the new block among its members
     * where the text puts it, a blank line before it as AsciiDoc separates blocks. The export then
     * carries the block in place, the person's commit records it, and {@link #settle} cancels the
     * provisional elements in favour of the identities the commit gives the lines, as it does for a
     * line inserted by an edit.
     *
     * <p>The block to insert after must hold lines and no blocks, so the new block's place is
     * unambiguous: it follows that block's last line and shares its parent in the text, which is
     * checked by parsing the result, so a text that would form two blocks, or a listing without its
     * delimiters, is refused before anything is written.
     *
     * @param anchor the document anchor's id
     * @param after  the nid of the block to insert after, whose members are all lines
     * @param kind   a kind {@link #isLeafKind} allows
     * @param text   the new block's text, one line per line
     * @param edit   the edit coordinate whose author and path the edit is written under
     * @return what the insertion did: the new block's nid and the lines added
     * @throws IllegalArgumentException when the block is not one of the document's, holds child blocks, the
     *                                  kind is not a leaf kind, or the text does not form exactly one block of that kind
     */
    public static synchronized Edit addBlock(PublicId anchor, long after, Block.Kind kind, String text, EditCoordinate edit) {
        SharedDocuments.requireEditable(anchor);
        return addBlock(anchor, after, kind, text, edit.getAuthorNidForChanges(), edit.getDefaultPathNid());
    }

    /**
     * The kinds a new block may take: the kinds whose block is its lines and nothing else, so one
     * block semantic with the lines as members is the whole of it. A paragraph, a listing, a
     * literal, an admonition in its paragraph form, an image macro, and a structured open block,
     * whose kind reads its content as one structure. A list, a table, a section or a delimited
     * container holds other blocks, and is not added this way (topic {@code dev-document-edit-menu}).
     *
     * @param kind a block kind
     * @return whether a block of that kind is inserted as one block of lines
     */
    public static boolean isLeafKind(Block.Kind kind) {
        return kind == Block.Kind.PARAGRAPH || kind == Block.Kind.LISTING || kind == Block.Kind.LITERAL
                || kind == Block.Kind.ADMONITION || kind == Block.Kind.IMAGE || kind == Block.Kind.OPEN;
    }

    /**
     * Whether a new block may be of this kind and text: a leaf kind, or an include line by itself,
     * which the parser reads as an opaque block (<em>Insert › Include Document…</em>, decision 9
     * of {@code plan-2026-11-28-documents-kept-only-here}).
     *
     * @param kind the new block's kind
     * @param text its text
     * @return whether a new block may be it
     */
    public static boolean insertable(Block.Kind kind, String text) {
        if (isLeafKind(kind)) {
            return true;
        }
        String t = text == null ? "" : text.strip();
        return kind == Block.Kind.OPAQUE && t.startsWith("include::") && t.lines().count() == 1;
    }

    /** What {@link #insertable} allows, for a refusal's sentence. */
    public static final String LEAF_KINDS = "a paragraph, a listing, a literal, an admonition, an image, a structured open block or an include line";

    private static Edit addBlock(PublicId anchor, long after, Block.Kind kind, String text, long authorNid, long pathNid) {
        DocumentVocabulary.requirePresent();
        StructuredBlockKind.Source source = StructuredBlockKind.Source.of(text == null ? "" : text);
        if (!insertable(kind, text) || (kind == Block.Kind.OPEN && !structuredOpen(kind, source.parameters()))) {
            throw new IllegalArgumentException("A new block is " + LEAF_KINDS + ", not a plain " + kind.name().toLowerCase());
        }
        List<String> newLines = text == null ? List.of() : text.lines().toList();
        if (newLines.isEmpty() || newLines.stream().allMatch(String::isBlank)) {
            throw new IllegalArgumentException("A new block has at least one line of text");
        }
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new IllegalArgumentException("The store holds no document " + anchor.idString()));
        Leaf leaf = insertionPlace(document, after);
        List<String> file = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        int at = leaf.end() + 1;                                 // the new lines go after the block's last line
        List<String> inserted = new ArrayList<>();
        inserted.add("");
        inserted.addAll(newLines);
        List<String> edited = new ArrayList<>(file.subList(0, at));
        edited.addAll(inserted);
        edited.addAll(file.subList(at, file.size()));
        // The structure the text will have: the old blocks with one more of the kind right after the
        // chosen one, covering exactly the new lines; and the stored structure must be the text's.
        Document before = IkeDialectParser.parse(file);
        Document parsed = IkeDialectParser.parse(edited);
        List<GitDocumentMaterializer.StoredBlock> stored = new DocumentOutline(document).nodes().stream().map(DocumentOutline.Node::block).toList();
        List<Block> oldBlocks = structural(before);
        if (oldBlocks.size() != stored.size() || !sameKinds(oldBlocks, stored)) {
            throw new IllegalArgumentException("The stored structure disagrees with the document's text; rebuild it from git");
        }
        int index = -1;
        for (int i = 0; i < oldBlocks.size(); i++) {
            if (stored.get(i).nid() == after) {
                index = i;
            }
        }
        List<Block> newBlocks = structural(parsed);
        if (newBlocks.size() != oldBlocks.size() + 1) {
            throw new IllegalArgumentException("The text does not form exactly one " + kind.name().toLowerCase() + " block");
        }
        for (int i = 0; i < newBlocks.size(); i++) {
            Block expected = i <= index ? oldBlocks.get(i) : i == index + 1 ? null : oldBlocks.get(i - 1);
            if (expected == null) {
                Block added = newBlocks.get(i);
                if (added.kind() != kind || added.firstLine() != at + 2 || added.lastLine() != at + 1 + newLines.size()) {
                    throw new IllegalArgumentException("The text does not form one " + kind.name().toLowerCase() + " block after the chosen one"
                            + (added.kind() == kind ? "" : "; it reads as a " + added.kind().name().toLowerCase()));
                }
                if (!added.children().isEmpty() && !structuredOpen(added.kind(), added.parameters())) {
                    throw new IllegalArgumentException("The text forms a " + kind.name().toLowerCase() + " that holds other blocks; a new block is its lines alone");
                }
            } else if (expected.kind() != newBlocks.get(i).kind()) {
                throw new IllegalArgumentException("The text would change the document's structure");
            }
        }
        Block added = newBlocks.get(index + 1);
        // The new block's parent as the text has it, and the member of that parent it follows.
        Block parsedParent = parentOf(parsed.root(), added);
        int parentIndex = newBlocks.indexOf(parsedParent);
        GitDocumentMaterializer.StoredBlock parent = stored.get(parentIndex <= index ? parentIndex : parentIndex - 1);
        // After a block that is the new block's parent, as a document of its header alone is: the new block follows its last line.
        long follows = after == parent.nid() ? leaf.lines().getLast() : childOfContaining(document, parent, after);

        Transaction transaction = pending(anchor).orElseGet(() -> {
            Transaction made = Transaction.make("Edit document " + anchor.idString());
            made.externalBasis(GIT_BASIS + document.commit());
            return made;
        });
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        boolean vertices = VertexReader.isVertexDocument(anchor);
        long manifestNid = vertices ? 0 : manifestNid(anchor);
        SemanticEntityVersion head = GitDocumentMaterializer.latest(semantic(vertices ? anchorNid : manifestNid), true);
        StampEntity<?> stamp = transaction.getStamp(State.ACTIVE, Long.MAX_VALUE, authorNid, head.moduleNid(), pathNid);
        if (vertices) {
            return addVertices(transaction, stamp, document, parent, follows, added, kind, edited, at, newLines.size(), anchorNid);
        }
        List<Long> lineNids = new ArrayList<>();
        for (String line : inserted) {
            lineNids.add(writeNew(transaction, PublicIds.newRandom(), KometPattern.PROSE_ELEMENT_PATTERN.publicId(), anchorNid, stamp,
                    Lists.immutable.of(line)));
        }
        List<Long> members = lineNids.subList(1, lineNids.size());   // the blank separator is the document's, not the block's
        PublicId blockId = PublicIds.newRandom();
        long blockNid = writeNew(transaction, blockId, KometPattern.DOCUMENT_BLOCK_PATTERN.publicId(), anchorNid, stamp,
                Lists.immutable.of(AsciiDocModelTerms.kind(kind), added.level(), added.title(), added.parameters(),
                        LongIds.list.of(members.stream().mapToLong(Long::longValue).toArray())));
        List<Long> manifest = new ArrayList<>(document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList());
        manifest.addAll(at, lineNids);
        writeVersion(transaction, manifestNid, stamp, Lists.immutable.of(LongIds.list.of(manifest.stream().mapToLong(Long::longValue).toArray())));
        SemanticEntityVersion parentHead = GitDocumentMaterializer.latest(semantic(parent.nid()), true);
        List<Object> parentFields = new ArrayList<>(parentHead.fieldValues().castToList());
        List<Long> parentMembers = new ArrayList<>(parent.members());
        parentMembers.add(parentMembers.indexOf(follows) + 1, blockNid);
        parentFields.set(4, LongIds.list.of(parentMembers.stream().mapToLong(Long::longValue).toArray()));
        writeVersion(transaction, parent.nid(), stamp, Lists.immutable.ofAll(parentFields));
        return new Edit(blockNid, 0, newLines.size(), 0);
    }

    /**
     * The insertion over vertices (IKE-Network/ike-issues#1313): a vertex per new line with the
     * meaning and properties its text has, a block vertex whose Members are the text lines and whose
     * Content, when sentences are stored, is their sentences, and a pending version of the parent
     * whose Members hold the blank line and the new block right after the member the text follows.
     */
    private static Edit addVertices(Transaction transaction, StampEntity<?> stamp, GitDocumentMaterializer.StoredDocument document,
                                    GitDocumentMaterializer.StoredBlock parent, long follows, Block added, Block.Kind kind,
                                    List<String> edited, int at, int count, long anchorNid) {
        List<LineRoles.Role> roles = LineRoles.of(IkeDialectParser.parse(edited));
        long patternNid = semantic(anchorNid).patternNid();
        PublicId pattern = EntityHandle.get(patternNid).expectEntity().publicId();
        List<Long> lineNids = new ArrayList<>();
        for (int i = at; i < at + 1 + count; i++) {
            LineRoles.Role role = roles.get(i);
            PublicId id = PublicIds.newRandom();
            lineNids.add(writeNew(transaction, id, pattern, anchorNid, stamp,
                    Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], role.meaning(), role.properties()))));
        }
        long blank = lineNids.getFirst();
        List<Long> members = lineNids.subList(1, lineNids.size());
        Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>();
        if (added.level() != 0) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_LEVEL, added.level());
        }
        if (!added.title().isEmpty()) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_TITLE, added.title());
        }
        if (!added.parameters().isEmpty()) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_PARAMETERS, added.parameters());
        }
        properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(members.stream().mapToLong(Long::longValue).toArray()));
        if (VertexMaterializer.segmentsAvailable()) {
            long[] content = editSentences(transaction, stamp, List.of(), edited, at + 1, count, pattern, anchorNid);
            if (content.length > 0) {
                properties.put(KometConcept.BLOCK_CONTENT, LongIds.list.of(content));
            }
        }
        PublicId blockId = PublicIds.newRandom();
        long blockNid = writeNew(transaction, blockId, pattern, anchorNid, stamp,
                Lists.immutable.of(VertexMaterializer.value(blockId.asUuidArray()[0], AsciiDocModelTerms.kind(kind), properties)));
        List<Long> tree = new ArrayList<>(parent.tree());
        int place = tree.indexOf(follows) + 1;
        tree.add(place, blockNid);
        tree.add(place, blank);
        writeBlockMembers(transaction, stamp, document, parent.nid(), tree);
        return new Edit(blockNid, 0, count, 0);
    }

    /**
     * Removes one block whose members are all lines: its lines leave the document, the blank line
     * that separated it goes with them, the block gets a pending inactive version, and the parent a
     * pending version without it. The export omits the block, the person's commit records the
     * removal, and {@link #settle} leaves the commit's own retirement of the lines standing, as it
     * does for a line an edit removed. Not a relaxation of {@link #editBlock}: an edit keeps at least
     * one line; this is the verb that removes the block.
     *
     * @param anchor the document anchor's id
     * @param block  the nid of the block to delete, whose members are all lines
     * @param edit   the edit coordinate whose author and path the edit is written under
     * @return what the deletion did: the block's nid and the lines removed
     * @throws IllegalArgumentException when the block is not one of the document's, or holds child blocks
     */
    public static synchronized Edit deleteBlock(PublicId anchor, long block, EditCoordinate edit) {
        SharedDocuments.requireEditable(anchor);
        return deleteBlock(anchor, block, edit.getAuthorNidForChanges(), edit.getDefaultPathNid());
    }

    private static Edit deleteBlock(PublicId anchor, long block, long authorNid, long pathNid) {
        DocumentVocabulary.requirePresent();
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new IllegalArgumentException("The store holds no document " + anchor.idString()));
        Leaf leaf = leaf(document, block);
        List<GitDocumentMaterializer.StoredLine> lines = document.lines();
        List<String> file = lines.stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        // The block's lines and one blank beside them: the one before, else the one after, so no double blank is left.
        int blankAt = leaf.start() > 0 && file.get(leaf.start() - 1).isBlank() ? leaf.start() - 1
                : leaf.end() + 1 < file.size() && file.get(leaf.end() + 1).isBlank() ? leaf.end() + 1 : -1;
        Set<Long> removed = new java.util.HashSet<>(leaf.lines());
        if (blankAt >= 0) {
            removed.add(lines.get(blankAt).nid());
        }
        List<String> edited = new ArrayList<>();
        for (GitDocumentMaterializer.StoredLine line : lines) {
            if (!removed.contains(line.nid())) {
                edited.add(line.text());
            }
        }
        List<GitDocumentMaterializer.StoredBlock> stored = new DocumentOutline(document).nodes().stream().map(DocumentOutline.Node::block).toList();
        List<Block> oldBlocks = structural(IkeDialectParser.parse(file));
        if (oldBlocks.size() != stored.size() || !sameKinds(oldBlocks, stored)) {
            throw new IllegalArgumentException("The stored structure disagrees with the document's text; rebuild it from git");
        }
        List<Block.Kind> expected = new ArrayList<>();
        for (int i = 0; i < stored.size(); i++) {
            if (stored.get(i).nid() != block) {
                expected.add(oldBlocks.get(i).kind());
            }
        }
        if (!structural(IkeDialectParser.parse(edited)).stream().map(Block::kind).toList().equals(expected)) {
            throw new IllegalArgumentException("Removing the block would change the structure of what remains");
        }
        GitDocumentMaterializer.StoredBlock parent = parentOf(document, block)
                .orElseThrow(() -> new IllegalArgumentException("Block " + block + " has no parent in " + anchor.idString()));

        Transaction transaction = pending(anchor).orElseGet(() -> {
            Transaction made = Transaction.make("Edit document " + anchor.idString());
            made.externalBasis(GIT_BASIS + document.commit());
            return made;
        });
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        boolean vertices = VertexReader.isVertexDocument(anchor);
        long manifestNid = vertices ? 0 : manifestNid(anchor);
        SemanticEntityVersion head = GitDocumentMaterializer.latest(semantic(vertices ? anchorNid : manifestNid), true);
        StampEntity<?> stamp = transaction.getStamp(State.ACTIVE, Long.MAX_VALUE, authorNid, head.moduleNid(), pathNid);
        StampEntity<?> retiring = transaction.getStamp(State.INACTIVE, Long.MAX_VALUE, authorNid, head.moduleNid(), pathNid);
        SemanticEntityVersion blockHead = GitDocumentMaterializer.latest(semantic(block), true);
        writeVersion(transaction, block, retiring, blockHead.fieldValues());
        if (vertices) {
            // the blank may sit in another block's tree than the parent's: between two sections, in the root's
            for (GitDocumentMaterializer.StoredBlock holder : document.blocks().values()) {
                if (holder.nid() == block) {
                    continue;                                    // the deleted block keeps its lines; its inactive version is written above
                }
                if (holder.tree().stream().anyMatch(removed::contains) || holder.members().contains(block)) {
                    List<Long> tree = new ArrayList<>(holder.tree());
                    tree.removeAll(removed);
                    tree.remove(Long.valueOf(block));
                    writeBlockMembers(transaction, stamp, document, holder.nid(), tree);
                }
            }
            return new Edit(block, 0, 0, leaf.lines().size());
        }
        List<Long> manifest = new ArrayList<>(lines.stream().map(GitDocumentMaterializer.StoredLine::nid).toList());
        manifest.removeAll(removed);
        writeVersion(transaction, manifestNid, stamp, Lists.immutable.of(LongIds.list.of(manifest.stream().mapToLong(Long::longValue).toArray())));
        SemanticEntityVersion parentHead = GitDocumentMaterializer.latest(semantic(parent.nid()), true);
        List<Object> parentFields = new ArrayList<>(parentHead.fieldValues().castToList());
        List<Long> parentMembers = new ArrayList<>(parent.members());
        parentMembers.remove(Long.valueOf(block));
        parentFields.set(4, LongIds.list.of(parentMembers.stream().mapToLong(Long::longValue).toArray()));
        writeVersion(transaction, parent.nid(), stamp, Lists.immutable.ofAll(parentFields));
        return new Edit(block, 0, 0, leaf.lines().size());
    }

    // ── sections: a change of what the document's blocks are (IKE-Network/ike-issues#1307) ──

    /**
     * What {@link #restructure} did.
     *
     * @param changed       lines whose text, or what the text is read as, changed
     * @param added         lines added
     * @param removed       lines removed
     * @param blocksEdited  blocks that stand where they stood with other text, another level, or other blocks in them
     * @param blocksAdded   blocks that are new, a paragraph made a heading among them
     * @param blocksRemoved blocks that are gone
     */
    public record Restructured(int changed, int added, int removed, int blocksEdited, int blocksAdded, int blocksRemoved) {

        static final Restructured NOTHING = new Restructured(0, 0, 0, 0, 0, 0);

        /** @return whether anything was written */
        public boolean changedAnything() {
            return changed + added + removed + blocksEdited + blocksAdded + blocksRemoved > 0;
        }
    }

    /**
     * Makes the document's text the lines given, whatever that does to its blocks: a paragraph made
     * a heading, a heading given another level or made a paragraph again, a section begun. Where
     * {@link #editBlock}, {@link #addBlock} and {@link #deleteBlock} each leave every other block
     * where it was, this writes the blocks the text has: AsciiDoc's own rule says what a heading
     * contains, everything after it up to the next heading of its level or a higher one, and the
     * blocks are stored as the parser reads them.
     *
     * <p>It is the same kind of pending edit. A line that stays keeps its identity, with a pending
     * version where its text changed; a block stays the block it was while it is of the same kind
     * and begins on the same line, as a commit names blocks, and gets a pending version where its
     * heading, its level or what it contains changed; a block the text no longer has gets a pending
     * inactive version, and one it has anew is provisional until a commit names it. Nothing is
     * written when the stored blocks would not give the text back line for line.
     *
     * @param anchor the document anchor's id
     * @param text   the document's lines as they are to stand
     * @param edit   the edit coordinate whose author and path the edit is written under
     * @return what was written
     * @throws IllegalArgumentException when the store holds no such document, the document was read in
     *                                  as prose elements, its stored blocks disagree with its text, or
     *                                  the text is empty
     */
    public static synchronized Restructured restructure(PublicId anchor, List<String> text, EditCoordinate edit) {
        SharedDocuments.requireEditable(anchor);
        return restructure(anchor, text, edit.getAuthorNidForChanges(), edit.getDefaultPathNid());
    }

    private static Restructured restructure(PublicId anchor, List<String> text, long authorNid, long pathNid) {
        DocumentVocabulary.requirePresent();
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new IllegalArgumentException("The store holds no document " + anchor.idString()));
        if (!VertexReader.isVertexDocument(anchor)) {
            throw new IllegalArgumentException("This document was read in by an older version of Komet. Open it again to change its sections");
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("A document keeps at least one line");
        }
        List<GitDocumentMaterializer.StoredLine> lines = document.lines();
        List<String> file = lines.stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        if (file.equals(text)) {
            return Restructured.NOTHING;
        }
        Document before = IkeDialectParser.parse(file);
        Document after = IkeDialectParser.parse(text);
        List<Block> oldBlocks = structural(before);
        List<GitDocumentMaterializer.StoredBlock> stored = new DocumentOutline(document).nodes().stream().map(DocumentOutline.Node::block).toList();
        if (oldBlocks.size() != stored.size() || !sameKinds(oldBlocks, stored)) {
            throw new IllegalArgumentException("The stored structure disagrees with the document's text; rebuild it from git");
        }
        List<Block> newBlocks = structural(after);

        // Each new line's old line: the lines before and after the change as they stand, those between paired in order.
        int head = 0;
        while (head < file.size() && head < text.size() && file.get(head).equals(text.get(head))) {
            head++;
        }
        int tail = 0;
        while (tail < file.size() - head && tail < text.size() - head && file.get(file.size() - 1 - tail).equals(text.get(text.size() - 1 - tail))) {
            tail++;
        }
        int[] from = new int[text.size()];
        java.util.Arrays.fill(from, -1);
        for (int i = 0; i < head; i++) {
            from[i] = i;
        }
        for (int k = 1; k <= tail; k++) {
            from[text.size() - k] = file.size() - k;
        }
        for (int[] pair : pairLines(file.subList(head, file.size() - tail), text.subList(head, text.size() - tail))) {
            from[head + pair[1]] = head + pair[0];
        }
        int removed = file.size() - (int) java.util.Arrays.stream(from).filter(o -> o >= 0).count();

        // Each new block's old block: of the same kind, beginning on the same line, as a commit names blocks.
        Map<String, Integer> oldByKey = new java.util.HashMap<>();
        int[] oldOwner = new int[file.size()];                    // the old block whose first line each old line is, or -1
        java.util.Arrays.fill(oldOwner, -1);
        for (int i = 0; i < oldBlocks.size(); i++) {
            int first = namingLine(oldBlocks.get(i));
            if (oldBlocks.get(i).kind() != Block.Kind.DOCUMENT && first >= 1) {
                oldByKey.putIfAbsent(oldBlocks.get(i).kind() + ":" + (first - 1), i);
                if (oldOwner[first - 1] < 0 || oldBlocks.get(i).children().isEmpty()) {
                    oldOwner[first - 1] = i;                     // the innermost block that begins there: the one whose words they are
                }
            }
        }
        int[] oldOf = new int[newBlocks.size()];
        java.util.Arrays.fill(oldOf, -1);
        boolean[] claimed = new boolean[oldBlocks.size()];
        Map<Block, Integer> index = new java.util.IdentityHashMap<>();
        for (int j = 0; j < newBlocks.size(); j++) {
            Block block = newBlocks.get(j);
            index.put(block, j);
            int first = namingLine(block);
            Integer old = block.kind() == Block.Kind.DOCUMENT ? Integer.valueOf(0)
                    : first >= 1 && from[first - 1] >= 0 ? oldByKey.get(block.kind() + ":" + from[first - 1]) : null;
            if (old != null && !claimed[old] && oldBlocks.get(old).kind() == block.kind()) {
                oldOf[j] = old;
                claimed[old] = true;
            }
        }

        // What each block contains, as the materializer reads it from the text: its child blocks, its own lines, and
        // each blank line in the deepest block that covers it. A structured open block is one block of lines.
        Map<Block, Block> outer = new java.util.IdentityHashMap<>();
        for (Block block : after.blocks()) {
            if (structuredOpen(block.kind(), block.parameters())) {
                block.flatten().stream().filter(b -> b != block).forEach(b -> outer.putIfAbsent(b, block));
            }
        }
        Map<Block, int[]> spans = new java.util.HashMap<>();
        VertexMaterializer.spanOf(after.root(), spans);
        Map<Integer, Block> owner = new java.util.HashMap<>();
        for (Block block : after.blocks()) {
            for (int line : block.lines()) {
                owner.put(line, block);
            }
        }
        // a member is a line, by its index, or a block, by minus its index and one; with the line it stands at
        Map<Block, List<long[]>> members = new java.util.IdentityHashMap<>();
        for (Block block : newBlocks) {
            List<long[]> own = new ArrayList<>();
            if (!structuredOpen(block.kind(), block.parameters())) {
                for (Block child : block.children()) {
                    own.add(new long[] {child.firstLine(), -1 - index.get(child)});
                }
            }
            members.put(block, own);
        }
        for (int line = 1; line <= text.size(); line++) {
            Block parent = owner.get(line);
            if (parent == null) {
                parent = VertexMaterializer.deepestCovering(after.root(), line, spans);
            }
            members.get(outer.getOrDefault(parent, parent)).add(new long[] {line, line - 1});
        }
        members.values().forEach(own -> own.sort((a, b) -> Long.compare(a[0], b[0])));
        List<Integer> order = new ArrayList<>();
        inOrder(newBlocks.getFirst(), newBlocks, members, order);
        for (int i = 0; i < text.size(); i++) {
            if (order.size() != text.size() || order.get(i) != i) {
                throw new IllegalArgumentException("The blocks this text has would not give its lines back in their order, so the change is made in the document's file");
            }
        }

        Transaction transaction = pending(anchor).orElseGet(() -> {
            Transaction made = Transaction.make("Edit document " + anchor.idString());
            made.externalBasis(GIT_BASIS + document.commit());
            return made;
        });
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        SemanticEntityVersion rootHead = GitDocumentMaterializer.latest(semantic(anchorNid), true);
        StampEntity<?> stamp = transaction.getStamp(State.ACTIVE, Long.MAX_VALUE, authorNid, rootHead.moduleNid(), pathNid);
        PublicId pattern = EntityHandle.get(semantic(anchorNid).patternNid()).expectEntity().publicId();

        // The lines: a new one is provisional, one whose text or reading changed gets a pending version.
        List<LineRoles.Role> oldRoles = LineRoles.of(before);
        List<LineRoles.Role> newRoles = LineRoles.of(after);
        long[] lineNids = new long[text.size()];
        int changed = 0;
        int added = 0;
        for (int i = 0; i < text.size(); i++) {
            LineRoles.Role role = newRoles.get(i);
            if (from[i] < 0) {
                PublicId id = PublicIds.newRandom();
                lineNids[i] = writeNew(transaction, id, pattern, anchorNid, stamp,
                        Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], role.meaning(), role.properties())));
                added++;
                continue;
            }
            long nid = lines.get(from[i]).nid();
            lineNids[i] = nid;
            if (file.get(from[i]).equals(text.get(i)) && sameRole(oldRoles.get(from[i]), role)) {
                continue;
            }
            Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>(role.properties());
            if (vertexOf(GitDocumentMaterializer.latest(semantic(nid), true)) instanceof EntityVertex was
                    && was.properties().get(KometConcept.DOCUMENT_ELEMENT_MEMBERS.nid()) instanceof dev.ikm.tinkar.common.id.LongIdList references) {
                properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, references);
            }
            PublicId id = EntityHandle.get(nid).expectEntity().publicId();
            writeVersion(transaction, nid, stamp, Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], role.meaning(), properties)));
            changed++;
        }

        // The blocks: a new one is provisional; one that stays gets a pending version where it changed.
        long[] blockNids = new long[newBlocks.size()];
        PublicId[] blockIds = new PublicId[newBlocks.size()];
        for (int j = 0; j < newBlocks.size(); j++) {
            if (oldOf[j] >= 0) {
                blockNids[j] = stored.get(oldOf[j]).nid();
            } else {
                blockIds[j] = PublicIds.newRandom();
                blockNids[j] = EntityService.get().nidForSemantic(pattern, blockIds[j]);
            }
        }
        Map<Block, int[]> oldSpans = new java.util.HashMap<>();
        VertexMaterializer.spanOf(before.root(), oldSpans);
        Set<Long> lineSet = lines.stream().map(GitDocumentMaterializer.StoredLine::nid).collect(java.util.stream.Collectors.toSet());
        int blocksEdited = 0;
        int blocksAdded = 0;
        for (int j = 0; j < newBlocks.size(); j++) {
            Block block = newBlocks.get(j);
            List<Long> tree = new ArrayList<>();
            for (long[] member : members.get(block)) {
                tree.add(member[1] >= 0 ? lineNids[(int) member[1]] : blockNids[(int) (-1 - member[1])]);
            }
            int[] range = textRange(block, spans, text);
            String words = range == null ? "" : String.join("\n", text.subList(range[0] - 1, range[1]));
            if (oldOf[j] < 0) {
                Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>(VertexMaterializer.ownProperties(after, block));
                properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(tree.stream().mapToLong(Long::longValue).toArray()));
                if (VertexMaterializer.segmentsAvailable() && range != null) {
                    // the sentences of the block these words were in, where it is gone: a paragraph made a heading keeps its sentence
                    int first = namingLine(block);
                    int was = first >= 1 && from[first - 1] >= 0 ? oldOwner[from[first - 1]] : -1;
                    List<GitDocumentMaterializer.StoredSentence> had = was >= 0 && !claimed[was]
                            ? document.sentences().getOrDefault(stored.get(was).nid(), List.of()) : List.of();
                    long[] content = editSentences(transaction, stamp, had, text, range[0] - 1, range[1] - range[0] + 1, pattern, anchorNid);
                    if (content.length > 0) {
                        properties.put(KometConcept.BLOCK_CONTENT, LongIds.list.of(content));
                    }
                }
                writeNew(transaction, blockIds[j], pattern, anchorNid, stamp, Lists.immutable.of(VertexMaterializer.value(
                        blockIds[j].asUuidArray()[0], AsciiDocModelTerms.kind(block.kind()), properties)));
                blocksAdded++;
                continue;
            }
            Block old = oldBlocks.get(oldOf[j]);
            GitDocumentMaterializer.StoredBlock was = stored.get(oldOf[j]);
            boolean structured = structuredOpen(block.kind(), block.parameters());
            // a structured open block stands as its lines or as the blocks AsciiDoc reads in it: the same while its lines are
            boolean sameMembers = structured ? linesOf(document, was, lineSet).map(tree::equals).orElse(false) : was.tree().equals(tree);
            boolean sameOwn = VertexMaterializer.ownProperties(before, old).equals(VertexMaterializer.ownProperties(after, block));
            int[] oldRange = textRange(old, oldSpans, file);
            boolean sameWords = words.equals(oldRange == null ? "" : String.join("\n", file.subList(oldRange[0] - 1, oldRange[1])));
            if (sameMembers && sameOwn && sameWords) {
                continue;
            }
            EntityVertex vertex = vertexOf(GitDocumentMaterializer.latest(semantic(was.nid()), true));
            Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>();
            vertex.properties().forEachKeyValue((key, value) -> properties.put(EntityProxy.Concept.make(key), value));
            if (!sameOwn) {
                Set<Long> own = VertexMaterializer.ownPropertyMeanings(block.kind());
                properties.keySet().removeIf(key -> own.contains(key.nid()));
                properties.putAll(VertexMaterializer.ownProperties(after, block));
            }
            if (!sameMembers) {
                properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(tree.stream().mapToLong(Long::longValue).toArray()));
            }
            if (!sameWords && VertexMaterializer.segmentsAvailable()) {
                long[] content = range == null ? new long[0] : editSentences(transaction, stamp, document.sentences().getOrDefault(was.nid(), List.of()),
                        text, range[0] - 1, range[1] - range[0] + 1, pattern, anchorNid);
                if (content.length > 0 || properties.containsKey(KometConcept.BLOCK_CONTENT)) {
                    properties.put(KometConcept.BLOCK_CONTENT, LongIds.list.of(content));
                }
            }
            PublicId id = EntityHandle.get(was.nid()).expectEntity().publicId();
            writeVersion(transaction, was.nid(), stamp, Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0],
                    EntityProxy.Concept.make(vertex.getMeaningNid()), properties)));
            if (!sameOwn || !sameWords) {
                blocksEdited++;                                   // not a block that only has other blocks in it now
            }
        }
        // The blocks the text no longer has.
        StampEntity<?> retiring = transaction.getStamp(State.INACTIVE, Long.MAX_VALUE, authorNid, rootHead.moduleNid(), pathNid);
        int blocksRemoved = 0;
        for (int i = 1; i < oldBlocks.size(); i++) {
            if (!claimed[i]) {
                writeVersion(transaction, stored.get(i).nid(), retiring, GitDocumentMaterializer.latest(semantic(stored.get(i).nid()), true).fieldValues());
                blocksRemoved++;
            }
        }
        return new Restructured(changed, added, removed, blocksEdited, blocksAdded, blocksRemoved);
    }

    /** The line a block is named by, 1-based: its heading's, else its first; 0 when it has none. */
    private static int namingLine(Block block) {
        return block.headingLine() > 0 ? block.headingLine() : block.firstLine();
    }

    /** Whether two readings of a line agree: its meaning and its properties. */
    private static boolean sameRole(LineRoles.Role a, LineRoles.Role b) {
        if (a.meaning().nid() != b.meaning().nid() || a.properties().size() != b.properties().size()) {
            return false;
        }
        Map<Long, Object> mine = new java.util.HashMap<>();
        a.properties().forEach((key, value) -> mine.put((long) key.nid(), value));
        for (Map.Entry<ConceptFacade, Object> e : b.properties().entrySet()) {
            if (!java.util.Objects.equals(mine.get((long) e.getKey().nid()), e.getValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * The lines a block's words are, 1-based from and to: a block that holds no other, or a structured
     * open block, is all of its lines; one that holds others is its heading, its own lines before the
     * first block in it, from the first that is not blank to the last, as {@link #headingLines} reads
     * the stored block. Null when it has none.
     */
    private static int[] textRange(Block block, Map<Block, int[]> spans, List<String> lines) {
        if (block.children().isEmpty() || structuredOpen(block.kind(), block.parameters())) {
            int[] span = spans.get(block);
            return span == null || span[1] == 0 ? null : span;
        }
        int child = block.children().getFirst().firstLine();
        int first = Integer.MAX_VALUE;
        int last = 0;
        for (int line : block.lines()) {
            if (line < child && !lines.get(line - 1).isBlank()) {
                first = Math.min(first, line);
                last = Math.max(last, line);
            }
        }
        return last == 0 ? null : new int[] {first, last};
    }

    /** The lines under a block, in the order its members and theirs give them. */
    private static void inOrder(Block block, List<Block> blocks, Map<Block, List<long[]>> members, List<Integer> into) {
        for (long[] member : members.get(block)) {
            if (member[1] >= 0) {
                into.add((int) member[1]);
            } else {
                inOrder(blocks.get((int) (-1 - member[1])), blocks, members, into);
            }
        }
    }

    private static final java.util.regex.Pattern HEADING_MARK = java.util.regex.Pattern.compile("^=+\\s+");

    /**
     * The lines that stay, between the lines a change left alone: each pair an old line's index and
     * the new line's. Equal lines pair first, in order. Between two such pairs, a line pairs with
     * the line that has its words with or without a heading's marks, so a paragraph made a heading
     * is the same line; then the lines left pair in order, a line of words never with a blank one.
     * What is left over is removed or added.
     */
    static List<int[]> pairLines(List<String> oldLines, List<String> newLines) {
        List<int[]> pairs = new ArrayList<>();
        List<Integer> gapOld = new ArrayList<>();
        List<Integer> gapNew = new ArrayList<>();
        for (Step step : diff(oldLines, newLines)) {
            switch (step.kind) {
                case KEEP -> {
                    pairGap(oldLines, newLines, gapOld, gapNew, pairs);
                    pairs.add(new int[] {step.oldIndex, step.newIndex});
                }
                case RETEXT -> {
                    gapOld.add(step.oldIndex);
                    gapNew.add(step.newIndex);
                }
                case REMOVE -> gapOld.add(step.oldIndex);
                case INSERT -> gapNew.add(step.newIndex);
            }
        }
        pairGap(oldLines, newLines, gapOld, gapNew, pairs);
        return pairs;
    }

    private static void pairGap(List<String> oldLines, List<String> newLines, List<Integer> gapOld, List<Integer> gapNew, List<int[]> pairs) {
        java.util.Collections.sort(gapOld);
        java.util.Collections.sort(gapNew);
        int[] pairOf = new int[gapOld.size()];
        java.util.Arrays.fill(pairOf, -1);
        boolean[] sameWords = new boolean[gapOld.size()];
        int next = 0;
        for (int i = 0; i < gapOld.size(); i++) {                // the same words, a heading's marks aside
            String words = HEADING_MARK.matcher(oldLines.get(gapOld.get(i))).replaceFirst("").strip();
            for (int j = next; j < gapNew.size() && !words.isEmpty(); j++) {
                if (HEADING_MARK.matcher(newLines.get(gapNew.get(j))).replaceFirst("").strip().equals(words)) {
                    pairOf[i] = j;
                    sameWords[i] = true;
                    next = j + 1;
                    break;
                }
            }
        }
        int oldFrom = 0;                                         // then in order, between those pairs
        int newFrom = 0;
        for (int i = 0; i <= gapOld.size(); i++) {
            if (i < gapOld.size() && !sameWords[i]) {
                continue;
            }
            int newTo = i < gapOld.size() ? pairOf[i] : gapNew.size();
            int j = newFrom;
            for (int k = oldFrom; k < i; k++) {
                boolean blank = oldLines.get(gapOld.get(k)).isBlank();
                for (int q = j; q < newTo; q++) {
                    if (newLines.get(gapNew.get(q)).isBlank() == blank) {
                        pairOf[k] = q;
                        j = q + 1;
                        break;
                    }
                }
            }
            oldFrom = i + 1;
            newFrom = newTo + 1;
        }
        for (int i = 0; i < gapOld.size(); i++) {
            if (pairOf[i] >= 0) {
                pairs.add(new int[] {gapOld.get(i), gapNew.get(pairOf[i])});
            }
        }
        gapOld.clear();
        gapNew.clear();
    }

    /** A block holding only lines, or a structured block, with where they sit in the document: {@code start} to {@code end}, 0-based. */
    private record Leaf(GitDocumentMaterializer.StoredBlock block, List<Long> lines, int start, int end) { }

    /** @throws IllegalArgumentException when the block is not the document's, holds blocks, or its lines are not contiguous */
    private static Leaf leaf(GitDocumentMaterializer.StoredDocument document, long block) {
        GitDocumentMaterializer.StoredBlock stored = document.blocks().get(block);
        if (stored == null) {
            throw new IllegalArgumentException("Block " + block + " is not a block of " + document.anchor().idString());
        }
        List<Long> manifest = document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        List<Long> lines = textLines(document, stored, manifest);
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("A " + stored.kind().name().toLowerCase() + " block holding other blocks is not edited as text");
        }
        int start = manifest.indexOf(lines.getFirst());
        for (int i = 0; i < lines.size(); i++) {
            if (start + i >= manifest.size() || manifest.get(start + i).longValue() != lines.get(i)) {
                throw new IllegalArgumentException("The block's lines are not contiguous in the document");
            }
        }
        return new Leaf(stored, lines, start, start + lines.size() - 1);
    }

    /**
     * Where a new block goes after a block: after its lines, or, after the document's title when
     * the document holds blocks, after its header, so the new block is the first under the title.
     * A document whose blocks are all include lines has no other block to insert after (decision 9
     * of {@code plan-2026-11-28-documents-kept-only-here}). A section that holds blocks is still
     * refused: after a section's heading may mean after the whole section.
     */
    private static Leaf insertionPlace(GitDocumentMaterializer.StoredDocument document, long block) {
        GitDocumentMaterializer.StoredBlock stored = document.blocks().get(block);
        List<Long> manifest = document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        if (stored == null || document.root() == null || stored.nid() != document.root().nid()
                || textLines(document, stored, manifest) != null) {
            return leaf(document, block);
        }
        List<Long> heading = headingLines(document, stored).orElse(List.of());
        if (heading.isEmpty()) {
            return leaf(document, block);                        // says why: a block with no heading of its own
        }
        int start = manifest.indexOf(heading.getFirst());
        for (int i = 0; i < heading.size(); i++) {
            if (start < 0 || start + i >= manifest.size() || manifest.get(start + i).longValue() != heading.get(i)) {
                throw new IllegalArgumentException("The heading's lines are not contiguous in the document");
            }
        }
        return new Leaf(stored, heading, start, start + heading.size() - 1);
    }

    /** The lines a block is edited as: its own, or a structured block's, child blocks included; null when it holds other blocks. */
    static List<Long> textLines(GitDocumentMaterializer.StoredDocument document, GitDocumentMaterializer.StoredBlock block, List<Long> manifest) {
        Set<Long> lineNids = Set.copyOf(manifest);
        if (lineNids.containsAll(block.members())) {
            return block.members();
        }
        return VertexReader.isVertexDocument(document.anchor()) && StructuredBlocks.kindOf(block).isPresent()
                ? linesOf(document, block, lineNids).orElse(null) : null;
    }

    /**
     * The heading of a block that contains other blocks: its own lines before its first child block,
     * from the first that is not blank to the last, with any blank line between them. A section's
     * are its anchor, title and attribute lines and its heading line; the document's are its
     * header, the attribute entries and the title, author and revision lines. The blank lines
     * before the first child stay as they are.
     *
     * @param document the stored document
     * @param block    one of its blocks
     * @return the heading's line nids in order; empty when the block contains no other block, or has
     *         no line of its own before the first that is not blank
     */
    static Optional<List<Long>> headingLines(GitDocumentMaterializer.StoredDocument document, GitDocumentMaterializer.StoredBlock block) {
        List<Long> before = new ArrayList<>();
        for (long member : block.tree()) {                       // blank lines included, which a vertex block's members leave out
            Optional<GitDocumentMaterializer.StoredLine> line = document.line(member);
            if (line.isPresent()) {
                before.add(member);
                continue;
            }
            if (!document.blocks().containsKey(member)) {
                return Optional.empty();
            }
            int first = 0;
            int last = before.size() - 1;
            while (first <= last && document.line(before.get(first)).orElseThrow().text().isBlank()) {
                first++;
            }
            while (last >= first && document.line(before.get(last)).orElseThrow().text().isBlank()) {
                last--;
            }
            return first > last ? Optional.empty() : Optional.of(List.copyOf(before.subList(first, last + 1)));
        }
        return Optional.empty();
    }

    /**
     * The edited text of a heading: the whole file parsed, and the edited block in it.
     *
     * @param levelled whether a section has another level in the edited text, so blocks are in other sections
     */
    private record HeadingParse(Document document, Block block, boolean levelled) { }

    /**
     * Checks that a heading's new lines leave the document's blocks as they were, each of the same
     * kind, so the edit is of the heading and not of what blocks there are.
     *
     * @return the edited file parsed, with the block the heading belongs to, and whether a section
     *         has another level
     * @throws IllegalArgumentException when the new lines would add or remove a block
     */
    private static HeadingParse sameStructure(GitDocumentMaterializer.StoredDocument document, GitDocumentMaterializer.StoredBlock block,
                                              int start, int count, List<String> newLines) {
        List<String> file = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        List<String> edited = new ArrayList<>(file.subList(0, start));
        edited.addAll(newLines);
        edited.addAll(file.subList(start + count, file.size()));
        List<Block> before = structural(IkeDialectParser.parse(file));
        Document parsed = IkeDialectParser.parse(edited);
        List<Block> after = structural(parsed);
        List<GitDocumentMaterializer.StoredBlock> stored = new DocumentOutline(document).nodes().stream().map(DocumentOutline.Node::block).toList();
        int index = -1;
        for (int i = 0; i < stored.size(); i++) {
            if (stored.get(i).nid() == block.nid()) {
                index = i;
            }
        }
        boolean same = index >= 0 && before.size() == stored.size() && before.size() == after.size();
        boolean levelled = false;
        for (int i = 0; same && i < before.size(); i++) {
            same = before.get(i).kind() == after.get(i).kind();
            levelled |= before.get(i).level() != after.get(i).level();
        }
        if (!same) {
            throw new IllegalArgumentException("The new heading would add or remove a block of the document, such as a section."
                    + " A heading's marks give it another level; Format makes a paragraph a heading, or a heading a paragraph");
        }
        return new HeadingParse(parsed, after.get(index), levelled);
    }

    /**
     * The parsed blocks as the stored outline counts them: a structured open block is one block,
     * whose text AsciiDoc reads into child blocks and an edit holds as lines, so the two agree
     * whichever it stands as.
     */
    static List<Block> structural(Document parsed) {
        Set<Block> inside = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Block block : parsed.blocks()) {
            if (structuredOpen(block.kind(), block.parameters())) {
                block.flatten().stream().filter(b -> b != block).forEach(inside::add);
            }
        }
        return parsed.blocks().stream().filter(b -> !inside.contains(b)).toList();
    }

    static boolean structuredOpen(Block.Kind kind, String parameters) {
        return kind == Block.Kind.OPEN && StructuredBlocks.style(parameters).flatMap(StructuredBlocks::kindFor).isPresent();
    }

    static boolean sameKinds(List<Block> parsed, List<GitDocumentMaterializer.StoredBlock> stored) {
        for (int i = 0; i < parsed.size(); i++) {
            if (parsed.get(i).kind() != stored.get(i).kind()) {
                return false;
            }
        }
        return true;
    }

    /** The parsed block whose children hold {@code child}. */
    private static Block parentOf(Block root, Block child) {
        for (Block block : root.flatten()) {
            if (block.children().contains(child)) {
                return block;
            }
        }
        throw new IllegalArgumentException("The new block has no parent in the text");
    }

    /** The stored block whose members hold {@code child}. */
    private static Optional<GitDocumentMaterializer.StoredBlock> parentOf(GitDocumentMaterializer.StoredDocument document, long child) {
        return document.blocks().values().stream().filter(b -> b.members().contains(child) || b.tree().contains(child)).findFirst();
    }

    /** The member of {@code parent} that is, or holds, {@code block}: what a block inserted after {@code block} follows in the parent. */
    private static long childOfContaining(GitDocumentMaterializer.StoredDocument document, GitDocumentMaterializer.StoredBlock parent, long block) {
        long current = block;
        while (!parent.members().contains(current) && !parent.tree().contains(current)) {
            GitDocumentMaterializer.StoredBlock up = parentOf(document, current)
                    .orElseThrow(() -> new IllegalArgumentException("The block to insert after is not inside the new block's parent"));
            current = up.nid();
        }
        return current;
    }

    /** A pending version of a block vertex with new Members, its meaning and other properties kept. */
    private static void writeBlockMembers(Transaction transaction, StampEntity<?> stamp, GitDocumentMaterializer.StoredDocument document,
                                          long block, List<Long> members) {
        EntityVertex vertex = vertexOf(GitDocumentMaterializer.latest(semantic(block), true));
        Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>();
        vertex.properties().forEachKeyValue((key, value) -> properties.put(EntityProxy.Concept.make(key), value));
        properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(members.stream().mapToLong(Long::longValue).toArray()));
        PublicId id = EntityHandle.get(block).expectEntity().publicId();
        writeVersion(transaction, block, stamp, Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0],
                EntityProxy.Concept.make(vertex.getMeaningNid()), properties)));
    }

    /**
     * Every line of a structured open block, its child blocks' included, in document order: an
     * {@code [anf]} block over {@code --} holds its content as AsciiDoc does, in child blocks, and
     * is still edited as the text it is. The edit's new version of the block holds its lines
     * directly, and the child blocks leave the document with it, as the next materialization of
     * the committed file reads the content into children again.
     *
     * @return the lines, empty when a member is neither a line nor a block of lines
     */
    private static Optional<List<Long>> linesOf(GitDocumentMaterializer.StoredDocument document, GitDocumentMaterializer.StoredBlock block,
                                                Set<Long> lineNids) {
        List<Long> lines = new ArrayList<>();
        for (long member : block.members()) {
            if (lineNids.contains(member)) {
                lines.add(member);
                continue;
            }
            GitDocumentMaterializer.StoredBlock child = document.blocks().get(member);
            Optional<List<Long>> childLines = child == null ? Optional.empty() : linesOf(document, child, lineNids);
            if (childLines.isEmpty()) {
                return Optional.empty();
            }
            lines.addAll(childLines.get());
        }
        return Optional.of(lines);
    }

    /** The edit under an author and path given directly: the edit coordinate's, or, on a rebase, the edit's own. */
    private static Edit editBlock(PublicId anchor, long block, String text, long authorNid, long pathNid) {
        DocumentVocabulary.requirePresent();
        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(anchor, true)
                .orElseThrow(() -> new IllegalArgumentException("The store holds no document " + anchor.idString()));
        GitDocumentMaterializer.StoredBlock stored = document.blocks().get(block);
        if (stored == null) {
            throw new IllegalArgumentException("Block " + block + " is not a block of " + anchor.idString());
        }
        List<Long> manifest = new ArrayList<>(document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList());
        boolean vertices = VertexReader.isVertexDocument(anchor);
        List<Long> oldNids = textLines(document, stored, manifest);
        boolean heading = false;
        if (oldNids == null || oldNids.isEmpty()) {
            // A block that contains other blocks, a section or the document, is edited as its heading.
            oldNids = headingLines(document, stored).orElseThrow(() -> new IllegalArgumentException("This " + stored.kind().name().toLowerCase()
                    + " contains other blocks and has no heading before them, so it is changed in git"));
            if (!vertices) {
                throw new IllegalArgumentException("This document was read in by an older version of Komet. Open it again to edit its headings");
            }
            heading = true;
        }
        int start = manifest.indexOf(oldNids.getFirst());
        for (int i = 0; i < oldNids.size(); i++) {
            if (start + i >= manifest.size() || manifest.get(start + i).longValue() != oldNids.get(i)) {
                throw new IllegalArgumentException("The block's lines are not contiguous in the document");
            }
        }
        List<String> newLines = text.lines().toList();
        if (newLines.isEmpty()) {
            throw new IllegalArgumentException("A block keeps at least one line; removing a block is not an edit of its text");
        }
        List<String> oldLines = oldNids.stream().map(nid -> document.line(nid).orElseThrow().text()).toList();
        List<Step> steps = diff(oldLines, newLines);
        if (steps.stream().allMatch(step -> step.kind == Kind.KEEP)) {
            return new Edit(block, 0, 0, 0);
        }
        HeadingParse parsed = heading ? sameStructure(document, stored, start, oldNids.size(), newLines) : null;
        if (parsed != null && parsed.levelled() || !heading && vertices && stored.kind() == Block.Kind.SECTION) {
            // the heading's marks give its section another level, so the blocks after it are in another section; or the
            // section contains no block yet, and is its heading, whose words are its title: the blocks are written as
            // the text has them
            List<String> file = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
            List<String> edited = new ArrayList<>(file.subList(0, start));
            edited.addAll(newLines);
            edited.addAll(file.subList(start + oldNids.size(), file.size()));
            Restructured done = restructure(anchor, edited, authorNid, pathNid);
            return new Edit(block, done.changed(), done.added(), done.removed());
        }

        Transaction transaction = pending(anchor).orElseGet(() -> {
            Transaction made = Transaction.make("Edit document " + anchor.idString());
            made.externalBasis(GIT_BASIS + document.commit());     // kept in the transaction's record (#1308)
            return made;
        });
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        long manifestNid = vertices ? 0 : manifestNid(anchor);
        // The edit is written in the document's own module: the manifest's, or the root vertex's.
        SemanticEntityVersion head = GitDocumentMaterializer.latest(semantic(vertices ? anchorNid : manifestNid), true);
        StampEntity<?> stamp = transaction.getStamp(State.ACTIVE, Long.MAX_VALUE, authorNid, head.moduleNid(), pathNid);
        if (vertices) {
            return editVertices(transaction, stamp, document, block, oldNids, start, steps, newLines, anchorNid, parsed);
        }
        List<Long> newNids = new ArrayList<>();
        int changed = 0;
        int added = 0;
        int removed = 0;
        for (Step step : steps) {
            switch (step.kind) {
                case KEEP -> newNids.add(oldNids.get(step.oldIndex));
                case RETEXT -> {
                    long nid = oldNids.get(step.oldIndex);
                    writeVersion(transaction, nid, stamp, Lists.immutable.of(newLines.get(step.newIndex)));
                    newNids.add(nid);
                    changed++;
                }
                case INSERT -> {
                    newNids.add(writeNew(transaction, PublicIds.newRandom(), KometPattern.PROSE_ELEMENT_PATTERN.publicId(),
                            anchorNid, stamp, Lists.immutable.of(newLines.get(step.newIndex))));
                    added++;
                }
                case REMOVE -> removed++;
            }
        }
        List<Long> order = new ArrayList<>(manifest.subList(0, start));
        order.addAll(newNids);
        order.addAll(manifest.subList(start + oldNids.size(), manifest.size()));
        writeVersion(transaction, manifestNid, stamp, Lists.immutable.of(LongIds.list.of(order.stream().mapToLong(Long::longValue).toArray())));
        SemanticEntityVersion blockHead = GitDocumentMaterializer.latest(semantic(block), true);
        List<Object> blockFields = new ArrayList<>(blockHead.fieldValues().castToList());
        blockFields.set(4, LongIds.list.of(newNids.stream().mapToLong(Long::longValue).toArray()));
        writeVersion(transaction, block, stamp, Lists.immutable.ofAll(blockFields));
        return new Edit(block, changed, added, removed);
    }

    /**
     * The edit of a document stored as semantic vertices (IKE-Network/ike-issues#1313): a revised
     * line is a new version of the same line vertex, an inserted line a new vertex of the
     * document's own pattern, and the block a new version whose Members are its lines in their
     * new order. A removed line just leaves the block's Members; the commit that carries the edit
     * retires it. Each written line's meaning and properties are those its text has in the edited
     * file, classified as the materializer classifies them; a revised line keeps the references
     * hanging from it, which stay as committed, as they do in the prose-element model.
     *
     * <p>A heading's edit, when {@code heading} is the block as the edited text parses it, keeps the
     * block's other Members, its child blocks and the lines after the heading, and writes the
     * properties the heading gives the block again ({@link VertexMaterializer#ownProperties}): a
     * section's title, the document's title and topic attributes.
     */
    private static Edit editVertices(Transaction transaction, StampEntity<?> stamp, GitDocumentMaterializer.StoredDocument document,
                                     long block, List<Long> oldNids, int start, List<Step> steps, List<String> newLines, long anchorNid,
                                     HeadingParse heading) {
        List<String> file = new ArrayList<>(document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList());
        List<String> edited = new ArrayList<>(file.subList(0, start));
        edited.addAll(newLines);
        edited.addAll(file.subList(start + oldNids.size(), file.size()));
        List<LineRoles.Role> roles = LineRoles.of(IkeDialectParser.parse(edited));
        long patternNid = semantic(anchorNid).patternNid();
        PublicId pattern = EntityHandle.get(patternNid).expectEntity().publicId();
        List<Long> newNids = new ArrayList<>();
        int changed = 0;
        int added = 0;
        int removed = 0;
        for (Step step : steps) {
            switch (step.kind) {
                case KEEP -> newNids.add(oldNids.get(step.oldIndex));
                case RETEXT -> {
                    long nid = oldNids.get(step.oldIndex);
                    LineRoles.Role role = roles.get(start + step.newIndex);
                    Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>(role.properties());
                    if (vertexOf(GitDocumentMaterializer.latest(semantic(nid), true)) instanceof EntityVertex before
                            && before.properties().get(KometConcept.DOCUMENT_ELEMENT_MEMBERS.nid()) instanceof dev.ikm.tinkar.common.id.LongIdList references) {
                        properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, references);
                    }
                    PublicId id = EntityHandle.get(nid).expectEntity().publicId();
                    writeVersion(transaction, nid, stamp, Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], role.meaning(), properties)));
                    newNids.add(nid);
                    changed++;
                }
                case INSERT -> {
                    LineRoles.Role role = roles.get(start + step.newIndex);
                    PublicId id = PublicIds.newRandom();
                    newNids.add(writeNew(transaction, id, pattern, anchorNid, stamp,
                            Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], role.meaning(), role.properties()))));
                    added++;
                }
                case REMOVE -> removed++;
            }
        }
        EntityVertex blockVertex = vertexOf(GitDocumentMaterializer.latest(semantic(block), true));
        Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>();
        blockVertex.properties().forEachKeyValue((key, value) -> properties.put(EntityProxy.Concept.make(key), value));
        List<Long> members = newNids;
        if (heading != null) {
            // the heading's lines in place of the old ones, among the block's other members as its tree lists them:
            // its child blocks, and the blank lines that the views leave out of a block's members
            List<Long> kept = document.blocks().get(block).tree();
            int at = kept.indexOf(oldNids.getFirst());
            members = new ArrayList<>(kept.subList(0, at));
            members.addAll(newNids);
            members.addAll(kept.subList(at + oldNids.size(), kept.size()));
            java.util.Set<Long> own = VertexMaterializer.ownPropertyMeanings(heading.block().kind());
            properties.keySet().removeIf(key -> own.contains(key.nid()));
            properties.putAll(VertexMaterializer.ownProperties(heading.document(), heading.block()));
        }
        properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(members.stream().mapToLong(Long::longValue).toArray()));
        if (VertexMaterializer.segmentsAvailable()) {
            long[] content = editSentences(transaction, stamp, document.sentences().getOrDefault(block, List.of()), edited, start,
                    newLines.size(), pattern, anchorNid);
            if (content.length > 0 || properties.containsKey(KometConcept.BLOCK_CONTENT)) {
                properties.put(KometConcept.BLOCK_CONTENT, LongIds.list.of(content));
            }
        }
        PublicId blockId = EntityHandle.get(block).expectEntity().publicId();
        writeVersion(transaction, block, stamp, Lists.immutable.of(VertexMaterializer.value(blockId.asUuidArray()[0],
                EntityProxy.Concept.make(blockVertex.getMeaningNid()), properties)));
        return new Edit(block, changed, added, removed);
    }

    /**
     * The edited block's sentences, paired with those it had by {@link TextPairing}, as a commit of
     * the file will pair them: a sentence whose text changed gets a pending version under its own
     * identity, a new one a provisional vertex until a commit names it, and one the edit removed
     * just leaves the block's Content. A sentence's inline elements are kept where their kind and
     * text are unchanged, in order; others are written new, provisional like the sentence.
     *
     * @return the block's Content: its sentences' nids in order
     */
    private static long[] editSentences(Transaction transaction, StampEntity<?> stamp, List<GitDocumentMaterializer.StoredSentence> before,
                                        List<String> edited, int start, int count, PublicId pattern, long anchorNid) {
        Segmenter.Segmentation found = Segmenter.of(IkeDialectParser.parse(edited));
        List<Integer> mine = new ArrayList<>();
        for (int i = 0; i < found.sentences().size(); i++) {
            Segmenter.Sentence sentence = found.sentences().get(i);
            if (sentence.note() < 0 && sentence.lines().getFirst() >= start + 1 && sentence.lines().getLast() <= start + count) {
                mine.add(i);
            }
        }
        List<String> texts = mine.stream().map(i -> found.sentences().get(i).text()).toList();
        int[] map = TextPairing.pair(before.stream().map(GitDocumentMaterializer.StoredSentence::text).toList(), texts);
        long[] content = new long[texts.size()];
        for (int j = 0; j < texts.size(); j++) {
            Segmenter.Sentence sentence = found.sentences().get(mine.get(j));
            GitDocumentMaterializer.StoredSentence old = map[j] >= 0 ? before.get(map[j]) : null;
            if (old != null && old.text().equals(sentence.text())) {
                content[j] = old.nid();                          // unchanged, however its lines moved
                continue;
            }
            long[] members = inlineMembers(transaction, stamp, found, sentence, old == null ? List.of() : old.inlines(), pattern, anchorNid);
            Map<ConceptFacade, Object> properties = new java.util.LinkedHashMap<>();
            properties.put(KometConcept.SEGMENT_TEXT, sentence.text());
            if (members.length > 0) {
                properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(members));
            }
            if (old != null) {
                PublicId id = EntityHandle.get(old.nid()).expectEntity().publicId();
                writeVersion(transaction, old.nid(), stamp, Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], KometConcept.SENTENCE, properties)));
                content[j] = old.nid();
            } else {
                PublicId id = PublicIds.newRandom();
                content[j] = writeNew(transaction, id, pattern, anchorNid, stamp,
                        Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], KometConcept.SENTENCE, properties)));
            }
        }
        return content;
    }

    /** A revised or new sentence's top-level inline elements: an old one kept where kind and text match in order, else a new vertex. */
    private static long[] inlineMembers(Transaction transaction, StampEntity<?> stamp, Segmenter.Segmentation found, Segmenter.Sentence sentence,
                                        List<GitDocumentMaterializer.StoredInline> before, PublicId pattern, long anchorNid) {
        List<Long> members = new ArrayList<>();
        int next = 0;
        for (int index : sentence.inlines()) {
            Segmenter.Inline inline = found.inlines().get(index);
            if (inline.parent() >= 0) {
                continue;                                        // nested: written with its parent
            }
            long meaning = VertexMaterializer.inlineMeaning(inline.element()).nid();
            int match = -1;
            for (int k = next; k < before.size(); k++) {
                if (before.get(k).meaningNid() == meaning && before.get(k).text().equals(inline.text())) {
                    match = k;
                    break;
                }
            }
            if (match >= 0) {
                members.add(before.get(match).nid());
                next = match + 1;
                continue;
            }
            members.add(writeInline(transaction, stamp, found, index, pattern, anchorNid));
        }
        return members.stream().mapToLong(Long::longValue).toArray();
    }

    /** A new inline element vertex, provisional until a commit names it, with its nested elements. */
    private static long writeInline(Transaction transaction, StampEntity<?> stamp, Segmenter.Segmentation found, int index, PublicId pattern,
                                    long anchorNid) {
        Segmenter.Inline inline = found.inlines().get(index);
        List<Long> nested = new ArrayList<>();
        for (int i = index + 1; i < found.inlines().size(); i++) {
            if (found.inlines().get(i).parent() == index) {
                nested.add(writeInline(transaction, stamp, found, i, pattern, anchorNid));
            }
        }
        Map<ConceptFacade, Object> properties = VertexMaterializer.inlineProperties(inline);
        if (!nested.isEmpty()) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, LongIds.list.of(nested.stream().mapToLong(Long::longValue).toArray()));
        }
        PublicId id = PublicIds.newRandom();
        return writeNew(transaction, id, pattern, anchorNid, stamp,
                Lists.immutable.of(VertexMaterializer.value(id.asUuidArray()[0], VertexMaterializer.inlineMeaning(inline.element()), properties)));
    }

    private static EntityVertex vertexOf(SemanticEntityVersion version) {
        return version != null && !version.fieldValues().isEmpty() && version.fieldValues().get(0) instanceof EntityVertex v ? v : null;
    }

    /**
     * @param anchor the document anchor's id
     * @return the transaction holding the document's pending edit, if any
     */
    public static Optional<Transaction> pending(PublicId anchor) {
        for (SemanticEntityVersion version : pendingVersions(anchor)) {
            Optional<Transaction> transaction = Transaction.forVersion(version);
            if (transaction.isPresent()) {
                return transaction;
            }
        }
        return Optional.empty();
    }

    /**
     * The STAMPs of a document's versions, newest first: one for each commit that was read in from
     * git and for each save of a document kept only in this knowledge base, as the History view
     * lists them for a document with no file (decision 2 of
     * {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28). They are
     * read from the versions of the document's own pattern's semantics, for a document stored as
     * vertices, else from its manifest's; a pending edit is not one.
     *
     * @param anchor the document anchor's id
     * @return the STAMPs, newest first; empty when the knowledge base does not contain the document
     */
    public static List<StampEntity<?>> versions(PublicId anchor) {
        java.util.Set<Long> stamps = new java.util.LinkedHashSet<>();
        if (anchor == null || !PrimitiveData.get().hasPublicId(anchor)) {
            return List.of();
        }
        java.util.function.Consumer<Iterable<?>> collect = versions -> {
            for (Object o : versions) {
                if (o instanceof SemanticEntityVersion v && !v.uncommitted()) {
                    stamps.add(v.stampNid());
                }
            }
        };
        if (VertexReader.isVertexDocument(anchor)) {
            long patternNid = semantic(EntityService.get().nidForPublicId(anchor)).patternNid();
            EntityService.get().forEachSemanticOfPattern(patternNid, s -> collect.accept(s.versions()));
        } else {
            long manifestNid = manifestNid(anchor);
            if (manifestNid != 0) {
                collect.accept(semantic(manifestNid).versions());
            }
        }
        List<StampEntity<?>> found = new ArrayList<>();
        for (long nid : stamps) {
            EntityService.get().getStamp(nid).ifPresent(found::add);
        }
        found.sort(java.util.Comparator.comparingLong((StampEntity<?> s) -> s.time()).reversed());
        return List.copyOf(found);
    }

    /**
     * The uncommitted versions a pending edit wrote, one transaction's under one STAMP: the
     * manifest's, or, for a document stored as vertices, those of its own pattern's semantics,
     * which hold that document's vertices and nothing else (IKE-Network/ike-issues#1313).
     */
    private static List<SemanticEntityVersion> pendingVersions(PublicId anchor) {
        List<SemanticEntityVersion> found = new ArrayList<>();
        if (anchor == null || !PrimitiveData.get().hasPublicId(anchor)) {
            return found;
        }
        if (VertexReader.isVertexDocument(anchor)) {
            long patternNid = semantic(EntityService.get().nidForPublicId(anchor)).patternNid();
            EntityService.get().forEachSemanticOfPattern(patternNid, s -> {
                for (Object o : s.versions()) {
                    if (o instanceof SemanticEntityVersion v && v.uncommitted() && !v.canceled()) {
                        found.add(v);
                    }
                }
            });
            return found;
        }
        long manifestNid = manifestNid(anchor);
        if (manifestNid == 0) {
            return found;
        }
        for (SemanticEntityVersion version : semantic(manifestNid).versions()) {
            if (version.uncommitted() && !version.canceled()) {
                found.add(version);
            }
        }
        return found;
    }

    /**
     * Whose pending edit keeps this person from editing the document: another author's, since a
     * change is never made on top of a change nobody has settled, unless the document is paired
     * with an assistant conversation, whose two authors share one pending edit.
     *
     * @param anchor the document anchor's id
     * @param edit   the edit coordinate of the one who would edit
     * @return the author in the way, empty when the edit may go ahead
     */
    public static OptionalLong blockingAuthor(PublicId anchor, EditCoordinate edit) {
        OptionalLong author = pendingAuthor(anchor);
        return author.isPresent() && author.getAsLong() != edit.getAuthorNidForChanges() && !DocumentPairing.paired(anchor)
                ? author : OptionalLong.empty();
    }

    /**
     * Whether a pending edit of a document is kept by a git commit, so that its card's bar has Commit
     * beside Save. A document kept in this knowledge base alone, and one read from a folder without
     * git, have no commit: Save keeps their edit (IKE-Network/ike-issues#1313). The card's bar and
     * whoever tells a person how to keep an edit read this one rule, so both use the card's own word.
     *
     * @param document the document, as loaded from the store
     * @return whether Commit is how its edit is recorded; false when Save alone keeps it
     */
    public static boolean committable(GitDocumentMaterializer.StoredDocument document) {
        return !VertexMaterializer.textRevision(document.commit()) && !SharedDocuments.keptHereOnly(document.anchor());
    }

    /**
     * As {@link #committable(GitDocumentMaterializer.StoredDocument)}, for a document named by its anchor:
     * read as its card reads it, with its pending edit, so the answer is the one the card's bar shows.
     *
     * @param anchor the document's anchor
     * @return whether Commit is how its edit is recorded; true for a document the store cannot read
     */
    public static boolean committable(PublicId anchor) {
        return GitDocumentMaterializer.load(anchor, true).map(DocumentEditor::committable).orElse(true);
    }

    /**
     * The clause an edit's result ends with: where the edit stands until the person keeps it, in the
     * word of the document's own card. The four edit actions end their result with it, the card shows
     * that result as its status, and what passes the result on can take the clause off again.
     *
     * @param anchor the document's anchor
     * @return the clause, a sentence's end with its full stop
     */
    public static String untilKept(PublicId anchor) {
        return committable(anchor) ? "uncommitted until you commit the document in git."
                : "pending until you save the document with Save: it has no git history here, so there is no commit to make.";
    }

    /** How a pending edit of a document is settled before anyone else edits it, as a refusal says it. */
    static String settledBy(PublicId anchor) {
        return committable(anchor) ? "committed in git or discarded" : "saved or discarded";
    }

    /** What the editor of a block says, beside its own Save, of where a saved edit stays until it is kept. */
    static String savedEditsHint(GitDocumentMaterializer.StoredDocument document) {
        return document == null || committable(document) ? "Saved edits stay uncommitted in Komet until you commit the document in git."
                : "Saved edits stay pending in Komet until you save the document, with Save in the bar at the bottom.";
    }

    /**
     * @param anchor the document anchor's id
     * @return the author of the document's pending edit, if one is pending
     */
    public static OptionalLong pendingAuthor(PublicId anchor) {
        if (pending(anchor).isEmpty()) {
            return OptionalLong.empty();
        }
        SemanticEntityVersion pendingVersion = pendingVersion(anchor);
        return pendingVersion == null ? OptionalLong.empty() : OptionalLong.of(pendingVersion.stamp().authorNid());
    }

    /**
     * Every author who wrote into the document's pending edit: one, or, on a document paired with an
     * assistant conversation, the person and the assistant. Each author who edits takes a STAMP of their
     * own in the edit's transaction, even where they rewrote a version the other had written, so the
     * transaction's STAMPs name them all.
     *
     * @param anchor the document anchor's id
     * @return the authors' nids; empty when no edit is pending
     */
    public static Set<Long> pendingAuthors(PublicId anchor) {
        Optional<Transaction> transaction = pending(anchor);
        if (transaction.isEmpty()) {
            return Set.of();
        }
        Set<Long> authors = new java.util.LinkedHashSet<>();
        transaction.get().forEachStampInTransaction(uuid -> {
            PublicId stamp = PublicIds.of(uuid);
            if (PrimitiveData.get().hasPublicId(stamp)) {
                EntityHandle.get(stamp).ifStamp(found -> authors.add(found.authorNid()));
            }
        });
        return Set.copyOf(authors);
    }

    /**
     * Whether the document's pending edit is the assistant's own work: every author who wrote into it is
     * the Komet assistant. Committed, it has the person's assistant as git author and the person as
     * committer (IKE-Network/ike-issues#1399); an edit the person wrote into, alone or beside the
     * assistant, is committed as the person's (KEC, 2026-11-21).
     *
     * @param anchor the document anchor's id
     * @return {@code true} when an edit is pending and the assistant alone wrote it
     */
    public static boolean assistantsOwn(PublicId anchor) {
        return pendingAuthors(anchor).equals(Set.of(KometConcept.KOMET_ASSISTANT.nid()));
    }

    /**
     * Cancels the document's pending edit, so the document reads as committed again, and takes
     * back the knowledge its structured blocks added for it ({@link BlockKnowledge#withdraw},
     * IKE-Network/ike-issues#1501). A block whose knowledge was pending before the edit is
     * written again by {@link BlockKnowledge#restate}, which the caller runs where a view is at
     * hand.
     *
     * @param anchor the document anchor's id
     * @return whether there was a pending edit to cancel
     */
    public static synchronized boolean cancel(PublicId anchor) {
        Optional<Transaction> transaction = pending(anchor);
        if (transaction.isPresent()) {
            Optional<GitDocumentMaterializer.StoredDocument> discarded = GitDocumentMaterializer.load(anchor, true);
            discarded.ifPresent(pending -> keep(anchor, pending));
            transaction.get().cancel();
            BlockKnowledge.withdraw(anchor, transaction.get(), discarded);
        }
        return transaction.isPresent();
    }

    /**
     * Cancels the document's pending edit when it changes nothing: the document's text with the
     * edit is its text as committed, which taking every edit back with Undo leaves. An edit that
     * changes nothing is not one to commit, and git has nothing to record for it. Nothing is kept
     * to restore, and what an earlier Discard kept stays as it is.
     *
     * @param anchor the document anchor's id
     * @return whether a pending edit that changed nothing was cancelled
     */
    public static synchronized boolean cancelUnchanged(PublicId anchor) {
        Optional<Transaction> transaction = pending(anchor);
        if (transaction.isEmpty()) {
            return false;
        }
        Optional<List<String>> edited = GitDocumentExporter.export(anchor, true).map(GitDocumentExporter.Exported::lines);
        Optional<List<String>> committed = GitDocumentExporter.export(anchor, false).map(GitDocumentExporter.Exported::lines);
        if (edited.isEmpty() || !edited.equals(committed)) {
            return false;
        }
        transaction.get().cancel();
        return true;
    }

    /**
     * What settling a pending edit found.
     *
     * @param settled       whether a pending edit was settled: a commit newer than the one it was
     *                      made against, and touching the blocks it edits, has been materialized
     * @param rebased       whether the pending edit was carried forward instead, onto a newer commit
     *                      that touches none of the blocks it edits; it stays pending
     * @param carried       whether the commit holds the document exactly as the pending edit had it
     * @param notCarried    lines written in Komet that the commit does not hold, in document order;
     *                      their pending versions are cancelled with the rest
     * @param committedOnly lines the commit holds that the pending edit did not: edits made to the
     *                      file outside Komet, or lines the edit removed that the person kept
     */
    public record Settlement(boolean settled, boolean rebased, boolean carried, List<String> notCarried, List<String> committedOnly) {

        static final Settlement NONE = new Settlement(false, false, false, List.of(), List.of());
        static final Settlement REBASED = new Settlement(false, true, false, List.of(), List.of());
    }

    /**
     * Settles the document's pending edit once the person's commit is materialized. The commit
     * is the person's word on the edit: whatever it holds is the document, and every pending
     * version is cancelled, whether the commit carried it or not, so nothing is left pending
     * against an older commit. What the commit did not carry, and what it holds that the edit did
     * not, is reported. The lines are matched in order, so a line repeated in the document (a
     * listing delimiter, a list marker) pairs with its counterpart by position, never by its text
     * alone.
     *
     * <p>Nothing is settled while the document's latest commit is still the one the edit was made
     * against: the edit is still being made. Nor is anything settled by a commit that touches none
     * of the edited blocks (a pull of someone else's work, the person's own commit to another part
     * of the file): the edit is carried forward onto that commit and stays pending. A commit touches
     * a block when the block, or any line it held when the edit was made, has a committed version
     * newer than the edit's base; the walker's line identities make that exact.
     *
     * @param anchor the document anchor's id
     * @return what settling found
     */
    public static synchronized Settlement settle(PublicId anchor) {
        Optional<Transaction> transaction = pending(anchor);
        if (transaction.isEmpty()) {
            return Settlement.NONE;
        }
        String base = baseCommit(transaction.get());
        GitDocumentMaterializer.StoredDocument committed = GitDocumentMaterializer.load(anchor, false).orElseThrow();
        if (committed.commit().equals(base)) {
            return Settlement.NONE;
        }
        GitDocumentMaterializer.StoredDocument pending = GitDocumentMaterializer.load(anchor, true).orElseThrow();
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        long baseTime = baseTime(anchorNid, base);
        List<Long> edited = editedBlocks(pending);
        // A block added or deleted leaves a pending version on a block that holds blocks; such an edit
        // is not carried forward onto a foreign commit, since it is not a block's text: it is settled
        // against the commit, and what the commit did not carry is reported.
        boolean textual = edited.stream().allMatch(b -> Set.copyOf(pending.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList())
                .containsAll(pending.blocks().get(b).members()));
        if (baseTime != Long.MIN_VALUE && !edited.isEmpty() && textual && edited.stream().noneMatch(b -> touchedSince(b, baseTime))) {
            return rebase(anchor, transaction.get(), pending, edited);
        }
        List<String> committedLines = committed.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        // The edit as the person made it: each line they edited as they wrote it, every other line as
        // it stood at the edit's base. A line keeps its identity when a commit revises it
        // (IKE-Network/ike-issues#1313), so its latest committed text may be the commit's, not theirs.
        List<String> pendingLines = pending.lines().stream()
                .map(line -> line.latest().time() == Long.MAX_VALUE || baseTime == Long.MIN_VALUE ? line.text() : textAt(line.nid(), baseTime, line.text()))
                .toList();
        boolean[][] matched = matchInOrder(pendingLines, committedLines);
        List<String> notCarried = new ArrayList<>();
        for (int i = 0; i < pendingLines.size(); i++) {
            if (!matched[0][i] && pending.lines().get(i).latest().time() == Long.MAX_VALUE) {
                notCarried.add(pendingLines.get(i));
            }
        }
        List<String> committedOnly = new ArrayList<>();
        for (int j = 0; j < committedLines.size(); j++) {
            if (!matched[1][j]) {
                committedOnly.add(committedLines.get(j));
            }
        }
        keep(anchor, pending);
        transaction.get().cancel();
        return new Settlement(true, false, committedLines.equals(pendingLines), List.copyOf(notCarried), List.copyOf(committedOnly));
    }

    /** How a kept edit's block is found in the document as now committed. */
    /** A line's text as of a time: its latest committed version no later than then, else its current text. */
    private static String textAt(long lineNid, long time, String current) {
        SemanticEntityVersion at = null;
        for (Object o : EntityHandle.get(lineNid).expectSemantic().versions()) {
            SemanticEntityVersion v = (SemanticEntityVersion) o;
            if (!v.canceled() && v.time() != Long.MAX_VALUE && v.time() <= time && (at == null || v.time() >= at.time())) {
                at = v;
            }
        }
        return at == null ? current : GitDocumentMaterializer.lineText(at);
    }

    public enum Match {
        /** The block it edited still exists under its identity; it is restored there without asking. */
        EXACT,
        /** The block's identity is gone and exactly one block of its kind lies where it was: the person confirms it. */
        CONFIRM,
        /** The block's identity is gone and more than one block, or none, could be it: the person picks one or cancels. */
        CHOOSE
    }

    /**
     * An edit that was cancelled, by settling against a commit that did not carry all of it or by
     * discarding it, and can be brought back as pending.
     *
     * @param index      the edit's place among the document's kept edits, which {@link #restore(PublicId, Map)} takes
     * @param match      how its block was found
     * @param target     the block it would be restored over: the block itself when {@link Match#EXACT}, the one
     *                   candidate when {@link Match#CONFIRM}, 0 when {@link Match#CHOOSE}
     * @param candidates the blocks it could be restored over, for the person to pick from when the block's identity
     *                   is gone: those of its kind between the lines it sat between, or every block of its kind when
     *                   none lies there
     * @param lines      the edit's lines, the lines it left alone as now committed where they still are
     * @param author     the edit's author
     * @param path       the edit's path
     */
    public record Restorable(int index, Match match, long target, List<Long> candidates, List<Kept> lines, long author, long path) {

        /** @return the block's text with the edit restored over it, the untouched lines taken from {@code over} */
        public String text(GitDocumentMaterializer.StoredDocument over) {
            List<String> text = new ArrayList<>();
            for (Kept line : lines) {
                if (line.edited()) {
                    text.add(line.text());
                } else {
                    line.nid().stream().mapToObj(over::line).flatMap(Optional::stream)
                            .map(GitDocumentMaterializer.StoredLine::text).forEach(text::add);
                }
            }
            return String.join("\n", text);
        }
    }

    /**
     * One line of a kept edit.
     *
     * @param nid    the line's nid, when the store still holds it
     * @param edited whether the edit wrote it
     * @param text   the edited text, when it did
     */
    public record Kept(OptionalLong nid, boolean edited, String text) { }

    /** Where cancelled edits are kept, one node per document, in the knowledge base's configuration preferences. */
    private static final String RESTORABLE = "network/ike/komet/claude/restorable-edits";

    /**
     * The cancelled edits that could be brought back. A cancelled version is withdrawn from its
     * record when the record is read, so what an edit wrote is kept when it is cancelled, in the
     * knowledge base's configuration preferences, which survive a restart but stay with that store:
     * for each edited block, its identity and kind, the unedited lines it sat between, and its lines
     * in order, with whether the edit wrote each and, if so, its text. Restored, each line the edit
     * wrote comes from the edit and each line it left alone from the document as now committed, so
     * what the commit changed there stays.
     *
     * <p>Where the block went is explicit. When its identity still exists it is the block
     * ({@link Match#EXACT}). When a commit rewrote the line it took its identity from, the block is
     * new, and only the person can say which it is: exactly one block of its kind between the lines
     * it sat between is offered for confirmation ({@link Match#CONFIRM}); several, or none, are
     * offered to choose from ({@link Match#CHOOSE}). An edit whose restored text equals its block's
     * committed text is not listed.
     *
     * @param anchor the document anchor's id
     * @return the restorable edits, in document order
     */
    public static List<Restorable> restorable(PublicId anchor) {
        Optional<GitDocumentMaterializer.StoredDocument> loaded = GitDocumentMaterializer.load(anchor, false);
        if (loaded.isEmpty()) {
            return List.of();
        }
        GitDocumentMaterializer.StoredDocument committed = loaded.get();
        KometPreferences kept = keptEdits(anchor);
        List<Long> order = committed.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        List<Restorable> found = new ArrayList<>();
        int blocks = Integer.parseInt(kept.get("blocks", "0"));
        for (int k = 0; k < blocks; k++) {
            String b = "b." + k + ".";
            if (kept.get(b + "id", "").isEmpty()) {
                continue;                                        // restored or cancelled away
            }
            List<Kept> lines = new ArrayList<>();
            int members = Integer.parseInt(kept.get(b + "size", "0"));
            for (int i = 0; i < members; i++) {
                String m = b + "m." + i + ".";
                lines.add(new Kept(nidOf(kept.get(m + "id", "")), Boolean.parseBoolean(kept.get(m + "edited", "false")),
                        kept.get(m + "text", "")));
            }
            OptionalLong author = nidOf(kept.get(b + "author", ""));
            OptionalLong path = nidOf(kept.get(b + "path", ""));
            if (author.isEmpty() || path.isEmpty()) {
                continue;
            }
            String kind = kept.get(b + "kind", "");
            OptionalLong blockNid = nidOf(kept.get(b + "id", ""));
            Restorable restorable;
            if (blockNid.isPresent() && committed.blocks().containsKey(blockNid.getAsLong())) {
                restorable = new Restorable(k, Match.EXACT, blockNid.getAsLong(), List.of(blockNid.getAsLong()), List.copyOf(lines),
                        author.getAsLong(), path.getAsLong());
            } else {
                List<Long> between = between(committed, kind, nidOf(kept.get(b + "after", "")), nidOf(kept.get(b + "before", "")));
                if (between.size() == 1) {
                    restorable = new Restorable(k, Match.CONFIRM, between.getFirst(), between, List.copyOf(lines),
                            author.getAsLong(), path.getAsLong());
                } else {
                    List<Long> candidates = between.isEmpty() ? ofKind(committed, kind) : between;
                    restorable = new Restorable(k, Match.CHOOSE, 0, candidates, List.copyOf(lines), author.getAsLong(), path.getAsLong());
                }
            }
            if (restorable.match() != Match.CHOOSE) {
                GitDocumentMaterializer.StoredBlock block = committed.blocks().get(restorable.target());
                List<String> current = block.members().stream()
                        .map(nid -> committed.line(nid).map(GitDocumentMaterializer.StoredLine::text).orElse(null))
                        .filter(java.util.Objects::nonNull).toList();
                if (String.join("\n", current).equals(restorable.text(committed))) {
                    continue;                                    // the commit carried it
                }
            }
            found.add(restorable);
        }
        found.sort(java.util.Comparator.comparingInt(r -> r.candidates().isEmpty() ? Integer.MAX_VALUE
                : order.indexOf(committed.blocks().get(r.candidates().getFirst()).members().getFirst())));
        return List.copyOf(found);
    }

    /**
     * Brings back the kept edits whose block still exists ({@link Match#EXACT}); the others wait for
     * the person to confirm or pick their block, through {@link #restore(PublicId, Map)}.
     *
     * @param anchor the document anchor's id
     * @return how many blocks were restored
     */
    public static synchronized int restore(PublicId anchor) {
        Map<Integer, Long> exact = new java.util.LinkedHashMap<>();
        for (Restorable r : restorable(anchor)) {
            if (r.match() == Match.EXACT) {
                exact.put(r.index(), r.target());
            }
        }
        return restore(anchor, exact);
    }

    /**
     * Brings kept edits back as pending over the blocks the person confirmed or picked: each edit's
     * restored text is written over its block as now committed, in a pending transaction based on the
     * document's latest commit, under the edit's own author and path. Where the commit changed a line
     * the edit also changed, the edit's text stands over it as pending, for the person to resolve
     * before committing. The edits restored are no longer kept; the rest stay restorable.
     *
     * @param anchor  the document anchor's id
     * @param targets the block to restore each edit over, by {@link Restorable#index()}; an edit not
     *                named stays kept
     * @return how many blocks were restored
     * @throws IllegalArgumentException when a target is not one of the edit's candidates
     */
    public static synchronized int restore(PublicId anchor, Map<Integer, Long> targets) {
        GitDocumentMaterializer.StoredDocument committed = GitDocumentMaterializer.load(anchor, false).orElseThrow();
        int restored = 0;
        for (Restorable r : restorable(anchor)) {
            Long target = targets.get(r.index());
            if (target == null) {
                continue;
            }
            if (!r.candidates().contains(target)) {
                throw new IllegalArgumentException("Block " + target + " is not one this edit can be restored over");
            }
            editBlock(anchor, target, r.text(committed), r.author(), r.path());
            forget(anchor, r.index());
            restored++;
        }
        return restored;
    }

    /** Keeps what the pending edit wrote, block by block, before its transaction is cancelled. */
    private static void keep(PublicId anchor, GitDocumentMaterializer.StoredDocument pending) {
        List<Long> edited = editedBlocks(pending);
        SemanticEntityVersion manifest = pendingVersion(anchor);
        KometPreferences kept = keptEdits(anchor);
        clear(kept, anchor);
        if (manifest == null) {
            return;
        }
        List<GitDocumentMaterializer.StoredLine> order = pending.lines();
        kept.put("blocks", Integer.toString(edited.size()));
        for (int k = 0; k < edited.size(); k++) {
            String b = "b." + k + ".";
            List<Long> members = pending.blocks().get(edited.get(k)).members();
            int first = indexOf(order, members.getFirst());
            int last = indexOf(order, members.getLast());
            if (first < 0 || last < 0 || members.stream().anyMatch(m -> pending.line(m).isEmpty())) {
                continue;                                        // a block holding blocks, left pending by an insertion or deletion: not a text to restore
            }
            kept.put(b + "id", uuidOf(edited.get(k)));
            kept.put(b + "kind", pending.blocks().get(edited.get(k)).kind().name());
            kept.put(b + "author", uuidOf(manifest.stamp().authorNid()));
            kept.put(b + "path", uuidOf(manifest.stamp().pathNid()));
            kept.put(b + "size", Integer.toString(members.size()));
            // The committed lines the block sat between, with text: a blank line is too common to
            // anchor on, since a commit may pair it with another blank on either side of an insertion.
            for (int i = first - 1; i >= 0; i--) {
                if (order.get(i).latest().time() != Long.MAX_VALUE && !order.get(i).text().isBlank()) {
                    kept.put(b + "after", uuidOf(order.get(i).nid()));
                    break;
                }
            }
            for (int i = last + 1; i < order.size(); i++) {
                if (order.get(i).latest().time() != Long.MAX_VALUE && !order.get(i).text().isBlank()) {
                    kept.put(b + "before", uuidOf(order.get(i).nid()));
                    break;
                }
            }
            for (int i = 0; i < members.size(); i++) {
                String m = b + "m." + i + ".";
                Optional<GitDocumentMaterializer.StoredLine> line = pending.line(members.get(i));
                boolean written = line.map(l -> l.latest().time() == Long.MAX_VALUE).orElse(false);
                kept.put(m + "id", uuidOf(members.get(i)));
                kept.put(m + "edited", Boolean.toString(written));
                if (written) {
                    kept.put(m + "text", line.get().text());
                }
            }
        }
        flush(kept);
    }

    private static int indexOf(List<GitDocumentMaterializer.StoredLine> lines, long nid) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).nid() == nid) {
                return i;
            }
        }
        return -1;
    }

    /** The blocks of a kind that start strictly between two lines of the committed document. */
    private static List<Long> between(GitDocumentMaterializer.StoredDocument committed, String kind, OptionalLong after, OptionalLong before) {
        List<Long> order = committed.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        int from = after.isPresent() ? order.indexOf(after.getAsLong()) : -1;
        int to = before.isPresent() ? order.indexOf(before.getAsLong()) : order.size();
        if ((after.isPresent() && from < 0) || (before.isPresent() && to < 0)) {
            return List.of();                                    // a line it sat between is gone too
        }
        List<Long> found = new ArrayList<>();
        for (GitDocumentMaterializer.StoredBlock block : committed.blocks().values()) {
            if (block.kind().name().equals(kind) && !block.members().isEmpty()) {
                int at = order.indexOf(block.members().getFirst());
                if (at > from && at < to) {
                    found.add(block.nid());
                }
            }
        }
        found.sort(java.util.Comparator.comparingInt(n -> order.indexOf(committed.blocks().get(n).members().getFirst())));
        return found;
    }

    /** Every block of a kind, in document order. */
    private static List<Long> ofKind(GitDocumentMaterializer.StoredDocument committed, String kind) {
        return between(committed, kind, OptionalLong.empty(), OptionalLong.empty());
    }

    /** Drops one kept edit, leaving the others restorable. */
    private static void forget(PublicId anchor, int index) {
        KometPreferences kept = keptEdits(anchor);
        kept.put("b." + index + ".id", "");
        flush(kept);
    }

    private static void clear(KometPreferences kept, PublicId anchor) {
        try {
            kept.clear();
        } catch (java.util.prefs.BackingStoreException e) {
            LOG.warn("Could not clear the kept edit of {}", anchor.idString(), e);
        }
    }

    private static KometPreferences keptEdits(PublicId anchor) {
        return KometPreferencesImpl.getConfigurationRootPreferences().node(RESTORABLE + "/" + anchor.asUuidArray()[0]);
    }

    private static void flush(KometPreferences preferences) {
        try {
            preferences.flush();
        } catch (java.util.prefs.BackingStoreException e) {
            LOG.warn("Could not save the kept edit", e);
        }
    }

    private static String uuidOf(long nid) {
        return EntityHandle.get(nid).orNull() instanceof dev.ikm.tinkar.entity.Entity<?> entity
                ? entity.publicId().asUuidArray()[0].toString() : "";
    }

    private static OptionalLong nidOf(String uuid) {
        if (uuid.isEmpty()) {
            return OptionalLong.empty();
        }
        PublicId id = PublicIds.of(java.util.UUID.fromString(uuid));
        return PrimitiveData.get().hasPublicId(id) ? OptionalLong.of(PrimitiveData.nid(id)) : OptionalLong.empty();
    }

    /**
     * The time of the commit the document's pending edit was made against, which a pending read of
     * a document stored as vertices reads the unedited tree at; {@link Long#MAX_VALUE} when no edit
     * is pending or its base is not in the store.
     *
     * @param anchor the document anchor's id
     * @return the base time
     */
    static long pendingBase(PublicId anchor) {
        Optional<Transaction> transaction = pending(anchor);
        if (transaction.isEmpty()) {
            return Long.MAX_VALUE;
        }
        if (SharedDocuments.keptHereOnly(anchor) || VertexMaterializer.textRevision(baseCommit(transaction.get()))) {
            // No git commit can arrive while the edit is pending, so every committed version, each save after the
            // version the edit names among them, is what the edit was made on: a document kept only in this knowledge
            // base (plan-2026-11-28-documents-kept-only-here, decision 2), or a file in a folder without git, whose
            // saves were otherwise hidden by the next edit and written back as they were before it.
            return Long.MAX_VALUE;
        }
        long time = baseTime(EntityService.get().nidForPublicId(anchor), baseCommit(transaction.get()));
        return time == Long.MIN_VALUE ? Long.MAX_VALUE : time;
    }

    /** A version the pending edit wrote, whose STAMP names the edit's author and path; {@code null} when none is pending. */
    private static SemanticEntityVersion pendingVersion(PublicId anchor) {
        List<SemanticEntityVersion> versions = pendingVersions(anchor);
        return versions.isEmpty() ? null : versions.getLast();
    }

    /**
     * Carries the pending edit forward onto the newest commit: each edited block's pending text is
     * written again over the block as now committed, in a new pending transaction based on that
     * commit, under the edit's own author and path; the old transaction is cancelled.
     */
    private static Settlement rebase(PublicId anchor, Transaction old, GitDocumentMaterializer.StoredDocument pending, List<Long> edited) {
        List<String> texts = new ArrayList<>();
        for (long block : edited) {
            texts.add(pending.blocks().get(block).members().stream()
                    .map(nid -> pending.line(nid).map(GitDocumentMaterializer.StoredLine::text).orElse(""))
                    .collect(java.util.stream.Collectors.joining("\n")));
        }
        SemanticEntityVersion pendingVersion = pendingVersion(anchor);
        long author = pendingVersion.stamp().authorNid();
        long path = pendingVersion.stamp().pathNid();
        // The edit goes on in a new transaction: what its blocks added to the knowledge base stays the edit's.
        BlockKnowledge.carrying(anchor, old, () -> {
            old.cancel();
            for (int i = 0; i < edited.size(); i++) {
                editBlock(anchor, edited.get(i), texts.get(i), author, path);
            }
        });
        return Settlement.REBASED;
    }

    /** The blocks with a pending version, in document order. */
    private static List<Long> editedBlocks(GitDocumentMaterializer.StoredDocument pending) {
        List<Long> edited = new ArrayList<>();
        for (GitDocumentMaterializer.StoredBlock block : pending.blocks().values()) {
            if (block.stamp().time() == Long.MAX_VALUE) {
                edited.add(block.nid());
            }
        }
        List<Long> order = pending.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        edited.sort(java.util.Comparator.comparingInt(b -> order.indexOf(pending.blocks().get(b).members().getFirst())));
        return edited;
    }

    /**
     * Whether a commit since the base touched a block: the block, or a line it held at the base,
     * has a committed version newer than the base.
     */
    private static boolean touchedSince(long block, long baseTime) {
        SemanticEntityVersion atBase = null;
        for (SemanticEntityVersion version : semantic(block).versions()) {
            if (version.canceled() || version.time() == Long.MAX_VALUE) {
                continue;
            }
            if (version.time() > baseTime) {
                return true;
            }
            if (atBase == null || version.time() > atBase.time()) {
                atBase = version;
            }
        }
        if (atBase == null) {
            return true;
        }
        long[] heldAtBase = vertexOf(atBase) instanceof EntityVertex vertex ? VertexReader.members(vertex)
                : ((dev.ikm.tinkar.common.id.LongIdList) atBase.fieldValues().get(4)).toArray();
        for (long line : heldAtBase) {
            for (SemanticEntityVersion version : semantic(line).versions()) {
                if (!version.canceled() && version.time() != Long.MAX_VALUE && version.time() > baseTime) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The time of the commit an edit was made against, from the git-source version recording it. */
    private static long baseTime(long anchorNid, String base) {
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion version : source.versions()) {
                if (!version.canceled() && version.time() != Long.MAX_VALUE && version.fieldValues().size() > 1
                        && base.equals(String.valueOf(version.fieldValues().get(1)))) {
                    return version.time();
                }
            }
        }
        return Long.MIN_VALUE;
    }

    /**
     * Which lines of each list the longest common subsequence pairs, in order.
     *
     * @return {@code [0]} for the first list, {@code [1]} for the second
     */
    static boolean[][] matchInOrder(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        boolean[][] matched = {new boolean[n], new boolean[m]};
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a.get(i).equals(b.get(j))) {
                matched[0][i++] = true;
                matched[1][j++] = true;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return matched;
    }

    /** How an edit's external basis names the git commit it was made against. */
    private static final String GIT_BASIS = "git:";

    /**
     * The commit an edit was made against: its transaction's external basis, which the
     * transaction's record keeps across a restart (IKE-Network/ike-issues#1308).
     */
    private static String baseCommit(Transaction transaction) {
        String basis = transaction.externalBasis();
        return basis.startsWith(GIT_BASIS) ? basis.substring(GIT_BASIS.length()) : "";
    }

    private static long manifestNid(PublicId anchor) {
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        return EntityService.get().semanticsForComponentOfPattern(anchorNid, KometPattern.JOURNAL_MANIFEST_PATTERN.nid())
                .findFirst().map(SemanticEntity::nid).orElse(0L);
    }

    @SuppressWarnings("unchecked")
    private static SemanticEntity<SemanticEntityVersion> semantic(long nid) {
        return (SemanticEntity<SemanticEntityVersion>) EntityHandle.get(nid).expectSemantic();
    }

    private static void writeVersion(Transaction transaction, long nid, StampEntity<?> stamp, ImmutableList<Object> values) {
        SemanticRecord record = (SemanticRecord) EntityHandle.get(nid).orNull();
        // a component has one pending version: on a paired document's shared edit, a second author rewrites it in place
        long written = stamp.nid();
        for (SemanticVersionRecord version : record.versions()) {
            if (version.uncommitted() && !version.canceled() && version.state() == stamp.state()) {
                written = version.stampNid();
            }
        }
        SemanticRecord updated = record.with(new SemanticVersionRecord(record, written, values)).build();
        transaction.addComponent(updated);
        EntityService.get().putEntity(updated);
    }

    private static long writeNew(Transaction transaction, PublicId id, PublicId pattern, long referencedNid,
                                 StampEntity<?> stamp, ImmutableList<Object> values) {
        long nid = EntityService.get().nidForSemantic(pattern, id);
        PublicIdentifierRecord identifier = PublicIdentifierRecord.make(id);
        RecordListBuilder<SemanticVersionRecord> versions = RecordListBuilder.make();
        SemanticRecord semantic = SemanticRecordBuilder.builder()
                .nid(nid)
                .mostSignificantBits(identifier.mostSignificantBits())
                .leastSignificantBits(identifier.leastSignificantBits())
                .additionalUuidLongs(identifier.additionalUuidLongs())
                .patternNid(EntityService.get().nidForPattern(pattern))
                .referencedComponentNid(referencedNid)
                .versions(versions)
                .build();
        versions.add(SemanticVersionRecordBuilder.builder().chronology(semantic).stampNid(stamp.nid()).fieldValues(values).build());
        SemanticRecord built = SemanticRecordBuilder.builder(semantic).versions(versions.toImmutable()).build();
        transaction.addComponent(built);
        EntityService.get().putEntity(built);
        return nid;
    }

    // ── line matching ──────────────────────────────────────────────────────────

    private enum Kind { KEEP, RETEXT, INSERT, REMOVE }

    private record Step(Kind kind, int oldIndex, int newIndex) { }

    /**
     * Old to new lines: the longest common subsequence of equal lines is kept; between two kept
     * lines, old and new lines pair off as re-texts in order, and what is left over is inserted
     * or removed.
     */
    static List<Step> diff(List<String> oldLines, List<String> newLines) {
        int n = oldLines.size();
        int m = newLines.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = oldLines.get(i).equals(newLines.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<Step> steps = new ArrayList<>();
        int i = 0;
        int j = 0;
        List<Integer> gapOld = new ArrayList<>();
        List<Integer> gapNew = new ArrayList<>();
        while (i < n || j < m) {
            if (i < n && j < m && oldLines.get(i).equals(newLines.get(j))) {
                flush(gapOld, gapNew, steps);
                steps.add(new Step(Kind.KEEP, i++, j++));
            } else if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                gapNew.add(j++);
            } else {
                gapOld.add(i++);
            }
        }
        flush(gapOld, gapNew, steps);
        return steps;
    }

    private static void flush(List<Integer> gapOld, List<Integer> gapNew, List<Step> steps) {
        int pairs = Math.min(gapOld.size(), gapNew.size());
        for (int k = 0; k < pairs; k++) {
            steps.add(new Step(Kind.RETEXT, gapOld.get(k), gapNew.get(k)));
        }
        for (int k = pairs; k < gapOld.size(); k++) {
            steps.add(new Step(Kind.REMOVE, gapOld.get(k), -1));
        }
        for (int k = pairs; k < gapNew.size(); k++) {
            steps.add(new Step(Kind.INSERT, -1, gapNew.get(k)));
        }
        gapOld.clear();
        gapNew.clear();
    }

}
