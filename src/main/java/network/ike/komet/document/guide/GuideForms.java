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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The questionnaire blocks of an IKE Document, as artifacts of an HL7 guide: a FHIR
 * {@code Questionnaire} for each, a value set for each list of choices that questions share, and a
 * code system of the guide's own for the choices that their source states with more than one code,
 * or with none.
 *
 * <p>The block also states the ANF statement that each answer makes. FHIR's Questionnaire has no
 * place for it, so it stays in the document.
 *
 * <p>What is written here is what HL7's publisher 3.0.11 accepted on 2026-12-24 for a form of the
 * NIH's repository of common data elements, with no error. A data element is one more code of its
 * question, for which the publisher gives information alone. The form's place in the repository is an
 * identifier that is an address, for which it gives nothing.
 */
final class GuideForms {

    /** The fact that replaces the id of the code system of choices. */
    static final String CHOICE_SYSTEM_ID = "choice-system.id";

    /** The fact that replaces its title. */
    static final String CHOICE_SYSTEM_TITLE = "choice-system.title";

    /** The fact that replaces its description. */
    static final String CHOICE_SYSTEM_DESCRIPTION = "choice-system.description";

    /** The word a form gives the NIH's repository of common data elements, and the repository's address. */
    private static final String NIH = "nih-cde";
    private static final String NIH_ADDRESS = "https://cde.nlm.nih.gov";

    /** The address FHIR gives each code system that a form names by a word: HL7's own list, hl7.terminology 7.5.0, read 2026-12-24. */
    private static final Map<String, String> SYSTEMS = Map.of(
            "NCIt", "http://ncicb.nci.nih.gov/xml/owl/EVS/Thesaurus.owl",
            "LOINC", GuideConcepts.LOINC,
            "SNOMEDCT", GuideConcepts.SNOMED,
            "UMLS", "http://terminology.hl7.org/CodeSystem/umls",
            NIH, NIH_ADDRESS);

    /** FHIR's extension that states a unit a person may give a quantity in. */
    private static final String UNIT = "http://hl7.org/fhir/StructureDefinition/questionnaire-unitOption";

    /**
     * One questionnaire block of the document.
     *
     * @param id          the block's id
     * @param description the paragraph above the block, as plain text; empty when there is none
     * @param content     the lines between its fences
     * @param form        the form those lines are
     * @param source      the document, by its path under the guide's {@code ike-documents}
     * @param line        the line of that document that starts the block, from 1
     * @param fence       the line of its first fence, so that line n of the content is n lines below it
     */
    record Block(String id, String description, String content, GuideFormReader.Form form, String source, int line, int fence) { }

    /**
     * One choice that has a code of the guide's own.
     *
     * @param code       the code
     * @param labels     the words of the choice, the first the code's own
     * @param definition what the code stands for
     */
    private record Own(String code, Set<String> labels, String definition) { }

    private final GuideFacts facts;
    private final GuideConcepts concepts;
    private final Consumer<String> messages;
    private final Map<String, Map<String, Object>> artifacts = new LinkedHashMap<>();
    private final Map<String, Own> own = new LinkedHashMap<>();
    private final StringBuilder sources = new StringBuilder();
    private Block firstWithOwn;
    private int questionnaires;
    private int valueSets;

    /**
     * Makes the artifacts of the forms of one guide.
     *
     * @param facts    the facts of the guide
     * @param concepts the knowledge base, for the unit of a question
     * @param messages where a message for the author goes, with its line of the document
     */
    GuideForms(GuideFacts facts, GuideConcepts concepts, Consumer<String> messages) {
        this.facts = facts;
        this.concepts = concepts;
        this.messages = messages;
    }

    /** @return each artifact by the name of its file, with no folder and no ending, the code system of choices last */
    Map<String, Map<String, Object>> artifacts() {
        Map<String, Map<String, Object>> all = new LinkedHashMap<>(artifacts);
        if (!own.isEmpty()) {
            all.put("CodeSystem-" + systemId(), codeSystem());
        }
        return all;
    }

