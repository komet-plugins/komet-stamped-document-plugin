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

import design.knowledge.stamp.adoc.git.GitRepo;
import dev.ikm.komet.layout.body.OpenJournalBodyEvent;
import dev.ikm.komet.layout.tray.KlSidebarTray;
import dev.ikm.komet.layout_engine.host.MakeCardWindowEvent;
import dev.ikm.komet.layout_engine.window.RevealWindowEvent;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.events.EvtBusFactory;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import network.ike.komet.document.surface.ReadingMeasure;
import network.ike.komet.document.MarkdownEditPane;
import network.ike.komet.document.surface.MarkdownRichText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The journal's Documents tray: a drop-down of the repository's branches over the folders of
 * {@link DocumentLibrary} as a tree, over a detail of what is selected with a preview of a
 * document's opening, and Open in Journal, which shows a document on a card of this journal. A
 * document that lives elsewhere joins the tree as its repository's folder when its card asks to
 * be shown here. The drop-down speaks for the repository holding the selection, and every card
 * on that repository follows a switch. The detail is read-only rich text, so it can be selected
 * and copied.
 */
final class DocumentNavigatorTray implements KlSidebarTray {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentNavigatorTray.class);

    /** The sidebar toggle's id, which a card selects to bring this tray out. */
    static final String TOGGLE_ID = "stampedDocumentNavigatorToggle";

    private static final String TRAY_ID = "stampedDocumentNavigatorTray";

    /** The most height a card opened from here asks for, so a long document opens tall enough to read. */
    private static final double OPENED_HEIGHT = 900;

    private final UUID journalTopic;
    private final VBox root = new VBox();
    private final TreeItem<Path> tops = new TreeItem<>();
    private final TreeView<Path> tree = new TreeView<>(tops);
    private final Set<Path> elsewhere = new LinkedHashSet<>();
    private final MarkdownEditPane detail;
    private final Label status = new Label();
    private final Button open = button("Open in Journal", "stampedDocumentNavigatorOpen", "Show the document on a card in this journal");
    private final Button openOwn = button("Open in Own Journal", "stampedDocumentNavigatorOpenOwn",
            "Show the document in a journal of its own, which it fills; this journal becomes its partner, where what is opened from the document is placed");
    private final Button finder = button("Show in Finder", "stampedDocumentNavigatorFinder", "Show the file or folder in the Finder");
    private final Button newDocument = button("New Document", "stampedDocumentNavigatorNewDocument",
            "Start a document saved only in this knowledge base, not in a separate file");
    private final VBox emptyState = new VBox();
    private final ComboBox<String> branch = new ComboBox<>();
    private final Button newBranch = button("New…", "stampedDocumentNavigatorNewBranch", "Start a new branch from HEAD; no file changes");
    private final TextField newBranchName = new TextField();
    private final HBox branchRow = new HBox(6, branch, newBranch);
    /** The repository the drop-down speaks for, once read. */
    private Path branchRoot;
    private GitOperations.Branches branches;
    /** Set while the drop-down is filled, so that filling it is not taken for a choice. */
    private boolean fillingBranches;
    /** The journal's view, which names the person signed in; null until the journal gives it. */
    private dev.ikm.komet.framework.view.ObservableView view;
    /** Advanced at each selection; a detail read for an older one is dropped. */
    private int reading;
    /** Advanced at each reading of the branches; an older one is dropped. */
    private int readingBranches;
    /** Advanced at each reading of the documents kept only here; an older one is dropped. */
    private int readingKept;
    /** The document kept only here to select once the group is read again, or null. */
    private PublicId selectKept;

    @Override
    public void view(dev.ikm.komet.framework.view.ObservableView view) {
        this.view = view;
    }

    DocumentNavigatorTray(UUID journalTopic) {
        this.journalTopic = journalTopic;
        root.setId(TRAY_ID);
        root.getProperties().put(DocumentNavigatorTray.class, this);
        root.getStyleClass().addAll("unpublished-changes-container", "trash-container");
        root.setPrefWidth(372);

        Label title = new Label("Documents");
        title.getStyleClass().add("title-label");
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        newDocument.setOnAction(e -> newDocument());
        HBox titleRow = new HBox(6, title, titleSpacer, newDocument);
        // the commands that other plugins add, each of which starts a document its own way
        List<DocumentCommand> commands = DocumentCommand.provided(DocumentCommand.Place.TRAY);
        if (!commands.isEmpty()) {
            MenuButton more = new MenuButton("More");
            more.setId("stampedDocumentNavigatorMore");
            Icons.iconOnly(more, "mdi2d-dots-horizontal", "Other ways to start a document");
            more.getStyleClass().add("discard-all-button");
            for (DocumentCommand command : commands) {
                MenuItem item = new MenuItem(command.label());
                item.setId(command.id());
                item.setOnAction(e -> command.run(commandContext()));
                more.getItems().add(item);
            }
            titleRow.getChildren().add(more);
        }
        titleRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        titleRow.getStyleClass().add("title-row");
        Label subtitle = new Label("IKE documents in " + DocumentLibrary.shownRoot());
        subtitle.getStyleClass().add("subtitle-label");
        subtitle.setWrapText(true);
        branch.setId("stampedDocumentNavigatorBranch");
        branch.setMaxWidth(Double.MAX_VALUE);
        branch.setPromptText("No branch");
        branch.setTooltip(new Tooltip("The branch of this repository. Choosing another switches the working tree, and open documents follow"));
        branch.setOnAction(e -> chooseBranch());
        HBox.setHgrow(branch, Priority.ALWAYS);
        newBranch.setOnAction(e -> askNewBranch(true));
        newBranchName.setId("stampedDocumentNavigatorNewBranchName");
        newBranchName.setPromptText("The new branch's name");
        newBranchName.setOnAction(e -> createBranch());
        newBranchName.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                askNewBranch(false);
            }
        });
        askNewBranch(false);
        branchRow.setPadding(new Insets(6, 0, 0, 0));
        VBox header = new VBox(titleRow, subtitle, branchRow, newBranchName);
        header.getStyleClass().add("header");

        tree.setId("stampedDocumentNavigatorTree");
        tree.setShowRoot(false);
        tree.setCellFactory(view -> new EntryCell());
        tree.getSelectionModel().selectedItemProperty().addListener((obs, was, is) -> selectItem(is));
        tree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                openSelected();
            }
        });
        detail = new MarkdownEditPane("", false,
                markdown -> new MarkdownRichText(Calculators.View.Default(), MarkdownRichText.DEFAULT_BASE).renderMarkdown(markdown));
        detail.setId("stampedDocumentNavigatorDetail");
        SplitPane split = new SplitPane(tree, detail);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.38);

        Label emptyTitle = new Label("No documents yet");
        emptyTitle.getStyleClass().add("empty-title");
        Label emptyText = new Label(DocumentLibrary.shownRoot() + " is one git repository for your IKE documents, "
                + "outside the synced tree. Create it here; nothing is committed until you add a document.");
        emptyText.getStyleClass().add("empty-text");
        emptyText.setWrapText(true);
        Button create = button("Create " + DocumentLibrary.shownRoot(), "stampedDocumentNavigatorCreate", "Make the folder and its repository, through your own git");
        create.setOnAction(e -> createLibrary());
        emptyState.getChildren().addAll(emptyTitle, emptyText, create);
        emptyState.getStyleClass().add("empty-state");
        StackPane area = new StackPane(split, emptyState);
        area.getStyleClass().add("changes-area");
        VBox.setVgrow(area, Priority.ALWAYS);

        open.setDisable(true);
        open.setOnAction(e -> openSelected());
        openOwn.setDisable(true);
        openOwn.setOnAction(e -> openSelectedInOwnJournal());
        finder.setDisable(true);
        finder.setOnAction(e -> selected().ifPresent(DocumentNavigatorTray::showInFinder));
        Button refresh = button("Refresh", "stampedDocumentNavigatorRefresh", "Read the folders again");
        refresh.setOnAction(e -> shown());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        // Two rows: the tray is too narrow for the four in one.
        HBox opens = new HBox(open, openOwn);
        opens.getStyleClass().add("footer-buttons");
        HBox buttons = new HBox(finder, spacer, refresh);
        buttons.getStyleClass().add("footer-buttons");
        status.getStyleClass().add("subtitle-label");
        status.setWrapText(true);
        status.setMinHeight(Region.USE_PREF_SIZE);
        VBox footer = new VBox(opens, buttons, status);
        footer.getStyleClass().add("footer");

        root.getChildren().addAll(header, area, footer);
        // The tray takes kview's look from the journal window it sits in: kview's sheet is in
        // kview's module, where a class of this plugin cannot find it.
        shown();
        TRAYS.add(new java.lang.ref.WeakReference<>(this));
        // Once the journal around the tray is up, its cards can be made.
        PauseTransition settle = new PauseTransition(Duration.seconds(1));
        settle.setOnFinished(_ -> reopenUnsaved());
        settle.play();
    }

    /** Every tray made, so each can read the documents kept only here again when they change. */
    private static final List<java.lang.ref.WeakReference<DocumentNavigatorTray>> TRAYS = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        // the group follows the Trash: a document moved there leaves it, and one put back returns
        DocumentTrash.onChange(() -> Platform.runLater(DocumentNavigatorTray::keptChangedEverywhere));
    }

    /** Has every tray read the documents kept only here again, as after an import. Call on the JavaFX thread. */
    static void keptChangedEverywhere() {
        TRAYS.removeIf(ref -> ref.get() == null);
        TRAYS.forEach(ref -> {
            DocumentNavigatorTray tray = ref.get();
            if (tray != null) {
                tray.readKept();
            }
        });
    }

    /** The documents a tray has reopened for their unsaved edits, so two journal windows do not both. */
    private static final java.util.Set<dev.ikm.tinkar.common.id.PublicId> REOPENED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Opens a card in this journal for each document Komet kept when the knowledge base opened
     * because it holds an edit its file does not, which a crash leaves (IKE-Network/ike-issues#1313):
     * the card asks whether to save the edit or discard it. Each is opened once, by the first tray.
     */
    private void reopenUnsaved() {
        for (dev.ikm.tinkar.common.id.PublicId anchor : DocumentScopes.keptUnsaved()) {
            Optional<Path> folder = DocumentFiles.rootOf(anchor);
            Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
            if (folder.isPresent() && path.isPresent() && Files.isRegularFile(folder.get().resolve(path.get())) && REOPENED.add(anchor)) {
                open(folder.get().resolve(path.get()));
            }
        }
    }

    @Override
    public Pane fxObject() {
        return root;
    }

    /** Reads the folders again, keeping what was selected. */
    @Override
    public void shown() {
        Optional<Path> kept = selected();
        List<TreeItem<Path>> read = new ArrayList<>();
        if (Files.isDirectory(DocumentLibrary.root())) {
            read.add(new Entry(DocumentLibrary.root()));
        }
        elsewhere.stream().filter(Files::isDirectory).forEach(folder -> read.add(new Entry(folder)));
        Optional<PublicId> keptSelected = selectedKept();
        tops.getChildren().setAll(read);
        read.stream().findFirst().ifPresent(top -> top.setExpanded(true));
        showEmptyState();
        kept.filter(Files::exists).ifPresent(this::reveal);
        selected().ifPresent(this::select);                    // what the detail says may have changed too
        readBranches();
        keptSelected.ifPresent(anchor -> selectKept = anchor);
        readKept();
    }

    private void showEmptyState() {
        boolean empty = tops.getChildren().isEmpty();
        emptyState.setVisible(empty);
        emptyState.setManaged(empty);
    }

    // ── documents kept only in this knowledge base ───────────────────────────

    /** The group's name in the tree, in the words KEC settled on 2026-11-28. */
    static final String KEPT_GROUP = "In this knowledge base";

    /** What a document kept only here is, for its tooltip and the detail. */
    private static final String KEPT_HERE = "Saved only in this knowledge base, not in a separate file.";

    /**
     * Reads the documents kept only in this knowledge base off the FX thread, and shows them as the
     * group In this knowledge base, after the folders, since they have no file to be listed by
     * (decision 3 of {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28).
     */
    private void readKept() {
        int asked = ++readingKept;
        CompletableFuture.supplyAsync(KeptHereDocuments::list).whenComplete((kept, failure) -> Platform.runLater(() -> {
            if (asked != readingKept) {
                return;
            }
            Optional<PublicId> wanted = Optional.ofNullable(selectKept).or(this::selectedKept);
            selectKept = null;
            tops.getChildren().removeIf(top -> top instanceof KeptGroup);
            if (failure != null) {
                LOG.warn("Listing the documents kept only in this knowledge base failed", failure);
            } else if (!kept.isEmpty()) {
                KeptGroup group = new KeptGroup();
                kept.forEach(document -> group.getChildren().add(new KeptEntry(document)));
                group.setExpanded(true);
                tops.getChildren().add(group);
                wanted.flatMap(anchor -> group.getChildren().stream()
                                .filter(entry -> PublicId.equals(((KeptEntry) entry).kept.anchor(), anchor)).findFirst())
                        .ifPresent(entry -> {
                            tree.getSelectionModel().select(entry);
                            tree.scrollTo(Math.max(0, tree.getRow(entry) - 2));
                        });
            }
            showEmptyState();
        }));
    }

    /** @return the document kept only here that is selected, if one is */
    private Optional<PublicId> selectedKept() {
        return tree.getSelectionModel().getSelectedItem() instanceof KeptEntry entry ? Optional.of(entry.kept.anchor()) : Optional.empty();
    }

    /** Asks for a title, then makes a document kept only in this knowledge base and opens it on a card. */
    private void newDocument() {
        Optional<String> refused = KeptHereDocuments.refusedHere();
        if (refused.isPresent()) {
            status.setText(refused.get());
            return;
        }
        NewDocumentDialog.ask(root.getScene() == null ? null : root.getScene().getWindow()).ifPresent(title -> {
            status.setText("Writing " + title + " in the knowledge base …");
            dev.ikm.tinkar.coordinate.edit.EditCoordinate edit = view == null ? dev.ikm.tinkar.coordinate.Coordinates.Edit.Default()
                    : view.editCoordinate().toEditCoordinateRecord();
            CompletableFuture.supplyAsync(() -> KeptHereDocuments.newDocument(title, edit))
                    .whenComplete((made, failure) -> Platform.runLater(() -> {
                        if (failure != null) {
                            status.setText(message(failure));
                            return;
                        }
                        status.setText(made.report());
                        selectKept = made.anchor();
                        readKept();
                        openKept(made.anchor(), made.title());
                    }));
        });
    }

    /** Where a command of another plugin runs in this tray: it has no document, and what it makes is listed and opened. */
    private DocumentCommand.Context commandContext() {
        return new DocumentCommand.Context() {
            @Override
            public Node node() {
                return root;
            }

            @Override
            public javafx.stage.Window window() {
                return root.getScene() == null ? null : root.getScene().getWindow();
            }

            @Override
            public dev.ikm.tinkar.coordinate.edit.EditCoordinate edit() {
                return view == null ? dev.ikm.tinkar.coordinate.Coordinates.Edit.Default() : view.editCoordinate().toEditCoordinateRecord();
            }

            @Override
            public Optional<DocumentCommand.Shown> shown() {
                return Optional.empty();
            }

            @Override
            public void status(String sentence) {
                status.setText(sentence);
            }

            @Override
            public void made(PublicId anchor, String title, String sentence) {
                selectKept = anchor;
                readKept();
                openKept(anchor, title);
                // last, so that it stays when a card shows the document already, which openKept says and then clears
                status.setText(sentence);
            }
        };
    }

    /** Shows the card already showing a document kept only here, or opens one in this journal. */
    private void openKept(PublicId anchor, String title) {
        StampedDocumentCard showing = StampedDocumentCard.showingDocument(anchor);
        if (showing != null) {
            RevealWindowEvent.reveal(showing.fxObject());
            flashStatus(title + " is already open: shown on its card.");
            return;
        }
        EvtBusFactory.getDefaultEvtBus().publish(journalTopic, new MakeCardWindowEvent(this, MakeCardWindowEvent.CREATE_NEW,
                StampedDocumentCard.Factory.class.getName(), null, ReadingMeasure.documentWindow(MarkdownRichText.DEFAULT_BASE),
                Math.min(root.getHeight(), OPENED_HEIGHT),
                card -> Platform.runLater(() -> {
                    ((StampedDocumentCard) card).openReading(anchor);
                    RevealWindowEvent.reveal(card.fxObject());
                })));
    }

    /** Reads what the detail says of a document kept only here off the FX thread: its title, what it is, and its opening. */
    private void selectKept(KeptHereDocuments.Kept kept) {
        int asked = ++reading;
        open.setDisable(false);
        openOwn.setDisable(false);
        finder.setDisable(true);
        CompletableFuture.supplyAsync(() -> "**" + kept.title() + "**\n\n" + KEPT_HERE + "\n\n---\n\n"
                + DocumentLibrary.preview(GitDocumentExporter.export(kept.anchor(), false).map(GitDocumentExporter.Exported::lines).orElse(List.of())))
                .whenComplete((text, failure) -> Platform.runLater(() -> {
                    if (asked != reading) {
                        return;
                    }
                    detail.showText(failure != null ? "Could not read " + kept.title() + ": " + message(failure) : text);
                }));
    }

    /** What the tree's selection shows: a folder or file, the group, or a document kept only here. */
    private void selectItem(TreeItem<Path> item) {
        if (item instanceof KeptEntry entry) {
            selectKept(entry.kept);
        } else if (item instanceof KeptGroup) {
            ++reading;
            open.setDisable(true);
            openOwn.setDisable(true);
            finder.setDisable(true);
            detail.showText("**" + KEPT_GROUP + "**\n\nDocuments saved only in this knowledge base, not in separate files. "
                    + "New Document starts one, and Copy into This Knowledge Base, in a document's More menu, copies a document into one.");
        } else {
            select(item == null ? null : item.getValue());
        }
    }

    /**
     * Has the tray of the journal a card is in read the documents kept only here again, as after
     * the card made one, and select that one.
     *
     * @param from   a node of the card
     * @param anchor the document to select, or null
     */
    static void keptChanged(Node from, PublicId anchor) {
        of(from).ifPresent(tray -> {
            tray.selectKept = anchor;
            tray.readKept();
        });
    }

    /**
     * Brings the Documents tray of the journal a card is in out, and selects a document kept only here.
     *
     * @param from   a node of the card
     * @param anchor the document
     * @return whether the journal has the tray
     */
    static boolean revealKept(Node from, PublicId anchor) {
        return of(from).map(tray -> {
            tray.bringOut(from);
            keptChanged(from, anchor);
            return tray;
        }).isPresent();
    }

    /** The group In this knowledge base: its value names no file. */
    private static final class KeptGroup extends TreeItem<Path> {

        KeptGroup() {
            super(Path.of(KEPT_GROUP));
        }

        @Override
        public boolean isLeaf() {
            return false;
        }
    }

    /** A document kept only in this knowledge base: its value names no file, the document is its anchor. */
    private static final class KeptEntry extends TreeItem<Path> {

        private final KeptHereDocuments.Kept kept;

        KeptEntry(KeptHereDocuments.Kept kept) {
            super(Path.of(KEPT_GROUP, kept.anchor().asUuidArray()[0].toString()));
            this.kept = kept;
        }

        @Override
        public boolean isLeaf() {
            return true;
        }
    }

    /** @return the repository of the selection, or the library's when nothing is selected */
    private Optional<Path> repository() {
        return selected().or(() -> Optional.of(DocumentLibrary.root()).filter(Files::isDirectory))
                .flatMap(path -> GitRepo.findRoot(path).map(found -> found.toAbsolutePath().normalize()));
    }

    /** Reads the branches of the repository the tray is on, and fills the drop-down off the FX thread. */
    private void readBranches() {
        int asked = ++readingBranches;
        Optional<Path> found = repository();
        branchRow.setVisible(found.isPresent());
        branchRow.setManaged(found.isPresent());
        if (found.isEmpty()) {
            branchRoot = null;
            askNewBranch(false);
            return;
        }
        Path root = found.get();
        CompletableFuture.supplyAsync(() -> {
            try {
                return GitOperations.branches(root);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((read, failure) -> Platform.runLater(() -> {
            if (asked != readingBranches) {
                return;
            }
            if (failure != null) {
                LOG.warn("Listing the branches of {} failed", root, failure);
                status.setText("Could not list the branches: " + message(failure));
                return;
            }
            branchRoot = root;
            branches = read;
            fillingBranches = true;
            try {
                List<String> names = new ArrayList<>(read.local());
                if (!read.current().isEmpty() && !names.contains(read.current())) {
                    names.addFirst(read.current());                // a repository with no commits has no refs yet
                }
                names.addAll(read.remote());
                branch.getItems().setAll(names);
                branch.setValue(read.current().isEmpty() ? null : read.current());
            } finally {
                fillingBranches = false;
            }
        }));
    }

    private void askNewBranch(boolean asked) {
        newBranchName.clear();
        newBranchName.setVisible(asked);
        newBranchName.setManaged(asked);
        if (asked) {
            newBranchName.requestFocus();
        }
    }

    private void createBranch() {
        Path root = branchRoot;
        String name = newBranchName.getText();
        if (root == null || name.isBlank()) {
            askNewBranch(false);
            return;
        }
        askNewBranch(false);
        changeBranch(root, name.strip(), () -> {
            try {
                return GitOperations.createBranch(root, name);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, false);
    }

    private void chooseBranch() {
        String chosen = branch.getValue();
        Path root = branchRoot;
        if (fillingBranches || chosen == null || root == null || branches == null || chosen.equals(branches.current())) {
            return;
        }
        boolean remote = branches.remote().contains(chosen);
        changeBranch(root, chosen, () -> {
            try {
                return remote ? GitOperations.trackBranch(root, chosen) : GitOperations.switchBranch(root, chosen);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, true);
    }

    /**
     * Runs one change of branch off the FX thread, then brings the cards on the repository to it,
     * one after another, since a card that must rebuild its document erases from the store.
     *
     * @param changesFiles whether the change can change files, which an edit pending in Komet refuses
     */
    private void changeBranch(Path root, String name, Supplier<GitOperations.Run> change, boolean changesFiles) {
        List<StampedDocumentCard> cards = StampedDocumentCard.onRepository(root);
        if (changesFiles && cards.stream().anyMatch(StampedDocumentCard::pendingEdit)) {
            status.setText("An edit is pending on a card: Commit or Discard… there before switching branches.");
            readBranches();
            return;
        }
        branchRow.setDisable(true);
        status.setText("Switching to " + name + " …");
        CompletableFuture.supplyAsync(change).whenComplete((run, failure) -> Platform.runLater(() -> {
            branchRow.setDisable(false);
            if (failure != null) {
                LOG.warn("Switching {} to {} failed", root, name, failure);
                status.setText("Not switched: " + message(failure));
                readBranches();
                return;
            }
            if (!run.ok()) {
                status.setText("Git refused: " + run.report("switch").replace('\n', ' '));
                readBranches();
                return;
            }
            String report = run.report("switch").replace('\n', ' ');
            status.setText(report + GitOperations.syncedFolder(root).map(synced -> " This repository is in the synced folder " + synced
                    + ": the files reach your other machines, whose git stays on its own branch.").orElse(""));
            CompletableFuture<Void> following = CompletableFuture.completedFuture(null);
            for (StampedDocumentCard card : cards) {
                following = following.thenCompose(done -> card.followSwitch(report));
            }
            shown();                                           // the folders and documents are the branch's now
        }));
    }

    /** @return the folder or file selected; a document kept only here has none */
    private Optional<Path> selected() {
        return Optional.ofNullable(tree.getSelectionModel().getSelectedItem())
                .filter(item -> !(item instanceof KeptGroup) && !(item instanceof KeptEntry)).map(TreeItem::getValue);
    }

    private void createLibrary() {
        status.setText("Creating " + DocumentLibrary.shownRoot() + " …");
        CompletableFuture.runAsync(() -> {
            try {
                DocumentLibrary.ensure();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((done, failure) -> Platform.runLater(() -> {
            status.setText(failure == null ? "Created " + DocumentLibrary.shownRoot() + "." : "Not created: " + message(failure));
            shown();
        }));
    }

    /** Reads what the detail says of a selection off the FX thread. */
    private void select(Path path) {
        int asked = ++reading;
        open.setDisable(path == null || !DocumentLibrary.isDocument(path));
        openOwn.setDisable(path == null || !DocumentLibrary.isDocument(path));
        finder.setDisable(path == null);
        if (path == null) {
            detail.showText("");
            return;
        }
        if (repository().filter(found -> found.equals(branchRoot)).isEmpty()) {
            readBranches();
        }
        CompletableFuture.supplyAsync(() -> {
            try {
                DocumentLibrary.Details details = DocumentLibrary.details(path);
                String said = DocumentLibrary.markdown(details, details.folder() ? Optional.empty() : stored(details));
                return details.folder() || !DocumentLibrary.isDocument(path) ? said : said + "\n---\n\n" + DocumentLibrary.preview(path);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((text, failure) -> Platform.runLater(() -> {
            if (asked != reading) {
                return;
            }
            if (failure != null) {
                LOG.warn("Reading {} failed", path, failure);
                detail.showText("Could not read " + path + ": " + message(failure));
                return;
            }
            detail.showText(text);
        }));
    }

    /** What the knowledge base holds of a file, read under the identity the file materializes as. */
    private static Optional<DocumentLibrary.Stored> stored(DocumentLibrary.Details details) {
        return details.inRepository().flatMap(relative -> {
            try {
                PublicId anchor = GitDocumentMaterializer.documentAnchor(details.repository().get(), relative.toString().replace('\\', '/'));
                return GitDocumentMaterializer.load(anchor).map(document -> new DocumentLibrary.Stored(document.lines().size(),
                        (int) document.lines().stream().filter(line -> !line.affirmers().isEmpty()).count()));
            } catch (RuntimeException e) {
                LOG.debug("The store has nothing for {}", relative, e);
                return Optional.empty();
            }
        });
    }

    private void openSelected() {
        if (tree.getSelectionModel().getSelectedItem() instanceof KeptEntry entry) {
            openKept(entry.kept.anchor(), entry.kept.title());
            return;
        }
        selected().filter(DocumentLibrary::isDocument).ifPresent(this::open);
    }

    private void openSelectedInOwnJournal() {
        if (tree.getSelectionModel().getSelectedItem() instanceof KeptEntry entry) {
            openOwnJournal(entry.kept.anchor(), entry.kept.title());
            return;
        }
        selected().filter(DocumentLibrary::isDocument).ifPresent(this::openOwnJournal);
    }

    /**
     * Shows the card already showing the file, or opens one in this journal. Either way the
     * journal scrolls to the card and flashes it, so the person sees where the document is.
     */
    private void open(Path file) {
        StampedDocumentCard showing = StampedDocumentCard.showingFile(file);
        if (showing != null) {
            RevealWindowEvent.reveal(showing.fxObject());
            flashStatus(file.getFileName() + " is already open: shown on its card.");
            return;
        }
        status.setText("Opening " + file.getFileName() + " …");
        EvtBusFactory.getDefaultEvtBus().publish(journalTopic, new MakeCardWindowEvent(this, MakeCardWindowEvent.CREATE_NEW,
                StampedDocumentCard.Factory.class.getName(), null, ReadingMeasure.documentWindow(MarkdownRichText.DEFAULT_BASE),
                Math.min(root.getHeight(), OPENED_HEIGHT),
                card -> Platform.runLater(() -> {
                    status.setText("");
                    ((StampedDocumentCard) card).openReading(file);
                    RevealWindowEvent.reveal(card.fxObject());
                })));
    }

    /**
     * Shows a document in a journal of its own, which the document fills. The journal this tray is in
     * becomes that journal's partner. A document already open is shown where it is: one document, one place.
     */
    private void openOwnJournal(Path file) {
        StampedDocumentCard showing = StampedDocumentCard.showingFile(file);
        if (showing != null) {
            RevealWindowEvent.reveal(showing.fxObject());
            flashStatus(file.getFileName() + " is already open: shown where it is.");
            return;
        }
        String name = file.getFileName().toString().replaceFirst("\\.adoc$", "");
        EvtBusFactory.getDefaultEvtBus().publish(journalTopic, new OpenJournalBodyEvent(this,
                DocumentJournalBody.Provider.class.getName(), name, file.toAbsolutePath().normalize().toString()));
    }

    /**
     * As {@link #openOwnJournal(Path)}, for a document kept only here, which has no file: the new journal
     * is told the document's ID.
     */
    private void openOwnJournal(PublicId anchor, String title) {
        StampedDocumentCard showing = StampedDocumentCard.showingDocument(anchor);
        if (showing != null) {
            RevealWindowEvent.reveal(showing.fxObject());
            flashStatus(title + " is already open: shown where it is.");
            return;
        }
        DocumentJournalBody.open(this, journalTopic, anchor, title);
    }

    /** Shows a message on the status line for a few seconds, unless another replaces it first. */
    private void flashStatus(String message) {
        status.setText(message);
        PauseTransition clear = new PauseTransition(Duration.seconds(4));
        clear.setOnFinished(_ -> {
            if (message.equals(status.getText())) {
                status.setText("");
            }
        });
        clear.play();
    }

    /**
     * Selects a file in the tree, opening the folders above it. A file outside every folder shown
     * brings its repository's folder into the tree, or its own folder when it has no repository.
     *
     * @param file the file
     */
    void reveal(Path file) {
        Path target = file.toAbsolutePath().normalize();
        if (tops.getChildren().stream().noneMatch(top -> target.startsWith(top.getValue()))) {
            elsewhere.add(GitRepo.findRoot(target).map(found -> found.toAbsolutePath().normalize()).orElse(target.getParent()));
            shown();
        }
        TreeItem<Path> at = tops.getChildren().stream().filter(top -> target.startsWith(top.getValue())).findFirst().orElse(null);
        while (at != null && !at.getValue().equals(target)) {
            at.setExpanded(true);
            at = at.getChildren().stream().filter(child -> target.startsWith(child.getValue())).findFirst().orElse(null);
        }
        if (at == null) {
            status.setText(file.getFileName() + " is hidden, or not a document the tree lists.");
            return;
        }
        tree.getSelectionModel().select(at);
        tree.scrollTo(Math.max(0, tree.getRow(at) - 2));
    }

    /**
     * Brings the Documents tray of the journal a card is in out, and selects a file there.
     *
     * @param from a node of the card
     * @param file the file
     * @return whether the journal has the tray: a card in a window of its own does not
     */
    static boolean reveal(Node from, Path file) {
        return of(from).map(tray -> {
            tray.bringOut(from);
            tray.reveal(file);
            return tray;
        }).isPresent();
    }

    /**
     * Brings the tray out on a file with its branch drop-down open, which is where a card sends a
     * person who asks for its branches.
     *
     * @param from a node of the card
     * @param file the card's file
     * @return whether the journal has the tray
     */
    static boolean revealBranches(Node from, Path file) {
        return of(from).map(tray -> {
            tray.bringOut(from);
            tray.reveal(file);
            tray.branch.requestFocus();
            tray.branch.show();
            return tray;
        }).isPresent();
    }

    /**
     * Reads the tray's detail again, as a card does once a document has been read in, since what
     * the detail says of the knowledge base has changed.
     *
     * @param from a node of the card
     */
    static void readAgain(Node from) {
        of(from).ifPresent(tray -> tray.selectItem(tray.tree.getSelectionModel().getSelectedItem()));
    }

    private void bringOut(Node from) {
        if (from.getScene().lookup("#" + TOGGLE_ID) instanceof ToggleButton toggle) {
            toggle.setSelected(true);
        }
    }

    /** The tray of the journal a node is in; a card in a window of its own has none. */
    private static Optional<DocumentNavigatorTray> of(Node from) {
        Scene scene = from == null ? null : from.getScene();
        return scene != null && scene.lookup("#" + TRAY_ID) instanceof Node tray
                && tray.getProperties().get(DocumentNavigatorTray.class) instanceof DocumentNavigatorTray found
                ? Optional.of(found) : Optional.empty();
    }

    /**
     * Shows a file or folder in the Finder, off the FX thread: selected in its folder where the
     * desktop can do that, else its folder opened.
     *
     * @param path the file or folder
     */
    static void showInFinder(Path path) {
        File file = path.toFile();
        CompletableFuture.runAsync(() -> {
            try {
                Desktop desktop = Desktop.getDesktop();
                if (desktop.isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                    desktop.browseFileDirectory(file);
                } else {
                    desktop.open(file.isDirectory() ? file : file.getParentFile());
                }
            } catch (IOException | RuntimeException e) {
                LOG.warn("Could not show {} in the Finder", path, e);
            }
        });
    }

    private static String message(Throwable failure) {
        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
        return cause.getMessage();
    }

    private static Button button(String text, String id, String tip) {
        Button button = new Button(text);
        button.setId(id);
        button.getStyleClass().add("discard-all-button");
        button.setTooltip(new Tooltip(tip));
        return button;
    }

    /** A folder or document, its children read the first time they are asked for. */
    private static final class Entry extends TreeItem<Path> {

        private final boolean leaf;
        private boolean read;

        Entry(Path path) {
            super(path);
            leaf = !Files.isDirectory(path);
        }

        @Override
        public boolean isLeaf() {
            return leaf;
        }

        @Override
        public ObservableList<TreeItem<Path>> getChildren() {
            if (!read) {
                read = true;
                try {
                    super.getChildren().setAll(DocumentLibrary.children(getValue()).stream().<TreeItem<Path>>map(Entry::new).toList());
                } catch (IOException e) {
                    LOG.warn("Could not list {}", getValue(), e);
                }
            }
            return super.getChildren();
        }
    }

    /** A line of the tree: the name with a folder or file icon, the whole path as its tooltip. */
    private final class EntryCell extends TreeCell<Path> {

        /** The row's menu: removing what the knowledge base holds of the folder or file. */
        private final javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();

        /** The menu of a document kept only here. */
        private final javafx.scene.control.ContextMenu keptMenu = new javafx.scene.control.ContextMenu();
        /** The menu of the group In this knowledge base. */
        private final javafx.scene.control.ContextMenu groupMenu = new javafx.scene.control.ContextMenu();

        EntryCell() {
            setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !isEmpty() && getTreeItem() instanceof KeptEntry entry) {
                    openKept(entry.kept.anchor(), entry.kept.title());
                } else if (e.getClickCount() == 2 && !isEmpty() && !(getTreeItem() instanceof KeptGroup) && DocumentLibrary.isDocument(getItem())) {
                    open(getItem());
                }
            });
            javafx.scene.control.MenuItem openKept = new javafx.scene.control.MenuItem("Open in Journal");
            openKept.setId("stampedDocumentNavigatorOpenKept");
            openKept.setOnAction(e -> {
                if (getTreeItem() instanceof KeptEntry entry) {
                    openKept(entry.kept.anchor(), entry.kept.title());
                }
            });
            javafx.scene.control.MenuItem trashKept = new javafx.scene.control.MenuItem(DocumentSharing.MOVE_TO_TRASH);
            trashKept.setId("stampedDocumentNavigatorMoveToTrash");
            trashKept.setOnAction(e -> {
                if (getTreeItem() instanceof KeptEntry entry) {
                    DocumentSharing.moveToTrash(root, List.of(entry.kept.anchor()),
                            view == null ? dev.ikm.tinkar.coordinate.Coordinates.Edit.Default() : view.editCoordinate().toEditCoordinateRecord(), null);
                }
            });
            javafx.scene.control.MenuItem openKeptOwn = new javafx.scene.control.MenuItem("Open in Own Journal");
            openKeptOwn.setId("stampedDocumentNavigatorOpenKeptOwn");
            openKeptOwn.setOnAction(e -> {
                if (getTreeItem() instanceof KeptEntry entry) {
                    openOwnJournal(entry.kept.anchor(), entry.kept.title());
                }
            });
            keptMenu.getItems().addAll(openKept, openKeptOwn, trashKept);
            javafx.scene.control.MenuItem create = new javafx.scene.control.MenuItem("New Document");
            create.setId("stampedDocumentNavigatorNewDocumentInGroup");
            create.setOnAction(e -> newDocument());
            groupMenu.getItems().add(create);
            javafx.scene.control.MenuItem remove = new javafx.scene.control.MenuItem(DocumentRemoval.TITLE);
            remove.setId("stampedDocumentNavigatorRemove");
            remove.setOnAction(e -> {
                if (!isEmpty() && getItem() != null) {
                    removeFromKnowledgeBase(getItem());
                }
            });
            javafx.scene.control.MenuItem share = new javafx.scene.control.MenuItem(DocumentSharing.Gesture.SHARE.title);
            share.setId("stampedDocumentNavigatorShare");
            share.setOnAction(e -> {
                if (!isEmpty() && getItem() != null) {
                    sharing(getItem(), DocumentSharing.Gesture.SHARE);
                }
            });
            javafx.scene.control.MenuItem local = new javafx.scene.control.MenuItem(DocumentSharing.Gesture.MAKE_LOCAL.title);
            local.setId("stampedDocumentNavigatorMakeLocal");
            local.setOnAction(e -> {
                if (!isEmpty() && getItem() != null) {
                    sharing(getItem(), DocumentSharing.Gesture.MAKE_LOCAL);
                }
            });
            menu.getItems().addAll(share, local, remove);
        }

        @Override
        protected void updateItem(Path path, boolean empty) {
            super.updateItem(path, empty);
            if (empty || path == null) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }
            if (getTreeItem() instanceof KeptGroup) {
                setText(KEPT_GROUP);
                setGraphic(Icons.of("mdi2d-database-outline"));
                setTooltip(new Tooltip("Documents saved only in this knowledge base, not in separate files"));
                setContextMenu(groupMenu);
                return;
            }
            if (getTreeItem() instanceof KeptEntry entry) {
                setText(entry.kept.title());
                setGraphic(Icons.of("mdi2f-file-document-outline"));
                setTooltip(new Tooltip(KEPT_HERE));
                setContextMenu(keptMenu);
                return;
            }
            boolean top = getTreeItem() != null && getTreeItem().getParent() == tops;
            setText(path.getFileName() == null ? path.toString() : path.getFileName().toString());
            setGraphic(Icons.of(Files.isDirectory(path) ? (top ? "mdi2s-source-repository" : "mdi2f-folder-outline") : "mdi2f-file-document-outline"));
            setTooltip(new Tooltip(path.toString()));
            setContextMenu(Files.isDirectory(path) || DocumentLibrary.isDocument(path) ? menu : null);
        }
    }

    /**
     * Removes what the knowledge base holds of a folder, every stored document under it at any
     * depth, or of one file, in one step (IKE-Network/ike-issues#1313). It asks nothing: the files
     * stay where they are, and opening a file reads its document back in.
     */
    private void removeFromKnowledgeBase(Path path) {
        String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        status.setText("Finding what the knowledge base holds of " + name + " …");
        CompletableFuture.supplyAsync(() -> storedAt(path)).whenComplete((anchors, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                status.setText("Could not read the knowledge base: " + message(failure));
                return;
            }
            if (anchors.isEmpty()) {
                flashStatus("The knowledge base holds no document of " + name + ".");
                return;
            }
            status.setText("Removing " + (anchors.size() == 1 ? "1 document" : anchors.size() + " documents")
                    + " from the knowledge base …");
            DocumentRemoval.perform(root, anchors, result -> status.setText(result.completed() ? result.message()
                    : "Not removed: " + result.message()));
        }));
    }

    /**
     * Shares the stored documents of a folder or a file, or makes the shared ones local, after asking
     * (IKE-Network/ike-issues#1313, step 4 of {@code design-2026-11-22-knowledge-shared-local}).
     */
    private void sharing(Path path, DocumentSharing.Gesture gesture) {
        String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        CompletableFuture.supplyAsync(() -> storedAt(path).stream().filter(gesture::offered).toList())
                .whenComplete((anchors, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        status.setText("Could not read the knowledge base: " + message(failure));
                        return;
                    }
                    if (anchors.isEmpty()) {
                        flashStatus(gesture == DocumentSharing.Gesture.SHARE ? "The knowledge base holds no document of " + name + " to share; open it first."
                                : "No document of " + name + " is shared.");
                        return;
                    }
                    DocumentSharing.perform(root, gesture, anchors, view == null ? dev.ikm.tinkar.coordinate.Coordinates.Edit.Default()
                            : view.editCoordinate().toEditCoordinateRecord(), null);
                }));
    }

    /**
     * The stored documents of a folder, at any depth, or of one file, read under the identity each
     * file materializes as in its working tree.
     */
    private static List<dev.ikm.tinkar.common.id.PublicId> storedAt(Path path) {
        Optional<Path> repo = GitRepo.findRoot(path).map(found -> found.toAbsolutePath().normalize());
        if (repo.isEmpty()) {
            return List.of();
        }
        if (Files.isDirectory(path)) {
            return DocumentScopes.storedUnder(repo.get(), path);
        }
        String relative = repo.get().relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
        dev.ikm.tinkar.common.id.PublicId anchor = GitDocumentMaterializer.documentAnchor(repo.get(), relative);
        return dev.ikm.tinkar.common.service.PrimitiveData.get().hasPublicId(anchor) ? List.of(anchor) : List.of();
    }
}
