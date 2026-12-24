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

import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;

import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Reads the concept set a concept names, for the export of an HL7 guide. The plugin that has the
 * concept set specification provides this service. The document plugin asks it for the set of a
 * concept that a value set's list names, and writes the answer as FHIR.
 *
 * <p>The reader says what the specification is in three ways, and the export takes the first that
 * FHIR can state: the parts that FHIR's own filters state, the specification as SNOMED's ECL, and
 * the members under the view with active concepts alone.
 */
public interface GuideSetReader {

    /** The word of a part that is one concept. */
    String ITSELF = "=";

    /** FHIR's word for a concept and every kind of it. */
    String KINDS_AND_ITSELF = "is-a";

    /** FHIR's word for every kind of a concept, without the concept itself. */
    String KINDS = "descendent-of";

    /**
     * One part of a specification that FHIR's own filters state.
     *
     * @param concept the nid of the concept the part names
     * @param op      what of the concept is in the set: {@value #ITSELF}, {@value #KINDS_AND_ITSELF} or {@value #KINDS}
     */
    record Term(long concept, String op) { }

    /**
     * A concept set, as its specification and the view give it.
     *
     * @param complete   whether the specification is complete: a set whose specification still needs
     *                   something has no rule and no members
     * @param include    the parts whose sets are joined, when the specification is such parts alone, or
     *                   such parts with other such parts taken away; null when it is anything else
     * @param exclude    the parts whose sets are taken away; empty when none is
     * @param ecl        the specification as SNOMED's ECL, or null when it has a part that ECL does not have
     * @param referenced the nids of the concepts the specification names
     * @param members    the nids of the members under the view with active concepts alone, whatever the
     *                   view shows; a status that the specification itself states is kept
     */
    record Read(boolean complete, List<Term> include, List<Term> exclude, String ecl, long[] referenced, long[] members) {

        /** Makes one; the lists are copied. */
        public Read {
            include = include == null ? null : List.copyOf(include);
            exclude = exclude == null ? List.of() : List.copyOf(exclude);
            referenced = referenced == null ? new long[0] : referenced.clone();
            members = members == null ? new long[0] : members.clone();
        }
    }

    /**
     * The concept set a concept names.
     *
     * @param concept the nid of a concept
     * @param view    the view the specification and the members are read under
     * @return the set, or empty when the concept names no set
     */
    Optional<Read> read(long concept, ViewCalculator view);

    /** @return the reader a plugin provides, when one does */
    static Optional<GuideSetReader> provided() {
        return ServiceLoader.load(GuideSetReader.class, GuideSetReader.class.getClassLoader()).findFirst();
    }
}
