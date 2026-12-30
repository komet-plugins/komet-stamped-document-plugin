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
import design.knowledge.stamp.adoc.git.AnnotationCommit;
import design.knowledge.stamp.adoc.model.Annotation;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import design.knowledge.stamp.adoc.model.AnnotationTarget;
import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.komet.terms.KometPattern;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.graph.EntityVertex;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.entity.transaction.StampedWriter;
import dev.ikm.tinkar.terms.EntityProxy;
import dev.ikm.tinkar.terms.State;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A commit that falls in the same second as the commit before it, on the same branch, for the same
 * document. Komet and its Assistant make commits themselves (an annotation, a judged match), so two
 * can fall in one second: two of one author, or one of the person and one of the Assistant.
 *
 * <p>Commit A writes a document and is materialized; commit B changes one line and is materialized;
 * then the document is materialized twice more with nothing new in git, as every later opening of
 * it does. Each time the store must read commit B's text, name commit B as the document's commit,
 * keep both commits, and write nothing that it already holds. The same steps with commit B one
 * second later are the control.
 *
 * <p>Git dates a commit in whole seconds and a STAMP's time has milliseconds, so the store gives
 * each further commit of one second a time one millisecond after the one before it
 * ({@link CommitTimes}). The other tests are of that rule: three commits in one second, each read
 * as it left the document; and a document that a build before the rule stored with both commits
 * at one time, which is rebuilt from git, or, where an edit is pending and it cannot be dropped,
 * has those commits written again, each at its own time. A comment and its retraction in one second
 * are of the rule too: the retraction is the later of the two, so the comment is withdrawn.
 *
 * <p>Each test has its own repository, file name, topic id and day, so that no test meets a STAMP
 * another test wrote.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SameSecondCommitIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String NOTE = """
            :topic-id: dev-%s

            = %s

            The first claim.
            %s
            """;
    private static final String WRITTEN = "The second claim.";
    private static final String REVISED = "The second claim, as revised.";
    private static final String REVISED_AGAIN = "The second claim, as revised twice.";
    /** The repository's own author, who makes commit A: no variable set. */
    private static final Map<String, String> RITA = Map.of();
    /** Another author and committer, as git's variables for one commit. */
    private static final Map<String, String> OTTO = Map.of("GIT_AUTHOR_NAME", "Otto Other", "GIT_AUTHOR_EMAIL", "otto@example.test",
            "GIT_COMMITTER_NAME", "Otto Other", "GIT_COMMITTER_EMAIL", "otto@example.test");

    @TempDir
    Path root;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
    }

    @AfterAll
    void teardownDatabase() {
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    @Test
    void aCommitInTheSameSecondAsTheOneBeforeItIsRead() throws Exception {
        theSecondCommitIsRead("same-second-commit", "2026-12-28T10:00:00Z", "2026-12-28T10:00:00Z", RITA);
    }

    @Test
    void aCommitByAnotherAuthorInTheSameSecondAsTheOneBeforeItIsRead() throws Exception {
        theSecondCommitIsRead("other-author-same-second", "2026-12-26T10:00:00Z", "2026-12-26T10:00:00Z", OTTO);
    }

    @Test
    void aCommitOneSecondAfterTheOneBeforeItIsRead() throws Exception {
        theSecondCommitIsRead("next-second-commit", "2026-12-29T10:00:00Z", "2026-12-29T10:00:01Z", RITA);
    }

    /** The older model, lines as prose elements under a concept, which a store without the vertex terms still gets. */
    @Test
    void aCommitInTheSameSecondAsTheOneBeforeItIsReadFromProseElements() throws Exception {
        System.setProperty(VertexMaterializer.MODEL_PROPERTY, "prose");
        try {
            theSecondCommitIsRead("same-second-prose-elements", "2026-12-18T10:00:00Z", "2026-12-18T10:00:00Z", RITA);
        } finally {
            System.clearProperty(VertexMaterializer.MODEL_PROPERTY);
        }
    }

    @Test
    void threeCommitsInOneSecondAreEachReadAsTheyLeftTheDocument() throws Exception {
        String name = "three-in-one-second";
        String when = "2026-12-24T10:00:00Z";
        long second = Instant.parse(when).toEpochMilli();
        Path dir = repository(name);
        Path file = dir.resolve(name + ".adoc");
        String a = commit(dir, file, NOTE.formatted(name, name, WRITTEN), when, "Write " + name, RITA);
        List<String> textOfA = Files.readAllLines(file);
        String b = commit(dir, file, NOTE.formatted(name, name, REVISED), when, "Revise " + name, RITA);
        List<String> textOfB = Files.readAllLines(file);
        String c = commit(dir, file, NOTE.formatted(name, name, REVISED_AGAIN), when, "Revise " + name + " again", RITA);
        List<String> textOfC = Files.readAllLines(file);

        // All three are in git before the document is first read, as when a repository is opened.
        GitDocumentMaterializer.Result all = GitDocumentMaterializer.materialize(dir, file);
        PublicId anchor = all.anchor();
        GitDocumentMaterializer.StoredDocument latest = GitDocumentMaterializer.load(anchor).orElseThrow();
        StringBuilder story = new StringBuilder("\n").append(name).append(": commits A, B and C at ").append(when).append('\n');
        tell(story, "1. commits A, B and C are materialized", all, latest, new LinkedHashMap<>());
        GitDocumentMaterializer.Result again = GitDocumentMaterializer.materialize(dir, file);

        assertAll(story.toString(),
                () -> assertEquals(3, all.commits(), "the three commits are written"),
                () -> assertEquals(textOfC, text(latest), "the document reads commit C's text"),
                () -> assertEquals(c, latest.commit(), "the document is at commit C"),
                () -> assertEquals(3, latest.manifestVersions(), "the store keeps the three commits"),
                () -> assertEquals(second, GitDocumentMaterializer.commitTime(anchor, a).orElseThrow(), "commit A has git's time"),
                () -> assertEquals(second + 1, GitDocumentMaterializer.commitTime(anchor, b).orElseThrow(), "commit B is a millisecond after A"),
                () -> assertEquals(second + 2, GitDocumentMaterializer.commitTime(anchor, c).orElseThrow(), "commit C is a millisecond after B"),
                () -> assertEquals(second + 1, GitDocumentMaterializer.commitTime(anchor, b.substring(0, 7)).orElseThrow(),
                        "a commit is found by the start of its SHA"),
                () -> assertEquals(textOfA, text(asOf(anchor, a)), "read at commit A's time, the document is as A left it"),
                () -> assertEquals(textOfB, text(asOf(anchor, b)), "read at commit B's time, the document is as B left it"),
                () -> assertEquals(textOfC, text(asOf(anchor, c)), "read at commit C's time, the document is as C left it"),
                () -> assertEquals(0, again.commits(), "materialized again, nothing is written"),
                () -> assertEquals("", again.note(), "and nothing is told"));
    }

    @Test
    void aDocumentStoredWithTwoCommitsAtOneTimeIsRebuiltFromGit() throws Exception {
        String name = "stored-at-one-time";
        String when = "2026-12-22T10:00:00Z";
        long second = Instant.parse(when).toEpochMilli();
        Path dir = repository(name);
        Path file = dir.resolve(name + ".adoc");
        String a = commit(dir, file, NOTE.formatted(name, name, WRITTEN), when, "Write " + name, RITA);
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        String b = commit(dir, file, NOTE.formatted(name, name, REVISED), when, "Revise " + name, RITA);
        List<String> textOfB = Files.readAllLines(file);
        storeAsBeforeTheRule(anchor, name + ".adoc", b);
        GitDocumentMaterializer.StoredDocument before = GitDocumentMaterializer.load(anchor).orElseThrow();

        GitDocumentMaterializer.Result rebuilt = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument read = GitDocumentMaterializer.load(rebuilt.anchor()).orElseThrow();
        StringBuilder story = new StringBuilder("\n").append(name).append(": commits A and B at ").append(when)
                .append(", stored as before the rule\n");
        tell(story, "1. materialized by this build", rebuilt, read, new LinkedHashMap<>());
        GitDocumentMaterializer.Result again = GitDocumentMaterializer.materialize(dir, file);

        assertAll(story.toString(),
                () -> assertEquals(b, before.commit(), "before: the store names commit B"),
                () -> assertEquals(1, before.manifestVersions(), "before: and commit B alone, at commit A's time"),
                () -> assertEquals(anchor, rebuilt.anchor(), "the document keeps its identity"),
                () -> assertTrue(rebuilt.note().startsWith("Rebuilt from git: it was stored before commits made in the same second"), rebuilt.note()),
                () -> assertEquals(2, rebuilt.commits(), "both commits are written"),
                () -> assertEquals(textOfB, text(read), "the document reads commit B's text"),
                () -> assertEquals(b, read.commit(), "the document is at commit B"),
                () -> assertEquals(2, read.manifestVersions(), "the store keeps both commits"),
                () -> assertEquals(second, GitDocumentMaterializer.commitTime(anchor, a).orElseThrow(), "commit A has git's time"),
                () -> assertEquals(second + 1, GitDocumentMaterializer.commitTime(anchor, b).orElseThrow(), "commit B is a millisecond after A"),
                () -> assertEquals(0, again.commits(), "materialized again, nothing is written"),
                () -> assertEquals("", again.note(), "and it is not rebuilt a second time"));
    }

    @Test
    void aDocumentStoredWithTwoCommitsAtOneTimeIsWrittenAgainWhenAnEditIsPending() throws Exception {
        String name = "stored-with-an-edit-pending";
        String when = "2026-12-20T10:00:00Z";
        long second = Instant.parse(when).toEpochMilli();
        Path dir = repository(name);
        Path file = dir.resolve(name + ".adoc");
        String a = commit(dir, file, NOTE.formatted(name, name, WRITTEN), when, "Write " + name, RITA);
        List<String> textOfA = Files.readAllLines(file);
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        String b = commit(dir, file, NOTE.formatted(name, name, REVISED), when, "Revise " + name, RITA);
        List<String> textOfB = Files.readAllLines(file);
        storeAsBeforeTheRule(anchor, name + ".adoc", b);
        // An edit in Komet that is not committed: the document cannot be dropped, so it is not rebuilt.
        DocumentEditor.editBlock(anchor, DocumentEditingIT.blockStartingWith(anchor, Block.Kind.PARAGRAPH, "The first claim."),
                "The first claim, as edited in Komet.\n" + WRITTEN + "\n", Coordinates.Edit.Default());

        GitDocumentMaterializer.Result written = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument read = GitDocumentMaterializer.load(anchor).orElseThrow();
        StringBuilder story = new StringBuilder("\n").append(name).append(": commits A and B at ").append(when)
                .append(", stored as before the rule, an edit pending\n");
        tell(story, "1. materialized by this build", written, read, new LinkedHashMap<>());
        boolean stillPending = DocumentEditor.pending(anchor).isPresent();
        GitDocumentMaterializer.Result again = GitDocumentMaterializer.materialize(dir, file);
        DocumentEditor.cancel(anchor);

        assertAll(story.toString(),
                () -> assertTrue(written.note().contains("it was not rebuilt from git: An edit of the document is pending in Komet"), written.note()),
                () -> assertTrue(written.note().endsWith("Those commits were written again, each at its own time."), written.note()),
                () -> assertEquals(2, written.commits(), "both commits are written again"),
                () -> assertTrue(stillPending, "the edit is still pending"),
                () -> assertEquals(textOfB, text(read), "the committed document reads commit B's text"),
                () -> assertEquals(b, read.commit(), "the document is at commit B"),
                () -> assertEquals(2, read.manifestVersions(), "the store keeps both commits"),
                () -> assertEquals(second, GitDocumentMaterializer.commitTime(anchor, a).orElseThrow(), "commit A has git's time"),
                () -> assertEquals(second + 1, GitDocumentMaterializer.commitTime(anchor, b).orElseThrow(), "commit B is a millisecond after A"),
                () -> assertEquals(textOfA, text(asOf(anchor, a)), "read at commit A's time, the document is as A left it"),
                () -> assertEquals(0, again.commits(), "materialized again, nothing is written"),
                () -> assertEquals("", again.note(), "and nothing is told a second time"));
    }

    /** A commit to the file, a comment on a line and the comment's retraction, all in one second by one author. */
    @Test
    void aRetractionInItsCommentsOwnSecondWithdrawsTheComment() throws Exception {
        String name = "retracted-in-its-second";
        String when = "2026-12-16T10:00:00Z";
        long second = Instant.parse(when).toEpochMilli();
        Path dir = repository(name);
        Path file = dir.resolve(name + ".adoc");
        String written = commit(dir, file, NOTE.formatted(name, name, WRITTEN), when, "Write " + name, RITA);
        Annotation comment = Annotation.of(AnnotationKind.COMMENT, LineRange.of(Path.of(name + ".adoc"), 5, 5, written, Files.readAllLines(file)));
        String commented = annotate(dir, comment, "Is it the first?", when);
        annotate(dir, Annotation.of(AnnotationKind.RETRACTION, new AnnotationTarget.Commit(commented)), "It is.", when);

        GitDocumentMaterializer.Result all = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredLine line = GitDocumentMaterializer.load(all.anchor()).orElseThrow().lines().get(4);
        GitDocumentMaterializer.Result again = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredLine after = GitDocumentMaterializer.load(all.anchor()).orElseThrow().lines().get(4);

        assertEquals("The first claim.", line.text(), "the line that was commented on");
        assertEquals(1, line.annotations().size(), "the comment is in the store");
        GitDocumentMaterializer.StoredAnnotation stored = line.annotations().getFirst();
        assertAll(
                () -> assertEquals(AnnotationKind.COMMENT, stored.kind()),
                () -> assertEquals(second + 1, stored.stamp().time(), "the comment is a millisecond after the commit to the file"),
                () -> assertTrue(stored.retracted(), "the comment is withdrawn"),
                () -> assertEquals(second + 2, stored.retractedBy().time(), "by the retraction, a millisecond after the comment"),
                () -> assertEquals(List.of(), line.inForce(), "so no annotation is in force on the line"),
                () -> assertEquals(0, again.commits(), "materialized again, nothing is written"),
                () -> assertEquals(List.of(), after.inForce(), "and the comment stays withdrawn"));
    }

    /** The document as a commit left it: read from the store at the time the commit is stored under. */
    private static GitDocumentMaterializer.StoredDocument asOf(PublicId anchor, String sha) {
        return GitDocumentMaterializer.load(anchor, false, GitDocumentMaterializer.commitTime(anchor, sha).orElseThrow()).orElseThrow();
    }

    /**
     * Leaves the store as a build before the rule left it when it materialized commit B in commit
     * A's second: B's record written under A's STAMP, where it takes the place of A's, so that the
     * document's git source names commit B alone, at commit A's time.
     *
     * @param anchor the document, materialized at commit A
     * @param path   the file's path in its repository
     * @param b      commit B
     */
    private static void storeAsBeforeTheRule(PublicId anchor, String path, String b) {
        SemanticEntity<SemanticEntityVersion> source = EntityService.get()
                .semanticsForComponentOfPattern(EntityService.get().nidForPublicId(anchor), KometPattern.GIT_SOURCE_PATTERN.nid())
                .toList().getFirst();
        StampEntity<?> ofA = source.versions().getFirst().stamp();
        try (StampedWriter writer = StampedWriter.open("as a build before the rule stored commit B", State.ACTIVE, ofA.time(),
                EntityProxy.Concept.make(ofA.authorNid()), EntityProxy.Concept.make(ofA.moduleNid()), EntityProxy.Concept.make(ofA.pathNid()))) {
            writer.semantic(source.publicId(), KometPattern.GIT_SOURCE_PATTERN.publicId(), anchor, path, b);
            writer.commit();
        }
    }

    /**
     * Commit A, materialize; commit B, materialize; then materialize twice more with nothing new.
     * What the store contains after each step is gathered first and judged at the end, so one run
     * tells everything that went wrong, under the story of the four steps.
     *
     * @param name         the repository's folder, the file's name and the end of its topic id
     * @param first        the author and committer time of commit A
     * @param second       the author and committer time of commit B
     * @param secondAuthor who makes commit B, as git's variables; commit A is the repository's own author's
     */
    private void theSecondCommitIsRead(String name, String first, String second, Map<String, String> secondAuthor) throws Exception {
        Path dir = repository(name);
        Path file = dir.resolve(name + ".adoc");
        StringBuilder story = new StringBuilder("\n").append(name).append(": commit A at ").append(first).append(", commit B at ").append(second).append('\n');
        Map<Long, String> stamps = new LinkedHashMap<>();

        String a = commit(dir, file, NOTE.formatted(name, name, WRITTEN), first, "Write " + name, RITA);
        List<String> textOfA = Files.readAllLines(file);
        GitDocumentMaterializer.Result afterA = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument readA = GitDocumentMaterializer.load(afterA.anchor()).orElseThrow();
        tell(story, "1. commit A (" + a.substring(0, 7) + ") is materialized", afterA, readA, stamps);

        String b = commit(dir, file, NOTE.formatted(name, name, REVISED), second, "Revise " + name, secondAuthor);
        List<String> textOfB = Files.readAllLines(file);
        GitDocumentMaterializer.Result afterB = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument readB = GitDocumentMaterializer.load(afterB.anchor()).orElseThrow();
        tell(story, "2. commit B (" + b.substring(0, 7) + ") is materialized", afterB, readB, stamps);

        GitDocumentMaterializer.Result third = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument readThird = GitDocumentMaterializer.load(third.anchor()).orElseThrow();
        tell(story, "3. materialized again, nothing new in git", third, readThird, stamps);

        GitDocumentMaterializer.Result fourth = GitDocumentMaterializer.materialize(dir, file);
        GitDocumentMaterializer.StoredDocument readFourth = GitDocumentMaterializer.load(fourth.anchor()).orElseThrow();
        tell(story, "4. materialized once more, nothing new in git", fourth, readFourth, stamps);

        assertAll(story.toString(),
                () -> assertEquals(1, afterA.commits(), "step 1 writes commit A"),
                () -> assertEquals(textOfA, text(readA), "step 1 reads commit A's text"),
                () -> assertEquals(1, afterB.commits(), "step 2 writes commit B, the one new commit"),
                () -> assertEquals(textOfB, text(readB), "step 2 reads commit B's text"),
                () -> assertEquals(b, readB.commit(), "step 2: the document is at commit B"),
                () -> assertEquals(2, readB.manifestVersions(), "step 2: the store keeps both commits that changed the file"),
                () -> assertEquals(0, third.commits(), "step 3 writes nothing: both commits are already in the store"),
                () -> assertEquals(textOfB, text(readThird), "step 3 still reads commit B's text"),
                () -> assertEquals(b, readThird.commit(), "step 3: the document is still at commit B"),
                () -> assertEquals(0, fourth.commits(), "step 4 writes nothing: both commits are already in the store"),
                () -> assertEquals(textOfB, text(readFourth), "step 4 still reads commit B's text"),
                () -> assertEquals(b, readFourth.commit(), "step 4: the document is still at commit B"));
    }

    private static List<String> text(GitDocumentMaterializer.StoredDocument stored) {
        return stored.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
    }

    /**
     * Adds a step to the story: what the run wrote, what the document reads, and every version the
     * store contains of the document's git source and of its vertices, each with its STAMP.
     */
    private static void tell(StringBuilder story, String step, GitDocumentMaterializer.Result result,
                             GitDocumentMaterializer.StoredDocument stored, Map<Long, String> stamps) {
        story.append(step).append(": ").append(result.commits()).append(" commit(s) written; the document reads commit ")
                .append(stored.commit().isEmpty() ? "(none)" : stored.commit().substring(0, 7)).append(", ")
                .append(stored.manifestVersions()).append(" git-source version(s), text ").append(text(stored)).append('\n');
        if (!result.note().isEmpty()) {
            story.append("     the run's note: ").append(result.note()).append('\n');
        }
        long rootNid = EntityService.get().nidForPublicId(result.anchor());
        for (SemanticEntity<SemanticEntityVersion> source : EntityService.get()
                .semanticsForComponentOfPattern(rootNid, KometPattern.GIT_SOURCE_PATTERN.nid()).toList()) {
            for (SemanticEntityVersion v : source.versions()) {
                story.append("     git source: commit ").append(String.valueOf(v.fieldValues().get(1)), 0, 7).append("  under ").append(stamp(v, stamps)).append('\n');
            }
        }
        if (!(EntityHandle.get(rootNid).entity().orElseThrow() instanceof SemanticEntity<?> rootVertex)) {
            return;                                              // the older model: its lines are not vertices of a pattern of the document's own
        }
        long patternNid = rootVertex.patternNid();
        List<SemanticEntityVersion> versions = Collections.synchronizedList(new ArrayList<>());
        EntityService.get().forEachSemanticOfPattern(patternNid, vertex -> vertex.versions().forEach(versions::add));
        List<String> rows = new ArrayList<>();
        for (SemanticEntityVersion v : versions) {
            if (v.fieldValues().get(0) instanceof EntityVertex value && !words(value).isEmpty()) {
                rows.add("     " + PrimitiveData.text(value.getMeaningNid()) + " \"" + words(value) + "\"  under " + stamp(v, stamps) + "\n");
            }
        }
        rows.stream().sorted().forEach(story::append);
    }

    /** The words a vertex carries: a line's source or a sentence's text; empty for a vertex with neither. */
    private static String words(EntityVertex vertex) {
        Object line = vertex.properties().get(KometConcept.LINE_SOURCE.nid());
        Object sentence = vertex.properties().get(KometConcept.SEGMENT_TEXT.nid());
        return line != null ? String.valueOf(line) : sentence != null ? String.valueOf(sentence) : "";
    }

    /** A version's STAMP, numbered in the order the story first met it, so two versions under one STAMP are seen to be. */
    private static String stamp(SemanticEntityVersion version, Map<Long, String> stamps) {
        String number = stamps.computeIfAbsent(version.stampNid(), nid -> "STAMP " + (stamps.size() + 1));
        return number + " (" + version.state() + ", " + Instant.ofEpochMilli(version.time()) + ")";
    }

    private Path repository(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "Rita Reviewer");
        git(dir, "config", "user.email", "rita@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        return dir;
    }

    /**
     * Writes the file and commits it with one time as both the author's and the committer's.
     *
     * @param author git's author and committer variables for this commit; none for the repository's own author
     * @return the commit's SHA
     */
    private static String commit(Path dir, Path file, String content, String when, String message, Map<String, String> author) throws Exception {
        Files.writeString(file, content);
        git(dir, "add", dir.relativize(file).toString());
        return committed(dir, when, author, "commit", "-q", "-m", message);
    }

    /**
     * Records an annotation as Komet does, in a commit that changes no file, by the repository's own author.
     *
     * @return the commit's SHA
     */
    private static String annotate(Path dir, Annotation annotation, String text, String when) throws Exception {
        return committed(dir, when, RITA, "commit", "-q", "--allow-empty", "-m",
                AnnotationCommit.subject(List.of(annotation)) + "\n\n" + text + "\n\n" + annotation.trailer());
    }

    /** Runs a git commit with one time as both the author's and the committer's, and returns its SHA. */
    private static String committed(Path dir, String when, Map<String, String> author, String... command) throws Exception {
        List<String> git = new ArrayList<>(List.of("git"));
        git.addAll(List.of(command));
        ProcessBuilder commit = new ProcessBuilder(git).directory(dir.toFile()).redirectErrorStream(true);
        commit.environment().put("GIT_AUTHOR_DATE", when);
        commit.environment().put("GIT_COMMITTER_DATE", when);
        commit.environment().putAll(author);
        Process p = commit.start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git commit failed: " + out);
        }
        return git(dir, "rev-parse", "HEAD");
    }

    private static String git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
        return out;
    }
}
