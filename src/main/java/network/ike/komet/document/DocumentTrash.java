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

import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.PreferencesService;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.prefs.BackingStoreException;

/**
 * The Trash of documents kept only in this knowledge base (IKE-Network/ike-issues#1313; decision 7
 * of {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28). Move to Trash
 * hides such a document from the Documents tray and the card's chooser, and keeps it in the
 * knowledge base, so it can be put back; emptying the Trash erases it, at once or as Komet quits
 * when the person keeps that preference on. This is how a conversation is deleted.
 *
 * <p>The Trash is a registry in the open store's configuration preferences, one entry for each
 * document by its anchor, so it belongs to the knowledge base and survives a restart. Komet's
 * journal shows it among everything in its Trash, through {@link DocumentTrashProvider}.
 */
public final class DocumentTrash {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentTrash.class);

    private static final String REGISTRY = "network-ike-komet-document-trash";
    private static final String KEY_NAME = "name";
    private static final String KEY_TRASHED_AT = "trashed-at";

    private static final List<Runnable> CHANGED = new CopyOnWriteArrayList<>();

    private DocumentTrash() {
    }

    /**
     * A document in the Trash.
     *
     * @param anchor    its root vertex
     * @param name      its title, as the Trash lists it
     * @param trashedAt when it was moved to the Trash, epoch milliseconds
     */
    public record Entry(PublicId anchor, String name, long trashedAt) { }

    /**
     * What emptying did.
     *
     * @param deleted  how many documents were erased
     * @param problems what could not be erased, one line each; those documents stay in the Trash
     */
    public record Emptied(int deleted, List<String> problems) {
        public Emptied {
            problems = List.copyOf(problems);
        }
    }

    /**
     * Moves documents kept only in this knowledge base to the Trash, all of them or, when one is
     * refused, none. Open cards and the Documents tray let them go when told of the change.
     *
     * @param anchors the documents' anchors
     * @return what was done
     * @throws SharedDocuments.Refused for a document that is not kept only here, or while an edit of one is pending
     */
    public static synchronized SharedDocuments.Done move(Collection<PublicId> anchors) {
        List<PublicId> all = List.copyOf(new java.util.LinkedHashSet<>(anchors));
        if (all.isEmpty()) {
            throw new SharedDocuments.Refused("No document was named to move to the Trash.");
        }
        for (PublicId anchor : all) {
            requireMovable(anchor);
        }
        List<String> names = new ArrayList<>();
        for (PublicId anchor : all) {
            names.add(moveToTrash(anchor).name());
        }
        return new SharedDocuments.Done(all, all.size() == 1 ? "Moved \u201c" + names.getFirst() + "\u201d to the Trash."
                : "Moved " + all.size() + " documents to the Trash.");
    }

    private static void requireMovable(PublicId anchor) {
        String name = DocumentScopes.name(anchor);
        if (!SharedDocuments.keptHereOnly(anchor)) {
            throw new SharedDocuments.Refused(name + " is not a document saved only in this knowledge base. Only those go to the Trash.");
        }
        if (DocumentEditor.pending(anchor).isPresent()) {
            throw new SharedDocuments.Refused("An edit of " + name + " is pending. Save or discard it first.");
        }
    }

    /**
     * Moves one document kept only in this knowledge base to the Trash.
     *
     * @param anchor the document's anchor
     * @return the entry
     * @throws SharedDocuments.Refused for a document that is not kept only here, or while an edit of it is pending
     */
    public static synchronized Entry moveToTrash(PublicId anchor) {
        requireMovable(anchor);
        String name = DocumentScopes.name(anchor);
        Entry entry = new Entry(anchor, name, System.currentTimeMillis());
        KometPreferences item = registry().node(id(anchor));
        item.put(KEY_NAME, entry.name());
        item.putLong(KEY_TRASHED_AT, entry.trashedAt());
        sync(registry());
        LOG.info("Moved {} to the Trash", name);
        changed();
        return entry;
    }

    /** @return the documents in the Trash that the knowledge base holds, most recently trashed first */
    public static List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        try {
            KometPreferences registry = registry();
            for (String id : registry.childrenNames()) {
                // an entry whose document is gone, erased some other way, lists nothing
                read(registry.node(id), id).filter(entry -> SharedDocuments.residence(entry.anchor()).reach() != dev.ikm.tinkar.entity.boundary.Reach.UBIQUITOUS)
                        .ifPresent(entries::add);
            }
        } catch (BackingStoreException | RuntimeException e) {
            LOG.warn("Could not read the Trash of documents", e);
        }
        entries.sort(Comparator.comparingLong(Entry::trashedAt).reversed().thenComparing(Entry::name));
        return entries;
    }

    /**
     * @param anchor a document's anchor
     * @return whether the document is in the Trash
     */
    public static boolean contains(PublicId anchor) {
        try {
            return registry().nodeExists(id(anchor));
        } catch (BackingStoreException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Takes a document out of the Trash: the tray and the cards' choosers list it again.
     *
     * @param anchor the document's anchor
     */
    public static synchronized void putBack(PublicId anchor) {
        unregister(anchor);
        LOG.info("Put {} back from the Trash", DocumentScopes.name(anchor));
        changed();
    }

    /**
     * Erases documents in the Trash, each with everything of it. One that cannot be erased stays in
     * the Trash, named in the result.
     *
     * @param anchors the documents' anchors
     * @return what was done
     */
    public static synchronized Emptied delete(Collection<PublicId> anchors) {
        int deleted = 0;
        List<String> problems = new ArrayList<>();
        for (PublicId anchor : anchors) {
            String name = read(anchor).map(Entry::name).orElseGet(() -> DocumentScopes.name(anchor));
            try {
                if (SharedDocuments.residence(anchor).reach() != dev.ikm.tinkar.entity.boundary.Reach.UBIQUITOUS) {
                    SharedDocuments.delete(List.of(anchor), "the Trash");
                }
                unregister(anchor);
                deleted++;
            } catch (RuntimeException e) {
                LOG.warn("Could not erase {} from the Trash", name, e);
                problems.add(name + ": " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        }
        if (deleted > 0) {
            changed();
        }
        return new Emptied(deleted, problems);
    }

    /**
     * Listens for any change to the Trash's documents.
     *
     * @param listener called after each change, on any thread
     */
    public static void onChange(Runnable listener) {
        CHANGED.add(listener);
    }

    /**
     * Stops listening.
     *
     * @param listener a listener given to {@link #onChange}
     */
    public static void stopListening(Runnable listener) {
        CHANGED.remove(listener);
    }

    private static Optional<Entry> read(PublicId anchor) {
        try {
            KometPreferences registry = registry();
            return registry.nodeExists(id(anchor)) ? read(registry.node(id(anchor)), id(anchor)) : Optional.empty();
        } catch (BackingStoreException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static Optional<Entry> read(KometPreferences item, String id) {
        try {
            return Optional.of(new Entry(PublicIds.of(UUID.fromString(id)), item.get(KEY_NAME, id), item.getLong(KEY_TRASHED_AT, 0L)));
        } catch (IllegalArgumentException e) {
            LOG.warn("Ignoring an unreadable entry {} in the Trash of documents", id);
            return Optional.empty();
        }
    }

    private static void unregister(PublicId anchor) {
        try {
            KometPreferences registry = registry();
            if (registry.nodeExists(id(anchor))) {
                registry.node(id(anchor)).removeNode();
                sync(registry);
            }
        } catch (BackingStoreException | RuntimeException e) {
            LOG.warn("Could not take {} out of the Trash of documents", anchor.idString(), e);
        }
    }

    /** A document's entry name: its anchor's UUID. */
    private static String id(PublicId anchor) {
        return anchor.asUuidArray()[0].toString();
    }

    private static KometPreferences registry() {
        return PreferencesService.configurationPreferences().node(REGISTRY);
    }

    private static void sync(KometPreferences node) {
        try {
            node.sync();
        } catch (BackingStoreException e) {
            LOG.warn("Could not save the Trash of documents", e);
        }
    }

    private static void changed() {
        for (Runnable listener : CHANGED) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                LOG.warn("A listener of the Trash of documents failed", e);
            }
        }
    }
}
