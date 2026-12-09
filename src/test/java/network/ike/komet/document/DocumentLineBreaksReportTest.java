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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What Semantic Line Breaks says when it is done: the files it changed are counted apart from the files it read,
 * so a document whose included files were mostly in the form already does not read as if every file changed.
 */
class DocumentLineBreaksReportTest {

    private static DocumentLineBreaks.Outcome outcome(String name, int changed, int already) {
        return new DocumentLineBreaks.Outcome(null, name, changed + already, already, changed, 0, Optional.empty());
    }

    @Test
    void oneFileIsNotCounted() {
        assertEquals("Semantic line breaks: 3 passages put in the form, 2 already in it. Save writes them; Discard… takes them back.",
                DocumentLineBreaks.report(List.of(outcome("a.adoc", 3, 2))));
    }

    @Test
    void theFilesChangedAreCountedOfTheFilesRead() {
        assertEquals("Semantic line breaks: 4 passages put in the form in 2 of 3 files, 5 already in it. Save writes them; Discard… takes them back.",
                DocumentLineBreaks.report(List.of(outcome("a.adoc", 3, 1), outcome("b.adoc", 0, 4), outcome("c.adoc", 1, 0))));
    }

    @Test
    void whenEveryFileChangedTheCountIsTheirs() {
        assertEquals("Semantic line breaks: 4 passages put in the form in 2 files. Save writes them; Discard… takes them back.",
                DocumentLineBreaks.report(List.of(outcome("a.adoc", 3, 0), outcome("b.adoc", 1, 0))));
    }

    @Test
    void filesAlreadyInTheFormSaySo() {
        assertEquals("Semantic line breaks: the prose in 2 files is already in the form (5 passages).",
                DocumentLineBreaks.report(List.of(outcome("a.adoc", 0, 1), outcome("b.adoc", 0, 4))));
    }
}
