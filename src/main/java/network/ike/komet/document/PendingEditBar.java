/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * The bar at the bottom of an IKE Document card while an edit made in Komet is not yet
 * committed: how many lines are edited and whether the file holds them, a field for the commit's
 * message, whether the commit is signed, Save, Commit, and Discard… at the far end. Save writes the
 * edit into the document's file without committing it (IKE-Network/ike-issues#1313). A mark over selected words is saved at once as an
 * uncommitted edit, so edits are pending often; the bar is where a person settles them, and it
 * is gone when nothing is pending, which leaves the card's toolbar to the document.
 *
 * <p>The message is one line and may be left empty: the commit then takes the draft the card
 * writes from what the edit changed. Enter in the field commits, as the button does.
 *
 * <p>After an edit was discarded, or a commit left part of one out, the bar offers Restore as
 * pending alone. The bar decides nothing: the card commits, discards and restores.
 */
final class PendingEditBar extends HBox {

    /** What the bar asks of its card. */
    interface Host {

        /**
         * Commits the pending edit.
         *
         * @param message the message typed, stripped; empty to take the card's draft
         * @param sign    whether to sign the commit
         */
        void commitPending(String message, boolean sign);

        /** Writes the pending edit into the document's file, without committing it. */
        void savePending();

        /** Asks whether to discard the pending edit, and discards it on a yes. */
        void discardPending();

        /** Brings a discarded edit back as pending. */
        void restorePending();

        /**
         * Remembers whether commits are signed.
         *
         * @param sign whether to sign
         */
        void setSignsCommits(boolean sign);
    }

    private final Label summary = new Label();
    private final TextField message = new TextField();
    private final CheckBox sign = new CheckBox("Sign");
    private final Button save = new Button("Save");
    private final Button commit = new Button("Commit");
    private final Button restore = new Button("Restore as pending");
    private final Button discard = new Button("Discard…");
    private final Region gap = new Region();
    private boolean showingSign;
    /** Whether the document can be committed: not one read from a folder without git, which Save keeps. */
    private boolean committable = true;

    /**
     * A bar for a card, hidden until {@link #show} finds an edit pending or one to restore.
     *
     * @param host the card
     */
    PendingEditBar(Host host) {
        super(8);
        setId("stampedDocumentPendingBar");
        getStyleClass().add("stamped-pending-bar");
        setAlignment(Pos.CENTER_LEFT);
        summary.setId("stampedDocumentEditedBadge");
        summary.getStyleClass().add("stamped-pending-summary");
        summary.setMinWidth(Region.USE_PREF_SIZE);
        message.setId("stampedDocumentCommitMessage");
        message.setPromptText("Message (optional)");
        message.setTooltip(new Tooltip("What the edit is for, in a line. Left empty, the commit names the document and lists what changed. Enter commits."));
        message.setMinWidth(60);
        message.setOnAction(e -> commit.fire());
        HBox.setHgrow(message, Priority.ALWAYS);
        sign.setId("stampedDocumentCommitSign");
        sign.setTooltip(new Tooltip("Sign the commit with your key, so that it can be shown to be yours. The choice is remembered, and your annotations follow it."));
        sign.setMinWidth(Region.USE_PREF_SIZE);
        sign.selectedProperty().addListener((obs, was, is) -> {
            if (!showingSign) {
                host.setSignsCommits(is);
            }
        });
        save.setId("stampedDocumentSave");
        save.getStyleClass().add("stamped-pending-quiet");
        save.setTooltip(new Tooltip(saveHint(true)));
        save.setMinWidth(Region.USE_PREF_SIZE);
        save.setOnAction(e -> host.savePending());
        commit.setId("stampedDocumentCommit");
        commit.getStyleClass().add("stamped-pending-commit");
        commit.setTooltip(new Tooltip("Write the document with your edits into its folder and record them there as your own git commit"));
        commit.setMinWidth(Region.USE_PREF_SIZE);
        commit.setOnAction(e -> host.commitPending(message.getText() == null ? "" : message.getText().strip(), sign.isSelected()));
        restore.setId("stampedDocumentRestore");
        restore.getStyleClass().add("stamped-pending-quiet");
        restore.setTooltip(new Tooltip(restoreHint(true)));
        restore.setMinWidth(Region.USE_PREF_SIZE);
        restore.setOnAction(e -> host.restorePending());
        discard.setId("stampedDocumentDiscard");
        discard.getStyleClass().add("stamped-pending-quiet");
        discard.setTooltip(new Tooltip(discardHint(true)));
        discard.setMinWidth(Region.USE_PREF_SIZE);
        discard.setOnAction(e -> host.discardPending());
        gap.setMinWidth(4);
        getChildren().addAll(summary, message, sign, save, commit, gap, restore, discard);
        show(false, false, 0, 0, false);
    }

