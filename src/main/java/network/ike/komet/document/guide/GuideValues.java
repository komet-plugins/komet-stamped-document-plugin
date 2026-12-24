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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The value sets an IKE Document states, as artifacts of an HL7 guide. A document states a
 * value set as a list with a line of its own above it, and each item names one concept by its
 * mark:
 *
 * <pre>
 * .Type of a statement
 * [value-set=StatementType, binds=ANFStatement.type]
 * * k:sctid=398166005[Performed]
 * * k:sctid=385644000[Requested]
 * </pre>
 *
 * <p>An item that names a concept set by its mark stands for the members of that set. The value set
 * then states the rule of the set's specification, where FHIR can state it: with FHIR's own filters
 * for a concept with every kind of it, for the kinds of a concept, for such sets joined, and for one
 * taken from another; and otherwise as SNOMED's ECL in one filter. A rule stays true when SNOMED CT
 * changes. Where neither can state it the members are listed as the view gives them. Members that a
 * rule of SNOMED CT cannot give, such as RxNorm's, are listed after the rule.
 *
 * <p>A member is written as the code a public code system gives its concept. A concept that no
 * public code system contains is a code of the guide's own code system, which is written only
 * when a member needs it. Its address contains the word temporary and it is marked experimental,
 * which is the form HL7 asks for until its terminology group has placed the code system.
 *
 * <p>What is written here is what HL7's publisher 3.0.11 accepted on 2026-12-24 for a value set
 * of two SNOMED CT concepts, and for one of two concepts of the guide's own code system, with no
 * message of its own beyond information.
 */
public final class GuideValues {

    /** The list of the members the knowledge base has for each value set with a concept set. */
    static final String MEMBERS = GuideExport.DOCUMENTS + "value-set-members.tsv";

    /** The strengths FHIR gives a binding, the first the one a document means when it states none. */
    static final List<String> STRENGTHS = List.of("required", "extensible", "preferred", "example");

    /** The fact that replaces the id of the guide's own code system. */
    static final String CODE_SYSTEM_ID = "code-system.id";

    /** The fact that replaces its title. */
    static final String CODE_SYSTEM_TITLE = "code-system.title";

    /** The fact that replaces its description. */
    static final String CODE_SYSTEM_DESCRIPTION = "code-system.description";

    /** The statement HL7 has approved for a value set with SNOMED CT content, word for word. */
    static final String SNOMED_COPYRIGHT = "This value set includes content from SNOMED CT, which is copyright © 2002+ International Health "
            + "Terminology Standards Development Organisation (IHTSDO), and distributed by agreement between IHTSDO and HL7. "
            + "Implementer use of SNOMED CT is not covered by this agreement.";

    /** The statement HL7 has approved for a value set with LOINC content, word for word. */
    static final String LOINC_COPYRIGHT = "This material contains content from LOINC (http://loinc.org). LOINC is copyright © 1995-2020, "
            + "Regenstrief Institute, Inc. and the Logical Observation Identifiers Names and Codes (LOINC) Committee and is available at no "
            + "cost under the license at http://loinc.org/license. LOINC® is a registered United States trademark of Regenstrief Institute, Inc";

    /**
     * One member of a value set.
     *
     * @param concept the concept, as the knowledge base has it
     * @param source  the document that names it, by its path under the guide's {@code ike-documents}
     * @param line    the line of that document that names it, from 1
     */
    public record Member(GuideConcepts.Concept concept, String source, int line) { }

    /**
     * One concept set that a value set has the members of.
     *
     * @param set    the set, as the knowledge base has it
     * @param label  the set's name as the document writes it, or the name the knowledge base has when the mark has no label
     * @param source the document that names it, by its path under the guide's {@code ike-documents}
     * @param line   the line of that document that names it, from 1
     */
    public record NamedSet(GuideConcepts.ConceptSet set, String label, String source, int line) { }

    /**
     * One value set.
     *
     * @param name        its name, which is the id of its artifact
     * @param title       its title: the title of its list, or its name when the list has none
     * @param description what the document says of it: the paragraph above its list
     * @param source      the document that states it, by its path under the guide's {@code ike-documents}
     * @param line        the line of that document that names it, from 1
     * @param members     the concepts its items name, each once, in the order the document names them
     * @param sets        the concept sets its items name, in that order
     */
    public record ValueSet(String name, String title, String description, String source, int line, List<Member> members, List<NamedSet> sets) {

        /** Makes one; the lists are copied. */
        public ValueSet {
            members = List.copyOf(members);
            sets = List.copyOf(sets);
        }

