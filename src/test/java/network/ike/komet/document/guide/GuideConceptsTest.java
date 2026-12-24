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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The code a concept is written as, from the identifiers a knowledge base has for it and for its
 * module. The identifiers are those SOLOR of 2026-12-15 has: SNOMED CT's Performed, the concept of
 * SNOMED CT's LOINC extension for the mass fraction of glycated hemoglobin, whose LOINC code is
 * 4548-4, and a concept of SNOMED CT's core module whose identifier has the namespace 1000119.
 */
class GuideConceptsTest {

    /** SNOMED CT's identifier of the module of its LOINC extension. */
    private static final String LOINC_EXTENSION = "11010000107";

    private static GuideConcepts.Concept coded(String snomed, String module, String loinc, String rxnorm) {
        return GuideConcepts.Concept.coded("738cb71a-0f9f-55c0-9ce1-ed47f36a2c93", "A name", "", true, snomed, module, loinc, rxnorm);
    }

    @Test
    void aModuleOfTheInternationalEditionIsItsCoreModuleOrItsModelComponentModule() {
        assertTrue(GuideConcepts.international(GuideConcepts.SNOMED_CORE_MODULE));
        assertTrue(GuideConcepts.international(GuideConcepts.SNOMED_MODEL_COMPONENT_MODULE));
        assertFalse(GuideConcepts.international(LOINC_EXTENSION), "the module of SNOMED CT's LOINC extension");
        assertFalse(GuideConcepts.international("731000124108"), "the module of the United States' extension");
        assertFalse(GuideConcepts.international(null), "a module that SNOMED CT has no identifier for");
    }

    @Test
    void aConceptOfTheCoreModuleIsASnomedCodeWhateverNamespaceItsIdentifierHas() {
        GuideConcepts.Concept taken = coded("10725009", GuideConcepts.SNOMED_CORE_MODULE, null, null);
        assertEquals(GuideConcepts.SNOMED, taken.system());
        GuideConcepts.Concept withNamespace = coded("15960061000119102", GuideConcepts.SNOMED_CORE_MODULE, "4548-4", null);
        assertEquals(GuideConcepts.SNOMED, withNamespace.system(), "the module decides, and the identifier's namespace does not");
        assertEquals("15960061000119102", withNamespace.code());
    }

    @Test
    void aConceptIsTheCodeOfTheFirstPublicCodeSystemThatHl7sServerReads() {
        String core = GuideConcepts.SNOMED_CORE_MODULE;
        assertEquals(GuideConcepts.SNOMED, coded("398166005", core, "4548-4", "1191").system(), "SNOMED CT's International Edition first");
        assertEquals("398166005", coded("398166005", core, "4548-4", "1191").code());
        assertEquals(GuideConcepts.LOINC, coded("558301010000102", LOINC_EXTENSION, "4548-4", "1191").system(), "LOINC before a concept of an extension");
        assertEquals("4548-4", coded("558301010000102", LOINC_EXTENSION, "4548-4", "1191").code());
        assertEquals(GuideConcepts.RXNORM, coded("558301010000102", LOINC_EXTENSION, null, "1191").system(), "then RxNorm");
        assertEquals("1191", coded(null, null, null, "1191").code());
        assertEquals(GuideConcepts.SNOMED, coded("558301010000102", LOINC_EXTENSION, null, null).system(), "a concept of an extension where it has no other code");
        assertEquals("558301010000102", coded("558301010000102", LOINC_EXTENSION, null, null).code());
        assertTrue(coded("558301010000102", LOINC_EXTENSION, null, null).isPublic());

        GuideConcepts.Concept own = coded(null, null, null, null);
        assertFalse(own.isPublic(), "a concept with none is a code of the guide's own code system");
        assertNull(own.system());
        assertNull(own.code());
        assertEquals("738cb71a-0f9f-55c0-9ce1-ed47f36a2c93", own.id());
    }
}