    /** @return the lines of the list of where each artifact is from, with no header, as {@link GuideValues#sources} writes them */
    String sources() {
        StringBuilder all = new StringBuilder(sources);
        if (!own.isEmpty()) {
            line(all, "CodeSystem-" + systemId(), 0, systemId(), "", firstWithOwn, firstWithOwn.line());
        }
        return all.toString();
    }

    /** @return how many Questionnaires there are */
    int questionnaires() {
        return questionnaires;
    }

    /** @return how many value sets there are, one for each list of choices that questions share */
    int valueSets() {
        return valueSets;
    }

    /** @return whether a choice has a code of the guide's own, so that the code system of choices is written */
    boolean hasCodeSystem() {
        return !own.isEmpty();
    }

    /** An id as FHIR takes one: letters, digits, hyphens and full stops, 64 at most. */
    static String id(String written) {
        String id = written.replaceAll("[^A-Za-z0-9.-]+", "-");
        return id.length() > 64 ? id.substring(0, 64) : id;
    }

    /**
     * Writes the artifacts of one block.
     *
     * @param block the block, whose form has no problem
     * @return the id of the value set of each list of choices that its questions share, in the order they first name them
     */
    List<String> add(Block block) {
        GuideFormReader.Form form = block.form();
        String id = id(block.id());
        String artifact = "Questionnaire-" + id;
        questionnaires++;
        line(sources, artifact, 0, id, "", block, block.line());
        Map<String, String> shared = new LinkedHashMap<>();
        List<Object> items = new ArrayList<>();
        int groups = 0;
        int element = 1;
        for (GuideFormReader.Item item : form.items()) {
            String at = "item[" + items.size() + "]";
            switch (item) {
                case GuideFormReader.Question question -> {
                    line(sources, artifact, element++, at, question.id(), block, block.fence() + question.line());
                    items.add(question(question, block, shared));
                }
                case GuideFormReader.Group group -> {
                    int line = lineOf(block, "group", group.label());
                    line(sources, artifact, element++, at, "group-" + ++groups, block, line);
                    List<Object> within = new ArrayList<>();
                    for (GuideFormReader.Question question : group.questions()) {
                        line(sources, artifact, element++, at + ".item[" + within.size() + "]", question.id(), block, block.fence() + question.line());
                        within.add(question(question, block, shared));
                    }
                    List<Object> codes = elements(group.elements(), "group", group.label(), block, line);
                    items.add(GuideJson.object("linkId", "group-" + groups,
                            "code", codes.isEmpty() ? null : codes,
                            "text", group.label(),
                            "type", "group",
                            "item", within.isEmpty() ? null : within));
                }
            }
        }
        String title = form.title().isBlank() ? block.id() : form.title();
        artifacts.put(artifact, GuideJson.object(
                "resourceType", "Questionnaire",
                "id", id,
                "url", facts.get("canonical") + "/Questionnaire/" + id,
                "identifier", source(form, block),
                "name", GuideValues.name(id),
                "title", title,
                "status", facts.get("status"),
                "experimental", experimental(),
                "description", block.description().isBlank() ? title : block.description(),
                "item", items.isEmpty() ? null : items));
        return List.copyOf(shared.values());
    }

    private boolean experimental() {
        return facts.get("experimental", "false").equals("true");
    }

    /** The form's place in the repository it was taken from, as an identifier that is an address, or null. */
    private List<Object> source(GuideFormReader.Form form, Block block) {
        if (form.source().isBlank()) {
            return null;
        }
        String[] parts = form.source().split(":", 2);
        if (parts.length < 2 || !parts[0].equals(NIH)) {
            messages.accept(at(block, block.fence() + 1) + "the source \"" + form.source() + "\" of the form \"" + form.title()
                    + "\" is of a kind that Komet has no address for; it is left out");
            return null;
        }
        return List.of(GuideJson.object("system", "urn:ietf:rfc:3986", "value", NIH_ADDRESS + "/formView?tinyId=" + parts[1]));
    }

