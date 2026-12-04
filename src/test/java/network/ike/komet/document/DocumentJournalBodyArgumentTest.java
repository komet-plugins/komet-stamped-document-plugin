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
import dev.ikm.tinkar.common.id.PublicIds;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a new journal is told to show: a document named by its ID, which the knowledge base contains
 * whether or not it is saved in a file, or a file's path.
 */
class DocumentJournalBodyArgumentTest {

    @Test
    void aDocumentNamedByItsIdIsReadBackAsThatDocument() {
        PublicId document = PublicIds.of(UUID.fromString("5d0b6d2e-6f0b-4c6f-9b55-0f6d6a0f3a11"));
        Optional<PublicId> read = DocumentJournalBody.named(DocumentJournalBody.argument(document));
        assertTrue(read.isPresent(), "an argument made from an ID names a document by its ID");
        assertTrue(PublicId.equals(document, read.get()), "and it is the same document");
    }

    @Test
    void everyUuidOfAnIdIsKept() {
        UUID first = UUID.fromString("5d0b6d2e-6f0b-4c6f-9b55-0f6d6a0f3a11");
        UUID second = UUID.fromString("0a4c1f77-2f3e-4f0a-8c1d-7b2a9e5d4c33");
        PublicId read = DocumentJournalBody.named(DocumentJournalBody.argument(PublicIds.of(first, second))).orElseThrow();
        assertEquals(2, read.asUuidArray().length, "both UUIDs are read back");
        assertTrue(read.contains(first) && read.contains(second));
    }

    @Test
    void aFilesPathNamesNoDocumentById() {
        assertTrue(DocumentJournalBody.named("/Users/someone/Documents/decisions/site-inspection.adoc").isEmpty(),
                "a path is opened as a file");
    }
}
