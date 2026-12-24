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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The logical model of an HL7 guide: the classes a document states, each with its attributes,
 * and each written as one artifact of FHIR, a {@code StructureDefinition} of the kind
 * {@code logical} ({@code notes/plan-2026-12-23-hl7-ballots-stage-3.adoc} in ike-dev, step 2).
 *
 * <p>An attribute names its type as the document writes it. The name stands for a choice of
 * classes that the document states, for another class of the model, or for a type of FHIR's.
 * Where the document's name is not FHIR's own, a fact of the guide states what it stands for, so
 * that a work group can change it with no change to Komet:
 *
 * <pre>
 * type.float = decimal
 * type.Practitioner = Reference(Practitioner)
 * </pre>
 *
 * <p>In a fact, a name with bars between is a choice of types, and {@code Reference(...)} is
 * FHIR's reference to the classes or resources named. A name is settled in this order: a choice
 * of the document, a class of the model, a fact, and last FHIR's type of that name.
 *
 * <p>What is written here is what HL7's publisher 3.0.11 accepted for the ten classes of the ANF
 * ballot on 2026-12-24, with no message of its own: a differential alone, the class as the first
 * element, an abstract class and its kinds, an attribute of several types under one name, and a
 * value set bound to an attribute whose type is a class of the model.
 */
public final class GuideModel {

    /** The folder of a guide's artifacts. */
    static final String RESOURCES = "input/resources/";

    /** The list that says, for each artifact and each of its elements, the line of the document it is from. */
    static final String SOURCES = GuideExport.DOCUMENTS + "artifact-sources.tsv";

    /** The address of the types FHIR defines. */
    private static final String FHIR = "http://hl7.org/fhir/StructureDefinition/";

    /** FHIR's extension that states what a type can do, and its word for a type whose elements take a value set. */
    private static final String CHARACTERISTICS = FHIR + "structuredefinition-type-characteristics";

    private static final Pattern REFERENCE = Pattern.compile("^Reference\\((.*)\\)$");

    private static final Pattern SENTENCE = Pattern.compile("^(.*?[.!?])(\\s|$)");

    /** The simple types of FHIR R5, which a document names as FHIR does. */
    private static final Set<String> SIMPLE = Set.of("base64Binary", "boolean", "canonical", "code", "date", "dateTime", "decimal", "id",
            "instant", "integer", "integer64", "markdown", "oid", "positiveInt", "string", "time", "unsignedInt", "uri", "url", "uuid");

    /**
     * One attribute of a class.
     *
     * @param name        its name
     * @param type        its type as the document writes it
     * @param min         the fewest values it takes
     * @param max         the most values it takes, a number or {@code *}
     * @param description what the document says of it, as plain text
     * @param source      the document that states it, by its path under the guide's {@code ike-documents}
     * @param line        the line of that document that states its name, from 1
     * @param typeLine    the line that states its type
     * @param types       FHIR's types for it, as an element states them, where they are settled already; null where
     *                    the name of its type settles them
     */
    public record Attribute(String name, String type, int min, String max, String description, String source, int line, int typeLine,
                            List<Object> types) {

        /** Makes one; the types are copied. */
        public Attribute {
            types = types == null ? null : List.copyOf(types);
        }

        /**
         * An attribute whose types the name of its type settles.
         *
         * @param name        its name
         * @param type        its type as the document writes it
         * @param min         the fewest values it takes
         * @param max         the most values it takes
         * @param description what the document says of it
         * @param source      the document that states it
         * @param line        the line that states its name
         * @param typeLine    the line that states its type
         */
        public Attribute(String name, String type, int min, String max, String description, String source, int line, int typeLine) {
            this(name, type, min, max, description, source, line, typeLine, null);
        }
    }

    /**
     * One class of the model.
     *
     * @param name        its name, which is the id of its artifact
     * @param parent      the class it is a kind of, or null when the document states none
     * @param isAbstract  whether it is abstract: a class that only its kinds are instances of
     * @param description what the document says of it, in a sentence, as plain text
     * @param source      the document that states it, by its path under the guide's {@code ike-documents}
     * @param line        the line of that document its table starts at, from 1
     * @param attributes  its own attributes, in the order the document states them
     */
    public record ModelClass(String name, String parent, boolean isAbstract, String description, String source, int line,
                             List<Attribute> attributes) {

        /** Makes one; the attributes are copied. */
        public ModelClass {
            attributes = List.copyOf(attributes);
        }

        /** @return the name of the artifact's file, with no folder and no ending */
        public String artifact() {
            return "StructureDefinition-" + name;
        }
    }

