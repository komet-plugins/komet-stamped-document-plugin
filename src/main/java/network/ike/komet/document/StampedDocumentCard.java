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

import design.knowledge.stamp.adoc.git.AnnotationCommit;
import design.knowledge.stamp.adoc.git.GitRepo;
import design.knowledge.stamp.adoc.model.Annotation;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import design.knowledge.stamp.adoc.model.AnnotationTarget;
import design.knowledge.stamp.adoc.dialect.Block;
import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.komet.actions.KometActions;
import dev.ikm.komet.layout.KlArea;
import dev.ikm.komet.layout.area.AreaGridSettings;
import dev.ikm.komet.layout.help.KlHelpTopic;
import dev.ikm.komet.layout.preferences.KlPreferencesFactory;
import dev.ikm.komet.layout_engine.blueprint.CardBlueprint;
import dev.ikm.komet.layout_engine.host.AbstractHostCard;
import dev.ikm.komet.layout_engine.host.KlCardProvider;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.komet.layout.controls.FilterOptionsPopup;
import dev.ikm.komet.layout.controls.ViewOptionsPopupHelper;
import dev.ikm.tinkar.common.util.time.DateTimeUtil;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.coordinate.edit.EditCoordinateRecord;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.StampEntity;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeView;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Window;
import network.ike.komet.document.surface.DocumentSurfaceArea;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.print.DocumentFonts;
import network.ike.komet.document.print.DocumentModel;
import network.ike.komet.document.print.Folios;
import network.ike.komet.document.print.FrontLists;
import network.ike.komet.document.print.GreedyFxOracle;
import network.ike.komet.document.print.LayoutOracle;
import network.ike.komet.document.print.PageFidelity;
import network.ike.komet.document.print.RunningHeads;
import network.ike.komet.document.print.TypstOracle;
import network.ike.komet.document.print.TypstWriter;
import network.ike.komet.document.print.PrintBlocks;
import network.ike.komet.document.print.StoredDocumentModel;
import network.ike.komet.document.print.TypstPdf;
import network.ike.komet.document.surface.print.PrintSource;
import network.ike.komet.document.surface.print.PagedDocumentEngine;
import network.ike.komet.document.surface.print.settings.MarginPreset;
import network.ike.komet.document.surface.print.settings.PrintSettings;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The Stamped Document card ({@code IKE-Network/ike-issues#1307}; ike-lab-documents topic
 * {@code dev-stamped-document-surface}): one card, a Reading view and a Source view of the same
 * {@link StoredDocument}, and a Provenance layer over either. The document is what the
 * {@link GitDocumentMaterializer} wrote into the knowledge base, never the file; the repository
 * is consulted only for commit subjects and for the annotation trailers a person signs.
 *
 * <p>The toolbar holds what acts on the document as a whole: the document chooser, the view
 * switch, the layer menu and an overflow menu. An edit made in Komet is settled at the bottom of
 * the card, in a {@link PendingEditBar} above the status line that is there only while an edit
 * is pending or one can be restored: the count of edited lines, the commit's message, Commit,
 * and Discard… at its far end. The acts
 * on a selection — Affirm, Refute, Comment, Edit block, Show history — are the context menu of
 * the selection, in {@link DocumentSurfaceView}. The assistant's {@code StampTools} default to
 * the selection and hand their proposals to {@link #proposeAnnotation}.
 *
 * <p>A document opened from a repository (Open file… in the overflow) and one chosen from the
 * store are one choice: the card materializes the file if the store lacks it, remembers the
 * working tree, and shows the store's copy.
 *
 * <p>An assembly opens as one document: the host's include lines that name documents the store
 * holds (by their recorded path under the same working tree, or under a working tree beside it
 * when the include names a library another repository holds) show those children in place, each
 * still its own document ({@link DocumentAssembly}). A selection is located to the one member it
 * lies in, so an annotation's trailers name the child's file; the footer follows the member
 * under the viewport; an edit in place inside a child edits that child's block, and Commit
 * commits the member whose edit is pending.
 *
 * <p>The card builds no body of its own: it hosts the plugin's {@link DocumentSurfaceArea} as the
 * Claude card does, and the view stacks the document's blocks on that area's surface, with the
 * title and section in the surface's header, the status line, document id and commit in its
 * footer, dates in the left margin and the identicon marginalia in the right. The area's
 * expansion is the paged preview and its preferences are the print settings.
 */
public final class StampedDocumentCard extends AbstractHostCard implements DocumentSurfaceView.Host, RepositoryPanel.Host {

    private static final Logger LOG = LoggerFactory.getLogger(StampedDocumentCard.class);

    /** The folder the last PDF went to, where the next save dialog opens. */
    private static File lastPdfFolder;

    static final String CARD_NAME = "IKE Document";

    /** By document: the commit its repository stood at when this card last read it into the knowledge base. */
    private static final String PREF_READ_AT = "network.ike.komet.document.readAt.";
    private static final String PREF_DOCUMENT = "network.ike.komet.document.document";
    /** The working tree a document was last opened from, committed or exported into. */
    private static final String PREF_WORKING_TREE = "network.ike.komet.document.workingTree";
    /**
     * The file of the document last read in, by its path in the working tree: a card built again
     * after a restart reads it in again, since the knowledge base drops the copies of documents
     * saved in files as it opens (IKE-Network/ike-issues#1313).
     */
    private static final String PREF_FILE = "network.ike.komet.document.file";
    private static final String PREF_VIEW = "network.ike.komet.document.view";
    /** How large the card draws its document, as a zoom: 1 is the document's own size. */
    private static final String PREF_ZOOM = "network.ike.komet.document.zoom";
    /** Whether the Repository panel stands open on this card. */
    private static final String PREF_REPOSITORY_OPEN = "network.ike.komet.document.repositoryOpen";
    private static final String PREF_GRAPH_MODE = "network.ike.komet.document.graphMode";
    /** How the Page layout's sheets stand in a document that fills a journal: one to a row, or two. */
    private static final String PREF_PAGES_ACROSS = "network.ike.komet.document.pagesAcross";
    /** Whether the Graph view's Elements mode shows stored sentences as nodes (IKE-Network/ike-issues#1313). */
    private static final String PREF_GRAPH_SENTENCES = "network.ike.komet.document.graphSentences";
    /** In the Layer menu: sentences as nodes in Elements mode, or flattened into mixed content. */
    private final CheckMenuItem sentencesItem = new CheckMenuItem("Sentences in Elements mode");
    /** Semantic Line Breaks for the files the document includes as well: offered only for a document that includes others. */
    private final MenuItem lineBreaksIncludedItem = item("Semantic Line Breaks, Included Files Too", "stampedDocumentLineBreaksIncluded",
            "Put the prose of this document and of every file it includes in the form of semantic line breaks, as a pending edit",
            () -> lineBreaks(true));
    /** Whether Save puts each file it writes in the form of semantic line breaks first; the preference is the knowledge base's. */
    private final CheckMenuItem lineBreaksOnSaveItem = new CheckMenuItem("Semantic Line Breaks on Save");
    private static final String PREF_LAYER = "network.ike.komet.document.layer.";
    /** What the reader folded in a document, by the document's identity: the view's keys, one per fold. */
    private static final String PREF_FOLDS = "network.ike.komet.document.folds.";
    /**
     * The attribute names this card sets when it reads a document, kept by the document: with
     * {@code compendium} set, a book reads as the compendium reads the same topics.
     */
    private static final String PREF_ATTRIBUTES = "network.ike.komet.document.attributes.";
    /** In the More menu: the attributes the document's conditionals ask about, each to set for this card. */
    private final Menu attributesMenu = new Menu("Attributes set for this card");
    /** Whether the side panel stands open on this card, which list it shows, and how wide it is. */
    private static final String PREF_SIDE_OPEN = "network.ike.komet.document.sidePanel";
    private static final String PREF_SIDE_LIST = "network.ike.komet.document.sidePanelList";
    private static final String PREF_SIDE_WIDTH = "network.ike.komet.document.sidePanelWidth";
    /**
     * The child preferences node a card keeps its reader's bookmarks under: in it a node per
     * document, by the document's public id, and in that a key per bookmark, its first line's
     * public id (KEC 2026-12-04: local bookmarks in the card's preferences, keyed by public ids).
     */
    private static final String BOOKMARKS_NODE = "bookmarks";
    /** The side panel: the document's contents, figures, tables, index and bookmarks, one list at a time. */
    private DocumentSidePanel sidePanel;
    private final ToggleButton sideButton = new ToggleButton("Contents");
    /** The bookmarks of the document shown, local and shared, as it has them. */
    private List<DocumentBookmarks.Placed> bookmarks = List.of();
    /** By the nid of the line each begins on, the names of the bookmarks that are not gone, for the margins. */
    private Map<Long, String> bookmarkNames = Map.of();
    /** The ordinal of the line at the top of the view, which the side panel follows and Next bookmark steps from. */
    private int readingOrdinal = -1;
    /** Between two folds' keys: a line break, since a key is one line of the document; the preferences are XML, which a control character would break. */
    private static final String FOLD_SEPARATOR = "\n";

    /** Live cards, most recently realized last, so tools and automation can find the one in use. */
    private static final List<WeakReference<StampedDocumentCard>> OPEN = new CopyOnWriteArrayList<>();

    /** @return the most recently realized card still alive, or {@code null} */
    public static StampedDocumentCard mostRecent() {
        StampedDocumentCard found = null;
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card == null) {
                OPEN.remove(ref);
            } else {
                found = card;
            }
        }
        return found;
    }

    /**
     * @param anchor a document's anchor
     * @return the live card showing the document, or {@code null}
     */
    public static StampedDocumentCard showing(PublicId anchor) {
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card != null && card.shown != null && PublicId.equals(card.shown.anchor(), anchor)) {
                return card;
            }
        }
        return null;
    }

    /**
     * The cards a person can see: each in a window that is showing, with a document shown. A card that
     * was closed stays alive until it is collected, and one whose journal's window is closed is in no
     * showing window, so neither is here. What proposes an edit for a person to keep or discard reads
     * this, since an edit belongs where its Save and Discard… are (KEC 2026-12-22).
     *
     * @return the cards, the most recently realized last
     */
    public static List<StampedDocumentCard> onScreenCards() {
        List<StampedDocumentCard> found = new ArrayList<>();
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card != null && card.shown != null && card.inShowingWindow()) {
                found.add(card);
            }
        }
        return found;
    }

    /** @return whether the card is in a window that is showing */
    private boolean inShowingWindow() {
        javafx.scene.Scene scene = fxObject().getScene();
        return scene != null && scene.getWindow() != null && scene.getWindow().isShowing();
    }

    /** Re-reads the shown document in every live card, after something changed the store; call on the FX thread. */
    public static void reloadAll() {
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card == null) {
                OPEN.remove(ref);
            } else {
                card.refresh();
            }
        }
    }

    private final BorderPane host = new BorderPane();
    /**
     * The height the card's body asks for, whatever it shows. A card on the workspace stands as
     * tall as its content asks, up to the workspace's standard window height: left to the
     * document, a card of eleven source lines stood a third as tall as the same document's
     * pages, and changed its height with its view. With the tab and the toolbar above it, this
     * much body is that standard height, so the card has one height in every view and for every
     * document, until a person drags it to another.
     */
    private static final double BODY_HEIGHT = 966;
    /**
     * The host's center: the document area, which never leaves it, under the Graph view or the
     * pages while either shows. A layout area forgets itself, erasing its preferences node, when
     * its node leaves the scene, so swapping it out lost the print settings and failed every
     * later save of the card.
     */
    private final StackPane center = new StackPane();
    /** The Graph view or the pages, over the document area, magnified as the document area's body is. */
    private final network.ike.komet.document.surface.ZoomPane over = new network.ike.komet.document.surface.ZoomPane();
    /** How large the document is drawn in every view of the card: 1 is its own size. */
    private double zoom = 1;
    /** What the More menu's zoom row says the zoom is. */
    private final Label zoomNow = new Label("100%");
    /** The room the document's body has at its own size, which the card keeps as the zoom changes; not known until a zoom asks. */
    private double ownWidth = -1;
    private double ownHeight = -1;
    /** The body's size as the last zoom gave it, to tell a size the person has given the card since. */
    private double givenWidth = -1;
    private double givenHeight = -1;
    /** How far a pinch has gone since it last stepped the zoom. */
    private double pinched = 1;
    /** How far a scroll with Command down has gone since it last stepped the zoom. */
    private double zoomScrolled;
    private final Label statusLine = new Label("Choose a document the store holds, or open a committed .adoc file.");
    /** The documents the store holds; a combo box so an empty one can say so rather than show a blank. */
    private final ComboBox<String> documents = new ComboBox<>();
    /** True while the chooser is being brought in line with a document already shown, so choosing it does not reopen it. */
    private boolean listingShown;
    /** Below this card width the toolbar's controls show their icons alone; above it, icon and name. */
    private static final double LABELED_TOOLBAR_WIDTH = 860;
    /** The same, while the Graph view's modes are on the toolbar too. */
    private static final double LABELED_TOOLBAR_WIDTH_WITH_MODES = 1120;
    /** The same, while the Page layout's one-page and two-pages switch is on the toolbar too. */
    private static final double LABELED_TOOLBAR_WIDTH_WITH_PAGES = 1200;
    /** The three views as one segmented control: exactly one selected, arrow keys move it. */
    private final SegmentedControl<DocumentSurfaceView.View> views = new SegmentedControl<>(
            List.of(DocumentSurfaceView.View.SOURCE, DocumentSurfaceView.View.READING, DocumentSurfaceView.View.PAGE_LAYOUT, DocumentSurfaceView.View.GRAPH),
            v -> switch (v) {
                case SOURCE -> "Source";
                case READING -> "Reading";
                case PAGE_LAYOUT -> "Page layout";
                case GRAPH -> "Graph";
            },
            v -> switch (v) {
                case SOURCE -> "The document as lines: number, introducing STAMP, mark, text";
                case READING -> "The document as a document";
                case PAGE_LAYOUT -> "The document on pages, as Print to PDF makes them through Typst: shown at once from JavaFX's own line breaks, settled on Typst's";
                case GRAPH -> "The document as the store holds it: its sections and blocks, their lines, the lines' references, each with its STAMP; an included document under its include line";
            },
            v -> switch (v) {
                case SOURCE -> "stampedDocumentSourceView";
                case READING -> "stampedDocumentReadingView";
                case PAGE_LAYOUT -> "stampedDocumentPageLayoutView";
                case GRAPH -> "stampedDocumentGraphView";
            },
            v -> switch (v) {
                case SOURCE -> "mdi2c-code-tags";
                case READING -> "mdi2b-book-open-outline";
                case PAGE_LAYOUT -> "mdi2f-file-document-outline";
                case GRAPH -> "mdi2f-file-tree-outline";
            });
    private PageStackView pageStack;
    /** The reader's place as it is carried from view to view, so switching back and forth returns to it. */
    private final ViewPlaces places = new ViewPlaces();
    /** The eye beside the line a switch of view kept, in a layer over the centre. */
    private final PlaceEye placeEye = new PlaceEye();
    /** The place last put in a view, and the words carried with it: a switch onward that carries that place carries them too. */
    private LinePlace lastPlaced;
    private PlaceWords carriedWords = PlaceWords.NONE;
    /** The Graph view: a tree over the shown assembly, in the surface's place while it is chosen. */
    private DocumentGraphView graph;
    /** The Graph view's three modes as one segmented control, on the toolbar while the graph is shown. */
    private final SegmentedControl<DocumentGraphView.Mode> modes = new SegmentedControl<>(
            List.of(DocumentGraphView.Mode.LATEST, DocumentGraphView.Mode.HISTORY, DocumentGraphView.Mode.DOCBOOK),
            m -> switch (m) {
                case LATEST -> "Latest";
                case HISTORY -> "History";
                case DOCBOOK -> "Elements";
            },
            m -> switch (m) {
                case LATEST -> "The document as it stands";
                case HISTORY -> "With its history: a line's versions beneath it, the lines later commits retired where they stood, the commits that touched each block";
                case DOCBOOK -> "As elements, the way a structure editor shows a document: markup lines folded into the blocks they title and attribute, a paragraph's lines joined into text and inline elements";
            },
            m -> switch (m) {
                case LATEST -> "stampedDocumentGraphLatest";
                case HISTORY -> "stampedDocumentGraphHistory";
                case DOCBOOK -> "stampedDocumentGraphElements";
            },
            m -> switch (m) {
                case LATEST -> "mdi2c-clock-check-outline";
                case HISTORY -> "mdi2h-history";
                case DOCBOOK -> "mdi2f-format-section";
            });
    /** How the Page layout's sheets stand: one to a row, or two to a row as a book lies open. */
    enum PagesAcross { ONE, TWO }

    /**
     * The Page layout's two ways of standing its sheets as one segmented control, on the toolbar while the
     * pages are shown in a document that fills a journal: a card is too narrow for two sheets.
     */
    private final SegmentedControl<PagesAcross> across = new SegmentedControl<>(
            List.of(PagesAcross.ONE, PagesAcross.TWO),
            a -> switch (a) {
                case ONE -> "One page";
                case TWO -> "Two pages";
            },
            a -> switch (a) {
                case ONE -> "The pages one under another";
                case TWO -> "The pages two to a row, as a book lies open: the first page alone on the right. A pair wider than the window is drawn smaller to fit";
            },
            a -> switch (a) {
                case ONE -> "stampedDocumentOnePage";
                case TWO -> "stampedDocumentTwoPages";
            },
            a -> switch (a) {
                case ONE -> "mdi2f-file-outline";
                case TWO -> "mdi2b-book-open-blank-variant";
            });
    /** The concepts the shown document names, in the order it first names them: what a partner journal lists. */
    private final javafx.collections.ObservableList<dev.ikm.komet.layout.body.KlNamedConcept> namedConcepts =
            javafx.collections.FXCollections.observableArrayList();
    /** Advanced at each reading of the named concepts; an older reading is dropped. */
    private int namedGeneration;
    /** The last reading of what the shown document names: the listed concepts, and what the blocks call theirs. */
    private DocumentConcepts.Reading namedReading = DocumentConcepts.Reading.NONE;
    /** Each member's history, read once per open while the History mode asks for it. */
    private final Map<String, DocumentHistory> histories = new HashMap<>();
    /** What the store says each node of the graph is, read once per open as the Graph view asks. */
    private final Map<Long, Optional<StoredNodeFacts.NodeFacts>> facts = new HashMap<>();
    /** The page stack's units, and the two layouts of them: JavaFX's estimate, shown at once, and Typst's, settled on when it returns. */
    private List<LayoutOracle.Unit> pageUnits = List.of();
    /** The print model as the pages last measured it: its lists' entries carrying the pages settled on; {@code null} until settled. */
    private DocumentModel pageModel;
    /** How many passes the pages took to settle their lists' page numbers. */
    private int pagePasses;
    private LayoutOracle.Geometry pageGeometry;
    private LayoutOracle.Layout greedyLayout;
    private LayoutOracle.Layout typstLayout;
    private Path oracleFolder;
    /** Advanced at every page build; a Typst answer for an older build is dropped. */
    private int pageGeneration;
    private final Label settling = new Label("settling…");
    private final Label pageIndicator = new Label();
    private final MenuButton layerMenu = new MenuButton("Layer");
    private final MenuButton overflow = new MenuButton("More");
    /** Set for the one reading that follows words typed in place, which says nothing on the status line while it reads. */
    private boolean readQuietly;
    /** Where a pending edit is settled: above the status line, and there only while one is pending or restorable. */
    private final PendingEditBar pendingBar = new PendingEditBar(new PendingEditBar.Host() {
        @Override
        public void commitPending(String message, boolean sign) {
            commitFromBar(message, sign);
        }

        @Override
        public void savePending() {
            StampedDocumentCard.this.savePending();
        }

        @Override
        public void discardPending() {
            StampedDocumentCard.this.discardPending();
        }

        @Override
        public void restorePending() {
            StampedDocumentCard.this.restorePending();
        }

        @Override
        public void setSignsCommits(boolean sign) {
            setSignsAnnotations(sign);
        }
    });
    /** The lines edited and not committed, and the documents they are in, as the bar counts them. */
    private long editedLines;
    private int editedDocuments;
    /** The document the bar's message was typed for; another document starts with none. */
    private PublicId messageFor;
    private final Map<DocumentSurfaceView.Layer, CheckMenuItem> layerItems = new HashMap<>();
    private final Label footerIdentity = new Label();
    /** All the footer's line leaves out, for its tooltip. */
    private String statusDetail = "";
    /** The full SHA a click on the footer's identity copies, empty when the document names none. */
    private String footerSha = "";
    private VBox footer;
    private RepositoryPanel repositoryPanel;
    /** The strip that shows a file and its includes being materialized, with Pause, Resume and Stop. */
    private final MaterializeProgress materializing = new MaterializeProgress();
    private boolean pendingEdit;
    private DocumentSurfaceArea documentArea;
    private DocumentSurfaceView surface;

    /** @return the surface the document is read and edited on, for tests of its commands */
    DocumentSurfaceView surfaceView() {
        return surface;
    }
    private Map<String, PublicId> anchors = new LinkedHashMap<>();
    /** The host document: the one the person opened. */
    private StoredDocument shown;
    /** The time the shown document is read as of: {@link Long#MAX_VALUE} for the latest, else the view's past time. */
    private long shownAsOf = Long.MAX_VALUE;
    /** The document last opened, read again when the card refreshes, as when its view's time moves. */
    private PublicId reading;
    /** The host with its children shown in place. */
    private DocumentAssembly assembly;
    /** What was read for each member, by recorded path: committed numbers and text, pending edit, summaries. */
    private Map<String, Loaded> members = Map.of();
    /** Every member's summaries as one, for the surface's popovers and tooltips. */
    private CommitSummaries summaries = CommitSummaries.NONE;
    private String shownPath;
    private Path repoRoot;
    /** A report for the status line once the chooser's next open has drawn the document. */
    private String reportAfterOpen;
    /** What giving a file its repository did, for the report of the materialization that follows. */
    private String repositoryReport;
    /** A file asked for before the card was built. */
    private Path openWhenBuilt;
    private boolean built;

    private StampedDocumentCard(KometPreferences preferences) {
        super(preferences);
    }

    private StampedDocumentCard(KlPreferencesFactory preferencesFactory, KlArea.Factory areaFactory) {
        super(preferencesFactory, areaFactory);
    }

    @Override
    protected String cardTitle() {
        return CARD_NAME;
    }

    // ── as the body of a journal ──────────────────────────────────────────────

    /**
     * Whether this card is the body of a journal ({@link DocumentJournalBody}) rather than a card on a
     * journal's canvas. The journal's window is then the document's frame: the card has no tab, no outline
     * and no height of its own, its toolbar is the window's document bar, and the Reading view keeps the
     * document to its measure in the middle of the window.
     */
    private boolean bodyMode;

    /**
     * Makes the card that is a journal's body, restored from the node when the journal has shown it before.
     *
     * @param bodyNode     the journal body's preferences node; the card's own node is its child
     * @param journalTopic the journal's event topic
     * @return the card, to be bound once its parent context is seeded
     */
    static StampedDocumentCard forBody(KometPreferences bodyNode, UUID journalTopic) {
        boolean saved;
        try {
            saved = bodyNode.nodeExists(StampedDocumentCard.class.getSimpleName());
        } catch (java.util.prefs.BackingStoreException e) {
            throw new IllegalStateException("Could not read the document journal's preferences", e);
        }
        Factory factory = new Factory();
        StampedDocumentCard card = (StampedDocumentCard) (saved ? factory.restoreCard(bodyNode) : factory.createCard(bodyNode, journalTopic));
        card.setJournalTopic(journalTopic);
        card.bodyMode = true;
        // The journal hides its body and shows it again; the card keeps its settings either way.
        card.keepPreferencesWhenDetached();
        card.fxObject().getStyleClass().remove("dynamic-card-root");
        card.fxObject().getStyleClass().add("stamped-document-journal");
        card.body.getStyleClass().remove("dynamic-card-body");
        return card;
    }

    /**
     * Opens the file a new journal was made to show, in the Reading view, and has the card remember that
     * view: the choice is made before the card is built, when nothing yet records it.
     *
     * @param file the file
     */
    void openFirst(Path file) {
        preferences().put(PREF_VIEW, DocumentSurfaceView.View.READING.name());
        openReading(file);
    }

    /**
     * As {@link #openFirst(Path)}, for a document the knowledge base contains, named by its ID.
     *
     * @param document the document's ID
     */
    void openFirst(PublicId document) {
        preferences().put(PREF_VIEW, DocumentSurfaceView.View.READING.name());
        openReading(document);
    }

    /** @return whether this card fills a journal of its own rather than standing on a journal's canvas */
    public boolean fillsJournal() {
        return bodyMode;
    }

    /**
     * Closes this card's window on its journal's canvas, as its close control does. The document, and any
     * uncommitted edit of it, stay in the knowledge base. A card that fills a journal has no window of its
     * own to close, and stays.
     */
    public void closeWindow() {
        if (!bodyMode) {
            requestClose();
        }
    }

    /** @return the part of the card under its bars, where the document is: the journal floats its assistant button over its corner */
    javafx.scene.Node documentRegion() {
        return documentArea == null ? center : documentArea.surface().bodyRegion();
    }

    /** As a journal's body the card is not a window on a canvas: no move, no resize edges, no outline. */
    @Override
    protected boolean isWorkspaceWindow() {
        return !bodyMode;
    }

    /** As a journal's body the card has no tab: the journal's window names the document. */
    @Override
    protected void contributeToHeader(VBox headerBox, javafx.scene.layout.Region toolBar) {
        if (bodyMode) {
            fxObject().setTop(null);
        }
    }

    /** As a journal's body, keeps the Reading view to the document's measure; the other views take the window. */
    private void applyMeasure() {
        if (bodyMode && documentArea != null) {
            documentArea.surface().setMeasure(views.getValue() == DocumentSurfaceView.View.READING
                    ? network.ike.komet.document.surface.ReadingMeasure.documentSurface(
                            network.ike.komet.document.surface.MarkdownRichText.DEFAULT_BASE)
                    : -1);
        }
    }

    /** The card's help: the IKE Document card's topic in Using Komet, the user guide's book. */
    static final KlHelpTopic HELP_TOPIC = new KlHelpTopic(dev.ikm.komet.layout.help.KlHelp.USING_KOMET,
            "komet-stamped-document");

    @Override
    protected Optional<KlHelpTopic> helpTopic() {
        return Optional.of(HELP_TOPIC);
    }

    /** @return the name of the document shown, if one is */
    public Optional<String> currentDocument() {
        return Optional.ofNullable(documents.getValue());
    }

    /** @return the document as loaded from the store, if one is shown */
    public Optional<StoredDocument> shown() {
        return Optional.ofNullable(shown);
    }

    /** @return the working tree the shown document's file is known in, or {@code null} */
    public Path repoRoot() {
        return repoRoot;
    }

    /** @return the shown document's file relative to its repository root, when a working tree is known */
    public Optional<Path> currentFile() {
        return repoRoot == null || shownPath == null ? Optional.empty() : Optional.of(Path.of(shownPath));
    }

    /** @return the shown document's recorded path, which it has with no working tree too */
    @Override
    public Optional<String> documentPath() {
        return Optional.ofNullable(shownPath);
    }

    /**
     * @param file a file, by its full path
     * @return the live card showing the file, or {@code null}
     */
    public static StampedDocumentCard showingFile(Path file) {
        Path wanted = file.toAbsolutePath().normalize();
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card != null && card.onScreen() && card.fileOnDisk().filter(wanted::equals).isPresent()) {
                return card;
            }
        }
        return null;
    }

    /**
     * @param anchor a document's anchor
     * @return the card on screen showing that document, or null
     */
    public static StampedDocumentCard showingDocument(PublicId anchor) {
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card != null && card.onScreen() && card.shown != null && PublicId.equals(card.shown.anchor(), anchor)) {
                return card;
            }
        }
        return null;
    }

    /**
     * @param root a working tree
     * @return the live cards on that working tree
     */
    static List<StampedDocumentCard> onRepository(Path root) {
        Path wanted = root.toAbsolutePath().normalize();
        return OPEN.stream().map(WeakReference::get)
                .filter(card -> card != null && card.onScreen() && card.repoRoot != null
                        && card.repoRoot.toAbsolutePath().normalize().equals(wanted))
                .toList();
    }

    /** @return whether the card is in a window: a closed one stays in {@link #OPEN} until it is collected */
    private boolean onScreen() {
        return fxObject().getScene() != null;
    }

    /** @return the shown document's file in the working tree, when one holds it */
    private Optional<Path> fileOnDisk() {
        return currentFile().map(relative -> repoRoot.resolve(relative).toAbsolutePath().normalize()).filter(Files::isRegularFile);
    }

    /** Selects the shown document's file in the journal's Documents tray, or in the Finder for a card outside a journal. */
    private void showInNavigator() {
        if (shown != null && SharedDocuments.keptHereOnly(shown.anchor())) {
            if (!DocumentNavigatorTray.revealKept(fxObject(), shown.anchor())) {
                statusLine.setText("This card is not in a journal, whose Documents tray lists the documents saved only in this knowledge base.");
            }
            return;
        }
        Optional<Path> file = fileOnDisk();
        if (file.isEmpty()) {
            statusLine.setText("No working tree holds the shown document's file; Open file… names one.");
        } else if (!DocumentNavigatorTray.reveal(fxObject(), file.get())) {
            DocumentNavigatorTray.showInFinder(file.get());
        }
    }

    private void showInFinder() {
        Optional<Path> file = fileOnDisk();
        if (file.isEmpty()) {
            statusLine.setText("No working tree holds the shown document's file; Open file… names one.");
        } else {
            DocumentNavigatorTray.showInFinder(file.get());
        }
    }

    /** @return whether this card shows exactly that file of that repository */
    public boolean showsFile(Path root, Path file) {
        return repoRoot != null && shownPath != null && repoRoot.equals(root) && Path.of(shownPath).equals(file);
    }

    /** @return the assembly shown: the host with its children in place, if a document is shown */
    public Optional<DocumentAssembly> assembly() {
        return Optional.ofNullable(assembly);
    }

    /**
     * @return the selected lines as 1-based inclusive ranges of the committed file they lie in
     *         (the host's or a child's); empty without a selection, or when it spans two members
     */
    public List<int[]> selectedLineNumbers() {
        return located().map(l -> l.local().ranges(o -> committedNumber(l.member(), o))).orElse(List.of());
    }

    /** @return the file the selection lies in, relative to the repository root: a child's or the host's */
    public Optional<Path> selectedFile() {
        return located().map(l -> Path.of(l.member().path()));
    }

    /** The selection located to its one member, if there is one and it lies in one member. */
    private Optional<DocumentAssembly.Located> located() {
        if (surface == null || assembly == null) {
            return Optional.empty();
        }
        return surface.selection().flatMap(assembly::locate);
    }

    /** The committed line number of a member's line by its index in that member, or 0. */
    private int committedNumber(DocumentAssembly.Member member, int index) {
        Loaded loaded = members.get(member.path());
        if (loaded == null || index < 0 || index >= member.document().lines().size()) {
            return 0;
        }
        return committedNumber(member.document().lines().get(index), loaded.committedNumbers());
    }

    /**
     * The 1-based number of a line in the committed file, or 0 when the file does not hold it or
     * its text shown is an uncommitted edit: an annotation names committed text, so an edited
     * line is annotated once the edit is committed, as the ledger's banner always said.
     *
     * @param line      the line as shown
     * @param committed the committed numbers by nid
     * @return the number, or 0
     */
    static int committedNumber(StoredLine line, Map<Long, Integer> committed) {
        return DocumentSurfaceView.uncommitted(line) ? 0 : committed.getOrDefault(line.nid(), 0);
    }

    /** The surface ordinal of the host's line with that committed number, or -1. */
    private int ordinalOf(int number) {
        return assembly == null ? -1 : ordinalOf(assembly.host(), number);
    }

    /** The surface ordinal of a member's line with that committed number, or -1. */
    private int ordinalOf(DocumentAssembly.Member member, int number) {
        Loaded loaded = members.get(member.path());
        if (loaded == null) {
            return -1;
        }
        for (Map.Entry<Long, Integer> e : loaded.committedNumbers().entrySet()) {
            if (e.getValue() == number) {
                return surface.ordinal(member, e.getKey());              // in that showing of the file, when it is shown more than once
            }
        }
        return -1;
    }

    /**
     * Selects a range of the host file's committed lines, 1-based inclusive, as a person's drag
     * would. Public so the assistant's hand-off and UI automation can select without the pointer.
     *
     * @param from the first line
     * @param to   the last line
     * @return whether any of the lines is shown
     */
    public boolean selectLines(int from, int to) {
        LineSelection wanted = LineSelection.covering(List.of(new int[] {from, to}), this::ordinalOf);
        if (wanted == null) {
            return false;
        }
        surface.select(wanted);
        return true;
    }

    /**
     * Selects words in the view shown by what they say, as a drag across them does: for
     * automation, which has no pointer to drag.
     *
     * @param words the words as the view draws them, in one paragraph of one text
     * @param nth   which occurrence of them in the view, from 0
     * @return whether they were found and selected
     */
    public boolean selectWords(String words, int nth) {
        return surface != null && surface.selectWords(words, nth);
    }

    /**
     * Writes a mark over the words selected, as its key or the selection's bar does, for automation.
     *
     * @param mark the mark's name: BOLD, ITALIC, UNDERLINE, STRIKE, MONO, HIGHLIGHT or LINK
     * @return what the status line says once the mark is asked for
     */
    public String markSelection(String mark) {
        surface.markSelection(InlineMarks.valueOf(mark.strip().toUpperCase(java.util.Locale.ROOT)));
        return statusLine.getText();
    }

    /**
     * Selects a range of a member file's committed lines — the host's or a child's shown in
     * place — 1-based inclusive.
     *
     * @param file the file, relative to the repository root
     * @param from the first line
     * @param to   the last line
     * @return whether any of the lines is shown
     */
    public boolean selectLines(Path file, int from, int to) {
        if (assembly == null) {
            return false;
        }
        String path = file.toString().replace('\\', '/');
        // a file an abstract and the body both show: the lines are selected in the first showing that reads them
        for (DocumentAssembly.Member member : assembly.showings(path)) {
            LineSelection wanted = LineSelection.covering(List.of(new int[] {from, to}), n -> ordinalOf(member, n));
            if (wanted != null) {
                surface.select(wanted);
                return true;
            }
        }
        return false;
    }

    // ── go to a place (IKE-Network/ike-issues#1456) ──────────────────────────

    /** How tall a card opened for a go-to is, as one the Documents tray opens. */
    private static final double OPENED_FOR_GO_TO = 900;

    /**
     * A go-to that waits for its document to be drawn.
     *
     * @param file   the file being opened, by its full path; null when the document is opened by its anchor
     * @param anchor the document being opened; null when it is opened by its file
     * @param place  the place to go to in it
     * @param landed completed once the place stands in view, or once it is known that it will not
     */
    private record Arriving(Path file, PublicId anchor, DocumentPlace place, CompletableFuture<DocumentLanding> landed) { }

    /** The go-to waiting for its document to be drawn, or null. */
    private Arriving arriving;
    /** Where the last go-to landed in the assembly shown, put again when the document is drawn again before the reader moves. */
    private DocumentReference landedAt;
    /** The place that go-to put: while it is still the place last put, the reader has not been taken elsewhere. */
    private LinePlace landedPlace;

    /**
     * Where a reference's document is.
     *
     * @param anchor the document's anchor; null when only its file is known
     * @param stored whether the knowledge base holds the document, so it is read from there
     * @param file   its file by its full path, or null
     * @param path   its path in its repository, forward slashes; empty when it has none
     * @param reason why the reference names no document here; empty when it names one
     */
    private record Referred(PublicId anchor, boolean stored, Path file, String path, String reason) {

        static Referred none(String reason) {
            return new Referred(null, false, null, "", reason);
        }

        boolean found() {
            return anchor != null || file != null;
        }
    }

    /**
     * Goes to a place in the document shown: its lines become the selection, the first of them is
     * put in the middle of the view shown, whichever view that is, and the place is marked with the
     * eye and a highlight until the reader moves. Public so another card, a link and UI automation
     * go to a place the way the card's own lists do. Must be called on the JavaFX application
     * thread.
     *
     * @param place the place, in the document the card shows
     * @return what became of it, completed on the JavaFX application thread once the place stands in view
     */
    public CompletableFuture<DocumentLanding> goTo(DocumentPlace place) {
        return goTo(DocumentReference.here(place));
    }

    /**
     * Goes to the place a reference names. A reference with no document, or to a file the card
     * shows by its path in the repository, the document itself or one it includes, is gone to
     * where it is shown. A reference to another document opens that document on this card and goes
     * to the place once it is drawn; its document is found as an include's is, from the document
     * shown ({@link DocumentReference}).
     * Must be called on the JavaFX application thread.
     *
     * @param reference the reference
     * @return what became of it, completed on the JavaFX application thread once the place stands in view
     */
    public CompletableFuture<DocumentLanding> goTo(DocumentReference reference) {
        return goTo(reference, assembly == null ? "" : assembly.host().path(), false);
    }

    /**
     * Opens a file, as {@link #open(Path)} does, and goes to a place in it once it is drawn: one
     * call for a link, with nothing to wait for or ask again. A card that already shows the file
     * reads nothing again and goes to the place. Must be called on the JavaFX application thread.
     *
     * @param file  the file to open
     * @param place the place in it
     * @return what became of it, completed on the JavaFX application thread once the place stands in view,
     *         or once the file is known not to open; a file that has no commit waits for the reader's answer
     *         to the first commit the card offers
     */
    public CompletableFuture<DocumentLanding> openAt(Path file, DocumentPlace place) {
        Path wanted = file.toAbsolutePath().normalize();
        if (surface != null && shown != null && shownAsOf == Long.MAX_VALUE && fileOnDisk().filter(wanted::equals).isPresent()) {
            return goTo(place);
        }
        CompletableFuture<DocumentLanding> landed = await(new Arriving(wanted, null, place, new CompletableFuture<>()));
        if (surface == null) {
            openWhenBuilt = wanted;                                // not realized yet: its first refresh opens it
        } else {
            open(wanted);
        }
        return landed;
    }

    /**
     * Shows a document of the knowledge base, as {@link #open(PublicId)} does, and goes to a place
     * in it once it is drawn. A card that already shows the document goes to the place. Must be
     * called on the JavaFX application thread.
     *
     * @param anchor the document anchor's id
     * @param place  the place in it
     * @return what became of it, completed on the JavaFX application thread once the place stands in view,
     *         or once the document is known not to open
     */
    public CompletableFuture<DocumentLanding> openAt(PublicId anchor, DocumentPlace place) {
        if (surface != null && shown != null && PublicId.equals(shown.anchor(), anchor)) {
            return goTo(place);
        }
        CompletableFuture<DocumentLanding> landed = await(new Arriving(null, anchor, place, new CompletableFuture<>()));
        open(anchor);
        return landed;
    }

    /**
     * Shows a file at a place in a journal: on the card that already shows the file, which the
     * journal scrolls to, or on a new card in the Reading view. What a link to a document does.
     * Must be called on the JavaFX application thread.
     *
     * @param source       what asks, as the source of the event that makes a card
     * @param journalTopic the journal's event topic
     * @param file         the file
     * @param place        the place in it
     * @return what became of it, completed on the JavaFX application thread once the place stands in view
     */
    public static CompletableFuture<DocumentLanding> showAt(Object source, UUID journalTopic, Path file, DocumentPlace place) {
        StampedDocumentCard showing = showingFile(file);
        if (showing != null) {
            dev.ikm.komet.layout_engine.window.RevealWindowEvent.reveal(showing.fxObject());
            return showing.goTo(place);
        }
        return onNewCard(source, journalTopic, card -> card.openAt(file, place));
    }

    /**
     * Shows a document of the knowledge base at a place in a journal: on the card that already
     * shows it, or on a new card in the Reading view. Must be called on the JavaFX application
     * thread.
     *
     * @param source       what asks, as the source of the event that makes a card
     * @param journalTopic the journal's event topic
     * @param anchor       the document anchor's id
     * @param place        the place in it
     * @return what became of it, completed on the JavaFX application thread once the place stands in view
     */
    public static CompletableFuture<DocumentLanding> showAt(Object source, UUID journalTopic, PublicId anchor, DocumentPlace place) {
        StampedDocumentCard showing = showingDocument(anchor);
        if (showing != null) {
            dev.ikm.komet.layout_engine.window.RevealWindowEvent.reveal(showing.fxObject());
            return showing.goTo(place);
        }
        return onNewCard(source, journalTopic, card -> card.openAt(anchor, place));
    }

    /**
     * Shows a document on a card of its own in the journal of the card that shows another
     * document, and has that journal's Documents tray list it. Must be called on the JavaFX
     * application thread.
     *
     * @param beside   the anchor of a document a card on screen shows
     * @param document the anchor of the document to show
     * @return false when no card on screen shows the first document, and nothing was shown
     */
    static boolean showBeside(PublicId beside, PublicId document) {
        StampedDocumentCard showing = showingDocument(beside);
        if (showing == null || showing.journalTopic() == null) {
            return false;
        }
        DocumentNavigatorTray.keptChanged(showing.fxObject(), document);
        showAt(showing.fxObject(), showing.journalTopic(), document, DocumentPlace.top());
        return true;
    }

    private static CompletableFuture<DocumentLanding> onNewCard(Object source, UUID journalTopic,
                                                                 java.util.function.Function<StampedDocumentCard, CompletableFuture<DocumentLanding>> open) {
        CompletableFuture<DocumentLanding> landed = new CompletableFuture<>();
        dev.ikm.tinkar.events.EvtBusFactory.getDefaultEvtBus().publish(journalTopic, new dev.ikm.komet.layout_engine.host.MakeCardWindowEvent(source,
                dev.ikm.komet.layout_engine.host.MakeCardWindowEvent.CREATE_NEW, Factory.class.getName(), null,
                network.ike.komet.document.surface.ReadingMeasure.documentWindow(network.ike.komet.document.surface.MarkdownRichText.DEFAULT_BASE),
                OPENED_FOR_GO_TO,
                made -> Platform.runLater(() -> {
                    StampedDocumentCard card = (StampedDocumentCard) made;
                    card.views.select(DocumentSurfaceView.View.READING);
                    open.apply(card).whenComplete((landing, failure) -> {
                        if (failure != null) {
                            landed.completeExceptionally(failure);
                        } else {
                            landed.complete(landing);
                        }
                    });
                    dev.ikm.komet.layout_engine.window.RevealWindowEvent.reveal(card.fxObject());
                })));
        return landed;
    }

    /**
     * Goes to a reference read from a file of the assembly shown.
     *
     * @param from        the path of the member the reference is read from: what a reference with no document is in,
     *                    and what another document's path is found from
     * @param anotherCard whether another document is shown on a card of its own, as a click on a
     *                    reference shows it, rather than on this card
     */
    private CompletableFuture<DocumentLanding> goTo(DocumentReference reference, String from, boolean anotherCard) {
        if (surface != null && assembly != null && shown != null) {
            String path = reference.here() ? from : reference.document();
            // a path read from a file's text is found from that file's folder, so only a caller's is first a path shown here
            if (reference.here() || !anotherCard && !assembly.showings(path).isEmpty()) {
                return find(path, reference.place()).thenCompose(found -> {
                    List<DocumentAssembly.Member> showings = assembly.showings(path);
                    if (found.outcome() == DocumentPlaces.Outcome.NOT_SHOWN_HERE && !showings.isEmpty()
                            && showings.stream().noneMatch(DocumentAssembly.Member::whole)) {
                        // the document shows a part of the file that leaves the place out: the file itself has it
                        PublicId whole = showings.getFirst().document().anchor();
                        Path file = repoRoot == null ? null : repoRoot.resolve(path).toAbsolutePath().normalize();
                        return follow(new Referred(whole, true, file != null && Files.isRegularFile(file) ? file : null, path, ""), reference, anotherCard);
                    }
                    return land(found, reference, path);
                });
            }
        } else if (reference.here()) {
            return notLanded(reference, "No document is shown.");
        }
        DocumentAssembly in = assembly;
        List<String> lines = in == null ? List.of() : in.showings(from).stream().findFirst().orElse(in.host())
                .document().lines().stream().map(StoredLine::text).toList();
        Path root = repoRoot;
        long person = editCoordinate().getAuthorNidForChanges();
        String said = statusLine.getText();
        String finding = "Finding " + reference.document() + " …";
        statusLine.setText(finding);
        return CompletableFuture.supplyAsync(() -> refer(reference.document(), from, lines, root, person))
                .handle((referred, failure) -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        LOG.info("Finding the document {} failed", reference.document(), cause);
                        return Referred.none("Could not find " + reference.document() + ": " + cause.getMessage());
                    }
                    return referred;
                })
                .thenComposeAsync(referred -> {
                    if (finding.equals(statusLine.getText())) {
                        statusLine.setText(said);                      // found or not, what follows says what there is to say
                    }
                    return follow(referred, reference, anotherCard);
                }, Platform::runLater);
    }

    /**
     * Follows a reference to another document that the reader clicked in the Reading view: the
     * card that already shows the document is shown, or a new card of this journal opens it, and
     * either goes to the place the reference names.
     */
    @Override
    public void followReference(String written, DocumentAssembly.Member member) {
        DocumentReference reference;
        try {
            reference = DocumentReference.parse(written);
        } catch (IllegalArgumentException namesNothing) {
            statusLine.setText("The reference names no document: " + written);
            return;
        }
        goTo(reference, member != null ? member.path() : assembly == null ? "" : assembly.host().path(), true)
                .whenComplete((landing, failure) -> {
                    if (failure != null) {
                        LOG.warn("Following the reference {} failed", written, failure);
                        Platform.runLater(() -> statusLine.setText("The reference could not be followed: " + written));
                    }
                });
    }

    /** Goes to a place in a document found for a reference: where this card shows it, else on this card or another. */
    private CompletableFuture<DocumentLanding> follow(Referred referred, DocumentReference reference, boolean anotherCard) {
        if (!referred.found()) {
            return notLanded(reference, referred.reason());
        }
        if (assembly != null && surface != null) {
            // shown here after all, under the path the reference came to: the document itself, or a file it includes whole
            for (DocumentAssembly.Member member : assembly.members()) {
                boolean same = referred.anchor() != null ? PublicId.equals(member.document().anchor(), referred.anchor())
                        : repoRoot != null && !member.path().isEmpty() && repoRoot.resolve(member.path()).toAbsolutePath().normalize().equals(referred.file());
                if (same && member.whole()) {
                    return find(member.path(), reference.place()).thenCompose(found -> land(found, reference, member.path()));
                }
            }
        }
        // a file is opened as Open file… opens it, read up to its repository's last commit before it is drawn, so it is
        // drawn once; the knowledge base's copy is shown only when there is no file to read
        boolean fromStore = referred.file() == null;
        if (anotherCard && journalTopic() != null) {
            statusLine.setText("Shown on its own card: " + (referred.path().isEmpty() ? reference.document() : referred.path()));
            return fromStore ? showAt(fxObject(), journalTopic(), referred.anchor(), reference.place())
                    : showAt(fxObject(), journalTopic(), referred.file(), reference.place());
        }
        return fromStore ? openAt(referred.anchor(), reference.place()) : openAt(referred.file(), reference.place());
    }

    /**
     * Finds a reference's document as an include's target is found ({@link IncludeResolver}): by
     * its identity, or by its path through the attribute entries of the file the reference is read
     * from, the AsciiDoc roots, and that file's folder, among the committed files of the working
     * tree and of the trees beside it; with no working tree, among the paths the knowledge base
     * records. A path no file is found at that way is read as a path in the repository, as an
     * annotation names its file. Off the FX thread: it reads the knowledge base and asks git.
     */
    private static Referred refer(String target, String from, List<String> fromLines, Path root, long personNid) {
        if (IncludeResolver.byIdentity(target)) {
            Optional<UUID> identity = IncludeResolver.identity(target);
            if (identity.isEmpty()) {
                return Referred.none(target + " names no document ID.");
            }
            Optional<DocumentIdentity.Found> found = DocumentIdentity.readIn(identity.get(), personNid);
            if (found.isEmpty()) {
                return Referred.none("No document with ID " + identity.get() + " is in this knowledge base.");
            }
            return found.get().absent().isEmpty() ? new Referred(found.get().anchor(), true, null, found.get().path(), "")
                    : Referred.none(found.get().absent() + ".");
        }
        Path given;
        try {
            given = Path.of(target);
        } catch (java.nio.file.InvalidPathException notAPath) {
            return Referred.none(target + " is not a path.");
        }
        if (given.isAbsolute()) {
            return Files.isRegularFile(given) ? new Referred(null, false, given.normalize(), "", "") : Referred.none("No file " + given + ".");
        }
        List<Path> trees = new ArrayList<>();
        if (root != null) {
            trees.add(root);
            trees.addAll(WorkingTrees.beside(root).trees());
        }
        Map<Path, java.util.Set<String>> committed = new HashMap<>();
        java.util.function.Function<Path, java.util.Set<String>> committedPaths = tree -> committed.computeIfAbsent(tree, t -> {
            try {
                return new java.util.LinkedHashSet<>(GitOperations.committedPaths(t));
            } catch (IOException e) {
                LOG.warn("Listing the committed files of {} failed: {}", t, e.getMessage());
                return java.util.Set.of();
            }
        });
        Map<String, List<PublicId>> recorded = root == null ? GitDocumentMaterializer.storedDocumentsByPath() : Map.of();
        java.util.function.Predicate<Path> exists = candidate -> {
            String path = candidate.toString().replace('\\', '/');
            return root == null ? recorded.containsKey(path) : trees.stream().anyMatch(tree -> committedPaths.apply(tree).contains(path));
        };
        java.util.function.Function<String, List<Path>> underRoots = rest -> {
            if (root == null) {
                return IncludeResolver.endingWith(recorded.keySet(), rest);
            }
            for (Path tree : trees) {
                List<Path> found = IncludeResolver.endingWith(committedPaths.apply(tree), rest);
                if (!found.isEmpty()) {
                    return found;
                }
            }
            return List.of();
        };
        Path including = Path.of(from == null || IncludeResolver.byIdentity(from) ? "" : from);
        IncludeResolver.Resolution resolution = IncludeResolver.resolveTarget(root != null ? root : Path.of("/").toAbsolutePath(), including,
                IncludeResolver.attributeEntries(fromLines), target, exists, underRoots);
        Optional<Path> resolved = resolution.resolved();
        if (resolved.isEmpty() && !given.normalize().startsWith("..") && exists.test(given.normalize())) {
            resolved = Optional.of(given.normalize());             // not beside the file it is read from: a path in the repository, as an annotation names its file
        }
        if (resolved.isEmpty()) {
            return Referred.none("No document " + target + ": " + resolution.reason() + ".");
        }
        String path = resolved.get().toString().replace('\\', '/');
        if (root == null) {
            return new Referred(recorded.get(path).getFirst(), true, null, path, "");
        }
        for (Path tree : trees) {
            if (committedPaths.apply(tree).contains(path)) {
                PublicId anchor = GitDocumentMaterializer.documentAnchor(tree, path);
                boolean stored = GitDocumentMaterializer.recordedPath(anchor).isPresent();
                Path file = tree.resolve(path).toAbsolutePath().normalize();
                if (!stored && !Files.isRegularFile(file)) {
                    return Referred.none(path + " is committed in " + tree.getFileName() + ", and its file is not in the working tree.");
                }
                return new Referred(anchor, stored, Files.isRegularFile(file) ? file : null, path, "");
            }
        }
        return Referred.none("No document " + target + " is committed here.");
    }

    /**
     * Where a place stands in the assembly shown. Lines named at a commit are found by the file as
     * it stood then, which is read off the FX thread; every other place is found at once.
     *
     * @return where it stands, completed on the JavaFX application thread
     */
    private CompletableFuture<DocumentPlaces.Found> find(String path, DocumentPlace place) {
        DocumentPlaces.Components components = id -> PrimitiveData.get().hasPublicId(id)
                ? java.util.OptionalLong.of(PrimitiveData.nid(id)) : java.util.OptionalLong.empty();
        if (!(place instanceof DocumentPlace.Lines lines) || !lines.atRevision()) {
            return CompletableFuture.completedFuture(DocumentPlaces.find(assembly, path, place, this::ordinalOf, (member, revision) -> Optional.empty(), components));
        }
        List<DocumentAssembly.Member> showings = path == null || path.isEmpty() ? List.of(assembly.host()) : assembly.showings(path);
        Map<String, Loaded> read = members;
        Path root = repoRoot;
        return CompletableFuture.supplyAsync(() -> {
            Map<String, List<StoredLine>> then = new HashMap<>();
            for (DocumentAssembly.Member member : showings) {
                try {
                    linesAt(member, read.get(member.path()), root, lines.revision()).ifPresent(past -> then.put(member.path(), past));
                } catch (RuntimeException unread) {
                    LOG.info("Reading {} as of commit {} failed: {}", member.path(), lines.revision(), unread.getMessage());
                }
            }
            return then;
        }).thenApplyAsync(then -> assembly == null ? DocumentPlaces.Found.not(DocumentPlaces.Outcome.NOT_FOUND, "No document is shown.")
                : DocumentPlaces.find(assembly, path, place, this::ordinalOf, (member, revision) -> Optional.ofNullable(then.get(member.path())), components),
                Platform::runLater);
    }

    /** The lines of a member's file as it stood at a commit, when the commit's time can be told. Off the FX thread. */
    private static Optional<List<StoredLine>> linesAt(DocumentAssembly.Member member, Loaded loaded, Path root, String revision) {
        if (member.document().anchor() == null) {
            return Optional.empty();
        }
        java.util.OptionalLong time = commitTime(member.document().anchor(), loaded, root, revision);
        if (time.isEmpty()) {
            return Optional.empty();
        }
        return GitDocumentMaterializer.load(member.document().anchor(), false, time.getAsLong()).map(StoredDocument::lines);
    }

    /**
     * The time of a commit, as the STAMPs of the lines it wrote carry it: from the knowledge base,
     * which names the commits that changed the file, each at the time it is stored under; else from
     * what the card read of the file's commits; else from the repository, since a commit an
     * annotation names need not be one that changed the file. The first two give a commit that git
     * dates in the same second as the one before it a time of its own; git gives the second alone.
     */
    private static java.util.OptionalLong commitTime(PublicId anchor, Loaded loaded, Path root, String revision) {
        if (revision == null || !revision.matches("[0-9a-fA-F]{4,64}")) {
            return java.util.OptionalLong.empty();                 // only a commit's id is given to git
        }
        java.util.OptionalLong stored = GitDocumentMaterializer.commitTime(anchor, revision);
        if (stored.isPresent()) {
            return stored;
        }
        if (loaded != null) {
            for (Map.Entry<String, design.knowledge.stamp.adoc.model.StampRecord> known : loaded.summaries().records().entrySet()) {
                if (sameCommit(known.getKey(), revision)) {
                    return java.util.OptionalLong.of(known.getValue().time().toEpochMilli());
                }
            }
        }
        if (root != null) {
            try {
                GitOperations.Run run = GitOperations.git(root, "log", "-1", "--format=%at", revision);
                if (run.ok()) {
                    return java.util.OptionalLong.of(Long.parseLong(run.output().strip()) * 1000);
                }
            } catch (IOException | NumberFormatException untold) {
                LOG.info("The time of commit {} could not be read from {}: {}", revision, root, untold.getMessage());
            }
        }
        return java.util.OptionalLong.empty();
    }

    /** Puts a place found in view, selects its lines and marks it; or says why it was not found. */
    private CompletableFuture<DocumentLanding> land(DocumentPlaces.Found found, DocumentReference reference, String path) {
        if (!found.found()) {
            return notLanded(reference, found.said());
        }
        CompletableFuture<DocumentLanding> landed = new CompletableFuture<>();
        Runnable stands = () -> landed.complete(new DocumentLanding(true, reference, found.said()));
        if (reference.place() instanceof DocumentPlace.Top) {
            landedAt = null;
            landedPlace = null;
            placeLine(new LinePlace(found.first(), 0), PlaceWords.NONE, false, stands);
        } else {
            surface.goTo(found.first(), found.last());
            LinePlace place = new LinePlace(found.first(), LinePlace.MIDDLE);
            landedAt = new DocumentReference(path, reference.place());
            landedPlace = place;
            placeLine(place, new PlaceWords("", found.last()), true, stands);
        }
        readingAt(found.first());
        if (!found.said().isEmpty()) {
            statusLine.setText(found.said());
        }
        return landed;
    }

    private CompletableFuture<DocumentLanding> notLanded(DocumentReference reference, String why) {
        if (statusLine != null && why != null && !why.isBlank()) {
            statusLine.setText(why);
        }
        return CompletableFuture.completedFuture(new DocumentLanding(false, reference, why == null ? "" : why));
    }

    /** Has a go-to wait for its document; one that was waiting will not land. */
    private CompletableFuture<DocumentLanding> await(Arriving next) {
        notArrived("Another document was asked for before this one was drawn.");
        arriving = next;
        return next.landed();
    }

    /** The go-to waiting for a document, if there is one, will not land: its document did not open. */
    private void notArrived(String why) {
        Arriving waiting = arriving;
        arriving = null;
        if (waiting != null) {
            waiting.landed().complete(new DocumentLanding(false, DocumentReference.here(waiting.place()), why));
        }
    }

    /**
     * A document has been drawn: the go-to that waited for it goes to its place, and with none
     * waiting, the place the last go-to landed at is put again when the same document was drawn
     * again and the reader has not moved, as when its repository had moved on and it was read anew.
     *
     * @param again    whether the document drawn is the one that was shown
     * @param eyeShown whether the eye stood at a place before the drawing: it goes as soon as the reader moves
     */
    private void arrive(boolean again, boolean eyeShown) {
        Arriving waiting = arriving;
        if (waiting != null) {
            boolean awaited = waiting.file() != null ? fileOnDisk().filter(waiting.file()::equals).isPresent()
                    : PublicId.equals(shown.anchor(), waiting.anchor())
                    || DocumentIdentity.replacedBy(waiting.anchor()).filter(now -> PublicId.equals(now, shown.anchor())).isPresent();
            if (awaited) {
                arriving = null;
                Platform.runLater(() -> goTo(waiting.place()).whenComplete((landing, failure) -> {
                    if (failure != null) {
                        waiting.landed().completeExceptionally(failure);
                    } else {
                        waiting.landed().complete(landing);
                    }
                }));
            } else if (!again) {
                notArrived("Another document was opened.");
            }
            return;
        }
        if (!again) {
            landedAt = null;
            landedPlace = null;
        } else if (eyeShown && landedAt != null && landedPlace != null && landedPlace == lastPlaced) {
            DocumentReference back = landedAt;
            Platform.runLater(() -> {
                if (assembly != null && !assembly.showings(back.document()).isEmpty()) {
                    find(back.document(), back.place()).thenAccept(found -> {
                        if (found.found()) {
                            land(found, back, back.document());
                        }
                    });
                }
            });
        }
    }

    // ── toolbar ───────────────────────────────────────────────────────────────

    @Override
    protected void buildToolbarControls(HBox toolBar) {
        documents.setId("stampedDocumentChooser");
        documents.setTooltip(new Tooltip("The documents the knowledge base holds"));
        documents.setMaxWidth(300);
        documents.getStyleClass().add("stamped-toolbar-control");
        documents.setPromptText("No documents");
        documents.getItems().addListener((javafx.collections.ListChangeListener<String>) change ->
                documents.setPromptText(documents.getItems().isEmpty() ? "No documents" : "Choose a document"));
        documents.getSelectionModel().selectedItemProperty().addListener((obs, was, is) -> {
            if (listingShown) {
                return;                                    // the chooser catching up with a document already shown
            }
            if (is != null && anchors.containsKey(is)) {
                preferences().put(PREF_DOCUMENT, is);
                syncPreferences();
                String report = reportAfterOpen;
                reportAfterOpen = null;
                open(anchors.get(is), report, null);
            }
        });
        views.setId("stampedDocumentViews");
        views.valueProperty().addListener((obs, was, is) -> {
            preferences().put(PREF_VIEW, is.name());
            syncPreferences();
            if (surface != null) {
                // the line the reader is looking at, read while the view they are leaving still shows it, is put
                // where it stood in the view they come to, so they need not look for their place (LinePlace)
                Optional<LinePlace> place = places.take(linePlace());
                PlaceWords words = placeWords(place);                  // the words selected, read before the view that draws them goes
                applyMeasure();
                surface.setView(is);
                showCenter(is);
                place.ifPresent(at -> placeLine(at, words, true));
                find(false);                                       // the matches are of the view shown
            }
        });
        // A click in the document takes Show's marks away, as a click past a search's highlight does.
        fxObject().addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, e -> clearShown());
        across.setId("stampedDocumentPagesAcross");
        across.setVisible(false);
        across.setManaged(false);
        across.valueProperty().addListener((obs, was, is) -> {
            preferences().put(PREF_PAGES_ACROSS, is.name());
            syncPreferences();
            if (pageStack != null) {
                pageStack.setTwoAcross(twoPages());
                showPageIndicator();
            }
        });
        modes.setId("stampedDocumentGraphModes");
        modes.setVisible(false);
        modes.setManaged(false);
        modes.valueProperty().addListener((obs, was, is) -> {
            preferences().put(PREF_GRAPH_MODE, is.name());
            syncPreferences();
            if (graph != null) {
                // the tree is built again in another mode: the row the reader was looking at is put back by its line
                Optional<LinePlace> place = surface != null && surface.view() == DocumentSurfaceView.View.GRAPH
                        ? places.take(graph.linePlace()) : Optional.empty();
                PlaceWords words = placeWords(place);
                graph.setMode(is);
                place.ifPresent(at -> placeLine(at, words, true));
                find(false);                                       // the tree is built again: its rows are found again
            }
        });
        layerMenu.setId("stampedDocumentLayerMenu");
        Icons.iconOnly(layerMenu, "mdi2l-layers-outline", "What the Provenance layer draws over the document");
        layerMenu.getStyleClass().add("stamped-toolbar-control");
        for (DocumentSurfaceView.Layer layer : DocumentSurfaceView.Layer.values()) {
            CheckMenuItem item = new CheckMenuItem(switch (layer) {
                case DATES -> "Dates";
                case STAMPS -> "Stamps";
                case COMMENTS -> "Comments";
                case TINTS -> "Commit tints";
                case REVIEW_QUEUE -> "Review queue";
                case ANNOTATION_MARKS -> "Annotation marks";
                case LEFT_OUT -> "Passages left out";
                case BOOKMARKS -> "Bookmarks";
            });
            item.setId("stampedDocumentLayer" + layer.name());
            item.setSelected(preferences().getBoolean(PREF_LAYER + layer.name(), layer != DocumentSurfaceView.Layer.TINTS && layer != DocumentSurfaceView.Layer.REVIEW_QUEUE
                    && layer != DocumentSurfaceView.Layer.LEFT_OUT));
            item.selectedProperty().addListener((obs, was, is) -> {
                preferences().putBoolean(PREF_LAYER + layer.name(), is);
                syncPreferences();
                if (surface != null) {
                    surface.setLayer(layer, is);
                    if (layer == DocumentSurfaceView.Layer.LEFT_OUT && assembly != null) {
                        // this layer changes what the Reading view is made of: the document is drawn again, where the reader stood
                        surface.show(assembly);
                        find(false);
                        if (surface.view() == DocumentSurfaceView.View.PAGE_LAYOUT) {
                            buildPages();
                        }
                    }
                }
                if (graph != null) {
                    graph.relayer();
                }
            });
            layerItems.put(layer, item);
            layerMenu.getItems().add(item);
        }
        sentencesItem.setId("stampedDocumentGraphSentences");
        sentencesItem.setSelected(preferences().getBoolean(PREF_GRAPH_SENTENCES, true));
        sentencesItem.selectedProperty().addListener((obs, was, is) -> {
            preferences().putBoolean(PREF_GRAPH_SENTENCES, is);
            syncPreferences();
            if (graph != null) {
                graph.setSentences(is);
                find(false);
            }
        });
        layerMenu.getItems().addAll(new SeparatorMenuItem(), sentencesItem);
        overflow.setId("stampedDocumentOverflow");
        lineBreaksOnSaveItem.setId("stampedDocumentLineBreaksOnSave");
        lineBreaksOnSaveItem.setSelected(DocumentLineBreaks.onSave());
        lineBreaksOnSaveItem.selectedProperty().addListener((obs, was, is) -> {
            if (is != DocumentLineBreaks.onSave()) {
                DocumentLineBreaks.setOnSave(is);
            }
        });
        Icons.iconOnly(overflow, "mdi2d-dots-horizontal", "Verbs that act on the whole document");
        overflow.getStyleClass().add("stamped-toolbar-control");
        overflow.getItems().addAll(
                item("Find… (⌘F)", "stampedDocumentFind", "Find text in the document: Return goes to the next match, Shift-Return to the one before", this::showFind),
                item("Find and Replace… (⌥⌘F)", "stampedDocumentFindReplace", "Find text and put other words in its place, one match at a time or all of them", this::showReplace),
                new SeparatorMenuItem(),
                // Semantic line breaks (IKE-Network/ike-issues#1439): one chunk of meaning to a line, as the doc build keeps topics
                item("Semantic Line Breaks", "stampedDocumentLineBreaks", "Put the prose of this document's own file in the form of semantic line breaks, as a pending edit", () -> lineBreaks(false)),
                lineBreaksIncludedItem,
                lineBreaksOnSaveItem,
                new SeparatorMenuItem(),
                zoomItem(),
                new SeparatorMenuItem(),
                item("Show in Navigator", "stampedDocumentShowInNavigator", "Select the document's file in the journal's Documents tray", this::showInNavigator),
                fileItem(item("Show in Finder", "stampedDocumentShowInFinder", "Show the document's file in the Finder", this::showInFinder)),
                new SeparatorMenuItem(),
                item("Open file…", "stampedDocumentOpenFile", "Choose an .adoc file; it is materialized if the store lacks it, one in a folder without git is read as one version, and one with no commit yet in a repository is offered a first commit", this::chooseFile),
                item("New Document", "stampedDocumentNewDocument", "Start a document saved only in this knowledge base, not in a separate file, and show it here", this::newDocument),
                copyItem,
                item("Refresh", "stampedDocumentRefresh", "Re-read the documents the store holds, and the one shown", this::refresh),
                keptExportItem,
                moveItem,
                fileItem(item("Export…", "stampedDocumentExport", "Write the document from the store back into a repository's working tree at its recorded path, and compare it with HEAD", this::chooseExportTarget)),
                item("Print to PDF…", "stampedDocumentPrintPdf", "Save the document, with the documents it includes, as a PDF where you choose, compiled by your installed typst, and open it", this::chooseAndPrint),
                new SeparatorMenuItem(),
                fileItem(item("Materialize", "stampedDocumentMaterialize", "Write the commits the knowledge base lacks of this file and of every file it includes, each as its own document", this::materialize)),
                fileItem(item("Rebuild from Git", "stampedDocumentRebuild", "Remove this document from the knowledge base and read it in again from git, which contains everything the document has", this::rebuildFromGit)),
                fileItem(item("Start Git History", "stampedDocumentStartGit", "Make the folder of a document read from a folder without git a repository, with the file as its first commit, and read the document in again from git", this::startGitHistory)),
                addIdItem,
                sharingItem(DocumentSharing.Gesture.SHARE, "stampedDocumentShare"),
                sharingItem(DocumentSharing.Gesture.MAKE_LOCAL, "stampedDocumentMakeLocal"),
                sharingItem(DocumentSharing.Gesture.DELETE, "stampedDocumentDelete"),
                trashItem,
                fileItem(item(DocumentRemoval.TITLE, "stampedDocumentRemove", "Remove this document, with its annotations, from the knowledge base. Its file stays where it is, and opening the file reads it back in", this::removeFromKnowledgeBase)),
                item("Remove Superseded Documents", "stampedDocumentRemoveSuperseded", "Delete the prose-element documents that vertex documents of the same working tree and path replace", this::removeSuperseded),
                new SeparatorMenuItem(),
                item("Show history", "stampedDocumentHistory", "The STAMPs of the selected lines, or of the whole document, in order", this::showHistory),
                new SeparatorMenuItem(),
                item("Go to page…", "stampedDocumentGoToPage", "Scroll the Page layout to a page by its number", this::goToPage));
        // the commands that other plugins add for the document shown, after the ways to write it out
        for (DocumentCommand command : DocumentCommand.provided(DocumentCommand.Place.CARD)) {
            MenuItem commandItem = item(command.label(), command.id(), command.tooltip(), () -> command.run(commandContext()));
            int after = 0;
            while (after < overflow.getItems().size() && !"stampedDocumentPrintPdf".equals(overflow.getItems().get(after).getId())) {
                after++;
            }
            overflow.getItems().add(Math.min(after + 1 + commandItems.size(), overflow.getItems().size()), commandItem);
            commandItems.put(command, commandItem);
        }
        // What sharing offers follows what the shown document is.
        overflow.setOnShowing(e -> {
            Optional<DocumentCommand.Shown> commandShown = commandItems.isEmpty() ? Optional.empty() : commandContext().shown();
            commandItems.forEach((command, commandItem) -> commandItem.setVisible(commandShown.isPresent() && command.offered(commandShown.get())));
            sharingItems.forEach((gesture, item) -> item.setVisible(shown != null && gesture.offered(shown.anchor())));
            lineBreaksIncludedItem.setVisible(members.size() > 1);
            lineBreaksOnSaveItem.setSelected(DocumentLineBreaks.onSave());
            // a document saved only in this knowledge base has no file for these to act on, and is copied from no other
            boolean keptHere = shown != null && SharedDocuments.keptHereOnly(shown.anchor());
            fileItems.forEach(item -> item.setVisible(!keptHere));
            copyItem.setVisible(shown != null && !keptHere);
            trashItem.setVisible(keptHere);
            keptExportItem.setVisible(keptHere);
            moveItem.setVisible(keptHere);
            // a document saved in a file, not shared, whose header names no document ID yet (decision 5)
            addIdItem.setVisible(shown != null && !keptHere && repoRoot != null && VertexReader.isVertexDocument(shown.anchor())
                    && !SharedDocuments.shared(shown.anchor())
                    && DocumentIdentity.declared(shown.lines().stream().map(StoredLine::text).toList()).isEmpty());
        });
        attributesMenu.setId("stampedDocumentAttributes");
        overflow.getItems().addAll(new SeparatorMenuItem(), attributesMenu);
        fillAttributesMenu();
        // Nothing here settles a pending edit: that is the bar's, at the bottom of the card.
        sideButton.setId("stampedDocumentSidePanelButton");
        Icons.iconOnly(sideButton, "mdi2t-table-of-contents", "Show or hide the side panel: the document's contents, figures, tables, index and bookmarks");
        sideButton.getStyleClass().add("stamped-toolbar-control");
        sideButton.setSelected(preferences().getBoolean(PREF_SIDE_OPEN, false));
        sideButton.selectedProperty().addListener((obs, was, is) -> {
            preferences().putBoolean(PREF_SIDE_OPEN, is);
            syncPreferences();
            showSidePanel(is);
        });
        toolBar.getChildren().addAll(coordinateButton(), sideButton, documents, views, modes, across, layerMenu, overflow);
        // Names beside the icons while the card is wide enough for them; icons alone when it is not.
        fxObject().widthProperty().addListener((obs, was, is) -> labelToolbar());
        modes.visibleProperty().addListener((obs, was, is) -> labelToolbar());
        across.visibleProperty().addListener((obs, was, is) -> labelToolbar());
        labelToolbar();
    }

    /**
     * The card's view coordinates, as the assistant card shows them: the view the document is read
     * under, its time among them. Moving the time refreshes the card, as any change of its view
     * does, which reads the document again as it stood then.
     */
    private MenuButton coordinateButton() {
        MenuButton button = new MenuButton();
        button.setId("stampedDocumentCoordinates");
        button.getStyleClass().add("coordinate");
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setTooltip(new Tooltip("Coordinates: the view the document is read under; its time reads the document as it stood then"));
        if (getCardViewProperties() == null) {
            button.setDisable(true);
            return button;
        }
        ViewOptionsPopupHelper.setupViewCoordinateOptionsPopup(getCardViewProperties(),
                FilterOptionsPopup.FILTER_TYPE.CHAPTER_WINDOW, fxObject(), button, () -> { });
        wireCoordinateOverrideIndicator(button);
        return button;
    }

    /** Shows each toolbar control's name beside its icon when the card is wide enough, its icon alone otherwise. */
    private void labelToolbar() {
        double needed = across.isVisible() ? LABELED_TOOLBAR_WIDTH_WITH_PAGES
                : modes.isVisible() ? LABELED_TOOLBAR_WIDTH_WITH_MODES : LABELED_TOOLBAR_WIDTH;
        boolean compact = fxObject().getWidth() < needed;
        views.setCompact(compact);
        modes.setCompact(compact);
        across.setCompact(compact);
        Icons.compact(layerMenu, compact);
        Icons.compact(overflow, compact);
    }

    // ── find ──────────────────────────────────────────────────────────────────

    private final HBox replaceBar = new HBox(6);
    private final javafx.scene.control.TextField replaceField = new javafx.scene.control.TextField();
    private final Button replaceOne = findButton("Replace", "stampedDocumentReplace", "Put these words in place of the match shown, and go to the next (Return)", this::replaceFound);
    private final Button replaceEvery = findButton("Replace All", "stampedDocumentReplaceAll", "Put these words in place of every match, as edits you can commit or discard", this::replaceAll);
    /** What a replacement does once its edit is saved and the document is read again; null when none is under way. */
    private Runnable afterRead;
    /** What is told when the reading that follows an edit fails, so that whoever waits on the reading does not wait for ever. */
    private Runnable notRead;

    // ── undo and redo of pending edits ────────────────────────────────────────

    /**
     * One file's lines changed by a pending edit: where, the lines that stood there, and the lines
     * that stand there since. Whatever made the edit, typing, a mark, Insert, Delete block, a
     * structured block's control, the Assistant, it is read from the document as it was read
     * again, so every edit is taken back the same way.
     */
    private record FileChange(String path, PublicId file, int at, List<String> before, List<String> after) { }

    /** How many edits are kept to take back. */
    private static final int UNDO_LIMIT = 200;
    private final java.util.ArrayDeque<List<FileChange>> undo = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<List<FileChange>> redo = new java.util.ArrayDeque<>();
    /** By path: each file's lines as the document shown was last read. */
    private Map<String, List<String>> fileTexts = Map.of();
    /** Whether the reading on its way is of an edit taken back or made again, which is not itself an edit to take back. */
    private boolean replaying;
    private boolean replayBusy;

    /** After a reading: what the edit just read changed is kept, to be taken back; a document opened, committed or discarded starts afresh. */
    private void trackEdits(boolean again) {
        if (shownAsOf != Long.MAX_VALUE) {
            return;                                                // the document as it stood at a past time: nothing is edited there
        }
        Map<String, List<String>> now = new LinkedHashMap<>();
        members.forEach((path, file) -> now.put(path, file.document().lines().stream().map(StoredLine::text).toList()));
        boolean pending = members.values().stream().anyMatch(Loaded::pending);
        boolean replayed = replaying;
        replaying = false;
        if (!replayed) {
            if (!again || !pending) {
                undo.clear();
                redo.clear();
            } else {
                List<FileChange> changes = new ArrayList<>();
                now.forEach((path, lines) -> {
                    List<String> before = fileTexts.get(path);
                    if (before != null && !before.equals(lines)) {
                        int head = 0;
                        while (head < before.size() && head < lines.size() && before.get(head).equals(lines.get(head))) {
                            head++;
                        }
                        int tail = 0;
                        while (tail < before.size() - head && tail < lines.size() - head
                                && before.get(before.size() - 1 - tail).equals(lines.get(lines.size() - 1 - tail))) {
                            tail++;
                        }
                        changes.add(new FileChange(path, members.get(path).document().anchor(), head,
                                List.copyOf(before.subList(head, before.size() - tail)), List.copyOf(lines.subList(head, lines.size() - tail))));
                    }
                });
                if (!changes.isEmpty()) {
                    undo.push(changes);
                    redo.clear();
                    while (undo.size() > UNDO_LIMIT) {
                        undo.removeLast();
                    }
                }
            }
        }
        fileTexts = now;
    }

    /** Undo: takes back the last pending edit of the document shown. */
    @Override
    public void undoEdit() {
        replay(true);
    }

    /** Redo: makes again the last edit that was taken back. */
    @Override
    public void redoEdit() {
        replay(false);
    }

    private void replay(boolean back) {
        if (shown == null || replayBusy) {
            return;
        }
        if (shownAsOf != Long.MAX_VALUE) {
            statusLine.setText("The document is read as of a past time, which is not edited: move the view's time to the latest.");
            return;
        }
        java.util.ArrayDeque<List<FileChange>> from = back ? undo : redo;
        java.util.ArrayDeque<List<FileChange>> to = back ? redo : undo;
        List<FileChange> step = from.peek();
        if (step == null) {
            statusLine.setText(back ? "Nothing to undo: no edit has been made since the document was opened, committed or discarded."
                    : "Nothing to redo: no edit has been taken back.");
            return;
        }
        Map<String, List<String>> targets = new LinkedHashMap<>();
        for (FileChange change : step) {
            List<String> now = fileTexts.get(change.path());
            List<String> stands = back ? change.after() : change.before();
            List<String> wanted = back ? change.before() : change.after();
            if (now == null || change.at() + stands.size() > now.size() || !now.subList(change.at(), change.at() + stands.size()).equals(stands)) {
                from.clear();
                statusLine.setText("The document has changed since, so that edit cannot be " + (back ? "taken back." : "made again."));
                return;
            }
            List<String> target = new ArrayList<>(now.subList(0, change.at()));
            target.addAll(wanted);
            target.addAll(now.subList(change.at() + stands.size(), now.size()));
            targets.put(change.path(), target);
        }
        from.pop();
        replayBusy = true;
        statusLine.setText(back ? "Taking the last edit back …" : "Making the edit again …");
        PublicId anchor = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        CompletableFuture.supplyAsync(() -> {
            for (FileChange change : step) {
                WorkingTreeEdit.Read read = WorkingTreeEdit.rewrite(change.file(), targets.get(change.path()), view, edit);
                if (read.outcome() == WorkingTreeEdit.Outcome.UNREAD) {
                    return read.reason();
                }
            }
            for (FileChange change : step) {
                // every edit of the file taken back: nothing of it is pending, and its file reads as committed, as after Discard
                Optional<Path> root = SharedDocuments.keptHereOnly(change.file()) ? Optional.empty() : DocumentFiles.rootOf(change.file());
                if (DocumentEditor.cancelUnchanged(change.file()) && root.isPresent()) {
                    uncheck(() -> DocumentFiles.revert(change.file(), root.get()));
                }
            }
            return "";
        }).whenComplete((refusal, failure) -> Platform.runLater(() -> {
            replayBusy = false;
            if (shown == null || !PublicId.equals(shown.anchor(), anchor)) {
                return;                                                // another document is shown by now
            }
            if (failure != null || !refusal.isEmpty()) {
                Throwable cause = failure == null ? null : failure.getCause() != null ? failure.getCause() : failure;
                if (cause != null) {
                    LOG.warn("{} in {} failed", back ? "Undo" : "Redo", anchor, cause);
                }
                String why = cause != null ? String.valueOf(cause.getMessage()) : refusal;
                replaying = true;                                      // whatever stands now is where edits are read from
                open(anchor, "That edit cannot be " + (back ? "taken back" : "made again") + " here: " + why + ".", null);
                return;
            }
            to.push(step);
            replaying = true;
            FileChange first = step.getFirst();
            int lines = Math.max(1, (back ? first.before() : first.after()).size());
            open(anchor, back ? "The last edit is taken back. Redo makes it again." : "The edit is made again.", () -> {
                Loaded file = members.get(first.path());
                if (file != null) {
                    List<StoredLine> all = file.document().lines();
                    List<Long> changed = new ArrayList<>();
                    for (int i = Math.max(0, first.at() - 1); i < Math.min(all.size(), first.at() + lines + 1); i++) {
                        changed.add(all.get(i).nid());
                    }
                    surface.typeInLine(changed);
                }
            }, step.size() == 1 ? first.path() : null);
        }));
    }

    /**
     * Writes one file of the document as the lines given, as the person's pending edit, and reads
     * the document again: a paragraph begun with Enter where the text is read, two joined with
     * Backspace, a block left without words removed.
     */
    @Override
    public void rewriteFile(DocumentAssembly.Member member, List<String> lines, java.util.function.Consumer<String> done) {
        if (shown == null) {
            done.accept("No document is shown.");
            return;
        }
        PublicId anchor = shown.anchor();
        PublicId file = member.document().anchor();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        CompletableFuture.supplyAsync(() -> WorkingTreeEdit.rewrite(file, lines, view, edit)).whenComplete((read, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                LOG.warn("Writing a file of {} failed", anchor, cause);
                done.accept("That could not be done: " + cause.getMessage());
                return;
            }
            if (read.outcome() == WorkingTreeEdit.Outcome.UNREAD) {
                done.accept("That cannot be done here: " + read.reason() + ". Edit block opens the source.");
                return;
            }
            if (shown == null || !PublicId.equals(shown.anchor(), anchor)) {
                done.accept(null);
                return;
            }
            String changed = members.entrySet().stream().filter(each -> PublicId.equals(each.getValue().document().anchor(), file))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            notRead = () -> done.accept("The document could not be read again.");
            open(anchor, null, () -> done.accept(null), changed);
        }));
    }
    private int replaced;
    private int leftAsIs;
    private network.ike.komet.document.surface.DocumentSurface.Viewpoint placeBeforeReplacing;
    private final HBox findBar = new HBox(6);
    private final javafx.scene.control.TextField findField = new javafx.scene.control.TextField();
    private final Label findCount = new Label();
    /** The matches of the text in the bar, in reading order, in the Reading, Source and Page layout views. */
    private List<DocumentSurfaceView.Match> findMatches = List.of();
    /** In the Graph view, the rows that hold the text, in the tree's order. */
    private List<javafx.scene.control.TreeItem<DocumentGraphView.Row>> graphMatches = List.of();
    /** Which match is shown, among those of the view shown; -1 for none. */
    private int findAt = -1;

    /**
     * The bar Command-F opens beneath the Repository line: a field, where the match shown stands
     * among the matches, the match before, the next, and close. It finds as the text is typed,
     * from where the reader is, in whichever view is shown; Return goes on to the next match and
     * Shift-Return back.
     */
    private void buildFindBar() {
        findBar.setId("stampedDocumentFindBar");
        findBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        findBar.setPadding(new Insets(4, 12, 4, 12));
        findField.setId("stampedDocumentFindField");
        findField.setPromptText("Find in the document");
        HBox.setHgrow(findField, javafx.scene.layout.Priority.ALWAYS);
        findCount.setId("stampedDocumentFindCount");
        findCount.setStyle("-fx-text-fill: #5f6b7a;");
        findCount.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        Button previous = findButton("▲", "stampedDocumentFindPrevious", "The match before (Shift-Return)", () -> stepFind(-1));
        Button next = findButton("▼", "stampedDocumentFindNext", "The next match (Return)", () -> stepFind(1));
        Button close = findButton("✕", "stampedDocumentFindClose", "Close (Esc)", this::hideFind);
        findField.textProperty().addListener((obs, was, is) -> find(true));
        findField.setOnAction(e -> stepFind(1));
        findField.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                hideFind();
                e.consume();
            } else if (e.getCode() == javafx.scene.input.KeyCode.ENTER && e.isShiftDown()) {
                stepFind(-1);
                e.consume();
            }
        });
        findBar.getChildren().setAll(findField, findCount, previous, next, close);
        findBar.setVisible(false);
        findBar.setManaged(false);
        replaceBar.setId("stampedDocumentReplaceBar");
        replaceBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        replaceBar.setPadding(new Insets(0, 12, 4, 12));
        replaceField.setId("stampedDocumentReplaceField");
        replaceField.setPromptText("Replace with");
        HBox.setHgrow(replaceField, javafx.scene.layout.Priority.ALWAYS);
        replaceField.setOnAction(e -> replaceFound());
        replaceField.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                hideFind();
                e.consume();
            }
        });
        replaceBar.getChildren().setAll(replaceField, replaceOne, replaceEvery);
        replaceBar.setVisible(false);
        replaceBar.setManaged(false);
    }

    private static Button findButton(String text, String id, String tooltip, Runnable action) {
        Button button = new Button(text);
        button.setId(id);
        button.setTooltip(new Tooltip(tooltip));
        button.setFocusTraversable(false);
        button.setOnAction(e -> action.run());
        return button;
    }

    /**
     * Which way a key steps the zoom when Command is down.
     *
     * @param key the key pressed
     * @return 1 for larger, -1 for smaller, 0 for the document's own size, {@code null} for any other key
     */
    private static Integer zoomKey(javafx.scene.input.KeyCode key) {
        return switch (key) {
            case EQUALS, PLUS, ADD -> 1;
            case MINUS, SUBTRACT -> -1;
            case DIGIT0, NUMPAD0 -> 0;
            default -> null;
        };
    }

    /**
     * The More menu's zoom row: smaller, what the zoom is, larger, and the document's own size.
     * The menu stays open while its buttons are pressed, so the zoom is stepped to where it is wanted.
     */
    private javafx.scene.control.CustomMenuItem zoomItem() {
        Label name = new Label("Zoom");
        Button smaller = new Button("\u2212");
        smaller.setId("stampedDocumentZoomOut");
        smaller.setTooltip(new Tooltip("Draw the document smaller (\u2318\u2212)"));
        smaller.setOnAction(e -> zoomTo(network.ike.komet.document.surface.ZoomPane.step(zoom, -1)));
        Button larger = new Button("+");
        larger.setId("stampedDocumentZoomIn");
        larger.setTooltip(new Tooltip("Draw the document larger (\u2318+)"));
        larger.setOnAction(e -> zoomTo(network.ike.komet.document.surface.ZoomPane.step(zoom, 1)));
        zoomNow.setId("stampedDocumentZoomNow");
        zoomNow.setMinWidth(44);
        zoomNow.setAlignment(javafx.geometry.Pos.CENTER);
        Button own = new Button("Actual size");
        own.setId("stampedDocumentZoomActual");
        own.setTooltip(new Tooltip("Draw the document at its own size (\u23180)"));
        own.setOnAction(e -> zoomTo(1));
        HBox row = new HBox(6, name, smaller, zoomNow, larger, own);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        javafx.scene.control.CustomMenuItem item = new javafx.scene.control.CustomMenuItem(row, false);
        item.setId("stampedDocumentZoom");
        return item;
    }

    /**
     * Draws the document larger or smaller in every view of the card, the Reading view's text
     * and the Page layout's pages alike, keeps the reader's place, and remembers the zoom for
     * the card.
     *
     * @param to the zoom: 1 is the document's own size
     */
    private void zoomTo(double to) {
        double wanted = network.ike.komet.document.surface.ZoomPane.clamp(to);
        if (wanted == zoom) {
            return;
        }
        double from = zoom;
        showZoom(wanted);
        growWith(from, zoom);
        preferences().putDouble(PREF_ZOOM, zoom);
        syncPreferences();
        statusLine.setText("Zoom " + network.ike.komet.document.surface.ZoomPane.percent(zoom));
    }

    /**
     * Grows or shrinks the card's window with the zoom, so the document keeps the room it had at
     * its own size: a line of text holds the words it held, a page still fits across, and nothing
     * wraps anew. The window's own parts, its toolbar and its footer, keep their size; the
     * document's body takes the change. The width follows the zoom freely. The height follows it
     * no further than the journal shows, so the card's footer is not pushed out of view; a card
     * already taller than that is left as tall as it is.
     *
     * <p>The room is what the body has now, at the zoom it had, so a size the person gave the
     * card since is the one kept. Where a height was held back, the room it would have had is
     * remembered, and is given back as the zoom comes down.
     *
     * @param from the zoom the document was drawn at
     * @param to   the zoom it is drawn at now
     */
    private void growWith(double from, double to) {
        javafx.scene.layout.Region window = fxObject();
        double bodyWidth = center.getWidth();
        double bodyHeight = over.getParent() != null ? over.getHeight() : documentArea.surface().bodyHeight();
        if (bodyWidth <= 0 || bodyHeight <= 0 || window.getWidth() <= 0 || window.getHeight() <= 0 || from <= 0) {
            return;                                                    // not laid out yet: there is no room to keep
        }
        // a body that is not the size the last zoom gave it was sized by the person since
        if (ownWidth <= 0 || Math.abs(bodyWidth - givenWidth) > 2) {
            ownWidth = bodyWidth / from;
        }
        if (ownHeight <= 0 || Math.abs(bodyHeight - givenHeight) > 2) {
            ownHeight = bodyHeight / from;
        }
        double width = Math.rint(ownWidth * to);
        double height = heightAt(ownHeight, to, bodyHeight, journalRoom(window.getHeight() - bodyHeight));
        resizeWindow(window, window.getWidth() + width - bodyWidth, window.getHeight() + height - bodyHeight);
        givenWidth = width;
        givenHeight = height;
    }

    /**
     * The height a zoomed body is given: the room it has at its own size, at the zoom, and no
     * more than the journal shows, unless it is taller than that already.
     *
     * @param own     the body's height at its own size
     * @param zoom    the zoom it is drawn at
     * @param has     the height it has now
     * @param journal the height the journal can show of it
     * @return the height, in whole px
     */
    static double heightAt(double own, double zoom, double has, double journal) {
        return Math.rint(Math.min(own * zoom, Math.max(has, journal)));
    }

    /**
     * The height the journal can show of the document's body: its viewport, less what the card
     * has around the body and a little clear room.
     *
     * @param around the height of the card's own parts, above and below the body
     * @return the height, or no limit when the card stands in nothing that scrolls
     */
    private double journalRoom(double around) {
        for (Node at = fxObject().getParent(); at != null; at = at.getParent()) {
            if (at instanceof javafx.scene.control.ScrollPane journal && journal.getViewportBounds().getHeight() > 0) {
                return Math.max(0, journal.getViewportBounds().getHeight() - around - 24);
            }
        }
        return Double.MAX_VALUE;
    }

    /** Gives the card's window a size, raising a standing cap as a drawer's opening does: the gesture outranks the cap. */
    private static void resizeWindow(javafx.scene.layout.Region window, double width, double height) {
        if (window.getMaxWidth() > 0 && width > window.getMaxWidth()) {
            window.setMaxWidth(width);
        }
        if (window.getMaxHeight() > 0 && height > window.getMaxHeight()) {
            window.setMaxHeight(height);
        }
        window.setPrefWidth(width);
        window.setPrefHeight(height);
        window.resize(width, height);
    }

    /** Draws the document at a zoom, keeping the reader's place, without remembering it or saying so. */
    private void showZoom(double wanted) {
        zoom = network.ike.komet.document.surface.ZoomPane.clamp(wanted);
        zoomNow.setText(network.ike.komet.document.surface.ZoomPane.percent(zoom));
        Optional<PageStackView.Anchor> page = pageStack != null && over.getContent() == pageStack ? pageStack.anchor() : Optional.empty();
        documentArea.surface().setZoom(zoom);
        over.setZoom(zoom);
        // the pages' viewport has another height at another zoom: the page the reader was on is put back once it is laid out
        page.ifPresent(place -> Platform.runLater(() -> {
            if (pageStack != null && over.getContent() == pageStack) {
                pageStack.restore(place);
            }
        }));
    }

    /** Command-F, or the overflow menu's Find…: opens the bar with its text selected, and finds that text again. */
    private void showFind() {
        if (surface == null) {
            return;
        }
        findBar.setVisible(true);
        findBar.setManaged(true);
        findField.requestFocus();
        findField.selectAll();
        find(true);
    }

    /** Option-Command-F, or the overflow menu's Find and Replace…: the find bar with the row that replaces beneath it. */
    private void showReplace() {
        if (surface == null) {
            return;
        }
        replaceBar.setVisible(true);
        replaceBar.setManaged(true);
        showFind();
    }

    /**
     * Replace: the match shown takes the words of the replace field, as an edit of its block that
     * Commit records and Discard takes back; once the document is read again, the next match is
     * shown. With no match shown yet, the first is shown and nothing is replaced.
     */
    private void replaceFound() {
        if (surface == null || afterRead != null || findMatches.isEmpty()) {
            return;
        }
        if (findAt < 0) {
            stepFind(1);
            return;
        }
        var match = findMatches.get(findAt);
        if (surface.replaceMatch(match, replaceField.getText())) {
            afterRead = () -> {
                // the match is gone: the next is the first that stands at or after where it stood
                find(false);
                for (int i = 0; i < findMatches.size(); i++) {
                    if (!findMatches.get(i).before(match)) {
                        findAt = i;
                        showFindMatch();
                        return;
                    }
                }
                if (!findMatches.isEmpty()) {
                    findAt = 0;
                    showFindMatch();
                }
            };
        }
    }

    /**
     * Replace All: every match takes the words of the replace field, one edit after another, from
     * the last match to the first, so that words put in which hold the text found are not found
     * again. A match that cannot be placed in its source, as one in a caption or a heading, is
     * left, and the status says how many were.
     */
    private void replaceAll() {
        if (surface == null || afterRead != null || findMatches.isEmpty()) {
            return;
        }
        replaced = 0;
        leftAsIs = 0;
        replaceBar.setDisable(true);
        placeBeforeReplacing = surface.place();
        replaceBefore(null);
    }

    private void replaceBefore(DocumentSurfaceView.Match last) {
        String text = findField.getText() == null ? "" : findField.getText();
        findMatches = surface.find(text);
        for (int i = findMatches.size() - 1; i >= 0; i--) {
            var match = findMatches.get(i);
            if (last != null && !match.before(last)) {
                continue;
            }
            if (surface.replaceMatch(match, replaceField.getText())) {
                replaced++;
                findCount.setText("Replacing… " + replaced);
                afterRead = () -> replaceBefore(match);
                return;
            }
            leftAsIs++;
        }
        replaceBar.setDisable(false);
        find(false);
        surface.clearMatch();
        surface.restore(placeBeforeReplacing);                         // the reader is put back where they were reading
        placeBeforeReplacing = null;
        statusLine.setText(replaced + (replaced == 1 ? " match replaced" : " matches replaced")
                + (leftAsIs == 0 ? "." : "; " + leftAsIs + (leftAsIs == 1 ? " left as it stands" : " left as they stand")
                + ", in a caption, a heading, a table cell or a marked phrase: Edit block changes " + (leftAsIs == 1 ? "it." : "those."))
                + (replaced == 0 ? "" : (commits() ? " Commit records the edits;" : " Save keeps the edits;") + " Discard… takes them back."));
    }

    /**
     * Semantic Line Breaks: puts the prose of the document shown, and with {@code included} the prose of every file
     * it includes as well, in the form of semantic line breaks (IKE-Network/ike-issues#1439), the form the doc build
     * keeps its topics in. The changes are the person's pending edit, which Save writes and Discard… takes back.
     *
     * @param included whether the files the document includes are put in the form too
     */
    private void lineBreaks(boolean included) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        if (shownAsOf != Long.MAX_VALUE) {
            statusLine.setText("The document is shown as of a past time; return to the latest to change its line breaks.");
            return;
        }
        PublicId hostAnchor = shown.anchor();
        List<PublicId> anchors = included ? members.values().stream().map(l -> l.document().anchor()).toList() : List.of(hostAnchor);
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        statusLine.setText("Putting the prose in the form of semantic line breaks …");
        CompletableFuture.supplyAsync(() -> anchors.stream().map(anchor -> DocumentLineBreaks.apply(anchor, view, edit)).toList())
                .whenComplete((outcomes, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("Semantic line breaks not made: " + cause.getMessage());
                        LOG.warn("Semantic line breaks of {} failed", hostAnchor, cause);
                        return;
                    }
                    String report = DocumentLineBreaks.report(outcomes);
                    if (outcomes.stream().anyMatch(o -> o.changed() > 0)) {
                        open(hostAnchor, report, null);        // the edits are pending: read the document again to show them
                    } else {
                        statusLine.setText(report);
                    }
                }));
    }

    private void hideFind() {
        replaceBar.setVisible(false);
        replaceBar.setManaged(false);
        findBar.setVisible(false);
        findBar.setManaged(false);
        findMatches = List.of();
        graphMatches = List.of();
        findAt = -1;
        if (surface != null) {
            surface.clearMatch();
        }
    }

    /**
     * Finds the bar's text in the view shown: the Reading view's blocks and captions, the Source
     * view's lines, what the Page layout's pages print, or the Graph view's rows. With
     * {@code show}, the first match at or after where the reader is is shown; without, the
     * matches are counted again and the reader stays put, as after the document is read again
     * or the view changes. Replacing works through the source of the lines, so the replace row
     * is open in the Reading and Source views alone: the pages and the graph are drawn from them.
     */
    private void find(boolean show) {
        if (surface == null || !findBar.isVisible()) {
            return;
        }
        String text = findField.getText() == null ? "" : findField.getText();
        DocumentSurfaceView.View view = surface.view();
        boolean drawn = view == DocumentSurfaceView.View.PAGE_LAYOUT || view == DocumentSurfaceView.View.GRAPH;
        replaceField.setDisable(drawn);
        replaceOne.setDisable(drawn);
        replaceEvery.setDisable(drawn);
        replaceField.setPromptText(drawn ? "Replace works in the Reading and Source views" : "Replace with");
        if (view == DocumentSurfaceView.View.GRAPH) {
            findMatches = List.of();
            graphMatches = graph.find(text);
        } else {
            graphMatches = List.of();
            findMatches = surface.find(text);
        }
        int found = foundCount();
        if (found == 0) {
            findAt = -1;
            findCount.setText(text.isBlank() ? "" : "No matches");
            surface.clearMatch();
            return;
        }
        if (!show) {
            findAt = -1;
            findCount.setText(found == 1 ? "1 match" : found + " matches");
            return;
        }
        findAt = firstShown();
        showFindMatch();
    }

    /** @return how many matches the view shown has */
    private int foundCount() {
        return graphMatches.isEmpty() ? findMatches.size() : graphMatches.size();
    }

    /**
     * The match to show first: in the Graph view the first at or after the row selected; else
     * the first at or after the block at the top of the viewport, or on the pages the unit of
     * the line at the top; the first of all when none stands there.
     */
    private int firstShown() {
        if (!graphMatches.isEmpty()) {
            return graph.startAt(graphMatches);
        }
        int top = surface.view() == DocumentSurfaceView.View.PAGE_LAYOUT
                ? (pageStack == null ? 0 : pageStack.anchor().map(PageStackView.Anchor::unit).orElse(0))
                : surface.topBlock();
        for (int i = 0; i < findMatches.size(); i++) {
            if (findMatches.get(i).blockIndex() >= top) {
                return i;
            }
        }
        return 0;
    }

    /** Goes to the next match, or the one before, around the ends. */
    private void stepFind(int by) {
        int found = foundCount();
        if (found == 0 || surface == null) {
            return;
        }
        findAt = findAt < 0 ? (by > 0 ? 0 : found - 1) : Math.floorMod(findAt + by, found);
        showFindMatch();
    }

    /** Shows the match {@link #findAt} names, in the view shown, and where it stands among the matches. */
    private void showFindMatch() {
        if (!graphMatches.isEmpty()) {
            graph.showMatch(graphMatches.get(findAt));
        } else {
            surface.showMatch(findMatches.get(findAt));
        }
        findCount.setText((findAt + 1) + " of " + foundCount());
    }

    private static MenuItem item(String text, String id, String tooltip, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setId(id);
        item.setOnAction(e -> action.run());
        return item;
    }

    @Override
    protected void renderContent() {
        if (built) {
            return;
        }
        built = true;
        OPEN.add(new WeakReference<>(this));
        // The Document surface (#808) as a KlArea (#839), on a stable child preferences node, as the
        // Claude card hosts it: the area owns the print settings and the expand-to-paged-preview
        // affordance; the view stacks the document's blocks on the area's surface. Named by the class's simple
        // name: node(Class) is the class's package path, one absolute node every card shared.
        documentArea = DocumentSurfaceArea.restore(preferences().node(DocumentSurfaceArea.class.getSimpleName()));
        // The pages' running head: the document's title, as the Reading view's header and the PDF name it; the
        // store's name for the document before a title is known.
        documentArea.setRunningHeadSupplier(() -> shown != null && !shown.attributes().isEmpty() && !shown.attributes().getFirst().isBlank()
                ? shown.attributes().getFirst() : documents.getValue() == null ? "" : documents.getValue());
        documentArea.restoreSettings();
        surface = new DocumentSurfaceView(this, documentArea.surface());
        graph = new DocumentGraphView(graphHost());
        documentArea.surface().setPrintSource(this::printSource);
        for (Map.Entry<DocumentSurfaceView.Layer, CheckMenuItem> e : layerItems.entrySet()) {
            surface.setLayer(e.getKey(), e.getValue().isSelected());
        }
        String rememberedView = preferences().get(PREF_VIEW, "");
        for (DocumentSurfaceView.View candidate : DocumentSurfaceView.View.values()) {
            if (candidate.name().equals(rememberedView)) {
                views.select(candidate);
            }
        }
        if (views.getValue() != surface.view()) {
            surface.setView(views.getValue());
        }
        String rememberedAcross = preferences().get(PREF_PAGES_ACROSS, "");
        for (PagesAcross candidate : PagesAcross.values()) {
            if (candidate.name().equals(rememberedAcross)) {
                across.select(candidate);
            }
        }
        String rememberedMode = preferences().get(PREF_GRAPH_MODE, "");
        for (DocumentGraphView.Mode candidate : DocumentGraphView.Mode.values()) {
            if (candidate.name().equals(rememberedMode)) {
                modes.select(candidate);
            }
        }
        graph.setSentences(sentencesItem.isSelected());
        graph.setMode(modes.getValue());
        statusLine.setId("stampedDocumentStatus");
        statusLine.setWrapText(true);
        statusLine.setMaxWidth(Double.MAX_VALUE);
        statusLine.textProperty().addListener((obs, was, is) -> statusLine.setTooltip(null));   // the detail is the shown document's alone
        HBox.setHgrow(statusLine, javafx.scene.layout.Priority.ALWAYS);
        footerIdentity.setId("stampedDocumentFooterIdentity");
        footerIdentity.setStyle("-fx-text-fill: #5f6b7a;");
        footerIdentity.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        footerIdentity.setOnMouseClicked(e -> {
            if (!footerSha.isEmpty()) {
                javafx.scene.input.ClipboardContent sha = new javafx.scene.input.ClipboardContent();
                sha.putString(footerSha);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(sha);
            }
        });
        settling.setId("stampedDocumentSettling");
        settling.setStyle("-fx-text-fill: #8a8782; -fx-font-style: italic;");
        settling.setTooltip(new Tooltip("Typst is laying the pages out; the lines re-flow to its breaks when it answers"));
        settling.setVisible(false);
        settling.setManaged(false);
        pageIndicator.setId("stampedDocumentPageIndicator");
        pageIndicator.setStyle("-fx-text-fill: #5f6b7a;");
        pageIndicator.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        pageIndicator.setVisible(false);
        pageIndicator.setManaged(false);
        HBox status = new HBox(12, statusLine, settling, pageIndicator, footerIdentity);
        status.setId("stampedDocumentFooter");
        status.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        status.setPadding(new Insets(4, 12, 4, 12));
        // The bar that settles a pending edit stands on the status line and goes where it goes.
        VBox footer = new VBox(pendingBar, status);
        footer.setId("stampedDocumentFooterArea");
        this.footer = footer;
        documentArea.surface().setFooter(footer);
        repositoryPanel = new RepositoryPanel(this);
        repositoryPanel.setExpanded(preferences().getBoolean(PREF_REPOSITORY_OPEN, false));
        repositoryPanel.expandedProperty().addListener((obs, was, is) -> {
            preferences().putBoolean(PREF_REPOSITORY_OPEN, is);
            syncPreferences();
        });
        buildFindBar();
        host.setTop(new VBox(repositoryPanel, materializing, findBar, replaceBar));
        center.getChildren().setAll(documentArea.fxObject(), placeEye.layer());
        // The eye says where the reader was until they move: a scroll, a key that moves the view, a new size.
        center.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, e -> placeEye.hide());
        center.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            switch (e.getCode()) {
                case PAGE_UP, PAGE_DOWN, UP, DOWN, HOME, END, SPACE -> placeEye.hide();
                default -> { }
            }
        });
        center.widthProperty().addListener((obs, was, is) -> placeEye.hide());
        center.heightProperty().addListener((obs, was, is) -> placeEye.hide());
        host.setCenter(center);
        sidePanel = new DocumentSidePanel(sideHost(), sideListRemembered(), preferences().getDouble(PREF_SIDE_WIDTH, DocumentSidePanel.WIDTH));
        showSidePanel(sideButton.isSelected());
        host.setBottom(null);
        if (bodyMode) {
            host.setMinHeight(0);                                  // as tall as the journal's window
        } else {
            host.setPrefHeight(BODY_HEIGHT);
        }
        applyMeasure();
        documentArea.surface().setVerticalBarAlways(true);         // the bar stands in a card that does not shrink to a short document
        // On the card's root, not its body: the toolbar is part of the card's chrome, outside the
        // body, and was left in JavaFX's default look while the sheets sat on the body alone.
        for (String sheet : List.of("/network/ike/komet/document/stamped-document.css")) {
            URL css = StampedDocumentCard.class.getResource(sheet);
            if (css != null && !fxObject().getStylesheets().contains(css.toExternalForm())) {
                fxObject().getStylesheets().add(css.toExternalForm());
            }
        }
        setCardContent(host);
        // a pinch, or a scroll with Command down, steps the zoom as the keys do
        center.addEventFilter(javafx.scene.input.ZoomEvent.ZOOM_STARTED, e -> pinched = 1);
        center.addEventFilter(javafx.scene.input.ZoomEvent.ZOOM, e -> {
            pinched *= e.getZoomFactor();
            if (pinched >= 1.12 || pinched <= 0.89) {
                zoomTo(network.ike.komet.document.surface.ZoomPane.step(zoom, pinched > 1 ? 1 : -1));
                pinched = 1;
            }
            e.consume();
        });
        center.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, e -> {
            if (e.isShortcutDown() && e.getDeltaY() != 0 && !e.isInertia()) {
                zoomScrolled += e.getDeltaY();
                if (Math.abs(zoomScrolled) >= 40) {
                    zoomTo(network.ike.komet.document.surface.ZoomPane.step(zoom, zoomScrolled > 0 ? 1 : -1));
                    zoomScrolled = 0;
                }
                e.consume();
            }
        });
        showZoom(preferences().getDouble(PREF_ZOOM, 1));
        // Find has no button: the toolbar has no room for one. The keys work wherever the focus is in the card.
        fxObject().addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.isShortcutDown() && !e.isAltDown() && e.getCode() == javafx.scene.input.KeyCode.F) {
                showFind();
                e.consume();
            } else if (e.isShortcutDown() && !e.isAltDown() && zoomKey(e.getCode()) != null) {
                // Command-plus, Command-minus and Command-zero, as a browser's
                int by = zoomKey(e.getCode());
                zoomTo(by == 0 ? 1 : network.ike.komet.document.surface.ZoomPane.step(zoom, by));
                e.consume();
            } else if (e.isShortcutDown() && e.isAltDown() && e.getCode() == javafx.scene.input.KeyCode.F) {
                showReplace();
                e.consume();
            } else if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.G && findBar.isVisible()) {
                stepFind(e.isShiftDown() ? -1 : 1);
                e.consume();
            }
        });
        // The keys are heard only while the focus is in the card: a press on its tab, its toolbar or its footer would
        // leave the focus with the journal's workspace (IKE-Network/ike-issues#1383).
        CardFocus.keepOnPress(fxObject());
        String remembered = preferences().get(PREF_WORKING_TREE, "");
        if (!remembered.isEmpty() && Files.isDirectory(Path.of(remembered))) {
            repoRoot = Path.of(remembered);
            DocumentNarratives.workingTreeOpened(repoRoot);
        }
        repositoryPanel.refresh();
        if (openWhenBuilt != null) {
            Path file = openWhenBuilt;
            openWhenBuilt = null;
            Platform.runLater(() -> open(file));                   // it may ask for a repository, and a dialog cannot wait in a layout pass
            return;
        }
        refresh(true);
    }

    // ── the Host ──────────────────────────────────────────────────────────────

    /**
     * The time the card's view reads at: {@link Long#MAX_VALUE} for the latest, else a past time,
     * which the document is read as of (ike-lab-documents topic {@code dev-decision-document},
     * "Time travel").
     *
     * @return the view's time
     */
    long asOf() {
        return view().viewCoordinateRecord().stampCoordinate().stampPosition().time();
    }

    /** The card's view, or the default one before the card is hosted. */
    @Override
    public ViewCalculator view() {
        return getCardViewProperties() != null ? getCardViewProperties().calculator() : Calculators.View.Default();
    }

    @Override
    public CommitSummaries summaries() {
        return summaries;
    }

    /**
     * Where a document's picture files are read from: the working tree the card was given, and
     * the document library, which is the tree a document chosen from the store was most likely
     * written in when the card has been given none.
     */
    @Override
    public List<Path> workingTrees() {
        List<Path> trees = new ArrayList<>();
        if (repoRoot != null) {
            trees.add(repoRoot);
        }
        Path library = DocumentLibrary.root();
        if (library != null && !trees.contains(library)) {
            trees.add(library);
        }
        return trees;
    }

    @Override
    public void status(String text) {
        statusLine.setText(text);
    }

    @Override
    public void selectionChanged() {
        // The acts on a selection live in its context menu; nothing on the toolbar changes. The graph follows it.
        if (graph != null) {
            graph.showSelection();
        }
    }

    @Override
    public void showingMember(DocumentAssembly.Member member) {
        if (member == null) {
            return;
        }
        String commit = member.document().commit();
        String file = member.path().isEmpty() ? documents.getValue() : member.savedHereOnly() ? member.label() : member.path();
        if (file == null) {
            return;                                                // no document chosen: the card was emptied
        }
        // The file's name alone: its whole path is in the Repository title, and here it squeezed the line into a thin column.
        String name = member.savedHereOnly() ? file : Path.of(file).getFileName().toString();
        String shortSha = commit.substring(0, Math.min(7, commit.length()));
        footerSha = commit;
        Optional<StampEntity<?>> stamp = GitDocumentMaterializer.commitStamp(member.document().anchor(), commit);
        if (stamp.isEmpty()) {
            // No STAMP names the commit, so no identicon would match the margin's: the SHA says it.
            footerIdentity.setText(commit.isEmpty() ? name : name + " @ " + shortSha);
            footerIdentity.setGraphic(null);
            footerIdentity.setCursor(null);
            footerIdentity.setTooltip(new Tooltip(commit.isEmpty() ? file : file + "\n" + commit + "\nClick to copy the SHA"));
            return;
        }
        javafx.scene.image.ImageView badge = new javafx.scene.image.ImageView(surface.badge(stamp.get()));
        badge.setPreserveRatio(true);
        badge.setFitHeight(16);
        HBox mark = new HBox(2, new dev.ikm.komet.framework.controls.StampSigil(16), badge);
        mark.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        footerIdentity.setGraphic(mark);
        footerIdentity.setText(name);
        footerIdentity.setCursor(javafx.scene.Cursor.HAND);
        footerIdentity.setTooltip(new Tooltip(file + "\n" + shortSha + " · " + ResponsiblePersons.authorName(view(), stamp.get().authorNid()) + " · "
                + DateTimeUtil.format(stamp.get().time()) + summaries.lines(view(), stamp.get())
                + "\nClick to copy the full SHA"));
    }

    // ── loading ───────────────────────────────────────────────────────────────

    /** Re-reads the store's document list and reopens the chosen document. */
    public void refresh() {
        refresh(false);
    }

    /**
     * Re-reads the store's document list and reopens the chosen document; as the card is built,
     * a document the store no longer holds is read in again from the file the card last read it
     * from, as after a restart, when the knowledge base has dropped the copies of documents saved in files.
     */
    private void refresh(boolean fromFile) {
        String wanted = documents.getValue() != null ? documents.getValue() : preferences().get(PREF_DOCUMENT, "");
        String lastFile = preferences().get(PREF_FILE, "");
        CompletableFuture.supplyAsync(StampedDocumentCard::chooserDocuments).whenComplete((found, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                statusLine.setText("Could not list the store's documents: " + failure.getMessage());
                LOG.warn("Listing stored documents failed", failure);
                return;
            }
            anchors = found;
            documents.getItems().setAll(found.keySet());
            if (fromFile && !found.containsKey(wanted) && reading == null && repoRoot != null && !lastFile.isEmpty()
                    && Files.isRegularFile(repoRoot.resolve(lastFile))) {
                open(repoRoot.resolve(lastFile));
            } else if (found.isEmpty()) {
                shown = null;
                statusLine.setText("The knowledge base holds no materialized documents yet. Open file… materializes one.");
            } else if (found.containsKey(wanted)) {
                if (wanted.equals(documents.getValue())) {
                    open(found.get(wanted));
                } else {
                    documents.setValue(wanted);
                }
            } else if (reading != null) {
                open(reading);                                 // a document opened directly, which the chooser may not name
            } else {
                statusLine.setText(found.size() + " document(s) in the store; choose one.");
            }
        }));
    }

    /**
     * Shows a document by its anchor, reading it from the store off the FX thread.
     *
     * @param anchor the document anchor's id
     */
    public void open(PublicId anchor) {
        reading = anchor;
        if (surface == null) {
            return;                                                // not realized yet: its first refresh opens it
        }
        open(anchor, null, null);
        listShown(anchor);
    }

    /**
     * Shows a document in the Reading view, where a structured block draws: how a new card beside
     * the assistant opens, whatever view a card last remembered.
     *
     * @param anchor the document anchor's id
     */
    public void openReading(PublicId anchor) {
        views.select(DocumentSurfaceView.View.READING);
        open(anchor);
    }

    /**
     * Opens a file in the Reading view, as a card opened from the Documents tray does.
     *
     * @param file the file
     */
    public void openReading(Path file) {
        views.select(DocumentSurfaceView.View.READING);
        if (surface == null) {
            openWhenBuilt = file;                                  // not realized yet: its first refresh opens it
            return;
        }
        open(file);
    }

    /**
     * Lists a document the card shows but its chooser does not, as one opened directly is: the
     * store's documents are read again and the shown one chosen, without opening it a second time,
     * so the chooser never says "No documents" over a document on the card.
     */
    private void listShown(PublicId anchor) {
        Optional<String> known = anchors.entrySet().stream().filter(entry -> PublicId.equals(entry.getValue(), anchor))
                .map(Map.Entry::getKey).findFirst();
        if (known.isPresent()) {
            if (!known.get().equals(documents.getValue())) {
                // A document opened by its ID once the chooser has its list: the chooser says its name,
                // without opening it a second time.
                listingShown = true;
                try {
                    documents.setValue(known.get());
                } finally {
                    listingShown = false;
                }
            }
            preferences().put(PREF_DOCUMENT, known.get());     // so the card reopens it, as it does a chosen one
            syncPreferences();
            return;
        }
        CompletableFuture.supplyAsync(StampedDocumentCard::chooserDocuments).whenComplete((found, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                LOG.warn("Listing stored documents failed", failure);
                return;
            }
            anchors = found;
            listingShown = true;
            try {
                documents.getItems().setAll(found.keySet());
                found.forEach((name, id) -> {
                    if (PublicId.equals(id, anchor)) {
                        documents.setValue(name);
                        preferences().put(PREF_DOCUMENT, name);   // so the card reopens it, as it does a chosen one
                        syncPreferences();
                    }
                });
            } finally {
                listingShown = false;
            }
        }));
    }

    /**
     * What one open reads for one member off the FX thread.
     *
     * @param document         the document with any pending edit in it
     * @param committedNumbers the 1-based line number of each committed line, by nid
     * @param committedLines   the committed text, line by line: what the file at HEAD must equal for a trailer to anchor
     * @param path             the recorded path, or {@code null} when the store holds no git source
     * @param pending          whether an edit of it is pending in Komet
     * @param restorable       whether an edit of it that was discarded, or left out of a commit, can be restored
     * @param summaries        the commit subjects and committers of its STAMPs
     * @param saved            whether an edit is pending and its file holds it
     */
    private record Loaded(StoredDocument document, Map<Long, Integer> committedNumbers, List<String> committedLines, String path,
                          boolean pending, boolean restorable, CommitSummaries summaries, boolean saved) {

        /**
         * Reads one document as of a time; off the FX thread. The committed text is read again only
         * when an edit is pending; a reading of a past time has none.
         */
        static Optional<Loaded> read(PublicId anchor, Path root, boolean host, long asOf) {
            Optional<StoredDocument> loaded = GitDocumentMaterializer.load(anchor, true, asOf);
            if (loaded.isEmpty()) {
                return Optional.empty();
            }
            boolean pending = asOf == Long.MAX_VALUE && DocumentEditor.pending(anchor).isPresent();
            StoredDocument committed = pending ? GitDocumentMaterializer.load(anchor, false).orElse(loaded.get()) : loaded.get();
            Map<Long, Integer> numbers = new HashMap<>();
            for (int i = 0; i < committed.lines().size(); i++) {
                numbers.put(committed.lines().get(i).nid(), i + 1);
            }
            String path = GitDocumentMaterializer.recordedPath(anchor).orElse(null);
            Path relative = path == null ? null : Path.of(path);
            boolean rootHoldsFile = root != null && relative != null && Files.isRegularFile(root.resolve(relative));
            return Optional.of(new Loaded(loaded.get(), numbers, committed.lines().stream().map(StoredLine::text).toList(), path,
                    pending, host && asOf == Long.MAX_VALUE && !DocumentEditor.restorable(anchor).isEmpty(),
                    CommitSummaries.read(anchor, rootHoldsFile ? root : null, relative),
                    pending && relative != null && holds(rootHoldsFile ? Optional.of(root) : DocumentFiles.rootOf(anchor), relative,
                            loaded.get().lines().stream().map(StoredLine::text).toList())));
        }

        /** Whether the file at a path of a folder holds these lines; off the FX thread. */
        private static boolean holds(Optional<Path> root, Path relative, List<String> lines) {
            try {
                return root.isPresent() && Files.isRegularFile(root.get().resolve(relative))
                        && Files.readAllLines(root.get().resolve(relative)).equals(lines);
            } catch (IOException unreadable) {
                return false;
            }
        }
    }

    /** What one open reads off the FX thread: the host, its children by path, the assembly over them, and the time they are read as of. */
    private record Opened(Loaded host, Map<String, Loaded> members, DocumentAssembly assembly, long asOf) { }

    /**
     * Reads the host and every document its includes resolve to, by recorded path: under a known
     * working tree the child's anchor is the identity its file materializes under there, or under
     * a working tree beside it when the include names a library another repository holds
     * ({@link WorkingTrees}, topic {@code dev-adoc-packages}); without a known tree, the store's
     * documents of that path (the first when two repositories hold it). An include that names a
     * file under the AsciiDoc roots is matched against the committed paths of the known tree and
     * then of its neighbours, each listed once with one git call, and never against a listing of
     * the whole store while a tree is known.
     */
    private static Opened read(PublicId anchor, Path root, long asOf, List<String> set, long personNid) {
        return read(anchor, root, asOf, set, Map.of(), null, personNid);
    }

    /**
     * As {@link #read(PublicId, Path, long, List, long)}, for a document already read whose files are
     * known to be as they were but for one: the others are taken as they were read, and only the
     * one that changed is read from the store.
     *
     * @param asRead   the files as last read, by path; empty to read every file
     * @param hostPath  the host's path among them, or null to read the host
     * @param personNid the person Komet opens as, who reads in a file without git that an include names by its ID
     */
    private static Opened read(PublicId anchor, Path root, long asOf, List<String> set, Map<String, Loaded> asRead, String hostPath,
                               long personNid) {
        Optional<Loaded> host = hostPath != null && asRead.containsKey(hostPath) ? Optional.of(asRead.get(hostPath)) : Loaded.read(anchor, root, true, asOf);
        if (host.isEmpty()) {
            if (asOf == Long.MAX_VALUE) {
                return null;
            }
            // the document did not exist yet at that time: nothing is shown as it stood then, rather than what it is now
            StoredDocument nothing = StoredDocument.nothing(anchor);
            DocumentAssembly empty = DocumentAssembly.single(nothing, "");
            Loaded before = new Loaded(nothing, Map.of(), List.of(), null, false, false, CommitSummaries.NONE, false);
            return new Opened(before, Map.of(empty.host().path(), before), empty, asOf);
        }
        Map<String, Loaded> loaded = new LinkedHashMap<>();
        asRead.forEach((path, file) -> {
            if (!path.equals(hostPath)) {
                loaded.put(path, file);
            }
        });
        List<Path> trees = new ArrayList<>();
        if (root != null) {
            trees.add(root);
            trees.addAll(WorkingTrees.beside(root).trees());
        }
        Map<Path, List<String>> committed = new HashMap<>();
        java.util.function.Function<Path, List<String>> committedPaths = tree -> committed.computeIfAbsent(tree, t -> {
            try {
                return GitOperations.committedPaths(t);
            } catch (IOException e) {
                LOG.warn("Listing the committed files of {} failed: {}", t, e.getMessage());
                return List.of();
            }
        });
        java.util.concurrent.atomic.AtomicReference<Map<String, List<PublicId>>> listed = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.function.Supplier<Map<String, List<PublicId>>> byPath = () -> {
            if (listed.get() == null) {
                listed.set(GitDocumentMaterializer.storedDocumentsByPath());
            }
            return listed.get();
        };
        java.util.function.Function<String, Optional<StoredDocument>> store = path -> {
            Loaded known = loaded.get(path);
            if (known != null) {
                return Optional.of(known.document());
            }
            Optional<Loaded> read = Optional.empty();
            for (Path tree : trees) {
                PublicId under = GitDocumentMaterializer.documentAnchor(tree, path);
                if (under.equals(anchor)) {
                    continue;
                }
                read = Loaded.read(under, tree, false, asOf);
                if (read.isPresent()) {
                    break;
                }
            }
            if (read.isEmpty() && root == null) {
                for (PublicId candidate : byPath.get().getOrDefault(path, List.of())) {
                    if (candidate.equals(anchor)) {
                        continue;
                    }
                    read = Loaded.read(candidate, null, false, asOf);
                    if (read.isPresent()) {
                        break;
                    }
                }
            }
            read.ifPresent(l -> loaded.put(path, l));
            return read.map(Loaded::document);
        };
        java.util.function.Function<String, List<Path>> underRoots = rest -> {
            if (root == null) {
                return IncludeResolver.endingWith(byPath.get().keySet(), rest);
            }
            for (Path tree : trees) {
                List<Path> found = IncludeResolver.endingWith(committedPaths.apply(tree), rest);
                if (!found.isEmpty()) {
                    return found;
                }
            }
            return List.of();
        };
        // an include that names a document by its identity: the store's document of that identity, whichever way it is kept (#1313)
        // as of now, a file of the library that names the identity is read in when the store does not hold it yet
        java.util.function.Function<UUID, Optional<DocumentAssembly.Identified>> byIdentity = identity -> (asOf == Long.MAX_VALUE
                ? DocumentIdentity.readIn(identity, personNid) : DocumentIdentity.found(identity)).flatMap(found -> {
            if (!found.absent().isEmpty()) {
                return Optional.of(DocumentAssembly.Identified.absent(found.absent()));
            }
            String key = found.path().isEmpty() ? IncludeResolver.BY_IDENTITY + identity : found.path();
            Loaded known = loaded.get(key);
            if (known != null) {
                return Optional.of(DocumentAssembly.Identified.of(known.document(), found.path()));
            }
            Optional<Loaded> read = Loaded.read(found.anchor(), found.path().isEmpty() ? null : DocumentFiles.rootOf(found.anchor()).orElse(null),
                    false, asOf);
            read.ifPresent(l -> loaded.put(key, l));
            return read.map(l -> DocumentAssembly.Identified.of(l.document(), found.path()));
        });
        DocumentAssembly assembly = DocumentAssembly.of(host.get().document(), host.get().path(), store, underRoots, set, byIdentity);
        Map<String, Loaded> members = new LinkedHashMap<>();
        members.put(assembly.host().path(), host.get());
        for (DocumentAssembly.Member child : assembly.children()) {
            Loaded l = loaded.get(child.path());
            if (l != null) {
                members.put(child.path(), l);
            }
        }
        return new Opened(host.get(), members, assembly, asOf);
    }

    /** As {@link #open(PublicId)}, then puts a report on the status line and runs {@code afterShow} once drawn. */
    private void open(PublicId anchor, String report, Runnable afterShow) {
        open(anchor, report, afterShow, null);
    }

    /**
     * @param changed the path of the one file of the document shown that an edit just changed, so
     *                the others need not be read again; null to read every file
     */
    private void open(PublicId requested, String report, Runnable afterShow, String changed) {
        // a document read in again under the document ID its file now names: its folds and settings go with it
        PublicId anchor = DocumentIdentity.replacedBy(requested).map(now -> carryOver(requested, now)).orElse(requested);
        boolean quietly = readQuietly;
        readQuietly = false;
        if (!quietly) {
            statusLine.setText("Reading from the store …");        // not for words typed in place: the line would flash at every rest
        }
        Path known = repoRoot;
        long asOf = asOf();
        // the files an edit did not touch are as they were read, when the same document is read the same way
        Map<String, Loaded> asRead = new LinkedHashMap<>();
        String hostPath = null;
        if (changed != null && shown != null && assembly != null && PublicId.equals(shown.anchor(), anchor) && asOf == shownAsOf
                && members.containsKey(changed)) {
            asRead.putAll(members);
            asRead.remove(changed);
            hostPath = assembly.host().path();
        }
        String host = hostPath;
        // the card may never have opened this document's file: its repository is found before it is read,
        // so the includes are read from it and a comment or a commit has somewhere to go without asking
        java.util.concurrent.atomic.AtomicReference<Path> home = new java.util.concurrent.atomic.AtomicReference<>();
        List<String> set = attributesSet(anchor);
        long started = System.nanoTime();
        long[] readAt = new long[1];
        EditCoordinateRecord edit = editCoordinate();
        java.util.concurrent.atomic.AtomicReference<String> saved = new java.util.concurrent.atomic.AtomicReference<>("");
        // a document kept only in this knowledge base has no working tree: the one the card was on is not its own, even
        // when it holds a file of the path the document records, as the file a copy was made from does
        java.util.concurrent.atomic.AtomicBoolean keptHere = new java.util.concurrent.atomic.AtomicBoolean();
        CompletableFuture.supplyAsync(() -> {
            keptHere.set(SharedDocuments.keptHereOnly(anchor));
            home.set(keptHere.get() ? null : home(anchor, known).orElse(null));
            Path tree = keptHere.get() ? null : home.get() != null ? home.get() : known;
            if (changed == null && asOf == Long.MAX_VALUE) {
                saved.set(readSavedChanges(anchor, tree, edit));
            }
            Opened read = read(anchor, tree, asOf, set, java.util.Objects.equals(tree, known) ? asRead : Map.of(), host, edit.getAuthorNidForChanges());
            readAt[0] = System.nanoTime();
            return read;
        }).whenComplete((loaded, failure) -> Platform.runLater(() -> {
            if (failure == null && loaded != null && home.get() != null && java.util.Objects.equals(repoRoot, known)) {
                useWorkingTree(home.get());
            }
            Runnable unread = notRead;
            notRead = null;
            if (failure != null) {
                statusLine.setText("Could not read the document: " + failure.getMessage());
                LOG.warn("Loading {} failed", anchor, failure);
                notArrived(statusLine.getText());
                if (unread != null) {
                    unread.run();
                }
                return;
            }
            if (loaded == null) {
                statusLine.setText("The store holds no manifest for that document.");
                notArrived(statusLine.getText());
                if (unread != null) {
                    unread.run();
                }
                return;
            }
            if (keptHere.get()) {
                repoRoot = null;                                       // nothing follows a repository for it
            }
            long showing = System.nanoTime();
            show(loaded);
            LOG.info("Read {} file(s) in {} ms, waited {} ms for the application thread, drew them in {} ms",
                    loaded.members().size(), (readAt[0] - started) / 1_000_000, (showing - readAt[0]) / 1_000_000, (System.nanoTime() - showing) / 1_000_000);
            if (report != null || !saved.get().isEmpty()) {
                statusLine.setText(report == null ? saved.get() : saved.get().isEmpty() ? report : report + " " + saved.get());
            }
            if (afterShow != null) {
                afterShow.run();
            }
            DocumentNavigatorTray.readAgain(fxObject());               // what its detail says of the store may have changed
        }));
    }

    /**
     * Reads a stored document's file as it is, when the file changed after Komet last read or wrote
     * it, as when the knowledge base kept the document's copy or the file was saved by another
     * editor (IKE-Network/ike-issues#1313): the difference from the last commit becomes a pending
     * edit, as opening the file makes it. Off the FX thread.
     *
     * @return what reading said, or empty
     */
    private static String readSavedChanges(PublicId anchor, Path tree, EditCoordinateRecord edit) {
        try {
            Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
            if (tree == null || path.isEmpty() || !Files.isRegularFile(tree.resolve(path.get()))
                    || !DocumentFiles.hasRecordInFile(anchor)
                    || !DocumentFiles.changedSinceRead(anchor, tree, path.get())) {
                return "";
            }
            String commit = GitDocumentExporter.export(anchor, false).map(GitDocumentExporter.Exported::commit).orElse("");
            if (VertexMaterializer.textRevision(commit)) {
                return "";                                         // a file without git is read again by opening it
            }
            return WorkingTreeEdit.readFile(anchor, tree, path.get(), edit).report(path.get());
        } catch (RuntimeException failed) {
            LOG.info("Could not compare {} with its file: {}", anchor.idString(), failed.getMessage());
            return "";
        }
    }

    /**
     * Where the reader is in the view shown, as a line every view can find ({@link LinePlace}):
     * the selection's first line while it is in view, else the line at the middle of the view.
     *
     * @return the place; empty when no document is shown or the view is not laid out yet
     */
    private Optional<LinePlace> linePlace() {
        if (surface == null || shown == null || assembly == null) {
            return Optional.empty();
        }
        return switch (surface.view()) {
            case READING, SOURCE -> surface.linePlace();
            case GRAPH -> graph == null ? Optional.empty() : graph.linePlace();
            case PAGE_LAYOUT -> pagePlace();
        };
    }

    /** Where the reader is on the pages: {@link #linePlace} for the Page layout. */
    private Optional<LinePlace> pagePlace() {
        if (pageStack == null || over.getContent() != pageStack) {
            return Optional.empty();
        }
        Optional<LineSelection> selection = surface.selection();
        if (selection.isPresent()) {
            int[] line = surface.pageLineOf(selection.get().min());
            double at = line == null ? Double.NaN : pageStack.heightOf(line[0], line[1]);
            if (LinePlace.inView(at)) {
                return Optional.of(new LinePlace(selection.get().min(), at));
            }
        }
        PageStackView stack = pageStack;
        return stack.anchorAt(LinePlace.MIDDLE).flatMap(at -> {
            int ordinal = surface.ordinalOnPage(at.unit(), at.lineOfUnit());
            return ordinal < 0 ? Optional.empty() : Optional.of(new LinePlace(ordinal, stack.heightOf(at)));
        });
    }

    /**
     * Puts a place in the view shown and carries it, with no eye and no highlight: what a go-to
     * from the side panel does, which marks its own target.
     */
    private void placeLine(LinePlace place) {
        placeLine(place, PlaceWords.NONE, false);
    }

    /**
     * Puts a place taken in another view where it stood in the view now shown, and carries it
     * ({@link ViewPlaces}): until the reader moves, a switch onward takes this place again rather
     * than the view's reading of it.
     *
     * @param words the words carried with the place
     * @param mark  whether to mark the place once it stands: the eye, the highlights
     */
    private void placeLine(LinePlace place, PlaceWords words, boolean mark) {
        placeLine(place, words, mark, null);
    }

    /**
     * As {@link #placeLine(LinePlace, PlaceWords, boolean)}, for a caller that waits for the place.
     *
     * @param then run once the place stands in the view and is marked; may be null
     */
    private void placeLine(LinePlace place, PlaceWords words, boolean mark, Runnable then) {
        Runnable carried = places.putting(place, this::linePlace);
        lastPlaced = place;
        carriedWords = words;
        Runnable placed = () -> {
            carried.run();
            if (mark) {
                markPlace(place, words);
            }
            if (then != null) {
                then.run();
            }
        };
        switch (surface.view()) {
            case READING, SOURCE -> surface.placeLine(place, placed);
            case GRAPH -> graph.placeLine(place, placed);
            case PAGE_LAYOUT -> {
                if (pageStack != null) {
                    placeOnPages(pageStack, place, placed);
                } else {
                    placed.run();
                }
            }
        }
    }

    /**
     * The words to carry with a place: those the reader has selected in one text, when the
     * selection is the place; else, when the place is the one last carried into this view and
     * the reader has not moved, the words carried with it then.
     */
    private PlaceWords placeWords(Optional<LinePlace> place) {
        if (place.isEmpty() || surface == null) {
            return PlaceWords.NONE;
        }
        int ordinal = place.get().ordinal();
        Optional<LineSelection> selection = surface.selection();
        String words = surface.selectedWords();
        if (!words.isEmpty() && selection.isPresent() && selection.get().min() == ordinal) {
            return new PlaceWords(words, selection.get().max());
        }
        return place.get().equals(lastPlaced) ? carriedWords : PlaceWords.NONE;
    }

    /**
     * Marks the place a switch of view put, where it now stands (KEC, 2026-12-04: an eye "and or
     * some type of temporary highlighting to orient to the same line"): the eye beside the line,
     * the line's text on a light highlight and the words carried with it on a deeper one, a figure
     * or a Graph row as Show marks it. The highlights stay until the reader clicks; the eye goes
     * as soon as they move.
     */
    private void markPlace(LinePlace place, PlaceWords words) {
        if (surface == null) {
            return;
        }
        clearShown();
        int from = place.ordinal();
        int to = Math.max(from, words.to());
        Optional<javafx.geometry.Bounds> line = Optional.empty();
        switch (surface.view()) {
            case READING, SOURCE -> {
                surface.markLines(from, to, words.words());
                line = surface.lineInScene(from);
                surface.figureOf(from).ifPresent(figure -> {
                    figure.getStyleClass().add(DocumentGraphView.KEPT_MARK);
                    shownMarks.add(figure);
                });
            }
            case PAGE_LAYOUT -> {
                surface.markLines(from, to, words.words());
                int[] at = surface.pageLineOf(from);
                if (at != null && pageStack != null && pageGeometry != null) {
                    line = pageStack.lineInScene(at[0], at[1], pageGeometry.contentLeft());
                }
            }
            case GRAPH -> {
                graph.markLines(from, to, words.words());
                line = graph.rowInScene(from);
            }
        }
        line.ifPresent(at -> placeEye.show(at, surface.placeInfo(from)));
    }

    /**
     * Puts a place on a stack of pages, once the stack has a viewport to scroll: a new stack is
     * laid out a pulse or two after it is shown, as {@link #restorePlace} waits for.
     *
     * @param placed run once the place stands on the pages, or at once when they draw none of its lines
     */
    private void placeOnPages(PageStackView stack, LinePlace place, Runnable placed) {
        int[] line = surface.pageLineOf(place.ordinal());
        if (line == null) {
            placed.run();
            return;
        }
        Runnable put = () -> {
            stack.placeLine(line[0], line[1], place.height());
            placed.run();
        };
        if (stack.getViewportBounds().getHeight() > 0) {
            put.run();
            return;
        }
        stack.viewportBoundsProperty().addListener(new javafx.beans.value.ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends javafx.geometry.Bounds> observable, javafx.geometry.Bounds was, javafx.geometry.Bounds is) {
                if (is.getHeight() > 0) {
                    stack.viewportBoundsProperty().removeListener(this);
                    Platform.runLater(put);
                }
            }
        });
    }

    /**
     * Puts the reader's place back on a stack of pages just laid again. A new stack has no
     * viewport to scroll until it is laid out, a pulse or two after it is shown, so the place
     * waits for the viewport.
     */
    private static void restorePlace(PageStackView stack, PageStackView.Anchor place) {
        if (stack.getViewportBounds().getHeight() > 0) {
            stack.restore(place);
            return;
        }
        stack.viewportBoundsProperty().addListener(new javafx.beans.value.ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends javafx.geometry.Bounds> observable, javafx.geometry.Bounds was, javafx.geometry.Bounds is) {
                if (is.getHeight() > 0) {
                    stack.viewportBoundsProperty().removeListener(this);
                    Platform.runLater(() -> stack.restore(place));
                }
            }
        });
    }

    private void show(Opened opened) {
        Loaded loaded = opened.host();
        // the same document read again, after a mark or an edit, keeps the page the reader is on: the pages are laid
        // again from the top, and the line that stood at the top of the view is put back there
        Optional<PageStackView.Anchor> place = shown != null && pageStack != null && surface.view() == DocumentSurfaceView.View.PAGE_LAYOUT
                && PublicId.equals(shown.anchor(), loaded.document().anchor()) ? pageStack.anchor() : Optional.empty();
        // the document that is shown, read again after an edit, a mark, a comment or a commit: what did not change stays as it is drawn
        boolean again = shown != null && PublicId.equals(shown.anchor(), loaded.document().anchor());
        if (!again) {
            places.forget();                                           // a place carried between views is a line of the document it was taken in
            lastPlaced = null;
            carriedWords = PlaceWords.NONE;
        }
        boolean eyeShown = placeEye.showing();
        placeEye.hide();                                               // the reading the eye pointed into is drawn again
        shown = loaded.document();
        assembly = opened.assembly();
        members = opened.members();
        histories.clear();
        facts.clear();
        shownPath = loaded.path();
        shownAsOf = opened.asOf();
        summaries = CommitSummaries.merge(members.values().stream().map(Loaded::summaries).toList());
        trackEdits(again);
        surface.setPast(shownAsOf != Long.MAX_VALUE);
        if (!again) {
            readingOrdinal = -1;
        }
        readBookmarks();
        if (again) {
            surface.showChanged(assembly);
        } else {
            surface.show(assembly);
        }
        if (sidePanel != null && sidePanel.getParent() != null) {
            sidePanel.refresh();                                       // a closed panel reads its list when it opens
        }
        find(false);                                               // the document was read again: its matches are counted again
        Runnable replacing = afterRead;
        afterRead = null;
        if (replacing != null) {
            Platform.runLater(replacing);                              // once this showing has said what it has to say
        }
        arrive(again, eyeShown);                                       // a go-to that waited for this document, or the place one landed at
        fillAttributesMenu();
        pendingEdit = members.values().stream().anyMatch(Loaded::pending);
        repositoryPanel.refresh(state -> {
            state.remotes().stream().findFirst().ifPresent(remote -> GitRepositoryTerms.record(shown.anchor(), remote.url(), state.branch()));
            followHead(state);
        });
        showingMember(assembly.host());
        documentArea.refreshExpandedView();
        if (surface.view() == DocumentSurfaceView.View.PAGE_LAYOUT) {
            buildPages();                                              // the pages follow the document
            place.ifPresent(at -> restorePlace(pageStack, at));
        } else if (surface.view() == DocumentSurfaceView.View.GRAPH) {
            // As does the graph, with its modes and the centre: a load that ends after the person
            // chose Graph found no document then, so showCenter left the surface in place; a store
            // slower to read, as Rocks is, made that the usual case (IKE-Network/ike-issues#1313).
            showCenter(DocumentSurfaceView.View.GRAPH);
        }
        readNamedConcepts();
        // a line that is shown twice, in an abstract and in the body, is one line: it is counted once
        int affirmed = (int) assembly.lines().stream().filter(l -> !l.affirmers().isEmpty()).map(StoredLine::nid).distinct().count();
        int references = assembly.references().values().stream().mapToInt(List::size).sum();
        long edited = assembly.lines().stream().filter(DocumentSurfaceView::uncommitted).map(StoredLine::nid).distinct().count();
        editedLines = edited;
        editedDocuments = (int) members.values().stream().filter(Loaded::pending).count();
        if (messageFor == null || !PublicId.equals(messageFor, shown.anchor())) {
            pendingBar.clearMessage();                                 // a message is for the document it was typed under
            messageFor = shown.anchor();
        }
        if (pendingEdit) {
            pendingBar.showSigned(signsAnnotations());
        }
        pendingBar.committable(DocumentEditor.committable(shown));
        replaceEvery.getTooltip().setText("Put these words in place of every match, as edits you can " + keepWord() + " or discard");
        pendingBar.show(pendingEdit, loaded.restorable(), edited, editedDocuments,
                members.values().stream().filter(Loaded::pending).allMatch(Loaded::saved));
        askAboutUnsaved();
        int children = assembly.children().size();
        List<DocumentAssembly.Include> unresolved = assembly.unresolved();
        int blocks = shown.root() == null ? -1 : assembly.byPath().values().stream().mapToInt(m -> m.document().blocks().size()).sum();
        String tail = shown.root() == null ? "no structure; re-materialize to add it"
                : blocks + " blocks, " + references + " references, "
                + affirmed + " affirmed lines";
        if (shownAsOf != Long.MAX_VALUE && shown.lines().isEmpty()) {
            statusLine.setText("The document has no version as of " + DateTimeUtil.format(shownAsOf) + "; move the view's time later to read it.");
            return;
        }
        String lost = unresolved.isEmpty() ? "" : unresolved.size() + " include(s) left as lines: "
                + unresolved.stream().map(DocumentAssembly.Include::target).limit(3).collect(Collectors.joining(", ")) + (unresolved.size() > 3 ? ", …" : "");
        statusLine.setText((shownAsOf == Long.MAX_VALUE ? "" : "As of " + DateTimeUtil.format(shownAsOf)
                + ", read only: the document as it stood then; move the view's time to the latest to edit it. ")
                + readWith(assembly.set())
                // the bar above the line counts the edited lines, so the line does not count them again
                + DocumentFooter.line(assembly.storedLines(), blocks, references, affirmed, children, 0, lost));
        statusDetail = status(shown, tail
                + (children == 0 ? "" : "; " + children + " included document(s) shown in place")
                + (lost.isEmpty() ? "" : "; " + lost)
                + (edited == 0 ? "" : "; " + edited + " line(s) edited in Komet, "
                + (commits() ? "uncommitted: Commit, below, records them in git" : "pending: Save, below, keeps them"))
                + (repoRoot == null || shownPath == null || !Files.isRegularFile(repoRoot.resolve(shownPath))
                ? "; no working tree holds the file: Open file… to annotate" : ""));
        Tooltip detail = new Tooltip(statusDetail);
        detail.setWrapText(true);
        detail.setMaxWidth(420);
        statusLine.setTooltip(detail);
    }

    private String status(StoredDocument document, String tail) {
        String name = StampNames.name(view(), PrimitiveData.nid(document.anchor()));
        String commit = document.commit().isEmpty() ? "?" : document.commit().substring(0, Math.min(7, document.commit().length()));
        int lines = assembly == null ? document.lines().size() : assembly.storedLines();     // a line shown twice is one line
        return name + " @ " + commit + " — " + lines + " lines, " + document.manifestVersions() + " manifest versions, " + tail;
    }

    // ── print ─────────────────────────────────────────────────────────────────

    /**
     * The shown document as the print writers read it: the host with each resolved child flowed
     * in place of its include line, the children's titles at their includes' level offsets.
     *
     * @return the model, empty before a document is shown
     */
    public Optional<DocumentModel> model() {
        if (shown == null) {
            return Optional.empty();
        }
        // a table's columns are fitted to the measure of the page the model is for, in its fonts
        PrintSettings settings = documentArea.settings().get();
        double[] dims = PagedDocumentEngine.pageDimensionsPoints(settings);
        surface.printOn(settings.theme(), dims[0] - settings.margins().left() - settings.margins().right());
        if (assembly == null) {
            return Optional.of(StoredDocumentModel.of(shown, Map.of(), surface.printing()));
        }
        // each include line with what it shows: the whole file, or the tagged regions it names; every line as it
        // reads, a conditional's leavings gone and an attribute reference as its value
        return Optional.of(StoredDocumentModel.of(assembly, surface.printing()));
    }

    /**
     * Puts the view's body in the card's centre: the Document surface for the Reading and Source
     * views, the page stack for the Page layout — laid out at once from JavaFX's greedy line
     * breaks, then settled on Typst's exact lines when typst answers.
     *
     * @param view the view to show
     */
    private void showCenter(DocumentSurfaceView.View view) {
        boolean graphShown = view == DocumentSurfaceView.View.GRAPH && shown != null;
        modes.setVisible(graphShown);
        modes.setManaged(graphShown);
        if (view == DocumentSurfaceView.View.PAGE_LAYOUT && shown != null) {
            buildPages();
            return;
        }
        pageStack = null;
        pageGeneration++;
        showSettling(false);
        pageIndicator.setVisible(false);
        pageIndicator.setManaged(false);
        across.setVisible(false);
        across.setManaged(false);
        if (graphShown) {
            graph.show(assembly);
            showOverArea(graph.node());
            host.setBottom(footer);                                    // the footer stays with the surface, which is not in the scene now
            find(false);                                               // a tree built again has other rows to find
            return;
        }
        graph.show(null);
        showOverArea(null);
        host.setBottom(null);
        // the pages and the graph took the footer under themselves: it is the surface's again, or the card would stand without one
        documentArea.surface().setFooter(footer);
    }

    /**
     * Shows a view in the document area's place, or the area again: the area stays in the scene,
     * hidden, so it is never detached.
     *
     * @param view the Graph view's or the pages' node, or {@code null} for the document area
     */
    private void showOverArea(Node view) {
        Node area = documentArea.fxObject();
        center.getChildren().removeIf(child -> child != area);
        over.setContent(view);
        if (view != null) {
            center.getChildren().add(over);
        }
        center.getChildren().add(placeEye.layer());                  // the eye's layer stands over whichever view is shown
        area.setVisible(view == null);
        area.setManaged(view == null);
    }

    @Override
    public dev.ikm.komet.framework.view.ViewProperties viewProperties() {
        return getCardViewProperties();
    }

    /** What the Graph view asks of the card: the surface's selection and layer, the card's acts. */
    private DocumentGraphView.Host graphHost() {
        return new DocumentGraphView.Host() {
            @Override
            public Optional<String> bookmarkOn(long lineNid) {
                return Optional.ofNullable(bookmarkNames.get(lineNid));
            }

            @Override
            public void bookmarkSelection() {
                StampedDocumentCard.this.bookmarkSelection();
            }

            @Override
            public ViewCalculator view() {
                return StampedDocumentCard.this.view();
            }

            @Override
            public Optional<String> numberOf(long block) {
                return surface == null ? Optional.empty() : surface.numberOf(block);
            }

            @Override
            public CommitSummaries summaries() {
                return summaries;
            }

            @Override
            public Optional<StoredNodeFacts.NodeFacts> facts(DocumentGraph.Node node) {
                Loaded loaded = members.get(node.member().path());
                boolean pending = loaded != null && loaded.pending();
                return facts.computeIfAbsent(node.nid(), nid -> {
                    try {
                        return StoredNodeFacts.read(nid, view(), pending);
                    } catch (RuntimeException failure) {
                        LOG.warn("Reading node {} of {} failed", nid, node.member().path(), failure);
                        return Optional.empty();
                    }
                });
            }

            @Override
            public DocumentHistory history(DocumentAssembly.Member member) {
                Loaded loaded = members.get(member.path());
                boolean pending = loaded != null && loaded.pending();
                return histories.computeIfAbsent(member.path(), p -> {
                    try {
                        return DocumentHistory.load(member.document(), pending);
                    } catch (RuntimeException failure) {
                        LOG.warn("Reading the history of {} failed", member.path(), failure);
                        return DocumentHistory.NONE;
                    }
                });
            }

            @Override
            public void highlightCommit(long stampNid) {
                surface.highlightCommit(stampNid);
            }

            @Override
            public void status(String text) {
                StampedDocumentCard.this.status(text);
            }

            @Override
            public Image identicon(StampEntity<?> stamp) {
                return surface.badge(stamp);
            }

            @Override
            public boolean layer(DocumentSurfaceView.Layer layer) {
                return surface.layer(layer);
            }

            @Override
            public Optional<LineSelection> selection() {
                return surface.selection();
            }

            @Override
            public void select(LineSelection selection) {
                surface.select(selection);
            }

            @Override
            public void clearSelection() {
                surface.clearSelection();
            }

            @Override
            public void annotate(AnnotationKind kind) {
                StampedDocumentCard.this.annotate(kind);
            }

            @Override
            public void showHistory() {
                StampedDocumentCard.this.showHistory();
            }

            @Override
            public void editSelectedBlock() {
                surface.editSelectedBlock();
            }

            @Override
            public void editSentence(long sentence, String text) {
                StampedDocumentCard.this.askToEditSentence(sentence, text);
            }

            @Override
            public void showingMember(DocumentAssembly.Member member) {
                StampedDocumentCard.this.showingMember(member);
            }
        };
    }

    // ── attributes set for this card ──────────────────────────────────────────

    /** What the status line says of the attributes the card set: nothing when the document is read as written. */
    static String readWith(List<String> set) {
        return set.isEmpty() ? "" : "Read with " + String.join(", ", set) + " set. ";
    }

    /** The attribute names this card sets for a document, as its preferences keep them. */
    private List<String> attributesSet(PublicId anchor) {
        String kept;
        try {
            kept = preferences().get(PREF_ATTRIBUTES + foldsKey(anchor), "");
        } catch (RuntimeException | AssertionError e) {
            return List.of();
        }
        return kept.isBlank() ? List.of() : java.util.Arrays.stream(kept.split(",")).map(String::strip).filter(n -> !n.isEmpty()).distinct().toList();
    }

    /**
     * Sets or clears an attribute for the shown document on this card, and reads the document
     * again: every view, the pages and the PDF among them, then reads it with the attribute.
     *
     * @param name the attribute's name
     * @param set  whether the card sets it
     */
    public void setAttribute(String name, boolean set) {
        if (shown == null || name == null || name.isBlank()) {
            return;
        }
        List<String> names = new ArrayList<>(attributesSet(shown.anchor()));
        if (set ? names.contains(name) || !names.add(name) : !names.remove(name)) {
            return;
        }
        try {
            if (names.isEmpty()) {
                preferences().remove(PREF_ATTRIBUTES + foldsKey(shown.anchor()));
            } else {
                preferences().put(PREF_ATTRIBUTES + foldsKey(shown.anchor()), String.join(",", names));
            }
            syncPreferences();
        } catch (RuntimeException | AssertionError e) {
            LOG.warn("The attributes set for {} could not be kept", shown.anchor(), e);
        }
        open(shown.anchor(), null, null);
    }

    /** @return the attribute names this card set for the shown document */
    public List<String> attributesSet() {
        return assembly == null ? List.of() : assembly.set();
    }

    /**
     * Fills the More menu's attributes: every name a conditional of the shown document asks
     * about, checked where this card sets it; one the document sets itself is shown checked and
     * cannot be changed here, since the document's own line has the last word.
     */
    private void fillAttributesMenu() {
        attributesMenu.getItems().clear();
        if (assembly == null) {
            attributesMenu.setDisable(true);
            return;
        }
        List<String> names = new ArrayList<>(DocumentConditions.of(assembly).names());
        for (String name : assembly.set()) {
            if (!names.contains(name)) {
                names.add(name);
            }
        }
        attributesMenu.setDisable(false);
        if (names.isEmpty()) {
            MenuItem none = new MenuItem("No conditional in this document asks about an attribute");
            none.setDisable(true);
            attributesMenu.getItems().add(none);
            return;
        }
        DocumentAttributes atEnd = assembly.lines().isEmpty() ? DocumentAttributes.intrinsic()
                : assembly.memberAt(assembly.lines().size() - 1)
                .map(member -> assembly.attributes(member, assembly.lines().getLast().nid())).orElse(DocumentAttributes.intrinsic());
        for (String name : names) {
            boolean here = assembly.set().contains(name);
            boolean byDocument = !here && atEnd.defined(name);
            CheckMenuItem item = new CheckMenuItem(byDocument ? name + " (set by the document)" : name);
            item.setId("stampedDocumentAttribute-" + name);
            item.setSelected(here || byDocument);
            item.setDisable(byDocument);
            item.setOnAction(e -> setAttribute(name, item.isSelected()));
            attributesMenu.getItems().add(item);
        }
    }

    // ── the side panel and bookmarks ─────────────────────────────────────────

    /** Opens the side panel at the card's left, or closes it. */
    private void showSidePanel(boolean open) {
        if (sidePanel == null) {
            return;
        }
        host.setLeft(open ? sidePanel : null);
        if (open) {
            sidePanel.refresh();
            sidePanel.readingAt(readingOrdinal);
        }
    }

    /** @return the list the side panel showed last on this card; the contents at first */
    private DocumentLists.Kind sideListRemembered() {
        String name = preferences().get(PREF_SIDE_LIST, DocumentLists.Kind.CONTENTS.name());
        for (DocumentLists.Kind kind : DocumentLists.Kind.values()) {
            if (kind.name().equals(name)) {
                return kind;
            }
        }
        return DocumentLists.Kind.CONTENTS;
    }

    /**
     * Opens the side panel on a list; must be called on the JavaFX application thread.
     *
     * @param kind the list
     */
    void showSideList(DocumentLists.Kind kind) {
        sideButton.setSelected(true);
        if (sidePanel != null) {
            sidePanel.choose(kind);
        }
    }

    /** @return the side panel, for tests and automation */
    Optional<DocumentSidePanel> sidePanel() {
        return Optional.ofNullable(sidePanel);
    }

    private DocumentSidePanel.Host sideHost() {
        return new DocumentSidePanel.Host() {
            @Override
            public List<DocumentLists.Entry> entries(DocumentLists.Kind kind) {
                return sideEntries(kind);
            }

            @Override
            public void goTo(DocumentLists.Entry entry) {
                goToEntry(entry);
            }

            @Override
            public void stepBookmark(boolean forward) {
                StampedDocumentCard.this.stepBookmark(forward);
            }

            @Override
            public void renameBookmark(DocumentBookmarks.Placed bookmark) {
                StampedDocumentCard.this.renameBookmark(bookmark);
            }

            @Override
            public void shareBookmark(DocumentBookmarks.Placed bookmark) {
                StampedDocumentCard.this.shareBookmark(bookmark);
            }

            @Override
            public void moveBookmark(DocumentBookmarks.Placed bookmark) {
                StampedDocumentCard.this.moveBookmark(bookmark);
            }

            @Override
            public void removeBookmark(DocumentBookmarks.Placed bookmark) {
                StampedDocumentCard.this.removeBookmark(bookmark);
            }

            @Override
            public boolean hasSelection() {
                return surface != null && surface.selection().isPresent();
            }

            @Override
            public boolean documentShown() {
                return assembly != null;
            }

            @Override
            public void listChosen(DocumentLists.Kind kind) {
                preferences().put(PREF_SIDE_LIST, kind.name());
                syncPreferences();
            }

            @Override
            public void widthChosen(double width) {
                preferences().putDouble(PREF_SIDE_WIDTH, width);
                syncPreferences();
            }
        };
    }

    /** The entries of a list of the side panel, for the document shown. */
    private List<DocumentLists.Entry> sideEntries(DocumentLists.Kind kind) {
        if (surface == null || assembly == null) {
            return List.of();
        }
        return switch (kind) {
            case CONTENTS -> DocumentLists.contents(surface.panelHeadings());
            case FIGURES -> DocumentLists.captions(surface.panelCaptions(Captions.Kind.FIGURE));
            case TABLES -> DocumentLists.captions(surface.panelCaptions(Captions.Kind.TABLE));
            case INDEX -> DocumentLists.index(surface.panelIndexTerms());
            case BOOKMARKS -> DocumentLists.bookmarks(bookmarks);
        };
    }

    /** Goes to an entry's place in the view shown; the panel marks it at once, before the view has settled. */
    private void goToEntry(DocumentLists.Entry entry) {
        if (surface == null || !entry.goes()) {
            return;
        }
        goToLines(entry.first(), entry.last());
    }

    /**
     * Goes to lines: they become the selection, the first is put in the middle of the view shown as a view
     * switch puts a place, and in the Reading view its block is marked until the reader clicks in the document.
     */
    private void goToLines(int first, int last) {
        int block = surface.goTo(first, last);
        placeLine(new LinePlace(first, LinePlace.MIDDLE));
        markBlockSoon(block);
        readingAt(first);
    }

    /**
     * Marks the block a go-to brought into sight, as Show marks its place, until the reader clicks
     * in the document: a ledger chunk in the Source view, a block in the Reading view.
     */
    private void markBlockSoon(int blockIndex) {
        if (blockIndex < 0 || surface.view() == DocumentSurfaceView.View.SOURCE) {
            clearShown();                                              // a ledger of two hundred lines is too much to mark: the selection says the line
            return;
        }
        clearShown();
        markShown(null, blockIndex, ++shownGeneration, 6);
    }

    @Override
    public void readingMoved() {
        if (sidePanel != null && sidePanel.getParent() != null) {
            readingAt(linePlace().map(LinePlace::ordinal).orElse(readingOrdinal));
        }
    }

    /** The reader is at a line: the side panel selects its entry. */
    private void readingAt(int ordinal) {
        readingOrdinal = ordinal;
        if (sidePanel != null && sidePanel.getParent() != null) {
            sidePanel.readingAt(ordinal);
        }
    }

    /** The node the shown document's local bookmarks are kept in; nothing when no document is shown. */
    private Optional<KometPreferences> bookmarkNode() {
        return shown == null ? Optional.empty() : Optional.of(preferences().node(BOOKMARKS_NODE).node(foldsKey(shown.anchor())));
    }

    /** @return the reader's own bookmarks in the shown document, as the card keeps them */
    private List<DocumentBookmarks.Bookmark> localBookmarks() {
        Optional<KometPreferences> node = bookmarkNode();
        if (node.isEmpty()) {
            return List.of();
        }
        List<DocumentBookmarks.Bookmark> local = new ArrayList<>();
        try {
            for (String key : node.get().keys()) {
                DocumentBookmarks.Bookmark.decode(key, node.get().get(key, "")).ifPresent(local::add);
            }
        } catch (java.util.prefs.BackingStoreException | RuntimeException unread) {
            LOG.warn("The bookmarks of {} could not be read", shownPath, unread);
        }
        return local;
    }

    /** Reads where the shown document has its bookmarks, local and shared, for the side panel and the margins. */
    private void readBookmarks() {
        if (assembly == null) {
            bookmarks = List.of();
            bookmarkNames = Map.of();
            return;
        }
        List<StoredLine> lines = assembly.lines();
        DocumentAssembly reading = assembly;
        // a local bookmark's line is found by its public id, which names a line the store knows or none: no nid is made for it
        bookmarks = DocumentBookmarks.place(localBookmarks(), id -> {
            try {
                return PrimitiveData.get().hasUuid(id) ? reading.ordinal(PrimitiveData.nid(id)) : -1;
            } catch (RuntimeException unknown) {
                return -1;
            }
        }, lines.stream().map(StoredLine::text).toList());
        Map<Long, String> names = new HashMap<>();
        for (DocumentBookmarks.Placed bookmark : bookmarks) {
            if (!bookmark.gone()) {
                names.putIfAbsent(lines.get(bookmark.first()).nid(), bookmark.name());
            }
        }
        bookmarkNames = Map.copyOf(names);
    }

    /** @return a line's public id, or nothing for a nid the knowledge base cannot name */
    private static UUID lineId(long nid) {
        try {
            return PrimitiveData.publicId(nid).asUuidArray()[0];
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    /** The bookmarks changed: they are read again, the margins mark them, the side panel lists them. */
    private void bookmarksChanged() {
        readBookmarks();
        if (surface != null) {
            surface.bookmarksChanged();
        }
        if (graph != null) {
            graph.relayer();
        }
        if (sidePanel != null && sidePanel.getParent() != null) {
            sidePanel.refresh();                                       // a closed panel reads its list when it opens
        }
    }

    /** Keeps a local bookmark; says so in the status line when the preferences could not take it. */
    private boolean keep(DocumentBookmarks.Bookmark bookmark) {
        Optional<KometPreferences> node = bookmarkNode();
        if (node.isEmpty()) {
            return false;
        }
        try {
            node.get().put(bookmark.key(), bookmark.encode());
            syncPreferences();
            return true;
        } catch (RuntimeException | AssertionError refused) {
            LOG.warn("The bookmark {} of {} could not be kept", bookmark.name(), shownPath, refused);
            status("The bookmark could not be kept: " + refused.getMessage());
            return false;
        }
    }

    /** Forgets a local bookmark. */
    private void forget(DocumentBookmarks.Bookmark bookmark) {
        bookmarkNode().ifPresent(node -> {
            node.remove(bookmark.key());
            syncPreferences();
        });
    }

    @Override
    public Map<Long, String> bookmarkedLines() {
        return bookmarkNames;
    }

    @Override
    public void bookmarkSelection() {
        if (surface == null || assembly == null) {
            return;
        }
        Optional<LineSelection> selected = surface.selection();
        if (selected.isEmpty()) {
            status("Select the lines to bookmark first.");
            return;
        }
        int first = selected.get().min();
        int last = selected.get().max();
        for (DocumentBookmarks.Placed bookmark : bookmarks) {
            if (!bookmark.gone() && bookmark.first() == first) {
                renameBookmark(bookmark);                            // one bookmark begins on a line: asking again renames it
                return;
            }
        }
        askBookmarkName("Bookmark", "Name the bookmark. Only you see it, until you share it from the side panel's Bookmarks list.",
                DocumentBookmarks.defaultName(surface.sectionAt(first), surface.wordsAt(first)))
                .ifPresent(name -> addBookmark(first, last, name));
    }

    /**
     * Bookmarks lines of the shown document, as Bookmark… does once it has the name; must be called on the JavaFX
     * application thread.
     *
     * @param first the ordinal of the first line
     * @param last  the ordinal of the last
     * @param name  the bookmark's name
     * @return whether the bookmark was kept
     */
    boolean addBookmark(int first, int last, String name) {
        if (assembly == null || first < 0 || first >= assembly.lines().size()) {
            return false;
        }
        UUID from = lineId(assembly.lines().get(first).nid());
        UUID to = lineId(assembly.lines().get(Math.clamp(last, first, assembly.lines().size() - 1)).nid());
        if (from == null) {
            status("That line has no identity in the knowledge base to keep a bookmark by.");
            return false;
        }
        if (!keep(new DocumentBookmarks.Bookmark(from, to == null ? from : to, name, surface.sectionAt(first),
                DocumentBookmarks.digest(assembly.lines().get(first).text())))) {
            return false;
        }
        bookmarksChanged();
        status("Bookmarked \u201c" + name + "\u201d. The side panel's Bookmarks list has it.");
        return true;
    }

    /** @return the lines selected in the document, for tests and automation */
    Optional<LineSelection> lineSelection() {
        return surface == null ? Optional.empty() : surface.selection();
    }

    /** @return the shown document's bookmarks as it has them, for tests and automation */
    List<DocumentBookmarks.Placed> bookmarks() {
        return bookmarks;
    }

    /** Asks for a bookmark's name; nothing when the reader cancels or gives none. */
    private Optional<String> askBookmarkName(String title, String header, String initial) {
        TextInputDialog dialog = new TextInputDialog(initial);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText("Name:");
        dialog.getDialogPane().setId("stampedDocumentBookmarkDialog");
        dialog.getEditor().setPrefColumnCount(40);
        dialog.initOwner(window());
        return dialog.showAndWait().map(String::strip).filter(name -> !name.isEmpty());
    }

    private void renameBookmark(DocumentBookmarks.Placed bookmark) {
        Optional<String> name = askBookmarkName("Rename Bookmark",
                bookmark.shared() ? "The bookmark's new name, written into its anchor in the document as an edit you can " + keepWord() + " or discard." : "The bookmark's new name.",
                bookmark.name());
        if (name.isEmpty() || name.get().equals(bookmark.name())) {
            return;
        }
        if (bookmark.shared()) {
            if (!surface.editLine(bookmark.first(), text -> DocumentBookmarks.renamed(text, bookmark.id(), name.get()))) {
                status("That bookmark's line cannot be edited here; Edit block opens its source.");
            }
            return;                                                      // the document is read again, and lists it renamed
        }
        if (keep(bookmark.local().named(name.get()))) {
            bookmarksChanged();
        }
    }

    void shareBookmark(DocumentBookmarks.Placed bookmark) {
        if (bookmark.shared() || bookmark.gone() || assembly == null) {
            return;
        }
        String id = DocumentBookmarks.idFor(bookmark.name(), DocumentBookmarks.ids(assembly.lines().stream().map(StoredLine::text).toList()));
        if (!surface.editLine(bookmark.first(), text -> DocumentBookmarks.anchored(text, id, bookmark.name()))) {
            status("Only a line of a paragraph, a list item or a heading takes a shared bookmark, and this one is not.");
            return;
        }
        forget(bookmark.local());
        bookmarksChanged();
        status("Shared \u201c" + bookmark.name() + "\u201d: the anchor [[" + id + "]] is written into its line, an edit you can " + keepWord() + " or discard."
                + " Every reader has it once it is " + (commits() ? "committed." : "saved."));
    }

    private void moveBookmark(DocumentBookmarks.Placed bookmark) {
        Optional<LineSelection> selected = surface == null ? Optional.empty() : surface.selection();
        if (bookmark.shared() || selected.isEmpty() || assembly == null) {
            return;
        }
        int first = selected.get().min();
        UUID from = lineId(assembly.lines().get(first).nid());
        UUID to = lineId(assembly.lines().get(selected.get().max()).nid());
        if (from == null) {
            return;
        }
        forget(bookmark.local());
        if (keep(new DocumentBookmarks.Bookmark(from, to == null ? from : to, bookmark.name(), surface.sectionAt(first),
                DocumentBookmarks.digest(assembly.lines().get(first).text())))) {
            bookmarksChanged();
        }
    }

    private void removeBookmark(DocumentBookmarks.Placed bookmark) {
        if (!bookmark.shared()) {
            forget(bookmark.local());
            bookmarksChanged();
            status("Removed the bookmark \u201c" + bookmark.name() + "\u201d.");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Remove Shared Bookmark");
        confirm.getDialogPane().setId("stampedDocumentRemoveBookmarkDialog");
        confirm.setHeaderText("Remove \u201c" + bookmark.name() + "\u201d from the document?");
        confirm.setContentText("Its anchor [[" + bookmark.id() + "]] is taken out of the line, an edit you can " + keepWord() + " or discard. "
                + "A cross-reference to it would no longer find it.");
        ButtonType remove = new ButtonType("Remove");
        confirm.getButtonTypes().setAll(remove, ButtonType.CANCEL);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(b -> b == remove).isPresent()
                && !surface.editLine(bookmark.first(), text -> DocumentBookmarks.unanchored(text, bookmark.id()))) {
            status("That bookmark's line cannot be edited here; Edit block opens its source.");
        }
    }

    /** Goes to the next bookmark after the selected line, or after the line at the top of the view, or to the one before it. */
    void stepBookmark(boolean forward) {
        int here = surface == null ? readingOrdinal : surface.selection().map(LineSelection::min).orElse(readingOrdinal);
        DocumentBookmarks.Placed to = null;
        for (DocumentBookmarks.Placed bookmark : bookmarks) {
            if (bookmark.gone()) {
                continue;
            }
            if (forward && bookmark.first() > here && (to == null || bookmark.first() < to.first())) {
                to = bookmark;
            } else if (!forward && bookmark.first() < here && (to == null || bookmark.first() > to.first())) {
                to = bookmark;
            }
        }
        if (to == null) {
            status(bookmarks.stream().allMatch(DocumentBookmarks.Placed::gone) ? "The document has no bookmarks to go to."
                    : forward ? "No bookmark comes after this place." : "No bookmark comes before this place.");
            return;
        }
        goToLines(to.first(), to.last());
    }

    /** The reader's folds in the shown document, kept with the card's preferences under the document's identity. */
    @Override
    public void rememberFolds(List<String> keys) {
        if (shown == null) {
            return;
        }
        String joined = String.join(FOLD_SEPARATOR, keys);
        try {
            if (joined.isEmpty()) {
                preferences().remove(PREF_FOLDS + foldsKey(shown.anchor()));
            } else if (joined.length() < java.util.prefs.Preferences.MAX_VALUE_LENGTH) {
                preferences().put(PREF_FOLDS + foldsKey(shown.anchor()), joined);
            }
            syncPreferences();
        } catch (RuntimeException | AssertionError e) {
            // the fold stands on the surface either way; what could not be kept is only the memory of it
            LOG.warn("The folds of {} could not be remembered", shownPath, e);
        }
    }

    @Override
    public List<String> rememberedFolds() {
        if (shown == null) {
            return List.of();
        }
        String joined = preferences().get(PREF_FOLDS + foldsKey(shown.anchor()), "");
        return joined.isEmpty() ? List.of() : List.of(joined.split(FOLD_SEPARATOR));
    }

    /** A document's part of a preference key: its anchor's first UUID, never a nid. */
    private static String foldsKey(PublicId anchor) {
        return anchor.asUuidArray()[0].toString();
    }

    /**
     * Carries what the card keeps of a document, its folds and its attribute settings, to the anchor
     * it was read in again under when its file was given a document ID.
     *
     * @return the anchor it has now
     */
    private PublicId carryOver(PublicId before, PublicId now) {
        for (String prefix : List.of(PREF_FOLDS, PREF_ATTRIBUTES)) {
            String kept = preferences().get(prefix + foldsKey(before), null);
            if (kept != null && preferences().get(prefix + foldsKey(now), null) == null) {
                preferences().put(prefix + foldsKey(now), kept);
                preferences().remove(prefix + foldsKey(before));
            }
        }
        syncPreferences();
        return now;
    }

    /** @return the Graph view, for automation and tests */
    public Optional<TreeView<DocumentGraphView.Row>> graphTree() {
        return surface != null && surface.view() == DocumentSurfaceView.View.GRAPH ? Optional.of(graph.tree()) : Optional.empty();
    }

    /** Lays the pages out: the greedy pass now, Typst's in the background. */
    private void buildPages() {
        int generation = ++pageGeneration;
        PrintSettings settings = documentArea.settings().get();
        double[] dims = PagedDocumentEngine.pageDimensionsPoints(settings);
        MarginPreset m = settings.margins();
        pageGeometry = new LayoutOracle.Geometry(dims[0], dims[1], m.left(), m.top(), dims[0] - m.left() - m.right(), dims[1] - m.top() - m.bottom());
        surface.printOn(settings.theme(), pageGeometry.contentWidth());
        pageUnits = surface.pageUnits(settings.theme());
        GreedyFxOracle greedy = new GreedyFxOracle(DocumentFonts.SERIF, DocumentFonts.MONO);
        greedyLayout = greedy.layout(pageUnits, pageGeometry);
        typstLayout = null;
        pageModel = null;
        pagePasses = 0;
        surface.beginLineCheck(pageGeometry.contentLeft());
        surface.layoutLines(greedyLayout, pageUnits);
        pageStack = new PageStackView(settings, dims[0], dims[1], runningHead());
        pageStack.setTwoAcross(twoPages());
        pageStack.currentPageProperty().addListener((obs, was, is) -> showPageIndicator());
        pageStack.vvalueProperty().addListener((obs, was, is) -> readingMoved());
        pageStack.show(content());
        showOverArea(pageStack);
        // The footer stays with the document area's surface, which is not in the scene now: show it under the stack.
        host.setBottom(footer);
        pageIndicator.setVisible(true);
        pageIndicator.setManaged(true);
        // with the pages, however they came to be shown: chosen, or remembered and built once the document was read
        across.setVisible(bodyMode);
        across.setManaged(bodyMode);
        showPageIndicator();
        surface.renderSelection();
        find(false);                                                   // the pages' units are built again: their matches are counted again
        settle(generation, settings, greedy);
    }

    /** What the page stack shows: the surface's line areas and marginalia for the layout in force. */
    private PageStackView.Content content() {
        LayoutOracle.Layout layout = typstLayout != null ? typstLayout : greedyLayout;
        return new PageStackView.Content() {
            @Override
            public int pageCount() {
                return layout == null ? 1 : layout.pages();
            }

            @Override
            public List<PageStackView.Placed> backdrops(int page) {
                return surface.backdropsOn(page, pageGeometry.contentLeft(), pageGeometry.contentWidth());
            }

            @Override
            public List<PageStackView.Placed> lines(int page) {
                return surface.linesOn(page, pageGeometry.contentLeft(), pageGeometry.contentWidth(), pageGeometry.bandHeight());
            }

            @Override
            public List<PageStackView.Mark> marginalia(int page) {
                return surface.marginaliaOn(page);
            }

            @Override
            public List<PageStackView.Place> places(int page) {
                return surface.placesOn(page, pageGeometry.contentWidth(), pageGeometry.bandHeight());
            }

            @Override
            public void built(int page) {
                // a selection applied before an area's first layout breaks the incubator's highlight: the sheet is laid out now
                surface.renderSelection(page);
            }

            @Override
            public String section(int page) {
                return surface.sectionOn(page);
            }

            @Override
            public String folio(int page) {
                return layout == null ? Integer.toString(page + 1) : layout.folios().label(page);
            }

            @Override
            public boolean runningHead(int page) {
                return runningHeads().shown(page);
            }
        };
    }

    /** The running heads of the layout last asked, and that layout: the pages a chapter opens on are found once per layout. */
    private RunningHeads runningHeads = RunningHeads.EVERY_PAGE;
    private LayoutOracle.Layout runningHeadsOf;

    /** Which pages of the layout in force carry the running head: none that opens the title or a chapter. */
    private RunningHeads runningHeads() {
        LayoutOracle.Layout layout = typstLayout != null ? typstLayout : greedyLayout;
        if (layout == null) {
            return RunningHeads.EVERY_PAGE;
        }
        if (layout != runningHeadsOf) {
            runningHeads = RunningHeads.of(pageUnits, layout.lines());
            runningHeadsOf = layout;
        }
        return runningHeads;
    }

    /** The folios of the layout in force: where the body begins, and whether a title page stands before it. */
    private Folios folios() {
        LayoutOracle.Layout layout = typstLayout != null ? typstLayout : greedyLayout;
        return layout == null ? Folios.NONE : layout.folios();
    }

    /**
     * The second pass: writes the document as word-labelled Typst, asks typst where every word
     * fell, and re-flows the pages to its lines — keeping the line the reader is on where it is.
     */
    private void settle(int generation, PrintSettings settings, GreedyFxOracle greedy) {
        Optional<DocumentModel> model = model();
        if (model.isEmpty()) {
            return;
        }
        showSettling(true);
        List<LayoutOracle.Unit> units = pageUnits;
        LayoutOracle.Geometry geometry = pageGeometry;
        // The front lists' entries print their targets' pages: the greedy estimate's first, then the pages typst
        // found, until no entry's page changes (FrontLists), so the measured source is the document as printed.
        Map<String, Integer> targets = surface.entryTargets();
        Map<String, Integer> estimated = FrontLists.pages(greedyLayout, targets);
        TypstWriter.PageSetup setup = TypstPdf.setup(settings);
        CompletableFuture.supplyAsync(() -> {
            try {
                Path folder = Files.createTempDirectory("stamped-document-layout-");
                Path source = folder.resolve("layout.typ");
                Path fonts = DocumentFonts.extractTo(folder.resolve("fonts"));
                FrontLists.Settled settled = FrontLists.settle(model.get(), estimated, targets, numbered -> {
                    Files.writeString(source, TypstWriter.write(numbered, setup, TypstWriter.Labels.WORDS), java.nio.charset.StandardCharsets.UTF_8);
                    return new TypstOracle(folder, source, fonts, greedy::width).layout(units, geometry);
                });
                dump(folder, units, settled.layout());
                return Map.entry(folder, settled);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((answer, failure) -> Platform.runLater(() -> {
            if (generation != pageGeneration || pageStack == null) {
                return;                                              // the pages were rebuilt, or left, meanwhile
            }
            showSettling(false);
            if (failure != null) {
                Throwable cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("The pages keep JavaFX's layout: Typst could not lay them out: " + cause.getMessage());
                LOG.warn("Typst layout failed", cause);
                return;
            }
            FrontLists.Settled settled = answer.getValue();
            LayoutOracle.Layout layout = settled.layout();
            if (layout.lines().isEmpty()) {
                statusLine.setText("The pages keep JavaFX's layout: " + String.join("; ", layout.notes()));
                return;
            }
            oracleFolder = answer.getKey();
            typstLayout = layout;
            pageModel = settled.model();
            pagePasses = settled.passes();
            // the line the reader is looking at, kept by its stored line: Typst breaks lines where JavaFX did not, so
            // a unit's line number names other words once the pages are laid again
            Optional<LinePlace> place = places.take(pagePlace());
            Optional<PageStackView.Anchor> anchor = place.isEmpty() ? pageStack.anchor() : Optional.empty();
            surface.beginLineCheck(geometry.contentLeft());
            surface.layoutLines(layout, units);
            pageStack.show(content());
            boolean eyeShown = placeEye.showing();
            place.ifPresentOrElse(at -> placeLine(at, placeWords(place), eyeShown), () -> anchor.ifPresent(pageStack::restore));
            surface.renderSelection();
            showPageIndicator();
            // The footer's line stays the document's: how the pages settled is detail.
            if (statusLine.getTooltip() != null) {
                statusLine.getTooltip().setText(statusDetail + "\n\nPages settled on Typst's lines in " + layout.millis() + " ms"
                        + (settled.passes() > 1 ? ", the last of " + settled.passes() + " passes over the lists' page numbers" : "")
                        + (layout.notes().isEmpty() ? "" : " (" + String.join("; ", layout.notes()) + ")"));
            }
        }));
    }

    /** Writes the units and the lines the oracle made of them beside the source, for the fidelity report and for reading. */
    private static void dump(Path folder, List<LayoutOracle.Unit> units, LayoutOracle.Layout layout) throws IOException {
        StringBuilder u = new StringBuilder();
        for (LayoutOracle.Unit unit : units) {
            u.append(unit.index()).append('\t').append(unit.block()).append('\t').append(unit.kind()).append('\t')
                    .append(unit.text().replace("\n", "\\n")).append('\n');
        }
        Files.writeString(folder.resolve("units.txt"), u.toString(), java.nio.charset.StandardCharsets.UTF_8);
        StringBuilder l = new StringBuilder();
        for (LayoutOracle.Line line : layout.lines()) {
            l.append(String.format(java.util.Locale.ROOT, "p%d u%d x%.1f y%.1f [%d,%d)%s\t%s%n", line.page() + 1, line.unit(), line.x(), line.baseline(),
                    line.from(), line.to(), line.hyphenated() ? " -" : "", line.text(units.get(line.unit())).replace("\n", "\\n")));
        }
        Files.writeString(folder.resolve("lines.txt"), l.toString(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private void showSettling(boolean on) {
        settling.setVisible(on);
        settling.setManaged(on);
    }

    private void showPageIndicator() {
        if (pageStack != null) {
            int page = pageStack.currentPageProperty().get();
            java.util.OptionalInt facing = pageStack.facing(page);
            String place = facing.isPresent()
                    ? DocumentFooter.pages(folios(), Math.min(page, facing.getAsInt()), Math.max(page, facing.getAsInt()), pageStack.pageCount())
                    : DocumentFooter.page(folios(), page, pageStack.pageCount());
            pageIndicator.setText(place + (typstLayout == null ? "  ·  estimated" : ""));
        }
    }

    /** @return the concepts the shown document names, in the order it first names them, kept current as it changes */
    javafx.collections.ObservableList<dev.ikm.komet.layout.body.KlNamedConcept> namedConcepts() {
        return javafx.collections.FXCollections.unmodifiableObservableList(namedConcepts);
    }

    /**
     * Reads the concepts the shown document names, off the JavaFX thread: a block's name is looked up in
     * the store. Only a document that fills a journal is asked, since only its partner journal lists them.
     */
    private void readNamedConcepts() {
        if (!bodyMode || assembly == null) {
            return;
        }
        int generation = ++namedGeneration;
        DocumentAssembly read = assembly;
        ViewCalculator view = view();
        CompletableFuture.supplyAsync(() -> DocumentConcepts.read(read, name -> {
                    try {
                        return LocalConcepts.identity(name, view);
                    } catch (RuntimeException storeCannotSay) {
                        return dev.ikm.tinkar.common.id.PublicIds.of(LocalConcepts.uuid(name));
                    }
                }))
                .whenCompleteAsync((reading, failure) -> {
                    if (generation != namedGeneration) {
                        return;                                    // a later reading is on its way
                    }
                    if (failure != null) {
                        LOG.warn("Reading the concepts the document names failed", failure);
                        return;
                    }
                    namedReading = reading;
                    if (!reading.named().equals(namedConcepts)) {
                        namedConcepts.setAll(reading.named());
                    }
                }, Platform::runLater);
    }

    /**
     * Shows where the document names something: in the Reading view, where its name is drawn, with the
     * find bar open on the name so the person can step through its other places. Asked again for the
     * same name, it goes to the next place, and round to the first.
     *
     * @param named a concept or a statement the document names
     * @return whether a place was shown
     */
    boolean showNamed(dev.ikm.komet.layout.body.KlNamedConcept named) {
        if (surface == null || shown == null || named.name().isBlank()) {
            return false;
        }
        if (views.getValue() == DocumentSurfaceView.View.PAGE_LAYOUT || views.getValue() == DocumentSurfaceView.View.GRAPH) {
            views.select(DocumentSurfaceView.View.READING);            // the pages and the graph are not searched: the name is shown where the lines are text
        }
        boolean again = findBar.isVisible() && named.name().equals(findField.getText()) && !findMatches.isEmpty();
        if (again) {
            stepFind(1);
            markShownSoon(named.name(), findMatches.get(findAt).blockIndex());
            return true;
        }
        findBar.setVisible(true);
        findBar.setManaged(true);
        if (named.name().equals(findField.getText())) {
            find(true);
        } else {
            findField.setText(named.name());                           // the bar finds its text as it changes
        }
        if (findMatches.isEmpty()) {
            statusLine.setText("\u201c" + named.name() + "\u201d is not in the text of the Reading view: it may be in a part that is left out.");
            return false;
        }
        findAt = 0;                                                    // from the top of the document, wherever the reader was
        showFindMatch();
        markShownSoon(named.name(), findMatches.get(findAt).blockIndex());
        return true;
    }

    /** The style class of what Show marks on the page: a highlight that stays until the person clicks in the document. */
    private static final String SHOWN_MARK = "stamped-document-shown";
    /** What Show has marked. */
    private final List<Node> shownMarks = new ArrayList<>();
    /** Advanced at each marking; a marking that waited for its block to be drawn is dropped when another was asked for. */
    private int shownGeneration;

    /**
     * Marks where a name is shown, once the block it is in has been scrolled to and drawn: the chips and
     * the labels that show the name, or the block itself when its words are selected in its text or
     * drawn in a figure. The mark stays until the person clicks in the document, as a search's does.
     */
    private void markShownSoon(String name, int blockIndex) {
        clearShown();
        int generation = ++shownGeneration;
        markShown(name, blockIndex, generation, 6);
    }

    private void markShown(String name, int blockIndex, int generation, int tries) {
        javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.millis(220));
        wait.setOnFinished(e -> {
            if (generation != shownGeneration || documentArea == null) {
                return;
            }
            Node within = blockIndex >= 0 && blockIndex < documentArea.surface().blockCount()
                    ? documentArea.surface().block(blockIndex).stackNode() : null;
            if (within == null || within.getScene() == null) {
                if (tries > 0) {
                    markShown(name, blockIndex, generation, tries - 1);   // far from where the reader was: the block is not drawn yet
                }
                return;
            }
            List<Node> marks = new ArrayList<>();
            if (name != null) {
                collectShown(within, LocalConcepts.normal(name), marks);
            }
            if (marks.isEmpty()) {
                marks.add(within);
            }
            for (Node mark : marks) {
                mark.getStyleClass().add(SHOWN_MARK);
            }
            shownMarks.addAll(marks);
        });
        wait.play();
    }

    /** Takes the marks away: the person has clicked past them, or something else is to be shown. */
    private void clearShown() {
        shownGeneration++;
        for (Node mark : shownMarks) {
            mark.getStyleClass().removeAll(SHOWN_MARK, DocumentGraphView.KEPT_MARK);
        }
        shownMarks.clear();
        // and what a switch of view marked: the kept line's highlights, its Graph rows, its eye
        if (surface != null) {
            surface.clearMarkedLines();
        }
        if (graph != null) {
            graph.clearMarks();
        }
        placeEye.hide();
    }

    /** The chips and the labels under a node that show a name. A text area's words are selected where they are, not marked here. */
    private static void collectShown(Node node, String wanted, List<Node> marks) {
        if (node instanceof dev.ikm.komet.framework.controls.KonceptBadge) {
            if (showsName(node, wanted, true)) {
                marks.add(node);
            }
            return;
        }
        if (node instanceof jfx.incubator.scene.control.richtext.RichTextArea) {
            return;
        }
        if (node instanceof javafx.scene.control.Labeled labeled) {
            if (says(labeled.getText(), wanted, false)) {
                marks.add(labeled);
            }
            return;
        }
        if (node instanceof javafx.scene.text.Text text) {
            if (says(text.getText(), wanted, false)) {
                marks.add(text);
            }
            return;
        }
        if (node instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                collectShown(child, wanted, marks);
            }
        }
    }

    /** Whether a text under a node is the name, or the name cut short as a narrow chip shows it. */
    private static boolean showsName(Node node, String wanted, boolean whole) {
        if (node instanceof javafx.scene.text.Text text) {
            return says(text.getText(), wanted, whole);
        }
        if (node instanceof javafx.scene.control.Labeled labeled && says(labeled.getText(), wanted, whole)) {
            return true;
        }
        if (node instanceof javafx.scene.Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                if (showsName(child, wanted, whole)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a drawn text says a name: all of it when {@code whole}, else anywhere in it; a text cut short with an ellipsis says what it begins. */
    private static boolean says(String drawn, String wanted, boolean whole) {
        if (drawn == null || drawn.isBlank() || wanted.isEmpty()) {
            return false;
        }
        String text = LocalConcepts.normal(drawn);
        if (text.endsWith("\u2026") || text.endsWith("...")) {
            String begun = text.replaceAll("(\u2026|\\.\\.\\.)$", "").strip();
            return !begun.isEmpty() && wanted.startsWith(begun);
        }
        return whole ? text.equals(wanted) : text.contains(wanted);
    }

    /**
     * Whether a concept the document names, or the complex concept that names a statement, can be
     * written from here: a block names it, so its identity derives from its name; the knowledge base has none of that identity; the document is read as it
     * stands now, not as of a past time; and a plugin provides the way a concept is written.
     */
    boolean canCreateNamed(dev.ikm.komet.layout.body.KlNamedConcept concept) {
        return shown != null && shownAsOf == Long.MAX_VALUE && concept.kind() != dev.ikm.komet.layout.body.KlNamedConcept.Kind.CANDIDATE
                && namedReading.blockName(concept).isPresent()
                && !SemanticVersions.exists(concept.publicId(), view()) && DocumentConceptWriter.provided().isPresent();
    }

    /**
     * Writes a concept the document's blocks name into the knowledge base, uncommitted, in the module the
     * document is written in, else the edit's own: where a block writes the concepts it names. For a
     * statement it writes the complex concept its sentence names, where complex concepts are written. The
     * document is then read again, so its chips show the concept as the store now has it.
     *
     * @param concept the concept
     * @return completes with a sentence for the person, or exceptionally with why it was not written
     */
    CompletableFuture<String> createNamed(dev.ikm.komet.layout.body.KlNamedConcept concept) {
        Optional<DocumentConcepts.BlockName> name = namedReading.blockName(concept);
        Optional<DocumentConceptWriter> writer = DocumentConceptWriter.provided();
        if (shown == null || name.isEmpty() || writer.isEmpty() || !canCreateNamed(concept)) {
            return CompletableFuture.failedFuture(new IllegalStateException(writer.isEmpty()
                    ? "No plugin here writes concepts." : "The document does not name this concept by a name of its own."));
        }
        PublicId anchor = shown.anchor();
        long root = shown.root() == null ? 0 : shown.root().nid();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        CompletableFuture<String> written = new CompletableFuture<>();
        CompletableFuture.supplyAsync(() -> {
                    if (concept.kind() == dev.ikm.komet.layout.body.KlNamedConcept.Kind.STATEMENT) {
                        // a statement is named by a complex concept, written where complex concepts are
                        return writer.get().writeComplex(concept.publicId(), name.get().fqn(), name.get().others(), view, edit);
                    }
                    long module = (root == 0 ? java.util.OptionalLong.empty() : StructuredBlocks.moduleOf(root, view))
                            .orElse(edit.getDefaultModuleNid());
                    return writer.get().write(concept.publicId(), name.get().fqn(), name.get().others(), view, edit, module);
                })
                .whenCompleteAsync((sentence, failure) -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        LOG.warn("Creating the concept '{}' the document names failed", name.get().fqn(), cause);
                        written.completeExceptionally(cause);
                        return;
                    }
                    LOG.info("Created the concept '{}' the document names: {}", name.get().fqn(), sentence);
                    if (shown != null && PublicId.equals(shown.anchor(), anchor)) {
                        open(anchor, sentence, null);                  // the chips are drawn again from what the store now has
                    }
                    written.complete(sentence);
                }, Platform::runLater);
        return written;
    }

    /** @return whether the Page layout stands its sheets two to a row: chosen, in a document that fills a journal */
    private boolean twoPages() {
        return bodyMode && across.getValue() == PagesAcross.TWO;
    }

    /** Go to page…: asks for a page number and scrolls the Page layout to it. */
    private void goToPage() {
        if (views.getValue() != DocumentSurfaceView.View.PAGE_LAYOUT) {
            views.select(DocumentSurfaceView.View.PAGE_LAYOUT);
        }
        if (pageStack == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        Folios folios = folios();
        int pages = pageStack.pageCount();
        TextInputDialog dialog = new TextInputDialog(folios.counted(pageStack.currentPageProperty().get()));
        dialog.setTitle("Go to page");
        dialog.setHeaderText(DocumentFooter.pageRange(folios, pages));
        dialog.setContentText("Page:");
        dialog.initOwner(window());
        dialog.showAndWait().ifPresent(text -> goToFolio(text));
    }

    /**
     * Scrolls the Page layout to the page that prints a number, public for automation; must be
     * called on the JavaFX application thread. An arabic number names a page of the body, and a
     * roman numeral a page of the front matter, so a reader sent to page 12 by the table of
     * contents arrives at the page that prints 12.
     *
     * @param folio the page number as the page prints it, such as {@code 12} or {@code iii}
     * @return whether the pages have such a page
     */
    public boolean goToFolio(String folio) {
        if (pageStack == null) {
            return false;
        }
        java.util.OptionalInt page = folios().pageOf(folio, pageStack.pageCount());
        if (page.isEmpty()) {
            statusLine.setText("Not a page of this document: " + (folio == null ? "" : folio.strip()));
            return false;
        }
        pageStack.scrollToPage(page.getAsInt());
        return true;
    }

    /**
     * Scrolls the Page layout to a page by its place among all the pages, public for automation;
     * must be called on the JavaFX application thread. {@link #goToFolio} goes to the page that
     * prints a number.
     *
     * @param page the 1-based page, counted from the first sheet
     */
    public void goToPage(int page) {
        if (pageStack != null) {
            pageStack.scrollToPage(page - 1);
        }
    }

    private String runningHead() {
        return shown != null && !shown.attributes().isEmpty() && !shown.attributes().getFirst().isBlank() ? shown.attributes().getFirst()
                : documents.getValue() == null ? "" : documents.getValue();
    }

    @Override
    public void viewRequested(DocumentSurfaceView.View view) {
        views.select(view);
    }

    @Override
    public void revealPage(int page, double y) {
        if (pageStack != null) {
            pageStack.scrollTo(page, y, 40);
        }
    }

    /** @return the page stack, when the Page layout is shown */
    public Optional<PageStackView> pageStack() {
        return Optional.ofNullable(pageStack);
    }

    /** @return the 1-based page under the eye in the Page layout, 0 when it is not shown */
    public int currentPage() {
        return pageStack == null ? 0 : pageStack.currentPageProperty().get() + 1;
    }

    /** @return the Page layout's page count, 0 when it is not shown */
    public int pageCount() {
        return pageStack == null ? 0 : pageStack.pageCount();
    }

    /**
     * The number a page of the Page layout prints, public for automation.
     *
     * @param page the 1-based page, counted from the first sheet
     * @return the folio, such as {@code iii} or {@code 12}; empty for a title page, which prints none, and when the Page layout is not shown
     */
    public String folioOf(int page) {
        return pageStack == null || page < 1 || page > pageStack.pageCount() ? "" : folios().label(page - 1);
    }

    /** @return whether the Page layout shows Typst's lines (the second pass has settled) */
    public boolean pagesSettled() {
        return pageStack != null && typstLayout != null;
    }

    /**
     * Measures the two passes against each other and against Typst's unlabelled output for the
     * shown document: the greedy JavaFX estimate against Typst's lines (page counts, breaks,
     * lines that agree), whether the word labels moved any block, and the oracle's latency.
     * Must be called on the JavaFX application thread once the pages have settled; public for
     * UI automation.
     *
     * @return the report text, or the reason it could not be made
     */
    public String measurePageFidelity() {
        Optional<DocumentModel> model = model();
        if (model.isEmpty()) {
            return "No document is shown.";
        }
        if (pageStack == null || greedyLayout == null) {
            return "Show the Page layout view first.";
        }
        if (typstLayout == null) {
            return "The pages have not settled on Typst's layout yet.";
        }
        PrintSettings settings = documentArea.settings().get();
        try {
            Path folder = oracleFolder != null ? oracleFolder : Files.createTempDirectory("stamped-document-fidelity-");
            PageFidelity.Report report = PageFidelity.compare(greedyLayout, typstLayout, pageUnits);
            // the model as the pages measured it: its lists' entries print the pages the passes settled on, which the printed
            // document reads from Typst's page counter, so the two sources lay out alike
            String perturbation = PageFidelity.perturbation(pageModel != null ? pageModel : model.get(), settings, folder);
            String text = "document: " + documents.getValue() + "\nsettings: " + settings + "\nfolder: " + folder + "\n"
                    + "typst oracle: " + typstLayout.millis() + " ms over " + pagePasses + " pass(es); greedy pass: " + greedyLayout.millis() + " ms\n"
                    + report.text() + perturbation + surface.lineCheck() + "\n";
            Files.writeString(folder.resolve("fidelity-report.txt"), text, java.nio.charset.StandardCharsets.UTF_8);
            return text;
        } catch (IOException e) {
            return "The measurement could not be made: " + e.getMessage();
        }
    }

    /** What the surface's paged preview paginates: the stored blocks as the Reading view draws them, with running head and folios. */
    private PrintSource printSource() {
        return model().map(PrintBlocks::source).orElse(PrintSource.EMPTY);
    }

    /**
     * Promotes the document area to its paged preview — what the area's expand affordance does —
     * so UI automation can reach the pages without the pointer. Must be called on the JavaFX
     * application thread.
     */
    public void showPages() {
        if (documentArea != null) {
            documentArea.expand();
        }
    }

    /** Print to PDF from the menu: asks where the PDF goes, then prints and opens it there. */
    private void chooseAndPrint() {
        if (model().isEmpty()) {
            statusLine.setText("Choose a document first.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save the document as a PDF");
        chooser.setInitialFileName(TypstPdf.stem(shownPath != null ? shownPath : documents.getValue()) + ".pdf");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        if (lastPdfFolder != null && lastPdfFolder.isDirectory()) {
            chooser.setInitialDirectory(lastPdfFolder);
        }
        File chosen = chooser.showSaveDialog(window());
        if (chosen != null) {
            lastPdfFolder = chosen.getParentFile();
            printToPdf(TypstPdf.withPdfExtension(chosen.toPath()));
        }
    }

    /**
     * Print to PDF: writes the shown document, with its children, as Typst from the store's
     * blocks under the surface's print settings, compiles it with the installed typst, saves the
     * PDF where it was asked to go and opens it in the system's PDF reader. typst's own error goes
     * on the status line. Public so automation can print without the menu's dialog; must be called
     * on the JavaFX application thread.
     *
     * @param target where the PDF goes
     * @return the print once it has run; completes with {@code null} when no document is shown
     */
    public CompletableFuture<TypstPdf.Printed> printToPdf(Path target) {
        Optional<DocumentModel> model = model();
        if (model.isEmpty()) {
            statusLine.setText("Choose a document first.");
            return CompletableFuture.completedFuture(null);
        }
        String name = shownPath != null ? shownPath : documents.getValue();
        PrintSettings settings = documentArea.settings().get();
        statusLine.setText("Writing " + TypstPdf.stem(name) + ".typ and compiling it with typst …");
        return CompletableFuture.supplyAsync(() -> {
            try {
                return TypstPdf.printTo(model.get(), settings, name, target);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((printed, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Print to PDF failed: " + cause.getMessage());
                LOG.warn("Print to PDF failed", cause);
                return;
            }
            if (!printed.ok()) {
                statusLine.setText(printed.report());
                LOG.warn("typst compile failed for {}: {}", printed.source(), printed.result().output());
                return;
            }
            statusLine.setText("Saved " + target);
            openInReader(target);
        }));
    }

    /** Opens a saved PDF in the system's reader, off the JavaFX thread; the PDF stays saved if it cannot. */
    private void openInReader(Path pdf) {
        CompletableFuture.runAsync(() -> {
            try {
                java.awt.Desktop.getDesktop().open(pdf.toFile());
            } catch (IOException | RuntimeException e) {
                LOG.warn("Could not open {}", pdf, e);
                Platform.runLater(() -> statusLine.setText("Saved " + pdf + ". It could not be opened: " + e.getMessage()));
            }
        });
    }

    // ── opening a file ────────────────────────────────────────────────────────

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open an AsciiDoc file");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("AsciiDoc", "*.adoc", "*.asciidoc"));
        if (repoRoot != null && Files.isDirectory(repoRoot)) {
            chooser.setInitialDirectory(repoRoot.toFile());
        }
        File chosen = chooser.showOpenDialog(window());
        if (chosen != null) {
            open(chosen.toPath());
        }
    }

    /**
     * Opens an AsciiDoc file: resolves its repository, materializes the commits the store lacks
     * (of every file it includes too, with progress, Pause, Resume and Stop on the card), remembers
     * the working tree and shows the store's document. A document is stored from its history, so
     * a file with no commit is first offered one: a location for a repository when it is in
     * none, a first commit when it is in one uncommitted. Public so the assistant's tools and UI
     * automation can open a file without the chooser; must be called on the JavaFX application
     * thread.
     *
     * @param file the file to open
     */
    public void open(Path file) {
        Optional<Path> root = GitRepo.findRoot(file);
        if (root.isEmpty()) {
            openVersion(file);
            return;
        }
        Path relative = root.get().relativize(file.toAbsolutePath().normalize());
        try {
            if (!GitOperations.committed(root.get(), relative)) {
                offerFirstCommit(root.get(), relative);
                return;
            }
        } catch (IOException e) {
            statusLine.setText("git could not be run: " + e.getMessage());
            notArrived(statusLine.getText());
            return;
        }
        int includes = includeCount(root.get(), relative);
        if (includes < 0) {
            notArrived(statusLine.getText());
            return;
        }
        repoRoot = root.get();
        DocumentNarratives.workingTreeOpened(repoRoot);
        preferences().put(PREF_WORKING_TREE, repoRoot.toString());
        syncPreferences();
        repositoryPanel.refresh();
        materialize(repoRoot, relative, includes > 0);
    }

    /**
     * How many include directives a committed file holds, so a file that includes others is
     * materialized with them.
     *
     * @return the count, or {@code -1} after saying on the status line why HEAD could not be read
     */
    private int includeCount(Path root, Path relative) {
        try (GitRepo repo = GitRepo.open(root)) {
            return GitDocumentMaterializer.includeCount(repo.headLines(relative));
        } catch (IOException | RuntimeException e) {
            statusLine.setText("Cannot read " + relative + " at HEAD: " + e.getMessage());
            return -1;
        }
    }

    /**
     * Opens a file in a folder without git as one version (IKE-Network/ike-issues#1313; the second
     * question before step 2 of {@code design-2026-11-22-knowledge-shared-local}, settled by KEC on
     * 2026-11-22): every line has one STAMP, the time the file was last changed and the person Komet
     * opens as. History, narration and Commit need git, so the card offers Save, and More, Start Git
     * History makes the folder a repository.
     */
    private void openVersion(Path file) {
        Path folder = file.toAbsolutePath().normalize().getParent();
        Path relative = Path.of(String.valueOf(file.getFileName()));
        repoRoot = folder;
        preferences().put(PREF_WORKING_TREE, folder.toString());
        syncPreferences();
        repositoryPanel.refresh();
        statusLine.setText("Reading " + relative + " …");
        dev.ikm.tinkar.terms.ConceptFacade author = dev.ikm.tinkar.terms.EntityProxy.Concept.make(editCoordinate().getAuthorNidForChanges());
        CompletableFuture.supplyAsync(() -> {
            try {
                GitDocumentMaterializer.Result result = VertexMaterializer.materializeVersion(folder, relative, author);
                if (DocumentEditor.pending(result.anchor()).isEmpty()) {
                    DocumentFiles.remember(result.anchor(), folder, relative.toString(), Files.readAllLines(file));
                }
                return new Materialized(result.name(), result.anchor(), "Read " + relative + " from a folder without git, as one version"
                        + (result.commits() == 0 ? "" : ": " + result.lines() + " line(s)")
                        + ". History and Commit need git; More › Start Git History makes the folder a repository.", "");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).whenComplete((materialized, failure) -> Platform.runLater(() -> showMaterialized(relative, materialized, failure)));
    }

    /**
     * Makes the shown document's folder a git repository, with its file as the first commit, and
     * reads the document in again from git, under the same identity (IKE-Network/ike-issues#1313).
     * Offered for a document read from a folder without git; refused while an edit is pending, which
     * Save or Discard settles first.
     */
    private void startGitHistory() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        if (!VertexMaterializer.textRevision(shown.commit())) {
            statusLine.setText("The document is already read from git.");
            return;
        }
        if (DocumentEditor.pending(anchor).isPresent()) {
            statusLine.setText("Save or discard the edit first: the first commit records the file as it is.");
            return;
        }
        Optional<Path> folder = DocumentFiles.rootOf(anchor);
        Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
        if (folder.isEmpty() || path.isEmpty()) {
            statusLine.setText("Komet cannot tell where the document's file is.");
            return;
        }
        Path file = folder.get().resolve(path.get());
        statusLine.setText("Making " + folder.get() + " a repository …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> {
            DocumentRepository.Placed placed = DocumentRepository.place(file, folder.get());
            if (placed.ok()) {
                DocumentScopes.dropForRebuild(anchor);               // its lines are named from git from now on
            }
            return placed;
        })).whenComplete((placed, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Could not start git history: " + cause.getMessage());
                return;
            }
            if (!placed.ok()) {
                statusLine.setText(placed.report().replace('\n', ' '));
                return;
            }
            repositoryReport = placed.report();
            open(placed.file());
        }));
    }

    /** Asks where a file in no repository should live, with its own folder offered, and places it there. */
    private void offerRepository(Path file) {
        Path source = file.toAbsolutePath().normalize();
        FolderPanel.show(window(), "Choose a Repository",
                        source.getFileName() + " is in no git repository, and a document is stored from its git history. Choose a folder for it.",
                        DocumentLibrary.root(), panelPlaces(source.getParent()), location -> DocumentRepository.placing(source, location))
                .ifPresent(location -> openInRepository(source, location));
    }

    /** The folder panel's side list, with a folder that matters to this choice among them. */
    private static List<FolderPanel.Place> panelPlaces(Path known) {
        return FolderPanel.places(Path.of(System.getProperty("user.home")), DocumentLibrary.root(), known, Path.of("/Volumes"));
    }

    /**
     * Places a file in a repository at a location and opens it there, making the repository when
     * the location has none; public so UI automation can do it without the dialog.
     *
     * @param file     the file
     * @param location the folder for it
     */
    public void openInRepository(Path file, Path location) {
        statusLine.setText("Giving " + file.getFileName() + " a repository …");
        openPlaced(String.valueOf(file.getFileName()), location, "", () -> DocumentRepository.place(file, location));
    }

    /** Places a file off the FX thread and opens it there, with what to do next after the report. */
    private void openPlaced(String name, Path location, String next, IoCall<DocumentRepository.Placed> placing) {
        CompletableFuture.supplyAsync(() -> uncheck(placing)).whenComplete((placed, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Could not give " + name + " a repository: " + cause.getMessage());
                LOG.warn("Placing {} at {} failed", name, location, cause);
                return;
            }
            if (!placed.ok()) {
                if (placed.root() != null) {
                    useWorkingTree(placed.root());                // the repository stands; the panel shows it
                }
                statusLine.setText(placed.report().replace('\n', ' '));
                return;
            }
            repositoryReport = placed.report() + next;
            open(placed.file());
        }));
    }

    /** Asks before giving a file in a repository its first commit, then opens it. */
    private void offerFirstCommit(Path root, Path relative) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("First Commit");
        confirm.getDialogPane().setId("stampedDocumentFirstCommitDialog");
        confirm.setHeaderText(relative + " is not committed in " + root.getFileName() + ".");
        confirm.setContentText("A document is stored from its git history, so it needs a first commit. "
                + "Only this file is committed, locally and unsigned, and nothing is pushed.");
        ButtonType commit = new ButtonType("Commit");
        confirm.getButtonTypes().setAll(commit, ButtonType.CANCEL);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(b -> b == commit).isEmpty()) {
            notArrived(relative + " has no commit, and none was made.");
            return;
        }
        String path = relative.toString().replace('\\', '/');
        statusLine.setText("git commit " + path + " …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> DocumentCommit.first(root, path, "Add " + relative.getFileName() + "\n")))
                .whenComplete((committed, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("git commit could not run: " + cause.getMessage());
                        notArrived(statusLine.getText());
                        return;
                    }
                    if (!committed.ok()) {
                        statusLine.setText("Not committed: " + committed.output().replace('\n', ' '));
                        notArrived(statusLine.getText());
                        return;
                    }
                    repositoryReport = "First commit " + committed.sha().substring(0, 7) + ", nothing pushed.";
                    open(root.resolve(relative));
                }));
    }

    /**
     * Materializes the shown document's file and every file it includes, or asks for a file when
     * no working tree holds it.
     */
    /**
     * Reads into the knowledge base what the repository has that the card has not read: when the
     * shown document's working tree stands at a commit other than the one the card last read it
     * at, the file and every file it includes are materialized, as More, Materialize does. A
     * commit made outside Komet, or on another machine and pulled, is then in the document the
     * next time it is opened, with no one having to ask. The commit is remembered by the card, so
     * a document whose repository has not moved is not read from git again, and a commit the
     * knowledge base already holds for the document, as one made from this card, is not read at all.
     */
    private void followHead(GitOperations.RepositoryState state) {
        if (shown == null || repoRoot == null || state == null || state.headSha().isBlank() || shownAsOf != Long.MAX_VALUE
                || materializing.running() || !java.util.Objects.equals(state.root(), repoRoot)) {
            return;
        }
        Optional<Path> file = currentFile();
        if (file.isEmpty() || !Files.isRegularFile(repoRoot.resolve(file.get()))) {
            return;
        }
        UUID document = shown.anchor().asUuidArray()[0];
        String key = PREF_READ_AT + document;
        if (sameCommit(state.headSha(), preferences().get(key, ""))) {
            return;
        }
        rememberRead(shown.anchor(), state.headSha());                 // before the reading, which shows the document again
        syncPreferences();
        if (stored(state.headSha())) {
            return;                                                    // the knowledge base has that commit: one this card made, or one read before
        }
        LOG.info("The repository of {} stands at {}, which this card has not read: materializing it", file.get(), state.headSha());
        materializeFile(repoRoot, file.get());
    }

    /**
     * Remembers the commit this card read a document into the knowledge base at, so the card that has
     * just read a file does not read it again because its repository's last commit is one the file is
     * not in (IKE-Network/ike-issues#1456). Nothing is remembered for a reading that names no commit,
     * as one of a folder without git.
     */
    private void rememberRead(PublicId anchor, String head) {
        if (head == null || head.isBlank()) {
            return;
        }
        preferences().put(PREF_READ_AT + anchor.asUuidArray()[0], head);
    }

    /**
     * Whether two commit ids name one commit: git writes a commit's id whole or shortened, and the
     * repository's state gives HEAD shortened where a materialization gives it whole.
     */
    static boolean sameCommit(String one, String other) {
        return one != null && other != null && !one.isBlank() && !other.isBlank()
                && (one.startsWith(other) || other.startsWith(one));
    }

    /**
     * Whether the knowledge base has what a commit did to the document: the git source names a commit that
     * changed a file, and a commit that only annotated, or retracted, is the one an annotation came from.
     */
    private boolean stored(String shortSha) {
        return summaries.shaByStamp().values().stream().anyMatch(sha -> sha.startsWith(shortSha))
                || members.values().stream().anyMatch(member -> member.document().lines().stream()
                        .flatMap(line -> line.annotations().stream())
                        .flatMap(annotation -> Stream.concat(member.summaries().annotationCommits(annotation).stream(),
                                member.summaries().retractionCommits(annotation).stream()))
                        .anyMatch(sha -> sha.startsWith(shortSha)));
    }

    private void materialize() {
        Optional<Path> file = currentFile();
        if (file.isEmpty() || !Files.isRegularFile(repoRoot.resolve(file.get()))) {
            statusLine.setText("No working tree holds the shown document's file; Open file… names one.");
            chooseFile();
            return;
        }
        materializeFile(repoRoot, file.get());
    }

    /** Materializes a file, with every file it includes when it includes any. */
    private void materializeFile(Path root, Path relative) {
        int includes = includeCount(root, relative);
        if (includes >= 0) {
            materialize(root, relative, includes > 0);
        }
    }

    /** What a materialization wrote, for the card to show: the document opened and the report on it. */
    private record Materialized(String name, PublicId anchor, String report, String head) { }

    /** Writes assemblies on a thread of their own, which may wait while a person has paused the run. */
    private static final java.util.concurrent.Executor ASSEMBLY_WRITER =
            task -> Thread.ofPlatform().daemon().name("materialize-assembly").start(task);

    /**
     * Writes the file's history into the store off the FX thread and shows the resulting document.
     * A file that includes others is written with them, each as its own document, while the card's
     * strip shows the progress and offers Pause, Resume and Stop.
     */
    private void materialize(Path root, Path relative, boolean assembly) {
        if (assembly) {
            materializeAssembly(root, relative);
            return;
        }
        statusLine.setText("Materializing " + relative + " into the knowledge base …");
        EditCoordinateRecord edit = editCoordinate();
        CompletableFuture.supplyAsync(() -> {
            try {
                GitDocumentMaterializer.Result result = GitDocumentMaterializer.materialize(root, root.resolve(relative), true);
                DocumentEditor.Settlement settlement = DocumentEditor.settle(result.anchor());
                String saved = WorkingTreeEdit.readFile(result.anchor(), root, relative.toString().replace('\\', '/'), edit).report(relative.toString());
                return new Materialized(result.name(), result.anchor(), "Materialized '" + result.name() + "': " + result.commits() + " commit(s) written, " + result.lines()
                        + " line(s), " + result.blocks() + " block version(s), " + result.references() + " reference(s), "
                        + result.annotations() + " annotation(s)."
                        + (result.note().isEmpty() ? "" : " " + result.note())
                        + (settlement.settled() || settlement.rebased() ? " Edit in Komet: " + describe(settlement) : "")
                        + (saved.isEmpty() ? "" : " " + saved)
                        + VertexMaterializer.fallbackNote(), result.headSha());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).whenComplete((materialized, failure) -> Platform.runLater(() -> showMaterialized(relative, materialized, failure)));
    }

    /**
     * Writes a file and every file it includes, in include order, under a run the card's strip
     * shows and a person can pause, resume or stop. A stopped run keeps what it wrote and opens
     * the file's document, whose include lines stand in for the files it did not reach.
     */
    private void materializeAssembly(Path root, Path relative) {
        if (materializing.running()) {
            statusLine.setText("Files are already being materialized on this card. Stop that run first, or wait for it to end.");
            return;
        }
        statusLine.setText("Materializing " + relative + " and the files it includes …");
        AssemblyRun run = materializing.start(root, relative);
        EditCoordinateRecord edit = editCoordinate();
        record Written(GitDocumentMaterializer.AssemblyResult result, Materialized materialized) { }
        CompletableFuture.supplyAsync(() -> {
            try {
                GitDocumentMaterializer.AssemblyResult result = GitDocumentMaterializer.materializeAssembly(root, root.resolve(relative), run);
                if (result.documents().isEmpty()) {
                    return new Written(result, null);
                }
                int settled = 0;
                List<String> saved = new ArrayList<>();
                for (GitDocumentMaterializer.Result document : result.documents()) {
                    DocumentEditor.Settlement settlement = DocumentEditor.settle(document.anchor());
                    if (settlement.settled() || settlement.rebased()) {
                        settled++;
                    }
                    // A member saved and not committed is read as it is, where its working tree is this one.
                    Optional<String> path = GitDocumentMaterializer.recordedPath(document.anchor());
                    if (path.isPresent() && PublicId.equals(GitDocumentMaterializer.documentAnchor(root, path.get()), document.anchor())) {
                        String said = WorkingTreeEdit.readFile(document.anchor(), root, path.get(), edit).report(path.get());
                        if (!said.isEmpty()) {
                            saved.add(said);
                        }
                    }
                }
                StringBuilder report = new StringBuilder();
                if (result.stopped()) {
                    report.append("Stopped after ").append(result.documents().size()).append(" of ")
                            .append(result.documents().size() + result.notWritten().size()).append(" files. ")
                            .append(result.notWritten().size()).append(" file(s) are not materialized. ");
                }
                report.append("Materialized assembly '").append(result.assembly().name()).append("': ").append(result.summary()).append('.');
                if (settled > 0) {
                    report.append(" Edits pending in Komet were settled in ").append(settled).append(" document(s).");
                }
                for (String said : saved) {
                    report.append(' ').append(said);
                }
                for (GitDocumentMaterializer.Unresolved u : result.unresolved()) {
                    report.append("\nNot resolved: ").append(u);
                }
                report.append(VertexMaterializer.fallbackNote());
                return new Written(result, new Materialized(result.assembly().name(), result.assembly().anchor(), report.toString(),
                        result.stopped() ? "" : result.assembly().headSha()));   // a stopped run has not read every file
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, ASSEMBLY_WRITER).whenComplete((written, failure) -> Platform.runLater(() -> {
            materializing.finished(written == null ? null : written.result(), failure);
            if (failure == null && written.materialized() == null) {
                statusLine.setText("Stopped before any file was materialized.");
                notArrived(statusLine.getText());
                return;
            }
            showMaterialized(relative, written == null ? null : written.materialized(), failure);
        }));
    }

    /** Shows what a materialization wrote, or why it failed. Called on the JavaFX application thread. */
    private void showMaterialized(Path relative, Materialized materialized, Throwable failure) {
        if (failure != null) {
            Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
            statusLine.setText("Materialization failed: " + cause.getMessage());
            LOG.warn("Materializing {} failed", relative, cause);
            notArrived(statusLine.getText());
            return;
        }
        preferences().put(PREF_DOCUMENT, materialized.name());
        preferences().put(PREF_FILE, relative.toString().replace('\\', '/'));
        // the file was read from git at this commit just now: the card does not read it a second time once it is shown
        rememberRead(materialized.anchor(), materialized.head());
        syncPreferences();
        String report = (repositoryReport == null ? "" : repositoryReport + " ") + materialized.report();
        repositoryReport = null;
        CompletableFuture.supplyAsync(StampedDocumentCard::chooserDocuments).whenComplete((found, listFailure) -> Platform.runLater(() -> {
            if (listFailure != null) {
                statusLine.setText(report);
                return;
            }
            anchors = new LinkedHashMap<>(found);
            // Two repositories can hold a document of one name (a clone beside its origin): the
            // one just materialized is the one this name opens from now on.
            anchors.put(materialized.name(), materialized.anchor());
            documents.getItems().setAll(anchors.keySet());
            if (materialized.name().equals(documents.getValue())) {
                open(materialized.anchor(), report, null);
            } else {
                reportAfterOpen = report;
                documents.setValue(materialized.name());         // the chooser's listener opens it with the report
            }
        }));
    }

    /**
     * The run of the last materialization of a file with includes, for automation and tests: its
     * state, and Pause, Resume and Stop as the strip's buttons work them.
     *
     * @return the run, or empty before the card has materialized an assembly
     */
    public Optional<AssemblyRun> materializationRun() {
        return Optional.ofNullable(materializing.run());
    }

    /** @return whether the card is materializing a file and its includes now, for automation and tests */
    public boolean materializing() {
        return materializing.running();
    }

    /** @return the progress strip's text as Markdown, for automation and tests */
    public String materializationReport() {
        return materializing.markdown();
    }

    // ── documents saved in a file: rebuilt from git (IKE-Network/ike-issues#1313) ─────

    /**
     * Drops the shown document from the knowledge base and materializes its file again. Only an
     * document saved in a file is rebuilt: the repository contains its lines, their authors and the
     * annotations signed into commits, so nothing is lost; an edit pending in Komet refuses it.
     */
    private void rebuildFromGit() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        Optional<Path> file = currentFile();
        if (file.isEmpty() || !Files.isRegularFile(repoRoot.resolve(file.get()))) {
            statusLine.setText("No working tree holds the shown document's file; Open file… names one.");
            return;
        }
        PublicId anchor = shown.anchor();
        Path root = repoRoot;
        Path relative = file.get();
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Rebuild from Git");
        confirm.setHeaderText("Rebuild " + relative + " from git?");
        confirm.setContentText("The document is dropped from the knowledge base and its file's history materialized again. "
                + "Git contains everything the document has: its lines, who wrote them, and the annotations signed into commits.");
        ButtonType rebuild = new ButtonType("Rebuild");
        confirm.getButtonTypes().setAll(rebuild, ButtonType.CANCEL);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(b -> b == rebuild).isEmpty()) {
            return;
        }
        statusLine.setText("Dropping " + relative + " from the knowledge base …");
        CompletableFuture.supplyAsync(() -> DocumentScopes.dropForRebuild(anchor)).whenComplete((dropped, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Not rebuilt: " + cause.getMessage());
                return;
            }
            materialize(root, relative, false);
        }));
    }

    /** The menu's sharing gestures, each shown when the document is one it is for. */
    private final Map<DocumentSharing.Gesture, MenuItem> sharingItems = new java.util.EnumMap<>(DocumentSharing.Gesture.class);

    /** The More menu's items that act on a document's file, hidden for a document saved only in this knowledge base. */
    private final List<MenuItem> fileItems = new ArrayList<>();

    /** The commands that other plugins add to the More menu, each with its item. */
    private final Map<DocumentCommand, MenuItem> commandItems = new LinkedHashMap<>();

    /** Where a command of another plugin runs on this card: on the document shown, and what it makes is shown here. */
    private DocumentCommand.Context commandContext() {
        return new DocumentCommand.Context() {
            @Override
            public javafx.scene.Node node() {
                return fxObject();
            }

            @Override
            public Window window() {
                return StampedDocumentCard.this.window();
            }

            @Override
            public dev.ikm.tinkar.coordinate.edit.EditCoordinate edit() {
                return editCoordinate();
            }

            @Override
            public Optional<DocumentCommand.Shown> shown() {
                return shown == null ? Optional.empty() : Optional.of(new DocumentCommand.Shown(shown.anchor(),
                        shown.lines().stream().map(StoredLine::text).toList(), DocumentEditor.pending(shown.anchor()).isPresent()));
            }

            @Override
            public Optional<network.ike.komet.document.guide.GuideSources> assembled() {
                return shown == null || assembly == null ? Optional.empty() : Optional.of(guideSources());
            }

            @Override
            public void status(String sentence) {
                statusLine.setText(sentence);
            }

            @Override
            public void made(PublicId anchor, String title, String sentence) {
                DocumentNavigatorTray.keptChanged(fxObject(), anchor);
                views.select(DocumentSurfaceView.View.READING);
                open(anchor, sentence, null);
                listShown(anchor);
            }
        };
    }

    /**
     * The shown document and the documents it includes, each once and whole, as a command that writes
     * the document in another form reads them: the lines, where each include leads, and the figures of
     * each block the Page layout draws.
     */
    private network.ike.komet.document.guide.GuideSources guideSources() {
        List<network.ike.komet.document.guide.GuideSources.Member> files = new ArrayList<>();
        Map<String, List<network.ike.komet.document.guide.GuideSources.Drawn>> drawn = new HashMap<>();
        Map<String, StoredDocument> documents = new LinkedHashMap<>();
        for (DocumentAssembly.Member member : assembly.members()) {
            // a document shown twice, or shown for its tagged regions, is written once and whole
            documents.putIfAbsent(member.path(), member.document());
        }
        documents.forEach((path, document) -> {
            files.add(new network.ike.komet.document.guide.GuideSources.Member(path, document.lines().stream().map(StoredLine::text).toList()));
            Map<Long, Integer> numbers = new HashMap<>();
            for (int i = 0; i < document.lines().size(); i++) {
                numbers.put(document.lines().get(i).nid(), i + 1);
            }
            List<network.ike.komet.document.guide.GuideSources.Drawn> blocks = new ArrayList<>();
            for (StoredBlock block : document.blocks().values()) {
                boolean image = block.kind() == Block.Kind.IMAGE;
                Optional<StructuredBlockKind> kind = image ? Optional.empty() : StructuredBlocks.kindOf(block);
                if (!image && kind.isEmpty() && block.kind() != Block.Kind.DIAGRAM) {
                    continue;
                }
                List<Integer> lines = StructuredBlocks.lines(document, block).stream().map(line -> numbers.get(line.nid())).filter(java.util.Objects::nonNull).toList();
                if (lines.isEmpty()) {
                    continue;
                }
                // the number the reader has seen on the block, which the guide writes too
                String label = surface.captions().of(block.nid()).filter(Captions.Caption::labeled).map(Captions.Caption::label).orElse("");
                List<network.ike.komet.document.DecisionFigure> figures = kind.isPresent() ? surface.figuresAlone(document, block) : List.of();
                List<network.ike.komet.document.DecisionFigure> printed = image ? surface.printFigures(document, block) : List.of();
                Path picture = printed.isEmpty() ? null
                        : surface.printing().picture(printed.getFirst()).map(network.ike.komet.document.print.DocumentModel.Picture::file).orElse(null);
                if (!image && figures.isEmpty() && label.isEmpty()) {
                    // a block shown as its text, with no number: the guide writes it as any other text
                    continue;
                }
                blocks.add(new network.ike.komet.document.guide.GuideSources.Drawn(java.util.Collections.min(lines), java.util.Collections.max(lines),
                        image ? network.ike.komet.document.guide.GuideExport.PICTURE : kind.map(StructuredBlockKind::name).orElse("diagram"), label, figures, picture));
            }
            drawn.put(path, blocks);
        });
        List<network.ike.komet.document.guide.GuideSources.Include> includes = new ArrayList<>();
        for (DocumentAssembly.Include include : assembly.includes()) {
            List<StoredLine> lines = include.in().document().lines();
            int at = 0;
            for (int i = 0; i < lines.size() && at == 0; i++) {
                at = lines.get(i).nid() == include.line().nid() ? i + 1 : 0;
            }
            includes.add(new network.ike.komet.document.guide.GuideSources.Include(include.in().path(), at, include.target(),
                    include.child() == null ? null : include.child().path()));
        }
        // the knowledge base under the card's view, for the concepts the document names
        return new network.ike.komet.document.guide.GuideSources(files, includes, path -> drawn.getOrDefault(path, List.of()),
                network.ike.komet.document.guide.GuideConcepts.of(view()));
    }

    /**
     * Runs a command that another plugin provides, with the answer to what it would ask: what
     * choosing it in a menu does after its dialog or file chooser, on this card. A command of the
     * Documents tray runs here too, and shows what it makes on this card. For a script that drives
     * Komet. Call on the JavaFX thread.
     *
     * @param id     the id of the command's menu item
     * @param answer what the command would ask for; a file or a folder is given by its full path
     * @return whether a plugin provides a command of that id
     */
    public boolean runCommand(String id, String answer) {
        Optional<DocumentCommand> command = DocumentCommand.provided(id);
        command.ifPresent(found -> found.run(commandContext(), answer));
        return command.isPresent();
    }

    /** Copy into This Knowledge Base, offered for a document that is not kept only here. */
    private final MenuItem copyItem = item("Copy into This Knowledge Base", "stampedDocumentCopyIntoKnowledgeBase",
            "Copy this document into the knowledge base as a document of its own, saved only there, with each line's author and date."
                    + " The file stays as it is", this::copyIntoKnowledgeBase);

    /** Move to Trash, offered for a document saved only in this knowledge base, where Delete Document… is for a shared one. */
    private final MenuItem trashItem = item(DocumentSharing.MOVE_TO_TRASH, "stampedDocumentMoveToTrash", DocumentSharing.MOVE_TO_TRASH_TIP,
            this::moveToTrash);

    /** Export… of a document saved only in this knowledge base: to a file another knowledge base imports. */
    private final MenuItem keptExportItem = item("Export\u2026", "stampedDocumentExportKeptHere",
            "Write this document to a file that another knowledge base can import, with File \u203a Import Dataset\u2026", this::exportKeptHere);

    /** Move to File…, offered for a document saved only in this knowledge base. */
    private final MenuItem moveItem = item("Move to File\u2026", "stampedDocumentMoveToFile",
            "Write this document into a file in a folder you choose, with a commit for each version at its time and by its author."
                    + " From then on it is a document saved in that file", this::moveToFile);

    /** Add Document ID, offered for a document saved in a file whose header names no document ID. */
    private final MenuItem addIdItem = item("Add Document ID", "stampedDocumentAddDocumentId", DocumentIdentity.ADD_HELP, this::addDocumentId);

    /**
     * Writes {@code :document-id:} with a new identity at the end of the shown document's header, as
     * a pending edit of the header, so Commit or Save records it as it does any edit; the document is
     * then read again under the identity (decision 5 of {@code plan-2026-11-28-documents-kept-only-here},
     * with KEC's rulings of 2026-11-29).
     */
    private void addDocumentId() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        DocumentIdentity.Heading heading;
        try {
            heading = DocumentIdentity.withNewIdentity(shown.anchor());
        } catch (SharedDocuments.Refused refused) {
            statusLine.setText(refused.getMessage());
            return;
        }
        saveEdit(heading.block(), heading.text(), "Added :" + DocumentIdentity.ATTRIBUTE + ": " + heading.identity()
                + " to the header. " + (textRevision() ? "Save" : "Commit") + " records it, and from then on the document keeps its"
                + " comments when its file is renamed or moved.");
    }

    /**
     * Move to File…: asks where the document saved only in this knowledge base should go, and whether
     * to make a folder without git a repository, then moves it there (decision 6 of
     * {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28).
     */
    private void moveToFile() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        if (DocumentEditor.pending(anchor).isPresent()) {
            statusLine.setText("Save or discard the edit first: the file holds the document as saved.");
            return;
        }
        String title = DocumentScopes.name(anchor);
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Move " + title + " to a file");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("AsciiDoc", "*.adoc"));
        Path library = DocumentLibrary.root();
        chooser.setInitialDirectory((library != null && Files.isDirectory(library) ? library : Path.of(System.getProperty("user.home"))).toFile());
        chooser.setInitialFileName(GitDocumentMaterializer.recordedPath(anchor).orElse(KeptHereDocuments.fileName(title)));
        File chosen = chooser.showSaveDialog(window());
        if (chosen == null) {
            return;
        }
        Path file = chosen.toPath();
        if (!file.getFileName().toString().contains(".")) {
            file = file.resolveSibling(file.getFileName() + ".adoc");
        }
        boolean makeRepository = false;
        if (!ConversationFile.inRepository(file)) {
            ButtonType make = new ButtonType("Make Repository", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
            ButtonType without = new ButtonType("Save Without History", javafx.scene.control.ButtonBar.ButtonData.OTHER);
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "", make, without, ButtonType.CANCEL);
            ask.initOwner(window());
            ask.setTitle("Move to File");
            ask.setHeaderText(file.getParent() + " is a folder without git.");
            ask.setContentText("Make it a git repository, and each version of " + title + " is a commit at its time, by its author,"
                    + " with its comments. Without git the file is one version, with no history.");
            ask.getDialogPane().setId("stampedDocumentMoveRepositoryDialog");
            DocumentSharing.showWhole(ask);
            Optional<ButtonType> answer = ask.showAndWait();
            if (answer.isEmpty() || answer.get() == ButtonType.CANCEL) {
                return;
            }
            makeRepository = answer.get() == make;
        }
        moveTo(file, makeRepository);
    }

    /**
     * Moves the shown document, saved only in this knowledge base, into a file, as Move to File… does
     * once the person has chosen the file and answered whether to make a repository: for automation
     * and tests, which cannot drive the chooser. Call on the JavaFX thread.
     *
     * @param file           the new file
     * @param makeRepository whether to make a folder without git a repository first
     */
    public void moveTo(Path file, boolean makeRepository) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        long person = editCoordinate().getAuthorNidForChanges();
        statusLine.setText("Moving " + DocumentScopes.name(anchor) + " to " + file.getFileName() + " …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> MoveToFile.move(anchor, file, makeRepository, CommitAuthors.current(), person)))
                .whenComplete((moved, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText(cause.getMessage());
                        LOG.warn("Moving {} to {} failed", anchor.idString(), file, cause);
                        return;
                    }
                    if (!moved.moved()) {
                        statusLine.setText(moved.report());
                        return;
                    }
                    DocumentNavigatorTray.keptChangedEverywhere();
                    repositoryReport = moved.report();
                    open(moved.file());
                }));
    }

    /** Whether the shown document is read from a file in a folder without git, which Save records. */
    private boolean textRevision() {
        return shown != null && VertexMaterializer.textRevision(shown.commit());
    }

    /**
     * Whether the shown document's edit is recorded by a git commit. When it is not, Save alone
     * keeps it, and what the card says of keeping an edit says save (IKE-Network/ike-issues#1502).
     */
    private boolean commits() {
        return shown == null || DocumentEditor.committable(shown);
    }

    /** The card's word for keeping an edit of the shown document, as in "an edit you can commit or discard". */
    private String keepWord() {
        return commits() ? "commit" : "save";
    }

    /** Moves the shown document, saved only in this knowledge base, to the Trash. */
    private void moveToTrash() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        DocumentSharing.moveToTrash(fxObject(), List.of(shown.anchor()), editCoordinate(), done -> { });
    }

    /**
     * Exports the shown document, saved only in this knowledge base, after saying what the file
     * holds and asking about data on real patients (decision 12 of {@code plan-2026-11-28-documents-kept-only-here}).
     */
    private void exportKeptHere() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        if (DocumentEditor.pending(anchor).isPresent()) {
            statusLine.setText("Save or discard the edit first: the file holds the document as last saved.");
            return;
        }
        String title = DocumentScopes.name(anchor);
        if (DocumentSharing.confirmExport(fxObject(), title)) {
            dev.ikm.komet.kview.storage.StorageGestures.export(fxObject(), anchor, title, editCoordinate(), () -> { });
        }
    }

    private MenuItem fileItem(MenuItem item) {
        fileItems.add(item);
        return item;
    }

    /**
     * Asks for a title, then makes a document saved only in this knowledge base and shows it on this
     * card (decision 3 of {@code plan-2026-11-28-documents-kept-only-here}, settled by KEC on 2026-11-28).
     * Refused, with the reason, in a knowledge base kept only in memory.
     */
    private void newDocument() {
        Optional<String> refused = KeptHereDocuments.refusedHere();
        if (refused.isPresent()) {
            statusLine.setText(refused.get());
            return;
        }
        EditCoordinateRecord edit = editCoordinate();
        NewDocumentDialog.ask(window()).ifPresent(title -> make("Writing " + title + " in the knowledge base …",
                () -> KeptHereDocuments.newDocument(title, edit)));
    }

    /**
     * Copies the shown document into the knowledge base as a document of its own, with each line's
     * author and date, and shows the copy on this card; the document and its file stay as they are.
     */
    private void copyIntoKnowledgeBase() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId source = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        make("Copying into the knowledge base …", () -> KeptHereDocuments.copy(source, edit));
    }

    /** Makes a document kept only here off the FX thread, then shows it on this card and in the tray. */
    private void make(String doing, java.util.function.Supplier<KeptHereDocuments.Made> making) {
        statusLine.setText(doing);
        CompletableFuture.supplyAsync(making).whenComplete((made, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText(cause.getMessage());
                return;
            }
            DocumentNavigatorTray.keptChanged(fxObject(), made.anchor());
            views.select(DocumentSurfaceView.View.READING);
            open(made.anchor(), made.report(), null);
            listShown(made.anchor());
        }));
    }

    private MenuItem sharingItem(DocumentSharing.Gesture gesture, String id) {
        MenuItem item = item(gesture.title, id, gesture.tooltip, () -> {
            if (shown == null) {
                statusLine.setText("Choose a document first.");
                return;
            }
            DocumentSharing.perform(fxObject(), gesture, List.of(shown.anchor()), editCoordinate(), done -> { });
        });
        sharingItems.put(gesture, item);
        return item;
    }

    /** Has every open card read its document again, and lose one that is gone, after shared data changed. Call on the JavaFX thread. */
    static void sharedDataChanged() {
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card == null) {
                continue;
            }
            try {
                if (card.shown != null && SharedDocuments.residence(card.shown.anchor()).reach() == dev.ikm.tinkar.entity.boundary.Reach.UBIQUITOUS) {
                    card.forget(java.util.Set.of(card.shown.anchor()));
                } else {
                    card.refresh();
                }
            } catch (RuntimeException e) {
                LOG.error("A card could not read its document again after the shared data changed", e);
            }
        }
    }

    /**
     * Annotates the selected lines of a document whose record is not a file on this computer: the
     * annotation is written in the knowledge base, under the document, and goes where the document goes.
     * A document kept only here takes a comment, an affirmation or a refutation; a shared one whose file
     * is elsewhere, a comment (decision 8 of {@code plan-2026-11-28-documents-kept-only-here}).
     */
    private void annotateWithoutFile(AnnotationKind kind, DocumentAssembly.Located located, String text) {
        DocumentAssembly.Member member = located.member();
        List<Long> lines = new ArrayList<>();
        for (int o = located.local().min(); o <= located.local().max(); o++) {
            lines.add(member.document().lines().get(o).nid());
        }
        PublicId host = shown.anchor();
        PublicId anchor = member.document().anchor();
        EditCoordinateRecord edit = editCoordinate();
        CompletableFuture.supplyAsync(() -> SharedDocuments.annotate(anchor, kind, lines, text, edit))
                .whenComplete((written, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText(displayName(kind) + " not written: " + cause.getMessage());
                        return;
                    }
                    String done = switch (kind) {
                        case AFFIRMATION -> "Affirmed, in the knowledge base.";
                        case REFUTATION -> "Refutation written, in the knowledge base.";
                        default -> "Comment written.";
                    };
                    open(host, SharedDocuments.shared(anchor) ? done + " Everyone who syncs this knowledge base gets it at the next sync." : done, null);
                }));
    }

    /**
     * Withdraws an annotation written in the knowledge base on a document kept only here: chosen when
     * the selected lines have several, confirmed, then given an inactive version under the person, so it
     * stays in the document's history as withdrawn. Annotations that came with the document's commits have
     * no repository here to record a retraction in.
     */
    private void retractHere(PublicId anchor, List<GitDocumentMaterializer.StoredAnnotation> inForce) {
        List<GitDocumentMaterializer.StoredAnnotation> here = inForce.stream().distinct()
                .filter(annotation -> SharedDocuments.inNoFile(anchor, annotation)).toList();
        if (here.isEmpty()) {
            statusLine.setText("The annotations on these lines came with the document's commits, and with no repository here a retraction of them"
                    + " has nowhere to go.");
            return;
        }
        Map<String, GitDocumentMaterializer.StoredAnnotation> choices = new LinkedHashMap<>();
        for (GitDocumentMaterializer.StoredAnnotation annotation : here) {
            choices.putIfAbsent(ProvenancePopover.annotationText(annotation, view()), annotation);
        }
        String chosen = choices.keySet().iterator().next();
        if (choices.size() > 1) {
            ChoiceDialog<String> choose = new ChoiceDialog<>(chosen, choices.keySet());
            choose.setTitle("Retract Annotation");
            choose.setHeaderText("Which annotation of the selected lines do you withdraw?");
            choose.getDialogPane().setId("stampedDocumentRetractHereChoice");
            DocumentSharing.showWhole(choose);
            choose.initOwner(window());
            Optional<String> picked = choose.showAndWait();
            if (picked.isEmpty()) {
                return;
            }
            chosen = picked.get();
        }
        GitDocumentMaterializer.StoredAnnotation annotation = choices.get(chosen);
        ButtonType withdraw = new ButtonType("Withdraw", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, chosen + "\n\nIt stays in the document's history as withdrawn, by you, now.",
                withdraw, ButtonType.CANCEL);
        confirm.setTitle("Retract Annotation");
        confirm.setHeaderText("Withdraw this " + displayName(annotation.kind()).toLowerCase(java.util.Locale.ROOT) + "?");
        confirm.getDialogPane().setId("stampedDocumentRetractHereDialog");
        DocumentSharing.showWhole(confirm);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(answer -> answer == withdraw).isEmpty()) {
            return;
        }
        PublicId host = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        CompletableFuture.supplyAsync(() -> SharedDocuments.retractHere(anchor, List.of(annotation), edit))
                .whenComplete((withdrawn, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("Not withdrawn: " + cause.getMessage());
                        return;
                    }
                    open(host, "Withdrawn, in the knowledge base.", null);
                }));
    }

    /**
     * Removes the shown document, with its annotations and narrations, from the knowledge base
     * (IKE-Network/ike-issues#1313). It asks nothing and uses no Trash: the file and its commits stay
     * in git, and opening the file reads the document back in.
     */
    private void removeFromKnowledgeBase() {
        if (shown == null || !PrimitiveData.get().hasPublicId(shown.anchor())) {
            statusLine.setText("Choose a document first.");
            return;
        }
        statusLine.setText("Removing " + DocumentScopes.name(shown.anchor()) + " from the knowledge base …");
        DocumentRemoval.perform(fxObject(), List.of(shown.anchor()), view(), editCoordinate(), result -> {
            if (!result.completed()) {
                statusLine.setText("Not removed: " + result.message());
            }
        });
    }

    /**
     * Tells every open card that documents were removed from the knowledge base: each drops them
     * from its chooser, and a card showing one of them says it was removed. Call on the JavaFX thread.
     *
     * @param removed the removed documents' anchors
     */
    static void documentsRemoved(java.util.Set<PublicId> removed) {
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card != null) {
                try {
                    card.forget(removed);
                } catch (RuntimeException e) {
                    LOG.error("A card could not let go of the documents removed from the knowledge base", e);
                }
            }
        }
    }

    static {
        // what the Trash holds changes from any card, the tray, Storage, the assistant's offer or the Trash itself
        DocumentTrash.onChange(() -> Platform.runLater(StampedDocumentCard::trashChanged));
    }

    /**
     * Has every open card let go of the documents now in the Trash, and list again one put back.
     * Call on the JavaFX thread.
     */
    static void trashChanged() {
        java.util.Set<PublicId> trashed = new java.util.HashSet<>();
        DocumentTrash.entries().forEach(entry -> trashed.add(entry.anchor()));
        for (WeakReference<StampedDocumentCard> ref : OPEN) {
            StampedDocumentCard card = ref.get();
            if (card == null) {
                continue;
            }
            try {
                card.forget(trashed, true);
                card.relist();
            } catch (RuntimeException e) {
                LOG.error("A card could not follow the Trash", e);
            }
        }
    }

    /** Lists the documents again in the chooser, keeping the one chosen and opening nothing. */
    private void relist() {
        CompletableFuture.supplyAsync(StampedDocumentCard::chooserDocuments).whenComplete((found, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                LOG.warn("Listing stored documents failed", failure);
                return;
            }
            String chosen = documents.getValue();
            listingShown = true;
            try {
                anchors = found;
                documents.getItems().setAll(found.keySet());
                if (chosen != null && found.containsKey(chosen)) {
                    documents.getSelectionModel().select(chosen);
                }
            } finally {
                listingShown = false;
            }
        }));
    }

    /**
     * The documents the chooser lists: those the store holds, but those in the Trash. Reads the store,
     * so it is called off the FX thread.
     *
     * @return name to anchor
     */
    static Map<String, PublicId> chooserDocuments() {
        Map<String, PublicId> found = GitDocumentMaterializer.storedDocuments();
        found.values().removeIf(DocumentTrash::contains);
        return found;
    }

    /** Drops removed documents from the chooser, and empties the card when it showed one of them. */
    private void forget(java.util.Set<PublicId> removed) {
        forget(removed, false);
    }

    /**
     * As {@link #forget(java.util.Set)}, for documents removed from the knowledge base or, when
     * {@code trashed}, moved to the Trash, where Put Back lists them again.
     */
    private void forget(java.util.Set<PublicId> removed, boolean trashed) {
        List<String> gone = anchors.entrySet().stream()
                .filter(entry -> removed.stream().anyMatch(anchor -> PublicId.equals(anchor, entry.getValue())))
                .map(Map.Entry::getKey).toList();
        boolean showing = shown != null && removed.stream().anyMatch(anchor -> PublicId.equals(anchor, shown.anchor()));
        if (showing) {
            reading = null;
        }
        // The chooser lets go of the names without opening another: removing the chosen name would select a
        // neighbour, and the chooser opens what is selected.
        listingShown = true;
        try {
            if (showing) {
                documents.getSelectionModel().clearSelection();
            }
            gone.forEach(anchors::remove);
            documents.getItems().removeAll(gone);
        } finally {
            listingShown = false;
        }
        if (showing) {
            // The card shows no document, as it does when the store holds none: the surface is emptied and
            // nothing of the removed document is read again, nor recorded against its anchor.
            String path = trashed ? DocumentScopes.name(shown.anchor()) : shownPath != null ? shownPath : DocumentScopes.name(shown.anchor());
            PublicId removedAnchor = shown.anchor();
            shown = null;
            if (surface != null) {
                surface.show(DocumentAssembly.single(StoredDocument.nothing(removedAnchor), ""));
            }
            statusLine.setText(trashed ? path + " is in the Trash. Put Back there lists it again."
                    : path + " was removed from the knowledge base. Its file stays where it is: Open file… reads it back in.");
            if (repositoryPanel != null) {
                repositoryPanel.refresh();                         // its line says who gets the document, and no one does now
            }
        }
    }

    /** Deletes the prose-element documents that vertex documents of the same working tree and path replace. */
    private void removeSuperseded() {
        CompletableFuture.supplyAsync(GitDocumentMaterializer::superseded).whenComplete((superseded, failure) -> Platform.runLater(() -> {
            if (failure != null || superseded.isEmpty()) {
                statusLine.setText(failure != null ? "Could not list superseded documents: " + failure.getMessage()
                        : "No document is superseded: every prose-element document is the only one of its working tree and path.");
                return;
            }
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Remove Superseded Documents");
            confirm.setHeaderText("Delete " + superseded.size() + " superseded document" + (superseded.size() == 1 ? "" : "s") + "?");
            confirm.setContentText("Each was materialized as prose elements and has since been materialized as vertices from the same "
                    + "working tree and path. The lists already show the vertex document; git holds what both were.");
            ButtonType delete = new ButtonType("Delete");
            confirm.getButtonTypes().setAll(delete, ButtonType.CANCEL);
            confirm.initOwner(window());
            if (confirm.showAndWait().filter(b -> b == delete).isEmpty()) {
                return;
            }
            statusLine.setText("Deleting " + superseded.size() + " superseded document(s) …");
            CompletableFuture.supplyAsync(DocumentScopes::deleteSuperseded).whenComplete((cleared, deleteFailure) -> Platform.runLater(() -> {
                if (deleteFailure != null) {
                    Throwable cause = deleteFailure.getCause() != null ? deleteFailure.getCause() : deleteFailure;
                    statusLine.setText("Not deleted: " + cause.getMessage());
                    return;
                }
                statusLine.setText("Deleted " + cleared.deleted() + " superseded document(s): " + cleared.components() + " entities, "
                        + cleared.stamps() + " STAMPs." + (cleared.skipped().isEmpty() ? "" : " Left " + cleared.skipped().size() + ": "
                        + cleared.skipped().getFirst()));
                refresh();
            }));
        }));
    }

    // ── export ────────────────────────────────────────────────────────────────

    private void chooseExportTarget() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Working tree to export " + documents.getValue() + " into");
        File chosen = chooser.showDialog(window());
        if (chosen != null) {
            exportTo(chosen.toPath());
        }
    }

    /**
     * Writes the shown document from the store into a working tree at its recorded path and
     * reports how it relates to the file at HEAD there; off the FX thread.
     *
     * @param repoRoot the working tree root
     */
    public void exportTo(Path repoRoot) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        statusLine.setText("Exporting to " + repoRoot + " …");
        CompletableFuture.supplyAsync(() -> {
            try {
                GitDocumentExporter.Exported exported = GitDocumentExporter.export(anchor).orElseThrow();
                Path file = GitDocumentExporter.writeTo(exported, repoRoot);
                return file + " — " + describe(GitDocumentExporter.compare(exported, repoRoot));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).whenComplete((report, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                statusLine.setText("Export failed: " + failure.getMessage());
                LOG.warn("Exporting {} failed", anchor, failure);
                return;
            }
            statusLine.setText("Exported " + report);
        }));
    }

    private static String describe(GitDocumentExporter.Comparison comparison) {
        return switch (comparison.relation()) {
            case IDENTICAL_TO_HEAD -> "identical to HEAD, " + comparison.exportedLines() + " lines";
            case DIFFERS_FROM_HEAD -> "differs from HEAD at line " + comparison.firstDifference() + " (" + comparison.exportedLines()
                    + " exported lines, " + comparison.headLines() + " at HEAD)";
            case NOT_IN_HEAD -> "not in HEAD there, " + comparison.exportedLines() + " lines written";
        };
    }

    // ── annotating ────────────────────────────────────────────────────────────

    /** The annotation kinds' display names: "Comment" for the kind whose birth name only tells it apart in the graph. */
    public static String displayName(AnnotationKind kind) {
        return kind == AnnotationKind.COMMENT ? "Comment" : kind.label();
    }

    @Override
    public void annotate(AnnotationKind kind) {
        if (kind == AnnotationKind.RETRACTION) {
            retractSelection();
            return;
        }
        Optional<DocumentAssembly.Located> without = shown == null || surface.selection().isEmpty() ? Optional.empty()
                : located().filter(where -> SharedDocuments.noFileHere(where.member().document().anchor()));
        if (without.isPresent()) {
            // a document kept only here is affirmed and refuted in the knowledge base too; one whose file is elsewhere, commented on
            DocumentAssembly.Located where = without.get();
            if (kind != AnnotationKind.COMMENT && !SharedDocuments.keptHereOnly(where.member().document().anchor())) {
                statusLine.setText(displayName(kind) + " is a commit in the document's repository, which is not on this computer. You can comment on it.");
                return;
            }
            if (kind == AnnotationKind.AFFIRMATION) {
                annotateWithoutFile(kind, where, "");
                return;
            }
            if (surface.view() != DocumentSurfaceView.View.READING) {
                statusLine.setText("A " + (kind == AnnotationKind.REFUTATION ? "refutation" : "comment")
                        + " on this document is written in the margin of the Reading view.");
                return;
            }
            String prompt = kind == AnnotationKind.REFUTATION ? "Why do you dispute these lines?" : "Your comment";
            surface.composeAnnotation(kind, prompt, kind == AnnotationKind.REFUTATION, false, text -> annotateWithoutFile(kind, where, text));
            return;
        }
        // An annotation is a sentence beside a line, so it is written where it will live: in the margin, no dialog.
        // An affirmation says nothing but itself, so it is recorded at once.
        Optional<Prepared> prepared = prepareAnnotation(kind);
        if (prepared.isEmpty()) {
            return;
        }
        if (kind == AnnotationKind.AFFIRMATION) {
            recordAnnotation(kind, prepared.get(), "", signsAnnotations());
            return;
        }
        if (surface.view() != DocumentSurfaceView.View.READING) {
            // the margin is the Reading view's: from the source, the pages or the graph the note is asked for in a dialog
            annotateSelection(kind, null, null);
            return;
        }
        String prompt = kind == AnnotationKind.REFUTATION ? "Why do you dispute these lines?" : "Your comment";
        surface.composeAnnotation(kind, prompt, kind == AnnotationKind.REFUTATION, signsAnnotations(),
                text -> recordAnnotation(kind, prepared.get(), text, signsAnnotations()));
    }

    private static final String PREF_SIGN_ANNOTATIONS = "network.ike.komet.document.signAnnotations";
    private Boolean signAnnotations;

    /**
     * Whether an annotation's commit is signed, and the commit of an edit: a standing choice,
     * remembered with the card, and at first what the person's git is set to do
     * ({@code commit.gpgsign}).
     */
    @Override
    public boolean signsAnnotations() {
        if (signAnnotations == null) {
            String remembered = preferences().get(PREF_SIGN_ANNOTATIONS, "");
            if (!remembered.isEmpty()) {
                signAnnotations = Boolean.parseBoolean(remembered);
            } else if (repoRoot == null) {
                return false;                                      // git's own setting is read once a working tree is known
            } else {
                signAnnotations = gitSignsByDefault();
            }
        }
        return signAnnotations;
    }

    @Override
    public void layerShown(DocumentSurfaceView.Layer layer) {
        CheckMenuItem item = layerItems.get(layer);
        if (item != null) {
            item.setSelected(true);                                // its listener remembers the choice
        }
    }

    @Override
    public void layerRequested(DocumentSurfaceView.Layer layer, boolean on) {
        CheckMenuItem item = layerItems.get(layer);
        if (item != null) {
            item.setSelected(on);                                  // its listener draws the layer and remembers the choice
        }
    }

    @Override
    public void setSignsAnnotations(boolean sign) {
        signAnnotations = sign;
        preferences().put(PREF_SIGN_ANNOTATIONS, Boolean.toString(sign));
        syncPreferences();
        pendingBar.showSigned(sign);
        statusLine.setText(sign ? "Your commits and annotations are signed." : "Your commits and annotations are not signed.");
    }

    /** What git itself would do: {@code commit.gpgsign} in the working tree's configuration, false when unset or unreadable. */
    private boolean gitSignsByDefault() {
        if (repoRoot == null) {
            return false;
        }
        try {
            GitOperations.Run run = GitOperations.git(repoRoot, "config", "--bool", "--get", "commit.gpgsign");
            return run.ok() && run.output().strip().equals("true");
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The assistant's hand-off of a retraction ({@code StampTools}): open the same confirmation
     * the context menu's Retract… opens for the named annotation commit, with the reason prefilled
     * for the person to edit. The person's click is the retraction; nothing is written here.
     *
     * @param sha  the annotation commit to withdraw, in full
     * @param text the reason the person gave, or {@code null}
     */
    public void proposeRetraction(String sha, String text) {
        Platform.runLater(() -> confirmRetraction(sha, shownPath, "The assistant prepared this retraction at your request.", text));
    }

    /**
     * Retract… on the selection: the annotations in force on the selected lines are the choices,
     * each by the commit that recorded it; one is confirmed outright, several are chosen from.
     */
    private void retractSelection() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        Optional<DocumentAssembly.Located> located = located();
        if (located.isEmpty()) {
            statusLine.setText("Select a line an annotation covers, then choose Retract… from its menu.");
            return;
        }
        DocumentAssembly.Member member = located.get().member();
        List<GitDocumentMaterializer.StoredAnnotation> inForce = new ArrayList<>();
        for (int o = located.get().local().min(); o <= located.get().local().max() && o < member.document().lines().size(); o++) {
            inForce.addAll(member.document().lines().get(o).inForce());
        }
        if (inForce.isEmpty()) {
            statusLine.setText("No annotation is in force on the selected lines; there is nothing to retract.");
            return;
        }
        PublicId anchor = member.document().anchor();
        if (SharedDocuments.keptHereOnly(anchor)) {
            retractHere(anchor, inForce);
            return;
        }
        if (SharedDocuments.noFileHere(anchor)) {
            statusLine.setText(displayName(AnnotationKind.RETRACTION) + " is a commit in the document's repository, which is not on this computer.");
            return;
        }
        if (inForce.stream().allMatch(annotation -> SharedDocuments.inNoFile(anchor, annotation))) {
            statusLine.setText("The comment was written in the knowledge base, where the file was not, so there is no commit of it to retract.");
            return;
        }
        Optional<Path> tree = workingTree(member.path());
        if (tree.isEmpty()) {
            return;                                                    // no repository was chosen
        }
        Loaded loaded = members.get(member.path());
        if (loaded != null && loaded.summaries().committers() != Committers.NONE) {
            offerRetraction(inForce, loaded.summaries(), member, tree.get());
            return;
        }
        // the document was read with no working tree known: its commits are read from the one found now
        PublicId host = shown.anchor();
        statusLine.setText("Reading the commits of " + tree.get().getFileName() + " …");
        CompletableFuture.supplyAsync(() -> CommitSummaries.read(member.document().anchor(), tree.get(), Path.of(member.path())))
                .whenComplete((read, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        statusLine.setText("Could not read the commits of " + tree.get().getFileName() + ": " + failure.getMessage());
                        LOG.warn("Reading the commits of {} failed", tree.get(), failure);
                    } else if (shown != null && PublicId.equals(shown.anchor(), host)) {
                        offerRetraction(inForce, read, member, tree.get());
                    }
                }));
    }

    /**
     * Offers the annotations to withdraw, each by the commit that recorded it: one is confirmed outright,
     * several are chosen from.
     */
    private void offerRetraction(List<GitDocumentMaterializer.StoredAnnotation> inForce, CommitSummaries commits, DocumentAssembly.Member member,
                                 Path tree) {
        Map<String, String> choices = new LinkedHashMap<>();
        for (GitDocumentMaterializer.StoredAnnotation annotation : inForce) {
            for (String sha : commits.annotationCommits(annotation)) {
                choices.putIfAbsent(sha, sha.substring(0, 7) + "  " + ProvenancePopover.annotationText(annotation, view(), commits));
            }
        }
        if (choices.isEmpty()) {
            statusLine.setText("The commit that recorded the annotation is not in the history of " + tree.getFileName() + "; pull it, then retract.");
            return;
        }
        if (choices.size() == 1) {
            confirmRetraction(choices.keySet().iterator().next(), member.path(), null, null);
            return;
        }
        ChoiceDialog<String> choose = new ChoiceDialog<>(choices.values().iterator().next(), choices.values());
        choose.setTitle("Retract Annotation");
        choose.setHeaderText("Which annotation of the selected lines do you withdraw? A retraction withdraws every annotation its commit recorded.");
        choose.getDialogPane().setId("stampedDocumentRetractChoice");
        choose.initOwner(window());
        choose.showAndWait().ifPresent(label -> choices.entrySet().stream().filter(e -> e.getValue().equals(label)).findFirst()
                .ifPresent(e -> confirmRetraction(e.getKey(), member.path(), null, null)));
    }

    /**
     * Confirms and writes a retraction: the person's own empty commit with one {@code Annotation:}
     * trailer naming the annotation commit, the reason as its body, signed or not as they choose;
     * then the commit is re-read into the store, where the retracted annotation gets an inactive
     * version and its lines read as before it.
     */
    private void confirmRetraction(String sha, String memberPath, String headerNote, String initialText) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        Optional<Path> tree = workingTree(memberPath == null ? shownPath : memberPath);
        if (tree.isEmpty()) {
            return;
        }
        Annotation annotation = Annotation.of(AnnotationKind.RETRACTION, new AnnotationTarget.Commit(sha));
        String about = summaries.records().containsKey(sha)
                ? sha.substring(0, 7) + " (" + summaries.records().get(sha).summary() + ", by " + summaries.records().get(sha).author().name() + ")"
                : sha.substring(0, 7);
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Retract Annotation");
        confirm.getDialogPane().setId("stampedDocumentRetractionDialog");
        confirm.setHeaderText((headerNote == null ? "" : headerNote + "\n")
                + "Withdraw the annotation recorded as commit " + about + " as an empty commit?\n"
                + "Every annotation that commit recorded on this file loses force; a judgment it had replaced does not come back, "
                + "and later annotations stand.");
        TextArea text = new TextArea(initialText == null ? "" : initialText);
        text.setId("stampedDocumentRetractionText");
        text.setPromptText("Why do you withdraw it? (required)");
        text.setWrapText(true);
        text.setPrefRowCount(4);
        Label details = new Label(AnnotationCommit.subject(List.of(annotation)) + "\n\n" + annotation.trailer()
                + "\n\nThe text becomes the commit body. Signing (-S) gives the retraction non-repudiation.");
        details.setId("stampedDocumentRetractionTrailer");
        details.setWrapText(true);
        confirm.getDialogPane().setContent(new VBox(8, text, details));
        ButtonType signed = new ButtonType("Signed Commit");
        ButtonType unsigned = new ButtonType("Unsigned Commit");
        confirm.getButtonTypes().setAll(signed, unsigned, ButtonType.CANCEL);
        for (ButtonType type : List.of(signed, unsigned)) {
            confirm.getDialogPane().lookupButton(type).disableProperty().bind(text.textProperty().isEmpty());
        }
        confirm.initOwner(window());
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) {
            return;
        }
        boolean sign = choice.get() == signed;
        String body = text.getText();
        Path root = tree.get();                                        // the file's own repository, which an included file may not share with its host
        Path file = Path.of(memberPath == null ? shownPath : memberPath);
        PublicId anchor = shown.anchor();
        statusLine.setText("Writing retraction commit …");
        CompletableFuture.supplyAsync(() -> {
            try {
                AnnotationCommit.Result result = AnnotationCommit.write(root, List.of(annotation), body, sign);
                if (result.ok()) {
                    GitDocumentMaterializer.materialize(root, root.resolve(file), true);   // the retraction reaches the store: the annotation retires
                }
                return result;
            } catch (IOException e) {
                return new AnnotationCommit.Result(false, "", e.getMessage());
            }
        }).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                statusLine.setText("Retraction not written: " + failure.getMessage());
                LOG.warn("Retraction commit failed in {}", root, failure);
            } else if (result.ok()) {
                open(anchor, "Retraction recorded as commit " + result.sha().substring(0, Math.min(7, result.sha().length()))
                        + " and read into the store.", null);
            } else {
                statusLine.setText("Retraction not written: " + result.output());
                LOG.warn("Retraction commit failed in {}: {}", root, result.output());
            }
        }));
    }

    /**
     * The assistant's hand-off ({@code StampTools}): select the lines of the given ranges and
     * open the same confirmation the context menu opens, with the text prefilled for the person
     * to edit. The person's click is the annotation; nothing is written here.
     *
     * @param kind   the annotation kind
     * @param ranges 1-based inclusive line ranges of the committed file
     * @param text   the annotation text the person gave, or {@code null}
     */
    public void proposeAnnotation(AnnotationKind kind, List<int[]> ranges, String text) {
        Platform.runLater(() -> {
            LineSelection wanted = LineSelection.covering(ranges, this::ordinalOf);
            if (wanted == null) {
                statusLine.setText("None of the proposed lines is in the shown document.");
                return;
            }
            surface.select(wanted);
            annotateSelection(kind, "The assistant prepared this " + displayName(kind).toLowerCase() + " at your request.", text);
        });
    }

    /** What an annotation of the selection would record: the trailers over the committed file at HEAD. */
    public record Proposal(List<Annotation> annotations, int lines, Path root, String head) {

        /** @return the trailers, one per range */
        String trailers() {
            return String.join("\n", annotations.stream().map(Annotation::trailer).toList());
        }
    }

    /**
     * Prepares the annotation of the given committed line ranges over the repository at HEAD:
     * refuses when the file is not in a known working tree or the file at HEAD is not the text
     * the store holds as committed, since the trailers must name the lines as the store numbers
     * them.
     *
     * @param kind      the kind
     * @param ranges    1-based inclusive ranges
     * @param root      the working tree
     * @param file      the file within it
     * @param committed the document's committed lines as the store holds them
     * @return the proposal
     * @throws IllegalStateException when the trailers cannot be anchored
     */
    public static Proposal prepare(AnnotationKind kind, List<int[]> ranges, Path root, Path file, List<String> committed) {
        if (root == null || file == null || !Files.isRegularFile(root.resolve(file))) {
            throw new IllegalStateException("No working tree holds the document's file; Open file… names one.");
        }
        if (ranges.isEmpty()) {
            throw new IllegalStateException("Select committed lines to annotate.");
        }
        try (GitRepo repo = GitRepo.open(root)) {
            String head = repo.headRevision();
            List<String> content = repo.headLines(file);
            if (!content.equals(committed)) {
                throw new IllegalStateException(file + " at HEAD (" + head.substring(0, Math.min(7, head.length()))
                        + ") is not the text the store holds as committed; Materialize first.");
            }
            List<Annotation> annotations = new ArrayList<>();
            int lines = 0;
            for (int[] r : ranges) {
                if (r[1] > content.size()) {
                    throw new IllegalStateException("Lines " + r[0] + "-" + r[1] + " are beyond the " + content.size() + " lines of " + file + " at HEAD.");
                }
                annotations.add(Annotation.of(kind, LineRange.of(file, r[0], r[1], head, content)));
                lines += r[1] - r[0] + 1;
            }
            return new Proposal(annotations, lines, root, head);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file + " at HEAD: " + e.getMessage(), e);
        }
    }

    /**
     * Prepares the annotation of one sentence (IKE-Network/ike-issues#1313): a column-qualified
     * range naming exactly the sentence's characters in the committed file at HEAD, which the walk
     * lands on the sentence itself and on the lines it holds whole.
     *
     * @param kind      the kind
     * @param sentence  the sentence's text as stored, whitespace normalized
     * @param ranges    the committed lines the sentence spans, 1-based inclusive
     * @param root      the working tree
     * @param file      the file within it
     * @param committed the document's committed lines as the store holds them
     * @return the proposal
     * @throws IllegalStateException when the trailer cannot be anchored
     */
    static Proposal prepareSentence(AnnotationKind kind, String sentence, List<int[]> ranges, Path root, Path file, List<String> committed) {
        Proposal lines = prepare(kind, ranges, root, file, committed);
        int first = ranges.stream().mapToInt(r -> r[0]).min().orElse(1);
        int last = ranges.stream().mapToInt(r -> r[1]).max().orElse(1);
        for (design.knowledge.stamp.adoc.dialect.Segmenter.Sentence found : design.knowledge.stamp.adoc.dialect.Segmenter
                .of(design.knowledge.stamp.adoc.dialect.IkeDialectParser.parse(committed)).sentences()) {
            if (found.text().equals(sentence) && found.lines().getFirst() >= first && found.lines().getLast() <= last) {
                LineRange range = LineRange.of(file, found.lines().getFirst(), found.flow().columnAt(found.start()) + 1,
                        found.lines().getLast(), found.flow().columnAt(found.end() - 1) + 1, lines.head(), committed);
                return new Proposal(List.of(Annotation.of(kind, range)), found.lines().size(), lines.root(), lines.head());
            }
        }
        throw new IllegalStateException("The sentence is not in the committed text of " + file + "; Materialize first.");
    }

    /**
     * Annotates the selected lines with {@code kind}: folds them into committed ranges, hashes
     * them over the committed text, asks for the annotation text and the signing choice, writes
     * the empty commit through the person's own git, and re-reads the commit into the store.
     */
    private void annotateSelection(AnnotationKind kind, String headerNote, String initialText) {
        Optional<Prepared> ready = prepareAnnotation(kind);
        if (ready.isEmpty()) {
            return;
        }
        Prepared prepared = ready.get();
        Proposal proposal = prepared.proposal();
        Path memberFile = prepared.memberFile();
        DocumentAssembly.Member member = prepared.member();
        int uncommitted = prepared.uncommitted();
        Optional<DocumentGraph.Node> sentence = prepared.sentence();
        String noun = sentence.isPresent() ? "the sentence on " + proposal.lines() + " line" + (proposal.lines() == 1 ? "" : "s") + " of " + memberFile
                : proposal.lines() + " line" + (proposal.lines() == 1 ? "" : "s") + " of " + memberFile;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(kind.verb() + " Lines");
        confirm.getDialogPane().setId("stampedDocumentAnnotationDialog");
        confirm.setHeaderText((headerNote == null ? "" : headerNote + "\n")
                + "Record your " + displayName(kind).toLowerCase() + (kind.judgment() ? " of " : " on ") + noun + " as an empty commit?"
                + (member.host() ? "" : "\nThe lines are in a document included by " + assembly.host().fileName() + "; the trailer names their own file.")
                + (uncommitted == 0 ? "" : "\n" + uncommitted + " selected line(s) are uncommitted edits and are left out."));
        TextArea text = new TextArea(initialText == null ? "" : initialText);
        text.setId("stampedDocumentAnnotationText");
        text.setPromptText(kind == AnnotationKind.REFUTATION ? "Why do you dispute these lines? (required)" : "Annotation text (optional)");
        text.setWrapText(true);
        text.setPrefRowCount(4);
        Label details = new Label(AnnotationCommit.subject(proposal.annotations()) + "\n\n" + proposal.trailers()
                + "\n\nThe text becomes the commit body. Signing (-S) gives the annotation non-repudiation.");
        details.setId("stampedDocumentAnnotationTrailers");
        details.setWrapText(true);
        confirm.getDialogPane().setContent(new VBox(8, text, details));
        ButtonType signed = new ButtonType("Signed Commit");
        ButtonType unsigned = new ButtonType("Unsigned Commit");
        confirm.getButtonTypes().setAll(signed, unsigned, ButtonType.CANCEL);
        if (kind == AnnotationKind.REFUTATION) {                 // a refutation without a reason is weak
            for (ButtonType type : List.of(signed, unsigned)) {
                confirm.getDialogPane().lookupButton(type).disableProperty().bind(text.textProperty().isEmpty());
            }
        }
        confirm.initOwner(window());
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) {
            return;
        }
        recordAnnotation(kind, prepared, text.getText(), choice.get() == signed);
    }

    /**
     * An annotation of the selection, ready to record: what the person must still give is its
     * text, and whether to sign.
     *
     * @param proposal    the annotations to write and the tree to write them in
     * @param member      the member the lines are in
     * @param memberFile  the member's file, relative to the tree
     * @param uncommitted how many selected lines are uncommitted edits, left out
     * @param sentence    the sentence annotated, when one was chosen in the Graph view
     */
    private record Prepared(Proposal proposal, DocumentAssembly.Member member, Path memberFile, int uncommitted, Optional<DocumentGraph.Node> sentence) { }

    /**
     * Prepares an annotation of the selection: the checks, the working tree, and the proposal
     * with its trailers; says on the status line what stands in the way when something does.
     *
     * @return the prepared annotation, or empty when it cannot be made
     */
    private Optional<Prepared> prepareAnnotation(AnnotationKind kind) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return Optional.empty();
        }
        Optional<LineSelection> selection = surface.selection();
        if (selection.isEmpty()) {
            statusLine.setText("Select the lines you have reviewed, then choose Affirm, Refute or Comment from their menu.");
            return Optional.empty();
        }
        Optional<DocumentAssembly.Located> located = located();
        if (located.isEmpty()) {
            statusLine.setText("The selection spans " + assembly.membersTouched(selection.get())
                    + " files; an annotation names one file's lines. Select within the host or within one included document.");
            return Optional.empty();
        }
        DocumentAssembly.Member member = located.get().member();
        Loaded loaded = members.get(member.path());
        int uncommitted = located.get().local().uncommitted(o -> committedNumber(member, o));
        List<int[]> ranges = selectedLineNumbers();
        if (ranges.isEmpty()) {
            statusLine.setText("The selected lines are edited in Komet and not committed; commit the edit before annotating them.");
            return Optional.empty();
        }
        if (repoRoot == null || loaded == null || loaded.path() == null || !Files.isRegularFile(repoRoot.resolve(loaded.path()))) {
            Optional<Path> chosen = annotationTree(kind, member.document().anchor(), loaded == null ? shownPath : loaded.path());
            if (chosen.isEmpty()) {
                return Optional.empty();
            }
        }
        Path memberFile = loaded == null || loaded.path() == null ? null : Path.of(loaded.path());
        // a sentence chosen in the Graph view's Elements mode is annotated as that sentence (#1313)
        Optional<DocumentGraph.Node> sentence = graph != null && surface.view() == DocumentSurfaceView.View.GRAPH
                ? graph.selectedSentence() : Optional.empty();
        try {
            Proposal proposal = sentence.isPresent()
                    ? prepareSentence(kind, sentence.get().markup().text(), ranges, repoRoot, memberFile,
                            loaded == null ? List.of() : loaded.committedLines())
                    : prepare(kind, ranges, repoRoot, memberFile, loaded == null ? List.of() : loaded.committedLines());
            return Optional.of(new Prepared(proposal, member, memberFile, uncommitted, sentence));
        } catch (IllegalStateException refused) {
            statusLine.setText(refused.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Records a prepared annotation as the person's own empty commit, signed or not, and reads
     * the commit back into the store.
     */
    private void recordAnnotation(AnnotationKind kind, Prepared prepared, String body, boolean sign) {
        Proposal proposal = prepared.proposal();
        Path root = proposal.root();
        Path file = prepared.memberFile();
        PublicId anchor = shown.anchor();
        statusLine.setText("Writing annotation commit …");
        CompletableFuture.supplyAsync(() -> {
            try {
                AnnotationCommit.Result result = AnnotationCommit.write(root, proposal.annotations(), body, sign);
                if (result.ok()) {
                    GitDocumentMaterializer.materialize(root, root.resolve(file), true);   // the annotation reaches the store, on the member's file
                }
                return result;
            } catch (IOException e) {
                return new AnnotationCommit.Result(false, "", e.getMessage());
            }
        }).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                statusLine.setText(displayName(kind) + " not written: " + failure.getMessage());
                LOG.warn("Annotation commit failed in {}", root, failure);
            } else if (result.ok()) {
                open(anchor, displayName(kind) + " recorded as commit " + result.sha().substring(0, Math.min(7, result.sha().length()))
                        + " and read into the store.", null);
            } else {
                statusLine.setText(displayName(kind) + " not written: " + result.output());
                LOG.warn("Annotation commit failed in {}: {}", root, result.output());
            }
        }));
    }

    /**
     * The History view: the commits of the file and the repository, and the selected lines' STAMPs, pinned until
     * closed. A document kept only in this knowledge base has no repository: its versions, each save and each commit
     * it came with, are read from the knowledge base.
     */
    @Override
    public void showHistory() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        boolean keptHere = SharedDocuments.keptHereOnly(shown.anchor());
        HistoryDialog.show(window(), keptHere ? null : repoRoot, keptHere ? null : selectedFile().or(this::currentFile).orElse(null),
                summaries, surface::highlightCommit, surface.selectedLines(),
                view(), this::surfaceIdenticon, documents.getValue() == null ? "" : documents.getValue(),
                keptHere ? DocumentEditor.versions(shown.anchor()) : List.of());
    }

    private final Map<Long, javafx.scene.image.Image> historyBadges = new HashMap<>();

    private javafx.scene.image.Image surfaceIdenticon(dev.ikm.tinkar.entity.StampEntity<?> stamp) {
        return historyBadges.computeIfAbsent(stamp.nid(), nid -> {
            UUID seed = stamp.publicId().asUuidArray()[0];
            byte[] png = network.ike.komet.document.KonceptIdenticon.png(dev.ikm.tinkar.common.id.PublicIds.of(seed).idString(),
                    network.ike.komet.document.KonceptIdenticon.DISPLAY_MODULE_SIZE);
            return new javafx.scene.image.Image(new java.io.ByteArrayInputStream(png));
        });
    }

    // ── the repository (phase 4) ──────────────────────────────────────────────

    @Override
    public Optional<String> sharing() {
        if (shown == null) {
            return Optional.empty();
        }
        return SharedDocuments.shared(shown.anchor()) ? Optional.of("shared")
                : SharedDocuments.keptHereOnly(shown.anchor()) ? Optional.of("only in this knowledge base") : Optional.empty();
    }

    @Override
    public boolean pendingEdit() {
        return pendingEdit;
    }

    @Override
    public void history() {
        showHistory();
    }

    /**
     * The Repository panel's Commit…: commits a file of the shown document that changed outside
     * Komet, in a dialog that names the file. An edit pending in Komet is committed from the bar
     * at the bottom of the card, so with one pending and no file changed outside, this puts the
     * caret in the bar's message.
     */
    @Override
    public void commit() {
        commitOutsideChangesOr(() -> {
            if (pendingEdit) {
                pendingBar.focusMessage();
                statusLine.setText("Your edit is committed from the bar above: type a message, or leave it empty, and choose Commit.");
            } else {
                commitPending("", signsAnnotations());             // says what is missing
            }
        });
    }

    /** The bar's Commit: the pending edit, with the message typed there, after any change made to the files outside Komet. */
    private void commitFromBar(String message, boolean sign) {
        // the words typed a moment ago are part of what is committed
        surface.whenTyped(() -> commitOutsideChangesOr(() -> commitPending(message, sign)));
    }

    /**
     * Commits what the shown document's files hold that HEAD does not: changes made outside Komet
     * first, one file at a time, which needs a dialog because the person chooses the file; then
     * the edit pending in Komet. Reads the files again, since nothing tells the card when one
     * changes.
     *
     * @param pending what to do when no file changed outside Komet
     */
    private void commitOutsideChangesOr(Runnable pending) {
        Path root = repoRoot;
        if (root == null || shown == null) {
            pending.run();                                         // says what is missing, or asks for the working tree
            return;
        }
        List<Loaded> read = members.values().stream().filter(l -> l.path() != null).toList();
        CompletableFuture.supplyAsync(() -> uncheck(() -> outsideChanges(root, read))).whenComplete((changes, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Could not read the working tree: " + cause.getMessage());
                return;
            }
            repositoryPanel.refresh();
            if (!changes.isEmpty()) {
                commitWorkingFile(root, changes);
            } else if (pendingEdit) {
                pending.run();
            } else {
                statusLine.setText("Nothing to commit: the document's files match HEAD.");
            }
        }));
    }

    /**
     * A file changed outside Komet, with a first draft of its message.
     *
     * @param path  the file, relative to the working tree
     * @param draft the draft
     */
    private record WorkingChange(String path, String draft) { }

    /** The members' files that differ from HEAD by more than the edit Komet wrote into them; off the FX thread. */
    private static List<WorkingChange> outsideChanges(Path root, List<Loaded> read) throws IOException {
        List<String> changed = GitOperations.changedFiles(root, read.stream().map(Loaded::path).toList());
        List<WorkingChange> changes = new ArrayList<>();
        for (Loaded loaded : read) {
            if (!changed.contains(loaded.path())) {
                continue;
            }
            List<String> working = Files.readAllLines(root.resolve(loaded.path()));
            // A commit that failed leaves the edit in the file: that is the edit, and Commit retries it.
            boolean holdsTheEdit = loaded.pending() && GitDocumentExporter.export(loaded.document().anchor(), true)
                    .filter(pending -> pending.lines().equals(working)).isPresent();
            if (!holdsTheEdit) {
                changes.add(new WorkingChange(loaded.path(), DocumentCommit.draftWorkingFileMessage(loaded.path(), headLines(root, loaded.path()), working)));
            }
        }
        return changes;
    }

    /** A file's lines at HEAD, empty when HEAD does not hold it. */
    private static List<String> headLines(Path root, String path) throws IOException {
        if (!GitOperations.committed(root, Path.of(path))) {
            return List.of();
        }
        try (GitRepo repo = GitRepo.open(root)) {
            return repo.headLines(Path.of(path));
        }
    }

    /** Asks for the message and the signing, commits one changed file as it stands, and reads the commit into the store. */
    private void commitWorkingFile(Path root, List<WorkingChange> changes) {
        TextArea message = new TextArea(changes.getFirst().draft());
        message.setId("stampedDocumentCommitFileMessage");         // the bar's one-line message is stampedDocumentCommitMessage
        message.setWrapText(true);
        message.setPrefRowCount(6);
        ComboBox<String> files = new ComboBox<>();
        files.setId("stampedDocumentCommitFile");
        files.getItems().setAll(changes.stream().map(WorkingChange::path).toList());
        files.setValue(changes.getFirst().path());
        files.setMaxWidth(Double.MAX_VALUE);
        files.valueProperty().addListener((obs, was, is) -> changes.stream().filter(c -> c.path().equals(is)).findFirst()
                .ifPresent(c -> message.setText(c.draft())));
        List<Node> above = changes.size() == 1 ? List.of() : List.of(new Label(changes.size() + " files changed; a commit holds one"), files);
        Optional<CommitChoice> choice = askCommit("Commit Changes Made Outside Komet", "stampedDocumentCommitFileDialog",
                changes.size() == 1 ? "Commit " + changes.getFirst().path() + " as it stands in " + root + "?" : "Commit a changed file in " + root + "?",
                above, message, "The file changed outside Komet. The commit holds this one file as it stands and is yours, made through your own git. "
                        + "Signing (-S) gives it non-repudiation."
                        + (pendingEdit ? " Your edit pending in Komet stays pending unless this commit touches what it edits; then it is settled against the commit, and what the commit did not carry is reported." : ""));
        if (choice.isEmpty()) {
            return;
        }
        String path = files.getValue();
        PublicId hostAnchor = shown.anchor();
        statusLine.setText("Committing " + path + " …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> {
            DocumentCommit.Result result = DocumentCommit.workingFile(root, path, choice.get().message(), choice.get().sign());
            if (!result.ok()) {
                return "Not committed: " + result.output().replace('\n', ' ');
            }
            GitDocumentMaterializer.Result stored = GitDocumentMaterializer.materialize(root, root.resolve(path), true);
            DocumentCommits.committed(new DocumentCommits.Committed(root, path, result.sha()));
            return "Committed " + result.sha().substring(0, 7) + " (" + (choice.get().sign() ? "signed" : "unsigned") + ")"
                    + (DocumentEditor.pending(stored.anchor()).isPresent() ? "; " + describe(DocumentEditor.settle(stored.anchor())) : ".");
        })).whenComplete((report, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Commit failed: " + cause.getMessage());
                LOG.warn("Committing {} failed", path, cause);
                return;
            }
            open(hostAnchor, report, null);
        }));
    }

    /** Takes the person to the branch drop-down of the journal's Documents tray; a card outside a journal asks here instead. */
    @Override
    public void branch() {
        Path root = repoRoot;
        if (root == null) {
            statusLine.setText("No working tree; Open file… names one, New… makes one, or Clone… brings one.");
            return;
        }
        Optional<Path> file = fileOnDisk();
        if (file.isPresent() && DocumentNavigatorTray.revealBranches(fxObject(), file.get())) {
            return;
        }
        CompletableFuture.supplyAsync(() -> uncheck(() -> GitOperations.branches(root))).whenComplete((branches, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Could not list the branches: " + cause.getMessage());
                return;
            }
            askBranch(root, branches);
        }));
    }

    private void askBranch(Path root, GitOperations.Branches branches) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Branches");
        dialog.getDialogPane().setId("stampedDocumentBranchDialog");
        dialog.setHeaderText(root.getFileName() + " is on " + (branches.current().isEmpty() ? "no branch" : branches.current()) + ".");
        ComboBox<String> existing = new ComboBox<>();
        existing.setId("stampedDocumentBranchChoice");
        existing.getItems().addAll(branches.local());
        existing.getItems().addAll(branches.remote());
        existing.setMaxWidth(Double.MAX_VALUE);
        existing.setValue(branches.current().isEmpty() ? null : branches.current());
        javafx.scene.control.TextField created = new javafx.scene.control.TextField();
        created.setId("stampedDocumentBranchNew");
        created.setPromptText("The new branch's name");
        List<String> notes = new ArrayList<>();
        notes.add("Switching changes the files in the working tree, and the document follows. Uncommitted changes that would be overwritten refuse the switch.");
        if (pendingEdit) {
            notes.add("An edit is pending in Komet, so only a new branch is open: it starts here and changes no file. Commit or Discard…, at the bottom of the card, before switching.");
        }
        GitOperations.syncedFolder(root).ifPresent(synced -> notes.add("This repository is in the synced folder " + synced
                + ": the files a switch changes reach your other machines, whose git stays on its own branch. A working set's members switch together with ws:switch-publish."));
        Label about = new Label(String.join("\n\n", notes));
        about.setWrapText(true);
        VBox content = new VBox(8, about, new Label("Switch to"), existing, new Label("Or start a new branch from HEAD"), created);
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);
        ButtonType switchTo = new ButtonType("Switch");
        ButtonType create = new ButtonType("Create and Switch");
        dialog.getDialogPane().getButtonTypes().setAll(switchTo, create, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(switchTo).disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> pendingEdit || existing.getValue() == null || existing.getValue().equals(branches.current()), existing.valueProperty()));
        dialog.getDialogPane().lookupButton(create).disableProperty().bind(created.textProperty().isEmpty());
        dialog.initOwner(window());
        Optional<ButtonType> choice = dialog.showAndWait();
        if (choice.filter(b -> b == create).isPresent()) {
            operate("switch -c", () -> uncheck(() -> GitOperations.createBranch(root, created.getText())), null);
        } else if (choice.filter(b -> b == switchTo).isPresent()) {
            String chosen = existing.getValue();
            if (branches.remote().contains(chosen)) {
                switchTo(root, chosen, () -> uncheck(() -> GitOperations.trackBranch(root, chosen)));
            } else {
                switchBranch(chosen);
            }
        }
    }

    /**
     * Switches the working tree to a local branch, and brings the shown document to it; public so
     * UI automation can do it without the dialog.
     *
     * @param branch the local branch
     */
    public void switchBranch(String branch) {
        Path root = repoRoot;
        switchTo(root, branch, () -> uncheck(() -> GitOperations.switchBranch(root, branch)));
    }

    /** Refuses while an edit is pending, since a switch would change the file under it; else switches, and the document follows. */
    private void switchTo(Path root, String branch, java.util.function.Supplier<GitOperations.Run> operation) {
        if (pendingEdit) {
            statusLine.setText("An edit is pending: Commit or Discard…, above, before switching branches.");
            return;
        }
        operate("switch " + branch, operation, run -> {
            if (run.ok() && shown != null) {
                followBranch(root, run.report("switch").replace('\n', ' '));
            }
        });
    }

    /**
     * Brings the card to a branch the Documents tray switched its working tree to.
     *
     * @param report what git said
     * @return done once the store holds the branch, so that cards follow one at a time
     */
    CompletableFuture<Void> followSwitch(String report) {
        repositoryPanel.refresh();
        if (shown == null) {
            statusLine.setText(report);
            return CompletableFuture.completedFuture(null);
        }
        return followBranch(repoRoot, report);
    }

    /** Brings the shown document and the documents it includes to HEAD, and reads them again. */
    private CompletableFuture<Void> followBranch(Path root, String report) {
        PublicId hostAnchor = shown.anchor();
        List<DocumentBranch.Member> followed = members.values().stream()
                .filter(l -> l.path() != null && !SharedDocuments.keptHereOnly(l.document().anchor()))   // one saved only here has no file to follow
                .map(l -> new DocumentBranch.Member(l.document().anchor(), l.path())).toList();
        statusLine.setText(report + " Reading the branch into the knowledge base …");
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture.supplyAsync(() -> uncheck(() -> DocumentBranch.follow(root, followed))).whenComplete((result, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText(report + " The document did not follow: " + cause.getMessage());
                LOG.warn("Following the branch in {} failed", root, cause);
            } else {
                open(hostAnchor, (report + " " + result.report()).strip(), null);
            }
            done.complete(null);
        }));
        return done;
    }

    /** Runs one git operation off the FX thread, reports what git said, and re-reads the panel. */
    private void operate(String verb, java.util.function.Supplier<GitOperations.Run> operation, java.util.function.Consumer<GitOperations.Run> then) {
        if (repoRoot == null) {
            statusLine.setText("No working tree; Open file… names one, New… makes one, or Clone… brings one.");
            return;
        }
        statusLine.setText("git " + verb + " …");
        CompletableFuture.supplyAsync(operation).whenComplete((run, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("git " + verb + " could not run: " + cause.getMessage());
                LOG.warn("git {} in {} failed", verb, repoRoot, cause);
                return;
            }
            statusLine.setText((run.ok() ? "git " + verb + ": " : "git " + verb + " refused: ") + run.report(verb).replace('\n', ' '));
            repositoryPanel.refresh();
            if (then != null) {
                then.accept(run);
            }
        }));
    }

    @Override
    public void fetch() {
        Path root = repoRoot;
        operate("fetch", () -> uncheck(() -> GitOperations.fetch(root)), null);
    }

    @Override
    public void pull() {
        Path root = repoRoot;
        Optional<String> before = uncheck(() -> GitOperations.head(root));
        operate("pull --ff-only", () -> uncheck(() -> GitOperations.pullFastForwardOnly(root)), run -> {
            Optional<Path> file = currentFile();
            Optional<String> after = uncheck(() -> GitOperations.head(root));
            if (run.ok() && !before.equals(after) && file.isPresent() && Files.isRegularFile(root.resolve(file.get()))) {
                // The pull moved HEAD: the commits it brought reach the store the way Open file… does.
                materializeFile(root, file.get());
            }
        });
    }

    @Override
    public void push() {
        Optional<GitOperations.RepositoryState> state = repositoryPanel.state();
        if (state.isEmpty()) {
            statusLine.setText("Nothing known about the repository yet.");
            return;
        }
        boolean first = state.get().upstream().isEmpty();
        Optional<GitOperations.Remote> target = state.get().pushTarget();
        if (first && target.isEmpty()) {
            statusLine.setText("Nowhere to push: Add remote… names a repository for this branch.");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Push");
        confirm.getDialogPane().setId("stampedDocumentPushDialog");
        confirm.setHeaderText(first
                ? "Push " + state.get().branch() + " of " + state.get().root().getFileName() + " to " + target.get().name()
                        + " (" + target.get().url() + ")? That branch becomes its upstream."
                : "Push " + state.get().ahead() + " commit(s) of " + state.get().branch() + " to " + state.get().upstream().get() + "?");
        confirm.setContentText("Through your own git, with its credentials. What git says is reported on the status line.");
        ButtonType push = new ButtonType("Push");
        confirm.getButtonTypes().setAll(push, ButtonType.CANCEL);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(b -> b == push).isEmpty()) {
            return;
        }
        Path root = repoRoot;
        String branch = state.get().branch();
        operate("push", () -> uncheck(() -> first ? GitOperations.pushSettingUpstream(root, target.get().name(), branch) : GitOperations.push(root)), null);
    }

    /** Asks for a folder and makes a new repository there, as the working tree. */
    @Override
    public void newRepository() {
        if (pendingEdit) {
            statusLine.setText("An edit is pending: Commit or Discard…, above, before changing the working tree.");
            return;
        }
        Path library = DocumentLibrary.root();
        FolderPanel.show(window(), "Create a Repository", "Choose a folder for a new repository, or make one with New Folder.",
                        Files.exists(library.resolve(".git")) ? library.getParent() : library, panelPlaces(repoRoot), DocumentRepository::making)
                .ifPresent(this::createRepository);
    }

    /**
     * Makes a new repository and makes it the working tree; public so UI automation can do it
     * without the dialog.
     *
     * @param folder the folder to make it in
     */
    public void createRepository(Path folder) {
        statusLine.setText("git init " + folder + " …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> GitOperations.init(folder))).whenComplete((run, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("git init could not run: " + cause.getMessage());
                return;
            }
            if (!run.ok()) {
                statusLine.setText("git init refused: " + run.report("init").replace('\n', ' '));
                return;
            }
            useWorkingTree(folder);
            statusLine.setText("Made a repository at " + repoRoot + ". Open file… chooses a document for it; the assistant can create one in it.");
        }));
    }

    /** Asks for a remote's name and URL and adds it to the working tree. */
    @Override
    public void addRemote() {
        Optional<GitOperations.RepositoryState> state = repositoryPanel.state();
        if (state.isEmpty()) {
            statusLine.setText("Nothing known about the repository yet.");
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Add a Remote");
        dialog.getDialogPane().setId("stampedDocumentAddRemoteDialog");
        dialog.setHeaderText("Add a remote to " + state.get().root().getFileName() + ".");
        javafx.scene.control.TextField name = new javafx.scene.control.TextField(state.get().remotes().isEmpty() ? "origin" : "");
        name.setId("stampedDocumentRemoteName");
        javafx.scene.control.TextField url = new javafx.scene.control.TextField();
        url.setId("stampedDocumentRemoteUrl");
        url.setPromptText("https://github.com/owner/repository.git or git@github.com:owner/repository.git");
        Label about = new Label("The repository must already exist there. Nothing is contacted until you push.");
        about.setWrapText(true);
        VBox content = new VBox(8, about, new Label("Name"), name, new Label("Repository URL"), url);
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);
        ButtonType add = new ButtonType("Add");
        dialog.getDialogPane().getButtonTypes().setAll(add, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(add).disableProperty().bind(name.textProperty().isEmpty().or(url.textProperty().isEmpty()));
        dialog.initOwner(window());
        if (dialog.showAndWait().filter(b -> b == add).isEmpty()) {
            return;
        }
        Path root = repoRoot;
        operate("remote add", () -> uncheck(() -> GitOperations.addRemote(root, name.getText(), url.getText())), null);
    }

    /** Makes a folder the working tree, remembers it, and has the panel read it. */
    private void useWorkingTree(Path root) {
        repoRoot = root.toAbsolutePath().normalize();
        DocumentNarratives.workingTreeOpened(repoRoot);
        preferences().put(PREF_WORKING_TREE, repoRoot.toString());
        syncPreferences();
        repositoryPanel.refresh();
    }

    @Override
    public void cloneRepository() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Clone a Repository");
        dialog.getDialogPane().setId("stampedDocumentCloneDialog");
        dialog.setHeaderText("Clone a repository into a new or empty folder, through your own git.");
        javafx.scene.control.TextField url = new javafx.scene.control.TextField();
        url.setId("stampedDocumentCloneUrl");
        url.setPromptText("https://github.com/owner/repository.git or git@github.com:owner/repository.git");
        javafx.scene.control.TextField folder = new javafx.scene.control.TextField();
        folder.setId("stampedDocumentCloneFolder");
        folder.setPromptText("The folder to create; it must not exist, or be empty");
        Button browse = new Button("Browse…");
        browse.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Parent folder of the clone");
            File chosen = chooser.showDialog(window());
            if (chosen != null) {
                String name = url.getText().replaceFirst("/+$", "").replaceFirst("\\.git$", "");
                name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf(':')) + 1);
                folder.setText(chosen.toPath().resolve(name.isEmpty() ? "repository" : name).toString());
            }
        });
        HBox folderRow = new HBox(6, folder, browse);
        HBox.setHgrow(folder, javafx.scene.layout.Priority.ALWAYS);
        VBox content = new VBox(8, new Label("Repository URL"), url, new Label("Clone into"), folderRow);
        content.setPrefWidth(560);
        dialog.getDialogPane().setContent(content);
        ButtonType clone = new ButtonType("Clone");
        dialog.getDialogPane().getButtonTypes().setAll(clone, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(clone).disableProperty().bind(url.textProperty().isEmpty().or(folder.textProperty().isEmpty()));
        dialog.initOwner(window());
        if (dialog.showAndWait().filter(b -> b == clone).isEmpty()) {
            return;
        }
        cloneInto(url.getText().strip(), Path.of(folder.getText().strip()));
    }

    /**
     * Clones through the person's git into a folder that does not exist or is empty, and makes
     * the clone the working tree; public so UI automation can clone without the dialog.
     *
     * @param url    the repository URL
     * @param target the folder to create the clone in
     */
    public void cloneInto(String url, Path target) {
        statusLine.setText("git clone " + url + " …");
        CompletableFuture.supplyAsync(() -> uncheck(() -> GitOperations.clone(url, target))).whenComplete((run, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("git clone could not run: " + cause.getMessage());
                return;
            }
            if (!run.ok()) {
                statusLine.setText("git clone refused: " + run.report("clone").replace('\n', ' '));
                return;
            }
            useWorkingTree(target);
            statusLine.setText("Cloned into " + repoRoot + "; Open file… chooses a document in it. " + run.output().replace('\n', ' '));
        }));
    }

    private interface IoCall<T> {
        T call() throws IOException;
    }

    private static <T> T uncheck(IoCall<T> call) {
        try {
            return call.call();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ── editing ───────────────────────────────────────────────────────────────

    /**
     * Moves the card's view to a time, for UI automation; the coordinates menu's time does the
     * same, and the document is read again as it stood then.
     *
     * @param time the time, {@link Long#MAX_VALUE} for the latest
     */
    public void setViewTime(long time) {
        if (getCardViewProperties() != null) {
            getCardViewProperties().nodeView().stampCoordinate().timeProperty().setValue(time);
        }
    }

    /** Opens a block for editing in place, for UI automation; the context menu's Edit block does the same for the selection. */
    public boolean editBlock(long blockNid) {
        return surface.editBlock(blockNid);
    }

    /** A saved block edit: the action's result, and what writing a structured block's knowledge came to, when it states any. */
    private record Saved(dev.ikm.komet.actions.KometActionResult result, Optional<StructuredBlockKind.Written> wrote) {
    }

    /**
     * Tells the person, on this card, of each block whose text was saved while a change someone
     * else has pending kept what it states out of the knowledge base (IKE-Network/ike-issues#1501).
     * Call on the JavaFX thread.
     *
     * @param written what writing the blocks' knowledge came to
     */
    public void tellBlocked(List<StructuredBlockKind.Written> written) {
        BlockKnowledge.tellBlocked(host, written.stream().filter(StructuredBlockKind.Written::blocked)
                .map(StructuredBlockKind.Written::message).toList());
    }

    /**
     * Saves an edit of one block as uncommitted versions by performing the starter set's
     * {@code Edit document block} action, off the FX thread, and re-reads the document. A
     * structured block then writes what it states, a decision tree a version of its tree, an ANF
     * statement its statement and a complex concept its specification, under
     * the same edit. A refused or failed run leaves the editor open with the reason.
     */
    @Override
    public void saveEdit(StoredBlock block, String text) {
        saveEdit(block, text, null);
    }

    /** As {@link #saveEdit(StoredBlock, String)}, with what to say once the document is read again. */
    private void saveEdit(StoredBlock block, String text, String report) {
        saveEdit(block, text, report, null);
    }

    /**
     * Saves the words typed into a block where it is read: the same edit as a block's Save, made
     * without a word on the status line, since it is made each time the person rests.
     */
    @Override
    public void saveTyped(StoredBlock block, String text, java.util.function.Consumer<String> done) {
        if (shown == null) {
            done.accept("no document is shown.");
            return;
        }
        saveEdit(block, text, null, done);
    }

    @Override
    public boolean saveTypedAtOnce(StoredBlock block, String text) {
        try {
            return KometActions.expect(KometConcept.EDIT_DOCUMENT_BLOCK)
                    .perform(EditDocumentBlock.input(block.nid(), text), view(), editCoordinate()).completed();
        } catch (RuntimeException failure) {
            LOG.warn("Words typed in block {} a moment before its card closed were not saved", block.nid(), failure);
            return false;
        }
    }

    /**
     * Saves, in every open card, the words typed a moment ago that are not yet saved, before this
     * returns: called as Komet quits, before the edited documents are written to their files.
     */
    static void saveTypedInOpenCards() {
        onFxBeforeReturning(() -> {
            for (WeakReference<StampedDocumentCard> ref : OPEN) {
                StampedDocumentCard card = ref.get();
                if (card == null || card.surface == null) {
                    continue;
                }
                try {
                    card.surface.saveTypedAtOnce();
                } catch (RuntimeException e) {
                    LOG.warn("Words typed in a document a moment before Komet quit may not be saved", e);
                }
            }
        });
    }

    /** Runs on the application thread before this returns; gives up after two seconds, when that thread is waiting on the caller. */
    private static void onFxBeforeReturning(Runnable work) {
        if (Platform.isFxApplicationThread()) {
            work.run();
            return;
        }
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                work.run();
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(2, java.util.concurrent.TimeUnit.SECONDS)) {
                LOG.warn("The application thread did not answer as Komet quit: words typed a moment before may not be saved");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** @param typed for words typed where they are read: told null once the document is read again, or why they were not saved */
    private void saveEdit(StoredBlock block, String text, String report, java.util.function.Consumer<String> typed) {
        PublicId anchor = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        if (typed == null) {
            statusLine.setText("Saving the edit …");
        }
        CompletableFuture.supplyAsync(() -> {
                    Optional<String> previous = GitDocumentMaterializer.load(anchor, true)
                            .map(document -> String.join("\n", StructuredBlocks.source(document, block).lines()));
                    var result = KometActions.expect(KometConcept.EDIT_DOCUMENT_BLOCK)
                            .perform(EditDocumentBlock.input(block.nid(), text), view, edit);
                    if (!result.completed()) {
                        return new Saved(result, Optional.empty());
                    }
                    StructuredBlockKind.Source source = StructuredBlockKind.Source.of(text);
                    return new Saved(result, StructuredBlocks.style(source.parameters()).flatMap(StructuredBlocks::kindFor)
                            .flatMap(kind -> BlockKnowledge.write(anchor, kind, source, block.nid(), previous, view, edit)));
                })
                .whenComplete((saved, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        LOG.warn("Editing block {} of {} failed", block.nid(), anchor, cause);
                        if (typed != null) {
                            typed.accept(String.valueOf(cause.getMessage()));
                            return;
                        }
                        statusLine.setText("Edit not saved: " + cause.getMessage());
                        afterRead = null;                              // a replacement that waited on this edit does not go on
                        replaceBar.setDisable(false);
                        return;
                    }
                    if (!saved.result().completed()) {
                        if (typed != null) {
                            typed.accept(saved.result().message());
                            return;
                        }
                        statusLine.setText("Edit not saved: " + saved.result().message());
                        afterRead = null;
                        replaceBar.setDisable(false);
                        return;
                    }
                    if (typed != null && (shown == null || !PublicId.equals(shown.anchor(), anchor))) {
                        typed.accept(null);                            // another document is shown by now: the words are saved in theirs
                        return;
                    }
                    if (typed == null) {
                        surface.cancelEdit();
                    }
                    // only the file the block is in was written: the document's other files are as they were read
                    String changed = members.entrySet().stream().filter(file -> file.getValue().document().blocks().containsKey(block.nid()))
                            .map(Map.Entry::getKey).findFirst().orElse(null);
                    if (typed != null) {
                        notRead = () -> typed.accept("the document could not be read again.");
                        readQuietly = true;
                    }
                    open(anchor, report, typed == null ? null : () -> typed.accept(null), changed);
                    saved.wrote().ifPresent(wrote -> {
                        LOG.info("Block {} of {} saved: {}", block.nid(), anchor.idString(), wrote.message());
                        statusLine.setText(wrote.message());
                        tellBlocked(List.of(wrote));
                    });
                }));
    }

    /**
     * Add paragraph after… / Add listing after…: asks for the new block's text and performs the
     * starter set's {@code Add document block} action off the FX thread, so the new block lands as the
     * person's pending edit after the block the selection starts in; the card then re-reads the
     * document and shows the new lines with the edited mark.
     */
    @Override
    public void insertAfterSelection(DocumentInserts.Insertion insertion) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        // a document of its title alone, as a new one is, takes its first block after the title
        Optional<StoredBlock> after = surface.selectedEditableBlock().or(() -> surface.titleAlone() ? Optional.ofNullable(shown.root()) : Optional.empty());
        if (after.isEmpty()) {
            statusLine.setText("Select a line of a paragraph or listing; the new " + insertion.label().toLowerCase() + " goes after its block.");
            return;
        }
        long afterNid = after.get().nid();
        PublicId anchor = shown.anchor();
        performStructural("Inserting the " + insertion.label().toLowerCase(), KometConcept.ADD_DOCUMENT_BLOCK,
                AddDocumentBlock.input(afterNid, insertion.kind(), insertion.text()),
                insertion.opensForEditing() ? () -> editBlockAfter(anchor, afterNid) : null);
    }

    /**
     * Insert › Include Document… (decision 9 of {@code plan-2026-11-28-documents-kept-only-here}):
     * lists the documents an include can name by their identity, those saved only in this
     * knowledge base and files whose header names {@code :document-id:}, and inserts the include
     * line of the one chosen after the selected block.
     */
    @Override
    public void includeDocument() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        if (surface.selectedEditableBlock().isEmpty() && !surface.titleAlone()) {
            statusLine.setText("Select a line of a paragraph or listing; the include line goes after its block.");
            return;
        }
        PublicId host = shown.anchor();
        statusLine.setText("Listing the documents that have an ID …");
        CompletableFuture.supplyAsync(() -> DocumentIdentity.includable(host)).whenComplete((found, failure) -> Platform.runLater(() -> {
            if (failure != null) {
                statusLine.setText("Could not list the documents: " + failure.getMessage());
                return;
            }
            if (shown == null || !PublicId.equals(shown.anchor(), host)) {
                return;                                                // another document was opened meanwhile
            }
            if (found.isEmpty()) {
                statusLine.setText("No other document has an ID to be included by. A document saved only in this knowledge base has one,"
                        + " and a file gets one with More › Add Document ID; a file without one is included by its path.");
                return;
            }
            ChoiceDialog<DocumentIdentity.Includable> dialog = new ChoiceDialog<>(found.getFirst(), found);
            dialog.setTitle("Include Document");
            dialog.setHeaderText("Include a document by its ID, after the selected block.");
            dialog.setContentText("Document:");
            dialog.getDialogPane().setId("stampedDocumentIncludeDocumentDialog");
            dialog.initOwner(window());
            statusLine.setText("");
            dialog.showAndWait().ifPresent(chosen -> includeDocument(chosen.identity(), chosen.title()));
        }));
    }

    /**
     * Inserts an include line that names a document by its identity after the selected block, as
     * the person's pending edit.
     *
     * @param identity the document's identity
     * @param title    its title, which the line carries for a render outside Komet
     */
    public void includeDocument(UUID identity, String title) {
        insertAfterSelection(new DocumentInserts.Insertion("stampedDocumentInsertIncludeDocument", "Include line", Block.Kind.OPAQUE,
                IncludeResolver.includeLine(identity, title) + "\n", false));
    }

    /** Opens the block that now follows one for editing: the block Insert added, once the document is read again. */
    private void editBlockAfter(PublicId anchor, long after) {
        Optional<GitDocumentMaterializer.StoredDocument> document = GitDocumentMaterializer.load(anchor, true);
        if (document.isEmpty()) {
            return;
        }
        List<DocumentOutline.Node> nodes = new DocumentOutline(document.get()).nodes();
        for (int i = 0; i + 1 < nodes.size(); i++) {
            if (nodes.get(i).block().nid() == after) {
                if (!surface.editBlock(nodes.get(i + 1).block().nid())) {
                    statusLine.setText("The new block is pending; Edit block opens it.");
                }
                return;
            }
        }
    }

    @Override
    public void printPdf() {
        surface.whenTyped(this::chooseAndPrint);
    }

    /** Delete block…: confirms, then performs the starter set's {@code Delete document block} action on the block the selection starts in. */
    @Override
    public void deleteSelectedBlock() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        Optional<StoredBlock> block = surface.selectedEditableBlock();
        if (block.isEmpty()) {
            statusLine.setText("Select a line of a paragraph or listing to delete its block.");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete Block");
        confirm.getDialogPane().setId("stampedDocumentDeleteBlockDialog");
        confirm.setHeaderText("Delete this " + block.get().kind().name().toLowerCase() + " of " + block.get().members().size()
                + " line" + (block.get().members().size() == 1 ? "" : "s") + "?\nIt leaves the document as your pending edit: "
                + (commits() ? "Commit records the removal in git" : "Save keeps the removal") + ", Discard… brings it back.");
        confirm.initOwner(window());
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }
        performStructural("Deleting the block", KometConcept.DELETE_DOCUMENT_BLOCK, DeleteDocumentBlock.input(block.get().nid()));
    }

    /** Performs an action that changes the document's structure off the FX thread and re-reads the document. */
    private void performStructural(String doing, dev.ikm.tinkar.terms.ConceptFacade action, dev.ikm.komet.actions.KometActionInput input) {
        performStructural(doing, action, input, null);
    }

    /**
     * Performs an action that changes the document's structure off the FX thread, re-reads the
     * document, then runs what follows the showing, such as opening the block Insert added.
     */
    private void performStructural(String doing, dev.ikm.tinkar.terms.ConceptFacade action, dev.ikm.komet.actions.KometActionInput input,
                                   Runnable afterShow) {
        if (surface != null && surface.typingOwed()) {
            // the words typed a moment ago are saved first: the action reads the document as stored
            surface.whenTyped(() -> performStructural(doing, action, input, afterShow));
            return;
        }
        PublicId anchor = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        statusLine.setText(doing + " …");
        CompletableFuture.supplyAsync(() -> KometActions.expect(action).perform(input, view, edit))
                .whenComplete((result, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText(doing + " failed: " + cause.getMessage());
                        LOG.warn("{} of {} failed", doing, anchor, cause);
                        return;
                    }
                    if (!result.completed()) {
                        statusLine.setText(doing + " refused: " + result.message());
                        return;
                    }
                    open(anchor, "Pending: " + result.message(), afterShow);
                }));
    }

    /** Asks for a sentence's new text, then saves it as {@link #saveSentence} does. */
    private void askToEditSentence(long sentence, String text) {
        TextInputDialog dialog = new TextInputDialog(text);
        dialog.setTitle("Edit sentence");
        dialog.setHeaderText("The sentence's new text. Only the lines it changes are rewritten; it stays "
                + (shown != null && !DocumentEditor.committable(shown) ? "pending until you save the document." : "uncommitted until you commit in git."));
        dialog.getEditor().setPrefColumnCount(72);
        dialog.showAndWait().filter(t -> !t.isBlank() && !t.equals(text)).ifPresent(t -> saveSentence(sentence, t));
    }

    /**
     * Saves an edit of one sentence as uncommitted versions by performing the starter set's
     * {@code Edit document sentence} action, off the FX thread, and re-reads the document
     * (IKE-Network/ike-issues#1313).
     *
     * @param sentence the sentence's vertex nid
     * @param text     its new text
     */
    public void saveSentence(long sentence, String text) {
        PublicId anchor = shown.anchor();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        statusLine.setText("Saving the edit …");
        CompletableFuture.supplyAsync(() -> KometActions.expect(KometConcept.EDIT_DOCUMENT_SENTENCE)
                        .perform(EditDocumentSentence.input(sentence, text), view, edit))
                .whenComplete((result, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("Edit not saved: " + cause.getMessage());
                        LOG.warn("Editing sentence {} of {} failed", sentence, anchor, cause);
                        return;
                    }
                    statusLine.setText(result.completed() ? result.message() : "Edit not saved: " + result.message());
                    if (result.completed()) {
                        open(anchor);
                    }
                }));
    }

    /** The card's edit coordinate, for the assistant's tools, which write under their own author on its module and path. */
    public EditCoordinateRecord editCoordinateForTools() {
        return editCoordinate();
    }

    /** The card's edit coordinate, or the default one before the card is hosted. */
    private EditCoordinateRecord editCoordinate() {
        return getCardViewProperties() != null ? getCardViewProperties().nodeView().editCoordinate().toEditCoordinateRecord()
                : Coordinates.Edit.Default();
    }

    /**
     * The working tree to commit into: the one known; else the one tree beside it that holds the
     * file, for a child included from another repository ({@link WorkingTrees}); else the one
     * Komet finds for the document ({@link DocumentHome}); else one the person locates.
     */
    private Optional<Path> workingTree(String path) {
        if (holdsFile(path)) {
            return Optional.of(repoRoot);
        }
        if (repoRoot != null && path != null) {
            List<Path> beside = WorkingTrees.beside(repoRoot).holding(path);
            if (beside.size() == 1) {
                return Optional.of(beside.getFirst());
            }
        }
        return locateWorkingTree(path);
    }

    /**
     * The working tree to annotate in: the one known, or the one Komet finds for the document
     * ({@link DocumentHome}), or, when none holds the file, what the person chooses in the folder
     * panel. Choosing the repository that holds the file carries
     * on; choosing any other folder takes a copy. The copy is a new document with a history of
     * its own, so nothing is annotated yet and the person selects its lines again. An assembly
     * can only be located, since a copy would lose its includes.
     *
     * @param kind   the annotation's kind
     * @param anchor the document's anchor
     * @param path   the file's repository-relative path, or {@code null} when none is recorded
     * @return the working tree, or empty when the person cancelled or the copy is under way
     */
    private Optional<Path> annotationTree(AnnotationKind kind, PublicId anchor, String path) {
        if (holdsFile(path)) {
            return Optional.of(repoRoot);
        }
        if (path == null) {
            return locateWorkingTree(path);
        }
        Optional<Path> home = home(anchor, repoRoot);
        if (home.isPresent()) {
            useWorkingTree(home.get());
            return Optional.of(repoRoot);
        }
        boolean copy = members.size() <= 1;
        String name = Path.of(path).getFileName().toString();
        Optional<DocumentRepository.Plan> plan = choosePlan("Your " + displayName(kind).toLowerCase() + " is recorded as a git commit. Choose the repository that holds "
                + name + (copy ? ", or a folder for a copy." : "."), path, copy ? anchor : null);
        if (plan.isEmpty()) {
            return Optional.empty();
        }
        if (plan.get().placement() == DocumentRepository.Placement.USE) {
            useWorkingTree(plan.get().folder());
            return Optional.of(repoRoot);
        }
        copyInto(anchor, name, plan.get().folder());
        return Optional.empty();
    }

    /**
     * Shows the folder panel, starting at the working tree known or the document library.
     *
     * @param asked  what the panel asks
     * @param path   the file's repository-relative path
     * @param copied the document a folder may take a copy of, or {@code null} when only the repository holding it will do
     * @return the plan for the folder chosen, or empty when the person cancelled
     */
    private Optional<DocumentRepository.Plan> choosePlan(String asked, String path, PublicId copied) {
        return FolderPanel.show(window(), "Choose a Repository", asked, repoRoot != null ? repoRoot : DocumentLibrary.root(), panelPlaces(repoRoot),
                        folder -> plan(folder, path, copied))
                .map(folder -> plan(folder, path, copied));
    }

    /**
     * What choosing a folder would do. A document's identity is its repository folder's name and
     * its path, not where the folder is, so a copy in a same-named repository at the same path
     * would be read as the document itself, its unrelated history over the original's: refused.
     */
    private static DocumentRepository.Plan plan(Path folder, String path, PublicId copied) {
        DocumentRepository.Plan plan = DocumentRepository.plan(folder, path, copied != null);
        if (plan.placement() == DocumentRepository.Placement.COPY || plan.placement() == DocumentRepository.Placement.CREATE) {
            Path root = GitRepo.findRoot(plan.folder()).orElse(plan.folder());
            String relative = root.relativize(plan.folder().resolve(Path.of(path).getFileName())).toString();
            if (GitDocumentMaterializer.documentAnchor(root, relative).equals(copied)) {
                return DocumentRepository.refused(plan.folder(), "Komet would read a copy here as this same document, because the repository's folder name and the "
                        + "file's path match it. Choose a folder with another name.");
            }
        }
        return plan;
    }

    /** Whether the known working tree holds a repository-relative path. */
    private boolean holdsFile(String path) {
        return repoRoot != null && path != null && Files.isRegularFile(repoRoot.resolve(path));
    }

    /**
     * The working tree that holds a stored document's file, when the one known does not: found
     * among the places Komet knows ({@link DocumentHome}), by the identity the store has for the
     * document. Reads the store, so an open calls it off the FX thread.
     *
     * @param anchor the document's anchor
     * @param known  the working tree known, or {@code null}
     * @return the working tree to use in its place; empty when the known one holds the file, or none is found
     */
    private static Optional<Path> home(PublicId anchor, Path known) {
        Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
        if (path.isEmpty() || (known != null && Files.isRegularFile(known.resolve(path.get())))) {
            return Optional.empty();
        }
        return DocumentHome.find(path.get(), DocumentNarratives.workingTrees(), DocumentLibrary.root(),
                (root, file) -> GitDocumentMaterializer.documentAnchor(root, file).equals(anchor));
    }

    /**
     * The repository that holds a file: the one Komet can find for the member at that path, and
     * otherwise the one the person chooses, told why and refused a folder that does not hold it.
     */
    private Optional<Path> locateWorkingTree(String path) {
        if (path == null) {
            statusLine.setText("The document records no file in a repository; Open file… names one.");
            return Optional.empty();
        }
        Loaded member = members.get(path);
        PublicId anchor = member != null ? member.document().anchor() : path.equals(shownPath) && shown != null ? shown.anchor() : null;
        Optional<Path> home = anchor == null ? Optional.empty() : home(anchor, repoRoot);
        if (home.isPresent()) {
            useWorkingTree(home.get());
            return Optional.of(repoRoot);
        }
        return choosePlan("This is recorded as a git commit. Choose the repository that holds " + path + ".", path, null).map(plan -> {
            useWorkingTree(plan.folder());
            return repoRoot;
        });
    }

    /** Copies the document's committed text into a folder, making its repository when needed, and opens the copy. */
    private void copyInto(PublicId anchor, String name, Path folder) {
        statusLine.setText("Copying " + name + " into " + folder + " …");
        openPlaced(name, folder, " Select the lines again to annotate them.", () -> DocumentRepository.placeCopy(name,
                GitDocumentExporter.export(anchor).orElseThrow(() -> new IOException("the store holds no text for " + name)).text(), folder));
    }

    /**
     * Records the pending edit in git as the person's own commit, with no dialog: writes the
     * document with the edit into the working tree, commits that one file with the message,
     * re-reads the commit into the store and settles the edit. The bar at the bottom of the card
     * calls this with the message typed there; public for automation.
     *
     * <p>An edit the assistant alone wrote ({@link DocumentEditor#assistantsOwn}) is the assistant's
     * work: when the file of authors names an assistant, the commit has the assistant as git author and
     * the person as committer ({@link CommitAuthors}, IKE-Network/ike-issues#1399).
     *
     * @param typed the commit's message, in a line; blank to take the draft written from what the edit changed
     * @param sign  whether to sign the commit
     */
    public void commitPending(String typed, boolean sign) {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        // The member whose edit is pending: the host, or a child edited in place; one commit per member.
        PublicId hostAnchor = shown.anchor();
        // a file's edit first: a document saved only here, which a file includes, has no git to commit to
        List<PublicId> edited = members.values().stream().filter(Loaded::pending).map(l -> l.document().anchor()).toList();
        PublicId anchor = edited.stream().filter(a -> !SharedDocuments.keptHereOnly(a)).findFirst()
                .orElse(edited.isEmpty() ? hostAnchor : edited.getFirst());
        if (DocumentEditor.pending(anchor).isEmpty()) {
            statusLine.setText("Nothing to commit: no edit of this document is pending in Komet.");
            return;
        }
        if (SharedDocuments.keptHereOnly(anchor)) {
            savePending();                                         // only documents saved here are edited: Save is their record
            return;
        }
        if (VertexMaterializer.textRevision(GitDocumentExporter.export(anchor, false).map(GitDocumentExporter.Exported::commit).orElse(""))) {
            statusLine.setText("The document is in a folder without git, so Save keeps the edit. More › Start Git History makes the folder a repository.");
            return;
        }
        GitDocumentExporter.Exported pending = GitDocumentExporter.export(anchor, true).orElseThrow();
        GitDocumentExporter.Exported committed = GitDocumentExporter.export(anchor, false).orElseThrow();
        Optional<Path> chosenRoot = workingTree(pending.path());
        if (chosenRoot.isEmpty()) {
            return;
        }
        Path root = chosenRoot.get();
        // A file Komet saved an earlier state of the edit into is Komet's own change, not someone else's.
        boolean outside = uncheck(() -> !GitOperations.changedFiles(root, List.of(pending.path())).isEmpty()
                && !Files.readAllLines(root.resolve(pending.path())).equals(pending.lines())
                && DocumentFiles.changedOutside(anchor, Files.readAllLines(root.resolve(pending.path()))));
        if (outside) {
            statusLine.setText(pending.path() + " has changes made outside Komet, which writing your edit would overwrite. Commit records them first.");
            return;
        }
        String text = PendingEditBar.messageOr(typed, DocumentCommit.draftMessage(pending.path(), committed.lines(), pending.lines()));
        Map<String, String> authors = DocumentEditor.assistantsOwn(anchor) ? CommitAuthors.assistantsWorkNow() : Map.of();
        dev.ikm.tinkar.terms.ConceptFacade person = dev.ikm.tinkar.terms.EntityProxy.Concept.make(editCoordinate().getAuthorNidForChanges());
        statusLine.setText("Writing and committing " + pending.path() + " …");
        pendingBar.setDisable(true);                               // one commit at a time: Enter twice is one commit
        CompletableFuture.supplyAsync(() -> {
            try {
                Path file = GitDocumentExporter.writeTo(pending, root);
                DocumentFiles.remember(anchor, root, pending.path(), pending.lines());
                DocumentCommit.Result result = DocumentCommit.write(root, pending.path(), text, sign, authors);
                if (!result.ok()) {
                    return new Committed(false, "Not committed: " + result.output()
                            + " The file in the working tree holds your edit; the edit is still pending in Komet.");
                }
                GitDocumentMaterializer.materialize(root, file, true);
                DocumentCommits.committed(new DocumentCommits.Committed(root, pending.path(), result.sha()));
                String settled = describe(DocumentEditor.settle(anchor));
                // a commit that gave the file a document ID: the document is read again under it (decision 5)
                boolean named = !DocumentIdentity.readAgain(anchor, root, pending.path(), person).equals(anchor);
                return new Committed(true, "Committed " + result.sha().substring(0, 7) + CommitAuthors.described(authors)
                        + " (" + (sign ? "signed" : "unsigned") + "); " + settled + (named ? " " + DocumentIdentity.KNOWN_BY_IT : ""));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).whenComplete((committedNow, failure) -> Platform.runLater(() -> {
            pendingBar.setDisable(false);
            if (failure != null) {
                Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                statusLine.setText("Commit failed: " + cause.getMessage());
                LOG.warn("Committing {} failed", anchor, cause);
                return;
            }
            if (committedNow.ok()) {
                pendingBar.clearMessage();                         // the message went with its commit; one not made keeps it
            }
            open(hostAnchor, committedNow.report(), null);
        }));
    }

    /**
     * What committing the pending edit came to.
     *
     * @param ok     whether git made the commit
     * @param report what to say of it
     */
    private record Committed(boolean ok, String report) { }

    /**
     * What the person chose in a commit dialog.
     *
     * @param message the message
     * @param sign    whether to sign
     */
    private record CommitChoice(String message, boolean sign) { }

    /**
     * Asks for a commit's message and whether to sign it.
     *
     * @param title   the dialog's title
     * @param id      the dialog pane's id
     * @param header  what is being committed
     * @param above   anything to show above the message
     * @param message the message field, holding its draft
     * @param about   what the commit will do
     * @return the choice, or empty when the person cancelled
     */
    private Optional<CommitChoice> askCommit(String title, String id, String header, List<Node> above, TextArea message, String about) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(title);
        confirm.getDialogPane().setId(id);
        confirm.setHeaderText(header);
        Label details = new Label(about);
        details.setWrapText(true);
        VBox content = new VBox(8);
        content.getChildren().addAll(above);
        content.getChildren().addAll(message, details);
        confirm.getDialogPane().setContent(content);
        ButtonType signed = new ButtonType("Signed Commit");
        ButtonType unsigned = new ButtonType("Unsigned Commit");
        confirm.getButtonTypes().setAll(signed, unsigned, ButtonType.CANCEL);
        for (ButtonType type : List.of(signed, unsigned)) {
            confirm.getDialogPane().lookupButton(type).disableProperty().bind(message.textProperty().isEmpty());
        }
        confirm.initOwner(window());
        Optional<ButtonType> choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() == ButtonType.CANCEL) {
            return Optional.empty();
        }
        return Optional.of(new CommitChoice(message.getText(), choice.get() == signed));
    }

    /** What settling an edit found, for a status line. */
    static String describe(DocumentEditor.Settlement settlement) {
        if (settlement.rebased()) {
            return "the commit does not touch your edit, which stays pending on top of it.";
        }
        if (!settlement.settled()) {
            return "the commit is not yet in the store, so the edit is still pending.";
        }
        if (settlement.carried()) {
            return "the edit is settled: the commit carries all of it.";
        }
        StringBuilder text = new StringBuilder("the edit is settled against the commit, which differs from it.");
        if (!settlement.notCarried().isEmpty()) {
            text.append(" Not carried: ").append(quoted(settlement.notCarried()))
                    .append(". Restore as pending brings them back over the commit.");
        }
        if (!settlement.committedOnly().isEmpty()) {
            text.append(" Only in the commit: ").append(quoted(settlement.committedOnly())).append('.');
        }
        return text.toString();
    }

    private static String quoted(List<String> lines) {
        String shown = lines.stream().limit(3).map(l -> "“" + (l.length() > 60 ? l.substring(0, 57) + "..." : l) + "”")
                .collect(Collectors.joining(", "));
        return lines.size() + " line(s), " + shown + (lines.size() > 3 ? ", …" : "");
    }

    /**
     * Brings discarded edits back as pending, over the document as now committed. An edit whose
     * block still exists is restored straight away; an edit whose block a commit gave a new
     * identity waits for the person: the one block it could be is highlighted for confirmation, or,
     * when several or none could be, the person picks one. Cancelling leaves the edit restorable.
     */
    private void restorePending() {
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId anchor = shown.anchor();
        statusLine.setText("Restoring …");
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        record Found(int restored, List<DocumentEditor.Restorable> waiting, List<StructuredBlockKind.Written> stated) { }
        CompletableFuture.supplyAsync(() -> {
                    int restored = DocumentEditor.restore(anchor);
                    // Discard… took the edit's knowledge with it: the restored blocks state theirs again.
                    return new Found(restored, DocumentEditor.restorable(anchor),
                            restored == 0 ? List.of() : BlockKnowledge.stateEdited(anchor, view, edit));
                })
                .whenComplete((found, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("Not restored: " + cause.getMessage());
                        LOG.warn("Restoring the edit of {} failed", anchor, cause);
                        return;
                    }
                    tellBlocked(found.stated());
                    if (found.restored() == 0 && found.waiting().isEmpty()) {
                        open(anchor, PendingEditBar.nothingToRestore(commits()), null);
                        return;
                    }
                    open(anchor, restoredReport(found.restored()), () -> resolve(anchor, found.waiting(), 0, found.restored()));
                }));
    }

    private String restoredReport(int restored) {
        return PendingEditBar.restored(restored, commits());
    }

    /** Asks the person where each waiting edit goes, one at a time, and restores it there. */
    private void resolve(PublicId anchor, List<DocumentEditor.Restorable> waiting, int at, int restoredSoFar) {
        if (at >= waiting.size()) {
            if (restoredSoFar > 0) {
                statusLine.setText(restoredReport(restoredSoFar));
            }
            return;
        }
        DocumentEditor.Restorable edit = waiting.get(at);
        String editText = edit.lines().stream().filter(DocumentEditor.Kept::edited).map(DocumentEditor.Kept::text)
                .collect(Collectors.joining("\n"));
        Optional<Long> chosen;
        if (edit.match() == DocumentEditor.Match.CONFIRM) {
            surface.highlight(edit.target(), true);
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Restore Edit");
            confirm.setHeaderText((commits() ? "A commit" : "A save") + " rewrote the block this edit was made in. Restore the edit over the highlighted block?");
            TextArea lines = new TextArea(editText);
            lines.setEditable(false);
            lines.setPrefRowCount(Math.min(6, Math.max(2, edit.lines().size())));
            confirm.getDialogPane().setContent(new VBox(6, new Label("The lines you wrote:"), lines));
            ButtonType here = new ButtonType("Restore Here");
            confirm.getButtonTypes().setAll(here, ButtonType.CANCEL);
            confirm.initOwner(window());
            chosen = confirm.showAndWait().filter(b -> b == here).map(b -> edit.target());
            surface.highlight(edit.target(), false);
        } else {
            chosen = choose(edit, editText);
        }
        if (chosen.isEmpty()) {
            statusLine.setText("Kept the edit restorable; Restore as pending offers it again.");
            resolve(anchor, waiting, at + 1, restoredSoFar);
            return;
        }
        long target = chosen.get();
        EditCoordinateRecord coordinate = editCoordinate();
        ViewCalculator view = view();
        List<StructuredBlockKind.Written> stated = java.util.Collections.synchronizedList(new ArrayList<>());
        CompletableFuture.supplyAsync(() -> {
                    int restored = DocumentEditor.restore(anchor, Map.of(edit.index(), target));
                    if (restored > 0) {
                        stated.addAll(BlockKnowledge.stateEdited(anchor, view, coordinate));
                    }
                    return restored;
                })
                .whenComplete((restored, failure) -> Platform.runLater(() -> {
                    if (failure != null) {
                        Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                        statusLine.setText("Not restored: " + cause.getMessage());
                        LOG.warn("Restoring an edit of {} over block {} failed", anchor, target, cause);
                        return;
                    }
                    tellBlocked(List.copyOf(stated));
                    open(anchor, restoredReport(restoredSoFar + restored),
                            () -> resolve(anchor, waiting, at + 1, restoredSoFar + restored));
                }));
    }

    /** Lets the person pick the block an edit goes over, highlighting each as it is chosen; empty when they cancel. */
    private Optional<Long> choose(DocumentEditor.Restorable edit, String editText) {
        Map<String, Long> byLabel = new LinkedHashMap<>();
        for (long candidate : edit.candidates()) {
            StoredBlock block = shown.blocks().get(candidate);
            String first = block == null || block.members().isEmpty() ? "block " + candidate
                    : shown.line(block.members().getFirst()).map(StoredLine::text).orElse("block " + candidate);
            String label = first.length() > 70 ? first.substring(0, 67) + "..." : first;
            while (byLabel.containsKey(label)) {
                label = label + " ";
            }
            byLabel.put(label, candidate);
        }
        ChoiceBox<String> picker = new ChoiceBox<>();
        picker.setId("stampedDocumentRestoreTarget");
        picker.getItems().setAll(byLabel.keySet());
        long[] lit = {0};
        picker.getSelectionModel().selectedItemProperty().addListener((obs, was, is) -> {
            if (lit[0] != 0) {
                surface.highlight(lit[0], false);
            }
            lit[0] = is == null ? 0 : byLabel.get(is);
            if (lit[0] != 0) {
                surface.highlight(lit[0], true);
            }
        });
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION);
        ask.setTitle("Restore Edit");
        ask.setHeaderText(edit.candidates().isEmpty() ? "No block of this kind is left to restore the edit over."
                : (commits() ? "A commit" : "A save") + " rewrote the block this edit was made in, and more than one block could be it, or none. Pick the block"
                + " to restore the edit over, or cancel to keep it restorable.");
        TextArea lines = new TextArea(editText);
        lines.setEditable(false);
        lines.setPrefRowCount(Math.min(6, Math.max(2, edit.lines().size())));
        ask.getDialogPane().setContent(new VBox(6, new Label("The lines you wrote:"), lines, new Label("Restore over:"), picker));
        ButtonType here = new ButtonType("Restore Here");
        ask.getButtonTypes().setAll(here, ButtonType.CANCEL);
        ask.getDialogPane().lookupButton(here).disableProperty().bind(picker.getSelectionModel().selectedItemProperty().isNull());
        ask.initOwner(window());
        Optional<Long> chosen = ask.showAndWait().filter(b -> b == here).map(b -> byLabel.get(picker.getValue()));
        if (lit[0] != 0) {
            surface.highlight(lit[0], false);
        }
        return chosen;
    }

    /**
     * Discards the pending edit, after the person confirms a question that says how many edited
     * lines will be lost. A discarded edit is kept, so Restore as pending brings it back.
     */
    private void discardPending() {
        if (surface != null && surface.typingOwed()) {
            surface.whenTyped(this::discardPending);               // the words typed a moment ago are edits too, and go with the rest
            return;
        }
        if (shown == null) {
            return;
        }
        PublicId anchor = shown.anchor();
        List<PublicId> pending = members.values().stream().filter(Loaded::pending).map(l -> l.document().anchor()).toList();
        if (pending.isEmpty()) {
            statusLine.setText("No edit of this document is pending in Komet.");
            return;
        }
        long lines = editedLines;
        ButtonType discardEdits = new ButtonType("Discard", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        ButtonType keepEdits = new ButtonType("Keep Edits", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, PendingEditBar.discardConsequence(pending.size(), commits()), discardEdits, keepEdits);
        confirm.setTitle("Discard Edits");
        confirm.setHeaderText(PendingEditBar.discardQuestion(lines, pending.size(), commits()));
        confirm.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);   // the words wrap; none is cut off
        confirm.getDialogPane().setId("stampedDocumentDiscardDialog");
        // Enter keeps the edits: what cannot be seen again once lost is never the default.
        ((Button) confirm.getDialogPane().lookupButton(discardEdits)).setDefaultButton(false);
        ((Button) confirm.getDialogPane().lookupButton(keepEdits)).setDefaultButton(true);
        confirm.initOwner(window());
        if (confirm.showAndWait().filter(b -> b == discardEdits).isEmpty()) {
            return;
        }
        discard(anchor, pending, lines);
    }

    /**
     * Discards the pending edits of documents, with the knowledge their structured blocks added
     * for them, and puts their files back as last committed.
     */
    private void discard(PublicId anchor, List<PublicId> pending, long lines) {
        pendingBar.setDisable(true);
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        List<StructuredBlockKind.Written> restated = java.util.Collections.synchronizedList(new ArrayList<>());
        CompletableFuture.supplyAsync(() -> {
            List<String> left = new ArrayList<>();
            for (PublicId edited : pending) {
                // A document kept only in this knowledge base has no file to put back.
                Optional<Path> root = SharedDocuments.keptHereOnly(edited) ? Optional.empty() : DocumentFiles.rootOf(edited);
                DocumentEditor.cancel(edited);
                // Knowledge an earlier, saved edit left pending is written again from the text as it now reads.
                restated.addAll(BlockKnowledge.restate(edited, view, edit));
                // The file goes back as last committed too, or a saved edit would be read from it again.
                if (root.isPresent()) {
                    DocumentFiles.Saved reverted = uncheck(() -> DocumentFiles.revert(edited, root.get()));
                    if (reverted.outcome() == DocumentFiles.Outcome.CHANGED_OUTSIDE) {
                        left.add(reverted.file().getFileName() + " changed after Komet read it, so it was left as it is.");
                    }
                }
            }
            return String.join(" ", left);
        }).whenComplete((left, failure) -> Platform.runLater(() -> {
            pendingBar.setDisable(false);
            pendingBar.clearMessage();
            open(anchor, failure != null ? "Could not discard the edit: " + (failure.getCause() != null ? failure.getCause() : failure).getMessage()
                    : PendingEditBar.discarded(lines) + (left.isEmpty() ? "" : " " + left), null);
            tellBlocked(List.copyOf(restated));
        }));
    }

    /**
     * Asks once about the edits Komet kept when the knowledge base opened because their files do
     * not hold them, which a crash leaves (IKE-Network/ike-issues#1313; the third question before
     * step 2 of {@code design-2026-11-22-knowledge-shared-local}, settled by KEC on 2026-11-22).
     * Save writes them into their files; Discard puts the documents and their files back as last
     * committed; Later leaves them pending and not saved. A file that changed after Komet read it
     * is not overwritten, so Save is not offered then.
     */
    private void askAboutUnsaved() {
        if (shown == null || !pendingEdit) {
            return;
        }
        List<PublicId> kept = members.values().stream().filter(Loaded::pending).map(l -> l.document().anchor())
                .filter(DocumentScopes::takeUnsaved).toList();
        if (kept.isEmpty()) {
            return;
        }
        PublicId hostAnchor = shown.anchor();
        List<String> changed = new ArrayList<>();
        for (PublicId anchor : kept) {
            Optional<Path> root = DocumentFiles.rootOf(anchor);
            Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
            if (root.isPresent() && path.isPresent() && Files.isRegularFile(root.get().resolve(path.get()))
                    && DocumentFiles.changedOutside(anchor, uncheck(() -> Files.readAllLines(root.get().resolve(path.get()))))) {
                changed.add(path.get());
            }
        }
        long lines = editedLines;
        Platform.runLater(() -> {
            ButtonType save = new ButtonType("Save", javafx.scene.control.ButtonBar.ButtonData.YES);
            ButtonType discardEdits = new ButtonType("Discard", javafx.scene.control.ButtonBar.ButtonData.NO);
            ButtonType later = new ButtonType("Later", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
            String what = kept.size() == 1 ? "your edit of " + DocumentScopes.name(kept.getFirst()) : "your edits of " + kept.size() + " documents";
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION);
            ask.setTitle("Unsaved Edit");
            ask.getDialogPane().setId("stampedDocumentUnsavedDialog");
            ask.setHeaderText("Komet stopped before it saved " + what + ".");
            if (changed.isEmpty()) {
                ask.setContentText((commits() ? "Save writes the edit into its file. Discard puts the document and its file back as last committed"
                        : "Save keeps the edit in the document. Discard puts the document back as last saved")
                        + ", and Restore as pending brings the edit back. Later leaves the edit here, not saved.");
                ask.getButtonTypes().setAll(save, discardEdits, later);
            } else {
                ask.setContentText(String.join(", ", changed) + " changed after Komet read it, so saving would overwrite"
                        + " that change. Discard puts the document back as last " + (commits() ? "committed" : "saved") + " and leaves the file as it is."
                        + " Later leaves the edit here, not saved.");
                ask.getButtonTypes().setAll(discardEdits, later);
            }
            ask.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
            ((Button) ask.getDialogPane().lookupButton(later)).setDefaultButton(true);
            ask.initOwner(window());
            Optional<ButtonType> chosen = ask.showAndWait();
            if (chosen.filter(b -> b == save).isPresent()) {
                savePending();
            } else if (chosen.filter(b -> b == discardEdits).isPresent()) {
                discard(hostAnchor, kept, lines);
            }
        });
    }

    /**
     * Writes the pending edit of the shown document, and of any document it includes that is
     * edited, into their files without committing them (IKE-Network/ike-issues#1313). A file that
     * changed after Komet read it is not overwritten, and the status line says so. A document kept
     * only in this knowledge base has no file: its edit becomes a version of it here. Public for
     * automation, as Commit is.
     */
    public void savePending() {
        if (surface != null && surface.typingOwed()) {
            surface.whenTyped(this::savePending);                  // the words typed a moment ago are saved with the rest
            return;
        }
        if (shown == null) {
            statusLine.setText("Choose a document first.");
            return;
        }
        PublicId hostAnchor = shown.anchor();
        List<PublicId> pending = members.values().stream().filter(Loaded::pending).map(l -> l.document().anchor()).toList();
        if (pending.isEmpty()) {
            statusLine.setText("Nothing to save: no edit of this document is pending in Komet.");
            return;
        }
        pendingBar.setDisable(true);
        dev.ikm.tinkar.terms.ConceptFacade person = dev.ikm.tinkar.terms.EntityProxy.Concept.make(editCoordinate().getAuthorNidForChanges());
        boolean lineBreaks = DocumentLineBreaks.onSave();
        EditCoordinateRecord edit = editCoordinate();
        ViewCalculator view = view();
        CompletableFuture.supplyAsync(() -> {
            List<String> said = new ArrayList<>();
            List<DocumentLineBreaks.Outcome> formed = new ArrayList<>();
            for (PublicId anchor : pending) {
                if (lineBreaks) {
                    // each file Save writes is put in the form first, and no other file (KEC, 2026-12-08)
                    formed.add(DocumentLineBreaks.apply(anchor, view, edit));
                }
                if (SharedDocuments.keptHereOnly(anchor)) {
                    said.add(DocumentFiles.saveHere(anchor).report());     // no file: the save is a version here
                    continue;
                }
                Optional<Path> root = DocumentFiles.rootOf(anchor);
                Optional<String> path = GitDocumentMaterializer.recordedPath(anchor);
                said.add(root.isEmpty() ? new DocumentFiles.Saved(DocumentFiles.Outcome.NOTHING, null).report()
                        : uncheck(() -> DocumentFiles.save(anchor, root.get())).report());
                // a save in a folder without git that gave the file a document ID: the document is read again under it (decision 5)
                if (root.isPresent() && path.isPresent() && GitRepo.findRoot(root.get()).isEmpty()
                        && !uncheck(() -> DocumentIdentity.readAgain(anchor, root.get(), path.get(), person)).equals(anchor)) {
                    said.add(DocumentIdentity.KNOWN_BY_IT);
                }
            }
            if (formed.stream().anyMatch(f -> f.changed() > 0 || f.refusal().isPresent())) {
                said.add(DocumentLineBreaks.savedReport(formed));
            }
            return String.join(" ", said);
        }).whenComplete((report, failure) -> Platform.runLater(() -> {
            pendingBar.setDisable(false);
            open(hostAnchor, failure != null ? "Could not save: " + (failure.getCause() != null ? failure.getCause() : failure).getMessage()
                    : report, null);
        }));
    }

    private Window window() {
        return host.getScene() == null ? null : host.getScene().getWindow();
    }

    @Override
    protected void subCardSave() {
        if (documentArea != null) {
            documentArea.saveSettings();             // the print settings live on the area's own node
        }
    }

    @Override
    public void knowledgeLayoutUnbind() {
        if (surface != null) {
            surface.saveTypedAtOnce();                             // words typed a moment before the card closes are saved, not lost
        }
        super.knowledgeLayoutUnbind();
        if (documentArea != null) {
            documentArea.knowledgeLayoutUnbind();    // collapses a promoted paged preview, tears the area down
        }
    }

    private void syncPreferences() {
        try {
            preferences().sync();
        } catch (Exception e) {
            LOG.warn("Could not sync the IKE Document card preferences", e);
        }
    }

    // ── factories ─────────────────────────────────────────────────────────────

    /** Journal "+" menu entry; {@link java.util.ServiceLoader} instantiates it via the no-arg constructor. */
    public static final class Factory implements KlCardProvider {

        /** Public no-arg constructor required by {@link java.util.ServiceLoader}. */
        public Factory() {
        }

        @Override
        public String cardName() {
            return CARD_NAME;
        }

        @Override
        public AbstractHostCard createCard(KometPreferences windowPreferences, UUID journalTopic) {
            KlPreferencesFactory cardPreferencesFactory = KlPreferencesFactory.create(windowPreferences, StampedDocumentCard.class);
            StampedDocumentCard card = new CardFactory().create(cardPreferencesFactory);
            card.setJournalTopic(journalTopic);
            return card;
        }

        @Override
        public AbstractHostCard restoreCard(KometPreferences windowPreferences) {
            KometPreferences cardNode = windowPreferences.node(StampedDocumentCard.class.getSimpleName());
            StampedDocumentCard card = new CardFactory().restore(cardNode);
            card.revert();
            return card;
        }
    }

    /** Blueprint factory building the card shell (the {@code KlArea.Factory} the base needs). */
    private static final class CardFactory implements CardBlueprint.Factory<StampedDocumentCard> {
        @Override
        public StampedDocumentCard restore(KometPreferences preferences) {
            // before the card reads them: a card saved while it lived in komet-claude-plugin keeps its choices
            RenamedPreferenceKeys.migrateCard(preferences);
            return new StampedDocumentCard(preferences);
        }

        @Override
        public StampedDocumentCard create(KlPreferencesFactory preferencesFactory, AreaGridSettings areaGridSettings) {
            StampedDocumentCard card = new StampedDocumentCard(preferencesFactory, this);
            card.setAreaLayout(areaGridSettings.with(this.getClass()));
            return card;
        }
    }
}
