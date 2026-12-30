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
import design.knowledge.stamp.adoc.dialect.Document;
import design.knowledge.stamp.adoc.dialect.IkeDialectParser;
import design.knowledge.stamp.adoc.dialect.InlineMarkup;
import design.knowledge.stamp.adoc.dialect.Reference;
import design.knowledge.stamp.adoc.dialect.Segmenter;
import design.knowledge.stamp.adoc.git.GitRepo;
import design.knowledge.stamp.adoc.identity.GitIdentityAdapter;
import design.knowledge.stamp.adoc.identity.Identity;
import design.knowledge.stamp.adoc.identity.Uuid5;
import design.knowledge.stamp.adoc.model.CommitEvent;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import design.knowledge.stamp.adoc.model.AnnotationTarget;
import design.knowledge.stamp.adoc.model.LineId;
import design.knowledge.stamp.adoc.model.SegmentId;
import design.knowledge.stamp.adoc.model.StampHistory;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.komet.terms.KometPattern;
import dev.ikm.tinkar.common.id.LongIdList;
import dev.ikm.tinkar.common.id.LongIds;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.entity.Entity;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.FieldDefinitionForEntity;
import dev.ikm.tinkar.entity.PatternEntity;
import dev.ikm.tinkar.entity.PatternEntityVersion;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.graph.EntityVertex;
import dev.ikm.tinkar.entity.transaction.StampedWriter;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.EntityFacade;
import dev.ikm.tinkar.terms.EntityProxy;
import dev.ikm.tinkar.terms.EntityProxy.Semantic;
import dev.ikm.tinkar.terms.KernelConcept;
import dev.ikm.tinkar.terms.PatternFacade;
import dev.ikm.tinkar.terms.State;
import org.eclipse.collections.api.map.primitive.MutableLongObjectMap;
import org.eclipse.collections.impl.factory.primitive.LongObjectMaps;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Git to graph as semantic vertices (IKE-Network/ike-issues#1313; design
 * {@code design-2026-10-20-instance-data}): writes one file's history into the open store as a
 * pattern of its own, derived from the starter set's Document vertex template, whose elements
 * are the document's vertices. Every line and every block is a semantic whose one field is a
 * vertex carrying its meaning concept and its properties keyed by concept; the inline references
 * of a line are vertices too. Below the line, every sentence and every inline element is a vertex
 * with its own identity and versions (design {@code design-2026-10-21-stored-text-segments}): a
 * block's Content lists its sentences, a sentence's Members its inline elements, and a reflow,
 * which changes lines, writes no sentence version. Sentences never author a byte: the lines'
 * Line source is the file. Parentage and order are each parent's versioned Members property,
 * since a semantic's referenced component is fixed on its chronology: every vertex references the
 * document's root vertex, and the root references the document's pattern.
 *
 * <p>The walk is the one {@link GitDocumentMaterializer} makes: one STAMP per commit that changed
 * the file, from the commit's own coordinates, under the document's own module ({@link DocumentModules}),
 * a kind of File module, itself a kind of Local module, since the repository is the record. A commit writes a version of each vertex
 * whose meaning or properties changed, an inactive version of each vertex it removed, the git
 * source beside the root, and an Annotation semantic per trailer. Identities are UUID5s of frozen
 * keys, so a later run converges and skips the commits the git source records.
 *
 * <p>The default model: {@link GitDocumentMaterializer#materialize(Path, Path, boolean)} hands
 * every file to this writer unless the system property {@value #MODEL_PROPERTY}{@code =prose}
 * selects the prose-element model. A document already stored as prose elements is materialized
 * again as vertices when it is next opened; the lists of stored documents then show the vertex
 * document in its place.
 */
public final class VertexMaterializer {

    /**
     * The system property that selects the document model: semantic vertices by default, the
     * prose-element model when it is {@code prose} (IKE-Network/ike-issues#1313).
     */
    public static final String MODEL_PROPERTY = "ike.document.model";

    private static final Logger LOG = LoggerFactory.getLogger(VertexMaterializer.class);

    private VertexMaterializer() {
    }

    /** @return whether documents are materialized as semantic vertices: unless the model property says {@code prose} */
    public static boolean enabled() {
        return !"prose".equalsIgnoreCase(System.getProperty(MODEL_PROPERTY, "vertex").strip());
    }

    /** The terms the vertex model writes with, which a store built from an older starter set lacks. */
    private static final List<EntityFacade> TERMS = List.of(KometConcept.DOCUMENT_VERTEX, KometConcept.DOCUMENT_VERTEX_VALUE,
            KometConcept.LINE_SOURCE, KometConcept.DOCUMENT_STRUCTURE, KernelConcept.VERTEX_FIELD, KernelConcept.FILE_MODULE);

    /**
     * The vertex model's terms the open store lacks: none in a store built from the current IKE
     * starter set, some in one built before 2026-10-21.
     *
     * @return their names, empty when the store holds them all
     */
    public static List<String> missingTerms() {
        List<String> absent = new ArrayList<>();
        for (EntityFacade term : TERMS) {
            if (GitStampVocabulary.entityAbsent(term)) {
                absent.add(term.description());
            }
        }
        return absent;
    }

    /**
     * Whether new documents and journals are written as vertices in the open store: the model is
     * vertex and the store holds its terms. A store built from an older starter set keeps working,
     * in the prose-element model, until the current starter set is loaded into it.
     *
     * @return whether to write vertices
     */
    public static boolean available() {
        return enabled() && missingTerms().isEmpty();
    }

    /** What a person is told when the store's lack of the terms put a document in the prose-element model; empty otherwise. */
    public static String fallbackNote() {
        if (!enabled()) {
            return "";
        }
        List<String> absent = missingTerms();
        return absent.isEmpty() ? "" : " Stored as prose elements: this knowledge base lacks the document vertex terminology ("
                + String.join(", ", absent) + "); load the current IKE starter set into it (File › Import Dataset, its reasoned pb zip) "
                + "to store documents as vertices, then Rebuild from Git or Remove Superseded Documents.";
    }

    /** One vertex ready to write: its identity, what it references, its value and a comparable signature. */
    record Written(Semantic proxy, PublicId referenced, EntityVertex value, String signature, Kind kind) { }

    /** What a vertex stands for, for the counts a run reports. */
    enum Kind { ROOT, BLOCK, LINE, REFERENCE, SENTENCE, INLINE }

    /** The terms sentences and inline elements are written with; a store without them gets lines and blocks only. */
    private static final List<EntityFacade> SEGMENT_TERMS = List.of(KometConcept.SENTENCE, KometConcept.BLOCK_CONTENT, KometConcept.SEGMENT_TEXT,
            KometConcept.EMPHASIS, KometConcept.INLINE_ROLE);

    /** @return whether the open store holds the terms for sentences and inline elements */
    public static boolean segmentsAvailable() {
        return SEGMENT_TERMS.stream().noneMatch(GitStampVocabulary::entityAbsent);
    }

    /**
     * Materialize a file's first-parent history as semantic vertices.
     *
     * <p>A run that skips the commits the store records first checks that the store holds the
     * sentences this build derives for the last of them (IKE-Network/ike-issues#1382). A sentence's
     * identity carries its position among the document's sentences at the commit that introduced it,
     * so a change to how text is split into sentences moves identities well beyond the sentences it
     * splits, and writing new commits over sentences an earlier splitter stored would leave both in
     * the store. When they differ, the document is dropped and materialized again from git, which
     * is its record, and the result's note says so. When it cannot be dropped, the run goes on as
     * before and the note says why it was not rebuilt.
     *
     * <p>A commit is written at the time its place in the history gives it ({@link CommitTimes}):
     * git dates commits in whole seconds, and two commits of one second get two times. A document
     * whose git source names a commit at another time was stored by a build that gave both one time,
     * so that the later commit took the earlier one's place or stood beside it at the same time. It
     * is dropped and materialized again from git too. When it cannot be dropped, those commits are
     * written again, each at its own time, and the note says so.
     *
     * @param repoRoot working-tree root
     * @param file     path within it, absolute or root-relative
     * @param onlyNew  skip commits the store already records
     * @return what was written; its anchor is the document's root vertex
     * @throws IOException if the repository or the file cannot be read
     */
    public static GitDocumentMaterializer.Result materialize(Path repoRoot, Path file, boolean onlyNew) throws IOException {
        try {
            return write(repoRoot, file, onlyNew, onlyNew);
        } catch (SentencesDiffer differ) {
            try {
                DocumentScopes.dropForRebuild(differ.anchor);
            } catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException refused) {
                LOG.warn("{}: {}; not rebuilt from git: {}", differ.name, differ.reason, refused.getMessage());
                return write(repoRoot, file, onlyNew, false).noted("Its stored sentences differ from what this build's sentence "
                        + "splitter finds (" + differ.reason + "), and it was not rebuilt from git: " + refused.getMessage());
            }
            LOG.info("{}: {}; rebuilding from git", differ.name, differ.reason);
            return write(repoRoot, file, false, false).noted("Rebuilt from git: its stored sentences differed from what this "
                    + "build's sentence splitter finds (" + differ.reason + ").");
        } catch (OtherTimes other) {
            try {
                DocumentScopes.dropForRebuild(other.anchor);
            } catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException refused) {
                LOG.warn("{}: {} commit(s) stored at another time than their place in the history gives; not rebuilt from git: {}",
                        other.name, other.commits, refused.getMessage());
                String why = String.valueOf(refused.getMessage());
                return write(repoRoot, file, onlyNew, false).noted("It was stored before commits made in the same second were given "
                        + "times of their own, and it was not rebuilt from git: " + why + (why.endsWith(".") ? "" : ".")
                        + " Those commits were written again, each at its own time.");
            }
            LOG.info("{}: {} commit(s) stored at another time than their place in the history gives; rebuilding from git",
                    other.name, other.commits);
            return write(repoRoot, file, false, false).noted("Rebuilt from git: it was stored before commits made in the same second "
                    + "were given times of their own.");
        }
    }

    /**
     * Thrown before a run writes anything, when the document's git source names a commit at another
     * time than its place in the history gives it ({@link CommitTimes}).
     */
    private static final class OtherTimes extends RuntimeException {

        private final PublicId anchor;
        private final String name;
        private final int commits;

        OtherTimes(PublicId anchor, String name, int commits) {
            super(name + ": " + commits + " commit(s) stored at another time than their place in the history gives", null, false, false);
            this.anchor = anchor;
            this.name = name;
            this.commits = commits;
        }
    }

    /**
     * Thrown before a run writes anything, when the store's sentences differ from what this build
     * derives for the last commit the store records.
     */
    private static final class SentencesDiffer extends RuntimeException {

        private final PublicId anchor;
        private final String name;
        private final String reason;

        SentencesDiffer(PublicId anchor, String name, String reason) {
            super(name + ": " + reason, null, false, false);
            this.anchor = anchor;
            this.name = name;
            this.reason = reason;
        }
    }

    /**
     * One materialization run.
     *
     * @param check whether to stop with {@link SentencesDiffer} when the store's sentences differ from the derived ones,
     *              and with {@link OtherTimes} when the store names a commit at another time than its place in the history gives
     */
    private static GitDocumentMaterializer.Result write(Path repoRoot, Path file, boolean onlyNew, boolean check) throws IOException {
        requirePresent(TERMS);
        GitIdentityAdapter adapter = GitIdentityAdapter.fromMailmap(repoRoot);
        String component = repoRoot.toAbsolutePath().normalize().getFileName().toString();
        try (GitRepo repo = GitRepo.open(repoRoot)) {
            String branch = repo.branch();
            StampHistory history = repo.stampHistoryOf(file);
            CommitTimes times = CommitTimes.of(history.events());
            Path relative = history.file();
            String path = relative.toString().replace('\\', '/');
            Optional<java.util.UUID> declared;
            try {
                declared = DocumentIdentity.declared(repo.headLines(relative));
            } catch (IOException notInHead) {
                declared = Optional.empty();
            }
            DocumentIdentity.Keyed keyed = DocumentIdentity.keyed(component, path, declared);
            DocumentIdentity.requireOwn(keyed, repoRoot.resolve(relative));
            DocumentIdentity.replace(keyed);                          // a copy read before :document-id: was added
            String key = keyed.key();
            String name = GitDocumentMaterializer.topicId(repo, relative).orElse(path);
            PublicId patternId = PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex-pattern:" + key));
            Semantic root = semantic("vertex:" + key + ":document");
            Semantic source = semantic("vertex-source:" + key);
            Map<LineId, String> lastText = new HashMap<>();
            Map<String, Written> last = new HashMap<>();
            boolean patternWritten = !GitStampVocabulary.entityAbsent(EntityProxy.Pattern.make(patternId));
            if (patternWritten && SharedDocuments.shared(root.publicId())) {
                // A document is named by its working tree's folder and its path, so two repositories whose folders
                // have one name can hold two documents of one identity. A shared one may be someone else's.
                Set<String> theirs = recordedCommits(root).keySet();
                if (history.events().stream().noneMatch(event -> theirs.contains(event.commit().sha()))) {
                    throw new IOException("A shared document named " + component + "/" + path + " is in this knowledge base, and it is not"
                            + " this file: they have no commit in common. Rename the folder " + component + " to open this file too.");
                }
            }
            if (patternWritten && keyed.declared().isPresent() && DocumentEditor.pending(root.publicId()).isEmpty()
                    && dev.ikm.tinkar.entity.boundary.EntityBoundaries.savedInFile(DocumentScopes.rootNid(root.publicId()))) {
                // Known by its document ID, and its history as git walks it now shares no commit with the copy the
                // knowledge base holds: a rename git does not follow starts the history again. Read it afresh,
                // rather than write its lines beside the copy's.
                Set<String> held = recordedCommits(root).keySet();
                if (!held.isEmpty() && history.events().stream().noneMatch(event -> held.contains(event.commit().sha()))) {
                    LOG.info("{}: its history shares no commit with the copy held under its document ID; reading it afresh", path);
                    DocumentScopes.dropForRebuild(root.publicId());
                    patternWritten = false;
                }
            }
            // A commit is in the store when the document's git source names it at the time its place in the history
            // gives it. One named at another time is from a build that gave two commits of one second one time: the
            // run stops for a rebuild from git, or, where that was refused, writes the commit again at its time.
            Map<String, Set<Long>> named = patternWritten ? recordedCommits(root) : Map.of();
            Set<String> recorded = new HashSet<>();
            int otherTimes = 0;
            for (CommitEvent event : history.events()) {
                Set<Long> at = named.get(event.commit().sha());
                if (at != null && at.contains(times.of(event.commit()))) {
                    recorded.add(event.commit().sha());
                } else if (at != null) {
                    otherTimes++;
                }
            }
            if (check && otherTimes > 0) {
                throw new OtherTimes(root.publicId(), name, otherTimes);
            }
            if (!onlyNew) {
                recorded = Set.of();
            }
            int lines = 0;
            int blocks = 0;
            int references = 0;
            int sentences = 0;
            int annotations = 0;
            int narrations = 0;
            boolean segments = segmentsAvailable();
            boolean unchecked = check && segments && patternWritten;
            int skipped = 0;
            String previousPath = null;
            for (CommitEvent event : history.events()) {
                // a commit that renamed or moved the file without changing its text records its new path (decision 5)
                boolean moved = previousPath != null && !previousPath.equals(event.pathAtCommit());
                previousPath = event.pathAtCommit();
                boolean contentRecorded = !event.touchesFile() && !moved || recorded.contains(event.commit().sha());
                List<Semantic> pendingAnnotations = new ArrayList<>();
                List<Semantic> retractions = new ArrayList<>();
                for (CommitEvent.AnnotationEvent a : event.annotations()) {
                    if (a.kind() == AnnotationKind.RETRACTION) {
                        // a retraction writes no semantic of its own: it retires what it withdraws (#1300)
                        pendingAnnotations.add(null);
                        retractions.addAll(GitDocumentMaterializer.retractable(a,
                                ref -> GitDocumentMaterializer.annotationProxy("vertex-annotation:" + key, ref)));
                        continue;
                    }
                    Semantic proxy = GitDocumentMaterializer.annotationProxy("vertex-annotation:" + key,
                            new CommitEvent.AnnotationRef(event.commit().sha(), a.index(), a.annotation().id()));
                    pendingAnnotations.add(!onlyNew || GitStampVocabulary.entityAbsent(proxy) ? proxy : null);
                }
                for (CommitEvent.Line line : event.introduced()) {
                    lastText.put(line.id(), line.text());
                }
                for (CommitEvent.Line line : event.retexted()) {
                    lastText.put(line.id(), line.text());
                }
                if (contentRecorded && pendingAnnotations.stream().allMatch(java.util.Objects::isNull) && retractions.isEmpty()) {
                    if (event.touchesFile() && patternWritten) {
                        adopt(last, snapshot(key, patternId, root, event.manifest(), lastText, segments ? event.segments() : null));
                    }
                    skipped++;
                    continue;                                    // already in the store
                }
                if (unchecked) {
                    unchecked = false;                           // before the first write: what it compares against must be what the store holds
                    requireSentencesAsDerived(root.publicId(), name, patternId, last);
                }
                GitStampTerms.GitStamp stamp = DocumentIdentity.underOwnModule(times.at(
                        GitStampTerms.GitStamp.of(adapter.coordinatesOf(event, DocumentModules.component(component, path), branch)),
                        event.commit().sha()), keyed);
                GitStampVocabulary.seedIfAbsent(stamp, adapter.author(event.commit().author()));
                Map<String, Written> now = null;
                List<GitDocumentMaterializer.Narration> narrated = new ArrayList<>();
                try (StampedWriter writer = stamp.openWriter("git-vertices " + event.commit().sha().substring(0, 7))) {
                    if (!patternWritten) {
                        writer.pattern(patternId, KometConcept.DOCUMENT_VERTEX, KometConcept.DOCUMENT_STRUCTURE,
                                StampedWriter.field(KometConcept.DOCUMENT_VERTEX_VALUE, KometConcept.DOCUMENT_STRUCTURE, KernelConcept.VERTEX_FIELD));
                        writer.fullyQualifiedName(patternId, name);
                        patternWritten = true;
                    }
                    if (event.touchesFile() && !contentRecorded) {
                        now = snapshot(key, patternId, root, event.manifest(), lastText, segments ? event.segments() : null);
                        for (Map.Entry<String, Written> e : now.entrySet()) {
                            Written before = last.get(e.getKey());
                            Written vertex = e.getValue();
                            if (before == null || !before.signature().equals(vertex.signature())) {
                                writer.semantic(vertex.proxy().publicId(), patternId, vertex.referenced(), vertex.value());
                                switch (vertex.kind()) {
                                    case LINE -> lines += before == null ? 1 : 0;
                                    case BLOCK, ROOT -> blocks++;
                                    case REFERENCE -> references++;
                                    case SENTENCE -> sentences++;
                                    case INLINE -> { }
                                }
                            }
                        }
                        writer.semantic(source.publicId(), KometPattern.GIT_SOURCE_PATTERN.publicId(), root.publicId(),
                                event.pathAtCommit(), event.commit().sha());
                    } else if (moved && !contentRecorded) {
                        writer.semantic(source.publicId(), KometPattern.GIT_SOURCE_PATTERN.publicId(), root.publicId(),
                                event.pathAtCommit(), event.commit().sha());
                    }
                    for (int i = 0; i < event.annotations().size(); i++) {
                        Semantic proxy = pendingAnnotations.get(i);
                        if (proxy == null) {
                            continue;                            // already in the store
                        }
                        CommitEvent.AnnotationEvent a = event.annotations().get(i);
                        if (a.annotation().target() instanceof AnnotationTarget.ChangeSet) {
                            narrated.add(new GitDocumentMaterializer.Narration(proxy, a));
                            continue;                            // a comment on a commit's STAMP: written below, by its annotator (#1355)
                        }
                        Optional<ConceptFacade> meaning = StampedDocumentTerms.meaning(a);
                        if (meaning.isEmpty()) {
                            LOG.warn("{}: annotation {} names {}, which this store does not hold; not written",
                                    name, event.commit().sha().substring(0, 7), a.meaning());
                            continue;
                        }
                        // the annotated lines, and the sentences the range covers, whole or in part (#1313; decision 9 revised)
                        List<CommitEvent.SentenceFragment> fragments = segments ? a.fragments() : List.of();
                        List<SegmentId> judged = fragments.stream().map(CommitEvent.SentenceFragment::sentence).toList();
                        long[] nids = new long[a.lines().size() + judged.size()];
                        for (int j = 0; j < a.lines().size(); j++) {
                            nids[j] = EntityService.get().nidForSemantic(patternId, lineProxy(a.lines().get(j)).publicId());
                        }
                        for (int j = 0; j < judged.size(); j++) {
                            nids[a.lines().size() + j] = EntityService.get().nidForSemantic(patternId, semantic(segmentKey(judged.get(j))).publicId());
                        }
                        writer.semantic(proxy.publicId(), KometPattern.ANNOTATION_PATTERN.publicId(), root.publicId(),
                                meaning.get(), EntityProxy.make(GitDocumentMaterializer.reviewedStampNid(source, a.reviewedSha())),
                                LongIds.list.of(nids), a.text(), StampedDocumentTerms.textRange(a.lines().size(), fragments));
                        annotations++;
                    }
                    writer.commit();
                }
                for (GitDocumentMaterializer.Narration n : narrated) {
                    if (GitDocumentMaterializer.narrate(stamp, source, n)) {
                        narrations++;
                    }
                }
                annotations += GitDocumentMaterializer.retract(stamp, event.commit().sha(), retractions);
                if (now != null) {
                    List<Written> retired = new ArrayList<>();
                    for (Map.Entry<String, Written> e : last.entrySet()) {
                        if (!now.containsKey(e.getKey())) {
                            retired.add(e.getValue());
                        }
                    }
                    if (!retired.isEmpty()) {
                        // What a commit removed gets an inactive version under that commit's coordinates,
                        // so the graph records the withdrawal where git recorded it.
                        try (StampedWriter writer = StampedWriter.open("git-vertices-retire " + event.commit().sha().substring(0, 7),
                                State.INACTIVE, stamp.time(), stamp.author(), stamp.module(), stamp.path())) {
                            for (Written vertex : retired) {
                                writer.semantic(vertex.proxy().publicId(), patternId, vertex.referenced(), vertex.value());
                            }
                            writer.commit();
                        }
                    }
                    adopt(last, now);
                }
            }
            if (unchecked) {
                requireSentencesAsDerived(root.publicId(), name, patternId, last);
            }
            ResponsiblePersons.recordIfAbsent(history.events().stream().map(event -> adapter.author(event.commit().author())).toList());
            LOG.info("Materialized {} as vertices of '{}': {} commit(s) written, {} already recorded, {} line(s), {} block version(s), "
                    + "{} reference version(s), {} sentence version(s), {} annotation(s), {} narration(s)", path, name,
                    history.events().size() - skipped, skipped, lines, blocks, references, sentences, annotations, narrations);
            return new GitDocumentMaterializer.Result(root.publicId(), name, history.events().size() - skipped, lines, annotations,
                    blocks, references, repo.headRevision());
        }
    }

    // ── a file in a folder without git ────────────────────────────────────────

    /** What names the one version of a file in a folder without git: never a git commit's SHA. */
    static final String TEXT_REVISION = "text-";

    /**
     * Whether a recorded revision names the one version of a file in a folder without git.
     *
     * @param revision the revision a document's git source records
     * @return whether it is not a git commit
     */
    static boolean textRevision(String revision) {
        return revision != null && revision.startsWith(TEXT_REVISION);
    }

    /**
     * Reads a file in a folder without git as one version (IKE-Network/ike-issues#1313; the second
     * question before step 2 of {@code design-2026-11-22-knowledge-shared-local}, settled by KEC on
     * 2026-11-22). An ordinary file has no history, only its text and the time it was last changed,
     * so every line gets the same STAMP: that time, the person Komet opens as, and the document's own
     * module, on the development path. Its lines, blocks and sentences are named as a first commit
     * names them, by a revision made from the text ({@link #TEXT_REVISION} and a digest), which never
     * names a git commit. The folder plays the working tree's part in the document's identity, so
     * starting git history in the folder later reads the document under the same identity.
     *
     * <p>A document the store already holds at this text is not written again. One read from an
     * earlier text of the file is dropped and read again, unless an edit of it is pending in Komet.
     *
     * @param folder the folder holding the file
     * @param file   the file, absolute or relative to the folder
     * @param author the person Komet opens as
     * @return what was written; its anchor is the document's root vertex, and its commit the revision
     * @throws IOException if the file cannot be read
     */
    public static GitDocumentMaterializer.Result materializeVersion(Path folder, Path file, ConceptFacade author) throws IOException {
        requirePresent(TERMS);
        Path root = folder.toAbsolutePath().normalize();
        Path relative = root.relativize(root.resolve(file).toAbsolutePath().normalize());
        String path = relative.toString().replace('\\', '/');
        String component = root.getFileName().toString();
        List<String> lines = java.nio.file.Files.readAllLines(root.resolve(relative));
        String revision = revisionOf(lines);
        GitIdentityAdapter adapter = GitIdentityAdapter.raw();
        DocumentIdentity.Keyed keyed = DocumentIdentity.keyed(component, path, DocumentIdentity.declared(lines));
        DocumentIdentity.requireOwn(keyed, root.resolve(relative));
        DocumentIdentity.replace(keyed);                              // a copy read before :document-id: was added
        String key = keyed.key();
        String name = GitDocumentMaterializer.topicIdOf(lines).orElse(path);
        PublicId patternId = PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex-pattern:" + key));
        Semantic rootVertex = semantic("vertex:" + key + ":document");
        Semantic source = semantic("vertex-source:" + key);
        boolean patternWritten = !GitStampVocabulary.entityAbsent(EntityProxy.Pattern.make(patternId));
        if (patternWritten) {
            Set<String> recorded = recordedCommits(rootVertex).keySet();
            // a file known by its document ID and renamed or moved is read again at its new path
            boolean samePath = GitDocumentMaterializer.recordedPath(rootVertex.publicId()).map(path::equals).orElse(true);
            if (recorded.contains(revision) && samePath || DocumentEditor.pending(rootVertex.publicId()).isPresent()) {
                return new GitDocumentMaterializer.Result(rootVertex.publicId(), name, 0, 0, 0, 0, 0, revision);
            }
            DocumentScopes.dropForRebuild(rootVertex.publicId());      // read from an earlier text of the file
            patternWritten = false;
        }
        List<LineId> manifest = new ArrayList<>(lines.size());
        Map<LineId, String> text = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            LineId id = new LineId(revision, path, i + 1);
            manifest.add(id);
            text.put(id, lines.get(i));
        }
        boolean segments = segmentsAvailable();
        Map<String, Written> now = snapshot(key, patternId, rootVertex, manifest, text, segments ? firstSegments(lines, revision, path) : null);
        long time = java.nio.file.Files.getLastModifiedTime(root.resolve(relative)).toMillis();
        GitStampTerms.GitStamp stamp = DocumentIdentity.underOwnModule(new GitStampTerms.GitStamp(GitStampTerms.concept(adapter.stamp(revision)),
                State.ACTIVE, time, author, GitStampTerms.concept(adapter.module(DocumentModules.component(component, path))),
                KernelConcept.DEVELOPMENT_PATH), keyed);
        GitStampVocabulary.seedIfAbsent(stamp);
        int written = 0;
        int blocks = 0;
        int references = 0;
        try (StampedWriter writer = stamp.openWriter("file-version " + path)) {
            if (!patternWritten) {
                writer.pattern(patternId, KometConcept.DOCUMENT_VERTEX, KometConcept.DOCUMENT_STRUCTURE,
                        StampedWriter.field(KometConcept.DOCUMENT_VERTEX_VALUE, KometConcept.DOCUMENT_STRUCTURE, KernelConcept.VERTEX_FIELD));
                writer.fullyQualifiedName(patternId, name);
            }
            for (Written vertex : now.values()) {
                writer.semantic(vertex.proxy().publicId(), patternId, vertex.referenced(), vertex.value());
                switch (vertex.kind()) {
                    case LINE -> written++;
                    case BLOCK, ROOT -> blocks++;
                    case REFERENCE -> references++;
                    case SENTENCE, INLINE -> { }
                }
            }
            writer.semantic(source.publicId(), KometPattern.GIT_SOURCE_PATTERN.publicId(), rootVertex.publicId(), path, revision);
            writer.commit();
        }
        LOG.info("Read {} as one version of '{}', from a folder without git: {} line(s), {} block(s)", path, name, written, blocks);
        return new GitDocumentMaterializer.Result(rootVertex.publicId(), name, 1, written, 0, blocks, references, revision);
    }

    // ── a document made in this knowledge base ────────────────────────────────

    /**
     * Who wrote a line of a document made in this knowledge base, and when.
     *
     * @param authorNid the author's nid
     * @param time      the time, in epoch milliseconds
     */
    record Provenance(long authorNid, long time) { }

    /**
     * The identity key of a document made in this knowledge base: its identity alone, with no folder
     * or path in it, so nothing about where a file is kept can change it (decision 4 of
     * {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28).
     *
     * @param identity the document's identity, the public id of its own module
     * @return the key its pattern, root vertex, blocks and source are named by
     */
    static String keptHereKey(java.util.UUID identity) {
        return "document:" + identity;
    }

    /**
     * Writes a document kept only in this knowledge base, made here: by New Document from a title,
     * or by Copy into This Knowledge Base from the lines of another document (decisions 3 and 4 of
     * {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28). It is written
     * as a file's first version is, under a module of its own whose public id is the document's
     * identity, a kind of Local module, since there is no file to be its record. Its lines, blocks
     * and sentences are named by a revision made from the identity and the text, which never names
     * a git commit, so two documents of one text are two documents.
     *
     * <p>Each line is written under its own author and time where {@code lines} gives one, as a copy
     * keeps each line's; the document's structure, its sentences and its source, and any line given
     * none, are written under {@code author} at {@code time}.
     *
     * @param identity the document's identity, new
     * @param title    its title, the name of its module and its pattern
     * @param path     the path it records, the file name a later move to a file starts from
     * @param text     its text
     * @param lines    who wrote each line and when, by its 0-based index, or null for the document's own
     * @param author   who made the document
     * @param time     when, in epoch milliseconds
     * @return what was written; its anchor is the document's root vertex
     * @throws IllegalStateException when the store holds a document of that identity already
     */
    static GitDocumentMaterializer.Result writeHere(java.util.UUID identity, String title, String path, List<String> text,
                                                   java.util.function.IntFunction<Provenance> lines, ConceptFacade author, long time) {
        requirePresent(TERMS);
        String key = keptHereKey(identity);
        List<String> named = new ArrayList<>(text.size() + 1);
        named.add(identity.toString());
        named.addAll(text);
        String revision = revisionOf(named);
        PublicId patternId = PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex-pattern:" + key));
        Semantic rootVertex = semantic("vertex:" + key + ":document");
        Semantic source = semantic("vertex-source:" + key);
        if (!GitStampVocabulary.entityAbsent(EntityProxy.Pattern.make(patternId))) {
            throw new IllegalStateException("The knowledge base holds a document of the identity " + identity + " already");
        }
        List<LineId> manifest = new ArrayList<>(text.size());
        Map<LineId, String> byLine = new HashMap<>();
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < text.size(); i++) {
            LineId id = new LineId(revision, path, i + 1);
            manifest.add(id);
            byLine.put(id, text.get(i));
            index.put(lineKey(manifest, i + 1), i);
        }
        ConceptFacade module = EntityProxy.Concept.make(title, identity);
        GitStampVocabulary.seedKeptHereModule(module);
        Map<String, Written> now = snapshot(key, patternId, rootVertex, manifest, byLine,
                segmentsAvailable() ? firstSegments(text, revision, path) : null);
        // The lines first, each under who wrote it, so nothing written refers to what is not yet there.
        Map<Provenance, List<Written>> byWriter = new LinkedHashMap<>();
        List<Written> own = new ArrayList<>();
        int written = 0;
        int blocks = 0;
        int references = 0;
        for (Map.Entry<String, Written> entry : now.entrySet()) {
            Written vertex = entry.getValue();
            Integer line = vertex.kind() == Kind.LINE ? index.get(entry.getKey()) : null;   // a line vertex is keyed by its line's identity
            Provenance by = line == null ? null : lines.apply(line);
            switch (vertex.kind()) {
                case LINE -> written++;
                case BLOCK, ROOT -> blocks++;
                case REFERENCE -> references++;
                case SENTENCE, INLINE -> { }
            }
            if (by == null) {
                own.add(vertex);
            } else {
                byWriter.computeIfAbsent(by, b -> new ArrayList<>()).add(vertex);
            }
        }
        try (StampedWriter writer = StampedWriter.open("kept-here-pattern " + path, State.ACTIVE, time, author, module,
                KernelConcept.DEVELOPMENT_PATH)) {
            writer.pattern(patternId, KometConcept.DOCUMENT_VERTEX, KometConcept.DOCUMENT_STRUCTURE,
                    StampedWriter.field(KometConcept.DOCUMENT_VERTEX_VALUE, KometConcept.DOCUMENT_STRUCTURE, KernelConcept.VERTEX_FIELD));
            writer.fullyQualifiedName(patternId, title);
            writer.commit();
        }
        // Every vertex but the root hangs from the root, which is written last with the structure: registered now, under its pattern.
        EntityService.get().nidForSemantic(patternId, rootVertex.publicId());
        for (Map.Entry<Provenance, List<Written>> group : byWriter.entrySet()) {
            try (StampedWriter writer = StampedWriter.open("kept-here-lines " + path, State.ACTIVE, group.getKey().time(),
                    EntityProxy.Concept.make(group.getKey().authorNid()), module, KernelConcept.DEVELOPMENT_PATH)) {
                for (Written vertex : group.getValue()) {
                    writer.semantic(vertex.proxy().publicId(), patternId, vertex.referenced(), vertex.value());
                }
                writer.commit();
            }
        }
        try (StampedWriter writer = StampedWriter.open("kept-here " + path, State.ACTIVE, time, author, module, KernelConcept.DEVELOPMENT_PATH)) {
            for (Written vertex : own) {
                writer.semantic(vertex.proxy().publicId(), patternId, vertex.referenced(), vertex.value());
            }
            writer.semantic(source.publicId(), KometPattern.GIT_SOURCE_PATTERN.publicId(), rootVertex.publicId(), path, revision);
            writer.commit();
        }
        LOG.info("Wrote '{}' as a document kept only in this knowledge base, identity {}: {} line(s), {} block(s), {} line writer(s)",
                title, identity, written, blocks, byWriter.size());
        return new GitDocumentMaterializer.Result(rootVertex.publicId(), title, 1, written, 0, blocks, references, revision);
    }

    /** The revision a file's text is read under: {@link #TEXT_REVISION} and the start of a SHA-256 digest of the text. */
    static String revisionOf(List<String> lines) {
        try {
            java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = sha.digest(String.join("\n", lines).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return TEXT_REVISION + java.util.HexFormat.of().formatHex(digest).substring(0, 34);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The sentences and inline elements of a first version: every one introduced, at its position, under the revision. */
    private static CommitEvent.Segments firstSegments(List<String> lines, String revision, String path) {
        Segmenter.Segmentation now = Segmenter.of(IkeDialectParser.parse(lines));
        List<SegmentId> sentences = new ArrayList<>();
        List<CommitEvent.Segment> introduced = new ArrayList<>();
        List<String> texts = now.texts();
        for (int j = 0; j < texts.size(); j++) {
            SegmentId id = new SegmentId(SegmentId.Kind.SENTENCE, revision, path, j + 1);
            sentences.add(id);
            introduced.add(new CommitEvent.Segment(id, texts.get(j)));
        }
        List<SegmentId> inline = new ArrayList<>();
        List<CommitEvent.Segment> inlineIntroduced = new ArrayList<>();
        for (int j = 0; j < now.inlines().size(); j++) {
            SegmentId id = new SegmentId(SegmentId.Kind.INLINE, revision, path, j + 1);
            inline.add(id);
            inlineIntroduced.add(new CommitEvent.Segment(id, now.inlines().get(j).text()));
        }
        return new CommitEvent.Segments(introduced, List.of(), List.of(), sentences, inlineIntroduced, List.of(), List.of(), inline);
    }

    private static void adopt(Map<String, Written> last, Map<String, Written> now) {
        last.clear();
        last.putAll(now);
    }

    // ── the vertices of one commit ────────────────────────────────────────────

    /**
     * The vertices one commit's text implies, keyed by identity key: the root, a vertex per block,
     * per line and per inline reference, with their parentage as Members in document order; and,
     * when {@code segments} is given, a vertex per sentence and per inline element, the walk's
     * identities matched in order to the sentences {@link Segmenter} finds in the same text.
     */
    static Map<String, Written> snapshot(String documentKey, PublicId patternId, Semantic root, List<LineId> manifest,
                                         Map<LineId, String> text, CommitEvent.Segments segments) {
        List<String> lines = new ArrayList<>(manifest.size());
        for (LineId id : manifest) {
            lines.add(text.getOrDefault(id, ""));
        }
        Document doc = IkeDialectParser.parse(lines);
        List<LineRoles.Role> roles = LineRoles.of(doc);
        Map<Block, String> blockKeys = new HashMap<>();
        for (Block block : doc.blocks()) {
            blockKeys.put(block, block.kind() == Block.Kind.DOCUMENT
                    ? "vertex:" + documentKey + ":document"
                    : "vertex:block:" + documentKey + ":" + block.kind().name().toLowerCase() + ":"
                            + manifest.get((block.headingLine() > 0 ? block.headingLine() : block.firstLine()) - 1).key());
        }
        Map<String, Long> nids = new HashMap<>();
        java.util.function.Function<String, Long> nid = k -> nids.computeIfAbsent(k,
                kk -> EntityService.get().nidForSemantic(patternId, semantic(kk).publicId()));

        // Parentage: a line's parent is the block that owns it; a line no block owns, a blank
        // line, belongs to the deepest block whose span covers it, else to the document.
        Map<Integer, Block> owner = new HashMap<>();
        Map<Block, int[]> span = new HashMap<>();
        Block document = null;
        for (Block block : doc.blocks()) {
            if (block.kind() == Block.Kind.DOCUMENT) {
                document = block;
            }
            for (int line : block.lines()) {
                owner.put(line, block);
            }
        }
        if (document == null) {
            throw new IllegalStateException("the parse has no document block");
        }
        spanOf(document, span);
        Map<Block, List<long[]>> members = new HashMap<>();
        for (Block block : doc.blocks()) {
            List<long[]> own = members.computeIfAbsent(block, b -> new ArrayList<>());
            for (Block child : block.children()) {
                own.add(new long[] {child.firstLine(), nid.apply(blockKeys.get(child))});
            }
        }
        for (int line = 1; line <= lines.size(); line++) {
            Block parent = owner.get(line);
            if (parent == null) {
                parent = deepestCovering(document, line, span);
            }
            members.computeIfAbsent(parent, b -> new ArrayList<>()).add(new long[] {line, nid.apply(lineKey(manifest, line))});
        }

        // Inline references hang from their line, in their order on it.
        Map<String, Long> anchors = new HashMap<>();
        for (Block block : doc.blocks()) {
            if (!block.anchor().isEmpty()) {
                anchors.put(block.anchor(), nid.apply(blockKeys.get(block)));
            }
        }
        Map<Integer, List<Reference>> referencesByLine = new TreeMap<>();
        for (Reference reference : doc.references()) {
            referencesByLine.computeIfAbsent(reference.line(), l -> new ArrayList<>()).add(reference);
        }

        SegmentPlan plan = segments == null ? null : SegmentPlan.of(documentKey, doc, segments, nid);
        Map<String, Written> vertices = new LinkedHashMap<>();
        // The root, then the blocks, then the lines and their references: parents before children.
        for (Block block : doc.blocks()) {
            String key = blockKeys.get(block);
            Map<ConceptFacade, Object> properties = ownProperties(doc, block);
            properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, ordered(members.get(block)));
            if (plan != null && plan.content().containsKey(block)) {
                properties.put(KometConcept.BLOCK_CONTENT, ordered(plan.content().get(block)));
            }
            boolean isRoot = block.kind() == Block.Kind.DOCUMENT;
            vertices.put(key, vertex(key, isRoot ? patternId : root.publicId(), AsciiDocModelTerms.kind(block.kind()), properties,
                    isRoot ? Kind.ROOT : Kind.BLOCK));
        }
        for (int line = 1; line <= lines.size(); line++) {
            LineRoles.Role role = roles.get(line - 1);
            Map<ConceptFacade, Object> properties = new LinkedHashMap<>(role.properties());
            List<Reference> onLine = referencesByLine.getOrDefault(line, List.of());
            if (!onLine.isEmpty()) {
                List<long[]> refs = new ArrayList<>();
                for (Reference reference : onLine) {
                    refs.add(new long[] {reference.index(), nid.apply(referenceKey(manifest, reference))});
                }
                properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, ordered(refs));
            }
            String key = lineKey(manifest, line);
            vertices.put(key, vertex(key, root.publicId(), role.meaning(), properties, Kind.LINE));
            for (Reference reference : onLine) {
                PatternFacade pattern = AsciiDocModelTerms.referencePattern(reference.kind());
                Long resolved = reference.kind() == Reference.Kind.CITATION ? anchors.get(reference.target()) : null;
                Object[] fields = AsciiDocModelTerms.referenceFields(reference, resolved == null ? null : Semantic.make(resolved));
                long[] meanings = fieldMeanings(pattern);
                Map<ConceptFacade, Object> refProperties = new LinkedHashMap<>();
                for (int i = 0; i < fields.length && i < meanings.length; i++) {
                    refProperties.put(EntityProxy.Concept.make(meanings[i]), fields[i]);
                }
                String refKey = referenceKey(manifest, reference);
                vertices.put(refKey, vertex(refKey, root.publicId(), EntityProxy.Concept.make(patternMeaning(pattern)), refProperties,
                        Kind.REFERENCE));
            }
        }
        if (plan != null) {
            plan.write(root, vertices);
        }
        return vertices;
    }

    // ── sentences and inline elements ─────────────────────────────────────────

    /**
     * The sentences and inline elements of one commit's text: the walk numbered them in the order
     * {@link Segmenter} lists them, so its identities are matched by position. A count that
     * disagrees means the two read different text, and the sentences are left out rather than
     * misnamed.
     *
     * @param found        the sentences and inline elements found in the text
     * @param sentenceKeys each sentence's vertex key
     * @param inlineKeys   each inline element's vertex key
     * @param content      each block's sentences, as Members-style position and nid pairs
     * @param notes        each footnote's sentences, by the footnote's index
     * @param nested       each sentence's top-level elements (keyed {@code -1 - sentence}) and each element's nested ones
     */
    private record SegmentPlan(Segmenter.Segmentation found, List<String> sentenceKeys, List<String> inlineKeys,
                               Map<Block, List<long[]>> content, Map<Integer, List<long[]>> notes, Map<Integer, List<long[]>> nested) {

        static SegmentPlan of(String documentKey, Document doc, CommitEvent.Segments segments, java.util.function.Function<String, Long> nid) {
            Segmenter.Segmentation found = Segmenter.of(doc);
            if (found.sentences().size() != segments.manifest().size() || found.inlines().size() != segments.inlineManifest().size()) {
                LOG.warn("{}: {} sentence(s) and {} inline element(s) found, the walk named {} and {}; sentences not written", documentKey,
                        found.sentences().size(), found.inlines().size(), segments.manifest().size(), segments.inlineManifest().size());
                return null;
            }
            List<String> sentenceKeys = segments.manifest().stream().map(VertexMaterializer::segmentKey).toList();
            List<String> inlineKeys = segments.inlineManifest().stream().map(VertexMaterializer::segmentKey).toList();
            Map<Block, List<long[]>> content = new HashMap<>();
            Map<Integer, List<long[]>> notes = new HashMap<>();
            for (int s = 0; s < found.sentences().size(); s++) {
                Segmenter.Sentence sentence = found.sentences().get(s);
                long[] member = {s, nid.apply(sentenceKeys.get(s))};
                if (sentence.note() >= 0) {
                    notes.computeIfAbsent(sentence.note(), k -> new ArrayList<>()).add(member);
                } else {
                    content.computeIfAbsent(sentence.flow().block(), k -> new ArrayList<>()).add(member);
                }
            }
            Map<Integer, List<long[]>> nested = new HashMap<>();
            for (int i = 0; i < found.inlines().size(); i++) {
                Segmenter.Inline inline = found.inlines().get(i);
                int owner = inline.parent() >= 0 ? inline.parent() : -1 - inline.sentence();
                nested.computeIfAbsent(owner, k -> new ArrayList<>()).add(new long[] {i, nid.apply(inlineKeys.get(i))});
            }
            return new SegmentPlan(found, sentenceKeys, inlineKeys, content, notes, nested);
        }

        /** Adds a vertex per sentence and per inline element, after the lines: parents before children. */
        void write(Semantic root, Map<String, Written> vertices) {
            for (int s = 0; s < found.sentences().size(); s++) {
                Map<ConceptFacade, Object> properties = new LinkedHashMap<>();
                properties.put(KometConcept.SEGMENT_TEXT, found.sentences().get(s).text());
                List<long[]> members = nested.get(-1 - s);
                if (members != null) {
                    properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, ordered(members));
                }
                vertices.put(sentenceKeys.get(s), vertex(sentenceKeys.get(s), root.publicId(), KometConcept.SENTENCE, properties, Kind.SENTENCE));
            }
            for (int i = 0; i < found.inlines().size(); i++) {
                Segmenter.Inline inline = found.inlines().get(i);
                Map<ConceptFacade, Object> properties = inlineProperties(inline);
                if (nested.containsKey(i)) {
                    properties.put(KometConcept.DOCUMENT_ELEMENT_MEMBERS, ordered(nested.get(i)));
                }
                if (notes.containsKey(i)) {
                    properties.put(KometConcept.BLOCK_CONTENT, ordered(notes.get(i)));
                }
                vertices.put(inlineKeys.get(i), vertex(inlineKeys.get(i), root.publicId(), inlineMeaning(inline.element()), properties,
                        Kind.INLINE));
            }
        }
    }

    /** The vertex key of a sentence or an inline element. */
    static String segmentKey(SegmentId id) {
        return "vertex:" + id.key();
    }

    /** An inline element's meaning: the inline references reuse the AsciiDoc reference concepts. */
    static ConceptFacade inlineMeaning(InlineMarkup.Element element) {
        return switch (element) {
            case EMPHASIS -> KometConcept.EMPHASIS;
            case STRONG -> KometConcept.STRONG;
            case MONOSPACE -> KometConcept.MONOSPACE;
            case HIGHLIGHT -> KometConcept.HIGHLIGHT;
            case SUPERSCRIPT -> KometConcept.SUPERSCRIPT;
            case SUBSCRIPT -> KometConcept.SUBSCRIPT;
            case QUOTATION -> KometConcept.QUOTATION;
            case PHRASE -> KometConcept.PHRASE;
            case LINE_BREAK -> KometConcept.LINE_BREAK;
            case ANCHOR -> KometConcept.INLINE_ANCHOR;
            case ATTRIBUTE_REFERENCE -> KometConcept.ATTRIBUTE_REFERENCE;
            case CROSS_REFERENCE -> KometConcept.ASCIIDOC_CROSS_REFERENCE;
            case LINK -> KometConcept.ASCIIDOC_LINK;
            case INDEX_TERM -> KometConcept.ASCIIDOC_INDEX_TERM_REFERENCE;
            case FOOTNOTE -> KometConcept.ASCIIDOC_FOOTNOTE;
            case TEXT -> KometConcept.INLINE_ELEMENT;
        };
    }

    /** An inline element's Text and the attributes its kind carries, keyed by concept. */
    static Map<ConceptFacade, Object> inlineProperties(Segmenter.Inline inline) {
        Map<ConceptFacade, Object> properties = new LinkedHashMap<>();
        properties.put(KometConcept.SEGMENT_TEXT, inline.text());
        Map<String, String> attributes = inline.span().attributes();
        putIfPresent(properties, KometConcept.ASCIIDOC_REFERENCE_TARGET, attributes.getOrDefault("linkend", attributes.get("href")));
        putIfPresent(properties, KometConcept.ASCIIDOC_TERM_TEXT, attributes.get("primary"));
        putIfPresent(properties, KometConcept.SECONDARY_TERM, attributes.get("secondary"));
        putIfPresent(properties, KometConcept.TERTIARY_TERM, attributes.get("tertiary"));
        putIfPresent(properties, KometConcept.ANCHOR_ID, attributes.get("id"));
        putIfPresent(properties, KometConcept.ASCIIDOC_ATTRIBUTE_NAME, attributes.get("name"));
        putIfPresent(properties, KometConcept.INLINE_ROLE, attributes.get("role"));
        return properties;
    }

    private static void putIfPresent(Map<ConceptFacade, Object> properties, ConceptFacade key, String value) {
        if (value != null && !value.isEmpty()) {
            properties.put(key, value);
        }
    }

    private static String lineKey(List<LineId> manifest, int line) {
        return "vertex:" + manifest.get(line - 1).key();
    }

    private static String referenceKey(List<LineId> manifest, Reference reference) {
        return "vertex:ref:" + manifest.get(reference.line() - 1).key() + ":" + reference.index();
    }

    /** A block's span: the first and last line it or any block beneath it owns. */
    static int[] spanOf(Block block, Map<Block, int[]> spans) {
        int first = Integer.MAX_VALUE;
        int last = 0;
        for (int line : block.lines()) {
            first = Math.min(first, line);
            last = Math.max(last, line);
        }
        for (Block child : block.children()) {
            int[] s = spanOf(child, spans);
            if (s[1] > 0) {
                first = Math.min(first, s[0]);
                last = Math.max(last, s[1]);
            }
        }
        int[] span = new int[] {first == Integer.MAX_VALUE ? 0 : first, last};
        spans.put(block, span);
        return span;
    }

    /** The deepest block whose span covers a line, the document when none beneath it does. */
    static Block deepestCovering(Block block, int line, Map<Block, int[]> spans) {
        for (Block child : block.children()) {
            int[] s = spans.get(child);
            if (s != null && s[1] > 0 && line > s[0] && line < s[1]) {
                return deepestCovering(child, line, spans);
            }
        }
        return block;
    }

    private static LongIdList ordered(List<long[]> members) {
        if (members == null || members.isEmpty()) {
            return LongIds.list.empty();
        }
        List<long[]> sorted = new ArrayList<>(members);
        sorted.sort((a, b) -> Long.compare(a[0], b[0]));
        long[] nids = new long[sorted.size()];
        for (int i = 0; i < nids.length; i++) {
            nids[i] = sorted.get(i)[1];
        }
        return LongIds.list.of(nids);
    }

    /** A vertex's value: its meaning and properties, with the semantic's own identity as the vertex's. */
    private static Written vertex(String key, PublicId referenced, ConceptFacade meaning, Map<ConceptFacade, Object> properties, Kind kind) {
        Semantic proxy = semantic(key);
        EntityVertex value = value(proxy.publicId().asUuidArray()[0], meaning, properties);
        StringBuilder signature = new StringBuilder().append(meaning.nid());
        Map<Long, String> sorted = new TreeMap<>();
        for (Map.Entry<ConceptFacade, Object> e : properties.entrySet()) {
            sorted.put(e.getKey().nid(), text(e.getValue()));
        }
        sorted.forEach((k, v) -> signature.append('|').append(k).append('=').append(v));
        return new Written(proxy, referenced, value, signature.toString(), kind);
    }

    /**
     * A vertex value: the semantic's own UUID as the vertex's, its meaning, and its properties
     * keyed by concept. The materializer and the editor both write vertices through this.
     *
     * @param id         the semantic's UUID
     * @param meaning    the vertex's meaning
     * @param properties the properties
     * @return the vertex, at index 0 of its one-vertex value
     */
    public static EntityVertex value(java.util.UUID id, ConceptFacade meaning, Map<ConceptFacade, Object> properties) {
        EntityVertex value = EntityVertex.make(id, meaning.nid());
        value.setVertexIndex(0);
        MutableLongObjectMap<Object> byNid = LongObjectMaps.mutable.empty();
        properties.forEach((key, v) -> byNid.put(key.nid(), v));
        value.setProperties(byNid);
        return value;
    }

    private static String text(Object value) {
        return switch (value) {
            case LongIdList ids -> java.util.Arrays.toString(ids.toArray());
            case EntityFacade facade -> "#" + facade.nid();
            case null -> "";
            default -> String.valueOf(value);
        };
    }

    private static Semantic semantic(String key) {
        return Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key)));
    }

    private static Semantic lineProxy(LineId id) {
        return semantic("vertex:" + id.key());
    }

    /**
     * The properties a block's own lines give its vertex, beside its Members and Content: the
     * document's title and topic attributes, from its header; another block's level, title and
     * parameters. An edit of a heading writes them again from the edited text
     * ({@link DocumentEditor#editBlock}).
     *
     * @param doc   the parsed document
     * @param block one of its blocks
     * @return the properties, in the order the vertex lists them
     */
    static Map<ConceptFacade, Object> ownProperties(Document doc, Block block) {
        Map<ConceptFacade, Object> properties = new LinkedHashMap<>();
        if (block.kind() == Block.Kind.DOCUMENT) {
            if (doc.title() != null && !doc.title().isBlank()) {
                properties.put(KometConcept.DOCUMENT_ELEMENT_TITLE, doc.title());
            }
            long[] meanings = fieldMeanings(KometPattern.ASCIIDOC_DOCUMENT_ATTRIBUTES_PATTERN);
            for (int i = 0; i < AsciiDocModelTerms.TOPIC_ATTRIBUTES.size() && i + 1 < meanings.length; i++) {
                String value = doc.attribute(AsciiDocModelTerms.TOPIC_ATTRIBUTES.get(i)).orElse("");
                if (!value.isEmpty()) {
                    properties.put(EntityProxy.Concept.make(meanings[i + 1]), value);
                }
            }
            return properties;
        }
        if (block.kind() == Block.Kind.SECTION || block.kind() == Block.Kind.LIST || block.level() != 0) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_LEVEL, block.level());
        }
        if (!block.title().isEmpty()) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_TITLE, block.title());
        }
        if (!block.parameters().isEmpty()) {
            properties.put(KometConcept.DOCUMENT_ELEMENT_PARAMETERS, block.parameters());
        }
        return properties;
    }

    /**
     * The meanings of every property {@link #ownProperties} may give a block of a kind, set or
     * not: what an edit of the block's heading replaces.
     *
     * @param kind the block's kind
     * @return the properties' meaning nids
     */
    static java.util.Set<Long> ownPropertyMeanings(Block.Kind kind) {
        java.util.Set<Long> meanings = new java.util.HashSet<>();
        meanings.add(KometConcept.DOCUMENT_ELEMENT_TITLE.nid());
        if (kind == Block.Kind.DOCUMENT) {
            long[] fields = fieldMeanings(KometPattern.ASCIIDOC_DOCUMENT_ATTRIBUTES_PATTERN);
            for (int i = 1; i < fields.length; i++) {
                meanings.add(fields[i]);
            }
        } else {
            meanings.add(KometConcept.DOCUMENT_ELEMENT_LEVEL.nid());
            meanings.add(KometConcept.DOCUMENT_ELEMENT_PARAMETERS.nid());
        }
        return meanings;
    }

    // ── the store ─────────────────────────────────────────────────────────────

    private static final Map<Long, long[]> FIELD_MEANINGS = new java.util.concurrent.ConcurrentHashMap<>();

    /** A pattern's field meanings, in field order, from its latest version. */
    private static long[] fieldMeanings(PatternFacade pattern) {
        return FIELD_MEANINGS.computeIfAbsent(pattern.nid(), nid -> {
            PatternEntityVersion version = latestPattern(nid);
            if (version == null) {
                return new long[0];
            }
            long[] meanings = new long[version.fieldDefinitions().size()];
            int i = 0;
            for (FieldDefinitionForEntity definition : version.fieldDefinitions()) {
                meanings[i++] = definition.meaningNid();
            }
            return meanings;
        });
    }

    private static long patternMeaning(PatternFacade pattern) {
        PatternEntityVersion version = latestPattern(pattern.nid());
        return version == null ? KometConcept.DOCUMENT_ELEMENT.nid() : version.semanticMeaningNid();
    }

    private static PatternEntityVersion latestPattern(long patternNid) {
        Entity<? extends EntityVersion> entity = EntityHandle.get(patternNid).entity().orElse(null);
        if (!(entity instanceof PatternEntity<?> pattern)) {
            return null;
        }
        PatternEntityVersion latest = null;
        for (EntityVersion v : pattern.versions()) {
            if (v instanceof PatternEntityVersion pv && !pv.canceled() && (latest == null || pv.time() >= latest.time())) {
                latest = pv;
            }
        }
        return latest;
    }

    /**
     * Stops a run with {@link SentencesDiffer} when the store does not hold the sentences this
     * build derives for the last commit it records (IKE-Network/ike-issues#1382): a sentence or
     * inline element that the store lacks, has retired, or holds with other text, or a block or
     * footnote whose stored Content lists other sentences. Only committed versions count: an edit
     * pending in Komet is not yet the store's record.
     *
     * @param anchor    the document's anchor
     * @param name      the document's name, for the report
     * @param patternId the document's pattern
     * @param derived   the vertices derived for the last recorded commit, by key
     */
    private static void requireSentencesAsDerived(PublicId anchor, String name, PublicId patternId, Map<String, Written> derived) {
        int compared = 0;
        int differing = 0;
        for (Written vertex : derived.values()) {
            Object text = vertex.value().properties().get(KometConcept.SEGMENT_TEXT.nid());
            Object content = vertex.value().properties().get(KometConcept.BLOCK_CONTENT.nid());
            if (text == null && content == null) {
                continue;
            }
            compared++;
            EntityVertex stored = committed(EntityService.get().nidForSemantic(patternId, vertex.proxy().publicId()));
            if (stored == null
                    || (text != null && !text.equals(stored.properties().get(KometConcept.SEGMENT_TEXT.nid())))
                    || (content != null && !sameIds(content, stored.properties().get(KometConcept.BLOCK_CONTENT.nid())))) {
                differing++;
            }
        }
        if (differing > 0) {
            throw new SentencesDiffer(anchor, name, differing + " of " + compared + " sentence, inline element and content vertices differ");
        }
    }

    /** A semantic's latest committed version, when it is active and holds a vertex; null otherwise. */
    private static EntityVertex committed(long nid) {
        Entity<? extends EntityVersion> entity = EntityHandle.get(nid).entity().orElse(null);
        if (entity == null) {
            return null;
        }
        SemanticEntityVersion latest = null;
        for (EntityVersion version : entity.versions()) {
            if (version instanceof SemanticEntityVersion v && !v.canceled() && v.time() != Long.MAX_VALUE
                    && (latest == null || v.time() >= latest.time())) {
                latest = v;
            }
        }
        if (latest == null || latest.state() != State.ACTIVE || !(latest.fieldValues().get(0) instanceof EntityVertex vertex)) {
            return null;
        }
        return vertex;
    }

    private static boolean sameIds(Object derived, Object stored) {
        return derived instanceof LongIdList want && stored instanceof LongIdList have && java.util.Arrays.equals(want.toArray(), have.toArray());
    }

    /** The commits the document's git source already records, by SHA, each with the times of the versions that name it. */
    private static Map<String, Set<Long>> recordedCommits(Semantic root) {
        Map<String, Set<Long>> shas = new HashMap<>();
        if (GitStampVocabulary.entityAbsent(root)) {
            return shas;
        }
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(root.nid(), KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion v : source.versions()) {
                if (v.time() != Long.MAX_VALUE && v.fieldValues().size() > 1) {
                    shas.computeIfAbsent(String.valueOf(v.fieldValues().get(1)), sha -> new HashSet<>()).add(v.time());
                }
            }
        }
        return shas;
    }

    private static void requirePresent(List<? extends EntityFacade> terms) {
        List<String> absent = new ArrayList<>();
        for (EntityFacade term : terms) {
            if (GitStampVocabulary.entityAbsent(term)) {
                absent.add(term.description());
            }
        }
        if (!absent.isEmpty()) {
            throw new IllegalStateException("The open store lacks the document vertex terminology the vertex model needs: "
                    + String.join(", ", absent) + ". Load a knowledge base built from the current IKE starter set.");
        }
    }
}
