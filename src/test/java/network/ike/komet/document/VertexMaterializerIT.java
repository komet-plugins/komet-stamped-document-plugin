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
import dev.ikm.tinkar.common.id.LongIdList;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.PatternEntityVersion;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.boundary.CommitBoundary;
import dev.ikm.tinkar.entity.boundary.Residence;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.graph.EntityVertex;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.State;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file's git history materialized as semantic vertices (IKE-Network/ike-issues#1313): its own
 * pattern derived from the Document vertex template, a vertex per block, line and reference with
 * its meaning and properties, parentage and order as Members, a new version only where a vertex
 * changed and an inactive one where a commit removed it; every write ephemeral, and every commit
 * inside the boundary, which this test enforces in fail mode.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VertexMaterializerIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path root;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        System.setProperty(VertexMaterializer.MODEL_PROPERTY, "vertex");
        System.setProperty(CommitBoundary.MODE_PROPERTY, "fail");
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
    }

    @AfterAll
    void teardownDatabase() {
        System.clearProperty(VertexMaterializer.MODEL_PROPERTY);
        System.clearProperty(CommitBoundary.MODE_PROPERTY);
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    /** alice writes a topic with a listing; bob revises a claim and adds a section with a list; carol drops the listing. */
    @Test
    void aHistoryBecomesVersionedVertices() throws Exception {
        Path dir = Files.createDirectories(root.resolve("vertices"));
        git(dir, "init", "-q", "-b", "main");
        Path file = dir.resolve("topic.adoc");
        String listing = "[source,yaml]\n----\nkey: value\n----\n";
        String v1 = """
                :topic-id: dev-vertex-demo

                = Demo Title

                First claim, see xref:other-topic[] and ((a term)).
                Second claim.

                == Details

                """ + listing;
        commit(dir, file, v1, "alice", "2026-02-01T00:00:00Z", "topic");
        String v2 = v1.replace("Second claim.", "Second claim, revised.") + "\n== More\n\n* one\n* two\n";
        commit(dir, file, v2, "bob", "2026-02-02T00:00:00Z", "revise and extend");
        commit(dir, file, v2.replace(listing, ""), "carol", "2026-02-03T00:00:00Z", "drop the listing");

        GitDocumentMaterializer.Result result = GitDocumentMaterializer.materialize(dir, file);
        assertEquals(3, result.commits(), "every commit written, each inside the boundary in fail mode");

        // The document's own pattern, derived from the template, born ephemeral.
        SemanticEntity<?> rootEntity = EntityHandle.get(result.anchor()).expectSemantic();
        PatternEntityVersion pattern = (PatternEntityVersion) EntityHandle.get(rootEntity.patternNid()).expectPattern().versions().getFirst();
        assertEquals(KometConcept.DOCUMENT_VERTEX.nid(), pattern.semanticMeaningNid(), "the document's pattern means Document vertex");
        assertEquals(Residence.SAVED_IN_FILE, EntityBoundaries.birthResidence(rootEntity.patternNid()), "a document in git is file data");
        assertEquals(rootEntity.patternNid(), rootEntity.referencedComponentNid(), "the root references the document's pattern");

        // The root: its meaning, title, topic id and members.
        EntityVertex rootVertex = latest(result.anchor().asUuidArray()[0]);
        assertEquals(KometConcept.ASCIIDOC_DOCUMENT.nid(), rootVertex.getMeaningNid());
        assertEquals("Demo Title", property(rootVertex, KometConcept.DOCUMENT_ELEMENT_TITLE));
        assertEquals("dev-vertex-demo", property(rootVertex, KometConcept.TOPIC_ID));

        // A section and its heading line.
        long details = memberWithTitle(rootVertex, "Details");
        EntityVertex section = latest(details);
        assertEquals(KometConcept.DOCUMENT_SECTION.nid(), section.getMeaningNid());
        assertEquals(1, property(section, KometConcept.DOCUMENT_ELEMENT_LEVEL));
        EntityVertex heading = latest(members(section)[0]);
        assertEquals(KometConcept.HEADING_LINE.nid(), heading.getMeaningNid(), "the section's first member is its heading line");
        assertEquals("== Details", property(heading, KometConcept.LINE_SOURCE));
        assertEquals("Details", property(heading, KometConcept.DOCUMENT_ELEMENT_TITLE));

        // A revised line keeps its identity: the same vertex, a second version with the new words;
        // its paragraph's Members did not change, so the paragraph has one version.
        long claim = findLine(rootVertex, "Second claim, revised.");
        assertEquals(2, activeVersions(claim), "the revision is a new version of the same line vertex");
        assertTrue(!retired(rootEntity.patternNid(), KometConcept.PROSE_LINE, "Second claim."), "nothing was retired by the revision");
        long paragraph = parentOf(rootVertex, claim);
        assertEquals(KometConcept.DOCUMENT_PARAGRAPH.nid(), latest(paragraph).getMeaningNid());
        assertEquals(1, activeVersions(paragraph), "the paragraph's Members did not change");

        // References hang from their line.
        long first = findLine(rootVertex, "First claim, see xref:other-topic[] and ((a term)).");
        long[] references = members(latest(first));
        assertEquals(2, references.length, "the line's two references are its members");
        EntityVertex xref = latest(references[0]);
        assertTrue(xref.properties().containsValue("other-topic"), "the cross reference carries its target");

        // The dropped listing: its verbatim line has an inactive latest version.
        assertTrue(retired(rootEntity.patternNid(), KometConcept.VERBATIM_LINE, "key: value"), "the listing's verbatim line was retired");

        // Converges: a second run writes nothing.
        assertEquals(0, GitDocumentMaterializer.materialize(dir, file).commits(), "a later run skips the recorded commits");
    }

    /**
     * A working tree's module seeded before its store held the File module (Ephemeral module until
     * 2026-11-22), as in every store materialized before 2026-10-21, is stated a kind of it the next
     * time a commit under it is written, so what was written under it becomes file data and its
     * documents become scopes.
     */
    @Test
    void anOldModuleIsStatedAFileModuleWhenNextWrittenUnder() {
        dev.ikm.tinkar.terms.EntityProxy.Concept module = dev.ikm.tinkar.terms.EntityProxy.Concept.make("old-clone",
                java.util.UUID.randomUUID());
        try (dev.ikm.tinkar.entity.transaction.StampedWriter writer = dev.ikm.tinkar.entity.transaction.StampedWriter.open("old module",
                State.ACTIVE, System.currentTimeMillis(), dev.ikm.tinkar.terms.KernelConcept.USER, KometConcept.DEVELOPMENT_MODULE,
                dev.ikm.tinkar.terms.KernelConcept.DEVELOPMENT_PATH)) {
            writer.concept(module.publicId());
            writer.fullyQualifiedName(module.publicId(), "old-clone");
            writer.commit();
        }
        ModuleResidence.clear();
        assertEquals(Residence.UBIQUITOUS, ModuleResidence.resolve(module.nid()).residence(), "as seeded before the terms existed");

        GitStampTerms.GitStamp stamp = new GitStampTerms.GitStamp(module, State.ACTIVE, System.currentTimeMillis(),
                dev.ikm.tinkar.terms.KernelConcept.USER, module, dev.ikm.tinkar.terms.KernelConcept.DEVELOPMENT_PATH);
        GitStampVocabulary.seedIfAbsent(stamp);
        assertEquals(Residence.SAVED_IN_FILE, ModuleResidence.resolve(module.nid()).residence(), "stated a kind of File module");
        long axioms = EntityService.get().semanticsForComponentOfPattern(module.nid(),
                dev.ikm.tinkar.terms.KernelPattern.EL_PLUS_PLUS_STATED_AXIOMS_PATTERN.nid()).count();
        GitStampVocabulary.seedIfAbsent(stamp);
        assertEquals(axioms, EntityService.get().semanticsForComponentOfPattern(module.nid(),
                dev.ikm.tinkar.terms.KernelPattern.EL_PLUS_PLUS_STATED_AXIOMS_PATTERN.nid()).count(), "once");
    }

    /**
     * Sentences below the line (design-2026-10-21-stored-text-segments): alice wraps a paragraph,
     * bob reflows it to a sentence per line, carol revises one sentence. The reflow writes new line
     * versions and no sentence version; the revision is a second version of the same sentence; the
     * paragraph's Content lists its sentences and a sentence's Members its inline elements.
     */
    @Test
    void sentencesHaveIdentitiesALineReflowDoesNotDisturb() throws Exception {
        Path dir = Files.createDirectories(root.resolve("sentences"));
        git(dir, "init", "-q", "-b", "main");
        Path file = dir.resolve("topic.adoc");
        String v1 = """
                = Sentences

                The lease is a loan of a working set. A machine *takes* it, renews
                it while working, and returns it when done.
                """;
        commit(dir, file, v1, "alice", "2026-03-01T00:00:00Z", "wrapped");
        String v2 = """
                = Sentences

                The lease is a loan of a working set.
                A machine *takes* it, renews it while working, and returns it when done.
                """;
        commit(dir, file, v2, "bob", "2026-03-02T00:00:00Z", "reflow");
        commit(dir, file, v2.replace("and returns it when done.", "and returns it when the work is done."), "carol",
                "2026-03-03T00:00:00Z", "revise");

        GitDocumentMaterializer.Result result = GitDocumentMaterializer.materialize(dir, file);
        assertEquals(3, result.commits());
        EntityVertex rootVertex = latest(result.anchor().asUuidArray()[0]);
        long paragraph = parentOf(rootVertex, findLine(rootVertex, "The lease is a loan of a working set."));
        Object content = property(latest(paragraph), KometConcept.BLOCK_CONTENT);
        assertTrue(content instanceof LongIdList, "the paragraph lists its sentences as Content");
        long[] sentences = ((LongIdList) content).toArray();
        assertEquals(2, sentences.length);

        EntityVertex first = latest(sentences[0]);
        assertEquals(KometConcept.SENTENCE.nid(), first.getMeaningNid());
        assertEquals("The lease is a loan of a working set.", property(first, KometConcept.SEGMENT_TEXT));
        assertEquals(1, activeVersions(sentences[0]), "the reflow wrote no version of an unchanged sentence");

        EntityVertex second = latest(sentences[1]);
        assertEquals("A machine *takes* it, renews it while working, and returns it when the work is done.",
                property(second, KometConcept.SEGMENT_TEXT));
        assertEquals(2, activeVersions(sentences[1]), "the revision is a new version of the same sentence");
        long[] inline = members(second);
        assertEquals(1, inline.length);
        EntityVertex strong = latest(inline[0]);
        assertEquals(KometConcept.STRONG.nid(), strong.getMeaningNid());
        assertEquals("*takes*", property(strong, KometConcept.SEGMENT_TEXT));
        assertEquals(1, activeVersions(inline[0]), "an element whose text did not change keeps its one version");
    }

    /**
     * A judgment on one sentence (design-2026-10-21-stored-text-segments, decision 9): the card names
     * the sentence's characters in a column-qualified trailer; the store lands it on the sentence and
     * on the line it holds whole, not on the line it shares with the sentence before.
     */
    @Test
    void aSentenceJudgmentLandsOnTheSentence() throws Exception {
        Path dir = Files.createDirectories(root.resolve("judged"));
        git(dir, "init", "-q", "-b", "main");
        Path file = dir.resolve("topic.adoc");
        commit(dir, file, "= Judged\n\nThe lease is a loan. A machine takes it,\nrenews it while working.\n", "alice", "2026-05-01T00:00:00Z", "topic");
        GitDocumentMaterializer.materialize(dir, file);
        List<String> committed = Files.readAllLines(file);
        StampedDocumentCard.Proposal proposal = StampedDocumentCard.prepareSentence(design.knowledge.stamp.adoc.model.AnnotationKind.AFFIRMATION,
                "A machine takes it, renews it while working.", List.of(new int[] {3, 4}), dir, Path.of("topic.adoc"), committed);
        String trailer = proposal.annotations().getFirst().trailer();
        assertTrue(trailer.contains("topic.adoc:3.22-4.24@"), trailer);
        git(dir, "-c", "user.name=bob", "-c", "user.email=bob@example.test", "commit", "-q", "--allow-empty", "--no-gpg-sign",
                "--date=2026-05-02T00:00:00Z", "-m", "Affirm a sentence\n\n" + trailer);
        GitDocumentMaterializer.Result result = GitDocumentMaterializer.materialize(dir, file);

        GitDocumentMaterializer.StoredDocument document = GitDocumentMaterializer.load(result.anchor()).orElseThrow();
        List<GitDocumentMaterializer.StoredSentence> sentences = document.sentences().values().stream().flatMap(List::stream)
                .filter(x -> x.text().startsWith("The lease") || x.text().startsWith("A machine")).toList();
        assertEquals(0, sentences.get(0).annotations().size(), "the sentence before is not judged");
        assertEquals(1, sentences.get(1).annotations().size(), "the judged sentence carries the affirmation");
        assertEquals(design.knowledge.stamp.adoc.model.AnnotationKind.AFFIRMATION, sentences.get(1).annotations().getFirst().kind());
        GitDocumentMaterializer.StoredLine shared = document.lines().stream().filter(l -> l.text().startsWith("The lease")).findFirst().orElseThrow();
        GitDocumentMaterializer.StoredLine whole = document.lines().stream().filter(l -> l.text().startsWith("renews")).findFirst().orElseThrow();
        assertTrue(shared.annotations().isEmpty(), "the shared line keeps its own judgments");
        assertEquals(1, whole.annotations().size(), "the line the sentence holds whole is judged too");
    }

    /**
     * A store whose sentences an earlier sentence splitter wrote (IKE-Network/ike-issues#1382): the
     * next open finds that the stored sentences differ from what this build's splitter finds for
     * the same commit, drops the document and materializes it again from git, under the same
     * identities, and says so. A store that agrees is left alone.
     */
    @Test
    void aStoreAnEarlierSplitterWroteIsRebuiltFromGit() throws Exception {
        Path dir = Files.createDirectories(root.resolve("resegmented"));
        git(dir, "init", "-q", "-b", "main");
        Path file = dir.resolve("topic.adoc");
        commit(dir, file, "= Resegmented\n\n**Lead.** Body one. Body two.\n", "alice", "2026-06-01T00:00:00Z", "topic");
        GitDocumentMaterializer.Result first = GitDocumentMaterializer.materialize(dir, file);
        assertEquals("", first.note());
        List<String> current = List.of("**Lead.**", "Body one.", "Body two.", "Resegmented");
        assertEquals(current, storedSentences(first.anchor()));

        storeAsAnEarlierSplitter(first.anchor(), "**Lead.**", "Body one.");
        assertEquals(List.of("**Lead.** Body one.", "Body two.", "Resegmented"), storedSentences(first.anchor()),
                "the store as an earlier splitter left it");

        GitDocumentMaterializer.Result reopened = GitDocumentMaterializer.materialize(dir, file);
        assertTrue(reopened.note().startsWith("Rebuilt from git"), reopened.note());
        assertEquals(first.anchor(), reopened.anchor(), "the document comes back under the same identity");
        assertEquals(1, reopened.commits(), "its one commit written again");
        assertEquals(current, storedSentences(reopened.anchor()));
        long lead = sentenceNid(reopened.anchor(), "**Lead.**");
        assertEquals(1, activeVersions(lead), "the earlier splitter's version went with the drop");

        GitDocumentMaterializer.Result again = GitDocumentMaterializer.materialize(dir, file);
        assertEquals("", again.note(), "a store that agrees is not rebuilt");
        assertEquals(0, again.commits());
    }

    /**
     * A commit the store has not recorded, on a store an earlier splitter wrote
     * (IKE-Network/ike-issues#1382): the document is rebuilt, so the commit's sentences are never
     * written over stale ones and no block lists a sentence the store does not hold.
     */
    @Test
    void aNewCommitIsNotWrittenOverAnEarlierSplittersSentences() throws Exception {
        Path dir = Files.createDirectories(root.resolve("resegmented-then-revised"));
        git(dir, "init", "-q", "-b", "main");
        Path file = dir.resolve("topic.adoc");
        String v1 = "= Revised\n\n**Lead.** Body one. Body two.\n";
        commit(dir, file, v1, "alice", "2026-06-01T00:00:00Z", "topic");
        GitDocumentMaterializer.Result first = GitDocumentMaterializer.materialize(dir, file);
        storeAsAnEarlierSplitter(first.anchor(), "**Lead.**", "Body one.");
        commit(dir, file, v1 + "\n_Next._ More.\n", "bob", "2026-06-02T00:00:00Z", "add a paragraph");

        GitDocumentMaterializer.Result reopened = GitDocumentMaterializer.materialize(dir, file);
        assertTrue(reopened.note().startsWith("Rebuilt from git"), reopened.note());
        assertEquals(2, reopened.commits(), "both commits written, the first again");
        assertEquals(List.of("**Lead.**", "Body one.", "Body two.", "More.", "Revised", "_Next._"), storedSentences(reopened.anchor()));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    /** Every sentence the store holds for a document, footnotes' included, sorted. */
    private static List<String> storedSentences(PublicId anchor) {
        List<String> texts = new ArrayList<>();
        for (List<GitDocumentMaterializer.StoredSentence> block : GitDocumentMaterializer.load(anchor).orElseThrow().sentences().values()) {
            collect(block, texts);
        }
        texts.sort(null);
        return texts;
    }

    private static void collect(List<GitDocumentMaterializer.StoredSentence> sentences, List<String> texts) {
        for (GitDocumentMaterializer.StoredSentence sentence : sentences) {
            texts.add(sentence.text());
            for (GitDocumentMaterializer.StoredInline inline : sentence.inlines()) {
                collect(inline.notes(), texts);
            }
        }
    }

    private static long sentenceNid(PublicId anchor, String text) {
        return GitDocumentMaterializer.load(anchor).orElseThrow().sentences().values().stream().flatMap(List::stream)
                .filter(s -> s.text().equals(text)).findFirst().orElseThrow().nid();
    }

    /**
     * Leaves the store as a splitter that missed the end after {@code lead} would have: a later
     * version of that sentence holding both texts, and the second sentence retired, under the
     * stamp coordinates the materializer wrote them with.
     */
    private static void storeAsAnEarlierSplitter(PublicId anchor, String lead, String next) {
        long leadNid = sentenceNid(anchor, lead);
        long nextNid = sentenceNid(anchor, next);
        SemanticEntityVersion version = latestVersion(leadNid);
        dev.ikm.tinkar.entity.StampEntity<?> stamp = version.stamp();
        SemanticEntity<?> semantic = EntityHandle.get(leadNid).expectSemantic();
        PublicId pattern = PrimitiveData.publicId(semantic.patternNid());
        PublicId referenced = PrimitiveData.publicId(semantic.referencedComponentNid());
        dev.ikm.tinkar.terms.EntityProxy.Concept author = dev.ikm.tinkar.terms.EntityProxy.Concept.make(stamp.authorNid());
        dev.ikm.tinkar.terms.EntityProxy.Concept module = dev.ikm.tinkar.terms.EntityProxy.Concept.make(stamp.moduleNid());
        dev.ikm.tinkar.terms.EntityProxy.Concept path = dev.ikm.tinkar.terms.EntityProxy.Concept.make(stamp.pathNid());
        long time = version.time() + 1;
        PublicId leadId = PrimitiveData.publicId(leadNid);
        try (dev.ikm.tinkar.entity.transaction.StampedWriter writer = dev.ikm.tinkar.entity.transaction.StampedWriter.open(
                "an earlier splitter", State.ACTIVE, time, author, module, path)) {
            writer.semantic(leadId, pattern, referenced, VertexMaterializer.value(leadId.asUuidArray()[0], KometConcept.SENTENCE,
                    java.util.Map.of(KometConcept.SEGMENT_TEXT, lead + " " + next)));
            writer.restamp(State.INACTIVE, time, author, module, path);
            writer.semantic(PrimitiveData.publicId(nextNid), pattern, referenced, latest(nextNid));
            writer.commit();
        }
    }

    private void commit(Path dir, Path file, String text, String author, String date, String message) throws Exception {
        Files.writeString(file, text);
        git(dir, "add", file.getFileName().toString());
        git(dir, "-c", "user.name=" + author, "-c", "user.email=" + author + "@example.test", "commit", "-q", "--no-gpg-sign",
                "--date=" + date, "-m", message);
    }

    private static EntityVertex latest(java.util.UUID id) {
        return latest(EntityService.get().nidForPublicId(dev.ikm.tinkar.common.id.PublicIds.of(id)));
    }

    private static EntityVertex latest(long nid) {
        return (EntityVertex) latestVersion(nid).fieldValues().get(0);
    }

    private static SemanticEntityVersion latestVersion(long nid) {
        SemanticEntityVersion latest = null;
        for (Object o : EntityHandle.get(nid).expectSemantic().versions()) {
            SemanticEntityVersion v = (SemanticEntityVersion) o;
            if (latest == null || v.time() >= latest.time()) {
                latest = v;
            }
        }
        return latest;
    }

    private static int activeVersions(long nid) {
        int count = 0;
        for (Object o : EntityHandle.get(nid).expectSemantic().versions()) {
            SemanticEntityVersion v = (SemanticEntityVersion) o;
            if (v.state() == State.ACTIVE) {
                count++;
            }
        }
        return count;
    }

    private static Object property(EntityVertex vertex, ConceptFacade key) {
        return vertex.properties().get(key.nid());
    }

    private static long[] members(EntityVertex vertex) {
        Object members = vertex.properties().get(KometConcept.DOCUMENT_ELEMENT_MEMBERS.nid());
        return members instanceof LongIdList ids ? ids.toArray() : new long[0];
    }

    private static long memberWithTitle(EntityVertex parent, String title) {
        for (long member : members(parent)) {
            if (title.equals(property(latest(member), KometConcept.DOCUMENT_ELEMENT_TITLE))) {
                return member;
            }
        }
        throw new AssertionError("no member titled " + title);
    }

    /** Depth-first through Members for the line vertex whose source is the text. */
    private static long findLine(EntityVertex from, String source) {
        List<Long> stack = new ArrayList<>();
        for (long m : members(from)) {
            stack.add(m);
        }
        while (!stack.isEmpty()) {
            long nid = stack.removeLast();
            EntityVertex vertex = latest(nid);
            if (source.equals(property(vertex, KometConcept.LINE_SOURCE))) {
                return nid;
            }
            for (long m : members(vertex)) {
                stack.add(m);
            }
        }
        throw new AssertionError("no line " + source);
    }

    /** Whether a vertex of the meaning and line source has an inactive latest version. */
    private static boolean retired(long patternNid, ConceptFacade meaning, String source) {
        boolean[] found = {false};
        EntityService.get().forEachSemanticOfPattern(patternNid, semantic -> {
            SemanticEntityVersion latest = latestVersion(semantic.nid());
            if (latest.state() == State.INACTIVE && latest.fieldValues().get(0) instanceof EntityVertex v
                    && v.getMeaningNid() == meaning.nid() && source.equals(property(v, KometConcept.LINE_SOURCE))) {
                found[0] = true;
            }
        });
        return found[0];
    }

    /** The vertex whose Members hold the child, searched from a vertex down. */
    private static long parentOf(EntityVertex from, long child) {
        List<Long> stack = new ArrayList<>();
        for (long m : members(from)) {
            stack.add(m);
        }
        while (!stack.isEmpty()) {
            long nid = stack.removeLast();
            long[] own = members(latest(nid));
            for (long m : own) {
                if (m == child) {
                    return nid;
                }
                stack.add(m);
            }
        }
        throw new AssertionError("no parent of " + child);
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
    }
}
