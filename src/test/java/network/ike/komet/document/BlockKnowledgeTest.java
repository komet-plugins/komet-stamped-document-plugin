/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The words a person is told when a block's text is saved while a change someone else has
 * pending keeps what it states out of the knowledge base (IKE-Network/ike-issues#1501). What
 * {@link BlockKnowledge} keeps and takes back is tested with the block kinds, in
 * komet-claude-plugin's {@code BlockKnowledgeIT}.
 */
class BlockKnowledgeTest {

    /**
     * A toast is one line that does not wrap: the write's whole sentence with what it leaves, some
     * 340 characters, made a toast wider than the screen. So the toast says in short what happened
     * and where the reason is, and the whole sentence is the line in Warnings and Errors.
     */
    @Test
    void theToastIsShortAndSaysWhereTheReasonIs() {
        assertEquals("The block\u2019s text is changed, but what it states was not written to the knowledge base. Warnings and Errors says why.",
                BlockKnowledge.blockedToast(1));
        assertEquals("The text of 3 blocks is changed, but what they state was not written to the knowledge base. Warnings and Errors says why.",
                BlockKnowledge.blockedToast(3));
        for (int blocks : new int[] {1, 3, 250}) {
            assertTrue(BlockKnowledge.blockedToast(blocks).length() <= 125, "one line of a toast: " + BlockKnowledge.blockedToast(blocks));
        }
    }

    /**
     * The line in Warnings and Errors says what the write left and what to do about it. "Changed",
     * not "saved": the edit is pending until the card's Save, and the bar beside the toast says so.
     */
    @Test
    void theLineSaysWhatIsLeftAndWhatToDo() {
        assertEquals("The block\u2019s text is changed all the same, so the document now says what the knowledge base does not."
                + " Publish or discard that pending change in Unpublished changes, then choose Edit block and press Save:"
                + " the text can stay as it is.", BlockKnowledge.BLOCKED_CONSEQUENCE);
    }
}
