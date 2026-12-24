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
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import design.knowledge.stamp.adoc.model.AnnotationKind;
import javafx.application.Platform;
import jfx.incubator.scene.control.richtext.RichTextArea;
import network.ike.komet.document.surface.BlockFactory;
import network.ike.komet.document.surface.DocumentSurface;
import network.ike.komet.document.surface.print.settings.PrintSettings;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.print.DocumentFonts;
import network.ike.komet.document.print.DocumentModel;
import network.ike.komet.document.print.GreedyFxOracle;
import network.ike.komet.document.print.LayoutOracle;
import network.ike.komet.document.print.StoredDocumentModel;
import network.ike.komet.document.print.TableCells;
import network.ike.komet.document.print.TypstCompiler;
import network.ike.komet.document.print.TypstOracle;
import network.ike.komet.document.print.TypstPdf;
import network.ike.komet.document.print.TypstWriter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A table taller than a page on the Stamped Document card's pages, from a stored document through
 * the units, both oracles and the page lines: every row is drawn, and its header at the top of
 * every page the table reaches, by either oracle. And a table in the Reading view, a grid of its
 * cells however its source lays its rows out.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PageTableIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    @TempDir
    Path root;

    @BeforeAll
    void setup() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        HeadlessFx.select();
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // Started by another test class in this JVM.
        } catch (RuntimeException | Error noToolkit) {
            Assumptions.abort("no JavaFX toolkit here: " + noToolkit.getMessage());
        }
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute();
        DocumentFonts.loadForJavaFx();
    }

    @AfterAll
    void teardown() {
        PrimitiveData.stop();
    }

    private static String document(int rows) {
        StringBuilder text = new StringBuilder("""
                :topic-id: page-table
                = Page Table

                A paragraph before the table.

                .Rows
                [cols="1,3", options="header"]
                |===
                | Name | Value

                """);
        for (int r = 0; r < rows; r++) {
            text.append("| Name ").append(r).append("\n| The value of row ").append(r).append(".\n\n");
        }
        return text.append("|===\n\nA paragraph after it.\n").toString();
    }

    @Test
    void thePagesDrawEveryRowAndTheHeaderOnEachPage() throws Exception {
        StoredDocument document = stored("page-table", document(70));

        DocumentSurfaceView surface = onFx(() -> {
            DocumentSurfaceView view = new DocumentSurfaceView(host(), new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
            view.show(DocumentAssembly.single(document, "page-table.adoc"));
            return view;
        });
        PrintSettings settings = PrintSettings.DEFAULT;
        List<LayoutOracle.Unit> units = onFx(() -> surface.pageUnits(settings.theme()));
        List<LayoutOracle.Unit> rows = units.stream().filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW).toList();
        assertEquals(71, rows.size());
        assertTrue(rows.getFirst().bold(), "the header is told by its weight, and no other row: " + rows.getFirst());
        assertTrue(rows.stream().skip(1).noneMatch(LayoutOracle.Unit::bold));

        LayoutOracle.Geometry geometry = new LayoutOracle.Geometry(612, 792, 72, 72, 468, 648);
        GreedyFxOracle greedy = onFx(() -> new GreedyFxOracle(DocumentFonts.SERIF, DocumentFonts.MONO));
        checkPages(surface, units, onFx(() -> greedy.layout(units, geometry)), rows, geometry);

        Assumptions.assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        DocumentModel model = StoredDocumentModel.of(document);
        Path folder = Files.createDirectories(root.resolve("typst"));
        Path source = folder.resolve("page-table.typ");
        Files.writeString(source, TypstWriter.write(model, TypstPdf.setup(settings), TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);
        LayoutOracle.Layout typst = new TypstOracle(folder, source, DocumentFonts.extractTo(folder.resolve("fonts")),
                (text, unit, mono, bold, italic) -> supplyOnFx(() -> greedy.width(text, unit, mono, bold, italic))).layout(units, geometry);
        assertEquals(List.of(), typst.notes());
        checkPages(surface, units, typst, rows, geometry);
    }

    /** Every text a table row on a page draws, cell by cell. */
    private static List<String> cellTexts(javafx.scene.Node row) {
        List<String> texts = new ArrayList<>();
        for (javafx.scene.Node cell : ((javafx.scene.layout.Region) row).getChildrenUnmodifiable()) {
            if (cell instanceof RichTextArea line) {
                texts.add(line.getModel().getPlainText(0));       // a row drawn from the layout's lines: each line a text of the row
            } else if (cell instanceof javafx.scene.layout.Pane pane) {
                pane.getChildren().stream().filter(RichTextArea.class::isInstance).map(RichTextArea.class::cast)
                        .forEach(text -> texts.add(text.getModel().getPlainText(0)));
            }
        }
        return texts;
    }

    @Test
    void aNoteInACellCarriesTheDocumentsNumberAndAHeadersNoteIsGivenOnce() throws Exception {
        // the notes are written as the regulatory book writes them: a passthrough that its style sheet makes a footnote in print
        StringBuilder text = new StringBuilder("""
                :topic-id: page-table-notes
                = Page Table Notes
                :fn: pass:[<sup class="mark">†</sup><span class="note">]
                :fnend: pass:[</span>]

                ++++
                <style>
                @media print {
                  sup.mark { display: none; }
                  span.note { float: footnote; }
                }
                </style>
                ++++

                A paragraph before the table.{fn}The first note.{fnend}

                .Rows
                [cols="1,3", options="header"]
                |===
                | Name | Value{fn}In dollars.{fnend}

                """);
        for (int r = 0; r < 70; r++) {
            text.append("| Name ").append(r).append("\n| The value of row ").append(r).append(r == 1 ? ".{fn}Our estimate.{fnend}" : ".").append("\n\n");
        }
        text.append("|===\n\nA paragraph after it.{fn}The last note.{fnend}\n");
        StoredDocument document = stored("page-table-notes", text.toString());

        DocumentSurfaceView surface = onFx(() -> {
            DocumentSurfaceView view = new DocumentSurfaceView(host(), new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
            view.show(DocumentAssembly.single(document, "page-table-notes.adoc"));
            return view;
        });
        PrintSettings settings = PrintSettings.DEFAULT;
        List<LayoutOracle.Unit> units = onFx(() -> surface.pageUnits(settings.theme()));
        List<LayoutOracle.Unit> notes = units.stream().filter(u -> u.kind() == LayoutOracle.Kind.FOOTNOTE).toList();
        assertEquals(List.of("¹The first note.", "²In dollars.", "³Our estimate.", "⁴The last note."), notes.stream().map(LayoutOracle.Unit::text).toList(),
                "each note once, numbered through the document");
        List<LayoutOracle.Unit> rows = units.stream().filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW).toList();
        assertEquals("Name" + TableCells.BAR + "Value²", rows.getFirst().text());
        List<LayoutOracle.Unit> model = network.ike.komet.document.print.ModelUnits.of(StoredDocumentModel.of(document), 11);
        assertEquals(units.stream().filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW || u.kind() == LayoutOracle.Kind.FOOTNOTE).map(LayoutOracle.Unit::text).toList(),
                model.stream().filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW || u.kind() == LayoutOracle.Kind.FOOTNOTE).map(LayoutOracle.Unit::text).toList(),
                "the pages' rows and notes are the print model's");

        Assumptions.assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        LayoutOracle.Geometry geometry = new LayoutOracle.Geometry(612, 792, 72, 72, 468, 648);
        GreedyFxOracle greedy = onFx(() -> new GreedyFxOracle(DocumentFonts.SERIF, DocumentFonts.MONO));
        Path folder = Files.createDirectories(root.resolve("typst-notes"));
        Path source = folder.resolve("page-table-notes.typ");
        Files.writeString(source, TypstWriter.write(StoredDocumentModel.of(document), TypstPdf.setup(settings), TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);
        LayoutOracle.Layout typst = new TypstOracle(folder, source, DocumentFonts.extractTo(folder.resolve("fonts")),
                (words, unit, mono, bold, italic) -> supplyOnFx(() -> greedy.width(words, unit, mono, bold, italic))).layout(units, geometry);
        assertEquals(List.of(), typst.notes());
        assertTrue(typst.pages() > 2, "the table runs over pages, its header set again on each");
        int headerPage = typst.ofUnit(rows.getFirst().index()).getFirst().page();
        assertEquals(List.of(headerPage), typst.ofUnit(notes.get(1).index()).stream().map(LayoutOracle.Line::page).distinct().toList(),
                "the header's note stands once, at the foot of the page its row first stands on");
        assertEquals(headerPage, typst.ofUnit(notes.get(2).index()).getFirst().page());
        assertTrue(typst.ofUnit(notes.get(3).index()).getFirst().page() > headerPage);

        onFx(() -> {
            surface.layoutLines(typst, units);
            return null;
        });
        for (int page = headerPage; page <= headerPage + 1; page++) {
            int on = page;
            List<PageStackView.Placed> placed = onFx(() -> surface.linesOn(on, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight()));
            List<List<String>> drawn = onFx(() -> placed.stream().filter(p -> p.node() instanceof network.ike.komet.document.print.PageTableRow)
                    .map(p -> cellTexts(p.node())).toList());
            assertTrue(drawn.contains(List.of("Name", "Value²")), "the header on page " + page + " carries the note's own number: " + drawn);
            if (page == headerPage) {
                assertTrue(drawn.contains(List.of("Name 1", "The value of row 1.³")), "and so does a cell of the body: " + drawn);
            }
        }
    }

    @Test
    void aColumnTooNarrowForItsLongestWordIsWidenedForThePagesAndThePdfAlikeAndACellSpansItsColumns() throws Exception {
        StoredDocument document = stored("page-fit", """
                :topic-id: page-fit
                = Page Fit

                .Defaults
                [cols="3,1,3", options="header"]
                |===
                | Quantity | Default | Basis
                3+| *The instruments*
                | Chemical characterization with toxicological assessment | 70% sensitivity, 85% specificity | Against clinically meaningful effects
                | Postmarket signal | year 2, with probability 90% | Complaints, registries
                |===
                """);
        DocumentAssembly assembly = DocumentAssembly.single(document, "page-fit.adoc");
        PrintSettings settings = PrintSettings.DEFAULT;
        DocumentSurfaceView surface = onFx(() -> {
            DocumentSurfaceView view = new DocumentSurfaceView(host(), new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
            view.show(assembly);
            view.printOn(settings.theme(), 468);
            return view;
        });
        List<LayoutOracle.Unit> rows = onFx(() -> surface.pageUnits(settings.theme())).stream()
                .filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW).toList();
        List<Integer> fitted = rows.getFirst().columns();
        assertEquals(46800, fitted.stream().mapToInt(Integer::intValue).sum(), "the columns share the measure, in hundredths of a point: " + fitted);
        assertTrue(fitted.get(1) > 46800 / 7, "the narrow column is wider than its seventh, to hold 'sensitivity,' whole: " + fitted);
        assertTrue(fitted.get(0) < 46800 * 3 / 7 && fitted.get(2) < 46800 * 3 / 7, "the two beside it give up the room: " + fitted);
        assertEquals("The instruments", rows.get(1).text());
        assertEquals(List.of(46800), rows.get(1).columns(), "a cell over every column is as wide as the table");
        assertEquals(fitted, rows.get(2).columns());

        DocumentModel.Table table = onFx(() -> StoredDocumentModel.of(assembly, surface.printing())).blocks().stream()
                .filter(DocumentModel.Table.class::isInstance).map(DocumentModel.Table.class::cast).findFirst().orElseThrow();
        assertEquals(fitted, table.widths(), "the PDF is set in the widths the pages are");
        assertEquals(List.of(3), table.spansOf(1));

        // drawn from the greedy layout's lines: no cell wraps its own text
        LayoutOracle.Geometry geometry = new LayoutOracle.Geometry(612, 792, 72, 72, 468, 648);
        GreedyFxOracle greedy = onFx(() -> new GreedyFxOracle(DocumentFonts.SERIF, DocumentFonts.MONO));
        List<LayoutOracle.Unit> units = onFx(() -> surface.pageUnits(settings.theme()));
        LayoutOracle.Layout layout = onFx(() -> greedy.layout(units, geometry));
        assertTrue(layout.cellsOf(rows.get(2).index()).size() > 3, "the layout says where each cell's lines are: " + layout.cellsOf(rows.get(2).index()));
        onFx(() -> {
            surface.layoutLines(layout, units);
            return null;
        });
        List<PageStackView.Placed> placed = onFx(() -> surface.linesOn(0, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight()));
        List<List<String>> drawn = onFx(() -> placed.stream().filter(p -> p.node() instanceof network.ike.komet.document.print.PageTableRow)
                .map(p -> cellTexts(p.node())).toList());
        assertTrue(drawn.contains(List.of("The instruments")), "the spanning row: " + drawn);
        List<String> wide = drawn.stream().filter(row -> row.contains("Postmarket signal")).findFirst().orElseThrow();
        assertTrue(wide.stream().noneMatch(line -> line.contains("probabilit") && !line.contains("probability")), "no word is cut between two letters: " + wide);
        assertEquals(layout.cellsOf(rows.get(3).index()).size(), wide.size(), "a text for each line the layout gave the row's cells");
    }

    @Test
    void aCellOfParagraphsAndListsIsPrintedBlockByBlockOnThePageAndInThePdf() throws Exception {
        StoredDocument document = stored("page-blocks", """
                :topic-id: page-blocks
                = Page Blocks

                [cols="1,3", options="header"]
                |===
                | Question | Answer
                | Who should not take it?
                a|
                Do not take it if you:

                * are allergic to it
                * take any of these medicines, with or without food, at any time in the two weeks before your first dose of this medicine:
                ** a first medicine

                Ask your doctor first.
                | How is it taken?
                | Take one tablet a day.

                Take it with water.
                |===
                """);
        DocumentAssembly assembly = DocumentAssembly.single(document, "page-blocks.adoc");
        PrintSettings settings = PrintSettings.DEFAULT;
        DocumentSurfaceView surface = onFx(() -> {
            DocumentSurfaceView view = new DocumentSurfaceView(host(), new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
            view.show(assembly);
            view.printOn(settings.theme(), 468);
            return view;
        });
        List<LayoutOracle.Unit> units = onFx(() -> surface.pageUnits(settings.theme()));
        List<LayoutOracle.Unit> rows = units.stream().filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW).toList();
        String who = "Do not take it if you: • are allergic to it • take any of these medicines, with or without food, at any time in the two weeks before"
                + " your first dose of this medicine: ◦ a first medicine Ask your doctor first.";
        assertEquals("Who should not take it?" + TableCells.BAR + who, rows.get(1).text(), "the row is one text, a list's items led by their marks");
        DocumentModel model = onFx(() -> StoredDocumentModel.of(assembly, surface.printing()));
        DocumentModel.Table table = model.blocks().stream().filter(DocumentModel.Table.class::isInstance).map(DocumentModel.Table.class::cast).findFirst().orElseThrow();
        assertEquals(who, table.rows().get(1).get(1));
        assertEquals(List.of(0, who.indexOf("• are"), who.indexOf("• take"), who.indexOf("◦"), who.indexOf("Ask")),
                table.cutsOf(1, 1).stream().map(DocumentModel.Table.Cut::at).toList(), "the print model says where each block begins");
        assertEquals(List.of(), table.cutsOf(1, 0), "a cell of one block has no cut");
        assertEquals(List.of(0, "Take one tablet a day. ".length()), table.cutsOf(2, 1).stream().map(DocumentModel.Table.Cut::at).toList());

        Assumptions.assumeTrue(TypstCompiler.locate().isPresent(), "typst is not installed");
        LayoutOracle.Geometry geometry = new LayoutOracle.Geometry(612, 792, 72, 72, 468, 648);
        GreedyFxOracle greedy = onFx(() -> new GreedyFxOracle(DocumentFonts.SERIF, DocumentFonts.MONO));
        Path folder = Files.createDirectories(root.resolve("typst-blocks"));
        Path source = folder.resolve("page-blocks.typ");
        Files.writeString(source, TypstWriter.write(model, TypstPdf.setup(settings), TypstWriter.Labels.WORDS), StandardCharsets.UTF_8);
        LayoutOracle.Layout typst = new TypstOracle(folder, source, DocumentFonts.extractTo(folder.resolve("fonts")),
                (text, unit, mono, bold, italic) -> supplyOnFx(() -> greedy.width(text, unit, mono, bold, italic))).layout(units, geometry);
        assertEquals(List.of(), typst.notes());
        onFx(() -> {
            surface.layoutLines(typst, units);
            return null;
        });
        List<PageStackView.Placed> placed = onFx(() -> surface.linesOn(0, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight()));
        List<javafx.scene.Node> drawn = placed.stream().map(PageStackView.Placed::node).filter(network.ike.komet.document.print.PageTableRow.class::isInstance).toList();
        assertEquals(3, drawn.size(), "the header and two rows");
        // the row's second cell: its lines in the order the page sets them
        List<RichTextArea> lines = onFx(() -> {
            javafx.scene.layout.Region row = (javafx.scene.layout.Region) drawn.get(1);
            new javafx.scene.Scene(new javafx.scene.layout.StackPane(row), 468, 400);
            row.resize(468, row.prefHeight(468));
            row.layout();
            return row.getChildrenUnmodifiable().stream().filter(RichTextArea.class::isInstance).map(RichTextArea.class::cast)
                    .filter(text -> text.getLayoutX() > 468 / 4.0).sorted(java.util.Comparator.comparingDouble(javafx.scene.Node::getLayoutY)).toList();
        });
        List<String> texts = onFx(() -> lines.stream().map(text -> text.getModel().getPlainText(0).strip()).toList());
        assertEquals("Do not take it if you:", texts.get(0), "each block begins a line of its own: " + texts);
        assertEquals("• are allergic to it", texts.get(1));
        assertTrue(texts.get(2).startsWith("• take any of these medicines,"), texts.toString());
        int nested = texts.indexOf("◦ a first medicine");
        assertTrue(nested > 3, "the long item runs over lines: " + texts);
        assertEquals("Ask your doctor first.", texts.getLast());
        double edge = onFx(() -> lines.get(0).getLayoutX());
        assertEquals(edge, onFx(() -> lines.get(1).getLayoutX()), 0.01, "an item of the cell's list stands at the cell's inset");
        assertTrue(onFx(() -> lines.get(3).getLayoutX()) > edge + 4, "an item's later line begins under its text, past its mark");
        assertTrue(onFx(() -> lines.get(nested).getLayoutX()) > edge + 12, "an item of a list within a list stands further in");
        assertEquals(edge, onFx(() -> lines.getLast().getLayoutX()), 0.01);
        double pitch = onFx(() -> lines.get(3).getLayoutY() - lines.get(2).getLayoutY());
        assertTrue(onFx(() -> lines.get(1).getLayoutY() - lines.get(0).getLayoutY()) > pitch + 1, "the list stands off from the paragraph over it");
        assertTrue(onFx(() -> lines.getLast().getLayoutY() - lines.get(nested).getLayoutY()) > pitch + 1, "and the paragraph under it from the list");
    }

    @Test
    void thePagesReadARowAsThePrintModelDoesHoweverItsSourceIsLaidOut() throws Exception {
        StoredDocument document = stored("page-cells", """
                :topic-id: page-cells
                = Page Cells

                .Laid out every way
                [cols="1,3", options="header"]
                |===
                | Name | Value

                | One
                | A value that runs on
                over a second line.

                | Two | Same line | Three
                | Rows with no blank line between them.
                | Four | Case a| Five
                | Six |
                |===
                """);
        DocumentSurfaceView surface = onFx(() -> {
            DocumentSurfaceView view = new DocumentSurfaceView(host(), new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
            view.show(DocumentAssembly.single(document, "page-cells.adoc"));
            return view;
        });
        List<LayoutOracle.Unit> rows = onFx(() -> surface.pageUnits(PrintSettings.DEFAULT.theme())).stream()
                .filter(u -> u.kind() == LayoutOracle.Kind.TABLE_ROW).toList();
        DocumentModel.Table table = StoredDocumentModel.of(document).blocks().stream()
                .filter(DocumentModel.Table.class::isInstance).map(DocumentModel.Table.class::cast).findFirst().orElseThrow();
        assertEquals(List.of(List.of("Name", "Value"),
                List.of("One", "A value that runs on over a second line."),
                List.of("Two", "Same line"),
                List.of("Three", "Rows with no blank line between them."),
                List.of("Four", "Case"),
                List.of("Five", "Six")), table.rows());
        assertEquals(table.rows().stream().map(row -> String.join(TableCells.BAR, row)).toList(),
                rows.stream().map(LayoutOracle.Unit::text).toList());
        assertTrue(rows.stream().allMatch(row -> row.columns().equals(List.of(1, 3))), "every row knows its table's columns");
    }

    @Test
    void theReadingViewDrawsATableWrittenARowToALineAsAGridOfItsCells() throws Exception {
        // no blank line between rows: the source's one block of lines is four rows of four cells
        StoredDocument document = stored("reading-table", """
                :topic-id: reading-table
                = Reading Table

                .Two courses
                [cols="7,4,4,8", options="header"]
                |===
                | | None scanned | All scanned | Difference
                | Angiograms | 0 | 2,140 | 1,960 of them on patients with no reopening
                | Patients retreated | 0 | 180 |
                | Ruptures | 36 | 7 | 29 fewer
                |===
                """);
        DocumentSurface body = onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        List<javafx.scene.layout.GridPane> grids = onFx(() -> {
            new DocumentSurfaceView(host(), body).show(DocumentAssembly.single(document, "reading-table.adoc"));
            // block by block: a scroll pane with no skin yet has no children to look through
            List<javafx.scene.layout.GridPane> rows = new ArrayList<>();
            for (int b = 0; b < body.blockCount(); b++) {
                body.block(b).node().lookupAll(".doc-table-row").forEach(row -> rows.add((javafx.scene.layout.GridPane) row));
            }
            return rows;
        });
        List<List<String>> drawn = onFx(() -> grids.stream().map(grid -> grid.getChildren().stream()
                .filter(cell -> cell.getStyleClass().contains("doc-table-cell"))
                .map(cell -> ((javafx.scene.layout.Pane) cell).getChildren().stream().filter(RichTextArea.class::isInstance).map(RichTextArea.class::cast)
                        .map(text -> text.getModel().getPlainText(0)).findFirst().orElse(""))
                .toList()).toList());
        assertEquals(List.of(List.of("", "None scanned", "All scanned", "Difference"),
                List.of("Angiograms", "0", "2,140", "1,960 of them on patients with no reopening"),
                List.of("Patients retreated", "0", "180", ""),
                List.of("Ruptures", "36", "7", "29 fewer")), drawn);
        assertTrue(grids.stream().allMatch(grid -> grid.getColumnConstraints().size() == 4), "every row has the table's four columns");
        assertTrue(grids.getFirst().getStyleClass().contains("doc-table-header-row"), "the first row is the header");
        assertTrue(grids.stream().skip(1).noneMatch(grid -> grid.getStyleClass().contains("doc-table-header-row")));
        assertTrue(grids.getLast().getStyleClass().contains("doc-table-last-row"), "the last row closes the grid");
    }

    /** A document committed and stored, as the card reads it. */
    private StoredDocument stored(String name, String text) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "author");
        git(dir, "config", "user.email", "author@example.test");
        Path file = dir.resolve(name + ".adoc");
        Files.writeString(file, text);
        git(dir, "add", name + ".adoc");
        git(dir, "commit", "-q", "--no-gpg-sign", "-m", "The document");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        return GitDocumentMaterializer.load(anchor, true).orElseThrow();
    }

    private void checkPages(DocumentSurfaceView surface, List<LayoutOracle.Unit> units, LayoutOracle.Layout layout, List<LayoutOracle.Unit> rows,
                            LayoutOracle.Geometry geometry) throws Exception {
        assertTrue(layout.pages() > 1, "the table runs over a page");
        for (LayoutOracle.Unit row : rows.subList(1, rows.size())) {
            assertEquals(1, layout.ofUnit(row.index()).size(), "row " + row.text());
        }
        String check = onFx(() -> {
            surface.beginLineCheck(geometry.contentLeft());
            surface.layoutLines(layout, units);
            return surface.lineCheck();
        });
        assertTrue(check.contains(" 0 drawing other text"), check);
        // laying the lines builds no line area: a page's are built when the stack first asks for that page
        int[] counts = onFx(surface::pageLineCounts);
        assertTrue(counts[0] > 0 && counts[0] <= layout.lines().size(), "the lines laid: " + counts[0] + " of " + layout.lines().size());
        assertEquals(0, counts[1], "no line built before a page is shown");
        List<PageStackView.Place> places = onFx(() -> surface.placesOn(0, geometry.contentWidth(), geometry.bandHeight()));
        assertEquals(0, onFx(surface::pageLineCounts)[1], "places cost no building");
        assertEquals(places.size(), onFx(() -> surface.linesOn(0, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight())).size(),
                "a place per line on the page");

        int last = layout.ofUnit(rows.getLast().index()).getFirst().page();
        for (int page = 1; page <= last; page++) {
            int on = page;
            List<PageStackView.Placed> placed = onFx(() -> surface.linesOn(on, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight()));
            PageStackView.Placed top = placed.stream().min(java.util.Comparator.comparingDouble(PageStackView.Placed::baseline)).orElseThrow();
            // a row stands on the page as a grid of its cells, the header's first on every page the table runs to
            assertInstanceOf(network.ike.komet.document.print.PageTableRow.class, top.node(), "the top of page " + page);
            assertEquals(rows.getFirst().index(), surface.identity(top)[0], "the top of page " + page);
            assertEquals(geometry.contentWidth(), top.width(), 0.01, "a row spans the content");
            // a page's lines are built once and kept
            List<PageStackView.Placed> again = onFx(() -> surface.linesOn(on, geometry.contentLeft(), geometry.contentWidth(), geometry.bandHeight()));
            assertSame(top.node(), again.stream().min(java.util.Comparator.comparingDouble(PageStackView.Placed::baseline)).orElseThrow().node(),
                    "page " + page + " keeps its areas");
        }
        counts = onFx(surface::pageLineCounts);
        assertTrue(counts[1] > 0 && counts[1] <= counts[0], "the pages asked for are built: " + counts[1] + " of " + counts[0]);
        if (layout.pages() > last + 1) {
            assertTrue(counts[1] < counts[0], "a page not asked for stays unbuilt: " + counts[1] + " of " + counts[0]);
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return work.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }

    private static double supplyOnFx(Callable<Double> work) {
        try {
            return onFx(work);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static DocumentSurfaceView.Host host() {
        return new DocumentSurfaceView.Host() {
            @Override
            public ViewCalculator view() {
                return Calculators.View.Default();
            }

            @Override
            public CommitSummaries summaries() {
                return CommitSummaries.NONE;
            }

            @Override
            public void status(String text) {
            }

            @Override
            public void annotate(AnnotationKind kind) {
            }

            @Override
            public void saveEdit(StoredBlock edited, String text) {
            }

            @Override
            public void showHistory() {
            }

            @Override
            public void selectionChanged() {
            }

            @Override
            public void showingMember(DocumentAssembly.Member member) {
            }
        };
    }

    private static void git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
    }
}
