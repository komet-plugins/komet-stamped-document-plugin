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

import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import javafx.scene.Node;
import javafx.stage.Window;

import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * A command that another plugin adds to the documents of Komet: one that starts a document, in the
 * journal's Documents tray, or one that acts on the document a card shows, in the card's More
 * menu. The plugin that knows what the command does provides this service; the document plugin
 * shows the command, says where the person is, and shows what the command made.
 *
 * <p>The first commands are the exchange of an IKE Document with a record of the NIH CDE
 * Repository, which the plugin with the questionnaire block provides.
 */
public interface DocumentCommand {

    /** Where a command is shown. */
    enum Place {
        /** In the Documents tray, with New Document: a command that starts a document. */
        TRAY,
        /** In the document card's More menu: a command on the document shown. */
        CARD
    }

    /**
     * The document a card shows.
     *
     * @param anchor  its anchor
     * @param lines   its lines as the card shows them
     * @param pending whether an edit of it is neither saved nor discarded
     */
    record Shown(PublicId anchor, List<String> lines, boolean pending) {
        /** Makes one; the lines are copied. */
        public Shown {
            lines = List.copyOf(lines);
        }
    }

    /** Where a command runs: the window, the person, and the document shown when the command is a card's. */
    interface Context {

        /** @return a node of the tray or the card, in the window the command was chosen in */
        Node node();

        /** @return that window, or null when the node is in none */
        Window window();

        /** @return the edit coordinate of the person */
        EditCoordinate edit();

        /** @return the document the card shows; empty in the tray, and on a card that shows none */
        Optional<Shown> shown();

        /**
         * The document the card shows with every document it includes, each as its lines, and what
         * each block that Komet draws is drawn as: for a command that writes the whole document
         * in another form. Call on the JavaFX thread.
         *
         * @return the documents; empty in the tray, and on a card that shows none
         */
        default Optional<network.ike.komet.document.guide.GuideSources> assembled() {
            return Optional.empty();
        }

        /**
         * Says a sentence to the person on the status line of the tray or the card. Call on the
         * JavaFX thread.
         *
         * @param sentence the sentence
         */
        void status(String sentence);

        /**
         * Shows a document of this knowledge base that the command made, or that it found here in
         * place of making another: the tray lists and selects it, and it is opened as it is, on the
         * card that shows it already when one does. Call on the JavaFX thread.
         *
         * @param anchor   the document's anchor
         * @param title    its title
         * @param sentence what was done, for the status line, where it stays
         */
        void made(PublicId anchor, String title, String sentence);
    }

    /** @return where the command is shown */
    Place place();

    /** @return its name in the menu, with an ellipsis when it asks before it acts */
    String label();

    /** @return the id of its menu item, for a test and for a script that drives Komet */
    String id();

    /** @return what it does, a sentence for its tooltip */
    String tooltip();

    /**
     * Whether a card offers the command for the document it shows. Asked on the JavaFX thread each
     * time the card's More menu opens, so it must be quick; a tray's command is always offered.
     *
     * @param shown the document the card shows
     * @return whether the command is in the menu
     */
    default boolean offered(Shown shown) {
        return true;
    }

    /**
     * Runs the command as a person chose it in the menu: it asks what it needs to know, and then
     * does what {@link #run(Context, String)} does with the answer. Called on the JavaFX thread;
     * work that takes time goes off it.
     *
     * @param context where it runs
     */
    void run(Context context);

    /**
     * Runs the command with the answer to what it would ask, so that it shows no dialog and no
     * file chooser: for a script that drives Komet, which can answer neither. Called on the JavaFX
     * thread; work that takes time goes off it.
     *
     * @param context where it runs
     * @param answer  what the command would ask for; a file or a folder is given by its full path
     */
    void run(Context context, String answer);

    /**
     * The commands that plugins provide for a place, in the order they are found.
     *
     * @param place the place
     * @return them
     */
    static List<DocumentCommand> provided(Place place) {
        return ServiceLoader.load(DocumentCommand.class, DocumentCommand.class.getClassLoader()).stream()
                .map(ServiceLoader.Provider::get).filter(command -> command.place() == place).toList();
    }

    /**
     * The command of an id that a plugin provides, for either place.
     *
     * @param id the id of its menu item
     * @return the command, or empty when no plugin provides one of that id
     */
    static Optional<DocumentCommand> provided(String id) {
        return ServiceLoader.load(DocumentCommand.class, DocumentCommand.class.getClassLoader()).stream()
                .map(ServiceLoader.Provider::get).filter(command -> command.id().equals(id)).findFirst();
    }
}
