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

import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import network.ike.komet.document.surface.print.settings.MarginPreset;
import network.ike.komet.document.surface.print.settings.PageNumberPlacement;
import network.ike.komet.document.surface.print.settings.PrintSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The Page layout view's pages, stacked in one continuous vertical scroll like a PDF viewer's
 * (KEC, 2026-10-20: a stepper through pages is the HTML pagination approach, a strongly
 * discouraged anti-pattern for Komet). Every page is a white sheet of the print settings' size
 * at a point per pixel, with a gap between sheets and the running head and folio drawn in the
 * margins as Typst draws them, the folio as the content names it for the page; the sheets' content — the surface's line areas at the layout
 * oracle's baselines, and the marginalia beside them — is asked for only for the sheets near the
 * viewport, where the content builds it on first asking, and dropped from the sheet again once
 * it is far from it, so a long document costs as much as the few pages in view plus the pages
 * once passed. The page under the reader's eye is a property the card's footer shows;
 * a jump to a page scrolls.
 *
 * <p>The sheets stand one to a row, or two to a row as a book lies open ({@link #setTwoAcross}):
 * the first page alone on the right, then each even page on the left with the odd page after it
 * on the right. A pair wider than its room is drawn smaller to fit, down to
 * {@link #LEAST_ZOOM}; it is never drawn larger than a point per pixel.
 */
public final class PageStackView extends ScrollPane {

    /** The gap between sheets, in points. */
    static final double GAP = 18;
    /** The gap between the two sheets of a pair, in points: a book's pages meet at its spine. */
    static final double SPINE = 2;
    /** The least a pair of sheets is drawn at to fit its room; in less room than that the stack scrolls sideways. */
    static final double LEAST_ZOOM = 0.5;
    /** How many rows of sheets beyond the visible ones are kept built on either side. */
    private static final int KEEP = 2;

    /**
     * One line area placed on a page: the node, its left edge and baseline on the page, its size,
     * and the horizontal scale that fits a line JavaFX lays a hair wider than Typst did into
     * Typst's measure (1 for none).
     */
    public record Placed(Node node, double x, double baseline, double ascent, double width, double height, boolean clip, double scaleX) {

        Placed(Node node, double x, double baseline, double ascent, double width, double height, boolean clip) {
            this(node, x, baseline, ascent, width, height, clip, 1);
        }
    }

    /** One marginal node placed on a page beside a block's first line. */
    record Mark(Node node, double baseline, double ascent) { }

    /**
     * One line's place on a page without its node: the unit and the line of it, and its top edge
     * on the page. The stack finds and restores the reader's place by places, so a page far from
     * the viewport never has to build its lines to be looked at.
     */
    record Place(int unit, int lineOfUnit, double top) { }

    /** Where the reader is: a unit and the line of it at the viewport's top, and that line's offset from the top. */
    record Anchor(int unit, int lineOfUnit, double offset) { }

    /** What the sheets show. */
    interface Content {

        /** @return the page count, at least 1 */
        int pageCount();

        /**
         * The line areas on a page, in order. The content builds them when first asked, so the
         * stack asks only for the pages it is about to show.
         */
        List<Placed> lines(int page);

        /** @return every line's place on a page, in order, which costs no building */
        List<Place> places(int page);

        /** Told once a page's lines stand laid out in their sheet, for what must follow their first layout. */
        default void built(int page) {
        }

        /**
         * What stands behind a page's lines, such as a listing's tint.
         *
         * @param page the page
         * @return the nodes, in the order they stack
         */
        default List<Placed> backdrops(int page) {
            return List.of();
        }

        /** @return the marginalia on a page */
        List<Mark> marginalia(int page);

        /** @return the section the running head names on a page, blank for none */
        String section(int page);

        /**
         * The folio a page prints: its number as the printed document shows it, which in a
         * document with front matter is lowercase roman before the body and starts again at 1
         * in the body ({@link network.ike.komet.document.print.Folios}).
         *
         * @param page the 0-based page
         * @return the folio; blank for a page that shows none, such as a title page
         */
        default String folio(int page) {
            return Integer.toString(page + 1);
        }

        /**
         * Whether a page carries the running head: not one that opens something, the title's page
         * or a chapter's first ({@link network.ike.komet.document.print.RunningHeads}). On such a
         * page a folio set in the head drops to the foot.
         *
         * @param page the 0-based page
         * @return whether the head is drawn
         */
        default boolean runningHead(int page) {
            return true;
        }
    }

    private final PrintSettings settings;
    private final double pageWidth;
    private final double pageHeight;
    private final String runningHead;
    private final VBox stack = new VBox(GAP);
    /** The stack as it is drawn: in a group, so the scroll pane scrolls the stack's drawn size. */
    private final StackPane ground = new StackPane(new Group(stack));
    private boolean twoAcross;
    /** What the stack is drawn at: 1, or less for a pair of sheets wider than its room. */
    private double zoom = 1;
    private final List<Pane> sheets = new ArrayList<>();
    private final List<Boolean> built = new ArrayList<>();
    private final ReadOnlyIntegerWrapper currentPage = new ReadOnlyIntegerWrapper(0);
    private Content content;

    /**
     * @param settings    the print settings: margins, furniture
     * @param pageWidth   the page width in points
     * @param pageHeight  the page height in points
     * @param runningHead the document's running head
     */
    PageStackView(PrintSettings settings, double pageWidth, double pageHeight, String runningHead) {
        this.settings = settings;
        this.pageWidth = pageWidth;
        this.pageHeight = pageHeight;
        this.runningHead = runningHead == null ? "" : runningHead;
        setId("stampedDocumentPageStack");
        getStyleClass().add("stamped-page-stack");
        stack.setAlignment(Pos.TOP_CENTER);
        stack.setPadding(new Insets(GAP, GAP, GAP, GAP));
        stack.setFillWidth(false);
        ground.setAlignment(Pos.TOP_CENTER);
        setContent(ground);
        setFitToWidth(true);
        setPannable(false);
        setHbarPolicy(ScrollBarPolicy.AS_NEEDED);
        setVbarPolicy(ScrollBarPolicy.ALWAYS);                    // as the Source and Reading views have it: the card keeps one height
        vvalueProperty().addListener((obs, was, is) -> viewportMoved());
        viewportBoundsProperty().addListener((obs, was, is) -> {
            fit();
            viewportMoved();
        });
    }

    /**
     * Stands the sheets two to a row, as a book lies open, or one to a row. The reader stays at the
     * line they were at.
     *
     * @param two whether the sheets stand two to a row
     */
    void setTwoAcross(boolean two) {
        if (two == twoAcross) {
            return;
        }
        Optional<Anchor> place = anchor();
        twoAcross = two;
        if (content != null) {
            arrange();
            fit();
            place.ifPresent(this::restore);
            viewportMoved();
        }
    }

    /** @return whether the sheets stand two to a row */
    boolean isTwoAcross() {
        return twoAcross;
    }

    /** @return what the stack is drawn at: 1 for a point per pixel, less for a pair drawn smaller to fit its room */
    double zoom() {
        return zoom;
    }

    /**
     * The page that stands beside a page in its row.
     *
     * @param page the 0-based page
     * @return the other page of its pair; none for a page alone in its row
     */
    OptionalInt facing(int page) {
        if (!twoAcross || page <= 0 || page >= sheets.size()) {
            return OptionalInt.empty();
        }
        int other = page % 2 == 1 ? page + 1 : page - 1;
        return other < sheets.size() ? OptionalInt.of(other) : OptionalInt.empty();
    }

    /** Shows content: rebuilds the sheets, keeping the scroll position's page where it still exists. */
    void show(Content content) {
        this.content = content;
        sheets.clear();
        built.clear();
        for (int p = 0; p < content.pageCount(); p++) {
            Pane sheet = new Pane();
            sheet.setId("stampedDocumentPage" + (p + 1));
            sheet.getStyleClass().add("stamped-page");
            sheet.setMinSize(pageWidth, pageHeight);
            sheet.setPrefSize(pageWidth, pageHeight);
            sheet.setMaxSize(pageWidth, pageHeight);
            sheet.setClip(new Rectangle(pageWidth, pageHeight));
            sheets.add(sheet);
            built.add(false);
        }
        arrange();
        fit();
        viewportMoved();
    }

    /** Stands the sheets in the stack: one to a row, or two, the first page alone on the right. */
    private void arrange() {
        for (Node row : stack.getChildren()) {
            if (row instanceof HBox pair) {
                pair.getChildren().clear();                       // a sheet has one parent: it leaves its old row first
            }
        }
        stack.getChildren().clear();
        if (!twoAcross) {
            stack.getChildren().addAll(sheets);
            return;
        }
        for (int row = 0; row <= rowOf(sheets.size() - 1); row++) {
            int right = 2 * row;
            HBox pair = new HBox(SPINE, side(right - 1), side(right));
            pair.getStyleClass().add("stamped-page-pair");
            stack.getChildren().add(pair);
        }
    }

    /** A sheet, or where a sheet would be: a row keeps its two places, so a page alone stands on its own side. */
    private Node side(int page) {
        if (page >= 0 && page < sheets.size()) {
            return sheets.get(page);
        }
        Region none = new Region();
        none.setMinSize(pageWidth, pageHeight);
        none.setPrefSize(pageWidth, pageHeight);
        none.setMaxSize(pageWidth, pageHeight);
        return none;
    }

    /** Draws a pair of sheets as large as its room allows, and never larger than a point per pixel. */
    private void fit() {
        double room = getViewportBounds().getWidth();
        double across = 2 * pageWidth + SPINE + 2 * GAP;
        double wanted = twoAcross && room > 0 && across > room ? Math.max(LEAST_ZOOM, room / across) : 1;
        if (wanted == zoom) {
            return;
        }
        Optional<Anchor> place = anchor();
        zoom = wanted;
        stack.getTransforms().clear();
        if (zoom != 1) {
            stack.getTransforms().add(new Scale(zoom, zoom, 0, 0));
        }
        place.ifPresent(this::restore);
    }

    /** @return the 0-based page under the reader's eye: the one at the upper third of the viewport */
    ReadOnlyIntegerProperty currentPageProperty() {
        return currentPage.getReadOnlyProperty();
    }

    /** @return the page count shown */
    int pageCount() {
        return sheets.size();
    }

    /** @return whether a page's content is built (near the viewport) */
    boolean isBuilt(int page) {
        return page >= 0 && page < built.size() && built.get(page);
    }

    /** Scrolls so a page's top edge sits at the viewport's top. */
    void scrollToPage(int page) {
        scrollTo(Math.clamp(page, 0, Math.max(0, sheets.size() - 1)), 0, 0);
    }

    /**
     * Scrolls so a point on a page sits at an offset from the viewport's top.
     *
     * @param page   the 0-based page
     * @param y      the point's distance from the page's top edge
     * @param offset where it lands in the viewport, from the top, in the page's own points
     */
    void scrollTo(int page, double y, double offset) {
        if (sheets.isEmpty()) {
            return;
        }
        layout();
        double target = (sheetTop(page) + y - offset) * zoom;
        double scrollable = stack.getHeight() * zoom - getViewportBounds().getHeight();
        setVvalue(scrollable <= 0 ? 0 : Math.clamp(target / scrollable, 0, 1));
        viewportMoved();
    }

    /** @return the reader's place: the first line at or below the viewport's top, and its offset from it */
    Optional<Anchor> anchor() {
        if (content == null || sheets.isEmpty()) {
            return Optional.empty();
        }
        double top = viewportTop();
        for (int p = firstOfRow(Math.max(0, rowAt(top))); p < sheets.size(); p++) {
            double sheetTop = sheetTop(p);
            for (Place place : content.places(p)) {
                double lineTop = sheetTop + place.top();
                if (lineTop >= top - 1) {
                    return Optional.of(new Anchor(place.unit(), place.lineOfUnit(), lineTop - top));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The line whose row holds a height in the viewport: on the page at that height (with two
     * pages to a row, the left one, which is read first), the last line whose top is at or above
     * it, else the page's first line; on a page that draws no line, the next line laid.
     *
     * @param height 0 the viewport's top edge, 1 its bottom
     * @return the line, its offset being its top's distance below the viewport's top in the
     *         pages' own points; empty before the stack is laid out
     */
    Optional<Anchor> anchorAt(double height) {
        double room = getViewportBounds().getHeight() / zoom;
        if (content == null || sheets.isEmpty() || room <= 0) {
            return Optional.empty();
        }
        double top = viewportTop();
        double y = top + height * room;
        int page = Math.min(sheets.size() - 1, firstOfRow(Math.clamp(rowAt(y), 0, rowOf(sheets.size() - 1))));
        double sheetTop = sheetTop(page);
        Anchor found = null;
        for (Place place : content.places(page)) {
            double lineTop = sheetTop + place.top();
            if (found != null && lineTop > y) {
                break;
            }
            found = new Anchor(place.unit(), place.lineOfUnit(), lineTop - top);
        }
        for (int p = page + 1; found == null && p < sheets.size(); p++) {
            List<Place> places = content.places(p);
            if (!places.isEmpty()) {
                found = new Anchor(places.getFirst().unit(), places.getFirst().lineOfUnit(), sheetTop(p) + places.getFirst().top() - top);
            }
        }
        return Optional.ofNullable(found);
    }

    /**
     * How far down the viewport a line stands.
     *
     * @param anchor a line, as {@link #anchorAt} found it
     * @return 0 at the viewport's top edge and 1 at its bottom
     */
    double heightOf(Anchor anchor) {
        double room = getViewportBounds().getHeight() / zoom;
        return room <= 0 ? Double.NaN : anchor.offset() / room;
    }

    /**
     * How far down the viewport a unit's line stands.
     *
     * @param unit       the unit
     * @param lineOfUnit which line of it
     * @return 0 at the viewport's top edge, 1 at its bottom, beyond that range out of view; NaN when no page holds it
     */
    double heightOf(int unit, int lineOfUnit) {
        double room = getViewportBounds().getHeight() / zoom;
        if (content == null || room <= 0) {
            return Double.NaN;
        }
        double top = viewportTop();
        for (int p = 0; p < sheets.size(); p++) {
            for (Place place : content.places(p)) {
                if (place.unit() == unit && place.lineOfUnit() == lineOfUnit) {
                    return (sheetTop(p) + place.top() - top) / room;
                }
            }
        }
        return Double.NaN;
    }

    /**
     * Where a unit's line is drawn, in the scene: at the page's text column and the line's top,
     * as tall as the line is to the next line on the page.
     *
     * @param unit       the unit
     * @param lineOfUnit which line of it
     * @param left       the text column's left edge on the page, in the page's points
     * @return the bounds; empty when no page holds the line
     */
    Optional<javafx.geometry.Bounds> lineInScene(int unit, int lineOfUnit, double left) {
        if (content == null) {
            return Optional.empty();
        }
        for (int p = 0; p < sheets.size(); p++) {
            List<Place> places = content.places(p);
            for (int i = 0; i < places.size(); i++) {
                Place place = places.get(i);
                if (place.unit() == unit && place.lineOfUnit() == lineOfUnit) {
                    double next = i + 1 < places.size() ? places.get(i + 1).top() : place.top() + 14;
                    double tall = Math.clamp(next - place.top(), 8, 28);
                    Node sheet = sheets.get(p);
                    return sheet.getScene() == null ? Optional.empty()
                            : Optional.of(sheet.localToScene(new javafx.geometry.BoundingBox(left, place.top(), 1, tall)));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Scrolls so a unit's line stands at a height in the viewport: how the pages put the line a
     * reader was looking at in another view where it stood there.
     *
     * @param unit       the unit
     * @param lineOfUnit which line of it; the unit's first line stands in when it has no such line
     * @param height     0 the viewport's top edge, 1 its bottom
     */
    void placeLine(int unit, int lineOfUnit, double height) {
        double room = getViewportBounds().getHeight() / zoom;
        restore(new Anchor(unit, lineOfUnit, Math.max(0, height) * room));
    }

    /** Scrolls so the anchored line is where it was; the unit's first line stands in when the line count changed. */
    void restore(Anchor anchor) {
        if (content == null || anchor == null) {
            return;
        }
        Place fallback = null;
        int fallbackPage = -1;
        for (int p = 0; p < sheets.size(); p++) {
            for (Place place : content.places(p)) {
                if (place.unit() != anchor.unit()) {
                    continue;
                }
                if (place.lineOfUnit() == anchor.lineOfUnit()) {
                    scrollTo(p, place.top(), anchor.offset());
                    return;
                }
                if (fallback == null) {
                    fallback = place;
                    fallbackPage = p;
                }
            }
        }
        if (fallback != null) {
            scrollTo(fallbackPage, fallback.top(), anchor.offset());
        }
    }

    // ── sheets ────────────────────────────────────────────────────────────────

    /** @return the row a page stands in: its own, or with two to a row the first page's and then a row to each pair */
    private int rowOf(int page) {
        return twoAcross ? (page + 1) / 2 : page;
    }

    /** @return the first page of a row */
    private int firstOfRow(int row) {
        return twoAcross ? Math.max(0, 2 * row - 1) : row;
    }

    private double sheetTop(int page) {
        return stack.getPadding().getTop() + rowOf(page) * (pageHeight + GAP);
    }

    private int rowAt(double y) {
        return (int) Math.floor((y - stack.getPadding().getTop()) / (pageHeight + GAP));
    }

    /** @return the viewport's top edge, in the stack's own points whatever it is drawn at */
    private double viewportTop() {
        double scrollable = Math.max(0, stack.getHeight() * zoom - getViewportBounds().getHeight());
        return getVvalue() * scrollable / zoom;
    }

    /** Builds the sheets near the viewport, drops the far ones, and names the page under the eye. */
    private void viewportMoved() {
        if (content == null || sheets.isEmpty()) {
            return;
        }
        double top = viewportTop();
        double height = Math.max(1, getViewportBounds().getHeight() / zoom);
        int rows = rowOf(sheets.size() - 1);
        int first = Math.clamp(rowAt(top), 0, rows);
        int last = Math.clamp(rowAt(top + height), 0, rows);
        for (int p = 0; p < sheets.size(); p++) {
            boolean near = rowOf(p) >= first - KEEP && rowOf(p) <= last + KEEP;
            if (near && !built.get(p)) {
                build(p);
            } else if (!near && built.get(p)) {
                sheets.get(p).getChildren().clear();
                built.set(p, false);
            }
        }
        int eye = firstOfRow(Math.clamp(rowAt(top + height / 3), 0, rows));
        if (eye != currentPage.get()) {
            currentPage.set(eye);
        }
    }

    private void build(int page) {
        Pane sheet = sheets.get(page);
        sheet.getChildren().clear();
        furnish(sheet, page);
        MarginPreset m = settings.margins();
        for (Placed placed : content.backdrops(page)) {
            placed.node().setManaged(false);
            ((Region) placed.node()).resizeRelocate(placed.x(), placed.baseline() - placed.ascent(), placed.width(), placed.height());
            sheet.getChildren().add(placed.node());
        }
        for (Placed placed : content.lines(page)) {
            Node node = placed.node();
            node.setManaged(false);
            double top = placed.baseline() - placed.ascent();
            if (node instanceof Region region) {
                if (placed.clip()) {
                    // Tall enough for the line and the justify filler's line beneath it — a region shorter than its
                    // content grows a scroll bar, which narrows the measure and wraps the line's last word away —
                    // and clipped to the line alone.
                    region.resizeRelocate(placed.x(), top, placed.width(), placed.height() * 2);
                    region.setClip(new Rectangle(0, 0, placed.width(), placed.height()));
                } else {
                    region.resizeRelocate(placed.x(), top, placed.width(), placed.height());
                }
            } else {
                node.relocate(placed.x(), top);
            }
            if (placed.scaleX() < 1) {
                // Scaled about its left edge: the line keeps Typst's left and right edges, its glyphs a hair narrower.
                node.setScaleX(placed.scaleX());
                node.setTranslateX(-(1 - placed.scaleX()) * placed.width() / 2);
            }
            sheet.getChildren().add(node);
        }
        double marginLeft = pageWidth - m.right() + 6;
        double marginWidth = Math.max(0, m.right() - 10);
        for (Mark mark : content.marginalia(page)) {
            Node node = mark.node();
            node.setManaged(false);
            if (node instanceof Region region) {
                region.resizeRelocate(marginLeft, mark.baseline() - mark.ascent(), marginWidth, 16);
            } else {
                node.relocate(marginLeft, mark.baseline() - mark.ascent());
            }
            sheet.getChildren().add(node);
        }
        built.set(page, true);
        sheet.applyCss();
        sheet.layout();
        content.built(page);
    }

    /** The running head and folio in the margins, where Typst puts them: the head 30% of the top margin above the content, the folio 30% of the bottom margin below. */
    private void furnish(Pane sheet, int page) {
        MarginPreset m = settings.margins();
        double size = settings.theme().baseFontSize() * 0.8;
        double left = m.left();
        double width = pageWidth - m.left() - m.right();
        PageNumberPlacement numbers = settings.pageNumbers();
        // a page that opens something carries no head, and its folio, set in the head elsewhere, drops to the foot
        boolean opener = !content.runningHead(page);
        boolean head = settings.runningHead().shown() && !opener;
        boolean headFolio = numbers.inHeader() && !opener;
        String folio = content.folio(page);
        if (head || headFolio) {
            double bottom = m.top() * 0.7;
            double height = size * 1.4;
            if (head) {
                // The title at the left, cut to the room the section and the folio leave it, as the Typst writer's
                // header sets it: with the folio in the head the section follows the title, else it stands at the right.
                String section = content.section(page).isBlank() || content.section(page).equals(runningHead) ? "" : content.section(page);
                double gap = size * network.ike.komet.document.print.TypstWriter.HEAD_GAP;
                java.util.function.ToDoubleFunction<String> measure = text -> furnitureWidth(text, size);
                double taken = measure.applyAsDouble(section) + (headFolio ? measure.applyAsDouble(folio) + size : 0);
                String title = network.ike.komet.document.print.RunningHeads.fit(runningHead, width - taken - gap, measure);
                if (headFolio) {
                    String text = title.isEmpty() ? section : section.isEmpty() ? title : title + "    " + section;
                    Label label = furniture(text, size, Pos.CENTER_LEFT, left, bottom - height, width, height);
                    label.getStyleClass().add("stamped-page-running-head");
                    sheet.getChildren().add(label);
                } else if (title.isEmpty()) {
                    // a title with no room is left out: the section alone is the head, at the right where it always stands
                    Label label = furniture(section, size, Pos.CENTER_RIGHT, left, bottom - height, width, height);
                    label.getStyleClass().add("stamped-page-running-head");
                    sheet.getChildren().add(label);
                } else {
                    Label label = furniture(title, size, Pos.CENTER_LEFT, left, bottom - height, width, height);
                    label.getStyleClass().add("stamped-page-running-head");
                    sheet.getChildren().add(label);
                    if (!section.isEmpty()) {
                        Label right = furniture(section, size, Pos.CENTER_RIGHT, left, bottom - height, width, height);
                        right.getStyleClass().add("stamped-page-running-section");
                        sheet.getChildren().add(right);
                    }
                }
                Line rule = new Line(left, bottom + 1, left + width, bottom + 1);
                rule.setStroke(javafx.scene.paint.Color.rgb(170, 170, 170));
                rule.setStrokeWidth(0.4);
                sheet.getChildren().add(rule);
            }
            if (headFolio && !folio.isBlank()) {
                Label label = furniture(folio, size, Pos.CENTER_RIGHT, left, bottom - height, width, height);
                label.getStyleClass().add("stamped-page-folio");
                sheet.getChildren().add(label);
            }
        }
        boolean dropped = numbers.inHeader() && opener;
        if ((numbers.inFooter() || dropped) && !folio.isBlank()) {
            double top = pageHeight - m.bottom() + m.bottom() * 0.3;
            Pos at = dropped || numbers == PageNumberPlacement.FOOTER_CENTER ? Pos.CENTER : Pos.CENTER_RIGHT;
            Label label = furniture(folio, size, at, left, top, width, size * 1.4);
            label.getStyleClass().add("stamped-page-folio");
            sheet.getChildren().add(label);
        }
    }

    /** @return the width of a text as the furniture draws it */
    private static double furnitureWidth(String text, double size) {
        javafx.scene.text.Text measured = new javafx.scene.text.Text(text);
        measured.setFont(javafx.scene.text.Font.font(network.ike.komet.document.print.DocumentFonts.SERIF, size));
        return measured.getLayoutBounds().getWidth();
    }

    private static Label furniture(String text, double size, Pos alignment, double x, double y, double width, double height) {
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: #464646; -fx-font-size: " + size + "; -fx-font-family: '" + network.ike.komet.document.print.DocumentFonts.SERIF + "';");
        label.setAlignment(alignment);
        label.setWrapText(false);
        label.setManaged(false);
        label.resizeRelocate(x, y, width, height);
        return label;
    }
}