        /**
         * A value set that names no concept set.
         *
         * @param name        its name
         * @param title       its title
         * @param description what the document says of it
         * @param source      the document that states it
         * @param line        the line that names it
         * @param members     its members
         */
        public ValueSet(String name, String title, String description, String source, int line, List<Member> members) {
            this(name, title, description, source, line, members, List.of());
        }

        /** @return the name of the artifact's file, with no folder and no ending */
        public String artifact() {
            return "ValueSet-" + name;
        }

        /** @return what the document says of the value set, or its title, or its name: never empty */
        private String says() {
            return !description.isBlank() ? description : !title.isBlank() ? title : name;
        }

        /**
         * This value set with more after its description.
         *
         * @param sentences what follows the document's words; empty for nothing
         * @return the value set
         */
        ValueSet saying(String sentences) {
            if (sentences.isEmpty()) {
                return this;
            }
            String said = says();
            return new ValueSet(name, title, said + (said.matches("(?s).*[.!?]") ? " " : ". ") + sentences, source, line, members, sets);
        }
    }

    /** How a value set states the members of a concept set. */
    enum How {
        /** With FHIR's own filters. */
        FILTERS,
        /** With one filter that has the specification as SNOMED's ECL. */
        ECL,
        /** Each member by its code. */
        LISTED
    }

    /**
     * One part of a value set as FHIR states it: a filter, or the codes of one code system.
     *
     * @param system   the address of the code system
     * @param property the property a filter is on; null for a part that lists codes
     * @param op       the filter's operation
     * @param value    the filter's value
     * @param listed   the members listed; empty for a filter
     * @param source   the document the part is from, by its path under the guide's {@code ike-documents}
     * @param line     the line of that document, from 1
     */
    private record Part(String system, String property, String op, String value, List<Member> listed, String source, int line) { }

    private GuideValues() {
    }

    /**
     * How a value set states one of its concept sets. FHIR takes what is left out from the whole of
     * a value set, so a set with one part taken from another is stated with FHIR's own filters only
     * where it is the whole of its value set.
     *
     * @param named the concept set
     * @param in    the value set that names it
     * @return the first form that states the set's rule
     */
    static How how(NamedSet named, ValueSet in) {
        GuideConcepts.ConceptSet set = named.set();
        boolean whole = in.members().isEmpty() && in.sets().size() == 1;
        return set.include() != null && (set.exclude().isEmpty() || whole) ? How.FILTERS : set.ecl() != null ? How.ECL : How.LISTED;
    }

    /** The parts of a value set: the filters of its concept sets, then the members listed, by code system. */
    private static List<Part> parts(ValueSet set, GuideFacts facts) {
        List<Part> out = new ArrayList<>();
        Map<String, Map<String, Member>> listed = new LinkedHashMap<>();
        for (Member member : set.members()) {
            list(listed, member, facts);
        }
        for (NamedSet named : set.sets()) {
            How how = how(named, set);
            if (how == How.FILTERS) {
                filters(named, named.set().include(), out, listed, facts);
            } else if (how == How.ECL) {
                out.add(new Part(GuideConcepts.SNOMED, "constraint", "=", named.set().ecl(), List.of(), named.source(), named.line()));
            }
            for (GuideConcepts.Concept concept : how == How.LISTED ? named.set().members() : named.set().outside()) {
                list(listed, new Member(concept, named.source(), named.line()), facts);
            }
        }
        addListed(listed, out);
        return out;
    }

    /** The parts a value set leaves out: what the one concept set it has takes away. */
    private static List<Part> without(ValueSet set, GuideFacts facts) {
        List<Part> out = new ArrayList<>();
        Map<String, Map<String, Member>> listed = new LinkedHashMap<>();
        for (NamedSet named : set.sets()) {
            if (how(named, set) == How.FILTERS) {
                filters(named, named.set().exclude(), out, listed, facts);
            }
        }
        addListed(listed, out);
        return out;
    }

    private static void filters(NamedSet named, List<GuideConcepts.Term> terms, List<Part> out, Map<String, Map<String, Member>> listed, GuideFacts facts) {
        for (GuideConcepts.Term term : terms) {
            if (term.op().equals(GuideSetReader.ITSELF)) {
                list(listed, new Member(term.concept(), named.source(), named.line()), facts);
            } else {
                out.add(new Part(term.concept().system(), "concept", term.op(), term.concept().code(), List.of(), named.source(), named.line()));
            }
        }
    }

    private static void list(Map<String, Map<String, Member>> listed, Member member, GuideFacts facts) {
        listed.computeIfAbsent(system(member.concept(), facts), system -> new LinkedHashMap<>()).putIfAbsent(code(member.concept()), member);
    }