    /**
     * Shows the bar for what is pending, or hides it when nothing is.
     *
     * @param pending    whether an edit is pending
     * @param restorable whether an edit that was discarded, or left out of a commit, can be restored
     * @param lines      the lines edited and not yet committed
     * @param documents  the documents the pending edits are in: the one opened and those it includes
     * @param saved      whether the files hold every pending edit
     */
    void show(boolean pending, boolean restorable, long lines, int documents, boolean saved) {
        summary.setText(pending ? summary(lines, documents, committable) + (saved ? ", saved" : "") : "An earlier edit can be restored");
        save.setDisable(saved);
        for (Region control : new Region[] {message, sign, save, commit, discard}) {
            boolean shows = pending && (committable || control == save || control == discard);
            control.setVisible(shows);
            control.setManaged(shows);
        }
        restore.setVisible(restorable);
        restore.setManaged(restorable);
        // With no message field to take the width, the gap puts Restore at the far end.
        HBox.setHgrow(gap, pending ? Priority.NEVER : Priority.ALWAYS);
        // An edit to restore asks for nothing, so its bar is plain; one that is pending is in the edited mark's amber.
        getStyleClass().remove("restore-only");
        if (!pending) {
            getStyleClass().add("restore-only");
        }
        commit.setTooltip(new Tooltip(documents > 1
                ? "Write the edited documents into their folder and record them there as your own git commits, one document to a commit. Each Commit records the next."
                : "Write the document with your edits into its folder and record them there as your own git commit"));
        setDisable(false);
        setVisible(pending || restorable);
        setManaged(pending || restorable);
    }

    /**
     * Shows whether commits are signed, without telling the card of a change.
     *
     * @param signed whether they are
     */
    void showSigned(boolean signed) {
        showingSign = true;
        try {
            sign.setSelected(signed);
        } finally {
            showingSign = false;
        }
    }

    /**
     * Whether the shown document can be committed: a document read from a folder without git, and
     * one kept in this knowledge base alone, have no Commit, message or signing, and Save keeps
     * their edit (IKE-Network/ike-issues#1313). The bar's words follow it: for such a document
     * they say save where a document in git has commit (IKE-Network/ike-issues#1502).
     *
     * @param can whether it can
     */
    void committable(boolean can) {
        committable = can;
        save.getTooltip().setText(saveHint(can));
        restore.getTooltip().setText(restoreHint(can));
        discard.getTooltip().setText(discardHint(can));
    }

    /**
     * What Save's tooltip says.
     *
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the tooltip
     */
    static String saveHint(boolean committable) {
        return committable
                ? "Write the document with your edits into its file, without committing them. Komet also saves every edited document when it quits."
                : "Save the document with your edits. Until you save, the edits are pending and Discard… takes them back.";
    }

    /**
     * What Restore as pending's tooltip says.
     *
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the tooltip
     */
    static String restoreHint(boolean committable) {
        return committable
                ? "Bring back the lines of an edit that was discarded, or that a commit left out, as a pending edit of the document as now committed"
                : "Bring back the lines of an edit that was discarded, or that a save left out, as a pending edit of the document as now saved";
    }

