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

import network.ike.komet.document.DocumentCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What HL7's publisher reported, read from files shaped as publisher 3.0.11 writes them, and each
 * message about a page traced to its line of the IKE Document. The files here are cut down from a
 * run of 2026-12-23 on a guide with two faults put in on purpose.
 */
class GuideCheckTest {

    private static final List<String> SECOND = List.of(
            "[[test-second]]",
            "= The Second Topic",
            "",
            "The second topic.",
            "",
            "== Section With a Broken Link",
            "",
            "A sentence before the fault.",
            "The fault is link:no-such-page.html[a link to a page that does not exist].",
            "A sentence after the fault.");

    /** Writes a guide's folder as an export and a run of the publisher leave it. */
    private static void report(Path folder, int errors, int brokenLinks, String messages, String request, String silenced) throws IOException {
        Files.createDirectories(folder.resolve("output/en"));
        Files.createDirectories(folder.resolve("ike-documents/test"));
        Files.createDirectories(folder.resolve("input"));
        Files.writeString(folder.resolve("output/qa.json"), """
                {
                  "url" : "http://hl7.org/xprod/ig/uv/anf/ImplementationGuide/hl7.xprod.uv.anf",
                  "package-id" : "local.xprod.uv.anf",
                  "ig-ver" : "1.0.0-ballot",
                  "dateISO8601" : "2026-12-23T17:20:33-08:00",
                  "errs" : %d,
                  "warnings" : 1,
                  "hints" : 3,
                  "broken-links" : %d,
                  "version" : "5.0.0"
                }
                """.formatted(errors, brokenLinks));
        Files.writeString(folder.resolve("output/qa.txt"), """
                AnalysisNormalForm : Validation Results
                =========================================

                IG Publisher Version: 3.0.11
                </table>

                == n/a ==
                WARNING: ImplementationGuide.id: The Implementation Guide Resource id should be local.xprod.uv.anf
                %s

                == input/resources/ImplementationGuide-hl7.xprod.uv.anf.json ==
                INFORMATION: ImplementationGuide/hl7.xprod.uv.anf: ImplementationGuide.definition.parameter[1].code: Reference to experimental CodeSystem
                INFORMATION: ImplementationGuide/hl7.xprod.uv.anf: ImplementationGuide.definition.parameter[2].code: Reference to experimental CodeSystem
                INFORMATION: Resource: The resource ImplementationGuide/hl7.xprod.uv.anf could usefully have an OID assigned
                """.formatted(messages));
        Files.writeString(folder.resolve("output/qa.html"), "<table><tr><td><a href=\"x\">Publication Request</a>:</td><td>" + request
                + "</td></tr>\n <tr><td>Supressed Messages:</td><td>No Suppressed Issues</td></tr></table>");
        // the built page: the publisher names a line of it, and the named anchor above that line is the section
        StringBuilder page = new StringBuilder();
        for (int line = 1; line <= 180; line++) {
            page.append(line == 172 ? "<a name=\"_section_with_a_broken_link\"> </a><h3>Section With a Broken Link</h3>"
                    : line == 178 ? "The fault is <a href=\"no-such-page.html\">a link to a page that does not exist</a>." : "<p>.</p>").append('\n');
        }
        Files.writeString(folder.resolve("output/en/test-second.html"), page);
        Files.writeString(folder.resolve(GuideExport.PLACES), """
                page\tanchor\tsource\tline
                test-second.html\t\tike-documents/test/second.adoc\t2
                test-second.html\t_section_with_a_broken_link\tike-documents/test/second.adoc\t6
                """);
        Files.writeString(folder.resolve("ike-documents/test/second.adoc"), String.join("\n", SECOND) + "\n");
        Files.writeString(folder.resolve(GuideExport.SILENCED), silenced);
    }