    private static void addListed(Map<String, Map<String, Member>> listed, List<Part> out) {
        listed.forEach((system, members) -> {
            Member first = members.values().iterator().next();
            out.add(new Part(system, null, null, null, List.copyOf(members.values()), first.source(), first.line()));
        });
    }

    private static Object written(Part part) {
        if (part.property() != null) {
            return GuideJson.object("system", part.system(),
                    "filter", List.of(GuideJson.object("property", part.property(), "op", part.op(), "value", part.value())));
        }
        List<Object> concepts = new ArrayList<>();
        for (Member member : part.listed()) {
            concepts.add(GuideJson.object("code", code(member.concept()),
                    "display", member.concept().name().isEmpty() ? null : member.concept().name()));
        }
        return GuideJson.object("system", part.system(), "concept", concepts);
    }

    /**
     * The id of the guide's own code system.
     *
     * @param facts the facts of the guide
     * @return the id, which has the word temporary unless a fact states another
     */
    static String codeSystemId(GuideFacts facts) {
        return facts.get(CODE_SYSTEM_ID, "concepts-temporary");
    }

    /**
     * The address of the guide's own code system.
     *
     * @param facts the facts of the guide
     * @return the address
     * @throws GuideNotDone when the facts have no address of the guide
     */
    static String codeSystemAddress(GuideFacts facts) {
        return facts.get("canonical") + "/CodeSystem/" + codeSystemId(facts);
    }

    /** The code system a concept is a code of: the public one that has it, or the guide's own. */
    private static String system(GuideConcepts.Concept concept, GuideFacts facts) {
        return concept.isPublic() ? concept.system() : codeSystemAddress(facts);
    }

    /** A concept's code: the public code system's, or the least UUID of its public id. */
    private static String code(GuideConcepts.Concept concept) {
        return concept.isPublic() ? concept.code() : concept.id();
    }

    /**
     * One value set as its artifact.
     *
     * @param set   the value set
     * @param facts the facts of the guide: its address and its status
     * @return the artifact, as {@link GuideJson} writes it
     * @throws GuideNotDone when the facts have no address of the guide
     */
    static Map<String, Object> artifact(ValueSet set, GuideFacts facts) {
        List<Part> parts = parts(set, facts);
        List<Object> includes = parts.stream().map(GuideValues::written).toList();
        List<Object> excludes = without(set, facts).stream().map(GuideValues::written).toList();
        List<String> copyright = new ArrayList<>();
        if (parts.stream().anyMatch(part -> part.system().equals(GuideConcepts.SNOMED))) {
            copyright.add(SNOMED_COPYRIGHT);
        }
        if (parts.stream().anyMatch(part -> part.system().equals(GuideConcepts.LOINC))) {
            copyright.add(LOINC_COPYRIGHT);
        }
        return GuideJson.object(
                "resourceType", "ValueSet",
                "id", set.name(),
                "url", facts.get("canonical") + "/ValueSet/" + set.name(),
                "name", set.name(),
                "title", set.title().isBlank() ? set.name() : set.title(),
                "status", facts.get("status"),
                "experimental", facts.get("experimental", "false").equals("true"),
                "description", set.says(),
                "copyright", copyright.isEmpty() ? null : String.join("\n\n", copyright),
                "compose", GuideJson.object("include", includes, "exclude", excludes.isEmpty() ? null : excludes));
    }

    /**
     * The members that no public code system contains, each concept once, in the order the
     * document first names them: the codes of the guide's own code system.
     *
     * @param sets  the value sets of the guide
     * @param facts the facts of the guide
     * @return those members; empty when every member has a public code
     */
    static List<Member> ofTheGuide(List<ValueSet> sets, GuideFacts facts) {
        Map<String, Member> out = new LinkedHashMap<>();
        for (ValueSet set : sets) {
            for (Part part : parts(set, facts)) {
                for (Member member : part.listed()) {
                    if (!member.concept().isPublic()) {
                        out.putIfAbsent(member.concept().id(), member);
                    }
                }
            }
        }
        return List.copyOf(out.values());
    }

