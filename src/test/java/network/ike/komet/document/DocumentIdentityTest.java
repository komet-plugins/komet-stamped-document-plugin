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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code :document-id:} attribute in a file's header: where it is read, and where it is written
 * (decision 5 of {@code plan-2026-11-28-documents-kept-only-here}).
 */
class DocumentIdentityTest {

    private static final UUID ID = UUID.fromString("0b7f9a52-3c41-4d0e-9f6a-2a1d5e7c8b90");

    @Test
    void theHeaderNamesTheIdentityAndTheBodyDoesNot() {
        assertEquals(ID, DocumentIdentity.declared(List.of("= Title", ":toc: left", ":document-id: " + ID, "", "Text.")).orElseThrow());
        assertEquals(ID, DocumentIdentity.declared(List.of("= Title", ":document-id:   " + ID + "  ")).orElseThrow(), "spaces around it");
        assertTrue(DocumentIdentity.declared(List.of("= Title", "", ":document-id: " + ID)).isEmpty(), "after the header, it is text");
        assertTrue(DocumentIdentity.declared(List.of("= Title", ":document-id: not-a-uuid")).isEmpty(), "only a UUID names one");
        assertTrue(DocumentIdentity.declared(List.of("= Title", ":document-id:")).isEmpty());
        assertTrue(DocumentIdentity.declared(List.of()).isEmpty());
    }

    @Test
    void theIdentityGoesAtTheEndOfTheHeader() {
        assertEquals(List.of("= Title", ":document-id: " + ID), DocumentIdentity.naming(List.of("= Title"), ID), "a title alone");
        assertEquals(List.of("= Title", "Ada Lovelace", "v1.0", ":toc: left", ":document-id: " + ID, "", "Text."),
                DocumentIdentity.naming(List.of("= Title", "Ada Lovelace", "v1.0", ":toc: left", "", "Text."), ID),
                "after the author and revision lines, which go straight after the title");
        assertEquals(List.of(":document-id: " + ID, "", "Text."), DocumentIdentity.naming(List.of("Text."), ID),
                "a text with no header gets one of its own");
        UUID other = UUID.randomUUID();
        assertEquals(List.of("= Title", ":document-id: " + ID, ":toc: left"),
                DocumentIdentity.naming(List.of("= Title", ":document-id: " + other, ":toc: left"), ID), "the entry it has is given the identity");
        assertEquals(List.of("= Title", ":toc: left"), DocumentIdentity.without(List.of("= Title", ":document-id: " + ID, ":toc: left")));
    }

    @Test
    void aVersionsLinesAreNumberedAsTheFileHoldsThem() {
        MoveToFile.Version version = new MoveToFile.Version(List.of("= Title", "", "One.", "Two.", "", "Three."),
                List.of(1L, 2L, 3L, 4L, 5L, 6L), 0, 0, 0, "saved");
        assertEquals(List.of("= Title", ":document-id: " + ID, "", "One.", "Two.", "", "Three."), MoveToFile.written(version, ID));
        List<int[]> ranges = MoveToFile.ranges(List.of(3L, 4L, 6L), version, ID);
        assertEquals(2, ranges.size(), "neighbouring lines are one range");
        assertEquals(List.of(4, 5), List.of(ranges.get(0)[0], ranges.get(0)[1]), "one line further down, past the entry");
        assertEquals(List.of(7, 7), List.of(ranges.get(1)[0], ranges.get(1)[1]));
        assertEquals(List.of(1, 1), List.of(MoveToFile.ranges(List.of(1L), version, ID).getFirst()[0],
                MoveToFile.ranges(List.of(1L), version, ID).getFirst()[1]), "the title stays where it is");
        MoveToFile.Version copied = new MoveToFile.Version(List.of("Two."), List.of(4L), 0, 0, 0, "lines written then, copied in");
        assertEquals(List.of("Two."), MoveToFile.written(copied, ID), "lines a copy brought in, before the title came, have no header to name it in");
    }
}
