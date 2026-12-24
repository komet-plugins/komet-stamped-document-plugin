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

import dev.ikm.tinkar.common.id.PublicId;
import javafx.application.Platform;
import network.ike.komet.document.DocumentCommand;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Export HL7 Guide…, in the More menu of the document card: writes the document the card shows as
 * the folder of an HL7 implementation guide, the form in which HL7 takes a specification to
 * ballot. Each topic of the document is a page of the guide, in XHTML, and the document itself is
 * in the folder beside the pages. {@link GuideExport} says what the folder contains.
 *
 * <p>The card's status line says in a sentence what was written. What the author should know of,
 * such as a cross reference to nothing, is a list in Warnings and Errors, each with its line. A
 * folder that is not written is said in a toast and in the same list.
 */
public final class ExportGuideCommand implements DocumentCommand {

    /** The id of the command's menu item. */
    public static final String ID = "stampedDocumentExportHl7Guide";

    /** Makes the command; a service loader does. */
    public ExportGuideCommand() {
    }

    @Override
    public Place place() {
        return Place.CARD;
    }

    @Override
    public String label() {
        return "Export HL7 Guide\u2026";
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String tooltip() {
        return "Write this document as the folder of an HL7 implementation guide: each topic as a page, and the document beside the pages."
                + " A file of the folder that someone changed is not replaced";
    }

    @Override
    public void run(Context context) {
        Optional<GuideSources> sources = GuideCommands.ready(context);
        if (sources.isEmpty()) {
            return;
        }
        Optional<Path> folder = GuideCommands.ask(context, "Export HL7 Guide");
        if (folder.isEmpty()) {
            context.status("Nothing was written.");
            return;
        }
        export(context, sources.get(), folder.get());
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
            GuideCommands.notDone(context, GuideCommands.NOT_EXPORTED, notGiven);
            return;
        }
        export(context, sources.get(), folder);
    }

    /** Writes the folder off the JavaFX thread, and says on it what was written. */
    private static void export(Context context, GuideSources sources, Path folder) {
        PublicId document = context.shown().orElseThrow().anchor();
        context.status("Writing the guide's folder \u2026");
        CompletableFuture.supplyAsync(() -> GuideExport.export(sources, folder)).whenComplete((written, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                GuideCommands.notDone(context, GuideCommands.NOT_EXPORTED, failure);
                return;
            }
            GuideCommands.remember(document, folder);
            GuideCommands.exported(context, written);
        }));
    }
}