    /**
     * What Discard…'s tooltip says.
     *
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the tooltip
     */
    static String discardHint(boolean committable) {
        return committable
                ? "Discard the edits that are not committed, so the document reads as it was last committed. You are asked first."
                : "Discard the edits that are not saved, so the document reads as it was last saved. You are asked first.";
    }

    /** Empties the message, after its commit was made or another document was opened. */
    void clearMessage() {
        message.clear();
    }

    /** Puts the caret in the message field. */
    void focusMessage() {
        message.requestFocus();
    }

    /**
     * How much is edited, for the bar: "1 line edited", "12 lines edited in 2 documents". An edit
     * that only removed lines leaves none to count, and reads "Edit not committed", or "Edit not
     * saved" for a document Save keeps.
     *
     * @param lines       the lines edited and not yet committed
     * @param documents   the documents they are in
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the summary
     */
    static String summary(long lines, int documents, boolean committable) {
        if (lines <= 0) {
            return committable ? "Edit not committed" : "Edit not saved";
        }
        return lines + (lines == 1 ? " line edited" : " lines edited") + (documents > 1 ? " in " + documents + " documents" : "");
    }

    /**
     * The question asked before discarding, naming what will be lost: "Discard the 3 edited
     * lines?".
     *
     * @param lines       the lines edited and not yet committed
     * @param documents   the documents they are in
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the question
     */
    static String discardQuestion(long lines, int documents, boolean committable) {
        String what = lines <= 0 ? (committable ? "the edit that is not committed" : "the edit that is not saved")
                : lines == 1 ? "the 1 edited line" : "the " + lines + " edited lines";
        return "Discard " + what + (lines > 0 && documents > 1 ? " in " + documents + " documents" : "") + "?";
    }

    /**
     * What discarding does, said under the question. A document Save keeps was never committed,
     * and one kept in this knowledge base alone has no file, so its words name neither.
     *
     * @param documents   the documents the pending edits are in
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the consequence
     */
    static String discardConsequence(int documents, boolean committable) {
        String reads = committable
                ? (documents > 1 ? "The documents and their files" : "The document and its file") + " will read as last committed. "
                : (documents > 1 ? "The documents" : "The document") + " will read as last saved. ";
        return reads + "Restore as pending brings the discarded edit back.";
    }

    /**
     * What the status line says once a discarded edit is restored as pending.
     *
     * @param restored    the blocks whose edit was restored
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the report; empty when nothing was restored
     */
    static String restored(int restored, boolean committable) {
        if (restored == 0) {
            return "";
        }
        return "Restored the edit of " + restored + " block(s) as pending over " + (committable
                ? "the latest commit; check the edited lines against what the commit changed, then choose Commit or Discard… in the bar above."
                : "the document as last saved; check the edited lines against what was saved since, then choose Save or Discard… in the bar above.");
    }

    /**
     * What the status line says when Restore as pending finds no edit to bring back.
     *
     * @param committable whether the document's edit is recorded by a git commit; false when Save alone keeps it
     * @return the report
     */
    static String nothingToRestore(boolean committable) {
        return "Nothing to restore: no discarded edit of this document differs from what is " + (committable ? "committed." : "saved.");
    }

    /**
     * What the status line says once an edit is discarded.
     *
     * @param lines the edited lines that were discarded
     * @return the report
     */
    static String discarded(long lines) {
        return lines <= 0 ? "Discarded the edit. Restore as pending brings it back."
                : lines == 1 ? "Discarded 1 edited line. Restore as pending brings it back."
                : "Discarded " + lines + " edited lines. Restore as pending brings them back.";
    }

    /**
     * The message a commit is made with: what was typed, or the card's draft when nothing was.
     *
     * @param typed the message typed, which may be blank or {@code null}
     * @param draft the draft, written from what the edit changed
     * @return the message
     */
    static String messageOr(String typed, String draft) {
        return typed == null || typed.isBlank() ? draft : typed.strip() + "\n";
    }
}
