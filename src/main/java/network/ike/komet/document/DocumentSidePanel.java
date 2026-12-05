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

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import network.ike.komet.document.DocumentLists.Entry;
import network.ike.komet.document.DocumentLists.Kind;

import java.util.List;
import java.util.Optional;

/**
 * The IKE Document card's side panel: one list at a time of the document's contents, figures,
 * tables, index or bookmarks, chosen at its top, each entry going to its place in whichever view
 * the card shows (KEC, 2026-12-04: "similar to how you can navigate PDF files from a header list
 * in a side panel"; "Yes, one side panel"). A filter field narrows the list shown; the entry for
 * what is being read is selected as the reader scrolls, and kept in sight. A click or Return
 * goes to an entry; selecting one by following the reader goes nowhere.
 */
final class DocumentSidePanel extends HBox {

    /** What the panel asks of the card. */
    interface Host {

        /** @return the entries of a list for the document shown; none when no document is shown */
        List<Entry> entries(Kind kind);

        /** @return whether a document is shown */
        default boolean documentShown() {
            return true;
        }

        /** Goes to an entry's place in the view shown. */
        void goTo(Entry entry);

        /** Goes to the next bookmark after what is being read, or the one before it. */
        void stepBookmark(boolean forward);

        /** Renames a bookmark, asking for its name. */
        void renameBookmark(DocumentBookmarks.Placed bookmark);

        /** Writes a local bookmark into the document, for every reader. */
        void shareBookmark(DocumentBookmarks.Placed bookmark);

        /** Moves a bookmark to the selected lines. */
        void moveBookmark(DocumentBookmarks.Placed bookmark);

        /** Removes a bookmark: a local one from the card, a shared one's anchor from the document. */
        void removeBookmark(DocumentBookmarks.Placed bookmark);

        /** @return whether lines are selected, where a gone bookmark can be moved to */
        boolean hasSelection();

        /** Remembers the list chosen. */
        void listChosen(Kind kind);

        /** Remembers the panel's width. */
        void widthChosen(double width);
    }

    /** The narrowest and widest the panel is drawn, as its edge is dragged. */
    static final double LEAST_WIDTH = 160;
    static final double MOST_WIDTH = 520;
    /** The panel's width until its reader chooses another. */
    static final double WIDTH = 260;

    private final Host host;
    /** Which list shows: one of five, as a segmented control, each segment an icon named by its tooltip. */
    private final SegmentedControl<Kind> chooser = new SegmentedControl<>(List.of(Kind.values()), Kind::label, DocumentSidePanel::describe,
            kind -> "stampedDocumentSideList" + kind.label(), DocumentSidePanel::icon);
    /** The name of the list shown, over it. */
    private final Label heading = new Label();
    private final TextField filter = new TextField();
    private final TreeView<Entry> tree = new TreeView<>();
    private final Label empty = new Label();
    private final HBox steps;
    private final VBox body;
    /** The entries of the list shown, before the filter. */
    private List<Entry> entries = List.of();
    /** The ordinal of the line being read, which the selection follows. */
    private int reading = -1;
    /** Whether the panel is selecting the entry being read: that selection goes nowhere. */
    private boolean following;