    /**
     * The value set an attribute's values are from.
     *
     * @param valueSet the name of the value set, which is the id of its artifact
     * @param strength how far a value must be from it, in FHIR's word: {@code required}, {@code extensible},
     *                 {@code preferred} or {@code example}
     */
    public record Binding(String valueSet, String strength) { }

    /**
     * The model of one document.
     *
     * @param classes  its classes, in the order the document states them
     * @param choices  each choice of classes the document states, by the name an attribute's type has for it
     * @param bindings the value set of each attribute that has one, by the attribute's path, {@code ANFStatement.type}
     */
    public record Model(List<ModelClass> classes, Map<String, List<String>> choices, Map<String, Binding> bindings) {

        /** Makes one; all three are copied. */
        public Model {
            classes = List.copyOf(classes);
            choices = Map.copyOf(choices);
            bindings = Map.copyOf(bindings);
        }

        /**
         * A model with no value set.
         *
         * @param classes its classes
         * @param choices each choice of classes
         */
        public Model(List<ModelClass> classes, Map<String, List<String>> choices) {
            this(classes, choices, Map.of());
        }

        /**
         * The classes that are the type of an attribute with a value set. FHIR binds a value set
         * to an element whose type says it can be bound, so the artifact of each says so.
         *
         * @return their names
         */
        public Set<String> boundTypes() {
            Set<String> names = names();
            Set<String> out = new LinkedHashSet<>();
            for (ModelClass one : classes) {
                for (Attribute attribute : one.attributes()) {
                    if (!bindings.containsKey(one.name() + "." + attribute.name())) {
                        continue;
                    }
                    String type = attribute.type().strip();
                    if (choices.containsKey(type)) {
                        out.addAll(choices.get(type));
                    } else if (names.contains(type)) {
                        out.add(type);
                    }
                }
            }
            return out;
        }

        /** @return the names of the classes, in order */
        public Set<String> names() {
            Set<String> names = new LinkedHashSet<>();
            for (ModelClass one : classes) {
                names.add(one.name());
            }
            return names;
        }
    }

    private GuideModel() {
    }

    /**
     * One class as its artifact.
     *
     * @param one   the class
     * @param model the model it is a class of
     * @param facts the facts of the guide: its address, its status, the version of FHIR, and what a type's name stands for
     * @return the artifact, as {@link GuideJson} writes it
     * @throws GuideNotDone when the facts have no address of the guide
     */
    static Map<String, Object> artifact(ModelClass one, Model model, GuideFacts facts) {
        String canonical = facts.get("canonical");
        String address = canonical + "/StructureDefinition/" + one.name();
        String description = one.description().isBlank() ? one.name() : one.description();
        List<Object> elements = new ArrayList<>();
        elements.add(GuideJson.object(
                "id", one.name(),
                "path", one.name(),
                "short", brief(description),
                "definition", description));
        for (Attribute attribute : one.attributes()) {
            String path = one.name() + "." + attribute.name();
            String said = attribute.description().isBlank() ? attribute.name() : attribute.description();
            Binding binding = model.bindings().get(path);
            elements.add(GuideJson.object(
                    "id", path,
                    "path", path,
                    "short", brief(said),
                    "definition", said,
                    "min", attribute.min(),
                    "max", attribute.max(),
                    "type", attribute.types() != null ? attribute.types() : types(attribute.type(), model, facts),
                    "binding", binding == null ? null : GuideJson.object(
                            "strength", binding.strength(),
                            "valueSet", canonical + "/ValueSet/" + binding.valueSet())));
        }
        return GuideJson.object(
                "resourceType", "StructureDefinition",
                "id", one.name(),
                "extension", model.boundTypes().contains(one.name()) ? List.of(GuideJson.object("url", CHARACTERISTICS, "valueCode", "can-bind")) : null,
                "url", address,
                "name", one.name(),
                "title", one.name(),
                "status", facts.get("status"),
                "experimental", facts.get("experimental", "false").equals("true"),
                "description", description,
                "fhirVersion", facts.get("fhir-version"),
                "kind", "logical",
                "abstract", one.isAbstract(),
                "type", address,
                "baseDefinition", one.parent() == null || one.parent().isBlank() ? FHIR + "Base" : canonical + "/StructureDefinition/" + one.parent().strip(),
                "derivation", "specialization",
                "differential", GuideJson.object("element", elements));
    }

