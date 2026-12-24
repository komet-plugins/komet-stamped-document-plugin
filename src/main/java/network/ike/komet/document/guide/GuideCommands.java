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
package network.ike.komet.document.guide;

import dev.ikm.komet.kview.controls.Toast;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.tinkar.common.alert.AlertObject;
import dev.ikm.tinkar.common.alert.AlertStreams;
import dev.ikm.tinkar.common.id.PublicId;
import javafx.scene.Node;
import javafx.stage.DirectoryChooser;
import network.ike.komet.document.DocumentCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.prefs.BackingStoreException;

/**
 * What the two commands of the HL7 guide share: the folder of a document's guide, which Komet
 * remembers for the document on this machine, and how a command says what it did.
 */
final class GuideCommands {

    private static final Logger LOG = LoggerFactory.getLogger(GuideCommands.class);

    /** The preferences node that has, for each document, the folder its guide was last written to. */
    private static final String PREFERENCES = "network.ike.komet.document.hl7Guide";

    /** The title of what the export says in Warnings and Errors. */
    static final String EXPORTED = "HL7 guide exported";

    /** The title of what it says there when nothing is written. */
    static final String NOT_EXPORTED = "HL7 guide not exported";

    /** The title of the summary of a check in Warnings and Errors. */
    static final String CHECKED = "HL7 guide checked";

    /** The title of what a check says there when the publisher gave no report. */
    static final String NOT_CHECKED = "HL7 guide not checked";

    private GuideCommands() {
    }

    /**
     * What a command needs of the card before it starts: a document, and no edit of it waiting.
     *
     * @param context where the command runs
     * @return the document's lines, or empty when the status line has said why the command does nothing
     */
    static Optional<GuideSources> ready(DocumentCommand.Context context) {
        Optional<DocumentCommand.Shown> shown = context.shown();
        Optional<GuideSources> sources = context.assembled();
        if (shown.isEmpty() || sources.isEmpty()) {
            context.status("Choose a document first.");
            return Optional.empty();
        }
        if (shown.get().pending()) {
            context.status("Save or discard the edit first: the guide is written from the document as last saved.");
            return Optional.empty();
        }
        return sources;
    }

    /**
     * Asks for the folder of the guide, starting in the folder last used for the document.
     *
     * @param context where the command runs
     * @param title   the title of the chooser
     * @return the folder, or empty when the person cancelled
     */
    static Optional<Path> ask(DocumentCommand.Context context, String title) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        context.shown().flatMap(shown -> remembered(shown.anchor())).filter(Files::isDirectory).map(Path::toFile).ifPresent(chooser::setInitialDirectory);
        File chosen = chooser.showDialog(context.window());
        return Optional.ofNullable(chosen).map(File::toPath);
    }

    /**
     * The folder a script names.
     *
     * @param answer the full path of the folder
     * @return the folder
     * @throws GuideNotDone when the answer is no full path
     */
    static Path given(String answer) {
        try {
            Path given = Path.of(answer == null ? "" : answer.strip());
            if (!given.isAbsolute()) {
                throw new GuideNotDone("Give the full path of the guide's folder.");
            }
            return given;
        } catch (InvalidPathException notAPath) {
            throw new GuideNotDone("\"" + answer + "\" is not the path of a folder.");
        }
    }

    /**
     * The folder a document's guide was last written to on this machine.
     *
     * @param document the document's anchor
     * @return the folder, or empty when the document has not been exported here
     */
    static Optional<Path> remembered(PublicId document) {
        try {
            return preferences().get(key(document)).filter(value -> !value.isBlank()).map(Path::of);
        } catch (RuntimeException noPreferences) {
            return Optional.empty();
        }
    }

    /**
     * Remembers the folder of a document's guide, by the document's UUID.
     *
     * @param document the document's anchor
     * @param folder   the folder
     */
    static void remember(PublicId document, Path folder) {
        try {
            KometPreferences preferences = preferences();
            preferences.put(key(document), folder.toString());
            preferences.flush();
        } catch (BackingStoreException | RuntimeException notKept) {
            LOG.info("The folder of the guide is not remembered: {}", notKept.getMessage());
        }
    }

    private static KometPreferences preferences() {
        return KometPreferencesImpl.getConfigurationRootPreferences().node(PREFERENCES);
    }

    private static String key(PublicId document) {
        return document.asUuidArray()[0].toString();
    }

    /**
     * Says what an export wrote: on the status line, and its messages as a list in Warnings and
     * Errors. Call on the JavaFX thread.
     *
     * @param context where the command ran
     * @param written what was written
     */
    static void exported(DocumentCommand.Context context, GuideExport.Written written) {
        if (!written.messages().isEmpty()) {
            AlertStreams.getRoot().dispatch(AlertObject.makeAdvisory(EXPORTED, written.title() + ", written to " + written.folder() + ". "
                    + (written.messages().size() == 1 ? "One place of the document was not written as the author wrote it:"
                    : written.messages().size() + " places of the document were not written as the author wrote them:")
                    + "\n" + String.join("\n", written.messages().stream().map(GuideCommands::place).toList())));
        }
        context.status(written.sentence());
    }

    /**
     * A place in a document as a person reads it: the file by its path among the guide's copies of
     * the documents, then the line in words. {@code ike-documents/anf/a.adoc:9} is
     * {@code anf/a.adoc, line 9}.
     *
     * @param message a message that starts with a file and a line, or is one
     * @return the message with its place in words
     */
    static String place(String message) {
        String text = message.startsWith(GuideExport.DOCUMENTS) ? message.substring(GuideExport.DOCUMENTS.length()) : message;
        return text.replaceFirst("^([^\\s:]+):(\\d+)", "$1, line $2");
    }

    /**
     * Says why a command did nothing: on the status line, in a toast, and in Warnings and Errors.
     * Call on the JavaFX thread.
     *
     * @param context where the command ran
     * @param title   the title in Warnings and Errors
     * @param failure the failure, whose message is the reason in words for the person
     */
    static void notDone(DocumentCommand.Context context, String title, Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && !(cause instanceof GuideNotDone)) {
            cause = cause.getCause();
        }
        String reason = cause.getMessage() == null || cause.getMessage().isBlank() ? cause.getClass().getSimpleName() : cause.getMessage();
        if (!(cause instanceof GuideNotDone)) {
            LOG.warn("A command of the HL7 guide failed", cause);
        }
        List<String> list = cause instanceof GuideNotDone notDone ? notDone.list() : List.of();
        context.status(reason);
        AlertStreams.getRoot().dispatch(AlertObject.makeAdvisory(title, list.isEmpty() ? reason : reason + "\n" + String.join("\n", list)));
        Node from = context.node();
        if (from != null && from.getScene() != null && from.getScene().getWindow() != null) {
            new Toast(from).show(Toast.Status.FAILURE, reason);
        }
    }
}
