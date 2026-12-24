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
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.print.DocumentFonts;
import network.ike.komet.document.surface.BlockFactory;
import network.ike.komet.document.surface.DocumentSurface;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A table cell with more in it than one run of words. A drug label's Medication Guide is a table
 * whose cells are paragraphs and lists, and a cell that joined them into one paragraph could not
 * be read. The Reading view draws each block of a cell as a paragraph of the cell: a paragraph
 * after a blank line, an item of a list under its mark, an item of a list within a list standing
 * further in, and a numbered list counted in its style.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TableCellBlocksIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    private static final String TEXT = """
            :topic-id: table-cell-blocks
            = Blocks in Table Cells

            A paragraph before the table.

            [cols="1,3", options="header"]
            |===
            | Question | Answer
            | Who should not take it?
            a|
            Do not take it if you:

            * are allergic to it
            * take any of these,
            with or without food:
            ** a first medicine
            ** a second medicine
            * are pregnant

            Ask your doctor first.
            | How is it taken?
            | Take one tablet a day.

            Take it with water.
            | In what order?
            a|
            . Open the bottle
            .. Press the cap
            .. Turn it
            . Take one tablet
            [none]
            * a line with no mark
            |===
            """;

    @TempDir
    Path root;

    @BeforeAll
    void setup() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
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
        HeadlessFx.hideWindows();                                  // no window may lay itself out against a stopped store
        PrimitiveData.stop();
    }

    @Test
    void aCellsParagraphsAndListItemsAreEachDrawnAsAParagraphOfTheCell() throws Exception {
        Path dir = Files.createDirectories(root.resolve("table-cell-blocks"));
        TableStackIT.git(dir, "init", "-q", "-b", "main");
        TableStackIT.git(dir, "config", "user.name", "author");
        TableStackIT.git(dir, "config", "user.email", "author@example.test");
        Path file = dir.resolve("table-cell-blocks.adoc");
        Files.writeString(file, TEXT);
        TableStackIT.git(dir, "add", "table-cell-blocks.adoc");
        TableStackIT.git(dir, "commit", "-q", "--no-gpg-sign", "--date", "2026-12-23T10:00:00", "-m", "The document");
        PublicId anchor = GitDocumentMaterializer.materialize(dir, file).anchor();
        StoredDocument document = GitDocumentMaterializer.load(anchor, true).orElseThrow();

        DocumentSurface body = TableStackIT.onFx(() -> new DocumentSurface(new BlockFactory(Calculators.View.Default(), 13)));
        Stage stage = TableStackIT.onFx(() -> {
            Stage made = new Stage();
            made.setScene(new Scene(new StackPane(body), 1300, 900));
            made.show();
            new DocumentSurfaceView(TableStackIT.host(), body).show(DocumentAssembly.single(document, "table-cell-blocks.adoc"));
            return made;
        });
        TableStackIT.pulses();

        List<GridPane> rows = TableStackIT.onFx(() -> TableStackIT.rows(body));
        assertEquals(4, rows.size(), "the header and three rows");
        assertEquals(List.of(List.of("Question"), List.of("Answer")), drawn(rows.get(0)), "a header cell is one paragraph");

        List<List<String>> who = drawn(rows.get(1));
        assertEquals(List.of("Who should not take it?"), who.get(0));
        assertEquals(List.of("Do not take it if you:", "• are allergic to it", "• take any of these, with or without food:", "◦ a first medicine",
                "◦ a second medicine", "• are pregnant", "Ask your doctor first."), who.get(1), "each block of a cell of blocks is a paragraph of the cell");
        RichTextArea answer = TableStackIT.onFx(() -> texts(rows.get(1)).get(1));
        assertEquals(0, left(answer, 1), 0.01, "an item of the cell's own list stands at the cell's edge");
        assertTrue(left(answer, 3) > 10, "an item of a list within an item stands further in");
        assertEquals(left(answer, 3), left(answer, 4), 0.01);
        assertEquals(0, left(answer, 6), 0.01, "the paragraph after the list is the cell's own again");
        assertEquals(0, above(answer, 0), 0.01, "the cell's first block stands at its top");
        assertTrue(above(answer, 1) > above(answer, 2) && above(answer, 2) > 0, "a list stands off from the paragraph over it, and its items a little from each other");
        assertTrue(above(answer, 6) > above(answer, 2), "and the paragraph under it stands off from the list");

        assertEquals(List.of("Take one tablet a day.", "Take it with water."), drawn(rows.get(2)).get(1), "a blank line parts the paragraphs of a cell of text");
        assertEquals(List.of("1. Open the bottle", "a. Press the cap", "b. Turn it", "2. Take one tablet", "a line with no mark"), drawn(rows.get(3)).get(1),
                "a numbered list is counted in its style, and a list styled to have no marks has none");
        // the row of blocks is as tall as its blocks, one under another, need: seven lines are more than one
        double tall = TableStackIT.onFx(() -> rows.get(1).getHeight());
        double low = TableStackIT.onFx(() -> rows.get(2).getHeight());
        assertTrue(tall > low * 2, "seven blocks stand one under another: " + tall + " against " + low);
        TableStackIT.onFx(() -> {
            stage.hide();
            return null;
        });
    }

    /** The texts of a row's cells, in the columns' order. */
    private static List<RichTextArea> texts(GridPane row) {
        List<RichTextArea> texts = new ArrayList<>();
        for (Node cell : TableStackIT.cells(row)) {
            cell.lookupAll(".doc-table-cell-text").forEach(text -> texts.add((RichTextArea) text));
        }
        return texts;
    }

    /** What each cell of a row draws: its paragraphs, in order. */
    private static List<List<String>> drawn(GridPane row) throws Exception {
        return TableStackIT.onFx(() -> {
            List<List<String>> cells = new ArrayList<>();
            for (RichTextArea text : texts(row)) {
                List<String> paragraphs = new ArrayList<>();
                for (int p = 0; p < text.getModel().size(); p++) {
                    paragraphs.add(text.getModel().getPlainText(p).strip());
                }
                cells.add(paragraphs);
            }
            return cells;
        });
    }

    private static double left(RichTextArea text, int paragraph) throws Exception {
        return TableStackIT.onFx(() -> {
            StyleAttributeMap attributes = text.getModel().getParagraph(paragraph).getParagraphAttributes();
            return attributes == null || attributes.getSpaceLeft() == null ? 0 : attributes.getSpaceLeft();
        });
    }

    private static double above(RichTextArea text, int paragraph) throws Exception {
        return TableStackIT.onFx(() -> {
            StyleAttributeMap attributes = text.getModel().getParagraph(paragraph).getParagraphAttributes();
            return attributes == null || attributes.getSpaceAbove() == null ? 0 : attributes.getSpaceAbove();
        });
    }
}
