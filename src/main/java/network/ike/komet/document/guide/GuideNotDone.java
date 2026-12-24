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

import java.util.List;

/**
 * Why a command of the HL7 guide did nothing, in words for the person: its message is one
 * sentence for the card's status line and a toast, and its list, when it has one, is what
 * Warnings and Errors shows under that sentence.
 */
public final class GuideNotDone extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** What stands under the reason in Warnings and Errors, a line each. */
    private final List<String> list;

    /**
     * Makes one with a reason alone.
     *
     * @param reason why nothing was done, a sentence
     */
    public GuideNotDone(String reason) {
        this(reason, List.of());
    }

    /**
     * Makes one with a reason and what the reason is about.
     *
     * @param reason why nothing was done, a sentence
     * @param list   what the reason is about, a line each: the files, or the facts
     */
    public GuideNotDone(String reason, List<String> list) {
        super(reason);
        this.list = List.copyOf(list);
    }

    /** @return what the reason is about, a line each; empty when the reason says it all */
    public List<String> list() {
        return list;
    }
}
