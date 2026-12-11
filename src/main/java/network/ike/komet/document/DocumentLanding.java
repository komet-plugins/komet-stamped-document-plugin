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

/**
 * What became of a go-to (IKE-Network/ike-issues#1456): whether the place it named stands in view,
 * and what the card told the reader about it.
 *
 * <p>A card answers a go-to with a future of this, completed on the JavaFX application thread once
 * the document is drawn and the place stands in the view, so a caller that opens a document at a
 * place has nothing to wait for or ask again.
 *
 * @param found     whether the place stands in view
 * @param reference the reference that was asked for
 * @param said      what the card's footer says of it: why the place was not found, or what is to be
 *                  known of where it was, as when the lines an annotation named have since changed;
 *                  empty when there is nothing to say
 */
public record DocumentLanding(boolean found, DocumentReference reference, String said) { }
