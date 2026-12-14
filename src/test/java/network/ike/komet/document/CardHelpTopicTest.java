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

import network.ike.komet.document.help.GuideBook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The IKE Document card's help opens a topic that Using Komet, the user guide's book, has. */
class CardHelpTopicTest {

    @Test
    void theCardsTopicIsInUsingKomet() {
        assertEquals(GuideBook.USING_KOMET.bookId(), StampedDocumentCard.HELP_TOPIC.bookId());
        assertTrue(GuideBook.USING_KOMET.source(StampedDocumentCard.HELP_TOPIC.topicId()).isPresent(),
                StampedDocumentCard.HELP_TOPIC.topicId() + " is in Using Komet");
    }
}
