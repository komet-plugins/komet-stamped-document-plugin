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
package network.ike.komet.document.surface;

import dev.ikm.tinkar.common.id.LongIdList;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.terms.EntityProxy;
import network.ike.foundation.ike.bindings.IkeConcept;
import network.ike.foundation.ike.bindings.IkePattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.AfterAll;

import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for {@link JournalStore} against an ephemeral store seeded with the IKE
 * starter set — the regression gate for the conversation-journal chronology model
 * ({@code IKE-Network/ike-issues#807}).
 *
 * <p>Two behaviors asserted here are <em>load-bearing</em>: a semantic re-written at the same
 * public id gains a new version (tinkar-core's {@code StampedWriterIT} proves the writer's half;
 * the manifest append rides {@code putEntity → PrimitiveData.merge}), and a component-id-list
 * field round-trips in order (the upstream IT for it is {@code @Disabled}).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JournalStoreIT {

    private static final File PB_STARTER_DATA =
            new File("target/data/ike-starter-set-reasoned-pb.zip");

    ViewCalculator view;
    JournalStore store;

    /** The document model this class runs over: the prose-element model; a vertex subclass overrides it (IKE-Network/ike-issues#1313). */
    String model() {
        return "prose";
    }

    @BeforeAll
    void setupDatabase() {
        System.setProperty(network.ike.komet.document.VertexMaterializer.MODEL_PROPERTY, model());
        assertTrue(PB_STARTER_DATA.exists(),
                "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath()
                        + " (copied by maven-dependency-plugin in process-test-resources).");
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        long count = new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount();
        assertTrue(count > 0, "Should load entities from the starter-data protobuf file");
        view = Calculators.View.Default();
        store = new JournalStore(() -> view);
    }

    @AfterAll
    void teardownDatabase() {
        System.clearProperty(network.ike.komet.document.VertexMaterializer.MODEL_PROPERTY);
        System.clearProperty(dev.ikm.tinkar.entity.boundary.CommitBoundary.MODE_PROPERTY);
        dev.ikm.tinkar.entity.boundary.ModuleResidence.clear();
        dev.ikm.tinkar.entity.boundary.EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    @Test
    void starterSetCarriesTheDocumentVocabulary() {
        DocumentVocabulary.requirePresent();                       // the starter set declares every term a journal writes
    }

    /** A store lacking a term is refused by name, with the starter set that carries it; nothing is minted. */
    @Test
    void storeLackingTheVocabularyIsRefused() {
        EntityProxy.Concept missing = EntityProxy.Concept.make("Term this store lacks", UUID.randomUUID());
        IllegalStateException refusal = assertThrows(IllegalStateException.class,
                () -> DocumentVocabulary.requirePresent(List.of(IkeConcept.KOMET_ASSISTANT, missing)));
        assertTrue(refusal.getMessage().contains("Term this store lacks"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains(DocumentVocabulary.MINIMUM_CHECKPOINT), refusal.getMessage());
        assertTrue(DocumentVocabulary.entityAbsent(missing), "the refusal writes nothing");
    }

    @Test
    void appendAndLoadRoundTripsMarkdownOrderAndRole() {
        PublicId anchor = store.appendExchange(null, "Round-trip conversation",
                "What is **aortic stenosis**?", "A narrowing of the aortic valve.\n\n- one\n- two");
        assertNotNull(anchor, "first append mints the anchor");

        Optional<List<JournalStore.TurnRecord>> loaded = store.load(anchor);
        assertTrue(loaded.isPresent(), "journal loads");
        List<JournalStore.TurnRecord> turns = loaded.get();
        assertEquals(2, turns.size(), "one exchange = two turns");
        assertEquals("What is **aortic stenosis**?", turns.get(0).markdown(), "user markdown exact");
        assertFalse(turns.get(0).assistantAuthored(), "first turn is the user's (STAMP author)");
        assertTrue(turns.get(1).assistantAuthored(), "second turn is the assistant's (STAMP author)");
        assertTrue(turns.get(1).markdown().contains("- two"), "assistant markdown exact");
    }

    @Test
    void aLoadedTurnSaysWhenItWasWritten() {
        long before = System.currentTimeMillis();
        PublicId anchor = store.appendExchange(null, "Timed conversation", "u1", "a1");
        List<JournalStore.TurnRecord> turns = store.load(anchor).orElseThrow();
        long after = System.currentTimeMillis();
        // the journal's clock runs a little ahead of the wall clock when exchanges follow each other within a millisecond
        for (JournalStore.TurnRecord turn : turns) {
            assertTrue(turn.time() >= before && turn.time() <= after + 1000, turn.time() + " is between " + before + " and " + after);
        }
        assertTrue(turns.get(0).time() < turns.get(1).time(), "the reply's STAMP is after the question's");
    }

    @Test
    void secondAppendGrowsTheManifestAsANewVersionInOrder() {
        PublicId anchor = store.appendExchange(null, "Growing conversation", "u1", "a1");
        long manifestNid = soleManifestNid(anchor);
        int versionsAfterFirst = EntityHandle.get(manifestNid).expectSemantic().versions().size();

        PublicId confirmed = store.appendExchange(anchor, "Growing conversation", "u2", "a2");
        assertEquals(anchor, confirmed, "append to an existing journal confirms the same anchor");
        assertEquals(manifestNid, soleManifestNid(anchor), "still exactly one manifest");
        assertEquals(versionsAfterFirst + 1,
                EntityHandle.get(manifestNid).expectSemantic().versions().size(),
                "each exchange appends exactly one manifest version (semantic re-compose merges)");

        List<JournalStore.TurnRecord> turns = store.load(anchor).orElseThrow();
        assertEquals(4, turns.size(), "two exchanges = four turns");
        assertEquals(List.of("u1", "a1", "u2", "a2"),
                turns.stream().map(JournalStore.TurnRecord::markdown).toList(),
                "element order preserved across manifest versions (id-list order round-trips)");
        assertEquals(List.of(false, true, false, true),
                turns.stream().map(JournalStore.TurnRecord::assistantAuthored).toList(),
                "roles alternate user/assistant by STAMP author");
    }

    @Test
    void appendFromAFreshStoreInstanceContinuesTheSameJournal() {
        PublicId anchor = store.appendExchange(null, "Handed-off conversation", "u1", "a1");
        JournalStore fresh = new JournalStore(() -> view);
        fresh.appendExchange(anchor, "Handed-off conversation", "u2", "a2");
        assertEquals(4, fresh.load(anchor).orElseThrow().size(),
                "a fresh JournalStore instance appends to the same journal");
    }

    @Test
    void appendWithNoViewNeverTruncatesTheManifest() {
        // The critical review finding: the append base must come from the manifest chronology's
        // raw head, never through the (possibly torn-down, past-positioned, or filtered) card
        // view. A store with NO calculator appends without losing a single prior turn.
        PublicId anchor = store.appendExchange(null, "No-view conversation", "u1", "a1");
        JournalStore blind = new JournalStore(() -> null);
        blind.appendExchange(anchor, "No-view conversation", "u2", "a2");
        assertEquals(List.of("u1", "a1", "u2", "a2"),
                store.load(anchor).orElseThrow().stream()
                        .map(JournalStore.TurnRecord::markdown).toList(),
                "a view-less append keeps every prior turn, in order");
    }

    @Test
    void structuredTurnsRoundTripExactly() {
        String user = "## Question\n\nCompare these:\n\n| a | b |\n|---|---|\n| 1 | 2 |\n";
        String assistant = "# Answer\n\nFirst paragraph,\nwith two lines.\n\n```koncept-tree\nAortic stenosis\n```\n\n"
                + "1. one\n2. two\n   - nested\n\n> quoted\n\n---\n\n## Detail\n\ntext";
        PublicId anchor = store.appendExchange(null, "Structured conversation", user, assistant);
        List<JournalStore.TurnRecord> turns = store.load(anchor).orElseThrow();
        assertEquals(user, turns.get(0).markdown(), "user turn exact, trailing newline included");
        assertEquals(assistant, turns.get(1).markdown(), "assistant turn exact");
    }

    @Test
    void eachTurnIsABlockOfTheSharedModelUnderTheRoot() {
        PublicId anchor = store.appendExchange(null, "Block conversation",
                "Plain question", "Intro\n\n```java\nint x;\n```");
        SemanticEntityVersion root = rawLatest(EntityService.get().nidForPublicId(JournalStore.rootBlockId(anchor)));
        assertEquals(IkeConcept.CONVERSATION_JOURNAL.nid(), kindNid(root), "the root block's kind");
        assertEquals("Block conversation", root.fieldValues().get(2), "the root carries the conversation name");
        long[] turnNids = ((LongIdList) root.fieldValues().get(4)).toArray();
        assertEquals(2, turnNids.length, "one exchange = two turn blocks");

        SemanticEntityVersion assistantTurn = rawLatest(turnNids[1]);
        assertEquals(IkeConcept.CONVERSATION_TURN.nid(), kindNid(assistantTurn), "a turn's kind");
        assertEquals(IkeConcept.KOMET_ASSISTANT.nid(), assistantTurn.authorNid(), "the turn block's author");
        long[] members = ((LongIdList) assistantTurn.fieldValues().get(4)).toArray();
        assertEquals(3, members.length, "paragraph, blank line, listing");
        assertEquals(IkeConcept.DOCUMENT_PARAGRAPH.nid(), kindNid(rawLatest(members[0])));
        assertEquals(IkePattern.PROSE_ELEMENT_PATTERN.nid(), rawLatest(members[1]).patternNid(),
                "a blank line is the turn's own line");
        SemanticEntityVersion listing = rawLatest(members[2]);
        assertEquals(IkeConcept.DOCUMENT_LISTING.nid(), kindNid(listing));
        assertEquals("java", listing.fieldValues().get(3), "the fence's info string is the listing's parameters");
        assertEquals(3, ((LongIdList) listing.fieldValues().get(4)).size(), "fences and the code line");

        long manifestNid = soleManifestNid(anchor);
        assertEquals(1 + 5, ((LongIdList) rawLatest(manifestNid).fieldValues().get(0)).size(),
                "the manifest orders every line of both turns");
    }

    @Test
    void loadOfUnknownOrNullAnchorIsEmpty() {
        assertTrue(store.load(null).isEmpty(), "null anchor loads nothing");
        assertTrue(store.load(dev.ikm.tinkar.common.id.PublicIds.newRandom()).isEmpty(),
                "unknown anchor loads nothing");
    }

    static SemanticEntityVersion rawLatest(long nid) {
        SemanticEntity<SemanticEntityVersion> entity = EntityHandle.get(nid).expectSemantic();
        SemanticEntityVersion head = null;
        for (SemanticEntityVersion v : entity.versions()) {
            if (v.time() != Long.MAX_VALUE && (head == null || v.time() > head.time())) {
                head = v;
            }
        }
        return head;
    }

    private static long kindNid(SemanticEntityVersion block) {
        return ((dev.ikm.tinkar.terms.EntityFacade) block.fieldValues().get(0)).nid();
    }

    private static int versionCount(PublicId publicId) {
        return EntityHandle.get(EntityService.get().nidForPublicId(publicId))
                .expectEntity()
                .versions().size();
    }

    private static long soleManifestNid(PublicId anchor) {
        List<SemanticEntity<SemanticEntityVersion>> manifests = EntityService.get().semanticsForComponentOfPattern(
                EntityService.get().nidForPublicId(anchor),
                IkePattern.JOURNAL_MANIFEST_PATTERN.nid()).toList();
        assertEquals(1, manifests.size(), "exactly one manifest per journal");
        return manifests.getFirst().nid();
    }
}
