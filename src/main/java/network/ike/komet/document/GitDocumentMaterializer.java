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
import design.knowledge.stamp.adoc.dialect.Reference;
import design.knowledge.stamp.adoc.git.GitRepo;
import design.knowledge.stamp.adoc.identity.GitIdentityAdapter;
import design.knowledge.stamp.adoc.identity.Identity;
import design.knowledge.stamp.adoc.identity.Uuid5;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import design.knowledge.stamp.adoc.model.AnnotationTarget;
import design.knowledge.stamp.adoc.model.CommitEvent;
import design.knowledge.stamp.adoc.model.LineId;
import design.knowledge.stamp.adoc.model.StampHistory;
import dev.ikm.komet.terms.KometPattern;
import dev.ikm.tinkar.common.id.LongIdList;
import dev.ikm.tinkar.common.id.LongIds;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.entity.Entity;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.transaction.StampedWriter;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.EntityFacade;
import dev.ikm.tinkar.terms.EntityProxy;
import dev.ikm.tinkar.terms.EntityProxy.Concept;
import dev.ikm.tinkar.terms.EntityProxy.Semantic;
import dev.ikm.tinkar.terms.PatternFacade;
import dev.ikm.tinkar.terms.State;
import network.ike.komet.document.surface.DocumentVocabulary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Git to graph ({@code IKE-Network/ike-issues#468}): writes one file's history into the open
 * datastore as the journal-shaped document of the IKE starter set's git-provenance terms — one
 * anchor concept, one prose element per line, one manifest version per commit that changed the
 * file, a git-source version beside it carrying the commit SHA, and an Annotation pattern semantic
 * per {@code Annotation:} trailer (IKE-Network/ike-issues#1300): its kind, the STAMP of the version
 * the annotator saw, the annotated lines and the commit body as its text — every write STAMPed with the commit's own coordinates through the
 * identity adapter. Replaying the manifest versions in STAMP time is the file's history.
 *
 * <p>Over the lines it writes the AsciiDoc document model ({@link AsciiDocModelTerms}): each
 * commit's text is parsed with the {@link IkeDialectParser}, and the document's attributes, its
 * blocks (kind, level, title, parameters, ordered members) and the inline references on its
 * lines become semantics under the same STAMP. A block's identity is the line that identifies
 * it — a section's heading, any other block's first line — so a block survives the commits that
 * leave that line in place; a version is written only when a block's fields changed, a block or
 * reference that disappears gets an inactive version under the commit that removed it, and a
 * reference is a semantic on the line it occurs in, regenerated whenever the line changes.
 *
 * <p>Identities are deterministic (document, line, manifest, source, block, reference and
 * annotation ids are all UUID5s of frozen keys, or the trailer's own id when it carries one) and every STAMP is a complete tuple, so the
 * store itself converges: a tuple is one stamp entity and identical versions under it merge to
 * one. On top of that a run skips the commits the store already records — the git-source
 * versions name every materialized commit, and each annotation semantic exists or not — so a
 * later run is incremental. Whether the store is ephemeral or persisted is the datastore's
 * choice, not this class's.
 *
 * <p>An aggregator — a compendium or guide assembled from {@code include::} directives — is
 * materialized as an assembly ({@link #materializeAssembly(Path, Path)}): the file, then every
 * file it includes as its own document, each written by the same single-file path
 * (IKE-Network/ike-issues#1307), a file a working tree beside this one holds under that tree
 * (IKE-Network/ike-issues#1345).
 */
public final class GitDocumentMaterializer {

    private static final Logger LOG = LoggerFactory.getLogger(GitDocumentMaterializer.class);
    private static final Pattern TOPIC_ID = Pattern.compile("^:topic-id:\\s*(\\S+)\\s*$");

    private GitDocumentMaterializer() { }

    /**
     * What one run wrote.
     *
     * @param anchor       the document's anchor concept id
     * @param name         the anchor's fully qualified name (topic id when the file declares one, else the path)
     * @param commits      events written by this run (events already in the store are skipped)
     * @param lines        line elements introduced across the history
     * @param annotations  annotation semantics written
     * @param blocks       block versions written (new blocks and changed ones)
     * @param references   reference versions written
     * @param headSha      the HEAD the history was read from
     * @param note         what a person is told beyond the counts: why the document was rebuilt from git, or why
     *                     it could not be (IKE-Network/ike-issues#1382); empty otherwise
     */
    public record Result(PublicId anchor, String name, int commits, int lines, int annotations, int blocks, int references, String headSha,
                         String note) {

        /**
         * A run with nothing to tell beyond its counts.
         *
         * @param anchor      the document's anchor concept id
         * @param name        the anchor's fully qualified name
         * @param commits     events written by this run
         * @param lines       line elements introduced across the history
         * @param annotations annotation semantics written
         * @param blocks      block versions written
         * @param references  reference versions written
         * @param headSha     the HEAD the history was read from
         */
        public Result(PublicId anchor, String name, int commits, int lines, int annotations, int blocks, int references, String headSha) {
            this(anchor, name, commits, lines, annotations, blocks, references, headSha, "");
        }

        /**
         * The same run with a note.
         *
         * @param text what a person is told
         * @return the result carrying it
         */
        public Result noted(String text) {
            return new Result(anchor, name, commits, lines, annotations, blocks, references, headSha, text);
        }
    }

    /**
     * Materialize a file's whole first-parent history into the open store.
     *
     * @param repoRoot working-tree root
     * @param file     path within it, absolute or root-relative
     * @return what was written
     * @throws IOException if the repository or the file cannot be read
     */
    public static Result materialize(Path repoRoot, Path file) throws IOException {
        return materialize(repoRoot, file, true);
    }

    /**
     * {@link #materialize(Path, Path)} with the incremental gate optional. Without it every
     * event is written again; the store still converges, because a stamp whose time is given is
     * one entity per tuple and identical versions under it merge to one. The gate only saves the
     * work.
     *
     * @param repoRoot working-tree root
     * @param file     path within it
     * @param onlyNew  skip commits the store already records
     * @return what was written
     * @throws IOException if the repository or the file cannot be read
     */
    public static Result materialize(Path repoRoot, Path file, boolean onlyNew) throws IOException {
        if (VertexMaterializer.available()) {
            return VertexMaterializer.materialize(repoRoot, file, onlyNew);     // IKE-Network/ike-issues#1313
        }
        if (VertexMaterializer.enabled()) {
            LOG.warn("Materializing {} as prose elements:{}", file, VertexMaterializer.fallbackNote());
        }
        DocumentVocabulary.requirePresent();
        GitIdentityAdapter adapter = GitIdentityAdapter.fromMailmap(repoRoot);
        String component = repoRoot.toAbsolutePath().normalize().getFileName().toString();
        try (GitRepo repo = GitRepo.open(repoRoot)) {
            String branch = repo.branch();
            StampHistory history = repo.stampHistoryOf(file);
            CommitTimes times = CommitTimes.of(history.events());
            Path relative = history.file();
            String path = relative.toString().replace('\\', '/');
            Identity documentId = adapter.document(component, path);
            String name = topicId(repo, relative).orElse(path);
            ConceptFacade anchor = Concept.make(name, documentId.uuid());
            Semantic manifest = Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "manifest:" + documentId.key())));
            Semantic source = Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "source:" + documentId.key())));
            Semantic attributes = Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "attributes:" + documentId.key())));
            Map<LineId, String> lastText = new HashMap<>();
            Structure structure = new Structure();
            int lines = 0;
            int annotations = 0;
            int blocks = 0;
            int references = 0;
            boolean anchorWritten = !DocumentVocabulary.entityAbsent(anchor);
            // Recorded at the time its place in the history gives it: a commit an earlier build wrote at the time of
            // another commit of the same second is written again, at its own time (CommitTimes).
            Set<String> recorded = anchorWritten && onlyNew ? recordedCommits(anchor, times) : Set.of();
            int skipped = 0;
            int narrations = 0;
            for (CommitEvent event : history.events()) {
                boolean contentRecorded = !event.touchesFile() || recorded.contains(event.commit().sha());
                List<Semantic> pendingAnnotations = new ArrayList<>();
                List<Semantic> retractions = new ArrayList<>();
                for (CommitEvent.AnnotationEvent a : event.annotations()) {
                    if (a.kind() == AnnotationKind.RETRACTION) {
                        // a retraction writes no semantic of its own: it retires what it withdraws (#1300)
                        pendingAnnotations.add(null);
                        retractions.addAll(retractable(a, ref -> annotationProxy("annotation:" + documentId.key(), ref)));
                        continue;
                    }
                    Semantic proxy = annotationProxy("annotation:" + documentId.key(), new CommitEvent.AnnotationRef(event.commit().sha(), a.index(), a.annotation().id()));
                    pendingAnnotations.add(!onlyNew || DocumentVocabulary.entityAbsent(proxy) ? proxy : null);
                }
                for (CommitEvent.Line line : event.introduced()) {
                    lastText.put(line.id(), line.text());
                }
                for (CommitEvent.Line line : event.retexted()) {
                    lastText.put(line.id(), line.text());
                }
                Snapshot now = event.touchesFile() ? snapshot(adapter, documentId, event.manifest(), lastText) : null;
                if (contentRecorded && pendingAnnotations.stream().allMatch(java.util.Objects::isNull) && retractions.isEmpty()) {
                    structure.adopt(now);
                    skipped++;
                    continue;                                    // already in the store
                }
                GitStampTerms.GitStamp stamp = times.at(
                        GitStampTerms.GitStamp.of(adapter.coordinatesOf(event, DocumentModules.component(component, path), branch)),
                        event.commit().sha());
                GitStampVocabulary.seedIfAbsent(stamp, adapter.author(event.commit().author()));
                List<Retirement> retirements = new ArrayList<>();
                List<Narration> narrated = new ArrayList<>();
                try (StampedWriter writer = stamp.openWriter("git-materialize " + event.commit().sha().substring(0, 7))) {
                    if (!anchorWritten) {
                        writer.concept(anchor.publicId());
                        writer.fullyQualifiedName(anchor.publicId(), name);
                        anchorWritten = true;
                    }
                    for (CommitEvent.Line line : contentRecorded ? List.<CommitEvent.Line>of() : event.introduced()) {
                        writer.semantic(lineProxy(adapter, line.id()), KometPattern.PROSE_ELEMENT_PATTERN.publicId(), anchor.publicId(), line.text());
                        lines++;
                    }
                    for (CommitEvent.Line line : contentRecorded ? List.<CommitEvent.Line>of() : event.retexted()) {
                        writer.semantic(lineProxy(adapter, line.id()), KometPattern.PROSE_ELEMENT_PATTERN.publicId(), anchor.publicId(), line.text());
                    }
                    if (now != null && !contentRecorded) {
                        long[] nids = new long[event.manifest().size()];
                        for (int i = 0; i < nids.length; i++) {
                            nids[i] = lineNid(adapter, event.manifest().get(i));
                        }
                        writer.semantic(manifest, KometPattern.JOURNAL_MANIFEST_PATTERN.publicId(), anchor.publicId(), LongIds.list.of(nids));
                        writer.semantic(source, KometPattern.GIT_SOURCE_PATTERN.publicId(), anchor.publicId(), event.pathAtCommit(), event.commit().sha());
                        if (!Arrays.equals(now.attributes, structure.attributes)) {
                            writer.semantic(attributes, KometPattern.ASCIIDOC_DOCUMENT_ATTRIBUTES_PATTERN.publicId(), anchor.publicId(), (Object[]) now.attributes);
                        }
                        for (Map.Entry<String, Written> e : now.blocks.entrySet()) {
                            Written last = structure.blocks.get(e.getKey());
                            if (last == null || !last.signature.equals(e.getValue().signature)) {
                                writer.semantic(e.getValue().proxy, KometPattern.DOCUMENT_BLOCK_PATTERN.publicId(), anchor.publicId(), e.getValue().fields);
                                blocks++;
                            }
                        }
                        for (Map.Entry<String, Written> e : now.references.entrySet()) {
                            Written last = structure.references.get(e.getKey());
                            if (last == null || !last.signature.equals(e.getValue().signature)) {
                                writer.semantic(e.getValue().proxy, e.getValue().pattern.publicId(), e.getValue().referenced, e.getValue().fields);
                                references++;
                            }
                        }
                        structure.retired(now, retirements);
                    }
                    for (int i = 0; i < event.annotations().size(); i++) {
                        Semantic proxy = pendingAnnotations.get(i);
                        if (proxy == null) {
                            continue;                            // already in the store
                        }
                        CommitEvent.AnnotationEvent a = event.annotations().get(i);
                        if (a.annotation().target() instanceof AnnotationTarget.ChangeSet) {
                            narrated.add(new Narration(proxy, a));
                            continue;                            // a comment on a commit's STAMP: written below, by its annotator
                        }
                        Optional<ConceptFacade> meaning = StampedDocumentTerms.meaning(a);
                        if (meaning.isEmpty() || a.lines().isEmpty()) {
                            continue;                            // a meaning the store lacks, or words within lines: this model stores lines only
                        }
                        long[] nids = new long[a.lines().size()];
                        for (int j = 0; j < nids.length; j++) {
                            nids[j] = lineNid(adapter, a.lines().get(j));
                        }
                        writer.semantic(proxy, KometPattern.ANNOTATION_PATTERN.publicId(), anchor.publicId(),
                                meaning.get(), EntityProxy.make(reviewedStampNid(source, a.reviewedSha())),
                                LongIds.list.of(nids), a.text(), "");
                        annotations++;
                    }
                    writer.commit();
                }
                for (Narration n : narrated) {
                    if (narrate(stamp, source, n)) {
                        narrations++;
                    }
                }
                annotations += retract(stamp, event.commit().sha(), retractions);
                if (!contentRecorded && (!event.retired().isEmpty() || !retirements.isEmpty())) {
                    // A retired line, block or reference gets an inactive version under the retiring
                    // commit's STAMP, so the graph records the withdrawal where git recorded it.
                    try (StampedWriter writer = StampedWriter.open("git-retire " + event.commit().sha().substring(0, 7), State.INACTIVE,
                            stamp.time(), stamp.author(), stamp.module(), stamp.path())) {
                        for (LineId id : event.retired()) {
                            writer.semantic(lineProxy(adapter, id), KometPattern.PROSE_ELEMENT_PATTERN.publicId(), anchor.publicId(), lastText.getOrDefault(id, ""));
                        }
                        for (Retirement r : retirements) {
                            writer.semantic(r.written.proxy, r.written.pattern.publicId(), r.written.referenced == null ? anchor.publicId() : r.written.referenced, r.written.fields);
                        }
                        writer.commit();
                    }
                }
                structure.adopt(now);
            }
            ResponsiblePersons.recordIfAbsent(history.events().stream().map(event -> adapter.author(event.commit().author())).toList());
            LOG.info("Materialized {} as '{}': {} commit(s) written, {} already recorded, {} line(s), {} block version(s), {} reference version(s), {} annotation(s), {} narration(s)",
                    path, name, history.events().size() - skipped, skipped, lines, blocks, references, annotations, narrations);
            return new Result(anchor.publicId(), name, history.events().size() - skipped, lines, annotations, blocks, references, repo.headRevision());
        }
    }

    // ── assemblies ────────────────────────────────────────────────────────────

    /**
     * An include an assembly names that could not be materialized, reported instead of failing
     * the batch.
     *
     * @param including the file holding the directive, relative to the repository root
     * @param line      the directive's 1-based line
     * @param target    the target as written
     * @param reason    why: an attribute the text does not set, a path outside the repository,
     *                  a file not committed, or not AsciiDoc
     */
    public record Unresolved(Path including, int line, String target, String reason) {

        @Override
        public String toString() {
            return including + ":" + line + " " + target + " — " + reason;
        }
    }

    /**
     * What materializing an assembly wrote: the assembly file's own result first, then one per
     * included file in include order, each file once however many directives name it.
     *
     * @param documents  the assembly's result, then the included files' in include order
     * @param unresolved the includes that could not be followed, in document order
     * @param notWritten the files a stopped run did not reach, absolute, in include order; empty
     *                   when the run wrote every file
     */
    public record AssemblyResult(List<Result> documents, List<Unresolved> unresolved, List<Path> notWritten) {

        /**
         * What a run that wrote every file wrote.
         *
         * @param documents  the assembly's result, then the included files' in include order
         * @param unresolved the includes that could not be followed, in document order
         */
        public AssemblyResult(List<Result> documents, List<Unresolved> unresolved) {
            this(documents, unresolved, List.of());
        }

        /** @return whether the run was stopped before it wrote every file */
        public boolean stopped() {
            return !notWritten.isEmpty();
        }

        /** @return the assembly file's own result */
        public Result assembly() {
            return documents.getFirst();
        }

        /** @return commits written across the batch */
        public int commits() {
            return documents.stream().mapToInt(Result::commits).sum();
        }

        /** @return line elements introduced across the batch */
        public int lines() {
            return documents.stream().mapToInt(Result::lines).sum();
        }

        /** @return block versions written across the batch */
        public int blocks() {
            return documents.stream().mapToInt(Result::blocks).sum();
        }

        /** @return the one-line summary the card reports */
        public String summary() {
            return documents.size() + " document(s), " + commits() + " commit(s) written, " + lines() + " line(s), " + blocks() + " block version(s)"
                    + (unresolved.isEmpty() ? "" : "; " + unresolved.size() + " include(s) not resolved")
                    + (notWritten.isEmpty() ? "" : "; stopped with " + notWritten.size() + " file(s) not materialized");
        }
    }

    /**
     * The include directives a committed file holds, so a card can offer the assembly before
     * anything is written.
     *
     * @param headLines the file's committed lines
     * @return how many {@code include::} directives the text holds
     */
    public static int includeCount(List<String> headLines) {
        return IncludeResolver.includes(headLines).size();
    }

    /**
     * Materialize an assembly: the file itself, then every file its {@code include::}
     * directives name, each as its own document, in include order
     * (IKE-Network/ike-issues#1307). An include resolves through the text's attribute entries,
     * the AsciiDoc roots of the committed tree or the including file's directory
     * ({@link IncludeResolver}); one that is not committed in this repository is looked for
     * under the AsciiDoc roots of the working trees beside it ({@link WorkingTrees}, topic
     * {@code dev-adoc-packages}, IKE-Network/ike-issues#1345), and materializes under the tree
     * that holds it. It must be AsciiDoc, and one that resolves nowhere is reported by name while
     * the rest proceed. An included file that is itself an aggregator is followed in turn, each
     * file once, so a cycle ends where it began. Every document is written the way
     * {@link #materialize(Path, Path)} writes one, so the batch is as incremental and idempotent
     * as the single file.
     *
     * @param repoRoot working-tree root
     * @param file     the assembly file within it, absolute or root-relative
     * @return what was written, and what could not be followed
     * @throws IOException if the repository or the assembly file cannot be read
     */
    public static AssemblyResult materializeAssembly(Path repoRoot, Path file) throws IOException {
        return materializeAssembly(repoRoot, file, AssemblyRun.unattended());
    }

    /**
     * Materialize an assembly as {@link #materializeAssembly(Path, Path)} does, in a run a person
     * can watch, pause, resume and stop. Every include is found first, so the run knows how many
     * files it has before it writes one; then the files are written in include order, and the run
     * is checked between them. A stopped run keeps every file it wrote and names the rest in
     * {@link AssemblyResult#notWritten()}; a later run writes only what the store still lacks.
     *
     * @param repoRoot working-tree root
     * @param file     the assembly file within it, absolute or root-relative
     * @param run      the run to report to and to check between files
     * @return what was written, what could not be followed, and what a stop left out
     * @throws IOException if the repository or the assembly file cannot be read
     */
    public static AssemblyResult materializeAssembly(Path repoRoot, Path file, AssemblyRun run) throws IOException {
        Path root = repoRoot.toAbsolutePath().normalize();
        Path relative = (file.isAbsolute() ? root.relativize(file.toAbsolutePath().normalize()) : file).normalize();
        List<Path> planned = new ArrayList<>();
        List<Unresolved> unresolved = new ArrayList<>();
        try (Trees trees = new Trees(root)) {
            List<String> lines = trees.repo(root).headLines(relative);
            Path host = root.resolve(relative);
            trees.visited.add(host);
            planned.add(host);
            follow(trees, root, relative, lines, planned, unresolved);
            run.listener().planned(List.copyOf(planned), List.copyOf(unresolved));
            List<Result> documents = new ArrayList<>();
            int total = planned.size();
            for (int i = 0; i < total; i++) {
                if (!run.proceed()) {
                    break;
                }
                Path next = planned.get(i);
                run.listener().writing(i + 1, total, next);
                Result result = materialize(trees.treeOf(next), next);
                documents.add(result);
                run.listener().written(i + 1, total, result);
            }
            AssemblyResult result = new AssemblyResult(documents, unresolved, List.copyOf(planned.subList(documents.size(), total)));
            LOG.info("Materialized assembly {}: {}", relative, result.summary());
            return result;
        }
    }

    /**
     * The trees of one batch: the assembly's own, and the neighbours the origin manifest lists
     * when an include is not committed in it. Each tree's repository is opened once, its
     * committed paths listed once, and a file's committed lines read once.
     */
    private static final class Trees implements AutoCloseable {

        final Path root;
        /** Every file the batch takes, absolute, so a file named twice or a cycle is followed once. */
        final Set<Path> visited = new LinkedHashSet<>();
        /** The working tree each file the batch takes was found under. */
        private final Map<Path, Path> treeOf = new HashMap<>();
        private final Map<Path, GitRepo> repos = new LinkedHashMap<>();
        private final Map<Path, List<String>> paths = new HashMap<>();
        private final Map<Path, Map<Path, List<String>>> lines = new HashMap<>();
        /** By tree, the committed AsciiDoc files whose header names an identity, read only when an include names one. */
        private final Map<Path, Map<java.util.UUID, List<Path>>> declared = new HashMap<>();
        private List<Path> neighbours;

        Trees(Path root) {
            this.root = root;
        }

        GitRepo repo(Path tree) throws IOException {
            GitRepo repo = repos.get(tree);
            if (repo == null) {
                repo = GitRepo.open(tree);
                repos.put(tree, repo);
            }
            return repo;
        }

        /**
         * Takes a file into the batch under the tree it was found in.
         *
         * @return {@code false} when the batch already takes it: a cycle, or a file named twice
         */
        boolean take(Path tree, Path absolute) {
            if (!visited.add(absolute)) {
                return false;
            }
            treeOf.put(absolute, tree);
            return true;
        }

        /** The tree a file of the batch is written under: its own, or the assembly's. */
        Path treeOf(Path absolute) {
            return treeOf.getOrDefault(absolute, root);
        }

        /** The working trees beside the assembly's, found once and only when an include misses. */
        List<Path> neighbours() {
            if (neighbours == null) {
                neighbours = WorkingTrees.beside(root).trees();
            }
            return neighbours;
        }

        /** A tree's committed paths, listed once. */
        List<String> committedPaths(Path tree) {
            return paths.computeIfAbsent(tree, t -> {
                try {
                    return GitOperations.committedPaths(t);
                } catch (IOException e) {
                    LOG.warn("Listing the committed files of {} failed: {}", t, e.getMessage());
                    return List.of();
                }
            });
        }

        /**
         * The committed AsciiDoc files of a tree whose header names an identity with
         * {@code :document-id:}, as the materializer reads it; the tree's files are read for it
         * once, the first time an include names an identity.
         */
        List<Path> declaring(Path tree, java.util.UUID identity) {
            Map<java.util.UUID, List<Path>> index = declared.computeIfAbsent(tree, t -> {
                Map<java.util.UUID, List<Path>> found = new HashMap<>();
                for (String path : committedPaths(t)) {
                    if (!path.endsWith(".adoc") && !path.endsWith(".asciidoc")) {
                        continue;
                    }
                    try {
                        DocumentIdentity.declared(repo(t).headLines(Path.of(path)))
                                .ifPresent(id -> found.computeIfAbsent(id, k -> new ArrayList<>()).add(Path.of(path)));
                    } catch (IOException unreadable) {
                        LOG.debug("Reading the header of {} in {} failed: {}", path, t, unreadable.getMessage());
                    }
                }
                return found;
            });
            return index.getOrDefault(identity, List.of());
        }

        /** A file's committed lines in a tree, or empty when HEAD there does not hold it. */
        Optional<List<String>> committedLines(Path tree, Path relative) {
            Map<Path, List<String>> cache = lines.computeIfAbsent(tree, t -> new HashMap<>());
            List<String> cached = cache.get(relative);
            if (cached != null) {
                return Optional.of(cached);
            }
            try {
                List<String> read = repo(tree).headLines(relative);
                cache.put(relative, read);
                return Optional.of(read);
            } catch (IOException e) {
                return Optional.empty();
            }
        }

        @Override
        public void close() {
            repos.values().forEach(GitRepo::close);
        }
    }

    /**
     * Finds the files an including file names, in include order and depth first, each once, and
     * adds them to the plan; nothing is written here. Writing waits for the whole plan, so a run
     * knows its total before the first file.
     */
    private static void follow(Trees trees, Path root, Path including, List<String> lines, List<Path> planned,
                               List<Unresolved> unresolved) {
        Map<String, String> attributes = IncludeResolver.attributeEntries(lines);
        java.util.function.Predicate<Path> exists = candidate -> trees.committedLines(root, candidate).isPresent();
        java.util.function.Function<String, List<Path>> underRoots = rest -> IncludeResolver.endingWith(trees.committedPaths(root), rest);
        for (IncludeResolver.Resolution resolution : IncludeResolver.resolve(root, including, lines, exists, underRoots)) {
            if (IncludeResolver.byIdentity(resolution.target())) {
                followIdentity(trees, root, including, resolution, planned, unresolved);
                continue;
            }
            Path tree = root;
            Path target = resolution.resolved().orElse(null);
            String reason = resolution.reason();
            if (target == null && !reason.startsWith("ambiguous")) {
                // not committed in this tree: the neighbours, in the manifest's order, the first that holds it
                for (Path other : trees.neighbours()) {
                    List<Path> found = IncludeResolver.underRoots(resolution.target(), attributes,
                            rest -> IncludeResolver.endingWith(trees.committedPaths(other), rest));
                    if (found.size() > 1) {
                        reason = "ambiguous under the AsciiDoc roots of " + other.getFileName() + ": "
                                + String.join(", ", found.stream().map(Path::toString).toList());
                        break;
                    }
                    if (found.size() == 1) {
                        tree = other;
                        target = found.getFirst();
                        break;
                    }
                }
                if (target == null && !reason.startsWith("ambiguous") && !trees.neighbours().isEmpty()) {
                    reason += "; nor under the AsciiDoc roots of " + trees.neighbours().size() + " working tree(s) beside it";
                }
            }
            if (target == null) {
                unresolved.add(new Unresolved(including, resolution.line(), resolution.target(), reason));
                continue;
            }
            plan(trees, tree, target, including, resolution, planned, unresolved);
        }
    }

    /**
     * Follows an include that names a document by its identity (decision 9 of
     * {@code plan-2026-11-28-documents-kept-only-here}): the committed file whose header names it,
     * in this tree or, when none here does, the first tree beside it that holds one. A document
     * saved only in the knowledge base has no file to write, and the card finds it in the store,
     * so an identity no file names is passed over; two files that name one are reported.
     */
    private static void followIdentity(Trees trees, Path root, Path including, IncludeResolver.Resolution resolution,
                                       List<Path> planned, List<Unresolved> unresolved) {
        Optional<java.util.UUID> identity = resolution.identity();
        if (identity.isEmpty()) {
            unresolved.add(new Unresolved(including, resolution.line(), resolution.target(), resolution.reason()));
            return;
        }
        List<Path> candidates = new ArrayList<>(List.of(root));
        candidates.addAll(trees.neighbours());
        for (Path tree : candidates) {
            List<Path> found = trees.declaring(tree, identity.get());
            if (found.size() > 1) {
                unresolved.add(new Unresolved(including, resolution.line(), resolution.target(), "more than one file of "
                        + tree.getFileName() + " names document ID " + identity.get() + ": "
                        + String.join(", ", found.stream().map(Path::toString).toList())));
                return;
            }
            if (found.size() == 1) {
                plan(trees, tree, found.getFirst(), including, resolution, planned, unresolved);
                return;
            }
        }
    }

    /** Takes a file an include resolved to into the plan, and follows its own includes. */
    private static void plan(Trees trees, Path tree, Path target, Path including, IncludeResolver.Resolution resolution,
                             List<Path> planned, List<Unresolved> unresolved) {
        Path absolute = tree.resolve(target).normalize();
        if (!trees.take(tree, absolute)) {
            return;                                              // already in this batch: a cycle, or named twice
        }
        String name = target.getFileName().toString();
        if (!name.endsWith(".adoc") && !name.endsWith(".asciidoc")) {
            unresolved.add(new Unresolved(including, resolution.line(), resolution.target(), "not an AsciiDoc file"));
            return;
        }
        List<String> targetLines = trees.committedLines(tree, target).orElseThrow();
        planned.add(absolute);
        if (!IncludeResolver.includes(targetLines).isEmpty()) {
            follow(trees, tree, target, targetLines, planned, unresolved);
        }
    }

    /**
     * The nid of the STAMP the git source was versioned under at {@code sha}: the version the
     * annotator saw. The walker names the last commit that changed the file at or before the
     * annotation's anchoring revision, and every such commit wrote a git-source version earlier
     * in the history; when none matches — an anchor the walk could not place — the latest
     * source version stands in.
     */
    /**
     * The semantic an annotation became, named as git names the annotation: its own id when the
     * trailer carried one, else a UUID5 of the commit SHA and the trailer's position under the
     * document's key; the identity both materializers mint when they write it.
     *
     * @param prefix the materializer's key prefix with the document's key, {@code annotation:<key>} or {@code vertex-annotation:<key>}
     * @param ref    the annotation as git names it
     * @return the semantic's proxy
     */
    static Semantic annotationProxy(String prefix, CommitEvent.AnnotationRef ref) {
        return Semantic.make(PublicIds.of(ref.id() != null ? ref.id()
                : Uuid5.of(GitIdentityAdapter.NAMESPACE, prefix + ":" + ref.commitSha() + ":" + ref.index())));
    }

    /**
     * The annotation semantics a retraction withdraws that the store holds and still has in force:
     * what writing the retraction retires. One already retired, or one the store never wrote, is
     * left alone, so a second run converges.
     *
     * @param retraction the retraction event
     * @param proxy      names the semantic of one annotation reference
     * @return the semantics to retire
     */
    static List<Semantic> retractable(CommitEvent.AnnotationEvent retraction, java.util.function.Function<CommitEvent.AnnotationRef, Semantic> proxy) {
        List<Semantic> targets = new ArrayList<>();
        for (CommitEvent.AnnotationRef ref : retraction.retracts()) {
            Semantic semantic = proxy.apply(ref);
            if (!PrimitiveData.get().hasPublicId(semantic.publicId())) {
                continue;
            }
            if (EntityHandle.get(semantic.nid()).orNull() instanceof SemanticEntity<?> entity) {
                @SuppressWarnings("unchecked")
                SemanticEntityVersion latest = latest((SemanticEntity<SemanticEntityVersion>) entity);
                if (latest != null && latest.active()) {
                    targets.add(semantic);
                }
            }
        }
        return targets;
    }

    /**
     * Writes the retraction into the graph: each retracted annotation semantic gets an inactive
     * version, its fields as made, under the retraction commit's STAMP, so the withdrawal is
     * recorded where git recorded it, by whom and when, as a retired line is recorded under the
     * commit that removed it (dev-annotation-trailer).
     *
     * @param stamp   the retraction commit's STAMP
     * @param sha     the retraction commit's SHA, for the writer's name
     * @param targets the annotation semantics to retire; nothing is written for none
     * @return how many were retired
     */
    static int retract(GitStampTerms.GitStamp stamp, String sha, List<Semantic> targets) {
        if (targets.isEmpty()) {
            return 0;
        }
        try (StampedWriter writer = StampedWriter.open("git-retract " + sha.substring(0, 7), State.INACTIVE,
                stamp.time(), stamp.author(), stamp.module(), stamp.path())) {
            for (Semantic target : targets) {
                @SuppressWarnings("unchecked")
                SemanticEntity<SemanticEntityVersion> entity = (SemanticEntity<SemanticEntityVersion>) EntityHandle.get(target.nid()).expectSemantic();
                SemanticEntityVersion made = latest(entity);
                writer.semantic(target.publicId(), EntityHandle.get(entity.patternNid()).expectEntity().publicId(),
                        PrimitiveData.publicId(entity.referencedComponentNid()), made.fieldValues().toArray());
            }
            writer.commit();
        }
        return targets.size();
    }

    /** A comment on a commit's STAMP read from git, and the identity its trailer gives it. */
    record Narration(Semantic proxy, CommitEvent.AnnotationEvent event) { }

    /**
     * Writes a comment on a commit's STAMP, such as the commit narrator's, as git contains it
     * (IKE-Network/ike-issues#1355): a Comment semantic, with the identity its trailer names, on the STAMP of
     * the commit it is about, authored by its annotator at its time, under the document's module. Rebuilt
     * from git, it is the same semantic with the same STAMP, so a rebuild adds nothing.
     *
     * @param stamp  the annotation commit's STAMP: its module and path
     * @param source the document's git-source semantic, which finds the narrated commit's STAMP
     * @param n      the comment
     * @return whether it was written: not when the narrated commit's STAMP is not in the store
     */
    static boolean narrate(GitStampTerms.GitStamp stamp, Semantic source, Narration n) {
        CommitEvent.AnnotationEvent a = n.event();
        java.util.OptionalLong about = stampOfCommit(source, a.reviewedSha());
        if (about.isEmpty()) {
            LOG.warn("A comment in {} is about commit {}, which this document's history in the store does not contain",
                    a.annotation().value(), a.reviewedSha());
            return false;
        }
        design.knowledge.stamp.adoc.model.KonceptRef by = a.annotation().by();
        ConceptFacade author = by == null ? stamp.author() : Concept.make(by.label(), by.uuid());
        if (by != null) {
            GitStampVocabulary.seedAuthorIfAbsent(author);
        }
        long time = a.annotation().at() == null ? stamp.time() : a.annotation().at().toEpochMilli();
        try (StampedWriter writer = StampedWriter.open("git-narration " + a.reviewedSha().substring(0, 7), State.ACTIVE, time,
                author, stamp.module(), stamp.path())) {
            writer.semantic(n.proxy(), dev.ikm.tinkar.terms.KernelPattern.COMMENT_PATTERN.publicId(),
                    EntityProxy.make(about.getAsLong()), a.text());
            writer.commit();
        }
        return true;
    }

    /**
     * The STAMP the store wrote a commit's content under, found by the git-source version that names it.
     *
     * @param source the document's git-source semantic
     * @param sha    the commit
     * @return its STAMP; empty when no git-source version names it
     */
    static java.util.OptionalLong stampOfCommit(Semantic source, String sha) {
        if (DocumentVocabulary.entityAbsent(source)) {
            return java.util.OptionalLong.empty();
        }
        for (EntityVersion version : EntityHandle.get(source.nid()).expectEntity().versions()) {
            SemanticEntityVersion v = (SemanticEntityVersion) version;
            if (v.time() != Long.MAX_VALUE && sha.equals(String.valueOf(v.fieldValues().get(1)))) {
                return java.util.OptionalLong.of(v.stampNid());
            }
        }
        return java.util.OptionalLong.empty();
    }

    static long reviewedStampNid(Semantic source, String sha) {
        Entity<? extends EntityVersion> entity = EntityHandle.get(source.nid()).expectEntity();
        SemanticEntityVersion latest = null;
        for (EntityVersion version : entity.versions()) {
            SemanticEntityVersion v = (SemanticEntityVersion) version;
            if (v.time() == Long.MAX_VALUE) {
                continue;
            }
            if (sha.equals(String.valueOf(v.fieldValues().get(1)))) {
                return v.stampNid();
            }
            if (latest == null || v.time() > latest.time()) {
                latest = v;
            }
        }
        if (latest == null) {
            throw new IllegalStateException("no git-source version to anchor an annotation to");
        }
        return latest.stampNid();
    }

    // ── structure ─────────────────────────────────────────────────────────────

    /** One semantic version ready to write: its identity, pattern, referenced component, fields and a comparable signature. */
    private record Written(Semantic proxy, PatternFacade pattern, PublicId referenced, Object[] fields, String signature) { }

    private record Retirement(Written written) { }

    /** The parse of one commit's text, as the semantics it implies, keyed for comparison with the previous commit's. */
    private static final class Snapshot {
        String[] attributes;
        final Map<String, Written> blocks = new LinkedHashMap<>();
        final Map<String, Written> references = new LinkedHashMap<>();
    }

    /** What the store holds after the events so far, for writing only what changed. */
    private static final class Structure {
        String[] attributes;
        final Map<String, Written> blocks = new HashMap<>();
        final Map<String, Written> references = new HashMap<>();

        void adopt(Snapshot now) {
            if (now == null) {
                return;
            }
            attributes = now.attributes;
            blocks.keySet().retainAll(now.blocks.keySet());
            blocks.putAll(now.blocks);
            references.keySet().retainAll(now.references.keySet());
            references.putAll(now.references);
        }

        void retired(Snapshot now, List<Retirement> into) {
            for (Map.Entry<String, Written> e : blocks.entrySet()) {
                if (!now.blocks.containsKey(e.getKey())) {
                    into.add(new Retirement(e.getValue()));
                }
            }
            for (Map.Entry<String, Written> e : references.entrySet()) {
                if (!now.references.containsKey(e.getKey())) {
                    into.add(new Retirement(e.getValue()));
                }
            }
        }
    }

    private static Snapshot snapshot(GitIdentityAdapter adapter, Identity documentId, List<LineId> manifest, Map<LineId, String> text) {
        List<String> lines = new ArrayList<>(manifest.size());
        for (LineId id : manifest) {
            lines.add(text.getOrDefault(id, ""));
        }
        Document doc = IkeDialectParser.parse(lines);
        Snapshot snapshot = new Snapshot();
        snapshot.attributes = new String[1 + AsciiDocModelTerms.TOPIC_ATTRIBUTES.size()];
        snapshot.attributes[0] = doc.title();
        for (int i = 0; i < AsciiDocModelTerms.TOPIC_ATTRIBUTES.size(); i++) {
            snapshot.attributes[i + 1] = doc.attribute(AsciiDocModelTerms.TOPIC_ATTRIBUTES.get(i)).orElse("");
        }
        long[] lineNids = new long[manifest.size()];
        for (int i = 0; i < lineNids.length; i++) {
            lineNids[i] = lineNid(adapter, manifest.get(i));
        }
        Map<Block, String> keys = new HashMap<>();
        Map<Block, Long> nids = new HashMap<>();
        Map<String, Long> anchors = new HashMap<>();
        for (Block block : doc.blocks()) {
            String key = block.kind() == Block.Kind.DOCUMENT
                    ? "block:" + documentId.key() + ":document"
                    : "block:" + documentId.key() + ":" + block.kind().name().toLowerCase() + ":"
                            + manifest.get((block.headingLine() > 0 ? block.headingLine() : block.firstLine()) - 1).key();
            keys.put(block, key);
            Semantic proxy = Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key)));
            long nid = EntityService.get().nidForSemantic(KometPattern.DOCUMENT_BLOCK_PATTERN.publicId(), proxy.publicId());
            nids.put(block, nid);
            if (!block.anchor().isEmpty()) {
                anchors.put(block.anchor(), nid);
            }
        }
        for (Block block : doc.blocks()) {
            // members in document order: own lines and child blocks sorted by their position
            List<long[]> members = new ArrayList<>();
            for (int line : block.lines()) {
                members.add(new long[] {line, lineNids[line - 1]});
            }
            for (Block child : block.children()) {
                members.add(new long[] {child.firstLine(), nids.get(child)});
            }
            members.sort((a, b) -> Long.compare(a[0], b[0]));
            long[] memberNids = new long[members.size()];
            for (int i = 0; i < memberNids.length; i++) {
                memberNids[i] = members.get(i)[1];
            }
            Object[] fields = {AsciiDocModelTerms.kind(block.kind()), block.level(), block.title(), block.parameters(), LongIds.list.of(memberNids)};
            String signature = block.kind() + "|" + block.level() + "|" + block.title() + "|" + block.parameters() + "|" + Arrays.toString(memberNids);
            String key = keys.get(block);
            snapshot.blocks.put(key, new Written(Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key))),
                    KometPattern.DOCUMENT_BLOCK_PATTERN, null, fields, signature));
        }
        for (Reference reference : doc.references()) {
            LineId lineId = manifest.get(reference.line() - 1);
            String key = "ref:" + lineId.key() + ":" + reference.index();
            Long resolved = reference.kind() == Reference.Kind.CITATION ? anchors.get(reference.target()) : null;
            Object[] fields = AsciiDocModelTerms.referenceFields(reference, resolved == null ? null : Semantic.make(resolved));
            String signature = reference.kind() + "|" + reference.target() + "|" + reference.text() + "|" + resolved;
            snapshot.references.put(key, new Written(Semantic.make(PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key))),
                    AsciiDocModelTerms.referencePattern(reference.kind()), lineProxy(adapter, lineId).publicId(), fields, signature));
        }
        return snapshot;
    }

    /** The commit SHAs the document's git-source versions already record, each at the time its place in the history gives it. */
    private static Set<String> recordedCommits(ConceptFacade anchor, CommitTimes times) {
        Set<String> shas = new HashSet<>();
        long anchorNid = EntityService.get().nidForPublicId(anchor.publicId());
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion v : source.versions()) {
                if (v.time() != Long.MAX_VALUE && v.fieldValues().size() > 1) {
                    String sha = String.valueOf(v.fieldValues().get(1));
                    if (times.gives(sha, v.time())) {
                        shas.add(sha);
                    }
                }
            }
        }
        return shas;
    }

    /**
     * The nid of a line: a semantic of the prose element pattern, minted under it if the store has
     * not seen the line, as a store keyed by pattern requires (IKE-Network/ike-issues#1313).
     */
    static long lineNid(GitIdentityAdapter adapter, LineId id) {
        return EntityService.get().nidForSemantic(KometPattern.PROSE_ELEMENT_PATTERN.publicId(), lineProxy(adapter, id).publicId());
    }

        static Semantic lineProxy(GitIdentityAdapter adapter, LineId id) {
        Identity identity = adapter.line(id);
        return Semantic.make(identity.name(), identity.uuid());
    }

    static Optional<String> topicId(GitRepo repo, Path relative) throws IOException {
        return topicIdOf(repo.headLines(relative));
    }

    /**
     * The {@code :topic-id:} among a text's first forty lines.
     *
     * @param lines the text
     * @return the topic id, or empty when none is there
     */
    static Optional<String> topicIdOf(List<String> lines) {
        for (String line : lines.subList(0, Math.min(40, lines.size()))) {
            Matcher m = TOPIC_ID.matcher(line);
            if (m.matches()) {
                return Optional.of(m.group(1));
            }
        }
        return Optional.empty();
    }

    // ── reading back ──────────────────────────────────────────────────────────

    /**
     * One line as read from the store.
     *
     * @param nid        the line element's nid
     * @param text       the latest text
     * @param introduced the STAMP of the version that wrote the line's current words: its first, or the
     *                   latest committed one that changed its text beyond whitespace
     * @param latest     the STAMP of its latest version (differs after an ignored reflow)
     * @param annotations the annotations covering it in force: for each annotator, their latest
     *                    judgment (an affirmation or a refutation), and every comment
     */
    public record StoredLine(long nid, String text, StampEntity<?> introduced, StampEntity<?> latest, List<StoredAnnotation> annotations) {

        /** @return the STAMPs of the affirmations in force */
        public List<StampEntity<?>> affirmers() {
            return of(AnnotationKind.AFFIRMATION);
        }

        /** @return the STAMPs of the refutations in force */
        public List<StampEntity<?>> refuters() {
            return of(AnnotationKind.REFUTATION);
        }

        private List<StampEntity<?>> of(AnnotationKind kind) {
            return inForce().stream().filter(a -> a.kind() == kind).<StampEntity<?>>map(StoredAnnotation::stamp).toList();
        }

        /** @return the annotations in force: those not retracted; a retracted one stays in {@link #annotations()} as history */
        public List<StoredAnnotation> inForce() {
            return annotations.stream().filter(a -> !a.retracted()).toList();
        }
    }

    /**
     * One annotation as read from the store, on one element.
     *
     * @param kind          the kind, when the engine knows it; null for any other meaning
     * @param stamp         the annotation's own STAMP: who and when
     * @param reviewedStamp the nid of the STAMP of the version the annotator saw
     * @param text          the annotation text, possibly empty
     * @param retractedBy   the STAMP of the retraction that withdrew it (who and when), or {@code null} while it is in force
     * @param meaningNid    what it says: its kind's concept, or any other concept, such as Not clinical; 0 for an
     *                      annotation of a known kind built without a store, whose kind says it
     * @param ranges        the parts of the element's text it covers, in order; empty when it covers the element whole
     *                      (the segments design's decision 9, revised 2026-10-31)
     */
    public record StoredAnnotation(AnnotationKind kind, StampEntity<?> stamp, long reviewedStamp, String text, StampEntity<?> retractedBy,
                                   long meaningNid, List<TextRange> ranges) {

        /** An annotation of a known kind on a whole element. */
        public StoredAnnotation(AnnotationKind kind, StampEntity<?> stamp, long reviewedStamp, String text, StampEntity<?> retractedBy) {
            this(kind, stamp, reviewedStamp, text, retractedBy, 0, List.of());
        }

        /** An annotation in force. */
        public StoredAnnotation(AnnotationKind kind, StampEntity<?> stamp, long reviewedStamp, String text) {
            this(kind, stamp, reviewedStamp, text, null);
        }

        /** @return whether a retraction withdrew it */
        public boolean retracted() {
            return retractedBy != null;
        }

        /** @return whether it is a stance a later one by the same annotator supersedes */
        public boolean judgment() {
            return kind != null && kind.judgment();
        }

        /** @return whether it covers its element whole */
        public boolean whole() {
            return ranges.isEmpty();
        }
    }

    /**
     * Part of a sentence's text, as columns of its whitespace-normalized text.
     *
     * @param start the first column, 0-based
     * @param end   one past the last
     */
    public record TextRange(int start, int end) { }

    /**
     * One structural element as read from the store.
     *
     * @param nid        the block semantic's nid
     * @param kind       the element kind
     * @param level      a section's heading level or a list's depth
     * @param title      the heading, block title or description term
     * @param parameters the block attribute line as written
     * @param members    the nids of the lines and blocks it contains, in document order
     * @param stamp      the STAMP of the block's latest version
     * @param tree       its members as the store's tree holds them, which the Graph view shows: for a
     *                   document stored as vertices (IKE-Network/ike-issues#1313), {@code members} with
     *                   the blank lines the tree places in the block; otherwise {@code members}
     */
    public record StoredBlock(long nid, Block.Kind kind, int level, String title, String parameters, List<Long> members, StampEntity<?> stamp,
                              List<Long> tree) {

        /** A block whose tree holds exactly its members: every block of the prose-element model. */
        public StoredBlock(long nid, Block.Kind kind, int level, String title, String parameters, List<Long> members, StampEntity<?> stamp) {
            this(nid, kind, level, title, parameters, members, stamp, members);
        }
    }

    /**
     * One inline reference as read from the store.
     *
     * @param nid     the reference semantic's nid
     * @param kind    the reference kind
     * @param target  the anchor, key, path, URL, term or note
     * @param text    the display text, parameters, or empty
     * @param lineNid the line element the reference occurs on
     */
    public record StoredReference(long nid, Reference.Kind kind, String target, String text, long lineNid) { }

    /**
     * One sentence as read from the store (IKE-Network/ike-issues#1313;
     * {@code design-2026-10-21-stored-text-segments}): its own identity and versions below the line.
     *
     * @param nid        the sentence vertex's nid
     * @param text       its source, whitespace normalized
     * @param introduced the STAMP of the version that wrote its current words
     * @param latest     the STAMP of its latest version
     * @param inlines    its top-level inline elements, in order
     * @param annotations the annotations on it in force: each annotator's latest judgment, and every comment, while
     *                    its text is what they reviewed
     */
    public record StoredSentence(long nid, String text, StampEntity<?> introduced, StampEntity<?> latest, List<StoredInline> inlines,
                                 List<StoredAnnotation> annotations) {

        /** A sentence with no annotations. */
        public StoredSentence(long nid, String text, StampEntity<?> introduced, StampEntity<?> latest, List<StoredInline> inlines) {
            this(nid, text, introduced, latest, inlines, List.of());
        }
    }

    /**
     * One inline element as read from the store.
     *
     * @param nid        the element vertex's nid
     * @param meaningNid its meaning: Emphasis, Cross reference…
     * @param text       its source, whitespace normalized
     * @param introduced the STAMP of the version that wrote its current text
     * @param latest     the STAMP of its latest version
     * @param children   the elements nested in it, in order
     * @param notes      a footnote's own sentences; empty otherwise
     */
    public record StoredInline(long nid, long meaningNid, String text, StampEntity<?> introduced, StampEntity<?> latest,
                               List<StoredInline> children, List<StoredSentence> notes) { }

    /**
     * The document as the store holds it at the latest manifest version.
     *
     * @param anchor           the anchor id
     * @param commit           the commit SHA of the latest git-source version
     * @param lines            the lines in manifest order
     * @param manifestVersions how many manifest versions the store holds (one per materialized commit that changed the file)
     * @param attributes       the document attributes: title, then the topic attributes in {@link AsciiDocModelTerms#TOPIC_ATTRIBUTES} order
     * @param root             the document block, or {@code null} when the store holds no structure for it
     * @param blocks           every active block by nid
     * @param references       the active references by the nid of the line they occur on
     * @param sentences        each block's sentences in order, by the block's nid: a vertex document's Content
     *                         (IKE-Network/ike-issues#1313); empty for the prose-element model or a store without them
     */
    public record StoredDocument(PublicId anchor, String commit, List<StoredLine> lines, int manifestVersions,
                                 List<String> attributes, StoredBlock root, Map<Long, StoredBlock> blocks,
                                 Map<Long, List<StoredReference>> references, Map<Long, List<StoredSentence>> sentences) {

        /**
         * A document with nothing in it: how a document reads as of a time before its first commit.
         *
         * @param anchor the document's anchor
         * @return the empty document
         */
        public static StoredDocument nothing(PublicId anchor) {
            return new StoredDocument(anchor, "", List.of(), 0, List.of(), null, Map.of(), Map.of(), Map.of());
        }

        /** A document with no stored sentences: the prose-element model, or a store that predates them. */
        public StoredDocument(PublicId anchor, String commit, List<StoredLine> lines, int manifestVersions, List<String> attributes,
                              StoredBlock root, Map<Long, StoredBlock> blocks, Map<Long, List<StoredReference>> references) {
            this(anchor, commit, lines, manifestVersions, attributes, root, blocks, references, Map.of());
        }

        /** @return the line with that nid, if the manifest holds it */
        public Optional<StoredLine> line(long nid) {
            return lines.stream().filter(l -> l.nid() == nid).findFirst();
        }
    }

    /**
     * Rebuild a document from the store: the latest manifest version's order, each line's first
     * and latest version STAMPs, the annotations covering it, and the structure and
     * references over the lines.
     *
     * @param anchor the document anchor id
     * @return the document, or empty when the anchor has no manifest
     */
    public static Optional<StoredDocument> load(PublicId anchor) {
        return load(anchor, false);
    }

    /**
     * Rebuild a document from the store, either as committed or with the edit pending in the
     * store: with {@code pending}, the manifest, each line and each block read their uncommitted
     * version where they have one, so a line written in Komet and not yet committed in git is in
     * the document. The git source, the attributes and the references stay as committed.
     *
     * @param anchor  the document anchor id
     * @param pending whether to include uncommitted versions
     * @return the document, or empty when the anchor has no manifest
     */
    public static Optional<StoredDocument> load(PublicId anchor, boolean pending) {
        return load(anchor, pending, Long.MAX_VALUE);
    }

    /**
     * Rebuild a document from the store as it stood at a time: a document stored as vertices
     * reads every vertex as of {@code asOf} ({@link VertexReader#load(PublicId, boolean, long)});
     * the prose-element model has no reading of a past time and reads its latest.
     *
     * @param anchor  the document anchor id
     * @param pending whether to include uncommitted versions; ignored for a past time
     * @param asOf    the time, {@link Long#MAX_VALUE} for the latest
     * @return the document, or empty when the anchor has no manifest
     */
    public static Optional<StoredDocument> load(PublicId anchor, boolean pending, long asOf) {
        if (VertexReader.isVertexDocument(anchor)) {
            return VertexReader.load(anchor, pending, asOf);                // IKE-Network/ike-issues#1313
        }
        if (!PrimitiveData.get().hasPublicId(anchor)) {
            return Optional.empty();                                         // never materialized: an include the store does not answer
        }
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        List<SemanticEntity<SemanticEntityVersion>> manifests = EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.JOURNAL_MANIFEST_PATTERN.nid()).toList();
        if (manifests.isEmpty()) {
            return Optional.empty();
        }
        SemanticEntity<SemanticEntityVersion> manifest = manifests.getFirst();
        SemanticEntityVersion head = latest(manifest, pending);
        if (head == null) {
            return Optional.empty();
        }
        Map<Long, List<StoredAnnotation>> annotated = annotationsByElement(anchorNid);
        String commit = "";
        for (SemanticEntity<SemanticEntityVersion> s : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            SemanticEntityVersion v = latest(s);
            if (v != null) {
                commit = String.valueOf(v.fieldValues().get(1));
            }
        }
        List<StoredLine> lines = new ArrayList<>();
        LongIdList order = (LongIdList) head.fieldValues().get(0);
        for (long nid : order.toArray()) {
            Optional<? extends Entity<? extends EntityVersion>> held = EntityHandle.get(nid).entity();
            if (held.isEmpty()) {
                continue;
            }
            Entity<? extends EntityVersion> element = held.get();
            SemanticEntityVersion first = null;
            SemanticEntityVersion last = null;
            List<SemanticEntityVersion> versions = new ArrayList<>();
            for (EntityVersion version : element.versions()) {
                SemanticEntityVersion v = (SemanticEntityVersion) version;
                if (v.canceled() || (v.time() == Long.MAX_VALUE && !pending)) {
                    continue;
                }
                versions.add(v);
                if (first == null || v.time() < first.time()) {
                    first = v;
                }
                if (last == null || v.time() > last.time()) {
                    last = v;
                }
            }
            if (first == null) {
                continue;
            }
            String text = String.valueOf(last.fieldValues().get(0));
            lines.add(new StoredLine(nid, text, authored(versions, first).stamp(), last.stamp(),
                    inForce(annotated.getOrDefault(nid, List.of()), versions, text)));
        }
        int versions = 0;
        for (SemanticEntityVersion v : manifest.versions()) {
            if (v.time() != Long.MAX_VALUE && !v.canceled()) {      // a settled edit leaves a cancelled pending version
                versions++;
            }
        }
        List<String> attributes = new ArrayList<>();
        for (SemanticEntity<SemanticEntityVersion> s : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.ASCIIDOC_DOCUMENT_ATTRIBUTES_PATTERN.nid()).toList()) {
            SemanticEntityVersion v = latest(s);
            if (v != null) {
                attributes.clear();
                for (Object value : v.fieldValues()) {
                    attributes.add(String.valueOf(value));
                }
            }
        }
        Map<Long, Block.Kind> kinds = new HashMap<>();
        for (Block.Kind kind : Block.Kind.values()) {
            kinds.put(AsciiDocModelTerms.kind(kind).nid(), kind);
        }
        Map<Long, StoredBlock> blocks = new LinkedHashMap<>();
        StoredBlock root = null;
        for (SemanticEntity<SemanticEntityVersion> s : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.DOCUMENT_BLOCK_PATTERN.nid()).toList()) {
            SemanticEntityVersion v = latest(s, pending);
            if (v == null || v.state() != State.ACTIVE) {
                continue;
            }
            Block.Kind kind = kinds.get(((EntityFacade) v.fieldValues().get(0)).nid());
            if (kind == null) {
                continue;
            }
            List<Long> members = new ArrayList<>();
            for (long nid : ((LongIdList) v.fieldValues().get(4)).toArray()) {
                members.add(nid);
            }
            StoredBlock block = new StoredBlock(s.nid(), kind, (Integer) v.fieldValues().get(1), String.valueOf(v.fieldValues().get(2)),
                    String.valueOf(v.fieldValues().get(3)), members, v.stamp());
            blocks.put(s.nid(), block);
            if (kind == Block.Kind.DOCUMENT) {
                root = block;
            }
        }
        Set<Long> lineNids = new HashSet<>();
        for (StoredLine line : lines) {
            lineNids.add(line.nid());
        }
        Map<Long, List<StoredReference>> references = new HashMap<>();
        for (Reference.Kind kind : Reference.Kind.values()) {
            EntityService.get().semanticsOfPattern(AsciiDocModelTerms.referencePattern(kind).nid())
                    .filter(s -> lineNids.contains(s.referencedComponentNid()))
                    .forEach(s -> {
                        SemanticEntityVersion v = latest(s);
                        if (v == null || v.state() != State.ACTIVE) {
                            return;
                        }
                        String text = v.fieldValues().size() > 1 && v.fieldValues().get(1) instanceof String t ? t : "";
                        references.computeIfAbsent(s.referencedComponentNid(), k -> new ArrayList<>())
                                .add(new StoredReference(s.nid(), kind, String.valueOf(v.fieldValues().get(0)), text, s.referencedComponentNid()));
                    });
        }
        return Optional.of(new StoredDocument(anchor, commit, lines, versions, attributes, root, blocks, references));
    }

    /**
     * The anchor a file of a repository materializes under: a UUID5 of the repository folder's
     * name and the repository-relative path, the identity {@link #materialize(Path, Path)}
     * mints, so an included file's document is found without listing the store.
     *
     * @param repoRoot the working-tree root
     * @param path     the file's repository-relative path
     * @return the anchor id the file has, or would have, in the store
     */
    public static PublicId documentAnchor(Path repoRoot, String path) {
        String component = repoRoot.toAbsolutePath().normalize().getFileName().toString();
        String key = "document:" + component + "/" + path.replace('\\', '/');
        PublicId root = PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex:" + key + ":document"));
        Optional<java.util.UUID> declared = VertexMaterializer.available() ? DocumentIdentity.declaredIn(repoRoot, path) : Optional.empty();
        if (declared.isPresent()) {
            // known by its document ID wherever it is, unless the knowledge base still holds it under its folder and path:
            // shared, being edited, or not read since the attribute was added (prose elements know no document ID)
            PublicId own = DocumentIdentity.rootOf(VertexMaterializer.keptHereKey(declared.get()));
            return VertexReader.isVertexDocument(own) || !VertexReader.isVertexDocument(root) ? own : root;
        }
        if (VertexReader.isVertexDocument(root)) {
            return root;                                                     // materialized as vertices (#1313)
        }
        return PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key));
    }

    /**
     * The repository-relative path the document's latest committed git-source version records.
     *
     * @param anchor the document anchor id
     * @return the path, or empty when the store holds no git source for it
     */
    public static Optional<String> recordedPath(PublicId anchor) {
        if (!PrimitiveData.get().hasPublicId(anchor)) {
            return Optional.empty();
        }
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        String path = null;
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            SemanticEntityVersion latest = latest(source);
            if (latest != null) {
                path = String.valueOf(latest.fieldValues().get(0));
            }
        }
        return Optional.ofNullable(path);
    }

    /**
     * The anchors of every document the store holds, by recorded path: more than one when two
     * repositories (a clone beside its origin) hold a file of one path.
     *
     * @return path to anchors, in store order
     */
    public static Map<String, List<PublicId>> storedDocumentsByPath() {
        Map<String, List<PublicId>> found = new java.util.TreeMap<>();
        for (Listed listed : listed()) {
            found.computeIfAbsent(listed.path(), k -> new ArrayList<>()).add(listed.anchor());
        }
        return found;
    }

    /**
     * The anchors of every document the store holds, by name: more than one when two documents go by
     * one name, as a document kept in this knowledge base does beside the file it was made from.
     * {@link #storedDocuments()} keeps one of them, so what must not take one document for another
     * reads this.
     *
     * @return name to anchors, in store order
     */
    public static Map<String, List<PublicId>> storedDocumentsByName() {
        Map<String, List<PublicId>> found = new java.util.TreeMap<>();
        for (Listed listed : listed()) {
            found.computeIfAbsent(listed.name(), k -> new ArrayList<>()).add(listed.anchor());
        }
        return found;
    }

    /** The anchors of every document the store holds, by name; of several with one name, the last in store order. */
    public static Map<String, PublicId> storedDocuments() {
        Map<String, PublicId> found = new java.util.TreeMap<>();
        for (Listed listed : listed()) {
            found.put(listed.name(), listed.anchor());
        }
        return found;
    }

    /** One document the store holds: its name, its recorded path, its anchor, and whether it is stored as vertices. */
    /**
     * One document the store holds.
     *
     * @param name         its name
     * @param path         its recorded path
     * @param anchor       its anchor
     * @param vertex       whether it is stored as vertices
     * @param supersededBy for a prose-element document, the root vertex its file materializes as
     *                     in the same working tree, or {@code null} when that cannot be told
     */
    private record Listed(String name, String path, PublicId anchor, boolean vertex, PublicId supersededBy) { }

    /**
     * Every document the store holds, in store order, without the superseded: since documents are
     * materialized as vertices by default (IKE-Network/ike-issues#1313), a store materialized
     * before holds a file twice once it is opened again, as prose elements and as vertices. A
     * prose-element document is superseded when the store holds the vertex document of the same
     * working tree and path, and is left out, so a name or a path finds the document the card now
     * shows; its entities stay in the store until its scope is deleted. A clone's document, from
     * another working tree, is not superseded by its origin's.
     */
    private static List<Listed> listed() {
        List<Listed> all = allListed();
        Set<PublicId> vertices = new HashSet<>();
        for (Listed listed : all) {
            if (listed.vertex()) {
                vertices.add(listed.anchor());
            }
        }
        all.removeIf(listed -> listed.supersededBy() != null && vertices.contains(listed.supersededBy()));
        return all;
    }

    /**
     * The prose-element documents the vertex documents of the same working tree and path
     * supersede, which the lists leave out and {@link DocumentScopes#deleteSuperseded()} deletes.
     *
     * @return their anchors
     */
    static List<PublicId> superseded() {
        Set<PublicId> listed = new HashSet<>();
        for (Listed l : listed()) {
            listed.add(l.anchor());
        }
        List<PublicId> superseded = new ArrayList<>();
        for (Listed l : allListed()) {
            if (!l.vertex() && !listed.contains(l.anchor())) {
                superseded.add(l.anchor());
            }
        }
        return superseded;
    }

    /** Every document the store holds, superseded or not. */
    private static List<Listed> allListed() {
        List<Listed> all = new ArrayList<>();
        if (DocumentVocabulary.entityAbsent(KometPattern.GIT_SOURCE_PATTERN)) {
            return all;
        }
        dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator view = dev.ikm.tinkar.coordinate.Calculators.View.Default();
        EntityService.get().semanticsOfPattern(KometPattern.GIT_SOURCE_PATTERN.nid()).forEach(s -> {
            SemanticEntityVersion latest = latest(s);
            if (latest == null) {
                return;
            }
            long anchorNid = s.referencedComponentNid();
            String path = String.valueOf(latest.fieldValues().get(0));
            EntityHandle.get(anchorNid).entity().ifPresent(anchor -> {
                // a vertex document is named by its own pattern, its root vertex having no name of its own
                boolean vertex = anchor instanceof SemanticEntity<?>;
                String name = vertex ? StampNames.name(view, ((SemanticEntity<?>) anchor).patternNid()) : StampNames.name(view, anchorNid);
                all.add(new Listed(name, path, anchor.publicId(), vertex,
                        vertex ? null : supersededBy(anchor.publicId(),
                                DocumentModules.workingTree(StampNames.name(view, latest.stamp().moduleNid()), path), path)));
            });
        });
        return all;
    }

    /**
     * The root vertex a prose-element document's file materializes as: both identities are UUID5s
     * of the working tree's name and the path, and the working tree's name is read from its git
     * STAMP's module ({@link DocumentModules#workingTree}). {@code null} when the prose anchor is not the one that name and path give.
     */
    private static PublicId supersededBy(PublicId proseAnchor, String component, String path) {
        if (component == null || component.isBlank()) {
            return null;
        }
        String key = "document:" + component + "/" + path.replace('\\', '/');
        if (!PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, key)).equals(proseAnchor)) {
            return null;
        }
        return PublicIds.of(Uuid5.of(GitIdentityAdapter.NAMESPACE, "vertex:" + key + ":document"));
    }

    /**
     * The annotations on {@code anchorNid} by the element they cover, each list holding, per
     * annotator (the STAMP author), only their latest judgment, plus every comment, oldest
     * first. A kind the engine does not know is skipped.
     */
    /**
     * The annotations still in force on a line: those made on the text it carries now. A line keeps
     * its identity when it is revised (IKE-Network/ike-issues#1313), so an annotation on an earlier
     * text stays on the line in the store but no longer stands: it judged words the line no longer
     * says, and the line is back in the review queue. Text is compared up to whitespace, so a
     * reflow from a formatting-only commit, which takes no authorship, leaves a judgment standing.
     *
     * @param annotations the annotations on the line, as the annotators made them
     * @param versions    the line's versions
     * @param current     the line's current text
     * @return those made on the current text
     */
    static List<StoredAnnotation> inForce(List<StoredAnnotation> annotations, List<SemanticEntityVersion> versions, String current) {
        if (annotations.isEmpty()) {
            return annotations;
        }
        String now = normalized(current);
        List<StoredAnnotation> standing = new ArrayList<>();
        for (StoredAnnotation annotation : annotations) {
            long reviewedTime = stampTime(annotation.reviewedStamp());
            SemanticEntityVersion seen = null;
            for (SemanticEntityVersion v : versions) {
                if (v.time() <= reviewedTime && (seen == null || v.time() >= seen.time())) {
                    seen = v;
                }
            }
            if (annotation.reviewedStamp() == 0 || (seen != null && normalized(lineText(seen)).equals(now))) {
                standing.add(annotation);
            }
        }
        return standing;
    }

    /**
     * The committed version that wrote a line's current words: its first version, or the latest
     * committed one whose text differs from the version before it beyond whitespace. A line keeps
     * its identity when it is revised (IKE-Network/ike-issues#1313), so its first version names who
     * began it and this one who wrote what it says; a reflow from a formatting-only commit, which
     * takes no authorship, changes nothing. An edit pending in Komet is not counted.
     */
    static SemanticEntityVersion authored(List<SemanticEntityVersion> versions, SemanticEntityVersion first) {
        List<SemanticEntityVersion> committed = new ArrayList<>();
        for (SemanticEntityVersion v : versions) {
            if (v.time() != Long.MAX_VALUE) {
                committed.add(v);
            }
        }
        committed.sort(java.util.Comparator.comparingLong(SemanticEntityVersion::time));
        SemanticEntityVersion authored = committed.isEmpty() ? first : committed.getFirst();
        for (int i = 1; i < committed.size(); i++) {
            if (!normalized(lineText(committed.get(i))).equals(normalized(lineText(committed.get(i - 1))))) {
                authored = committed.get(i);
            }
        }
        return authored;
    }

    /**
     * A line version's text: a prose element's string, or a line vertex's Line source
     * (IKE-Network/ike-issues#1313).
     */
    static String lineText(SemanticEntityVersion version) {
        Object value = version.fieldValues().isEmpty() ? null : version.fieldValues().get(0);
        if (value instanceof dev.ikm.tinkar.entity.graph.EntityVertex vertex) {
            Object source = vertex.properties().get(dev.ikm.komet.terms.KometConcept.LINE_SOURCE.nid());
            if (source == null) {                                // a sentence or an inline element: its Text (#1313)
                source = vertex.properties().get(dev.ikm.komet.terms.KometConcept.SEGMENT_TEXT.nid());
            }
            return source == null ? "" : String.valueOf(source);
        }
        return String.valueOf(value);
    }

    private static String normalized(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    private static long stampTime(long stampNid) {
        if (stampNid == 0) {
            return Long.MAX_VALUE;
        }
        return EntityHandle.get(stampNid).entity()
                .filter(e -> e instanceof StampEntity<?>)
                .map(e -> ((StampEntity<?>) e).lastVersion().time())
                .orElse(Long.MAX_VALUE);
    }

    static Map<Long, List<StoredAnnotation>> annotationsByElement(long anchorNid) {
        record Seen(StoredAnnotation annotation, long element) { }
        List<Seen> seen = new ArrayList<>();
        for (SemanticEntity<SemanticEntityVersion> a : EntityService.get()
                .semanticsForComponentOfPattern(anchorNid, KometPattern.ANNOTATION_PATTERN.nid()).toList()) {
            SemanticEntityVersion v = latest(a);
            if (v == null) {
                continue;
            }
            StampEntity<?> retractedBy = null;
            if (!v.active()) {
                // Retracted: the inactive version is the retraction's, under its commit's STAMP; the
                // annotation as made is the last active version before it.
                SemanticEntityVersion made = null;
                for (SemanticEntityVersion version : a.versions()) {
                    if (!version.canceled() && version.time() != Long.MAX_VALUE && version.active() && (made == null || version.time() > made.time())) {
                        made = version;
                    }
                }
                if (made == null) {
                    continue;
                }
                retractedBy = v.stamp();
                v = made;
            }
            if (!(v.fieldValues().get(0) instanceof dev.ikm.tinkar.component.Component meaning)) {
                continue;
            }
            // a kind the engine knows carries behaviour; any other meaning accumulates as a comment does (decision 9 revised)
            AnnotationKind kind = AnnotationKind.of(meaning.publicId().asUuidArray()[0]).orElse(null);
            long meaningNid = EntityService.get().nidForPublicId(meaning.publicId());
            long reviewed = v.fieldValues().get(1) instanceof dev.ikm.tinkar.component.Component c
                    ? EntityService.get().nidForPublicId(c.publicId()) : 0;
            long[] elements = ((LongIdList) v.fieldValues().get(2)).toArray();
            List<int[]> columns = StampedDocumentTerms.textRanges(v.fieldValues().size() > 4 ? String.valueOf(v.fieldValues().get(4)) : "",
                    elements.length);
            // one entry per element: an element named twice holds two fragments; named whole once, it is whole
            Map<Long, List<TextRange>> parts = new java.util.LinkedHashMap<>();
            Set<Long> whole = new HashSet<>();
            for (int i = 0; i < elements.length; i++) {
                List<TextRange> on = parts.computeIfAbsent(elements[i], k -> new ArrayList<>());
                if (columns.get(i) == null) {
                    whole.add(elements[i]);
                } else {
                    on.add(new TextRange(columns.get(i)[0], columns.get(i)[1]));
                }
            }
            String text = String.valueOf(v.fieldValues().get(3));
            for (Map.Entry<Long, List<TextRange>> e : parts.entrySet()) {
                seen.add(new Seen(new StoredAnnotation(kind, v.stamp(), reviewed, text, retractedBy, meaningNid,
                        whole.contains(e.getKey()) ? List.of() : List.copyOf(e.getValue())), e.getKey()));
            }
        }
        seen.sort(java.util.Comparator.comparingLong(s -> s.annotation().stamp().time()));
        Map<Long, List<StoredAnnotation>> byElement = new HashMap<>();
        for (Seen s : seen) {
            List<StoredAnnotation> on = byElement.computeIfAbsent(s.element(), k -> new ArrayList<>());
            StoredAnnotation a = s.annotation();
            // A later stance by the same annotator replaces the earlier one, and a retracted stance
            // still did so when it was made: a retraction takes back only its target, so what the
            // target superseded does not come back (dev-annotation-trailer).
            if (a.judgment()) {
                on.removeIf(o -> o.judgment() && o.stamp().authorNid() == a.stamp().authorNid());
            }
            on.add(a);
        }
        return byElement;
    }

    /**
     * The STAMP a commit wrote a document under: the version of its git source that names the
     * commit, so its identicon is the one the document's lines show for it.
     *
     * @param anchor the document's anchor
     * @param sha    the commit's SHA
     * @return the STAMP, or empty when no version of the document's source names the commit, or the
     *         document is no longer in the knowledge base
     */
    public static Optional<StampEntity<?>> commitStamp(PublicId anchor, String sha) {
        if (sha.isEmpty() || !PrimitiveData.get().hasPublicId(anchor)) {
            return Optional.empty();                                   // a removed document has no commits here
        }
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(PrimitiveData.nid(anchor), KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion version : source.versions()) {
                if (!version.canceled() && sha.equals(String.valueOf(version.fieldValues().get(1)))) {
                    return Optional.of(version.stamp());
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The time a commit's content is stored under: that of the version of the document's git source
     * that names the commit. It is git's time, or, for a commit git dates in the same second as an
     * earlier commit of the file, the time its place in the history gives it ({@link CommitTimes}),
     * so a read of the document as that commit left it asks for this time and not for git's.
     *
     * @param anchor   the document's anchor
     * @param revision the commit's SHA, or the start of it
     * @return the time, in epoch milliseconds; empty when no version of the document's source names
     *         the commit, or the document is not in the knowledge base
     */
    public static java.util.OptionalLong commitTime(PublicId anchor, String revision) {
        if (anchor == null || revision == null || revision.isBlank() || !PrimitiveData.get().hasPublicId(anchor)) {
            return java.util.OptionalLong.empty();
        }
        long time = Long.MIN_VALUE;
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(PrimitiveData.nid(anchor), KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion version : source.versions()) {
                if (version.canceled() || version.time() == Long.MAX_VALUE || version.fieldValues().size() < 2) {
                    continue;
                }
                String sha = String.valueOf(version.fieldValues().get(1));
                if (sha.startsWith(revision) || revision.startsWith(sha)) {
                    time = Math.max(time, version.time());
                }
            }
        }
        return time == Long.MIN_VALUE ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(time);
    }

    private static SemanticEntityVersion latest(SemanticEntity<SemanticEntityVersion> entity) {
        return latest(entity, false);
    }

    /**
     * The latest version, committed only or with an uncommitted one (which is latest) when {@code pending}.
     *
     * @param entity  an element of a stored document
     * @param pending whether an uncommitted version counts
     * @return the latest version, or null when it has none
     */
    public static SemanticEntityVersion latest(SemanticEntity<SemanticEntityVersion> entity, boolean pending) {
        if (entity.canceled()) {
            return null;
        }
        SemanticEntityVersion head = null;
        for (SemanticEntityVersion version : entity.versions()) {
            if (version.canceled() || (version.time() == Long.MAX_VALUE && !pending)) {
                continue;
            }
            if (head == null || version.time() > head.time()) {
                head = version;
            }
        }
        return head;
    }
}
