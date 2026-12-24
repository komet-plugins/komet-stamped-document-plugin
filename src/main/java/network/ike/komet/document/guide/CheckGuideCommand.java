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

import dev.ikm.tinkar.common.alert.AlertObject;
import dev.ikm.tinkar.common.alert.AlertStreams;
import dev.ikm.tinkar.common.id.PublicId;
import javafx.application.Platform;
import network.ike.komet.document.DocumentCommand;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Check HL7 Guide, in the More menu of the document card: writes the guide's folder from the
 * document the card shows, as {@link ExportGuideCommand} does, and runs HL7's publisher on it,
 * the program HL7's own build runs. Each error and each warning the publisher reports is an entry
 * of Warnings and Errors, with the line of the IKE Document it is about, and one more entry has
 * the counts and whether the guide passes.
 *
 * <p>The command asks for the folder only for a document whose guide has not been written on
 * this machine: afterwards the check goes to the folder of the last export.
 */
public final class CheckGuideCommand implements DocumentCommand {

    /** The id of the command's menu item. */
    public static final String ID = "stampedDocumentCheckHl7Guide";

    /** Makes the command; a service loader does. */
    public CheckGuideCommand() {
    }

    @Override
    public Place place() {
        return Place.CARD;
    }

    @Override
    public String label() {
        return "Check HL7 Guide";
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String tooltip() {
        return "Write this document's HL7 guide again and run HL7's publisher on it."
                + " Each error and warning is listed in Warnings and Errors, with the line of this document it is about";
    }

    @Override
    public void run(Context context) {
        Optional<GuideSources> sources = GuideCommands.ready(context);
        if (sources.isEmpty()) {
            return;
        }
        Optional<Path> folder = GuideCommands.remembered(context.shown().orElseThrow().anchor()).filter(Files::isDirectory)
                .or(() -> GuideCommands.ask(context, "Choose the Folder of the HL7 Guide"));
        if (folder.isEmpty()) {
            context.status("Nothing was checked.");
            return;
        }
        check(context, sources.get(), folder.get());
    }

    /**
     * {@inheritDoc}
     *
     * <p>The answer is the guide's folder.
     */
    @Override
    public void run(Context context, String answer) {
        Optional<GuideSources> sources = GuideCommands.ready(context);
        if (sources.isEmpty()) {
            return;
        }
        Path folder;
        try {
            folder = GuideCommands.given(answer);
        } catch (GuideNotDone notGiven) {
            GuideCommands.notDone(context, GuideCommands.NOT_CHECKED, notGiven);
            return;
        }
        check(context, sources.get(), folder);
    }

    /** Writes the folder and runs the publisher off the JavaFX thread, and says on it what was found. */
    private static void check(Context context, GuideSources sources, Path folder) {
        PublicId document = context.shown().orElseThrow().anchor();
        context.status("Writing the guide's folder \u2026");
        CompletableFuture.supplyAsync(() -> GuideExport.export(sources, folder)).whenComplete((written, notWritten) -> Platform.runLater(() -> {
            if (notWritten != null) {
                GuideCommands.notDone(context, GuideCommands.NOT_EXPORTED, notWritten);
                return;
            }
            GuideCommands.remember(document, folder);
            GuideCommands.exported(context, written);
            context.status("Running HL7's publisher on " + folder + " \u2026 A run takes from half a minute to a few minutes.");
            CompletableFuture.supplyAsync(() -> GuideCheck.check(folder)).whenComplete((found, notRun) -> Platform.runLater(() -> {
                if (notRun != null) {
                    GuideCommands.notDone(context, GuideCommands.NOT_CHECKED, notRun);
                    return;
                }
                report(context, found);
            }));
        }));
    }

    /**
     * Lists what the publisher reported in Warnings and Errors: an entry for each error and each
     * warning, with its line of the IKE Document, and an entry for the whole. Call on the JavaFX thread.
     *
     * @param context where the command ran
     * @param found   what the publisher reported
     */
    static void report(Context context, GuideCheck.Found found) {
        for (GuideCheck.Message message : found.messages()) {
            AlertStreams.getRoot().dispatch(AlertObject.makeAdvisory(title(message), description(message)));
        }
        AlertStreams.getRoot().dispatch(AlertObject.makeOutcome(found.passes(), GuideCommands.CHECKED, String.join("\n", found.summary())));
        context.status(found.sentence());
    }

    /**
     * The title of one message in Warnings and Errors. Komet lists it as a warning of its own, since
     * nothing of Komet's failed, so the title says which of the two the publisher called it.
     */
    static String title(GuideCheck.Message message) {
        return "HL7's publisher reports " + (message.level().equals("ERROR") ? "an error" : "a warning");
    }

    /** One message as Warnings and Errors shows it: what the publisher said, what it said it of, and the line of the document. */
    static String description(GuideCheck.Message message) {
        return message.text() + (message.about().isEmpty() ? "" : "\nReported for: " + message.about())
                + (message.source().isEmpty() ? "" : "\nIn the IKE Document: " + GuideCommands.place(message.source()));
    }
}
