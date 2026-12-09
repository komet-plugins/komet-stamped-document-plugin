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

import dev.ikm.komet.actions.KometActionResult;
import dev.ikm.komet.actions.KometActions;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import network.ike.docs.linebreak.DocumentForm;
import network.ike.docs.linebreak.ProseAuthority;
import network.ike.docs.linebreak.asciidoctor.AsciidoctorProse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Semantic line breaks in Komet (IKE-Network/ike-issues#1439): puts a document's prose in the one form, the form the
 * documentation build keeps its topics in, with the same engine and the same authority, so a document breaks the
 * same way in Komet and in the build. Each sentence starts a line, a line ends after every mark and before the words
 * the form names, and a piece still long breaks at a word; the render never changes.
 *
 * <p>The engine works on the document's lines; Komet holds a document as blocks of lines, each line with its own
 * identity and history. So each change the engine makes becomes an edit of the block that holds its lines, by the
 * starter set's {@code Edit document block} action, under the document's one pending edit: Save writes it to the file
 * and Discard takes it back, as with any edit. A sentence keeps its identity across the change, since sentences are
 * paired by their words.
 *
 * <p>Two gestures use it, as KEC set them on 2026-12-08: the card's Semantic Line Breaks commands, for the document
 * shown or for it and the files it includes; and Save, which, while {@link #onSave() the preference} is on (it is, until
 * the person turns it off), puts each file it writes in the form first, and no other file.
 */
public final class DocumentLineBreaks {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentLineBreaks.class);

    /** The preference node, in the knowledge base's configuration preferences. */
    static final String PREFERENCES = "network.ike.komet.document.lineBreaks";
    /** Whether Save puts each file it writes in the form; on unless the person turned it off. */
    static final String ON_SAVE = "onSave";

    /** Asciidoctor is started once, on first use, and serves every document after; one document at a time. */
    private static final Object AUTHORITY_LOCK = new Object();
    private static AsciidoctorProse asciidoctor;

    private DocumentLineBreaks() {
    }

    /**
     * What putting one document in the form did.
     *
     * @param anchor        the document
     * @param name          its name, for the status line
     * @param passages      the passages of prose the form was applied to
     * @param alreadyInForm of those, the ones already in the form
     * @param changed       the passages put in the form
     * @param leftAsTheyAre passages the engine or the authority left alone, or whose block could not be edited
     * @param refusal       why the document could not be edited at all, or empty
     */
    public record Outcome(PublicId anchor, String name, int passages, int alreadyInForm, int changed, int leftAsTheyAre,
                          Optional<String> refusal) {

        static Outcome refused(PublicId anchor, String why) {
            return new Outcome(anchor, DocumentScopes.name(anchor), 0, 0, 0, 0, Optional.of(why));
        }
    }

    /** @return whether Save puts each file it writes in the form first; true until the person turns it off */
    public static boolean onSave() {
        return preferences().getBoolean(ON_SAVE, true);
    }

    /**
     * Sets whether Save puts each file it writes in the form first.
     *
     * @param on whether it does
     */
    public static void setOnSave(boolean on) {
        KometPreferences preferences = preferences();
        preferences.putBoolean(ON_SAVE, on);
        try {
            preferences.flush();
        } catch (java.util.prefs.BackingStoreException e) {
            LOG.warn("Could not keep the line break preference", e);
        }
    }

    private static KometPreferences preferences() {
        return KometPreferencesImpl.getConfigurationRootPreferences().node(PREFERENCES);
    }

    /**
     * Puts a document's prose in the form, as edits of its blocks under the document's pending edit; off the FX
     * thread. A document whose pending edit is someone else's is not changed, as no edit is made on top of a change
     * nobody has settled.
     *
     * @param anchor the document anchor's id
     * @param view   the view the edits are made in
     * @param edit   the edit coordinate whose author makes them
     * @return what was done
     */
    public static Outcome apply(PublicId anchor, ViewCalculator view, EditCoordinate edit) {
        Optional<GitDocumentMaterializer.StoredDocument> loaded = GitDocumentMaterializer.load(anchor, true);
        if (loaded.isEmpty()) {
            return Outcome.refused(anchor, "the knowledge base holds no text for it");
        }
        GitDocumentMaterializer.StoredDocument document = loaded.get();
        List<String> lines = document.lines().stream().map(GitDocumentMaterializer.StoredLine::text).toList();
        DocumentForm.Result result;
        synchronized (AUTHORITY_LOCK) {
            result = DocumentForm.apply(lines, authority(folderOf(anchor)));
        }
        int leftAlone = result.unconfirmed() + result.refused() + result.givenBack();
        if (!result.changed()) {
            return new Outcome(anchor, DocumentScopes.name(anchor), result.passages(), result.alreadyInForm(), 0, leftAlone,
                    Optional.empty());
        }
        List<Long> manifest = document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
        Map<Long, Target> targets = new LinkedHashMap<>();
        int unplaced = 0;
        for (DocumentForm.Change change : result.changes()) {
            List<Long> changed = manifest.subList(change.first() - 1, change.last());
            Optional<Target> target = target(document, manifest, changed);
            if (target.isEmpty()) {
                unplaced++;
                continue;
            }
            targets.computeIfAbsent(target.get().block(), b -> target.get()).changes().add(change);
        }
        int changedPassages = 0;
        for (Target target : targets.values()) {
            String text = String.join("\n", target.text(document));
            KometActionResult done = KometActions.expect(KometConcept.EDIT_DOCUMENT_BLOCK)
                    .perform(EditDocumentBlock.input(target.block(), text), view, edit);
            if (!done.completed()) {
                if (changedPassages == 0) {
                    return Outcome.refused(anchor, done.message());   // refused before anything was written
                }
                LOG.warn("Semantic line breaks: block {} of {} not edited: {}", target.block(), anchor.idString(), done.message());
                unplaced += target.changes().size();
                continue;
            }
            changedPassages += target.changes().size();
        }
        return new Outcome(anchor, DocumentScopes.name(anchor), result.passages(), result.alreadyInForm(), changedPassages,
                leftAlone + unplaced, Optional.empty());
    }

    /**
     * The block whose edit lines hold a passage's lines one after another: the smallest of them, which is the
     * paragraph, list item or admonition itself.
     */
    static Optional<Target> target(GitDocumentMaterializer.StoredDocument document, List<Long> manifest, List<Long> passage) {
        Target best = null;
        for (GitDocumentMaterializer.StoredBlock block : document.blocks().values()) {
            List<Long> lines = DocumentEditor.textLines(document, block, manifest);
            if (lines == null || lines.isEmpty()) {
                lines = DocumentEditor.headingLines(document, block).orElse(null);
            }
            if (lines == null || lines.isEmpty()) {
                continue;
            }
            int at = lines.indexOf(passage.getFirst());
            if (at < 0 || at + passage.size() > lines.size() || !lines.subList(at, at + passage.size()).equals(passage)) {
                continue;
            }
            if (best == null || lines.size() < best.lines().size()) {
                best = new Target(block.nid(), List.copyOf(lines), new ArrayList<>());
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * A block to edit, its edit lines, and the passages in it the form changed.
     *
     * @param block   the block's nid
     * @param lines   its edit lines' nids, in order
     * @param changes the passages in it, in document order
     */
    record Target(long block, List<Long> lines, List<DocumentForm.Change> changes) {

        /** The block's new text: its lines with each passage put in the form. */
        List<String> text(GitDocumentMaterializer.StoredDocument document) {
            List<Long> manifest = document.lines().stream().map(GitDocumentMaterializer.StoredLine::nid).toList();
            List<String> text = new ArrayList<>(lines.stream().map(nid -> document.line(nid).orElseThrow().text()).toList());
            List<DocumentForm.Change> lastFirst = new ArrayList<>(changes);
            lastFirst.sort(Comparator.comparingInt(DocumentForm.Change::first).reversed());
            for (DocumentForm.Change change : lastFirst) {
                int at = lines.indexOf(manifest.get(change.first() - 1));
                text.subList(at, at + change.before().size()).clear();
                text.addAll(at, change.after());
            }
            return text;
        }
    }

    /** Asciidoctor as the authority, resolving includes from a document's own folder; started on first use. */
    private static ProseAuthority authority(Path folder) {
        if (asciidoctor == null) {
            asciidoctor = new AsciidoctorProse();
        }
        return asciidoctor.in(folder);
    }

    /**
     * The folder a document's file is in, from which Asciidoctor resolves its includes; for a document with no file, a
     * folder of its own with nothing in it.
     */
    private static Path folderOf(PublicId anchor) {
        Optional<Path> root = DocumentFiles.rootOf(anchor);
        Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
        if (root.isPresent() && path.isPresent()) {
            Path parent = root.get().resolve(path.get()).getParent();
            if (parent != null && Files.isDirectory(parent)) {
                return parent;
            }
        }
        synchronized (AUTHORITY_LOCK) {
            if (noFolder == null) {
                try {
                    noFolder = Files.createTempDirectory("komet-line-breaks");
                    noFolder.toFile().deleteOnExit();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            return noFolder;
        }
    }

    /** The empty folder that stands for the folder of a document with no file, made once. */
    private static Path noFolder;

    /**
     * The status line for what one or more documents' line breaks came to.
     *
     * @param outcomes what each document's came to
     * @return one sentence or a few
     */
    public static String report(List<Outcome> outcomes) {
        List<String> said = new ArrayList<>();
        int changed = 0;
        int already = 0;
        int left = 0;
        for (Outcome outcome : outcomes) {
            if (outcome.refusal().isPresent()) {
                said.add(outcome.name() + " was not changed: " + outcome.refusal().get());
                continue;
            }
            changed += outcome.changed();
            already += outcome.alreadyInForm();
            left += outcome.leftAsTheyAre();
        }
        long changedFiles = outcomes.stream().filter(o -> o.refusal().isEmpty() && o.changed() > 0).count();
        String files = outcomes.size() == 1 ? "" : " in " + outcomes.size() + " files";
        String changedIn = outcomes.size() == 1 ? ""
                : changedFiles == outcomes.size() ? files
                : " in " + changedFiles + " of " + outcomes.size() + " files";
        String summary = changed == 0
                ? "Semantic line breaks: the prose" + files + " is already in the form" + (already == 0 ? "" : " (" + passages(already) + ")")
                : "Semantic line breaks: " + passages(changed) + " put in the form" + changedIn + (already == 0 ? "" : ", " + already + " already in it");
        summary += left == 0 ? "." : "; " + passages(left) + " left as written, where the render would change or the text is not prose.";
        if (changed > 0) {
            summary += " Save writes them; Discard… takes them back.";
        }
        said.addFirst(summary);
        return String.join(" ", said);
    }

    /**
     * What Save says of the line breaks it made before writing: the passages it put in the form, and any file it could
     * not change.
     *
     * @param outcomes what each file's line breaks came to
     * @return a sentence or a few
     */
    public static String savedReport(List<Outcome> outcomes) {
        List<String> said = new ArrayList<>();
        int changed = outcomes.stream().filter(o -> o.refusal().isEmpty()).mapToInt(Outcome::changed).sum();
        if (changed > 0) {
            said.add("Semantic line breaks: " + passages(changed) + " put in the form before saving.");
        }
        outcomes.stream().filter(o -> o.refusal().isPresent())
                .forEach(o -> said.add("Line breaks of " + o.name() + " left as written: " + o.refusal().get()));
        return String.join(" ", said);
    }

    private static String passages(int count) {
        return count + (count == 1 ? " passage" : " passages");
    }
}