    private Map<String, Object> question(GuideFormReader.Question question, Block block, Map<String, String> shared) {
        int line = block.fence() + question.line();
        List<Object> codes = new ArrayList<>(codes(question.code(), "", "question", question.label(), block, line));
        codes.addAll(elements(question.elements(), "question", question.label(), block, line));
        if (question.unit() != null) {
            return GuideJson.object(
                    "extension", List.of(GuideJson.object("url", UNIT, "valueCoding", unit(question.unit()))),
                    "linkId", question.id(),
                    "code", codes.isEmpty() ? null : codes,
                    "text", question.label(),
                    "type", "quantity");
        }
        String valueSet = null;
        List<Object> options = null;
        if (question.list().isEmpty()) {
            options = question.choices().stream().map(choice -> (Object) GuideJson.object("valueCoding", coding(choice, block))).toList();
        } else {
            valueSet = facts.get("canonical") + "/ValueSet/" + shared.computeIfAbsent(question.list(), list -> valueSet(list, question.choices(), block));
        }
        return GuideJson.object(
                "linkId", question.id(),
                "code", codes.isEmpty() ? null : codes,
                "text", question.label(),
                // FHIR R5's word for a question with one choice; R4's is another
                "type", facts.get("fhir-version").startsWith("4") ? "choice" : "coding",
                "answerValueSet", valueSet,
                "answerOption", options == null || options.isEmpty() ? null : options);
    }

    /** A unit as the code of its concept, or its words alone when the knowledge base has no public code for it. */
    private Map<String, Object> unit(GuideFormReader.Unit unit) {
        GuideConcepts.Concept concept = unit.id().isEmpty() ? null : concepts.find(unit.kind(), unit.id()).orElse(null);
        return concept != null && concept.isPublic()
                ? GuideJson.object("system", concept.system(), "code", concept.code(), "display", concept.name().isEmpty() ? null : concept.name())
                : GuideJson.object("display", unit.label());
    }

