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

import dev.ikm.komet.layout.storage.KlFileImportProvider;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import javafx.application.Platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * IKE Documents as a kind of file that <em>File › Import Dataset…</em> takes in: one {@code .adoc}
 * file, or the zip of a library of them (decision 7 of
 * {@code plan-2026-12-23-documents-as-an-artifact}, settled by KEC on 2026-12-23). What an import
 * does is {@link ImportedDocuments}; this is its place in the dialog.
 */
public final class DocumentFileImport implements KlFileImportProvider {

    /** Creates the provider; called by the service loader. */
    public DocumentFileImport() {
    }

    @Override
    public String kindName() {
        return "IKE Documents";
    }

    @Override
    public List<String> extensions() {
        return List.of(ImportedDocuments.ADOC);
    }

    @Override
    public boolean reads(Path file) {
        return ImportedDocuments.reads(file);
    }

    @Override
    public Reading read(Path file) throws IOException {
        String name = String.valueOf(file.getFileName());
        ImportedDocuments.Plan plan = ImportedDocuments.plan(name, ImportedDocuments.sources(file));
        return new Reading() {
            @Override
            public Optional<Outcome> refusal() {
                if (PrimitiveData.get().memoryOnly()) {
                    return Optional.of(new Outcome(false, ImportedDocuments.MEMORY_ONLY_BRIEF, ImportedDocuments.MEMORY_ONLY));
                }
                return ImportedDocuments.refusal(plan)
                        .map(reasons -> new Outcome(false, ImportedDocuments.refusalBrief(plan).orElse(reasons), reasons));
            }

            @Override
            public Optional<Question> question() {
                return ImportedDocuments.question(plan);
            }

            @Override
            public Outcome run(ViewCalculator view, EditCoordinate edit) {
                ImportedDocuments.Imported imported = ImportedDocuments.run(plan, view, edit);
                // the trays list the new documents, and a card that shows one that changed reads it again
                Platform.runLater(() -> {
                    StampedDocumentCard.sharedDataChanged();
                    DocumentNavigatorTray.keptChangedEverywhere();
                });
                return new Outcome(imported.complete(), ImportedDocuments.brief(imported), ImportedDocuments.report(imported));
            }
        };
    }
}
