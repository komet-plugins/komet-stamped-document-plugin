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

import design.knowledge.stamp.adoc.dialect.IkeDialectParser;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.tinkar.terms.ConceptFacade;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What each line of a document is, as a semantic vertex: its meaning and the parts its markup carried. */
class LineRolesTest {

    private static final String TEXT = """
            // dev-example
            :topic-id: dev-example

            [[dev-example]]
            = The Title

            == One

            First claim.
            .A listing
            [source,yaml]
            ----
            key: value
            ----

            * an item
            ** a nested item

            A term:: its text

            include::child.adoc[leveloffset=+1]
            ifndef::backend-pdf[]
            """;

    @Test
    void everyLineHasItsRoleAndItsSource() {
        List<LineRoles.Role> roles = LineRoles.of(IkeDialectParser.parse(TEXT));
        List<ConceptFacade> expected = List.of(
                KometConcept.COMMENT_LINE, KometConcept.ATTRIBUTE_ENTRY_LINE, KometConcept.BLANK_LINE,
                KometConcept.ANCHOR_LINE, KometConcept.HEADING_LINE, KometConcept.BLANK_LINE,
                KometConcept.HEADING_LINE, KometConcept.BLANK_LINE,
                KometConcept.PROSE_LINE, KometConcept.BLOCK_TITLE_LINE, KometConcept.BLOCK_ATTRIBUTE_LINE,
                KometConcept.DELIMITER_LINE, KometConcept.VERBATIM_LINE, KometConcept.DELIMITER_LINE, KometConcept.BLANK_LINE,
                KometConcept.ITEM_LINE, KometConcept.ITEM_LINE, KometConcept.BLANK_LINE, KometConcept.ITEM_LINE, KometConcept.BLANK_LINE,
                KometConcept.ASCIIDOC_INCLUDE, KometConcept.ASCIIDOC_CONDITIONAL);
        assertEquals(expected.size(), roles.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).publicId(), roles.get(i).meaning().publicId(), "line " + (i + 1) + ": " + roles.get(i));
        }
        assertEquals("== One", prop(roles, 7, KometConcept.LINE_SOURCE), "every line keeps its source");
    }

    @Test
    void theMarkupsPartsAreProperties() {
        List<LineRoles.Role> roles = LineRoles.of(IkeDialectParser.parse(TEXT));
        assertEquals("topic-id", prop(roles, 2, KometConcept.ASCIIDOC_ATTRIBUTE_NAME));
        assertEquals("dev-example", prop(roles, 2, KometConcept.ATTRIBUTE_VALUE));
        assertEquals("dev-example", prop(roles, 4, KometConcept.ANCHOR_ID));
        assertEquals(0, prop(roles, 5, KometConcept.DOCUMENT_ELEMENT_LEVEL), "the document title is level 0");
        assertEquals("The Title", prop(roles, 5, KometConcept.DOCUMENT_ELEMENT_TITLE));
        assertEquals(1, prop(roles, 7, KometConcept.DOCUMENT_ELEMENT_LEVEL));
        assertEquals("One", prop(roles, 7, KometConcept.DOCUMENT_ELEMENT_TITLE));
        assertEquals("A listing", prop(roles, 10, KometConcept.DOCUMENT_ELEMENT_TITLE));
        assertEquals("[source,yaml]", prop(roles, 11, KometConcept.DOCUMENT_ELEMENT_PARAMETERS));
        assertEquals("*", prop(roles, 16, KometConcept.LIST_MARKER));
        assertEquals(1, prop(roles, 16, KometConcept.LIST_DEPTH));
        assertEquals(2, prop(roles, 17, KometConcept.LIST_DEPTH));
        assertEquals("A term", prop(roles, 19, KometConcept.ASCIIDOC_TERM_TEXT));
        assertEquals("child.adoc", prop(roles, 21, KometConcept.ASCIIDOC_REFERENCE_TARGET));
        assertEquals("backend-pdf", prop(roles, 22, KometConcept.ASCIIDOC_ATTRIBUTE_NAME));
        assertEquals(true, prop(roles, 22, KometConcept.ASCIIDOC_NEGATED));
    }

    private static Object prop(List<LineRoles.Role> roles, int line, ConceptFacade key) {
        for (Map.Entry<ConceptFacade, Object> e : roles.get(line - 1).properties().entrySet()) {
            if (e.getKey().publicId().equals(key.publicId())) {
                return e.getValue();
            }
        }
        return null;
    }
}
