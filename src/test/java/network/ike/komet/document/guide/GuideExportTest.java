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
import java.util.Optional;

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

    /** A document that states a model: tables that name a class, and a list that states a choice of classes. */
    private static final List<String> MODEL = List.of(
            "= A Model",
            "",
            "== Circumstance",
            "",
            "indexterm:[Circumstance, abstract class]",
            "The abstract `Circumstance` class defines the data",
            "of any ((circumstance)).",
            "A second sentence.",
            "",
            "A second paragraph.",
            "",
            ".Circumstance Attributes",
            "[model-class=Circumstance, abstract=true]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| timing",
            "| Measure",
            "| [1..1]",
            "| When it was. More words (e.g., a range).",
            "",
            "| purpose",
            "| Reason",
            "| 0-many",
            "| Why it was.",
            "|===",
            "",
            "== Request",
            "",
            "The request.",
            "",
            ".Request Attributes",
            "[model-class=Request, kind-of=Circumstance]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| circumstance",
            "| AnyCircumstance",
            "| [0..*]",
            "| One of the kinds.",
            "",
            "| weight",
            "| float",
            "| [0..1]",
            "| A `number`.",
            "|===",
            "",
            "== The Choice",
            "",
            "The options are:",
            "",
            "[model-choice=AnyCircumstance]",
            "* `Request` --",
            "when asked",
            "* `Narrative` -- when told",
            "",
            "== Measure",
            "",
            ".Measure Attributes",
            "[model-class=Measure, kind-of=Quantity]",
            "[cols=\"2,2\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type",
            "",
            "| value",
            "| decimal",
            "|===",
            "",
            "== Request Again",
            "",
            ".Request Attributes Again",
            "[model-class=Request]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| other",
            "| string",
            "| [1..1]",
            "| Other.",
            "|===",
            "",
            "== Orphan",
            "",
            ".Orphan Attributes",
            "[model-class=Orphan, kind-of=Quantity]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| text",
            "| string",
            "| [1..1]",
            "| The text.",
            "|===");

    /** The line of the model's document that is the text given, from 1; the first such line after the line that is {@code after}. */
    private static int line(String after, String text) {
        int from = after == null ? 0 : MODEL.indexOf(after);
        return from + MODEL.subList(from, MODEL.size()).indexOf(text) + 1;
    }

    @Test
    @SuppressWarnings("unchecked")
    void aTableThatNamesAClassIsALogicalModel(@TempDir Path folder) throws IOException {
        GuideSources model = new GuideSources(List.of(new GuideSources.Member("notes/model.adoc", MODEL)), List.of());

        GuideExport.Written written = GuideExport.export(model, folder);

        assertEquals(3, written.models(), "Circumstance, Request and Orphan: " + written.messages());
        assertTrue(written.sentence().contains(" pages and 3 logical models from 1 document."), written.sentence());
        assertEquals(List.of(
                "model.adoc:" + line(null, "[model-class=Measure, kind-of=Quantity]") + ": the table of the class \"Measure\" has no column named Cardinality; no logical model is written for it",
                "model.adoc:" + line(null, "[model-class=Request]")
                        + ": the class \"Request\" has a table already, at model.adoc line " + line(null, "[model-class=Request, kind-of=Circumstance]")
                        + "; this table is not written",
                "model.adoc:" + line(null, "* `Narrative` -- when told") + ": the choice \"AnyCircumstance\" names \"Narrative\", which has no table in the document; it is left out of the choice",
                "model.adoc:" + line(null, "| 0-many") + ": the cardinality \"0-many\" is not of the form [0..1]; the attribute is written as [0..*]",
                "model.adoc:" + line(null, "[model-class=Orphan, kind-of=Quantity]")
                        + ": the class \"Orphan\" is a kind of \"Quantity\", which has no table in the document; it is written with no parent",
                "model.adoc:" + line(null, "| Measure") + ": the data type \"Measure\" has no table in the document and no fact of the guide; it is written as FHIR's type of that name",
                "model.adoc:" + line(null, "| Reason") + ": the data type \"Reason\" has no table in the document and no fact of the guide; it is written as FHIR's type of that name",
                "model.adoc:" + line(null, "| float") + ": the data type \"float\" has no table in the document and no fact of the guide; it is written as FHIR's type of that name"),
                written.messages());
        assertEquals("model.adoc, line " + line(null, "| 0-many") + ": the cardinality \"0-many\" is not of the form [0..1]; the attribute is written as [0..*]",
                GuideCommands.place(written.messages().get(3)), "as Warnings and Errors shows it");

        Map<String, Object> circumstance = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Circumstance.json")));
        assertEquals("http://hl7.org/xprod/ig/uv/model/StructureDefinition/Circumstance", circumstance.get("url"));
        assertEquals(Boolean.TRUE, circumstance.get("abstract"));
        assertEquals("The abstract Circumstance class defines the data of any circumstance. A second sentence.", circumstance.get("description"),
                "the first paragraph under the class's heading, as the page shows it");
        List<Map<String, Object>> elements = (List<Map<String, Object>>) ((Map<String, Object>) circumstance.get("differential")).get("element");
        assertEquals(List.of("Circumstance", "Circumstance.timing", "Circumstance.purpose"), elements.stream().map(element -> element.get("path")).toList());
        assertEquals("When it was", elements.get(1).get("short"));
        assertEquals("When it was. More words (e.g., a range).", elements.get(1).get("definition"));
        assertEquals(1.0, elements.get(1).get("min"));
        assertEquals("1", elements.get(1).get("max"));
        assertEquals(0.0, elements.get(2).get("min"));
        assertEquals("*", elements.get(2).get("max"), "a cardinality that is not read is the widest");

        Map<String, Object> request = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Request.json")));
        assertEquals("http://hl7.org/xprod/ig/uv/model/StructureDefinition/Circumstance", request.get("baseDefinition"), "a kind of Circumstance");
        List<Map<String, Object>> ofRequest = (List<Map<String, Object>>) ((Map<String, Object>) request.get("differential")).get("element");
        assertEquals(List.of("Request", "Request.circumstance", "Request.weight"), ofRequest.stream().map(element -> element.get("path")).toList(),
                "the second table of the class is not written");
        assertEquals(List.of(Map.of("code", "http://hl7.org/xprod/ig/uv/model/StructureDefinition/Request")), ofRequest.get(1).get("type"),
                "the choice the list states, with the class that has a table");
        assertEquals(List.of(Map.of("code", "float")), ofRequest.get(2).get("type"));
        assertEquals("A number.", ofRequest.get(2).get("definition"));
        Map<String, Object> orphan = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Orphan.json")));
        assertEquals("http://hl7.org/fhir/StructureDefinition/Base", orphan.get("baseDefinition"));
        assertEquals("Orphan", orphan.get("description"), "a class with no paragraph under its heading is said by its name");
        assertFalse(Files.exists(folder.resolve("input/resources/StructureDefinition-Measure.json")));

        String sources = Files.readString(folder.resolve(GuideModel.SOURCES));
        assertTrue(sources.contains("StructureDefinition-Circumstance\t1\ttiming\tMeasure\tike-documents/model.adoc\t" + line(null, "| timing") + "\t" + line(null, "| Measure") + "\n"), sources);
        int named = line(null, "[model-class=Request, kind-of=Circumstance]");
        assertTrue(sources.contains("StructureDefinition-Request\t0\tRequest\t\tike-documents/model.adoc\t" + named + "\t" + named + "\n"),
                "a class is traced to the line that names it: " + sources);

        String page = Files.readString(folder.resolve("input/pagecontent/circumstance.xml"));
        assertTrue(page.contains("<p>Logical model: <a href=\"StructureDefinition-Circumstance.html\">Circumstance</a></p>"), page);
        assertFalse(page.contains("ike-model-class-"), "the id the export gave the table is not in the page: " + page);
        assertTrue(page.indexOf("</table>") < page.indexOf("Logical model: "), "the link is under the table");
        assertFalse(Files.readString(folder.resolve("input/pagecontent/measure.xml")).contains("Logical model: "), "a table that is not written has no link");

        // a fact of the guide states what a name of the document stands for, and the root of the OIDs
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "type.float = decimal\ntype.Measure = Quantity\ntype.Reason = CodeableConcept\nauto-oid-root = 2.999.8\n");
        GuideExport.Written again = GuideExport.export(model, folder);
        assertEquals(5, again.messages().size(), "the three names have facts now: " + again.messages());
        request = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Request.json")));
        ofRequest = (List<Map<String, Object>>) ((Map<String, Object>) request.get("differential")).get("element");
        assertEquals(List.of(Map.of("code", "decimal")), ofRequest.get(2).get("type"));
        Map<String, Object> guide = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/ImplementationGuide-hl7.xprod.uv.model.json")));
        List<Map<String, Object>> parameters = (List<Map<String, Object>>) ((Map<String, Object>) guide.get("definition")).get("parameter");
        assertEquals(List.of(Map.of("code", Map.of("system", "http://hl7.org/fhir/tools/CodeSystem/ig-parameters", "code", "auto-oid-root"), "value", "2.999.8")),
                parameters, "the root of the OIDs is the publisher's parameter");
    }

    /** A document that states value sets: a list with a line above it that names one, each item a concept's mark. */
    private static final List<String> VALUES = List.of(
            "= Values",
            "",
            "== Statement",
            "",
            "The statement.",
            "",
            ".Statement Attributes",
            "[model-class=Statement]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| type",
            "| Expression",
            "| [1..1]",
            "| Performed or requested.",
            "",
            "| status",
            "| Expression",
            "| [0..1]",
            "| The status.",
            "|===",
            "",
            "The type of a statement is one of two concepts, as k:sctid=398166005[Performed] is.",
            "",
            ".Type of a statement",
            "[value-set=StatementType, binds=Statement.type]",
            "* k:sctid=398166005[Performed]",
            "* k:sctid=385644000[Requested] and k:sctid=398166005[Performed]",
            "* no mark here",
            "* k:sctid=39816600[Performd]",
            "* k:uuid=00000000-0000-0000-0000-000000000001",
            "* k:uuid=a5ecc25a-6f49-561d-b4a2-0bdd8e927634",
            "* k:uuid=2f9582c4-1e3b-59e8-8966-bef94569461f[Request circumstance]",
            "* k:sctid=398166005[Performed again]",
            "",
            "== Expression",
            "",
            ".Expression Attributes",
            "[model-class=Expression]",
            "[cols=\"2,2,1,5\", options=\"header\"]",
            "|===",
            "| Attribute | Data Type | Cardinality | Description",
            "",
            "| text",
            "| string",
            "| [1..1]",
            "| The text.",
            "|===",
            "",
            "== Other Sets",
            "",
            "A set with no concept.",
            "",
            "[value-set=Empty]",
            "* nothing",
            "",
            "The first set a second time.",
            "",
            "[value-set=StatementType]",
            "* k:sctid=398166005[Performed]",
            "",
            "A second set for one attribute.",
            "",
            "[value-set=OtherSet, binds=Statement.type]",
            "* k:sctid=385644000[Requested]",
            "",
            "A set for an attribute that no table states.",
            "",
            "[value-set=Unbound, binds=Statement.typ]",
            "* k:sctid=385644000[Requested]",
            "",
            "A set with a strength that FHIR does not have.",
            "",
            "[value-set=Strong, binds=Statement.status, strength=must]",
            "* k:sctid=385644000[Requested]",
            "",
            "In a listing a mark stays as it is written:",
            "",
            "----",
            "* k:sctid=398166005[Performed]",
            "----");

    private static final String SNOMED = "http://snomed.info/sct";

    /** What a knowledge base has of the four concepts the document names: two of SNOMED CT, two that no public code system contains. */
    private static final Map<String, GuideConcepts.Concept> KNOWN = Map.of(
            "sctid=398166005", new GuideConcepts.Concept("738cb71a-0f9f-55c0-9ce1-ed47f36a2c93", "Performed", "", true, SNOMED, "398166005"),
            "sctid=385644000", new GuideConcepts.Concept("2cab7b20-a424-5849-a2c9-5116bcd61248", "Requested", "", true, SNOMED, "385644000"),
            "uuid=a5ecc25a-6f49-561d-b4a2-0bdd8e927634", new GuideConcepts.Concept("a5ecc25a-6f49-561d-b4a2-0bdd8e927634",
                    "Performance circumstance", "A circumstance kind: what was determined about the topic.", true, null, null),
            "uuid=2f9582c4-1e3b-59e8-8966-bef94569461f", new GuideConcepts.Concept("2f9582c4-1e3b-59e8-8966-bef94569461f",
                    "Request circumstance", "", false, null, null));

    /** The line of the value sets' document that is the text given, from 1. */
    private static int valuesLine(String text) {
        return VALUES.indexOf(text) + 1;
    }

    @Test
    @SuppressWarnings("unchecked")
    void aListThatNamesAValueSetIsAValueSetBoundToItsAttribute(@TempDir Path folder) throws IOException {
        GuideSources values = new GuideSources(List.of(new GuideSources.Member("notes/values.adoc", VALUES)), List.of(), path -> List.of(),
                (kind, id) -> Optional.ofNullable(KNOWN.get(kind + "=" + id)));

        GuideExport.Written written = GuideExport.export(values, folder);

        assertEquals(4, written.valueSets(), "StatementType, OtherSet, Unbound and Strong: " + written.messages());
        assertEquals(1, written.codeSystems());
        assertTrue(written.sentence().contains(" pages, 2 logical models, 4 value sets and 1 code system from 1 document."), written.sentence());
        int named = valuesLine("[value-set=StatementType, binds=Statement.type]");
        assertEquals(List.of(
                "values.adoc:" + valuesLine("* k:sctid=385644000[Requested] and k:sctid=398166005[Performed]")
                        + ": the item names more than one concept; the first is the member of the value set \"StatementType\"",
                "values.adoc:" + valuesLine("* no mark here") + ": the item names no concept; it is left out of the value set \"StatementType\"",
                "values.adoc:" + valuesLine("* k:sctid=39816600[Performd]")
                        + ": the concept \"Performd\", written k:sctid=39816600, is not in the knowledge base; it is left out of the value set \"StatementType\"",
                "values.adoc:" + valuesLine("* k:uuid=00000000-0000-0000-0000-000000000001")
                        + ": the concept written k:uuid=00000000-0000-0000-0000-000000000001 is not in the knowledge base; it is left out of the value set \"StatementType\"",
                "values.adoc:" + valuesLine("* k:uuid=2f9582c4-1e3b-59e8-8966-bef94569461f[Request circumstance]")
                        + ": the concept \"Request circumstance\" is inactive in the knowledge base; it is a member of the value set \"StatementType\" all the same",
                "values.adoc:" + valuesLine("* nothing") + ": the item names no concept; it is left out of the value set \"Empty\"",
                "values.adoc:" + valuesLine("[value-set=Empty]") + ": the value set \"Empty\" has no member; no value set is written for it",
                "values.adoc:" + valuesLine("[value-set=StatementType]") + ": the value set \"StatementType\" has a list already, at values.adoc line " + named
                        + "; this list is not written",
                "values.adoc:" + valuesLine("[value-set=OtherSet, binds=Statement.type]")
                        + ": the attribute \"Statement.type\" has the value set \"StatementType\" already; \"OtherSet\" is not bound to it",
                "values.adoc:" + valuesLine("[value-set=Unbound, binds=Statement.typ]")
                        + ": the value set \"Unbound\" is bound to \"Statement.typ\", which no table in the document states; it is written with no binding",
                "values.adoc:" + valuesLine("[value-set=Strong, binds=Statement.status, strength=must]")
                        + ": the strength \"must\" is not required, extensible, preferred or example; the binding is written as required"),
                written.messages());

        Map<String, Object> set = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/ValueSet-StatementType.json")));
        assertEquals("ValueSet", set.get("resourceType"));
        assertEquals("StatementType", set.get("id"));
        assertEquals("http://hl7.org/xprod/ig/uv/values/ValueSet/StatementType", set.get("url"), "the address ends in the id");
        assertEquals("Type of a statement", set.get("title"), "the title of the list");
        assertEquals("The type of a statement is one of two concepts, as Performed is.", set.get("description"),
                "the paragraph above the list, with a concept's mark as its label");
        assertEquals(GuideValues.SNOMED_COPYRIGHT, set.get("copyright"), "HL7's statement for SNOMED CT, which no author writes");
        String own = "http://hl7.org/xprod/ig/uv/values/CodeSystem/concepts-temporary";
        assertEquals(List.of(
                Map.of("system", SNOMED, "concept", List.of(Map.of("code", "398166005", "display", "Performed"), Map.of("code", "385644000", "display", "Requested"))),
                Map.of("system", own, "concept", List.of(
                        Map.of("code", "a5ecc25a-6f49-561d-b4a2-0bdd8e927634", "display", "Performance circumstance"),
                        Map.of("code", "2f9582c4-1e3b-59e8-8966-bef94569461f", "display", "Request circumstance")))),
                ((Map<String, Object>) set.get("compose")).get("include"),
                "a concept once, by its public code where it has one, and otherwise by its public id in the guide's own code system");
        Map<String, Object> other = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/ValueSet-OtherSet.json")));
        assertEquals("OtherSet", other.get("title"), "a list with no title is titled by the name of its value set");
        assertEquals("A second set for one attribute.", other.get("description"));
        assertFalse(Files.exists(folder.resolve("input/resources/ValueSet-Empty.json")));

        Map<String, Object> system = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/CodeSystem-concepts-temporary.json")));
        assertEquals(own, system.get("url"), "the address has the word temporary");
        assertEquals("ConceptsTemporary", system.get("name"));
        assertEquals("Concepts of this guide", system.get("title"));
        assertEquals("The concepts that this guide names and that no public code system contains. The code of a concept is its public id in the knowledge base.",
                system.get("description"));
        assertEquals(Boolean.TRUE, system.get("experimental"));
        assertEquals(Boolean.TRUE, system.get("caseSensitive"));
        assertEquals("complete", system.get("content"));
        assertEquals(List.of(
                Map.of("code", "a5ecc25a-6f49-561d-b4a2-0bdd8e927634", "display", "Performance circumstance",
                        "definition", "A circumstance kind: what was determined about the topic."),
                Map.of("code", "2f9582c4-1e3b-59e8-8966-bef94569461f", "display", "Request circumstance")),
                system.get("concept"), "the name and the definition the knowledge base has");

        Map<String, Object> statement = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Statement.json")));
        List<Map<String, Object>> elements = (List<Map<String, Object>>) ((Map<String, Object>) statement.get("differential")).get("element");
        assertEquals(Map.of("strength", "required", "valueSet", "http://hl7.org/xprod/ig/uv/values/ValueSet/StatementType"), elements.get(1).get("binding"));
        assertEquals(Map.of("strength", "required", "valueSet", "http://hl7.org/xprod/ig/uv/values/ValueSet/Strong"), elements.get(2).get("binding"),
                "a strength that FHIR does not have is written as required");
        assertFalse(statement.containsKey("extension"), "the class with the bound attributes is not itself bound");
        Map<String, Object> expression = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/StructureDefinition-Expression.json")));
        assertEquals(List.of(Map.of("url", "http://hl7.org/fhir/StructureDefinition/structuredefinition-type-characteristics", "valueCode", "can-bind")),
                expression.get("extension"), "the class that is the type of a bound attribute says that it can be bound");

        String sources = Files.readString(folder.resolve(GuideModel.SOURCES));
        assertTrue(sources.contains("ValueSet-StatementType\t0\tStatementType\t\tike-documents/values.adoc\t" + named + "\t" + named + "\n"), sources);
        int requested = valuesLine("* k:sctid=385644000[Requested] and k:sctid=398166005[Performed]");
        assertTrue(sources.contains("ValueSet-StatementType\t2\tcompose.include[0].concept[1]\t385644000\tike-documents/values.adoc\t" + requested + "\t" + requested + "\n"),
                "a member is traced to the line of its item: " + sources);
        int performance = valuesLine("* k:uuid=a5ecc25a-6f49-561d-b4a2-0bdd8e927634");
        assertTrue(sources.contains("ValueSet-StatementType\t3\tcompose.include[1].concept[0]\ta5ecc25a-6f49-561d-b4a2-0bdd8e927634\tike-documents/values.adoc\t"
                + performance + "\t" + performance + "\n"), sources);
        assertTrue(sources.contains("CodeSystem-concepts-temporary\t1\tconcept[0]\ta5ecc25a-6f49-561d-b4a2-0bdd8e927634\tike-documents/values.adoc\t"
                + performance + "\t" + performance + "\n"), sources);

        String page = Files.readString(folder.resolve("input/pagecontent/statement.xml"));
        assertTrue(page.contains("<p>Value set: <a href=\"ValueSet-StatementType.html\">StatementType</a></p>"), page);
        assertTrue(page.indexOf("</ul>") < page.indexOf("Value set: "), "the link is under the list");
        assertFalse(page.contains("ike-value-set-"), "the id the export gave the list is not in the page: " + page);
        assertFalse(page.contains("k:sctid="), "a mark is written as its label: " + page);
        assertTrue(page.contains("<p>Performance circumstance</p>"), "a mark with no label is written as the name the knowledge base has: " + page);
        assertTrue(page.contains("k:uuid=00000000-0000-0000-0000-000000000001"), "a mark with no label and no concept stays as it is written");
        String others = Files.readString(folder.resolve("input/pagecontent/other-sets.xml"));
        assertTrue(others.contains("* k:sctid=398166005[Performed]"), "the text of a listing stays as it is written: " + others);
        assertEquals(3, others.split("Value set: ", -1).length - 1, "a list that is not written has no link: " + others);

        // three facts of the guide replace the id, the title and the description of its own code system
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "code-system.id = values-temporary\ncode-system.title = Concepts of the values guide\n"
                + "code-system.description = The concepts of a test.\n");
        assertEquals(1, GuideExport.export(values, folder).codeSystems());
        system = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/CodeSystem-values-temporary.json")));
        assertEquals("http://hl7.org/xprod/ig/uv/values/CodeSystem/values-temporary", system.get("url"));
        assertEquals("ValuesTemporary", system.get("name"));
        assertEquals("Concepts of the values guide", system.get("title"));
        assertEquals("The concepts of a test.", system.get("description"));
        assertFalse(Files.exists(folder.resolve("input/resources/CodeSystem-concepts-temporary.json")), "the file of the id before is not left behind");
    }

    @Test
    void aDocumentReadWithNoKnowledgeBaseHasNoConcept(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/values.adoc", VALUES)), List.of()), folder);
        assertEquals(0, written.valueSets(), "no concept is in a knowledge base that is not open");
        assertEquals(0, written.codeSystems());
        assertTrue(written.sentence().contains(" pages and 2 logical models from 1 document."), written.sentence());
        assertTrue(written.messages().contains("values.adoc:" + valuesLine("* k:sctid=398166005[Performed]")
                + ": the concept \"Performed\", written k:sctid=398166005, is not in the knowledge base; it is left out of the value set \"StatementType\""),
                written.messages().toString());
    }

    private static final List<String> SETS = List.of(
            "[[sets]]",
            "= Concept Sets",
            "",
            "The sets of a measure.",
            "",
            ".Statin",
            "[value-set=Statin]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a1[Measure: Statin]",
            "* k:sctid=398166005[Performed]",
            "",
            "Diabetes without gestational diabetes",
            "",
            "[value-set=Diabetes]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a2[Measure: Diabetes]",
            "",
            "[value-set=Joined]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a2[Measure: Diabetes]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a5[Measure: By attribute]",
            "",
            "[value-set=Listed]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a6[Measure: No rule]",
            "",
            "[value-set=Left]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a3[Measure: Not complete]",
            "* k:uuid=00000000-0000-0000-0000-0000000000a4[Measure: No member]",
            "* k:sctid=398166005[Performed]");

    private static GuideConcepts.Concept snomed(String code, String name) {
        return new GuideConcepts.Concept("id-" + code, name, "", true, SNOMED, code);
    }

    /** A knowledge base with the concepts of {@link #KNOWN} and the six concept sets that {@link #SETS} names. */
    private static final class SetsKnown implements GuideConcepts {
        private static final Concept SIMVASTATIN = new Concept("id-36567", "simvastatin", "", true, RXNORM, "36567");
        private static final Concept OWN = new Concept("00000000-0000-0000-0000-0000000000b1", "An own concept", "", true, null, null);

        @Override
        public Optional<Concept> find(String kind, String id) {
            return Optional.ofNullable(KNOWN.get(kind + "=" + id));
        }

        @Override
        public Optional<ConceptSet> set(String kind, String id) {
            Concept named = new Concept(id, "Set " + id.substring(id.length() - 2), "", true, null, null);
            return Optional.ofNullable(switch (id.substring(id.length() - 2)) {
                case "a1" -> new ConceptSet(named, true, List.of(new Term(snomed("10", "Statin"), GuideSetReader.KINDS_AND_ITSELF),
                        new Term(snomed("11", "Combined"), GuideSetReader.KINDS), new Term(snomed("12", "One"), GuideSetReader.ITSELF)), List.of(), "<< 10 OR < 11 OR 12",
                        List.of(snomed("10", "Statin"), snomed("12", "One"), SIMVASTATIN), List.of(SIMVASTATIN));
                case "a2" -> new ConceptSet(named, true, List.of(new Term(snomed("20", "Diabetes"), GuideSetReader.KINDS_AND_ITSELF)),
                        List.of(new Term(snomed("21", "Gestational"), GuideSetReader.KINDS_AND_ITSELF)), "<< 20 MINUS << 21",
                        List.of(snomed("20", "Diabetes")), List.of());
                case "a3" -> new ConceptSet(named, false, null, List.of(), null, List.of(), List.of());
                case "a4" -> new ConceptSet(named, true, null, List.of(), "<< 40", List.of(), List.of());
                case "a5" -> new ConceptSet(named, true, null, List.of(), "<< 50 : 363698007 = << 51", List.of(snomed("50", "Finding"), OWN), List.of(OWN));
                case "a6" -> new ConceptSet(named, true, null, List.of(), null, List.of(snomed("60", "Sixty"), SIMVASTATIN), List.of(SIMVASTATIN));
                default -> null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> artifact(Path folder, String name) throws IOException {
        return (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/" + name + ".json")));
    }

    private static Map<String, Object> filter(String property, String op, String value) {
        return Map.of("system", SNOMED, "filter", List.of(Map.of("property", property, "op", op, "value", value)));
    }

    private static Map<String, Object> listed(String system, String code, String name) {
        return Map.of("system", system, "concept", List.of(Map.of("code", code, "display", name)));
    }

    @Test
    void anItemThatNamesAConceptSetStandsForItsMembers(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/sets.adoc", SETS)), List.of(),
                path -> List.of(), new SetsKnown()), folder);

        String today = java.time.LocalDate.now().toString();
        assertEquals(List.of(
                "sets.adoc:8: 1 member of the concept set \"Measure: Statin\" is outside SNOMED CT; it is listed after the rule in the value set \"Statin\"",
                "sets.adoc:18: 1 member of the concept set \"Measure: By attribute\" is outside SNOMED CT; it is listed after the rule in the value set \"Joined\"",
                "sets.adoc:21: FHIR has no form for the rule of the concept set \"Measure: No rule\"; its 2 members are listed in the value set \"Listed\"",
                "sets.adoc:24: the specification of the concept set \"Measure: Not complete\" is not complete; the set is left out of the value set \"Left\"",
                "sets.adoc:25: the concept set \"Measure: No member\" has no member under the card's view; it is left out of the value set \"Left\""),
                written.messages());
        assertEquals(5, written.valueSets());
        assertEquals(1, written.codeSystems(), "the set by attribute has a member with no public code");

        assertEquals(Map.of("include", List.of(filter("concept", "is-a", "10"), filter("concept", "descendent-of", "11"),
                        Map.of("system", SNOMED, "concept", List.of(Map.of("code", "398166005", "display", "Performed"), Map.of("code", "12", "display", "One"))),
                        listed(GuideConcepts.RXNORM, "36567", "simvastatin"))),
                artifact(folder, "ValueSet-Statin").get("compose"), "the rule first, then the members listed");
        assertEquals("The sets of a measure. The members outside SNOMED CT are listed as the knowledge base gave them on " + today + ".",
                artifact(folder, "ValueSet-Statin").get("description"));
        assertEquals(Map.of("include", List.of(filter("concept", "is-a", "20")), "exclude", List.of(filter("concept", "is-a", "21"))),
                artifact(folder, "ValueSet-Diabetes").get("compose"));
        assertEquals("Diabetes without gestational diabetes", artifact(folder, "ValueSet-Diabetes").get("description"));
        assertEquals(List.of(filter("constraint", "=", "<< 20 MINUS << 21"), filter("constraint", "=", "<< 50 : 363698007 = << 51"),
                        listed("http://hl7.org/xprod/ig/uv/sets/CodeSystem/concepts-temporary", "00000000-0000-0000-0000-0000000000b1", "An own concept")),
                ((Map<?, ?>) artifact(folder, "ValueSet-Joined").get("compose")).get("include"),
                "FHIR leaves out of a whole value set, so a set with a part taken away is written as ECL beside another");
        assertEquals(List.of(listed(SNOMED, "60", "Sixty"), listed(GuideConcepts.RXNORM, "36567", "simvastatin")),
                ((Map<?, ?>) artifact(folder, "ValueSet-Listed").get("compose")).get("include"));
        assertEquals("Listed. FHIR has no form for the rule of this set. Its members are listed as the knowledge base gave them on " + today + ".",
                artifact(folder, "ValueSet-Listed").get("description"));
        assertEquals(List.of(listed(SNOMED, "398166005", "Performed")), ((Map<?, ?>) artifact(folder, "ValueSet-Left").get("compose")).get("include"));

        assertEquals("""
                value set\tsystem\tcode\tname
                Statin\thttp://snomed.info/sct\t398166005\tPerformed
                Statin\thttp://snomed.info/sct\t10\tStatin
                Statin\thttp://snomed.info/sct\t12\tOne
                Statin\thttp://www.nlm.nih.gov/research/umls/rxnorm\t36567\tsimvastatin
                """, Files.readString(folder.resolve(GuideValues.MEMBERS)).lines().limit(5).map(line -> line + "\n").reduce("", String::concat));
        String sources = Files.readString(folder.resolve(GuideModel.SOURCES));
        assertTrue(sources.contains("ValueSet-Statin\t1\tcompose.include[0]\t10\tike-documents/sets.adoc\t8\t8\n"), "a filter is traced to its item: " + sources);
        assertTrue(sources.contains("ValueSet-Statin\t5\tcompose.include[3].concept[0]\t36567\tike-documents/sets.adoc\t8\t8\n"), sources);
    }

    private static final List<String> FORMS = List.of(
            "[[forms]]",
            "= Forms",
            "",
            "The test's results.",
            "",
            "[questionnaire, id=test-elements]",
            "----",
            "form: \"SARS-CoV-2 test\"",
            "  answers: detection",
            "  group: \"Tests\"",
            "    entry: first",
            "  entry: second",
            "----",
            "",
            "[questionnaire]",
            "----",
            "no id",
            "----",
            "",
            "[questionnaire, id=test-elements]",
            "----",
            "twice",
            "----",
            "",
            "[questionnaire, id=bad]",
            "----",
            "problem",
            "----");

    /** Reads the blocks of {@link #FORMS}: a form with each kind of question, and one with a problem. */
    private static final class FormsRead implements GuideFormReader {

        @Override
        public String style() {
            return "questionnaire";
        }

        @Override
        public Form read(String content) {
            if (content.equals("problem")) {
                return new Form("", "", List.of(), List.of("line 1: problem is not a part"));
            }
            List<Choice> detection = List.of(new Choice("Detected", "NCIt:C25626"), new Choice("Not Detected", "NCIt:C25594:C16210"));
            return new Form("SARS-CoV-2 test", "nih-cde:FJKBiPuDC", List.of(
                    new Group("Tests", List.of(new Element("nih-cde:group1", "Tests element")), List.of(
                            new Question("first", "RT PCR", List.of(new Element("nih-cde:uAbv9Qn36", "Detection")), "NCIt:C169076:C18136", "detection", detection, null, 4),
                            new Question("weight", "Weight", List.of(), "XYZ:123", "", List.of(), new Unit("sctid", "398166005", "kg"), 4))),
                    new Question("second", "Kind", List.of(), "", "", List.of(new Choice("Other", ""), new Choice("Swab", "SNOMEDCT:1")), null, 5)), List.of());
        }
    }

    @Test
    void aQuestionnaireBlockIsAQuestionnaire(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/forms.adoc", FORMS)), List.of(),
                path -> List.of(), (kind, id) -> Optional.ofNullable(KNOWN.get(kind + "=" + id))), folder, new FormsRead());

        assertEquals(List.of(
                "forms.adoc:21: the AsciiDoc engine, WARN: id assigned to block already in use: test-elements",
                "forms.adoc:11: the code \"XYZ:123\" of the question \"Weight\" is of a code system that Komet has no address for; the code is left out",
                "forms.adoc:15: the questionnaire block has no id; no Questionnaire is written for it",
                "forms.adoc:20: the questionnaire block \"test-elements\" has a Questionnaire already, at forms.adoc line 6; this block is not written",
                "forms.adoc:25: the questionnaire block \"bad\" was read with a problem: line 1: problem is not a part; no Questionnaire is written for it"),
                written.messages());
        assertTrue(written.sentence().contains(", 1 value set, 1 code system and 1 questionnaire from 1 document."), written.sentence());

        String canonical = "http://hl7.org/xprod/ig/uv/forms";
        String thesaurus = "http://ncicb.nci.nih.gov/xml/owl/EVS/Thesaurus.owl";
        String own = canonical + "/CodeSystem/choices-temporary";
        Map<String, Object> form = artifact(folder, "Questionnaire-test-elements");
        assertEquals("test-elements", form.get("id"));
        assertEquals(canonical + "/Questionnaire/test-elements", form.get("url"));
        assertEquals("TestElements", form.get("name"));
        assertEquals("SARS-CoV-2 test", form.get("title"));
        assertEquals("The test’s results.", form.get("description"), "the paragraph above the block");
        assertEquals(List.of(Map.of("system", "urn:ietf:rfc:3986", "value", "https://cde.nlm.nih.gov/formView?tinyId=FJKBiPuDC")), form.get("identifier"));
        assertEquals(List.of(
                Map.of("linkId", "group-1", "text", "Tests", "type", "group",
                        "code", List.of(Map.of("system", "https://cde.nlm.nih.gov", "code", "group1", "display", "Tests element")),
                        "item", List.of(
                                Map.of("linkId", "first", "text", "RT PCR", "type", "coding", "answerValueSet", canonical + "/ValueSet/test-elements-detection",
                                        "code", List.of(Map.of("system", thesaurus, "code", "C169076"), Map.of("system", thesaurus, "code", "C18136"),
                                                Map.of("system", "https://cde.nlm.nih.gov", "code", "uAbv9Qn36", "display", "Detection"))),
                                Map.of("linkId", "weight", "text", "Weight", "type", "quantity", "extension",
                                        List.of(Map.of("url", "http://hl7.org/fhir/StructureDefinition/questionnaire-unitOption",
                                                "valueCoding", Map.of("system", SNOMED, "code", "398166005", "display", "Performed")))))),
                Map.of("linkId", "second", "text", "Kind", "type", "coding", "answerOption", List.of(
                        Map.of("valueCoding", Map.of("system", own, "code", "test-elements.other", "display", "Other")),
                        Map.of("valueCoding", Map.of("system", SNOMED, "code", "1", "display", "Swab"))))),
                form.get("item"));

        Map<String, Object> shared = artifact(folder, "ValueSet-test-elements-detection");
        assertEquals("SARS-CoV-2 test: detection", shared.get("title"));
        assertEquals("The choices that questions of the form \"SARS-CoV-2 test\" share.", shared.get("description"));
        assertEquals(Map.of("include", List.of(listed(thesaurus, "C25626", "Detected"), listed(own, "NCIt:C25594:C16210", "Not Detected"))), shared.get("compose"));

        Map<String, Object> system = artifact(folder, "CodeSystem-choices-temporary");
        assertEquals("Choices of this guide's forms", system.get("title"));
        assertEquals("The choices of this guide's forms that their source states with more than one code, or with none.", system.get("description"));
        assertEquals(List.of(
                Map.of("code", "NCIt:C25594:C16210", "display", "Not Detected",
                        "definition", "The choice \"Not Detected\", which its source states with the codes NCIt C25594 and C16210."),
                Map.of("code", "test-elements.other", "display", "Other",
                        "definition", "The choice \"Other\" of the form \"SARS-CoV-2 test\", which its source states with no code.")),
                system.get("concept"));

        String page = Files.readString(folder.resolve("input/pagecontent/index.xml"));
        assertTrue(page.contains("<p>Questionnaire: <a href=\"Questionnaire-test-elements.html\">test-elements</a></p>"
                + "<p>Value set: <a href=\"ValueSet-test-elements-detection.html\">test-elements-detection</a></p>"), page);
        String sources = Files.readString(folder.resolve(GuideModel.SOURCES));
        assertTrue(sources.contains("Questionnaire-test-elements\t0\ttest-elements\t\tike-documents/forms.adoc\t6\t6\n"), sources);
        assertTrue(sources.contains("Questionnaire-test-elements\t1\titem[0]\tgroup-1\tike-documents/forms.adoc\t10\t10\n"), sources);
        assertTrue(sources.contains("Questionnaire-test-elements\t2\titem[0].item[0]\tfirst\tike-documents/forms.adoc\t11\t11\n"), sources);
        assertTrue(sources.contains("Questionnaire-test-elements\t4\titem[1]\tsecond\tike-documents/forms.adoc\t12\t12\n"), sources);
        assertTrue(sources.contains("ValueSet-test-elements-detection\t0\ttest-elements-detection\t\tike-documents/forms.adoc\t9\t9\n"), sources);

        GuideExport.Written without = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/forms.adoc", FORMS)), List.of()), folder, null);
        assertEquals(0, without.questionnaires(), "a Komet with no questionnaire block writes no Questionnaire");
        assertTrue(without.messages().stream().noneMatch(message -> message.contains("Questionnaire")), without.messages().toString());
    }

    private static final List<String> CLASSES = List.of(
            "[[classes]]",
            "= Classes of the Knowledge Base",
            "",
            "A pattern, and a class of a data model.",
            "",
            ".UCUM unit",
            "[model-class=UCUMUnit]",
            "k:uuid=00000000-0000-0000-0000-0000000000c1[UCUM Unit Pattern]",
            "",
            "[model-class=TestPerformed]",
            "k:uuid=00000000-0000-0000-0000-0000000000d1[Laboratory test, performed]",
            "",
            "[model-class=Maker]",
            "k:uuid=00000000-0000-0000-0000-0000000000d3[Practitioner]",
            "",
            "[model-class=UCUMUnit]",
            "k:uuid=00000000-0000-0000-0000-0000000000c1[UCUM Unit Pattern]",
            "",
            "[model-class=Nothing]",
            "No mark is here.",
            "",
            "[model-class=UCUMCode]",
            "k:sctid=398166005[UCUM code]",
            "",
            "[model-class=Kept, kind-of=TestPerformed]",
            "[cols=\"1,1,1,1\", options=\"header\"]",
            "|===",
            "|Attribute |Data Type |Cardinality |Description",
            "|unit |UCUMUnit |[1..1] |A unit.",
            "|===");

    /** A knowledge base with one pattern, and a data model of four classes, of which two name each other. */
    private static final class ClassesKnown implements GuideConcepts {
        private static final String MODEL = "model";

        private static KnownAttribute element(String name, String type) {
            return new KnownAttribute(name, type, "", "", "null");
        }

        private static final List<Known> ALL = List.of(
                new Known("00000000-0000-0000-0000-0000000000c1", "UCUM Unit", "", true, "The code of a unit. A second sentence.", "", List.of(
                        new KnownAttribute("UCUM code", "String display field", "1", "1", "The case-sensitive code."),
                        new KnownAttribute("Is special", "Boolean display field", "1", "1", ""),
                        new KnownAttribute("Factor", "Double display field", "1", "1", ""),
                        new KnownAttribute("Dimension", "Concept display field", "1", "1", ""),
                        new KnownAttribute("Dimension", "UUID display field", "1", "1", ""),
                        new KnownAttribute("Members", "Component Id list field", "0", "*", ""),
                        new KnownAttribute("Tree", "DiTree display field", "1", "1", ""))),
                new Known("00000000-0000-0000-0000-0000000000d1", "QDM.LaboratoryTestPerformed", MODEL, false, null, "QDM.QDMBaseType", List.of(
                        element("relevantPeriod", "interval<System.DateTime>"), element("components", "list<QDM.Component>"),
                        element("result", "Choice<System.Integer,interval<System.Quantity>,QDM.Practitioner,System.Integer>"),
                        element("range", "interval<System.Integer>"),
                        new KnownAttribute("status", "System.Code", "1", "1", "The status."))),
                new Known("00000000-0000-0000-0000-0000000000d2", "QDM.QDMBaseType", MODEL, false, "", "System.Any", List.of(element("id", "System.String"))),
                new Known("00000000-0000-0000-0000-0000000000d3", "QDM.Practitioner", MODEL, false, "", "", List.of(element("part", "QDM.Component"))),
                new Known("00000000-0000-0000-0000-0000000000d4", "QDM.Component", MODEL, false, "", "", List.of(element("by", "QDM.Practitioner"))));

        @Override
        public Optional<Concept> find(String kind, String id) {
            return Optional.empty();
        }

        @Override
        public Optional<Known> known(String kind, String id) {
            return ALL.stream().filter(one -> one.id().equals(id)).findFirst();
        }

        @Override
        public Optional<Known> classNamed(String model, String name) {
            return ALL.stream().filter(one -> one.model().equals(model) && one.name().equals(name)).findFirst();
        }
    }

    /** The elements of a class after its first, each as its path, how many values it takes, and its types. */
    @SuppressWarnings("unchecked")
    private static List<String> elements(Map<String, Object> logicalModel) {
        List<Map<String, Object>> elements = (List<Map<String, Object>>) ((Map<String, Object>) logicalModel.get("differential")).get("element");
        return elements.stream().skip(1).map(element -> element.get("path") + " " + ((Double) element.get("min")).intValue() + ".." + element.get("max") + " "
                + ((List<Map<String, Object>>) element.get("type")).stream().map(type -> String.valueOf(type.get("code")).replaceFirst(".*/", "#"))
                .collect(java.util.stream.Collectors.joining(" | "))).toList();
    }

    @Test
    void aParagraphThatIsOneMarkIsALogicalModelOfTheKnowledgeBase(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/classes.adoc", CLASSES)), List.of(),
                path -> List.of(), new ClassesKnown()), folder);

        assertEquals(List.of(
                "classes.adoc:16: the class \"UCUMUnit\" has a logical model already, at classes.adoc line 7; this paragraph is not written",
                "classes.adoc:19: the paragraph under [model-class=Nothing] names no pattern and no class; no logical model is written for it",
                "classes.adoc:22: the mark under [model-class=UCUMCode] names \"UCUM code\", which is no pattern and no class of a data model in the"
                        + " knowledge base; no logical model is written for it",
                "classes.adoc:7: FHIR has no type for the data type \"Component Id list\" of the field \"Members\"; the field is left out of the logical model \"UCUMUnit\"",
                "classes.adoc:7: FHIR has no type for the data type \"DiTree\" of the field \"Tree\"; the field is left out of the logical model \"UCUMUnit\"",
                "classes.adoc:10: FHIR has no type for \"interval<System.Integer>\", the type of the element \"range\"; the element is left out of the logical model"
                        + " \"TestPerformed\""), written.messages());
        assertEquals(6, written.models(), "the table's class, the pattern, the two classes named, and the two that they name");

        Map<String, Object> unit = artifact(folder, "StructureDefinition-UCUMUnit");
        assertEquals("The code of a unit. A second sentence.", unit.get("description"));
        assertEquals("http://hl7.org/fhir/StructureDefinition/Base", unit.get("baseDefinition"));
        assertEquals(List.of("UCUMUnit.ucumCode 1..1 string", "UCUMUnit.isSpecial 1..1 boolean", "UCUMUnit.factor 1..1 decimal",
                "UCUMUnit.dimension 1..1 Coding", "UCUMUnit.dimension2 1..1 uuid"), elements(unit));
        Map<String, Object> test = artifact(folder, "StructureDefinition-TestPerformed");
        assertEquals("http://hl7.org/xprod/ig/uv/classes/StructureDefinition/QDMQDMBaseType", test.get("baseDefinition"));
        assertEquals(List.of("TestPerformed.relevantPeriod 0..1 Period", "TestPerformed.components 0..* #QDMComponent",
                "TestPerformed.result[x] 0..1 integer | Range | #Maker", "TestPerformed.status 1..1 Coding"), elements(test),
                "a class the document names has the document's name wherever another class names it");
        assertEquals("http://hl7.org/fhir/StructureDefinition/Base", artifact(folder, "StructureDefinition-QDMQDMBaseType").get("baseDefinition"));
        assertEquals(List.of("QDMComponent.by 0..1 #Maker"), elements(artifact(folder, "StructureDefinition-QDMComponent")));
        assertEquals("http://hl7.org/xprod/ig/uv/classes/StructureDefinition/TestPerformed", artifact(folder, "StructureDefinition-Kept").get("baseDefinition"),
                "a class with a table can be a kind of one from the knowledge base");
        assertEquals(List.of("Kept.unit 1..1 #UCUMUnit"), elements(artifact(folder, "StructureDefinition-Kept")));

        String page = Files.readString(folder.resolve("input/pagecontent/index.xml"));
        assertTrue(page.contains("<p>Logical model: <a href=\"StructureDefinition-UCUMUnit.html\">UCUMUnit</a></p>"), page);
        assertTrue(page.contains("<p>Logical model: <a href=\"StructureDefinition-TestPerformed.html\">TestPerformed</a></p>"
                + "<p>Logical models of the classes that it names: <a href=\"StructureDefinition-QDMQDMBaseType.html\">QDMQDMBaseType</a>, "
                + "<a href=\"StructureDefinition-QDMComponent.html\">QDMComponent</a>, <a href=\"StructureDefinition-Maker.html\">Maker</a></p>"), page);
        assertFalse(page.contains("ike-class-mark-"), "the id the export gave a paragraph is not in the page: " + page);
        assertTrue(Files.readString(folder.resolve(GuideModel.SOURCES)).contains(
                "StructureDefinition-QDMQDMBaseType\t1\tid\tSystem.String\tike-documents/classes.adoc\t10\t10\n"), "a class is traced to the line that brought it");

        // a fact of the guide replaces a row of the table of types
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "type.interval<System.Integer> = Range\ntype.DiTree = string\n");
        GuideExport.Written again = GuideExport.export(new GuideSources(List.of(new GuideSources.Member("notes/classes.adoc", CLASSES)), List.of(),
                path -> List.of(), new ClassesKnown()), folder);
        assertEquals(4, again.messages().size(), again.messages().toString());
        assertTrue(elements(artifact(folder, "StructureDefinition-TestPerformed")).contains("TestPerformed.range 0..1 Range"));
    }

    @Test
    void aFolderIsTheGuideOfOneDocument(@TempDir Path folder) throws IOException {
        GuideExport.export(book(SECOND, Map.of()), folder);
        assertEquals("guides/src/docs/asciidoc/test-guide.adoc", GuideFacts.of(folder).get(GuideExport.DOCUMENT),
                "the first export states the document, by its path in its repository");
        String home = Files.readString(folder.resolve("input/pagecontent/index.xml"));

        // the card shows one topic of the document: nothing of the folder is written again from that topic alone
        GuideSources topic = new GuideSources(List.of(new GuideSources.Member("topics/src/docs/asciidoc/test/second.adoc", SECOND)), List.of());
        GuideNotDone refused = assertThrows(GuideNotDone.class, () -> GuideExport.export(topic, folder));
        assertEquals("Nothing was written. The folder " + folder + " is the guide of guides/src/docs/asciidoc/test-guide.adoc, and the card shows "
                + "topics/src/docs/asciidoc/test/second.adoc.", refused.getMessage());
        assertEquals(home, Files.readString(folder.resolve("input/pagecontent/index.xml")));
        assertTrue(Files.exists(folder.resolve("input/pagecontent/test-first.xml")), "the page of the other topic is still there");

        // the same document again is written, and so is another once a person has changed the fact
        assertEquals(5, GuideExport.export(book(SECOND, Map.of()), folder).pages());
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts).replace("document = guides/src/docs/asciidoc/test-guide.adoc",
                "document = topics/src/docs/asciidoc/test/second.adoc"));
        assertEquals("The Second Topic", GuideExport.export(topic, folder).title());
    }

    @Test
    void aDocumentWithNoModelWritesNoArtifact(@TempDir Path folder) throws IOException {
        GuideExport.Written written = GuideExport.export(book(SECOND, Map.of()), folder);
        assertEquals(0, written.models());
        assertFalse(written.sentence().contains("logical model"), written.sentence());
        assertFalse(Files.exists(folder.resolve(GuideModel.SOURCES)));
        Map<?, ?> guide = (Map<?, ?>) GuideJson.read(Files.readString(folder.resolve("input/resources/ImplementationGuide-hl7.xprod.uv.test-guide.json")));
        assertFalse(((Map<?, ?>) guide.get("definition")).containsKey("parameter"), "a guide whose facts state no root of OIDs has no such parameter");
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
