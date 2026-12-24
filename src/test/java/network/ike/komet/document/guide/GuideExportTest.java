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
package network.ike.komet.document.guide;

import network.ike.komet.document.DecisionFigure;
import network.ike.komet.document.diagram.DiagramFigure;
import network.ike.komet.document.diagram.DotGraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The folder of an HL7 guide as the export writes it from a document's lines: a page for each
 * topic, each cross reference a link to its target's page, the document itself beside the pages,
 * a drawn block as a picture file, and no file replaced that someone changed.
 */
class GuideExportTest {

    /** A book of two topics, included the way the lab's assemblies include theirs. */
    private static final List<String> BOOK = List.of(
            "= A Test Guide",
            ":doctype: book",
            "",
            "This guide is for a test.",
            "",
            "== Chapters",
            "",
            "include::{adoc}/test/first.adoc[leveloffset=+2]",
            "",
            "include::{adoc}/test/second.adoc[leveloffset=+2]");

    private static final List<String> FIRST = List.of(
            "[[test-first]]",
            "= The First Topic",
            "",
            "The first topic refers to xref:test-second-part[a part of the second].",
            "",
            "NOTE: A note of the first topic.");

    private static final List<String> SECOND = List.of(
            "[[test-second]]",
            "= The Second Topic",
            "",
            "The second topic refers to xref:test-first[the first].",
            "",
            "[[test-second-part]]",
            "== A Part",
            "",
            "A part refers to xref:test-absent[nothing that exists].");

    private static GuideSources book(List<String> second, Map<String, List<GuideSources.Drawn>> drawn) {
        return new GuideSources(
                List.of(new GuideSources.Member("guides/src/docs/asciidoc/test-guide.adoc", BOOK),
                        new GuideSources.Member("topics/src/docs/asciidoc/test/first.adoc", FIRST),
                        new GuideSources.Member("topics/src/docs/asciidoc/test/second.adoc", second)),
                List.of(new GuideSources.Include("guides/src/docs/asciidoc/test-guide.adoc", 8, "{adoc}/test/first.adoc", "topics/src/docs/asciidoc/test/first.adoc"),
                        new GuideSources.Include("guides/src/docs/asciidoc/test-guide.adoc", 10, "{adoc}/test/second.adoc", "topics/src/docs/asciidoc/test/second.adoc")),
                path -> drawn.getOrDefault(path, List.of()));
    }

