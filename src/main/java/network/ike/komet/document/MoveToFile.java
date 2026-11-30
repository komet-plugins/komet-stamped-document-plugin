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

import design.knowledge.stamp.adoc.git.AnnotationCommit;
import design.knowledge.stamp.adoc.git.GitRepo;
import design.knowledge.stamp.adoc.model.Annotation;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import design.knowledge.stamp.adoc.model.AnnotationTarget;
import design.knowledge.stamp.adoc.model.KonceptRef;
import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.LongIdList;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.entity.StampEntity;
import dev.ikm.tinkar.terms.EntityFacade;
import dev.ikm.tinkar.terms.State;
import network.ike.foundation.ike.bindings.IkeConcept;
import network.ike.foundation.ike.bindings.IkePattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Move to File…: writes a document saved only in this knowledge base into a file, after which it is
 * a document saved in that file (decision 6 of {@code plan-2026-11-28-documents-kept-only-here},
 * settled by KEC on 2026-11-28).
 *
 * <p>In a git working tree each version of the document is a commit, at its time and by its author:
 * the lines a copy brought in, by who wrote them and when, then the version the document was made
 * with, then each save. A version an assistant saved has the assistant as author and the person as
 * committer, as {@link CommitAuthors#assistantsWork} names them (IKE-Network/ike-issues#1399).
 * The comments, affirmations and refutations written on it in the knowledge base become annotation
 * commits, each at its time and naming who made it, as the old narrations were moved on 2026-11-22;
 * a withdrawn one is followed by its retraction. In a folder without git the file is written once,
 * as one version, unless the person lets Komet make the folder a repository first; a document with
 * annotations is not moved there, since such a file keeps none.
 *
 * <p>The file's header names the document's identity ({@code :document-id:}), so the document read
 * from the file is the same document, with the same anchor, wherever the file is later moved. Once
 * everything is written, the copy saved here is removed, and opening the file reads it in again.
 */
final class MoveToFile {

    private static final Logger LOG = LoggerFactory.getLogger(MoveToFile.class);

    private static final int TIMEOUT_SECONDS = 60;

    /** An author concept's name, as git authors are seeded: the name, and the address in parentheses. */
    private static final Pattern NAMED = Pattern.compile("^(.*\\S)\\s+\\(([^()\\s]+@[^()\\s]+)\\)$");

    private MoveToFile() {
    }

    /**
     * What a move did.
     *
     * @param moved       whether the document is in the file now, and its copy here removed
     * @param file        the file
     * @param commits     the commits made of its versions, 0 in a folder without git
     * @param annotations the annotation commits made
     * @param report      what happened, in a sentence or two for the person
     */
    record Moved(boolean moved, Path file, int commits, int annotations, String report) { }

    /**
     * One version of the document, as a commit writes it.
     *
     * @param lines  its text
     * @param nids   the nid of each line
     * @param author who wrote it
     * @param time   when, in epoch milliseconds
     * @param stamp  the STAMP it stands for, 0 for the lines a copy brought in
     * @param what   what it was, for the commit's subject
     */
    record Version(List<String> lines, List<Long> nids, long author, long time, long stamp, String what) { }

    /**
     * One annotation written in the knowledge base, as an annotation commit writes it.
     *
     * @param id        its identity
     * @param kind      what it says
     * @param reviewed  the STAMP of the version it is of
     * @param lines     the lines it is on
     * @param text      its text
     * @param by        who made it
     * @param time      when
     * @param retracted when it was withdrawn, and by whom, when it was
     */
    record Note(UUID id, AnnotationKind kind, long reviewed, List<Long> lines, String text, long by, long time, Optional<long[]> retracted) { }

    // ── what the document holds ──────────────────────────────────────────────

    /**
     * The document's versions, oldest first: for a copy, the lines it brought in, one version for
     * each who and when, each holding the lines written by then; then the version it was made with;
     * then each save that changed its text.
     *
     * @param anchor the document's anchor
     * @return its versions
     */
    static List<Version> versions(PublicId anchor) {
        long rootNid = EntityService.get().nidForPublicId(anchor);
        SemanticEntity<SemanticEntityVersion> root = semantic(rootNid);
        SemanticEntityVersion first = null;
        for (SemanticEntityVersion version : root.versions()) {
            if (!version.uncommitted() && (first == null || version.time() < first.time())) {
                first = version;
            }
        }
        if (first == null) {
            return List.of();
        }
        long made = first.time();
        GitDocumentMaterializer.StoredDocument atMade = VertexReader.load(anchor, false, made).orElseThrow();
        List<Version> versions = new ArrayList<>();
        // the lines a copy brought in, each with the author and time it was written with
        Map<String, long[]> earlier = new LinkedHashMap<>();
        for (GitDocumentMaterializer.StoredLine line : atMade.lines()) {
            StampEntity<?> by = line.introduced();
            if (by != null && by.time() < made) {
                earlier.putIfAbsent(by.time() + ":" + by.authorNid(), new long[] {by.time(), by.authorNid()});
            }
        }
        List<long[]> groups = new ArrayList<>(earlier.values());
        groups.sort(Comparator.<long[]>comparingLong(g -> g[0]).thenComparingLong(g -> g[1]));
        for (int k = 0; k < groups.size(); k++) {
            List<String> lines = new ArrayList<>();
            List<Long> nids = new ArrayList<>();
            for (GitDocumentMaterializer.StoredLine line : atMade.lines()) {
                StampEntity<?> by = line.introduced();
                if (by != null && by.time() < made && order(groups, by) <= k) {
                    lines.add(line.text());
                    nids.add(line.nid());
                }
            }
            versions.add(new Version(lines, nids, groups.get(k)[1], groups.get(k)[0], 0, "lines written then, copied in"));
        }
        versions.add(new Version(texts(atMade), nids(atMade), first.stamp().authorNid(), made, first.stampNid(),
                groups.isEmpty() ? "made" : "copied into the knowledge base"));
        List<StampEntity<?>> saves = new ArrayList<>(DocumentEditor.versions(anchor));
        saves.sort(Comparator.comparingLong(StampEntity::time));
        for (StampEntity<?> save : saves) {
            if (save.time() <= made) {
                continue;
            }
            GitDocumentMaterializer.StoredDocument then = VertexReader.load(anchor, false, save.time()).orElse(null);
            if (then == null || texts(then).equals(versions.getLast().lines())) {
                continue;                                         // a save that left the text as it was
            }
            versions.add(new Version(texts(then), nids(then), save.authorNid(), save.time(), save.nid(), "saved"));
        }
        return versions;
    }

    private static int order(List<long[]> groups, StampEntity<?> by) {
        for (int k = 0; k < groups.size(); k++) {
            if (groups.get(k)[0] == by.time() && groups.get(k)[1] == by.authorNid()) {
                return k;
            }
        }
        return Integer.MAX_VALUE;
    }

    /**
     * The comments, affirmations and refutations written on the document in the knowledge base,
     * oldest first.
     *
     * @param anchor the document's anchor
     * @return them
     */
    static List<Note> notes(PublicId anchor) {
        List<Note> notes = new ArrayList<>();
        long rootNid = EntityService.get().nidForPublicId(anchor);
        EntityService.get().semanticsForComponentOfPattern(rootNid, IkePattern.ANNOTATION_PATTERN.nid())
                .filter(annotation -> annotation.publicId().asUuidArray()[0].version() == 4)      // written here, not read from a commit
                .forEach(annotation -> {
                    List<SemanticEntityVersion> versions = new ArrayList<>();
                    annotation.versions().forEach(version -> {
                        if (!version.uncommitted()) {
                            versions.add(version);
                        }
                    });
                    versions.sort(Comparator.comparingLong(SemanticEntityVersion::time));
                    if (versions.isEmpty() || versions.getFirst().state() != State.ACTIVE) {
                        return;
                    }
                    SemanticEntityVersion made = versions.getFirst();
                    Optional<AnnotationKind> kind = kindOf(made.fieldValues().get(0));
                    if (kind.isEmpty()) {
                        LOG.warn("An annotation of {} says something this build does not move; it stays in the knowledge base",
                                DocumentScopes.name(anchor));
                        return;
                    }
                    long reviewed = made.fieldValues().get(1) instanceof EntityFacade stamp ? stamp.nid() : 0;
                    List<Long> lines = new ArrayList<>();
                    if (made.fieldValues().get(2) instanceof LongIdList ids) {
                        ids.forEach(lines::add);
                    }
                    String text = made.fieldValues().size() > 3 ? String.valueOf(made.fieldValues().get(3)) : "";
                    Optional<long[]> retracted = versions.stream().skip(1).filter(v -> v.state() == State.INACTIVE).findFirst()
                            .map(v -> new long[] {v.time(), v.stamp().authorNid()});
                    notes.add(new Note(annotation.publicId().asUuidArray()[0], kind.get(), reviewed, lines, text,
                            made.stamp().authorNid(), made.time(), retracted));
                });
        notes.sort(Comparator.comparingLong(Note::time));
        return notes;
    }

    private static Optional<AnnotationKind> kindOf(Object field) {
        if (!(field instanceof EntityFacade concept)) {
            return Optional.empty();
        }
        for (AnnotationKind kind : AnnotationKind.values()) {
            if (kind != AnnotationKind.RETRACTION && StampedDocumentTerms.kind(kind).nid() == concept.nid()) {
                return Optional.of(kind);
            }
        }
        return Optional.empty();
    }

    // ── the move ─────────────────────────────────────────────────────────────

    /**
     * Moves a document saved only in this knowledge base into a file.
     *
     * @param anchor         the document's anchor
     * @param file           the new file
     * @param makeRepository whether to make a folder without git a repository first
     * @param authors        the person and the assistant, from the authors file; empty to commit under git's own
     * @param personNid      the person Komet opens as, whose versions are their own commits
     * @return what was done
     * @throws SharedDocuments.Refused why nothing was written
     * @throws IOException             when the file cannot be written or git cannot be run
     */
    static Moved move(PublicId anchor, Path file, boolean makeRepository, Optional<CommitAuthors> authors, long personNid) throws IOException {
        String title = KeptHereDocuments.title(anchor);
        if (!SharedDocuments.keptHereOnly(anchor)) {
            throw new SharedDocuments.Refused(title + " is not saved only in this knowledge base.");
        }
        if (DocumentEditor.pending(anchor).isPresent()) {
            throw new SharedDocuments.Refused("Save or discard the edit of " + title + " first: the file holds the document as saved.");
        }
        if (DocumentTrash.contains(anchor)) {
            throw new SharedDocuments.Refused(title + " is in the Trash. Put it back first.");
        }
        Path target = file.toAbsolutePath().normalize();
        if (Files.exists(target)) {
            throw new SharedDocuments.Refused(target.getFileName() + " exists already, and Komet does not write over it. Choose a new file.");
        }
        UUID identity = identity(anchor);
        List<Version> versions = versions(anchor);
        if (versions.isEmpty()) {
            throw new SharedDocuments.Refused("The knowledge base holds no saved version of " + title + ".");
        }
        List<Note> notes = notes(anchor);
        Path folder = target.getParent();
        Optional<Path> root = GitRepo.findRoot(folder);
        if (root.isEmpty() && !makeRepository && !notes.isEmpty()) {
            throw new SharedDocuments.Refused(title + " has " + count(notes.size(), "annotation") + ", and a file in a folder without git"
                    + " keeps none. Make the folder a repository to move them with it.");
        }
        Files.createDirectories(folder);
        if (root.isEmpty() && makeRepository) {
            Run init = git(folder, List.of("init", "--quiet"), Map.of());
            if (!init.ok()) {
                throw new SharedDocuments.Refused("Komet could not make " + folder + " a repository: " + init.output());
            }
            root = Optional.of(folder);
        }
        if (root.isEmpty()) {
            Files.write(target, DocumentIdentity.naming(versions.getLast().lines(), identity), StandardCharsets.UTF_8);
            String removed = removeHere(anchor, title);
            LOG.info("Moved {} to {}, in a folder without git, as one version", title, target);
            return new Moved(removed.isEmpty(), target, 0, 0, "Moved " + title + " to " + target.getFileName()
                    + ", in a folder without git, as one version." + (removed.isEmpty() ? "" : " " + removed));
        }
        return commit(anchor, title, identity, versions, notes, root.get(), target, authors, personNid);
    }

    /** Writes each version as a commit and each annotation as an annotation commit, in time order, then removes the copy here. */
    private static Moved commit(PublicId anchor, String title, UUID identity, List<Version> versions, List<Note> notes, Path root, Path target,
                                Optional<CommitAuthors> authors, long personNid) throws IOException {
        String path = root.relativize(target).toString().replace('\\', '/');
        Run staged = git(root, List.of("diff", "--cached", "--name-only"), Map.of());
        if (!staged.ok() || !staged.output().isBlank()) {
            throw new SharedDocuments.Refused(staged.ok()
                    ? "The repository has staged changes. Commit or unstage them first, so each commit holds only the document."
                    : staged.output());
        }
        // each version and each annotation, and each withdrawal, in time order; a version before what was made of it
        record Step(long time, int order, Version version, Note note, boolean retraction) { }
        List<Step> steps = new ArrayList<>();
        for (Version version : versions) {
            steps.add(new Step(version.time(), 0, version, null, false));
        }
        for (Note note : notes) {
            steps.add(new Step(note.time(), 1, null, note, false));
            note.retracted().ifPresent(r -> steps.add(new Step(r[0], 2, null, note, true)));
        }
        steps.sort(Comparator.comparingLong(Step::time).thenComparingInt(Step::order));
        boolean assistantNamed = authors.flatMap(CommitAuthors::assistant).isPresent();
        Map<Long, String> shaByStamp = new HashMap<>();
        Map<String, List<String>> contentBySha = new HashMap<>();
        Map<String, Version> versionBySha = new HashMap<>();
        Map<UUID, String> noteSha = new HashMap<>();
        long lastSecond = 0;
        int commits = 0;
        int annotated = 0;
        String head = null;
        boolean assistantAsPerson = false;
        for (Step step : steps) {
            long second = Math.max(step.time() / 1000, lastSecond + 1);    // git keeps seconds, and one second holds one commit of the file
            lastSecond = second;
            Map<String, String> variables = new HashMap<>();
            if (step.version() != null) {
                Version version = step.version();
                List<String> written = written(version, identity);
                Files.write(target, written, StandardCharsets.UTF_8);
                boolean assistant = version.author() == IkeConcept.KOMET_ASSISTANT.nid();
                assistantAsPerson |= assistant && !assistantNamed;
                variables.putAll(variables(version.author(), personNid, authors));
                variables.put("GIT_AUTHOR_DATE", ConversationFile.gitDate(second * 1000));
                String message = subject(title, version, commits + 1);
                DocumentCommit.Result result = commits == 0 ? DocumentCommit.first(root, path, message, variables)
                        : DocumentCommit.write(root, path, message, false, variables);
                if (!result.ok()) {
                    return stopped(target, title, commits, annotated, "Git refused version " + (commits + 1) + ": " + result.output());
                }
                commits++;
                head = result.sha();
                contentBySha.put(head, written);
                versionBySha.put(head, version);
                if (version.stamp() != 0) {
                    shaByStamp.put(version.stamp(), head);
                }
                continue;
            }
            Note note = step.note();
            long annotator = step.retraction() ? note.retracted().get()[1] : note.by();
            variables.putAll(variables(annotator, personNid, authors));    // git reads an annotation's author from its commit
            variables.put("GIT_AUTHOR_DATE", ConversationFile.gitDate(second * 1000));
            KonceptRef by = ref(annotator);
            Instant at = Instant.ofEpochMilli(step.retraction() ? note.retracted().get()[0] : note.time());
            List<Annotation> annotations = new ArrayList<>();
            if (step.retraction()) {
                String made = noteSha.get(note.id());
                if (made == null) {
                    continue;                                        // the annotation itself was not moved
                }
                annotations.add(new Annotation(AnnotationKind.RETRACTION.ref(), new AnnotationTarget.Commit(made), by, at, null));
            } else {
                String reviewed = reviewedSha(note, shaByStamp, versionBySha, head);
                if (reviewed == null) {
                    LOG.warn("An annotation of {} reviews no version that was moved; it is not moved", title);
                    continue;
                }
                List<String> content = contentBySha.get(reviewed);
                List<int[]> ranges = ranges(note.lines(), versionBySha.get(reviewed), identity);
                if (ranges.isEmpty()) {
                    LOG.warn("An annotation of {} is on lines its version does not hold; it is not moved", title);
                    continue;
                }
                for (int[] range : ranges) {
                    annotations.add(new Annotation(note.kind().ref(), LineRange.of(Path.of(path), range[0], range[1], reviewed, content),
                            by, at, ranges.size() == 1 ? note.id() : null));
                }
            }
            AnnotationCommit.Result result = DocumentCommit.annotate(root, annotations, step.retraction() ? "" : note.text(), false, variables);
            if (!result.ok()) {
                return stopped(target, title, commits, annotated, "Git refused an annotation: " + result.output());
            }
            if (!step.retraction()) {
                noteSha.put(note.id(), result.sha());
            }
            annotated++;
        }
        String removed = removeHere(anchor, title);
        LOG.info("Moved {} to {} as {} commit(s) and {} annotation commit(s)", title, target, commits, annotated);
        StringBuilder report = new StringBuilder("Moved ").append(title).append(" to ").append(target.getFileName()).append(" as ")
                .append(count(commits, "commit")).append(", each version at its time and by its author");
        if (annotated > 0) {
            report.append(", with ").append(count(annotated, "annotation commit"));
        }
        report.append('.');
        if (assistantAsPerson) {
            report.append(authors.isEmpty() ? " Komet found no authors file (~/.ike/authors.properties)" : " Your authors file names no assistant")
                    .append(", so the assistant's versions are committed as yours.");
        }
        if (!removed.isEmpty()) {
            report.append(' ').append(removed);
        }
        return new Moved(removed.isEmpty(), target, commits, annotated, report.toString());
    }

    /** What a move that git stopped part way leaves: the commits made, and the copy here kept. */
    private static Moved stopped(Path target, String title, int commits, int annotated, String why) {
        LOG.warn("Moving {} to {} stopped after {} commit(s): {}", title, target, commits, why);
        return new Moved(false, target, commits, annotated, why + " " + count(commits, "commit") + " of " + title + " were made in "
                + target.getFileName() + ", and the document is still saved here. Delete the file, and its commits, to move it again.");
    }

    /** The version's text as the file holds it: its header naming the document's identity. */
    static List<String> written(Version version, UUID identity) {
        List<String> lines = version.lines();
        boolean header = !lines.isEmpty() && (lines.getFirst().startsWith("= ") || lines.getFirst().startsWith(":"));
        return header || DocumentIdentity.entryLine(lines) >= 0 ? DocumentIdentity.naming(lines, identity) : lines;
    }

    /**
     * The 1-based line ranges, in the file as a version was committed, of an annotation's lines.
     *
     * @return the runs of neighbouring lines, each {from, to}; empty when the version holds none of them
     */
    static List<int[]> ranges(List<Long> lines, Version version, UUID identity) {
        List<String> written = written(version, identity);
        int inserted = written.size() - version.lines().size();
        int place = DocumentIdentity.entryLine(version.lines()) >= 0 || inserted == 0 ? Integer.MAX_VALUE
                : DocumentIdentity.entryPlace(version.lines());
        List<Integer> numbers = new ArrayList<>();
        for (long nid : lines) {
            int at = version.nids().indexOf(nid);
            if (at >= 0) {
                numbers.add(at + 1 + (at >= place ? inserted : 0));
            }
        }
        numbers.sort(Integer::compare);
        List<int[]> ranges = new ArrayList<>();
        for (int n : numbers) {
            if (!ranges.isEmpty() && ranges.getLast()[1] + 1 >= n) {
                ranges.getLast()[1] = Math.max(ranges.getLast()[1], n);
            } else {
                ranges.add(new int[] {n, n});
            }
        }
        return ranges;
    }

    /** The commit of the version an annotation was made on: the one its STAMP names, else the last one made before it. */
    private static String reviewedSha(Note note, Map<Long, String> shaByStamp, Map<String, Version> versionBySha, String head) {
        String sha = shaByStamp.get(note.reviewed());
        if (sha != null) {
            return sha;
        }
        String found = null;
        long best = Long.MIN_VALUE;
        for (Map.Entry<String, Version> e : versionBySha.entrySet()) {
            long time = e.getValue().time();
            if (time <= note.time() && time >= best) {
                best = time;
                found = e.getKey();
            }
        }
        return found != null ? found : head;
    }

    /** Removes the copy saved here, once the file holds the document; what went wrong, or empty. */
    private static String removeHere(PublicId anchor, String title) {
        try {
            DocumentScopes.delete(anchor);
            return "";
        } catch (RuntimeException kept) {
            LOG.warn("{} is in its file, but its copy here was not removed", title, kept);
            return "Its copy here could not be removed: " + kept.getMessage() + ".";
        }
    }

    // ── who a commit is by ───────────────────────────────────────────────────

    /**
     * The author and committer of a version's commit: the person's own, the assistant's under the
     * person, or the author whose lines a copy brought in, under the person.
     */
    private static Map<String, String> variables(long author, long personNid, Optional<CommitAuthors> authors) {
        if (author == IkeConcept.KOMET_ASSISTANT.nid()) {
            return authors.flatMap(CommitAuthors::assistant).isPresent() ? authors.get().assistantsWork() : personsOwn(authors);
        }
        if (author == personNid) {
            return personsOwn(authors);
        }
        Map<String, String> variables = new HashMap<>(committer(authors));
        String name = PrimitiveData.text(author);
        Matcher named = NAMED.matcher(name == null ? "" : name);
        variables.put(CommitAuthors.AUTHOR_NAME, named.matches() ? named.group(1) : name == null || name.isBlank() ? "Unknown" : name);
        variables.put(CommitAuthors.AUTHOR_EMAIL, named.matches() ? named.group(2) : "");
        return variables;
    }

    /** The person as author and committer, as the authors file names them; none for git's own. */
    private static Map<String, String> personsOwn(Optional<CommitAuthors> authors) {
        return authors.map(a -> Map.of(CommitAuthors.AUTHOR_NAME, a.person().name(), CommitAuthors.AUTHOR_EMAIL, a.person().email(),
                CommitAuthors.COMMITTER_NAME, a.person().name(), CommitAuthors.COMMITTER_EMAIL, a.person().email())).orElse(Map.of());
    }

    /** The person as committer, as the authors file names them; none for git's own. */
    private static Map<String, String> committer(Optional<CommitAuthors> authors) {
        return authors.map(a -> Map.of(CommitAuthors.COMMITTER_NAME, a.person().name(), CommitAuthors.COMMITTER_EMAIL, a.person().email()))
                .orElse(Map.of());
    }

    /** An annotator as an annotation trailer names it. */
    private static KonceptRef ref(long author) {
        return new KonceptRef(PrimitiveData.publicId(author).asUuidArray()[0], StampNames.name(Calculators.View.Default(), author));
    }

    /** A version's commit subject: the title, which version, and what it was; git records who wrote it. */
    private static String subject(String title, Version version, int ordinal) {
        String shortTitle = title.length() > 50 ? title.substring(0, 49) + "…" : title;
        return shortTitle + ", version " + ordinal + ": " + version.what();
    }

    /** The document's identity: the public id of its own module, the module its root vertex was first written under. */
    static UUID identity(PublicId anchor) {
        SemanticEntity<SemanticEntityVersion> root = semantic(EntityService.get().nidForPublicId(anchor));
        EntityVersion first = null;
        for (SemanticEntityVersion version : root.versions()) {
            if (first == null || version.time() < first.time()) {
                first = version;
            }
        }
        return PrimitiveData.publicId(first.stamp().moduleNid()).asUuidArray()[0];
    }

    @SuppressWarnings("unchecked")
    private static SemanticEntity<SemanticEntityVersion> semantic(long nid) {
        return (SemanticEntity<SemanticEntityVersion>) EntityHandle.get(nid).expectEntity();
    }

    private static List<String> texts(GitDocumentMaterializer.StoredDocument document) {
        return document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
    }

    private static List<Long> nids(GitDocumentMaterializer.StoredDocument document) {
        return document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
    }

    private static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    // ── git ──────────────────────────────────────────────────────────────────

    private record Run(int exit, String output) {
        boolean ok() {
            return exit == 0;
        }
    }

    private static Run git(Path directory, List<String> args, Map<String, String> variables) throws IOException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true);
        builder.environment().putAll(variables);
        Process process = builder.start();
        process.getOutputStream().close();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new Run(-1, "git " + args.getFirst() + " timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Run(-1, "interrupted");
        }
        return new Run(process.exitValue(), output);
    }
}
