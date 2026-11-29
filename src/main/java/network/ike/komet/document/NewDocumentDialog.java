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

import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Window;

import java.util.Optional;

/**
 * Asks for the title of a new document kept only in this knowledge base, for New Document in the
 * Documents tray and in the card's More menu (decision 3 of {@code plan-2026-11-28-documents-kept-only-here},
 * settled by KEC on 2026-11-28).
 */
final class NewDocumentDialog {

    private NewDocumentDialog() {
    }

    /**
     * Asks for a title. Call on the JavaFX thread.
     *
     * @param owner the window the dialog belongs to, or null
     * @return the title, or empty when the person cancelled or gave none
     */
    static Optional<String> ask(Window owner) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("New Document");
        dialog.setHeaderText("Saved only in this knowledge base, not in a separate file.");
        dialog.setContentText("Title:");
        dialog.getDialogPane().setId("stampedDocumentNewDocumentDialog");
        dialog.getEditor().setId("stampedDocumentNewDocumentTitle");
        dialog.getEditor().setPrefColumnCount(32);
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.getDialogPane().lookupButton(ButtonType.OK).disableProperty().bind(dialog.getEditor().textProperty().isEmpty());
        return dialog.showAndWait().map(String::strip).filter(title -> !title.isEmpty());
    }
}