    @Test
    void aTopicIsAPageAndACrossReferenceIsALinkToItsPage(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(book(SECOND, Map.of()), folder);

        assertEquals("A Test Guide", written.title());
        assertEquals(3, written.documents(), "the book and its two topics");
        assertEquals(2, written.topics());
        assertTrue(written.factsStarted(), "a folder with no facts gets them, with names for a trial");
        // home, the chapter that lists its topics, the two topics, and the page of HL7's own tables
        assertEquals(5, written.pages());

        String first = Files.readString(folder.resolve("input/pagecontent/test-first.xml"));
        assertTrue(first.startsWith("<div xmlns=\"http://www.w3.org/1999/xhtml\""), "a page is one div of XHTML: " + first.lines().findFirst().orElse(""));
        assertTrue(first.contains("href=\"test-second.html#test-second-part\""), "a reference into another topic names its page and the anchor: " + first);
        assertTrue(first.contains("<blockquote>"), "a note is a block quote, which HL7's template draws");
        String second = Files.readString(folder.resolve("input/pagecontent/test-second.xml"));
        assertTrue(second.contains("href=\"test-first.html\""), "a reference to a topic names its page: " + second);
        assertTrue(second.contains("<a name=\"test-second-part\"") && second.contains("<h3>A Part</h3>"),
                "a heading inside a page is third-level, with a named anchor before it: " + second);
        assertFalse(second.contains("test-absent"), "a reference to nothing is written as its words, with no link");
        assertTrue(second.contains("nothing that exists"));

        assertEquals(1, written.messages().size(), written.messages().toString());
        assertTrue(written.messages().getFirst().startsWith("test/second.adoc:9: a cross reference to \"test-absent\""),
                "the message names the line of the document: " + written.messages().getFirst());

        // the document is in the folder, laid out so that each include finds its topic
        assertEquals(String.join("\n", BOOK) + "\n", Files.readString(folder.resolve("ike-documents/test-guide.adoc")));
        assertEquals(String.join("\n", SECOND) + "\n", Files.readString(folder.resolve("ike-documents/test/second.adoc")));
        String places = Files.readString(folder.resolve(GuideExport.PLACES));
        assertTrue(places.contains("test-second.html\t\tike-documents/test/second.adoc\t2\n"), places);
        assertTrue(places.contains("test-second.html\ttest-second-part\tike-documents/test/second.adoc\t7\n"), places);

        // the guide's own files
        String ini = Files.readString(folder.resolve("ig.ini"));
        assertTrue(ini.contains("ig = input/resources/ImplementationGuide-hl7.xprod.uv.test-guide.json"), ini);
        Map<?, ?> resource = (Map<?, ?>) GuideJson.read(Files.readString(folder.resolve("input/resources/ImplementationGuide-hl7.xprod.uv.test-guide.json")));
        assertEquals("local.xprod.uv.test-guide", resource.get("packageId"), "a trial runs under a name outside HL7's");
        assertEquals("A Test Guide", resource.get("title"));
        String menu = Files.readString(folder.resolve("input/includes/menu.xml"));
        assertTrue(menu.contains("href=\"chapters.html\">Chapters</a>"), "the menu names the chapters, and a chapter's page lists its topics: " + menu);
        assertTrue(Files.readString(folder.resolve("input/pagecontent/chapters.xml")).contains("href=\"test-first.html\""));
        assertEquals("== Suppressed Messages ==\n", Files.readString(folder.resolve(GuideExport.SILENCED)));
        assertFalse(Files.exists(folder.resolve("publication-request.json")), "no request until the facts state a place of publication");
        assertFalse(GuideFacts.of(folder).sendsUsageStatistics());
    }

