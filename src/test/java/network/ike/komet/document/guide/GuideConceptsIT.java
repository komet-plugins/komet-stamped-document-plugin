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

import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Calculators;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.terms.KernelConcept;
import dev.ikm.tinkar.terms.KernelPattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A concept that an IKE Document names, as the export of an HL7 guide reads it from an open
 * knowledge base: the starter set, loaded into a store in memory. The starter set has no code of
 * SNOMED CT, LOINC or RxNorm, so each of its concepts is a code of the guide's own code system.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GuideConceptsIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");

    /** The starter set's concept for the kind of circumstance of a performance. */
    private static final String PERFORMANCE = "a5ecc25a-6f49-561d-b4a2-0bdd8e927634";

    private GuideConcepts concepts;

    @BeforeAll
    void setupDatabase() {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
        concepts = GuideConcepts.of(Calculators.View.Default());
    }

    @AfterAll
    void teardownDatabase() {
        ModuleResidence.clear();
        EntityBoundaries.clear();
        PrimitiveData.stop();
    }

    @Test
    void aConceptIsReadWithItsNameItsDefinitionAndItsLeastUuid() {
        GuideConcepts.Concept performance = concepts.find("uuid", PERFORMANCE).orElseThrow();
        assertEquals(PERFORMANCE, performance.id());
        assertEquals("Performance circumstance", performance.name());
        assertTrue(performance.definition().startsWith("A circumstance kind: what was determined about the topic"), performance.definition());
        assertTrue(performance.active());
        assertFalse(performance.isPublic(), "no public code system has the concept");
        assertNull(performance.system());
        assertEquals(Optional.of(performance), concepts.find("id", PERFORMANCE), "the kind id is read as a UUID first");

        // a concept with several UUIDs is one concept by any of them, and its code is the least,
        // by the rule the knowledge base has for the one UUID of a public id
        UUID[] uuids = KernelConcept.SCTID.publicId().asUuidArray();
        assertTrue(uuids.length > 1, List.of(uuids).toString());
        for (UUID uuid : uuids) {
            assertEquals(KernelConcept.SCTID.publicId().leastUuid().toString(), concepts.find("uuid", uuid.toString()).orElseThrow().id());
        }
    }

    @Test
    void aPatternIsAClassWithAnAttributeForEachField() {
        GuideConcepts.Known unit = concepts.known("uuid", "8c58323f-a861-536d-81bf-b22b047ed435").orElseThrow();
        assertTrue(unit.pattern());
        assertEquals("UCUM Unit", unit.name(), "the pattern's name, with no word Pattern and no word in brackets after it");
        assertTrue(unit.description().startsWith("What UCUM says of one unit"), unit.description());
        assertEquals("", unit.base());
        assertEquals(11, unit.attributes().size());
        GuideConcepts.KnownAttribute code = unit.attributes().getFirst();
        assertEquals("UCUM code", code.name());
        assertEquals("String display field", code.type());
        assertEquals("1", code.min());
        assertEquals("1", code.max());
        assertTrue(code.description().startsWith("The code UCUM gives a unit"), code.description());
        assertEquals(Optional.empty(), concepts.known("uuid", PERFORMANCE), "a concept that is no class of a data model");
        assertEquals(Optional.empty(), concepts.known("uuid", "00000000-0000-0000-0000-000000000001"));
        assertEquals(Optional.empty(), concepts.classNamed("", "UCUM Unit"), "a pattern is no class of a data model");
        assertEquals(Optional.empty(), concepts.set("uuid", PERFORMANCE), "a Komet with no concept sets has no reader of them");
    }

    @Test
    void whatTheKnowledgeBaseHasNoConceptForIsNotFound() {
        assertEquals(Optional.empty(), concepts.find("uuid", "00000000-0000-0000-0000-000000000001"), "an id of nothing");
        assertEquals(Optional.empty(), concepts.find("uuid", "not-a-uuid"), "an identifier that is not one of its kind");
        assertEquals(Optional.empty(), concepts.find("sctid", "398166005"), "a SNOMED CT concept, in a knowledge base with no SNOMED CT");
        assertEquals(Optional.empty(), concepts.find("nid", "17"), "a nid is no public identifier");
        assertEquals(Optional.empty(), concepts.find("uuid", KernelPattern.DESCRIPTION_PATTERN.publicId().asUuidArray()[0].toString()),
                "a pattern is not a concept");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aConceptOfTheStarterSetIsACodeOfTheGuidesOwnCodeSystem(@TempDir Path folder) throws IOException {
        GuideSources document = new GuideSources(List.of(new GuideSources.Member("notes/kinds.adoc", List.of(
                "= Kinds",
                "",
                "The kinds of circumstance, of which k:uuid=" + PERFORMANCE + " is one.",
                "",
                ".Kinds of circumstance",
                "[value-set=Kinds]",
                "* k:uuid=" + PERFORMANCE + "[Performance]",
                "* k:uuid=00000000-0000-0000-0000-000000000001[Nothing]"))), List.of(), path -> List.of(), concepts);

        GuideExport.Written written = GuideExport.export(document, folder);

        assertEquals(List.of("kinds.adoc:8: the concept \"Nothing\", written k:uuid=00000000-0000-0000-0000-000000000001, is not in the knowledge base;"
                + " it is left out of the value set \"Kinds\""), written.messages());
        assertEquals(1, written.valueSets());
        assertEquals(1, written.codeSystems());
        Map<String, Object> set = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/ValueSet-Kinds.json")));
        assertEquals(List.of(Map.of("system", "http://hl7.org/xprod/ig/uv/kinds/CodeSystem/concepts-temporary",
                        "concept", List.of(Map.of("code", PERFORMANCE, "display", "Performance circumstance")))),
                ((Map<String, Object>) set.get("compose")).get("include"), "the name is the knowledge base's, and not the label of the mark");
        assertEquals("The kinds of circumstance, of which Performance circumstance is one.", set.get("description"),
                "a mark with no label is written as the name the knowledge base has");
        assertFalse(set.containsKey("copyright"), "a value set with no code of SNOMED CT or LOINC has no statement of HL7's");
        Map<String, Object> system = (Map<String, Object>) GuideJson.read(Files.readString(folder.resolve("input/resources/CodeSystem-concepts-temporary.json")));
        Map<String, Object> code = ((List<Map<String, Object>>) system.get("concept")).getFirst();
        assertEquals(PERFORMANCE, code.get("code"));
        assertTrue(String.valueOf(code.get("definition")).startsWith("A circumstance kind: what was determined about the topic"), String.valueOf(code));
    }
}