    /** Each code of {@code NCIt:C169076:C18136}, in the address of its code system. */
    private List<Object> codes(String written, String name, String what, String label, Block block, int line) {
        if (written.isBlank()) {
            return List.of();
        }
        String[] parts = written.strip().split(":");
        String system = SYSTEMS.get(parts[0]);
        if (system == null || parts.length < 2) {
            messages.accept(at(block, line) + "the code \"" + written.strip() + "\" of the " + what + " \"" + label
                    + "\" is of a code system that Komet has no address for; the code is left out");
            return List.of();
        }
        List<Object> out = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            out.add(GuideJson.object("system", system, "code", parts[i], "display", name.isBlank() || parts.length > 2 ? null : name));
        }
        return out;
    }

    private List<Object> elements(List<GuideFormReader.Element> elements, String what, String label, Block block, int line) {
        List<Object> out = new ArrayList<>();
        for (GuideFormReader.Element element : elements) {
            out.addAll(codes(element.reference(), element.name(), what, label, block, line));
        }
        return out;
    }

    /** A choice as a code: the one its source gives it, or a code of the guide's own when it gives several, or none. */
    private Map<String, Object> coding(GuideFormReader.Choice choice, Block block) {
        String written = choice.code().strip();
        String[] parts = written.split(":");
        if (parts.length == 2 && SYSTEMS.containsKey(parts[0])) {
            return GuideJson.object("system", SYSTEMS.get(parts[0]), "code", parts[1], "display", choice.label());
        }
        String code = written;
        String definition;
        if (written.isEmpty()) {
            String words = choice.label().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("^-|-$", "");
            code = id(block.id()) + "." + (words.isEmpty() ? "choice" : words);
            definition = "The choice \"" + choice.label() + "\" of the form \"" + block.form().title() + "\", which its source states with no code.";
        } else {
            List<String> codes = List.of(parts).subList(Math.min(1, parts.length - 1), parts.length);
            String system = parts.length > 1 ? parts[0] + " " : "";
            definition = "The choice \"" + choice.label() + "\", which its source states with the " + (codes.size() == 1 ? "code " : "codes ") + system
                    + (codes.size() == 1 ? codes.getFirst() : String.join(", ", codes.subList(0, codes.size() - 1)) + " and " + codes.getLast()) + ".";
        }
        if (own.isEmpty()) {
            firstWithOwn = block;
        }
        own.computeIfAbsent(code, each -> new Own(each, new LinkedHashSet<>(), definition)).labels().add(choice.label());
        return GuideJson.object("system", systemAddress(), "code", code, "display", choice.label());
    }

    /** Writes the value set of a list of choices that questions share, and gives its id. */
    private String valueSet(String list, List<GuideFormReader.Choice> choices, Block block) {
        String id = id(block.id() + "-" + list);
        Map<Object, List<Object>> bySystem = new LinkedHashMap<>();
        for (GuideFormReader.Choice choice : choices) {
            Map<String, Object> coding = coding(choice, block);
            bySystem.computeIfAbsent(coding.get("system"), system -> new ArrayList<>())
                    .add(GuideJson.object("code", coding.get("code"), "display", coding.get("display")));
        }
        List<Object> includes = new ArrayList<>();
        bySystem.forEach((system, codes) -> includes.add(GuideJson.object("system", system, "concept", codes)));
        List<String> copyright = new ArrayList<>();
        if (bySystem.containsKey(GuideConcepts.SNOMED)) {
            copyright.add(GuideValues.SNOMED_COPYRIGHT);
        }
        if (bySystem.containsKey(GuideConcepts.LOINC)) {
            copyright.add(GuideValues.LOINC_COPYRIGHT);
        }
        artifacts.put("ValueSet-" + id, GuideJson.object(
                "resourceType", "ValueSet",
                "id", id,
                "url", facts.get("canonical") + "/ValueSet/" + id,
                "name", GuideValues.name(id),
                "title", block.form().title() + ": " + list,
                "status", facts.get("status"),
                "experimental", experimental(),
                "description", "The choices that questions of the form \"" + block.form().title() + "\" share.",
                "copyright", copyright.isEmpty() ? null : String.join("\n\n", copyright),
                "compose", GuideJson.object("include", includes)));
        line(sources, "ValueSet-" + id, 0, id, "", block, lineOf(block, "answers", list));
        valueSets++;
        return id;
    }

    private String systemId() {
        return facts.get(CHOICE_SYSTEM_ID, "choices-temporary");
    }

    private String systemAddress() {
        return facts.get("canonical") + "/CodeSystem/" + systemId();
    }

    private Map<String, Object> codeSystem() {
        List<Object> codes = new ArrayList<>();
        for (Own one : own.values()) {
            // A code that two choices of different words have: the first is its name, and the others are further names of it.
            List<Object> others = one.labels().stream().skip(1).map(label -> (Object) GuideJson.object("value", label)).toList();
            codes.add(GuideJson.object("code", one.code(), "display", one.labels().iterator().next(), "definition", one.definition(),
                    "designation", others.isEmpty() ? null : others));
        }
        return GuideJson.object(
                "resourceType", "CodeSystem",
                "id", systemId(),
                "url", systemAddress(),
                "name", GuideValues.name(systemId()),
                "title", facts.get(CHOICE_SYSTEM_TITLE, "Choices of this guide's forms"),
                "status", facts.get("status"),
                // HL7's form for a code system that its terminology group has not placed yet.
                "experimental", true,
                "description", facts.get(CHOICE_SYSTEM_DESCRIPTION,
                        "The choices of this guide's forms that their source states with more than one code, or with none."),
                "caseSensitive", true,
                "content", "complete",
                "concept", codes);
    }

    /** The line of the document where the block's text declares a part of that name, or the block's own line. */
    private static int lineOf(Block block, String word, String name) {
        Pattern declared = Pattern.compile("^\\s*" + word + ":\\s*\"?" + Pattern.quote(name) + "\"?(\\s.*)?$");
        List<String> lines = block.content().lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            if (declared.matcher(lines.get(i)).matches()) {
                return block.fence() + i + 1;
            }
        }
        return block.line();
    }

    private static String at(Block block, int line) {
        return block.source() + ":" + line + ": ";
    }

    private static void line(StringBuilder out, String artifact, int element, String name, String type, Block block, int line) {
        out.append(artifact).append('\t').append(element).append('\t').append(name).append('\t').append(type).append('\t')
                .append(GuideExport.DOCUMENTS).append(block.source()).append('\t').append(line).append('\t').append(line).append('\n');
    }
}
