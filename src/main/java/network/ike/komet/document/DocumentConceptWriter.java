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
import dev.ikm.tinkar.coordinate.edit.EditCoordinate;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;

import java.util.Collection;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Writes one concept a document names and the knowledge base lacks, on its own, ahead of the block that
 * names it: a plain concept, or the complex concept that names a statement. There is one way a new concept is written in Komet, and the plugin that has it provides this
 * service; the document plugin only says which concept, under which name. Without a provider a document's
 * concepts are written only when their blocks are.
 */
public interface DocumentConceptWriter {

    /**
     * Writes the concept, uncommitted: under the given identity, with its fully qualified name and its
     * other labels as names, and with the stated definition a block gives a concept it only names, for
     * the person to replace.
     *
     * @param concept the identity the concept's name derives
     * @param fqn     its fully qualified name
     * @param others  the other labels the document's blocks give it
     * @param view    the view the store is read under
     * @param edit    whose change it is, and on which path
     * @param module  the nid of the module it is written in
     * @return a sentence for the person
     * @throws RuntimeException when the concept is not written, with the reason as its message
     */
    String write(PublicId concept, String fqn, Collection<String> others, ViewCalculator view, EditCoordinate edit, long module);

    /**
     * Writes the complex concept that names a statement, uncommitted: under the identity the statement's
     * sentence derives, with the sentence as its fully qualified name, in the module complex concepts
     * are written in. It is written with no specification: what the statement states stays in its block,
     * and the specification is the complex concept editor's to add. What it gives the statement now is a
     * component to describe, and one token to name it by in any text.
     *
     * @param concept the identity the statement's sentence derives
     * @param fqn     the sentence
     * @param others  the other labels the document's blocks give the statement
     * @param view    the view the store is read under
     * @param edit    whose change it is, and on which path
     * @return a sentence for the person
     * @throws RuntimeException when the concept is not written, with the reason as its message
     */
    String writeComplex(PublicId concept, String fqn, Collection<String> others, ViewCalculator view, EditCoordinate edit);

    /** @return the writer a plugin provides, when one does */
    static Optional<DocumentConceptWriter> provided() {
        return ServiceLoader.load(DocumentConceptWriter.class, DocumentConceptWriter.class.getClassLoader()).findFirst();
    }
}