    @Test
    void aSecondExportReplacesWhatTheFirstWroteAndNothingThatSomeoneChanged(@TempDir Path folder) throws IOException {
        GuideExport.export(book(SECOND, Map.of()), folder);
        Path page = folder.resolve("input/pagecontent/test-second.xml");
        String asWritten = Files.readString(page);

        // the document changes: the page follows, and the facts a person may have changed stay
        List<String> changed = SECOND.stream().map(line -> line.replace("nothing that exists", "nothing at all")).toList();
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts).replace("version = 0.1.0", "version = 0.2.0"));
        GuideExport.Written again = GuideExport.export(book(changed, Map.of()), folder);
        assertFalse(again.factsStarted());
        assertTrue(Files.readString(page).contains("nothing at all"));
        Map<?, ?> resource = (Map<?, ?>) GuideJson.read(Files.readString(folder.resolve("input/resources/ImplementationGuide-hl7.xprod.uv.test-guide.json")));
        assertEquals("0.2.0", resource.get("version"), "a fact a person changed is in the guide");

        // someone changes a page by hand: nothing is written, and the message names the file
        String byHand = Files.readString(page).replace("nothing at all", "a change made by hand");
        Files.writeString(page, byHand);
        GuideNotDone refused = assertThrows(GuideNotDone.class, () -> GuideExport.export(book(SECOND, Map.of()), folder));
        assertTrue(refused.getMessage().startsWith("Nothing was written: 1 file of the guide has changes"), refused.getMessage());
        assertEquals("input/pagecontent/test-second.xml: changed since Komet wrote it", refused.list().getFirst());
        assertEquals(byHand, Files.readString(page), "the change is still there");
        assertEquals(String.join("\n", changed) + "\n", Files.readString(folder.resolve("ike-documents/test/second.adoc")), "and no other file was written");

        // the person deletes the file: the export writes it again
        Files.delete(page);
        GuideExport.export(book(SECOND, Map.of()), folder);
        assertEquals(asWritten, Files.readString(page));
    }

    @Test
    void aDrawnBlockIsAPictureFileAndAPictureIsCopied(@TempDir Path folder, @TempDir Path tree) throws IOException {
        Path picture = Files.writeString(tree.resolve("chart one.svg"),
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\" width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>");
        List<String> second = List.of(
                "[[test-second]]",
                "= The Second Topic",
                "",
                ".How one leads to the other",
                "[graphviz]",
                "----",
                "digraph { a -> b }",
                "----",
                "",
                ".A chart",
                "image::chart-one.svg[]",
                "",
                ".A drawing Komet shows as its text",
                "[plantuml]",
                "----",
                "Alice -> Bob",
                "----",
                "",
                ".A picture with no file",
                "image::not-there.svg[]",
                "",
                "[[test-second-part]]",
                "== A Part",
                "",
                "The end.");
        DecisionFigure diagram = DiagramFigure.of(DotGraph.parse("digraph { a -> b }"));
        // Komet numbers the four as figures in the order of the document; the engine numbers the two pictures alone
        GuideExport.Written written = GuideExport.export(book(second, Map.of("topics/src/docs/asciidoc/test/second.adoc", List.of(
                new GuideSources.Drawn(4, 8, "diagram", "Figure 1", List.of(diagram), null),
                new GuideSources.Drawn(10, 11, GuideExport.PICTURE, "Figure 2", List.of(), picture),
                new GuideSources.Drawn(13, 17, "diagram", "Figure 3", List.of(), null),
                new GuideSources.Drawn(19, 20, GuideExport.PICTURE, "Figure 4", List.of(), null)))), folder);

        assertEquals(2, written.pictures());
        assertEquals(List.of("test/second.adoc:19: the file of the picture was not found; the page names it as the document does"), written.messages(),
                "the engine's word that it knows no graphviz style is not the author's to read");
        String drawn = Files.readString(folder.resolve("input/images/second-line-4.svg"));
        assertTrue(drawn.startsWith("<svg "), drawn.substring(0, Math.min(60, drawn.length())));
        assertFalse(drawn.contains("How one leads"), "the caption is text of the page, not a mark of the picture");
        assertEquals(Files.readString(picture), Files.readString(folder.resolve("input/images/chart-one.svg")), "a picture is copied as it is");
        String page = Files.readString(folder.resolve("input/pagecontent/test-second.xml"));
        assertTrue(page.contains("src=\"second-line-4.svg\""), page);
        assertTrue(page.contains("alt=\"How one leads to the other\""), "the caption is the picture's words for a reader who cannot see it: " + page);
        assertFalse(page.contains("digraph"), "the page shows the drawing, never the block's source");
        assertTrue(page.contains("src=\"chart-one.svg\""), page);
        assertFalse(page.contains("ike-drawn-block"), "the id that paired the block with its lines is gone");
        // each caption has the number the author read in Komet, under its picture
        assertTrue(page.contains("<b>Figure 1. How one leads to the other</b>"), page);
        assertTrue(page.contains("<b>Figure 2. A chart</b>"), page);
        assertTrue(page.contains("<b>Figure 3. A drawing Komet shows as its text</b>"), page);
        assertTrue(page.contains("<b>Figure 4. A picture with no file</b>"), page);
        assertTrue(page.indexOf("second-line-4.svg") < page.indexOf("Figure 1. How one leads"), "the caption is beneath the picture: " + page);
        assertTrue(page.contains("Alice -&gt; Bob"), "a block Komet does not draw is written as its text: " + page);
        assertFalse(page.contains("class=\"content\""), "the publisher's style sheet sets a div of class content 180 pixels in: " + page);
        assertEquals("""
                picture\tsource\tfirst line\tlast line\tkind
                second-line-4.svg\tike-documents/test/second.adoc\t4\t8\tdiagram
                chart-one.svg\tike-documents/test/second.adoc\t10\t11\tpicture
                """, Files.readString(folder.resolve(GuideExport.PICTURES)));
    }

    @Test
    void aDrawnBlockWithNoTitleIsReadByItsWords(@TempDir Path folder) throws IOException {
        List<String> second = List.of(
                "[[test-second]]",
                "= The Second Topic",
                "",
                "[graphviz]",
                "----",
                "digraph { Request -> Performance }",
                "----",
                "",
                "The end.");
        DecisionFigure diagram = DiagramFigure.of(DotGraph.parse("digraph { Request -> Performance }"));
        GuideExport.export(book(second, Map.of("topics/src/docs/asciidoc/test/second.adoc", List.of(
                new GuideSources.Drawn(4, 7, "diagram", "", List.of(diagram), null)))), folder);
        String page = Files.readString(folder.resolve("input/pagecontent/test-second.xml"));
        assertTrue(page.contains("alt=\"diagram: Request Performance\""), "a reader who cannot see the picture is given its words: " + page);
    }

    @Test
    void aBlockWithNoLabelInKometHasNoneInTheGuide(@TempDir Path folder, @TempDir Path tree) throws IOException {
        Path picture = Files.writeString(tree.resolve("chart.svg"),
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\" width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>");
        List<String> second = List.of(
                "[[test-second]]",
                "= The Second Topic",
                "",
                ".A chart",
                "image::chart.svg[]",
                "",
                "The end.");
        GuideExport.export(book(second, Map.of("topics/src/docs/asciidoc/test/second.adoc", List.of(
                new GuideSources.Drawn(4, 5, GuideExport.PICTURE, "", List.of(), picture)))), folder);
        String page = Files.readString(folder.resolve("input/pagecontent/test-second.xml"));
        assertTrue(page.contains("<b>A chart</b>"), page);
    }

    @Test
    void aDocumentOfOneFileIsAGuideOfItsOwn(@TempDir Path folder) throws IOException {
        GuideSources alone = new GuideSources(List.of(new GuideSources.Member("notes/one-page.adoc", List.of(
                "= One Page",
                "",
                "A paragraph before any heading.",
                "",
                "== Background",
                "",
                "The background."))), List.of());
        GuideExport.Written written = GuideExport.export(alone, folder);
        assertEquals("One Page", written.title());
        assertEquals(List.of(), written.messages());
        assertTrue(Files.readString(folder.resolve("input/pagecontent/index.xml")).contains("A paragraph before any heading."));
        assertTrue(Files.readString(folder.resolve("input/pagecontent/background.xml")).contains("The background."));
        assertNotNull(GuideFacts.of(folder).get("package-id"));
        assertEquals("local.xprod.uv.one-page", GuideFacts.of(folder).get("package-id"));
    }

    @Test
    void anIncludeByIdIsReportedWithItsLine(@TempDir Path folder) {
        GuideSources sources = new GuideSources(
                List.of(new GuideSources.Member("book.adoc", List.of("= A Book", "", "== One", "", "include::k:uuid=0f8fad5b-d9cb-469f-a165-70867728950e[]")),
                        new GuideSources.Member("k:uuid=0f8fad5b-d9cb-469f-a165-70867728950e", List.of("A line of a document saved only in the knowledge base."))),
                List.of(new GuideSources.Include("book.adoc", 5, "k:uuid=0f8fad5b-d9cb-469f-a165-70867728950e", "k:uuid=0f8fad5b-d9cb-469f-a165-70867728950e")));
        GuideExport.Written written = GuideExport.export(sources, folder);
        assertTrue(written.messages().stream().anyMatch(message -> message.startsWith("book.adoc:5: the include of")
                && message.contains("an include that names a document by its ID is not exported yet")), written.messages().toString());
        assertEquals(1, written.documents());
    }

    @Test
    void theFolderIsGivenByItsFullPath() {
        GuideNotDone refused = assertThrows(GuideNotDone.class, () -> GuideExport.export(book(SECOND, Map.of()), Path.of("guide")));
        assertEquals("Give the full path of the guide's folder.", refused.getMessage());
    }
}