    DocumentSidePanel(Host host, Kind shown, double width) {
        this.host = host;
        setId("stampedDocumentSidePanel");
        getStyleClass().add("stamped-document-side-panel");
        chooser.setId("stampedDocumentSideList");
        chooser.select(shown == null ? Kind.CONTENTS : shown);
        chooser.valueProperty().addListener((obs, was, is) -> {
            if (is != null) {
                host.listChosen(is);
                refresh();
            }
        });
        heading.setId("stampedDocumentSideHeading");
        heading.setStyle("-fx-font-weight: bold;");
        Button previous = new Button("Previous bookmark");
        previous.setId("stampedDocumentPreviousBookmark");
        Icons.iconOnly(previous, "mdi2c-chevron-up", "Go to the bookmark before the selected line, or before what you are reading");
        previous.setOnAction(e -> host.stepBookmark(false));
        Button next = new Button("Next bookmark");
        next.setId("stampedDocumentNextBookmark");
        Icons.iconOnly(next, "mdi2c-chevron-down", "Go to the next bookmark after the selected line, or after what you are reading");
        next.setOnAction(e -> host.stepBookmark(true));
        Label stepsLabel = new Label("Previous and next bookmark");
        stepsLabel.setStyle("-fx-text-fill: #5f6b7a; -fx-font-size: 11px;");
        steps = new HBox(4, previous, next, stepsLabel);
        steps.setAlignment(Pos.CENTER_LEFT);
        filter.setId("stampedDocumentSideFilter");
        filter.setPromptText("Filter");
        filter.textProperty().addListener((obs, was, is) -> show());
        filter.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE && !filter.getText().isEmpty()) {
                filter.clear();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN) {
                tree.requestFocus();
                if (tree.getSelectionModel().isEmpty() && tree.getExpandedItemCount() > 0) {
                    tree.getSelectionModel().select(0);
                }
                e.consume();
            }
        });
        tree.setId("stampedDocumentSideTree");
        tree.setShowRoot(false);
        tree.setCellFactory(tv -> new EntryCell());
        tree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                TreeItem<Entry> item = tree.getSelectionModel().getSelectedItem();
                if (item != null && item.getValue() != null && item.getValue().goes()) {
                    host.goTo(item.getValue());
                }
                e.consume();
            }
        });
        empty.setId("stampedDocumentSideEmpty");
        empty.setWrapText(true);
        empty.setStyle("-fx-text-fill: #8a8782;");
        empty.setPadding(new Insets(8, 4, 8, 4));
        StackPane list = new StackPane(tree, empty);
        StackPane.setAlignment(empty, Pos.TOP_LEFT);
        VBox.setVgrow(list, Priority.ALWAYS);
        body = new VBox(6, chooser, heading, steps, filter, list);
        body.setPadding(new Insets(6, 4, 6, 6));
        HBox.setHgrow(body, Priority.ALWAYS);
        // the right edge is a handle: dragging it gives the panel another width, which the card remembers
        Region edge = new Region();
        edge.setId("stampedDocumentSideEdge");
        edge.setMinWidth(5);
        edge.setPrefWidth(5);
        edge.setMaxWidth(5);
        edge.setCursor(Cursor.H_RESIZE);
        edge.setStyle("-fx-border-color: transparent #d9d6d0 transparent transparent; -fx-border-width: 0 1 0 0;");
        double[] from = new double[2];
        edge.setOnMousePressed(e -> {
            from[0] = e.getScreenX();
            from[1] = getWidth();
            e.consume();
        });
        edge.setOnMouseDragged(e -> {
            setWidthTo(from[1] + e.getScreenX() - from[0]);
            e.consume();
        });
        edge.setOnMouseReleased(e -> host.widthChosen(getPrefWidth()));
        getChildren().setAll(body, edge);
        setWidthTo(width > 0 ? width : WIDTH);
        refresh();
    }

    private void setWidthTo(double width) {
        double w = Math.clamp(width, LEAST_WIDTH, MOST_WIDTH);
        setPrefWidth(w);
        setMinWidth(w);
        setMaxWidth(w);
    }

    /** @return the list shown */
    Kind shown() {
        return chooser.getValue();
    }

    /** Shows a list. */
    void choose(Kind kind) {
        chooser.select(kind);
    }

    private static String icon(Kind kind) {
        return switch (kind) {
            case CONTENTS -> "mdi2t-table-of-contents";
            case FIGURES -> "mdi2i-image-outline";
            case TABLES -> "mdi2t-table";
            case INDEX -> "mdi2s-sort-alphabetical-variant";
            case BOOKMARKS -> "mdi2b-bookmark-outline";
        };
    }

    private static String describe(Kind kind) {
        return switch (kind) {
            case CONTENTS -> "the document's headings";
            case FIGURES -> "the figures with titles, as the document numbers them";
            case TABLES -> "the tables with titles, as the document numbers them";
            case INDEX -> "the terms the document indexes, and the sections they stand in";
            case BOOKMARKS -> "your bookmarks, and those shared in the document";
        };
    }

    /** @return the tree, for tests */
    TreeView<Entry> tree() {
        return tree;
    }

    /** @return the filter field, for tests */
    TextField filter() {
        return filter;
    }

    /** Reads the list shown again: the document was read again, or its bookmarks changed. */
    void refresh() {
        entries = host.entries(chooser.getValue());
        show();
    }

    /**
     * Follows the reader: selects the entry for the line being read and keeps it in sight, going
     * nowhere.
     *
     * @param ordinal the ordinal of the line at the top of the view; -1 for none
     */
    void readingAt(int ordinal) {
        reading = ordinal;
        follow();
    }

    /** Draws the list shown through the filter, open as deep as its sections, or wholly while filtered. */
    private void show() {
        Kind kind = chooser.getValue();
        heading.setText(kind.label());
        steps.setVisible(kind == Kind.BOOKMARKS);
        steps.setManaged(kind == Kind.BOOKMARKS);
        List<Entry> kept = DocumentLists.filter(entries, filter.getText());
        boolean filtered = !filter.getText().isBlank();
        TreeItem<Entry> root = new TreeItem<>();
        for (Entry entry : kept) {
            root.getChildren().add(item(entry, 0, filtered, kind == Kind.CONTENTS));
        }
        tree.setRoot(root);
        boolean none = kept.isEmpty();
        empty.setText(!none ? "" : host.documentShown() ? emptyText(kind, filtered) : "No document is shown.");
        empty.setVisible(none);
        tree.setVisible(!none);
        follow();
    }

    /**
     * An entry's row and those beneath it: the contents open to their second level, as a book's
     * table of contents does, the index's terms closed over their sections; a filtered list open
     * throughout, so what holds the words is in sight.
     */
    private static TreeItem<Entry> item(Entry entry, int depth, boolean filtered, boolean contents) {
        TreeItem<Entry> item = new TreeItem<>(entry);
        for (Entry child : entry.children()) {
            item.getChildren().add(item(child, depth + 1, filtered, contents));
        }
        item.setExpanded(filtered || contents && depth < 1);
        return item;
    }

    private static String emptyText(Kind kind, boolean filtered) {
        if (filtered) {
            return "Nothing in this list holds those words.";
        }
        return switch (kind) {
            case CONTENTS -> "The document has no headings.";
            case FIGURES -> "The document has no figures with titles. A figure is listed once a .Title line names it.";
            case TABLES -> "The document has no tables with titles. A table is listed once a .Title line names it.";
            case INDEX -> "The document has no index terms. Write indexterm:[term] or ((term)) in its text to list one here.";
            case BOOKMARKS -> "No bookmarks yet. Right-click a line and choose Bookmark… to add one.";
        };
    }

    /** Selects the entry for the line being read, its sections opened, and scrolls the list to it when it is out of sight. */
    private void follow() {
        Optional<Entry> at = DocumentLists.reading(chooser.getValue(), DocumentLists.filter(entries, filter.getText()), reading);
        TreeItem<Entry> item = at.flatMap(entry -> find(tree.getRoot(), entry)).orElse(null);
        if (item == tree.getSelectionModel().getSelectedItem()) {
            return;
        }
        following = true;
        try {
            if (item == null) {
                tree.getSelectionModel().clearSelection();
                return;
            }
            for (TreeItem<Entry> up = item.getParent(); up != null; up = up.getParent()) {
                up.setExpanded(true);
            }
            tree.getSelectionModel().select(item);
            int row = tree.getRow(item);
            if (row >= 0 && !inSight(row)) {
                tree.scrollTo(Math.max(0, row - 2));
            }
        } finally {
            following = false;
        }
    }

    private static Optional<TreeItem<Entry>> find(TreeItem<Entry> under, Entry wanted) {
        if (under == null) {
            return Optional.empty();
        }
        for (TreeItem<Entry> child : under.getChildren()) {
            if (child.getValue() == wanted || child.getValue().equals(wanted)) {
                return Optional.of(child);
            }
            Optional<TreeItem<Entry>> deeper = find(child, wanted);
            if (deeper.isPresent()) {
                return deeper;
            }
        }
        return Optional.empty();
    }

    /** Whether a row is drawn in the list's viewport now. */
    private boolean inSight(int row) {
        if (tree.lookup(".virtual-flow") instanceof javafx.scene.control.skin.VirtualFlow<?> flow) {
            var first = flow.getFirstVisibleCell();
            var last = flow.getLastVisibleCell();
            return first != null && last != null && row > first.getIndex() && row < last.getIndex();
        }
        return false;
    }

    /** A row of the list: the entry's words, and its note beside them, quieter. */
    private final class EntryCell extends TreeCell<Entry> {

        EntryCell() {
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && !isEmpty() && getItem() != null && getItem().goes() && !following
                        && !onDisclosure(e.getTarget())) {
                    host.goTo(getItem());
                }
            });
        }

        @Override
        protected void updateItem(Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            setText(null);
            setGraphic(null);
            setContextMenu(null);
            setTooltip(null);
            if (empty || entry == null) {
                return;
            }
            Label words = new Label(entry.text());
            words.setMinWidth(0);
            words.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
            HBox row = new HBox(6, words);
            row.setAlignment(Pos.CENTER_LEFT);
            if (!entry.note().isEmpty()) {
                Label note = new Label(entry.note());
                note.setMinWidth(0);
                note.setStyle("-fx-text-fill: #8a8782; -fx-font-size: 11px;");
                row.getChildren().add(note);
            }
            DocumentBookmarks.Placed bookmark = entry.bookmark();
            if (bookmark != null) {
                Label mark = new Label();
                mark.setGraphic(Icons.of(bookmark.shared() ? "mdi2b-bookmark-multiple-outline" : "mdi2b-bookmark-outline"));
                row.getChildren().addFirst(mark);
                if (bookmark.gone()) {
                    words.setStyle("-fx-text-fill: #8a8782; -fx-font-style: italic;");
                }
                setContextMenu(bookmarkMenu(bookmark));
            }
            setTooltip(new Tooltip(entry.note().isEmpty() ? entry.text() : entry.text() + "\n" + entry.note()));
            setGraphic(row);
        }

        /** Whether a click landed on the row's arrow, which opens or closes the entry and goes nowhere. */
        private boolean onDisclosure(Object target) {
            for (javafx.scene.Node at = target instanceof javafx.scene.Node node ? node : null; at != null && at != this; at = at.getParent()) {
                if (at.getStyleClass().contains("tree-disclosure-node")) {
                    return true;
                }
            }
            return false;
        }

        private ContextMenu bookmarkMenu(DocumentBookmarks.Placed bookmark) {
            MenuItem rename = new MenuItem("Rename…");
            rename.setOnAction(e -> host.renameBookmark(bookmark));
            MenuItem share = new MenuItem("Share with every reader");
            share.setOnAction(e -> host.shareBookmark(bookmark));
            share.setVisible(!bookmark.shared());
            share.setDisable(bookmark.gone());
            MenuItem move = new MenuItem("Move to the selected lines");
            move.setOnAction(e -> host.moveBookmark(bookmark));
            move.setVisible(!bookmark.shared());
            MenuItem remove = new MenuItem(bookmark.shared() ? "Remove from the document…" : "Remove");
            remove.setOnAction(e -> host.removeBookmark(bookmark));
            ContextMenu menu = new ContextMenu(rename, share, move, new SeparatorMenuItem(), remove);
            menu.setOnShowing(e -> move.setDisable(!host.hasSelection()));
            return menu;
        }
    }
}