    /**
     * The guide's own code system as its artifact.
     *
     * @param sets  the value sets of the guide
     * @param facts the facts of the guide
     * @return the artifact, or null when every member of every value set has a public code
     * @throws GuideNotDone when the facts have no address of the guide
     */
    static Map<String, Object> codeSystem(List<ValueSet> sets, GuideFacts facts) {
        List<Member> own = ofTheGuide(sets, facts);
        if (own.isEmpty()) {
            return null;
        }
        List<Object> concepts = new ArrayList<>();
        for (Member member : own) {
            GuideConcepts.Concept concept = member.concept();
            concepts.add(GuideJson.object("code", concept.id(),
                    "display", concept.name().isEmpty() ? null : concept.name(),
                    "definition", concept.definition().isEmpty() ? null : concept.definition()));
        }
        String id = codeSystemId(facts);
        return GuideJson.object(
                "resourceType", "CodeSystem",
                "id", id,
                "url", codeSystemAddress(facts),
                "name", name(id),
                "title", facts.get(CODE_SYSTEM_TITLE, "Concepts of this guide"),
                "status", facts.get("status"),
                // HL7's form for a code system that its terminology group has not placed yet.
                "experimental", true,
                "description", facts.get(CODE_SYSTEM_DESCRIPTION, "The concepts that this guide names and that no public code system contains. "
                        + "The code of a concept is its public id in the knowledge base."),
                "caseSensitive", true,
                "content", "complete",
                "concept", concepts);
    }

    /** An id as FHIR writes the name of a resource: its words run together, each with a capital. */
    static String name(String id) {
        StringBuilder out = new StringBuilder();
        for (String word : id.split("[^A-Za-z0-9]+")) {
            if (!word.isEmpty()) {
                out.append(Character.toUpperCase(word.charAt(0))).append(word, 1, word.length());
            }
        }
        return out.isEmpty() || !Character.isLetter(out.charAt(0)) ? "Concepts" + out : out.toString();
    }

    /**
     * The lines of the list of where each artifact is from, for the value sets and the guide's
     * own code system: a line for each value set, at the line that names it, then a line for each
     * member, named as its place in the artifact is, {@code compose.include[0].concept[1]}, with
     * its code as its type. {@link GuideCheck} reads them, to trace a message of the publisher to
     * its line.
     *
     * @param sets  the value sets of the guide
     * @param facts the facts of the guide
     * @return the lines, with no header
     */
    static String sources(List<ValueSet> sets, GuideFacts facts) {
        StringBuilder out = new StringBuilder();
        for (ValueSet set : sets) {
            line(out, set.artifact(), 0, set.name(), "", set.source(), set.line());
            int element = 1;
            int include = 0;
            for (Part part : parts(set, facts)) {
                if (part.property() != null) {
                    line(out, set.artifact(), element++, "compose.include[" + include + "]", part.value().replaceAll("\\s+", " "), part.source(), part.line());
                }
                for (int i = 0; i < part.listed().size(); i++) {
                    Member member = part.listed().get(i);
                    line(out, set.artifact(), element++, "compose.include[" + include + "].concept[" + i + "]", code(member.concept()),
                            member.source(), member.line());
                }
                include++;
            }
        }
        List<Member> own = ofTheGuide(sets, facts);
        if (!own.isEmpty()) {
            String artifact = "CodeSystem-" + codeSystemId(facts);
            line(out, artifact, 0, codeSystemId(facts), "", own.getFirst().source(), own.getFirst().line());
            for (int i = 0; i < own.size(); i++) {
                line(out, artifact, i + 1, "concept[" + i + "]", own.get(i).concept().id(), own.get(i).source(), own.get(i).line());
            }
        }
        return out.toString();
    }

    /**
     * The members the knowledge base has for each value set with a concept set, a line each:
     * the value set, the code system, the code and the name. {@link GuideCheck} counts them against
     * the members that HL7's server gives.
     *
     * @param sets  the value sets of the guide
     * @param facts the facts of the guide
     * @return the list with its header, or the empty text when no value set has a concept set
     */
    static String members(List<ValueSet> sets, GuideFacts facts) {
        StringBuilder out = new StringBuilder();
        for (ValueSet set : sets) {
            if (set.sets().isEmpty()) {
                continue;
            }
            Map<String, GuideConcepts.Concept> all = new LinkedHashMap<>();
            set.members().forEach(member -> all.putIfAbsent(system(member.concept(), facts) + "\t" + code(member.concept()), member.concept()));
            for (NamedSet named : set.sets()) {
                named.set().members().forEach(member -> all.putIfAbsent(system(member, facts) + "\t" + code(member), member));
            }
            all.forEach((code, concept) -> out.append(set.name()).append('\t').append(code).append('\t')
                    .append(concept.name().replaceAll("\\s+", " ")).append('\n'));
        }
        return out.isEmpty() ? "" : "value set\tsystem\tcode\tname\n" + out;
    }

    private static void line(StringBuilder out, String artifact, int element, String name, String type, String source, int line) {
        out.append(artifact).append('\t').append(element).append('\t').append(name).append('\t').append(type).append('\t')
                .append(GuideExport.DOCUMENTS).append(source).append('\t').append(line).append('\t').append(line).append('\n');
    }
}
