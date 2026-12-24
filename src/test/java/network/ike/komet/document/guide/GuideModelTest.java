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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A class of a guide's logical model as its artifact, in the form HL7's publisher 3.0.11 accepted
 * for the ten classes of the ANF ballot: the class as the first element, an abstract class and
 * its kinds, a reference, a choice of types under one name, and a type's name as a fact states it.
 */
class GuideModelTest {

    private static final String TOPIC = "network.ike.lab/anfb/circumstance-model.adoc";

    private static final GuideModel.ModelClass CIRCUMSTANCE = new GuideModel.ModelClass("Circumstance", null, true,
            "The abstract Circumstance class defines the default data of any circumstance.", TOPIC, 51, List.of(
            new GuideModel.Attribute("timing", "Measure", 1, "1", "Captures a time or a time range. A second sentence.", TOPIC, 56, 57),
            new GuideModel.Attribute("purpose", "LogicalExpression", 0, "*", "The reason for a performance or a request", TOPIC, 61, 62)));

    private static final GuideModel.ModelClass REQUEST = new GuideModel.ModelClass("RequestCircumstance", "Circumstance", false,
            "The RequestCircumstance class specifies how a requested action is to be performed.", TOPIC, 79, List.of(
            new GuideModel.Attribute("requestedParticipant", "Reference", 0, "*", "Who performs the action.", TOPIC, 89, 90)));

    private static final GuideModel.ModelClass STATEMENT = new GuideModel.ModelClass("ANFStatement", null, false,
            "The ANFStatement class is the main class of the model.", "network.ike.lab/anfb/statement-model.adoc", 50, List.of(
            new GuideModel.Attribute("id", "Identifier", 1, "1", "Unique identifier of the statement.", "network.ike.lab/anfb/statement-model.adoc", 55, 56),
            new GuideModel.Attribute("author", "Practitioner", 0, "*", "The authoring practitioners.", "network.ike.lab/anfb/statement-model.adoc", 70, 71),
            new GuideModel.Attribute("circumstance", "CircumstanceChoice", 1, "1", "A choice of circumstance.", "network.ike.lab/anfb/statement-model.adoc", 95, 96),
            new GuideModel.Attribute("weight", "float", 0, "1", "", "network.ike.lab/anfb/statement-model.adoc", 100, 101)));

    /** The model of a document with three tables, and a list that states the choice of circumstance. */
    private static final GuideModel.Model MODEL = new GuideModel.Model(List.of(STATEMENT, CIRCUMSTANCE, REQUEST),
            Map.of("CircumstanceChoice", List.of("RequestCircumstance", "Circumstance")));

    /** A model with the classes named and no attributes, for the settling of a type's name. */
    private static GuideModel.Model of(String... names) {
        return new GuideModel.Model(java.util.Arrays.stream(names)
                .map(name -> new GuideModel.ModelClass(name, null, false, "", TOPIC, 1, List.of())).toList(), Map.of());
    }