    /**
     * The types of FHIR that a type's name stands for, as the list an element states.
     *
     * @param written the name as the document writes it
     * @param model   the model
     * @param facts   the facts of the guide
     * @return one type, or several for a choice
     */
    static List<Object> types(String written, Model model, GuideFacts facts) {
        String canonical = facts.get("canonical");
        String name = written.strip();
        Set<String> classes = model.names();
        String stated = model.choices().containsKey(name) ? String.join(" | ", model.choices().get(name))
                : classes.contains(name) ? name : facts.get("type." + name, name);
        List<Object> types = new ArrayList<>();
        for (String part : stated.split("\\|")) {
            if (!part.isBlank()) {
                types.add(type(part.strip(), classes, canonical));
            }
        }
        return types;
    }

    /**
     * One type as an element states it.
     *
     * @param one       the name of a class or of a type of FHIR's, or {@code Reference(...)}
     * @param classes   the names of the guide's classes
     * @param canonical the address of the guide
     * @return the type
     */
    static Map<String, Object> type(String one, Set<String> classes, String canonical) {
        Matcher reference = REFERENCE.matcher(one);
        if (!reference.matches()) {
            return GuideJson.object("code", classes.contains(one) ? canonical + "/StructureDefinition/" + one : one);
        }
        List<Object> targets = new ArrayList<>();
        for (String target : reference.group(1).split(",")) {
            String named = target.strip();
            if (!named.isEmpty()) {
                targets.add(classes.contains(named) ? canonical + "/StructureDefinition/" + named : named.contains(":") ? named : FHIR + named);
            }
        }
        return GuideJson.object("code", "Reference", "targetProfile", targets.isEmpty() ? null : targets);
    }

    /**
     * The attributes whose type the document and the guide leave open: the name is no choice of
     * the document, no class of the model, no fact of the guide states it, and it is not one of
     * FHIR's simple types. Each is written as FHIR's type of that name, so each is a name to check.
     *
     * @param model the model
     * @param facts the facts of the guide
     * @return the attributes with such a type, in the model's order
     */
    static List<Attribute> typesLeftOpen(Model model, GuideFacts facts) {
        Set<String> classes = model.names();
        List<Attribute> out = new ArrayList<>();
        for (ModelClass one : model.classes()) {
            for (Attribute attribute : one.attributes()) {
                String written = attribute.type().strip();
                if (attribute.types() == null && !model.choices().containsKey(written) && !classes.contains(written) && !SIMPLE.contains(written)
                        && facts.get("type." + written, null) == null) {
                    out.add(attribute);
                }
            }
        }
        return out;
    }

    /**
     * The list of where each artifact and each of its elements is from: a line for the class, at
     * the line its table starts, then a line for each attribute, numbered as its element is in
     * the artifact, with the line of its name and the line of its type. {@link GuideCheck} reads
     * it, to trace a message of the publisher to its line.
     *
     * @param model the model
     * @return the list, as the text of {@value #SOURCES}
     */
    static String sources(Model model) {
        StringBuilder out = new StringBuilder("artifact\telement\tname\ttype\tsource\tline\ttype line\n");
        for (ModelClass one : model.classes()) {
            out.append(one.artifact()).append("\t0\t").append(one.name()).append("\t\t")
                    .append(GuideExport.DOCUMENTS).append(one.source()).append('\t').append(one.line()).append('\t').append(one.line()).append('\n');
            int element = 1;
            for (Attribute attribute : one.attributes()) {
                out.append(one.artifact()).append('\t').append(element++).append('\t').append(attribute.name()).append('\t')
                        .append(attribute.type().strip()).append('\t').append(GuideExport.DOCUMENTS).append(attribute.source()).append('\t')
                        .append(attribute.line()).append('\t').append(attribute.typeLine()).append('\n');
            }
        }
        return out.toString();
    }

    /** The first sentence of a text with no full stop after it: what FHIR calls the short of an element. */
    static String brief(String text) {
        Matcher sentence = SENTENCE.matcher(text.strip());
        String first = sentence.find() ? sentence.group(1) : text.strip();
        return first.endsWith(".") ? first.substring(0, first.length() - 1) : first;
    }
}
