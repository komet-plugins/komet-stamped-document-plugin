/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document;

import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.ConceptVersionRecord;
import dev.ikm.tinkar.entity.Entity;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.PatternVersionRecord;
import dev.ikm.tinkar.entity.SemanticVersionRecord;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.transaction.CancelVersionTask;
import dev.ikm.tinkar.entity.transaction.Transaction;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the structured blocks of a document's pending edit wrote into the knowledge base, kept so
 * that Discard… takes it back with the edit (IKE-Network/ike-issues#1501).
 *
 * <p>A block's text is kept in the document's own pending transaction. The knowledge the block
 * states ({@link StructuredBlockKind#write}) is not: a statement gets a transaction of its own, a
 * tree's new concepts join an unpublished change the author already has, and a version the author
 * has pending is rewritten where it is. Cancelling the document's transaction reaches none of
 * that. So every write made for a block goes through {@link #write}, which hears each component
 * the write adds to a transaction ({@link Transaction#hearingAdditions}), on the threads that do
 * the writing and no others, and keeps it by document.
 *
 * <p>What is kept for a component is which block's write wrote it, by which author, and whether
 * the document's pending edit added it or only wrote it again:
 * <ul>
 * <li><em>Added by the edit</em>: the transaction did not hold the component before. Discard…
 * withdraws its uncommitted version ({@link #withdraw}), as Unpublished changes discards a
 * change: the whole transaction when it holds nothing else, else that version alone.</li>
 * <li><em>Pending before the edit</em>: an earlier edit of the document, since saved or
 * committed, wrote it and it was not published. The edit rewrote it in place, so there is nothing
 * of the edit's own to withdraw. After Discard… the block is written again from the text as it
 * then reads ({@link #restate}), which puts the pending version back to what the earlier edit
 * stated.</li>
 * </ul>
 * Whether an edit is still the one a component was added by is read from the document's pending
 * transaction, whose identity is kept with the components: once that transaction has ended
 * otherwise than through {@link #withdraw}, the edit was saved or committed, and what it added is
 * pending before the next one. Nothing here publishes: a block's knowledge is published, like
 * every other change, from Unpublished changes.
 *
 * <p>What is kept is in the preferences of this installation, by the components' UUIDs, so it
 * outlasts a restart as the pending edit does.
 */
public final class BlockKnowledge {

    private static final Logger LOG = LoggerFactory.getLogger(BlockKnowledge.class);

    /** Where what the blocks of each document wrote is kept, one node for a document. */
    private static final String KEPT = "network/ike/komet/claude/block-knowledge";
    private static final String ADDED = "added";
    private static final String BEFORE = "before";

    /**
     * The blocks to write again after a discard, by document: found by {@link #withdraw}, which
     * runs where no view is at hand, and written by {@link #restate}.
     */
    private static final Map<UUID, List<Restating>> TO_RESTATE = new ConcurrentHashMap<>();

    private BlockKnowledge() {
    }

    /** One addition heard while a block's knowledge was written. */
    private record Heard(Transaction transaction, long component, boolean first) {
    }

    /**
     * One component a block's write wrote.
     *
     * @param block     the block's UUID
     * @param component the component's UUID
     * @param author    the UUID of the author the write was made as
     * @param added     whether the document's pending edit added it; false when it was pending before
     */
    private record Entry(UUID block, UUID component, UUID author, boolean added) {
    }

    /** What is kept for one document. */
    private static final class Kept {
        /** The pending transaction of the edit the added components belong to; {@code null} when none. */
        private UUID edit;
        private final List<Entry> entries = new ArrayList<>();
        /** The blocks whose knowledge was pending before the edit, and which the edit has written. */
        private final Set<UUID> pendingBefore = new LinkedHashSet<>();
    }

    /**
     * A block to write again after a discard.
     *
     * @param block     the block's nid
     * @param discarded the block's text as the discarded edit had it, which states what the
     *                  knowledge base holds for it
     * @param author    the nid of the author the block's knowledge is written as
     */
    private record Restating(long block, String discarded, long author) {
    }

    /**
     * Writes the knowledge a block states, after the block's text was saved, and keeps what the
     * write wrote so that discarding the document's edit takes it back.
     *
     * @param anchor   the anchor of the document the block is in
     * @param kind     the block's kind
     * @param source   the block's source as saved
     * @param block    the nid of the block's element semantic
     * @param previous the block's text before this edit, empty for a new block
     * @param view     the view its identifiers are read under
     * @param edit     whose change it is, in which module and on which path
     * @return what the write came to, empty when the kind writes nothing
     */
    public static Optional<StructuredBlockKind.Written> write(PublicId anchor, StructuredBlockKind kind, StructuredBlockKind.Source source,
                                                              long block, Optional<String> previous, ViewCalculator view, EditCoordinate edit) {
        Optional<UUID> blockId = uuidOf(block);
        if (blockId.isEmpty()) {
            return kind.write(source, block, previous, view, edit);
        }
        before(anchor, blockId.get());
        List<Heard> heard = Collections.synchronizedList(new ArrayList<>());
        Optional<StructuredBlockKind.Written> written = Transaction.hearingAdditions(
                (transaction, component, first) -> heard.add(new Heard(transaction, component, first)),
                () -> kind.write(source, block, previous, view, edit));
        keep(anchor, blockId.get(), edit.getAuthorNidForChanges(), List.copyOf(heard));
        return written;
    }

    /**
     * Whether the version of a component that is not yet committed is one that a block's write
     * wrote. Such a version states what the block stated, whatever the block's text says since.
     *
     * @param block     the nid of the block's element semantic
     * @param component the component
     * @return whether the component has an uncommitted version that the block wrote
     */
    public static synchronized boolean wrote(long block, PublicId component) {
        Optional<UUID> blockId = uuidOf(block);
        if (blockId.isEmpty() || !(EntityHandle.get(block).orNull() instanceof dev.ikm.tinkar.entity.SemanticEntity<?> element)) {
            return false;
        }
        UUID written = component.asUuidArray()[0];
        return load(PrimitiveData.publicId(element.referencedComponentNid())).entries.stream()
                .anyMatch(entry -> entry.block().equals(blockId.get()) && entry.component().equals(written) && !pendingVersions(entry).isEmpty());
    }

    /**
     * Before a block is written: notes whether knowledge an earlier edit of the block wrote is
     * still pending, since the write may rewrite or cancel it without adding anything.
     */
    private static synchronized void before(PublicId anchor, UUID block) {
        Kept kept = current(anchor);
        if (kept.edit == null) {
            return;
        }
        boolean pending = kept.entries.stream().anyMatch(entry -> !entry.added() && entry.block().equals(block)
                && !pendingVersions(entry).isEmpty());
        if (pending && kept.pendingBefore.add(block)) {
            save(anchor, kept);
        }
    }

    /** Keeps what a block's write was heard to add. */
    private static synchronized void keep(PublicId anchor, UUID block, long author, List<Heard> heard) {
        if (heard.isEmpty()) {
            return;
        }
        Optional<UUID> authorId = uuidOf(author);
        if (authorId.isEmpty()) {
            return;
        }
        Kept kept = current(anchor);
        Optional<Transaction> document = DocumentEditor.pending(anchor);
        boolean changed = false;
        for (Heard one : heard) {
            if (document.isPresent() && document.get().transactionUuid().equals(one.transaction().transactionUuid())) {
                continue;                                        // the document's own text, which its transaction settles
            }
            if (!(EntityHandle.get(one.component()).orNull() instanceof Entity<?> entity) || entity instanceof StampEntity<?>) {
                continue;                                        // never written, or a stamp
            }
            UUID component = entity.publicId().asUuidArray()[0];
            Optional<Entry> known = kept.entries.stream().filter(entry -> entry.component().equals(component)).findFirst();
            if (known.isPresent()) {
                // Known since the write that first wrote it. Written before this edit, it is rewritten by this block now.
                if (!known.get().added() && kept.edit != null && kept.pendingBefore.add(block)) {
                    changed = true;
                }
                continue;
            }
            // Added by this edit only when its transaction did not hold it before, and there is an edit to discard it with.
            boolean added = one.first() && kept.edit != null;
            kept.entries.add(new Entry(block, component, authorId.get(), added));
            if (!one.first() && kept.edit != null) {
                kept.pendingBefore.add(block);
            }
            changed = true;
        }
        if (changed) {
            save(anchor, kept);
        }
    }

    /**
     * Takes back what the blocks of a discarded edit added: called by {@link DocumentEditor#cancel}
     * once the document's own transaction is cancelled. The blocks whose knowledge was pending
     * before the edit are noted for {@link #restate}.
     *
     * @param anchor    the document anchor's id
     * @param edit      the document's pending transaction, now cancelled
     * @param discarded the document as the discarded edit had it
     * @return how many components had a version withdrawn
     */
    static synchronized int withdraw(PublicId anchor, Transaction edit, Optional<StoredDocument> discarded) {
        Kept kept = load(anchor);
        if (kept.entries.isEmpty() && kept.edit == null) {
            return 0;
        }
        if (!edit.transactionUuid().equals(kept.edit)) {
            current(anchor);                                     // an edit since saved: nothing of this one's to take back
            return 0;
        }
        Map<Long, List<EntityVersion>> pending = new LinkedHashMap<>();
        for (Entry entry : kept.entries) {
            if (entry.added()) {
                List<EntityVersion> versions = pendingVersions(entry);
                if (!versions.isEmpty()) {
                    pending.put(versions.getFirst().nid(), versions);
                }
            }
        }
        withdraw(pending);
        List<Restating> restating = new ArrayList<>();
        for (UUID block : kept.pendingBefore) {
            Optional<Long> nid = nidOf(block);
            Optional<UUID> author = kept.entries.stream().filter(entry -> entry.block().equals(block)).map(Entry::author).findFirst();
            Optional<Long> authorNid = author.flatMap(BlockKnowledge::nidOf);
            Optional<StoredBlock> stored = nid.flatMap(n -> discarded.map(document -> document.blocks().get(n)));
            if (stored.isPresent() && authorNid.isPresent()) {
                restating.add(new Restating(nid.get(), String.join("\n", StructuredBlocks.source(discarded.get(), stored.get()).lines()),
                        authorNid.get()));
            }
        }
        if (restating.isEmpty()) {
            TO_RESTATE.remove(anchor.asUuidArray()[0]);
        } else {
            TO_RESTATE.put(anchor.asUuidArray()[0], List.copyOf(restating));
        }
        kept.entries.removeIf(Entry::added);
        kept.pendingBefore.clear();
        kept.edit = null;
        save(anchor, kept);
        return pending.size();
    }

    /**
     * Withdraws the uncommitted versions of components, as Unpublished changes discards changes:
     * a transaction that holds nothing else is cancelled whole, and from one that holds other
     * work each version is cancelled alone, which moves it out of that transaction first.
     */
    private static void withdraw(Map<Long, List<EntityVersion>> pending) {
        Map<Transaction, List<EntityVersion>> byTransaction = new LinkedHashMap<>();
        for (List<EntityVersion> versions : pending.values()) {
            for (EntityVersion version : versions) {
                Optional<Transaction> transaction = Transaction.forVersion(version);
                if (transaction.isPresent()) {
                    byTransaction.computeIfAbsent(transaction.get(), t -> new ArrayList<>()).add(version);
                } else {
                    // Owned by no open transaction: left for Unpublished changes, which adopts such work when the store opens.
                    LOG.warn("A version of {} the discarded edit wrote belongs to no open transaction; it is left pending",
                            PrimitiveData.publicId(version.nid()).idString());
                }
            }
        }
        byTransaction.forEach((transaction, versions) -> {
            if (holdsOnly(transaction, pending.keySet())) {
                transaction.cancel();
                return;
            }
            for (EntityVersion version : versions) {
                CancelVersionTask task = switch (version) {
                    case ConceptVersionRecord concept -> new CancelVersionTask(concept);
                    case SemanticVersionRecord semantic -> new CancelVersionTask(semantic);
                    case PatternVersionRecord pattern -> new CancelVersionTask(pattern);
                    default -> throw new IllegalStateException("Not a concept, semantic or pattern version: " + version);
                };
                try {
                    task.call();
                } catch (Exception e) {
                    throw new IllegalStateException("Could not withdraw what the discarded edit wrote for "
                            + PrimitiveData.publicId(version.nid()).idString(), e);
                }
            }
        });
    }

    /** Whether every component a transaction holds an uncommitted version of is one of the given. */
    private static boolean holdsOnly(Transaction transaction, Set<Long> components) {
        boolean[] only = {true};
        transaction.forEachComponentInTransaction(nid -> {
            if (!only[0] || components.contains(nid)
                    || !(EntityHandle.get(nid).orNull() instanceof Entity<?> entity) || entity instanceof StampEntity<?>) {
                return;
            }
            for (EntityVersion version : entity.versions()) {
                if (version.uncommitted() && !version.canceled()
                        && Transaction.forVersion(version).filter(owner -> owner.transactionUuid().equals(transaction.transactionUuid())).isPresent()) {
                    only[0] = false;
                    return;
                }
            }
        });
        return only[0];
    }

    /**
     * Writes again the blocks whose knowledge was pending before the edit just discarded, from
     * their text as it now reads, so the pending versions state what the document states again.
     * Where that text has a mistake and states nothing, it is the last text that stated something.
     * Call after {@link DocumentEditor#cancel}, off the JavaFX thread.
     *
     * @param anchor the document anchor's id
     * @param view   the view the blocks' identifiers are read under
     * @param edit   in which module and on which path; each block is written as the author its
     *               pending knowledge is by
     * @return what each write came to, in the order the blocks were written
     */
    public static List<StructuredBlockKind.Written> restate(PublicId anchor, ViewCalculator view, EditCoordinate edit) {
        List<Restating> restating = TO_RESTATE.remove(anchor.asUuidArray()[0]);
        if (restating == null) {
            return List.of();
        }
        Optional<StoredDocument> document = GitDocumentMaterializer.load(anchor, true);
        List<StructuredBlockKind.Written> written = new ArrayList<>();
        for (Restating one : restating) {
            Optional<StoredBlock> block = document.map(d -> d.blocks().get(one.block()));
            Optional<StructuredBlockKind> kind = block.flatMap(StructuredBlocks::kindOf);
            if (kind.isEmpty()) {
                continue;
            }
            StructuredBlockKind.Source source = StructuredBlocks.source(document.get(), block.get());
            if (!kind.get().states(source)) {
                // a mistake was saved before the edit: the pending version was what the block stated before the mistake
                Optional<StructuredBlockKind.Source> before = StructuredBlocks.committedTexts(one.block())
                        .map(StructuredBlockKind.Source::of).filter(kind.get()::states).findFirst();
                if (before.isEmpty()) {
                    continue;
                }
                source = before.get();
            }
            write(anchor, kind.get(), source, one.block(), Optional.of(one.discarded()), view, as(one.author(), edit)).ifPresent(written::add);
        }
        return List.copyOf(written);
    }

    /**
     * Writes the knowledge of every structured block the document's pending edit has edited, as
     * the block's author: what Restore as pending needs once the edit's text is back, since
     * Discard… took the edit's knowledge with it. A block whose knowledge already states its
     * text writes nothing.
     *
     * @param anchor the document anchor's id
     * @param view   the view the blocks' identifiers are read under
     * @param edit   in which module and on which path
     * @return what each write came to, in document order
     */
    public static List<StructuredBlockKind.Written> stateEdited(PublicId anchor, ViewCalculator view, EditCoordinate edit) {
        Optional<StoredDocument> pending = GitDocumentMaterializer.load(anchor, true);
        Optional<StoredDocument> committed = GitDocumentMaterializer.load(anchor, false);
        if (pending.isEmpty()) {
            return List.of();
        }
        List<StructuredBlockKind.Written> written = new ArrayList<>();
        for (StoredBlock block : pending.get().blocks().values()) {
            Optional<StructuredBlockKind> kind = StructuredBlocks.kindOf(block);
            if (kind.isEmpty()) {
                continue;
            }
            OptionalLong author = editedBy(pending.get(), block);
            if (author.isEmpty()) {
                continue;
            }
            Optional<String> previous = committed.map(document -> document.blocks().get(block.nid()))
                    .map(before -> String.join("\n", StructuredBlocks.source(committed.get(), before).lines()));
            write(anchor, kind.get(), StructuredBlocks.source(pending.get(), block), block.nid(), previous, view,
                    as(author.getAsLong(), edit)).ifPresent(written::add);
        }
        return List.copyOf(written);
    }

    /**
     * The author of a block's pending edit: of the block's own pending version, or of the first
     * pending line among its lines, since an open block's text sits in the blocks it holds. Empty
     * when nothing of the block is pending.
     */
    private static OptionalLong editedBy(StoredDocument document, StoredBlock block) {
        if (block.stamp().time() == Long.MAX_VALUE) {
            return OptionalLong.of(block.stamp().authorNid());
        }
        return StructuredBlocks.lines(document, block).stream().filter(line -> line.latest().time() == Long.MAX_VALUE)
                .mapToLong(line -> line.latest().authorNid()).findFirst();
    }

    /**
     * Runs work that moves a pending edit into a new transaction, as carrying it forward onto a
     * newer commit does, and keeps what the edit added as the edit's: without this, the old
     * transaction's end would read as the edit having been saved.
     *
     * @param anchor the document anchor's id
     * @param old    the transaction the edit is in before the work
     * @param carry  cancels the old transaction and writes the edit again
     */
    static synchronized void carrying(PublicId anchor, Transaction old, Runnable carry) {
        Kept kept = load(anchor);
        carry.run();
        if (old.transactionUuid().equals(kept.edit)) {
            kept.edit = DocumentEditor.pending(anchor).map(Transaction::transactionUuid).orElse(null);
            if (kept.edit == null) {
                kept.entries.replaceAll(entry -> new Entry(entry.block(), entry.component(), entry.author(), false));
                kept.pendingBefore.clear();
            }
            save(anchor, kept);
        }
    }

    /**
     * Tells the person that a block's text was saved while a change someone else has pending kept
     * what it states out of the knowledge base: a toast in the window of a node, and a line in
     * Warnings and Errors. The document then says what the knowledge base does not, and nothing
     * in the text shows it. With a node, call on the JavaFX thread.
     *
     * @param from    a node in the window the document is shown in, for the toast; {@code null}
     *                when it is shown nowhere, and the line alone is kept
     * @param message the write's sentence, which names the change in the way
     */
    public static void tellBlocked(javafx.scene.Node from, String message) {
        tellBlocked(from, List.of(message));
    }

    /**
     * As {@link #tellBlocked(javafx.scene.Node, String)} for several blocks saved together: a
     * line in Warnings and Errors for each, and one toast for them all. The toast is short,
     * since a toast is one line that does not wrap; each line has the write's whole sentence,
     * what it leaves and what to do.
     *
     * @param from     a node in the window the document is shown in, for the toast; {@code null}
     *                 when it is shown nowhere, and the lines alone are kept
     * @param messages each write's sentence; nothing is told when there are none
     */
    public static void tellBlocked(javafx.scene.Node from, List<String> messages) {
        for (int i = 0; i < messages.size(); i++) {
            boolean last = i == messages.size() - 1;
            DocumentSharing.report(from, "Document block", false, messages.get(i) + " " + BLOCKED_CONSEQUENCE,
                    last ? blockedToast(messages.size()) : null);
        }
    }

    /**
     * What a blocked write leaves and what to do about it, in the words the person is told. The
     * block's own editor is named because its Save states the block again with the text as it
     * is, where a field edited in place saves only a value that changed.
     */
    static final String BLOCKED_CONSEQUENCE = "The block\u2019s text is changed all the same, so the document now says what the"
            + " knowledge base does not. Publish or discard that pending change in Unpublished changes, then choose Edit block"
            + " and press Save: the text can stay as it is.";

    /**
     * The toast's words for blocks whose knowledge was kept out: what happened, and where the
     * reason is.
     *
     * @param blocks how many blocks
     * @return the words, short enough for a toast's one line
     */
    static String blockedToast(int blocks) {
        return (blocks == 1 ? "The block\u2019s text is changed, but what it states was"
                : "The text of " + blocks + " blocks is changed, but what they state was")
                + " not written to the knowledge base. Warnings and Errors says why.";
    }

    /** The edit coordinate's module and path, under another author. */
    private static EditCoordinate as(long author, EditCoordinate edit) {
        return author == edit.getAuthorNidForChanges() ? edit
                : EditCoordinateRecord.make(author, edit.getDefaultModuleNid(), edit.getDefaultPathNid());
    }

    /**
     * What is kept for a document, brought up to the edit now pending: when the edit the added
     * components belong to has ended, it was saved or committed, so they are pending before the
     * next one, and components with nothing pending any more are dropped.
     */
    private static Kept current(PublicId anchor) {
        Kept kept = load(anchor);
        UUID pending = DocumentEditor.pending(anchor).map(Transaction::transactionUuid).orElse(null);
        boolean changed = false;
        if (!java.util.Objects.equals(pending, kept.edit)) {
            kept.entries.replaceAll(entry -> new Entry(entry.block(), entry.component(), entry.author(), false));
            kept.pendingBefore.clear();
            kept.edit = pending;
            changed = true;
        }
        changed |= kept.entries.removeIf(entry -> !entry.added() && pendingVersions(entry).isEmpty());
        if (changed) {
            save(anchor, kept);
        }
        return kept;
    }

    /** The component's uncommitted versions by the author its entry names. */
    private static List<EntityVersion> pendingVersions(Entry entry) {
        Optional<Long> component = nidOf(entry.component());
        Optional<Long> author = nidOf(entry.author());
        if (component.isEmpty() || author.isEmpty() || !(EntityHandle.get(component.get()).orNull() instanceof Entity<?> entity)) {
            return List.of();
        }
        List<EntityVersion> found = new ArrayList<>();
        for (EntityVersion version : entity.versions()) {
            if (version.uncommitted() && !version.canceled() && version.stamp().authorNid() == author.get()) {
                found.add(version);
            }
        }
        return found;
    }

    private static Kept load(PublicId anchor) {
        KometPreferences node = node(anchor);
        Kept kept = new Kept();
        try {
            String edit = node.get("edit", "");
            kept.edit = edit.isEmpty() ? null : UUID.fromString(edit);
            int entries = Integer.parseInt(node.get("entries", "0"));
            for (int i = 0; i < entries; i++) {
                String e = "e." + i + ".";
                kept.entries.add(new Entry(UUID.fromString(node.get(e + "block", "")), UUID.fromString(node.get(e + "component", "")),
                        UUID.fromString(node.get(e + "author", "")), ADDED.equals(node.get(e + "state", BEFORE))));
            }
            int blocks = Integer.parseInt(node.get("blocks", "0"));
            for (int i = 0; i < blocks; i++) {
                kept.pendingBefore.add(UUID.fromString(node.get("b." + i, "")));
            }
        } catch (IllegalArgumentException unreadable) {
            // Read as nothing kept: a later Discard… then leaves what the blocks wrote pending, where Unpublished changes shows it.
            LOG.warn("What the blocks of {} wrote could not be read from the preferences; it is taken as none",
                    anchor.idString(), unreadable);
            return new Kept();
        }
        return kept;
    }

    private static void save(PublicId anchor, Kept kept) {
        KometPreferences node = node(anchor);
        try {
            node.clear();
            if (kept.edit != null) {
                node.put("edit", kept.edit.toString());
            }
            node.put("entries", Integer.toString(kept.entries.size()));
            for (int i = 0; i < kept.entries.size(); i++) {
                Entry entry = kept.entries.get(i);
                String e = "e." + i + ".";
                node.put(e + "block", entry.block().toString());
                node.put(e + "component", entry.component().toString());
                node.put(e + "author", entry.author().toString());
                node.put(e + "state", entry.added() ? ADDED : BEFORE);
            }
            node.put("blocks", Integer.toString(kept.pendingBefore.size()));
            int i = 0;
            for (UUID block : kept.pendingBefore) {
                node.put("b." + i++, block.toString());
            }
            node.flush();
        } catch (java.util.prefs.BackingStoreException e) {
            // Without it a later Discard… leaves what the blocks wrote pending, as before this was kept.
            LOG.warn("Could not keep what the blocks of {} wrote", anchor.idString(), e);
        }
    }

    private static KometPreferences node(PublicId anchor) {
        return KometPreferencesImpl.getConfigurationRootPreferences().node(KEPT + "/" + anchor.asUuidArray()[0]);
    }

    private static Optional<UUID> uuidOf(long nid) {
        return EntityHandle.get(nid).orNull() instanceof Entity<?> entity
                ? Optional.of(entity.publicId().asUuidArray()[0]) : Optional.empty();
    }

    private static Optional<Long> nidOf(UUID uuid) {
        PublicId id = PublicIds.of(uuid);
        return PrimitiveData.get().hasPublicId(id) ? Optional.of(PrimitiveData.nid(id)) : Optional.empty();
    }
}
