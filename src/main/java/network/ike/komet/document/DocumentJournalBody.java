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

import dev.ikm.komet.layout.body.KlJournalBody;
import dev.ikm.komet.layout.body.KlJournalBodyProvider;
import dev.ikm.komet.layout.body.OpenJournalBodyEvent;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.events.EvtBusFactory;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A stamped document as the whole of a journal: the journal's window is the document's frame, in place
 * of a card on the journal's canvas with a frame, a height and a scroll bar of its own. The document is
 * the same {@link StampedDocumentCard}, made as a journal's body
 * ({@link StampedDocumentCard#forBody}), so everything the card does it does here. What is opened from
 * the document (a concept's window, a card) is placed in the journal's partner journal, which the journal
 * decides; this class knows nothing of it.
 */
public final class DocumentJournalBody implements KlJournalBody {

    /**
     * How a new journal's argument starts when it names a document by its ID: one the knowledge base
     * contains, whether or not it is saved in a file. Any other argument is a file's path.
     */
    private static final String BY_ID = "document:";

    private final StampedDocumentCard card;

    private DocumentJournalBody(KlJournalBodyProvider.Host host) {
        card = StampedDocumentCard.forBody(host.preferences(), host.journalTopic());
        card.setSeedParentContext(host.parentContext());
        if (host.argument() != null) {
            named(host.argument()).ifPresentOrElse(card::openFirst, () -> card.openFirst(Path.of(host.argument())));
        }
        // Realization is deferred a pulse; a document asked for before it is opened at the card's first refresh.
        card.knowledgeLayoutBind();
    }

    /**
     * Shows a document the knowledge base contains in a journal of its own, which the document fills. The
     * journal the request is made on becomes that journal's partner, where what is opened from the document
     * is placed. The caller sees to it that the document is open nowhere else: one document, one place. Call
     * it on the JavaFX application thread.
     *
     * @param source       the object asking
     * @param journalTopic the topic of the journal that becomes the partner
     * @param document     the document's ID
     * @param name         the new journal's name: the document's
     */
    public static void open(Object source, UUID journalTopic, PublicId document, String name) {
        EvtBusFactory.getDefaultEvtBus().publish(journalTopic,
                new OpenJournalBodyEvent(source, Provider.class.getName(), name, argument(document)));
    }

    /**
     * What a new journal is told to show for a document named by its ID.
     *
     * @param document the document's ID
     * @return the argument
     */
    static String argument(PublicId document) {
        return BY_ID + Arrays.stream(document.asUuidArray()).map(UUID::toString).collect(Collectors.joining(","));
    }

    /**
     * The document an argument names by its ID.
     *
     * @param argument a new journal's argument
     * @return the document's ID; empty when the argument is a file's path
     */
    static Optional<PublicId> named(String argument) {
        if (!argument.startsWith(BY_ID)) {
            return Optional.empty();
        }
        return Optional.of(PublicIds.of(Arrays.stream(argument.substring(BY_ID.length()).split(","))
                .map(UUID::fromString).toArray(UUID[]::new)));
    }

    @Override
    public Region fxObject() {
        return card.fxObject();
    }

    @Override
    public Node workingArea() {
        return card.documentRegion();
    }

    @Override
    public javafx.collections.ObservableList<dev.ikm.komet.layout.body.KlNamedConcept> namedConcepts() {
        return card.namedConcepts();
    }

    @Override
    public boolean show(dev.ikm.komet.layout.body.KlNamedConcept named) {
        return card.showNamed(named);
    }

    @Override
    public boolean canCreate(dev.ikm.komet.layout.body.KlNamedConcept concept) {
        return card.canCreateNamed(concept);
    }

    @Override
    public java.util.concurrent.CompletableFuture<String> create(dev.ikm.komet.layout.body.KlNamedConcept concept) {
        return card.createNamed(concept);
    }

    @Override
    public void save() {
        card.save();
    }

    @Override
    public void shutdown() {
        card.save();
        card.knowledgeLayoutUnbindOnClose();
    }

    /** Names the body to a journal; {@link java.util.ServiceLoader} instantiates it via the no-arg constructor. */
    public static final class Provider implements KlJournalBodyProvider {

        /** Public no-arg constructor required by {@link java.util.ServiceLoader}. */
        public Provider() {
        }

        @Override
        public KlJournalBody create(Host host) {
            return new DocumentJournalBody(host);
        }
    }
}
