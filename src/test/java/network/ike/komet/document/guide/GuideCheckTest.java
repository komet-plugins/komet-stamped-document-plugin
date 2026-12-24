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

    /**
     * The messages are those HL7's publisher 3.0.11 wrote on 2026-12-24 for the ten classes of the
     * ANF ballot with one type misspelled: the type of the first attribute of Repetition.
     */
    @Test
    void aMessageAboutAnArtifactIsTracedToTheLineThatStatesItsType(@TempDir Path folder) throws IOException {
        report(folder, 2, 3, """
                ERROR: StructureDefinition-Repetition.html: The reference Mesure could not be resolved
                ERROR: en/StructureDefinition-Repetition-definitions.html#/html/body/div/div/div/div/div/div/div/table/tr/td/a at Line 272, column 360: The link 'Mesure.html' for "Mesure" cannot be resolved

                == input/resources/StructureDefinition-Repetition.json ==
                WARNING: StructureDefinition/Repetition: StructureDefinition.snapshot.element[1].type[0].code: No definition could be found for URL value 'Mesure'
                WARNING: StructureDefinition/Repetition: StructureDefinition.differential.element[1].type[0].code: No definition could be found for URL value 'Mesure'
                WARNING: StructureDefinition/Repetition: StructureDefinition.differential.element[2].short: A message about the second attribute, and not about its type
                WARNING: StructureDefinition/Repetition: StructureDefinition: A message about the whole artifact""",
                "No publication request found", "== Suppressed Messages ==\n");
        Files.writeString(folder.resolve(GuideModel.SOURCES), """
                artifact\telement\tname\ttype\tsource\tline\ttype line
                StructureDefinition-Measure\t0\tMeasure\t\tike-documents/anfb/data-structures.adoc\t40\t40
                StructureDefinition-Measure\t1\tlowerBound\tfloat\tike-documents/anfb/data-structures.adoc\t43\t44
                StructureDefinition-Repetition\t0\tRepetition\t\tike-documents/anfb/data-structures.adoc\t99\t99
                StructureDefinition-Repetition\t1\tperiodStart\tMesure\tike-documents/anfb/data-structures.adoc\t102\t103
                StructureDefinition-Repetition\t2\tperiodDuration\tMeasure\tike-documents/anfb/data-structures.adoc\t107\t108
                """);

        GuideCheck.Found found = GuideCheck.read(folder);

        List<GuideCheck.Message> messages = found.messages();
        assertEquals(7, messages.size(), messages.toString());
        assertEquals("ike-documents/anfb/data-structures.adoc:103", messages.get(0).source(), "the artifact's page, and the type the publisher names");
        assertEquals("ike-documents/anfb/data-structures.adoc:103", messages.get(1).source(), "a page beside the artifact's page, and the link's target");
        assertEquals("", messages.get(2).source(), "the warning of the test name is about no artifact");
        assertEquals("ike-documents/anfb/data-structures.adoc:103", messages.get(3).source(),
                "an element of the snapshot has no number of the table's, so the type the message quotes is looked for");
        assertEquals("ike-documents/anfb/data-structures.adoc:103", messages.get(4).source(), "the element by its number, and the line of its type");
        assertEquals("ike-documents/anfb/data-structures.adoc:107", messages.get(5).source(), "the element by its number, and the line of its name");
        assertEquals("ike-documents/anfb/data-structures.adoc:99", messages.get(6).source(), "the line that names the artifact's class");
        assertTrue(CheckGuideCommand.description(messages.get(4)).endsWith("\nIn the IKE Document: anfb/data-structures.adoc, line 103"),
                CheckGuideCommand.description(messages.get(4)));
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
    void thePublisherIsGivenHl7sServerByNameSoThatNoRegistryIsAsked(@TempDir Path folder) throws IOException {
        GuideCheck.Tools tools = new GuideCheck.Tools(Path.of("/programs/publisher.jar"), Path.of("/programs/java"), null);
        assertTrue(GuideFacts.start(folder, "A Test Guide", "test-guide.adoc"));
        assertEquals("https://tx.fhir.org", GuideCheck.server(GuideFacts.of(folder)), "a guide whose facts say nothing of a server");
        assertEquals(List.of("/programs/java", "-Xmx6g", "-Djdk.xml.maxGeneralEntitySizeLimit=0",
                "-Djdk.xml.totalEntitySizeLimit=0", "-jar", "/programs/publisher.jar", "-ig", folder.toString(), "-tx", "https://tx.fhir.org"),
                GuideCheck.command(tools, folder, GuideCheck.server(GuideFacts.of(folder))));

        // a document that is not public: a fact turns the server off, and the publisher is given its own word for none
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "terminology-server = none\n");
        assertEquals("", GuideCheck.server(GuideFacts.of(folder)));
        assertEquals(List.of("/programs/java", "-Xmx6g", "-Djdk.xml.maxGeneralEntitySizeLimit=0",
                "-Djdk.xml.totalEntitySizeLimit=0", "-jar", "/programs/publisher.jar", "-ig", folder.toString(), "-tx", "n/a"),
                GuideCheck.command(tools, folder, GuideCheck.server(GuideFacts.of(folder))));
    }

    @Test
    void aRunWithNoTerminologyServerSaysThatNoCodeWasChecked(@TempDir Path folder) throws IOException {
        report(folder, 4, 0, "", "<table class=\"grid\">\n <tr><td>package-id</td><td>local.xprod.uv.anf</td></tr>\n</table>\n"
                + "<span title=\"404 Not Found\">This IG has never been published</span>", "== Suppressed Messages ==\n");
        GuideCheck.Found asked = GuideCheck.read(folder);
        assertTrue(asked.codesChecked(), "a folder with no facts is one that HL7's server was asked for");
        assertTrue(asked.summary().contains("Terminology server: https://tx.fhir.org"), String.join("\n", asked.summary()));
        assertTrue(asked.summary().contains("  1. No errors and no broken links: no"), String.join("\n", asked.summary()));

        assertTrue(GuideFacts.start(folder, "A Test Guide", "test-guide.adoc"));
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "terminology-server = none\n");
        GuideCheck.Found found = GuideCheck.read(folder);
        assertFalse(found.codesChecked());
        assertEquals("HL7's publisher 3.0.11 counted 4 errors, 1 warning and 0 broken links in local.xprod.uv.anf 1.0.0-ballot."
                + " No terminology server was asked, so no code was checked. Each is in Warnings and Errors, with its line.", found.sentence());
        assertTrue(found.summary().contains("Terminology server: none, by the fact terminology-server. No code was checked."), String.join("\n", found.summary()));
        assertTrue(found.summary().contains("  1. No errors and no broken links: not known, because no code was checked"), String.join("\n", found.summary()));

        // with no error either, a guide whose codes were not checked has not passed
        report(folder, 0, 0, "", "<table class=\"grid\">\n <tr><td>package-id</td><td>local.xprod.uv.anf</td></tr>\n</table>\n"
                + "<span title=\"404 Not Found\">This IG has never been published</span>", "== Suppressed Messages ==\n");
        assertTrue(GuideCheck.read(folder).clean());
        assertFalse(GuideCheck.read(folder).passes());
    }

    /** The publisher's file of members is in the form that publisher 3.0.11 wrote on 2026-12-24: each value set twice, with its version. */
    @Test
    void theMembersOfAConceptSetAreCountedAgainstTheServers(@TempDir Path folder) throws IOException {
        report(folder, 0, 0, "", "<table class=\"grid\">\n <tr><td>package-id</td><td>local.xprod.uv.anf</td></tr>\n</table>\n"
                + "<span title=\"404 Not Found\">This IG has never been published</span>", "== Suppressed Messages ==\n");
        assertEquals(List.of(), GuideCheck.read(folder).members(), "a guide with no concept set has no count");
        assertFalse(GuideCheck.read(folder).sentence().contains("were counted"));

        StringBuilder known = new StringBuilder("value set\tsystem\tcode\tname\nSame\ts\t1\tOne\nSame\tr\t1\tOne of another system\n"
                + "Differs\ts\t1\tOne\nDiffers\ts\t2\tTwo\nNone\ts\t1\tOne\nPartial\ts\t1\tOne\n");
        Files.writeString(folder.resolve(GuideValues.MEMBERS), known);
        StringBuilder more = new StringBuilder();
        for (int i = 10; i < 22; i++) {
            more.append(",{\"system\":\"s\",\"code\":\"").append(i).append("\",\"display\":\"Number ").append(i).append("\"}");
        }
        String same = "{\"resource\":{\"url\":\"http://x/ValueSet/Same\",\"version\":\"1\",\"expansion\":{\"total\":2,\"contains\":["
                + "{\"system\":\"s\",\"code\":\"1\",\"display\":\"One\",\"contains\":[{\"system\":\"r\",\"code\":\"1\"}]}]}}}";
        Files.writeString(folder.resolve(GuideCheck.EXPANSIONS), "{\"entry\":[" + same + "," + same
                + ",{\"resource\":{\"url\":\"http://x/ValueSet/Differs\",\"expansion\":{\"total\":13,\"contains\":[{\"system\":\"s\",\"code\":\"1\"}" + more + "]}}}"
                + ",{\"resource\":{\"url\":\"http://x/ValueSet/Partial\",\"expansion\":{\"total\":5000,\"contains\":[{\"system\":\"s\",\"code\":\"9\"}]}}}"
                + ",{\"resource\":{\"url\":\"http://x/ValueSet/NotAsked\",\"expansion\":{\"total\":0}}}]}");
        GuideCheck.Found found = GuideCheck.read(folder);
        assertEquals(List.of(
                "Members of the value set \"Same\": 2 in the knowledge base and 2 at HL7's server, the same 2.",
                "Members of the value set \"Differs\": 2 in the knowledge base and 13 at HL7's server. In the knowledge base alone: 2 Two."
                        + " At HL7's server alone: 10 Number 10; 11 Number 11; 12 Number 12; 13 Number 13; 14 Number 14; 15 Number 15; 16 Number 16;"
                        + " 17 Number 17; 18 Number 18; 19 Number 19, and 2 more.",
                "Members of the value set \"None\": 1 in the knowledge base. HL7's server gave no members.",
                "Members of the value set \"Partial\": 1 in the knowledge base and 5000 at HL7's server."),
                found.members().stream().map(GuideCheck.Members::sentence).toList(),
                "no member is named for a list that is not whole");
        assertTrue(found.sentence().endsWith("The members of 4 value sets were counted against HL7's server: 1 agrees and 3 differ."), found.sentence());
        assertTrue(found.summary().containsAll(found.members().stream().map(GuideCheck.Members::sentence).toList()));
        assertEquals(0, found.errors(), "a difference is no error of the guide");

        assertTrue(GuideFacts.start(folder, "A Test Guide", "test-guide.adoc"));
        Path facts = folder.resolve(GuideFacts.FILE);
        Files.writeString(facts, Files.readString(facts) + "terminology-server = none\n");
        found = GuideCheck.read(folder);
        assertTrue(found.sentence().endsWith("No terminology server was asked, so the members of no value set were counted."), found.sentence());
        assertTrue(found.summary().stream().noneMatch(line -> line.startsWith("Members of the value set")));
    }

    /**
     * The first message is the one HL7's publisher 3.0.11 wrote on 2026-12-23 for a SNOMED CT code
     * that was made up, with the code changed to one of this value set's; the others are in its form.
     */
    @Test
    void aMessageAboutACodeIsTracedToTheLineThatNamesItsConcept(@TempDir Path folder) throws IOException {
        report(folder, 1, 0, """

                == input/resources/ValueSet-StatementType.json ==
                ERROR: ValueSet/StatementType: ValueSet.compose.include[0].concept[1]: The code '38564400' is not valid in the system http://snomed.info/sct (Unknown code '38564400' in the CodeSystem 'http://snomed.info/sct' version 'http://snomed.info/sct/900000000000207008/version/20260701' (International Edition))
                WARNING: ValueSet/StatementType: ValueSet.compose.include[0]: A message about all the codes of one code system
                WARNING: ValueSet/StatementType: ValueSet: A message that quotes the code '398166005' and names no place

                == input/resources/CodeSystem-concepts-temporary.json ==
                WARNING: CodeSystem/concepts-temporary: CodeSystem.concept[1]: A message about one code of the guide's own code system
                WARNING: CodeSystem/concepts-temporary: CodeSystem: A message about the whole code system""",
                "No publication request found", "== Suppressed Messages ==\n");
        Files.writeString(folder.resolve(GuideModel.SOURCES), """
                artifact\telement\tname\ttype\tsource\tline\ttype line
                StructureDefinition-ANFStatement\t0\tANFStatement\t\tike-documents/anfb/statement-model.adoc\t50\t50
                StructureDefinition-ANFStatement\t1\ttype\tLogicalExpression\tike-documents/anfb/statement-model.adoc\t55\t56
                ValueSet-StatementType\t0\tStatementType\t\tike-documents/anfb/statement-model.adoc\t72\t72
                ValueSet-StatementType\t1\tcompose.include[0].concept[0]\t398166005\tike-documents/anfb/statement-model.adoc\t73\t73
                ValueSet-StatementType\t2\tcompose.include[0].concept[1]\t38564400\tike-documents/anfb/statement-model.adoc\t74\t74
                ValueSet-StatementType\t3\tcompose.include[1].concept[0]\ta5ecc25a-6f49-561d-b4a2-0bdd8e927634\tike-documents/anfb/statement-model.adoc\t75\t75
                CodeSystem-concepts-temporary\t0\tconcepts-temporary\t\tike-documents/anfb/statement-model.adoc\t75\t75
                CodeSystem-concepts-temporary\t1\tconcept[0]\ta5ecc25a-6f49-561d-b4a2-0bdd8e927634\tike-documents/anfb/statement-model.adoc\t75\t75
                CodeSystem-concepts-temporary\t2\tconcept[1]\t2f9582c4-1e3b-59e8-8966-bef94569461f\tike-documents/anfb/circumstance-model.adoc\t31\t31
                """);

        List<GuideCheck.Message> messages = GuideCheck.read(folder).messages();

        assertEquals(6, messages.size(), messages.toString());
        assertEquals("ike-documents/anfb/statement-model.adoc:74", messages.get(0).source(), "the member by its place in the value set");
        assertEquals("", messages.get(1).source(), "the warning of the test name is about no artifact");
        assertEquals("ike-documents/anfb/statement-model.adoc:72", messages.get(2).source(), "all the codes of one code system: the line that names the value set");
        assertEquals("ike-documents/anfb/statement-model.adoc:73", messages.get(3).source(), "the member by the code the message quotes");
        assertEquals("ike-documents/anfb/circumstance-model.adoc:31", messages.get(4).source(), "a code of the guide's own code system, where it is first named");
        assertEquals("ike-documents/anfb/statement-model.adoc:75", messages.get(5).source(), "the whole code system: where its first code is named");
        assertTrue(CheckGuideCommand.description(messages.get(0)).endsWith("\nIn the IKE Document: anfb/statement-model.adoc, line 74"),
                CheckGuideCommand.description(messages.get(0)));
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