    @Test
    void aMessageAboutAPageIsTracedToItsLineOfTheDocument(@TempDir Path folder) throws IOException {
        report(folder, 2, 1, """
                ERROR: There is no jira specification file defined with the expected name of OTHER-anf in the xml folder of the  https://github.com/HL7/Jira-Spec-Artifacts project.
                ERROR: en/test-second.html#/html/body/div/div/div/div/div/div/div/p/a at Line 178, column 20: The link 'no-such-page.html' for "a link to a page that does not exist" cannot be resolved""",
                "<table class=\"grid\">\n <tr><td>package-id</td><td>local.xprod.uv.anf</td></tr>\n</table>\n<span title=\"404 Not Found\">This IG has never been published</span>",
                "== Suppressed Messages ==\n");

        GuideCheck.Found found = GuideCheck.read(folder);

        assertEquals("local.xprod.uv.anf 1.0.0-ballot", found.packageName());
        assertEquals("3.0.11", found.publisher());
        assertEquals(2, found.errors());
        assertEquals(1, found.warnings());
        assertEquals(1, found.brokenLinks());
        // errors first, then warnings, as a reader wants them
        assertEquals(List.of("ERROR", "ERROR", "WARNING"), found.messages().stream().map(GuideCheck.Message::level).toList());
        GuideCheck.Message link = found.messages().get(1);
        assertEquals("ike-documents/test/second.adoc:9", link.source(), "the one line of the section that states the link");
        assertEquals("", found.messages().get(0).source(), "a message about no page has no line");
        assertEquals("HL7's publisher reports an error", CheckGuideCommand.title(link));
        assertTrue(CheckGuideCommand.description(link).endsWith("cannot be resolved\nIn the IKE Document: test/second.adoc, line 9"),
                CheckGuideCommand.description(link));
        assertEquals("HL7's publisher reports a warning", CheckGuideCommand.title(found.messages().get(2)));
        assertEquals("test/second.adoc, line 9: a cross reference to nothing", GuideCommands.place("test/second.adoc:9: a cross reference to nothing"));
        assertEquals("a heading is at a level a page does not have", GuideCommands.place("a heading is at a level a page does not have"));
        // the two messages about a parameter are one kind, said once with how many
        assertEquals(List.of(2, 1), List.copyOf(found.informations().values()));
        assertTrue(found.informations().keySet().iterator().next().contains("parameter[n].code"));

        assertFalse(found.clean());
        assertTrue(found.requestClear(), found.request());
        assertFalse(found.passes());
        assertEquals("HL7's publisher 3.0.11 counted 2 errors, 1 warning and 1 broken link in local.xprod.uv.anf 1.0.0-ballot."
                + " Each is in Warnings and Errors, with its line.", found.sentence());
        assertTrue(found.summary().contains("  1. No errors and no broken links: no"), String.join("\n", found.summary()));
    }

    @Test
    void aLineThePublisherNamesWithNoQuotedTargetIsTracedToItsSection(@TempDir Path folder) throws IOException {
        report(folder, 1, 0, "ERROR: en/test-second.html#/html/body/div/p at Line 175, column 4: The element p is not allowed here",
                "No publication request found", "== Suppressed Messages ==\n");
        GuideCheck.Found found = GuideCheck.read(folder);
        assertEquals("ike-documents/test/second.adoc:6, in the section that starts at that line", found.messages().getFirst().source());
        assertFalse(found.requestClear(), "a guide with no request has not passed the second condition");
    }

    @Test
    void aGuidePassesWithNoErrorAClearRequestAndAReasonForEachSilencedMessage(@TempDir Path folder) throws IOException {
        report(folder, 0, 0, "", "<table class=\"grid\">\n <tr><td>package-id</td><td>local.xprod.uv.anf</td></tr>\n <tr><td>version</td><td>1.0.0-ballot</td></tr>\n</table>\n"
                        + "<span title=\"404 Not Found\">This IG has never been published</span> <img src=\"information.png\"/>",
                "== Suppressed Messages ==\n# The id is HL7's until HL7 gives the name.\nThe Implementation Guide Resource id should be local.xprod.uv.anf\n");
        GuideCheck.Found found = GuideCheck.read(folder);
        assertTrue(found.passes(), String.join("\n", found.summary()));
        assertEquals("package-id: local.xprod.uv.anf\nversion: 1.0.0-ballot\nThis IG has never been published", found.request(),
                "each item of the request is a line, its name and what the request states for it");
        assertTrue(found.summary().contains("     version: 1.0.0-ballot"), String.join("\n", found.summary()));
        assertEquals(1, found.silenced());

        // the same message with no reason above it: the third condition fails
        Files.writeString(folder.resolve(GuideExport.SILENCED), "== Suppressed Messages ==\nThe Implementation Guide Resource id should be local.xprod.uv.anf\n");
        GuideCheck.Found bare = GuideCheck.read(folder);
        assertEquals(1, bare.unexplained());
        assertFalse(bare.passes());
    }