    /** The facts of a guide, as a person writes them in its folder. */
    private static GuideFacts facts(Path folder, String... more) throws IOException {
        Path file = folder.resolve(GuideFacts.FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                canonical = http://hl7.org/xprod/ig/uv/anf
                fhir-version = 5.0.0
                status = active
                type.float = decimal
                type.Practitioner = Reference(Practitioner)
                type.Interval = Period | Timing
                """ + String.join("\n", more) + "\n");
        return GuideFacts.of(folder);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> elements(Map<String, Object> artifact) {
        return (List<Map<String, Object>>) ((Map<String, Object>) artifact.get("differential")).get("element");
    }

    @Test
    void anAttributeWithAValueSetIsBoundAndTheClassesOfItsTypeCanBeBound(@TempDir Path folder) throws IOException {
        GuideModel.Model bound = new GuideModel.Model(MODEL.classes(), MODEL.choices(), Map.of(
                "Circumstance.purpose", new GuideModel.Binding("Purposes", "extensible"),
                "ANFStatement.circumstance", new GuideModel.Binding("Kinds", "required"),
                "ANFStatement.weight", new GuideModel.Binding("Weights", "example")));

        assertEquals(java.util.Set.of("RequestCircumstance", "Circumstance"), bound.boundTypes(),
                "each class of a choice that is the type of a bound attribute; a type that is no class of the model is FHIR's to mark");
        assertEquals(java.util.Set.of(), MODEL.boundTypes());
        Map<String, Object> circumstance = GuideModel.artifact(CIRCUMSTANCE, bound, facts(folder));
        assertEquals(Map.of("strength", "extensible", "valueSet", "http://hl7.org/xprod/ig/uv/anf/ValueSet/Purposes"), elements(circumstance).get(2).get("binding"));
        assertNull(elements(circumstance).get(1).get("binding"), "an attribute with no value set has no binding");
        assertEquals(List.of(Map.of("url", "http://hl7.org/fhir/StructureDefinition/structuredefinition-type-characteristics", "valueCode", "can-bind")),
                circumstance.get("extension"));
        assertFalse(GuideModel.artifact(STATEMENT, bound, facts(folder)).containsKey("extension"));
        assertFalse(GuideModel.artifact(CIRCUMSTANCE, MODEL, facts(folder)).containsKey("extension"), "a model with no value set marks no class");
    }

    @Test
    void aClassIsALogicalModelWithItsAttributesAsElements(@TempDir Path folder) throws IOException {
        Map<String, Object> artifact = GuideModel.artifact(CIRCUMSTANCE, MODEL, facts(folder));

        assertEquals("StructureDefinition", artifact.get("resourceType"));
        assertEquals("Circumstance", artifact.get("id"));
        assertEquals("http://hl7.org/xprod/ig/uv/anf/StructureDefinition/Circumstance", artifact.get("url"), "the address ends in the id");
        assertEquals(artifact.get("url"), artifact.get("type"), "a logical model's type is its own address");
        assertEquals("logical", artifact.get("kind"));
        assertEquals(Boolean.TRUE, artifact.get("abstract"));
        assertEquals("http://hl7.org/fhir/StructureDefinition/Base", artifact.get("baseDefinition"), "a class with no parent is a kind of FHIR's Base");
        assertEquals("specialization", artifact.get("derivation"));
        assertEquals("active", artifact.get("status"));
        assertEquals("5.0.0", artifact.get("fhirVersion"));
        assertEquals(Boolean.FALSE, artifact.get("experimental"));
        assertEquals("The abstract Circumstance class defines the default data of any circumstance.", artifact.get("description"));

        List<Map<String, Object>> elements = elements(artifact);
        assertEquals(3, elements.size(), "the class, then its two attributes");
        assertEquals("Circumstance", elements.get(0).get("path"));
        assertNull(elements.get(0).get("type"), "the first element is the class itself");
        Map<String, Object> timing = elements.get(1);
        assertEquals("Circumstance.timing", timing.get("id"));
        assertEquals("Circumstance.timing", timing.get("path"));
        assertEquals(1, timing.get("min"));
        assertEquals("1", timing.get("max"));
        assertEquals("Captures a time or a time range", timing.get("short"), "the first sentence, with no full stop");
        assertEquals("Captures a time or a time range. A second sentence.", timing.get("definition"));
        assertEquals(List.of(Map.of("code", "Measure")), timing.get("type"),
                "Measure is no class of this model and no fact states it, so the name is written as it is");
        assertEquals(List.of(Map.of("code", "http://hl7.org/xprod/ig/uv/anf/StructureDefinition/Measure")),
                elements(GuideModel.artifact(CIRCUMSTANCE, of("Circumstance", "Measure"), facts(folder))).get(1).get("type"),
                "in a model that has the class Measure, the type is that class's address");
    }

    @Test
    void aTypeIsAChoiceOrAClassOfTheModelOrWhatAFactStatesOrFhirsOwn(@TempDir Path folder) throws IOException {
        GuideFacts facts = facts(folder);
        GuideModel.Model classes = new GuideModel.Model(of("ANFStatement", "Circumstance", "RequestCircumstance", "PerformanceCircumstance", "Measure").classes(),
                Map.of("CircumstanceChoice", List.of("RequestCircumstance", "PerformanceCircumstance")));

        assertEquals(List.of(Map.of("code", "http://hl7.org/xprod/ig/uv/anf/StructureDefinition/Measure")), GuideModel.types("Measure", classes, facts),
                "a class of the model, by its address");
        assertEquals(List.of(Map.of("code", "Identifier")), GuideModel.types("Identifier", classes, facts), "FHIR's own type, by its name");
        assertEquals(List.of(Map.of("code", "decimal")), GuideModel.types("float", classes, facts), "a fact states what the document's name stands for");
        assertEquals(List.of(Map.of("code", "Reference", "targetProfile", List.of("http://hl7.org/fhir/StructureDefinition/Practitioner"))),
                GuideModel.types("Practitioner", classes, facts), "a reference to a resource of FHIR's");
        assertEquals(List.of(Map.of("code", "Reference")), GuideModel.types("Reference", classes, facts), "a reference to anything");
        assertEquals(List.of(
                        Map.of("code", "http://hl7.org/xprod/ig/uv/anf/StructureDefinition/RequestCircumstance"),
                        Map.of("code", "http://hl7.org/xprod/ig/uv/anf/StructureDefinition/PerformanceCircumstance")),
                GuideModel.types("CircumstanceChoice", classes, facts), "a choice of classes that the document states, under one name");
        assertEquals(List.of(Map.of("code", "Period"), Map.of("code", "Timing")), GuideModel.types("Interval", classes, facts),
                "a choice of FHIR's types that a fact states");
        GuideFacts own = facts(folder, "type.Participant = Reference(ANFStatement, http://example.org/StructureDefinition/Person)");
        assertEquals(List.of(Map.of("code", "Reference", "targetProfile",
                        List.of("http://hl7.org/xprod/ig/uv/anf/StructureDefinition/ANFStatement", "http://example.org/StructureDefinition/Person"))),
                GuideModel.types("Participant", classes, own), "a reference to a class of the model, and to an address given whole");
    }

    @Test
    void aKindOfAClassIsBasedOnIt(@TempDir Path folder) throws IOException {
        Map<String, Object> artifact = GuideModel.artifact(REQUEST, MODEL, facts(folder, "experimental = true"));
        assertEquals("http://hl7.org/xprod/ig/uv/anf/StructureDefinition/Circumstance", artifact.get("baseDefinition"));
        assertEquals(Boolean.FALSE, artifact.get("abstract"));
        assertEquals(Boolean.TRUE, artifact.get("experimental"));
        assertEquals(2, elements(artifact).size(), "its own attribute alone: those of its parent are the parent's");
    }

    @Test
    void anArtifactIsWrittenAsJsonThatReadsBackTheSame(@TempDir Path folder) throws IOException {
        Map<String, Object> artifact = GuideModel.artifact(STATEMENT, MODEL, facts(folder));
        String json = GuideJson.write(artifact);
        Map<?, ?> read = (Map<?, ?>) GuideJson.read(json);
        assertEquals("ANFStatement", read.get("name"));
        List<?> elements = (List<?>) ((Map<?, ?>) read.get("differential")).get("element");
        assertEquals(5, elements.size());
        Map<?, ?> weight = (Map<?, ?>) elements.get(4);
        assertEquals("weight", weight.get("short"), "an attribute with no description is said by its name");
        assertEquals(List.of(Map.of("code", "decimal")), weight.get("type"));
        Map<?, ?> circumstance = (Map<?, ?>) elements.get(3);
        assertEquals("ANFStatement.circumstance", circumstance.get("path"), "a choice of classes keeps the attribute's name as it is");
        assertEquals(2, ((List<?>) circumstance.get("type")).size());
        assertTrue(json.contains("\"abstract\" : false"), json);
        assertFalse(json.contains("null"), "a key with no value is left out");
    }

    @Test
    void aTypeThatNothingSettlesIsANameToCheck(@TempDir Path folder) throws IOException {
        assertEquals(List.of("id", "timing", "purpose", "requestedParticipant"),
                GuideModel.typesLeftOpen(MODEL, facts(folder)).stream().map(GuideModel.Attribute::name).toList(),
                "no fact states Identifier or Reference here; Measure and LogicalExpression have no table in this model");
        assertEquals(List.of("timing", "purpose"),
                GuideModel.typesLeftOpen(MODEL, facts(folder, "type.Identifier = Identifier", "type.Reference = Reference")).stream()
                        .map(GuideModel.Attribute::name).toList(), "a fact that states a name settles it");
        GuideModel.ModelClass simple = new GuideModel.ModelClass("Narrative", null, false, "", TOPIC, 165, List.of(
                new GuideModel.Attribute("text", "string", 1, "1", "The text.", TOPIC, 170, 171)));
        assertEquals(List.of(), GuideModel.typesLeftOpen(new GuideModel.Model(List.of(simple), Map.of()), facts(folder)),
                "one of FHIR's simple types needs no fact");
    }

    @Test
    void theListOfSourcesNumbersEachElementAsItsArtifactDoes() {
        String sources = GuideModel.sources(new GuideModel.Model(List.of(CIRCUMSTANCE, REQUEST), Map.of()));
        assertEquals("""
                artifact\telement\tname\ttype\tsource\tline\ttype line
                StructureDefinition-Circumstance\t0\tCircumstance\t\tike-documents/network.ike.lab/anfb/circumstance-model.adoc\t51\t51
                StructureDefinition-Circumstance\t1\ttiming\tMeasure\tike-documents/network.ike.lab/anfb/circumstance-model.adoc\t56\t57
                StructureDefinition-Circumstance\t2\tpurpose\tLogicalExpression\tike-documents/network.ike.lab/anfb/circumstance-model.adoc\t61\t62
                StructureDefinition-RequestCircumstance\t0\tRequestCircumstance\t\tike-documents/network.ike.lab/anfb/circumstance-model.adoc\t79\t79
                StructureDefinition-RequestCircumstance\t1\trequestedParticipant\tReference\tike-documents/network.ike.lab/anfb/circumstance-model.adoc\t89\t90
                """, sources);
    }
}
