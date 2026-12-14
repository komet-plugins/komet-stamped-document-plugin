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
package network.ike.komet.document.help;

import dev.ikm.komet.layout.help.KlHelp;
import dev.ikm.komet.layout.help.KlResourceHelpProvider;

/**
 * Using Komet, the IKE user guide's book, as the tests read it: the released book the build unpacks into the
 * test classes, under {@code META-INF/komet-help/using-komet/}, read as Komet's desktop reads it.
 */
public final class GuideBook extends KlResourceHelpProvider {

    /** Using Komet, the book Komet's desktop provides and the IKE Document card opens. */
    public static final GuideBook USING_KOMET = new GuideBook();

    private GuideBook() {
        super(KlHelp.USING_KOMET, "Using Komet");
    }
}