    @Test
    void aFolderWithNoReportSaysSo(@TempDir Path folder) {
        GuideNotDone none = assertThrows(GuideNotDone.class, () -> GuideCheck.read(folder));
        assertEquals("HL7's publisher has not finished a run in " + folder + ".", none.getMessage());
    }

    @Test
    void thePublisherIsNotRunUnderOneOfHl7sNamesUnlessTheFactsSayTo(@TempDir Path folder) throws IOException {
        assertTrue(GuideFacts.start(folder, "A Test Guide", "test-guide.adoc"));
        assertFalse(GuideFacts.start(folder, "Another Title", "test-guide.adoc"), "the facts are started once");
        GuideCheck.refuseToSend(GuideFacts.of(folder));

        Path file = folder.resolve(GuideFacts.FILE);
        String trial = Files.readString(file);
        Files.writeString(file, trial.replace("package-id = local.xprod.uv.test-guide", "package-id = hl7.xprod.uv.test-guide"));
        GuideFacts named = GuideFacts.of(folder);
        assertTrue(named.sendsUsageStatistics());
        GuideNotDone refused = assertThrows(GuideNotDone.class, () -> GuideCheck.refuseToSend(named));
        assertTrue(refused.getMessage().startsWith("HL7's publisher was not run: the guide is the package hl7.xprod.uv.test-guide"), refused.getMessage());
        assertTrue(refused.list().getLast().contains("send-usage-statistics = yes"), refused.list().toString());

        Files.writeString(file, Files.readString(file) + "\nsend-usage-statistics = yes\n");
        GuideCheck.refuseToSend(GuideFacts.of(folder));
    }

    @Test
    void factsOfOneFileStandWhereAnotherStatesNone(@TempDir Path folder) throws IOException {
        Files.createDirectories(folder.resolve("ike-documents"));
        Files.writeString(folder.resolve("ike-documents/hl7.properties"), "package-id = hl7.xprod.uv.anf\nversion = 1.0.0-ballot\n");
        Files.writeString(folder.resolve(GuideFacts.FILE), "extends = hl7.properties\npackage-id = local.xprod.uv.anf\n");
        GuideFacts facts = GuideFacts.of(folder);
        assertEquals("local.xprod.uv.anf", facts.get("package-id"));
        assertEquals("1.0.0-ballot", facts.get("version"));
        GuideNotDone missing = assertThrows(GuideNotDone.class, () -> facts.get("canonical"));
        assertTrue(missing.getMessage().startsWith("The facts of the guide have no value for canonical."), missing.getMessage());
    }

    @Test
    void aMachineWithoutThePublisherIsToldWhereKometLooks(@TempDir Path home) {
        String before = System.getProperty(GuideCheck.HOME);
        System.setProperty(GuideCheck.HOME, home.toString());
        try {
            GuideNotDone none = assertThrows(GuideNotDone.class, GuideCheck.Tools::find);
            assertEquals("HL7's publisher is not on this machine. Komet looks for publisher.jar in " + home + ".", none.getMessage());
        } finally {
            if (before == null) {
                System.clearProperty(GuideCheck.HOME);
            } else {
                System.setProperty(GuideCheck.HOME, before);
            }
        }
    }

    @Test
    void theTwoCommandsAreInTheCardsMenu() {
        assertEquals("Export HL7 Guide\u2026", DocumentCommand.provided(ExportGuideCommand.ID).orElseThrow().label());
        assertEquals("Check HL7 Guide", DocumentCommand.provided(CheckGuideCommand.ID).orElseThrow().label());
        List<String> ids = DocumentCommand.provided(DocumentCommand.Place.CARD).stream().map(DocumentCommand::id).toList();
        assertTrue(ids.containsAll(List.of(ExportGuideCommand.ID, CheckGuideCommand.ID)), ids.toString());
    }
}
