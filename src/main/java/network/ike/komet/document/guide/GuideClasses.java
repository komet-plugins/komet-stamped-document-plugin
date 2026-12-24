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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The classes of a guide that are written from the knowledge base. A paragraph that is one mark,
 * with a line above it, names each:
 *
 * <pre>
 * [model-class=UCUMUnit]
 * k:uuid=8c58323f-a861-536d-81bf-b22b047ed435[UCUM Unit Pattern]
 * </pre>
 *
 * <p>The mark names a pattern, or the concept of a class of a data model. Each field of a pattern,
 * or each element of a class, is an attribute. With a class of a data model comes each class of the
 * same model that it stands on or names as a type: HL7's publisher 3.0.11 stops when a class stands
 * on one that the guide does not have.
 *
 * <p>One table gives FHIR's type for each type of the knowledge base. A fact of the guide replaces
 * a row, as in {@code type.System.Date = dateTime}. An attribute whose type FHIR has no type for is
 * left out, with a message.
 */
final class GuideClasses {

    /** FHIR's type for the data type of a pattern's field, by its name in lower case. */
    private static final Map<String, String> FIELD_TYPES = Map.ofEntries(Map.entry("string", "string"), Map.entry("boolean", "boolean"),
            Map.entry("integer", "integer"), Map.entry("long", "integer64"), Map.entry("decimal", "decimal"), Map.entry("float", "decimal"),
            Map.entry("double", "decimal"), Map.entry("concept", "Coding"), Map.entry("instant", "instant"), Map.entry("uuid", "uuid"));

    /** FHIR's type for a type of a data model. */
    private static final Map<String, String> MODEL_TYPES = Map.ofEntries(Map.entry("System.String", "string"), Map.entry("System.Boolean", "boolean"),
            Map.entry("System.Integer", "integer"), Map.entry("System.Long", "integer64"), Map.entry("System.Decimal", "decimal"),
            Map.entry("System.Code", "Coding"), Map.entry("System.Concept", "CodeableConcept"), Map.entry("System.Date", "date"),
            Map.entry("System.DateTime", "dateTime"), Map.entry("System.Time", "time"), Map.entry("System.Quantity", "Quantity"),
            Map.entry("System.Ratio", "Ratio"), Map.entry("System.Any", "Base"), Map.entry("interval<System.DateTime>", "Period"),
            Map.entry("interval<System.Quantity>", "Range"));

    /** The words the name of a data type ends with that are no part of the type: {@code String display field}. */
    private static final Pattern TYPE_WORDS = Pattern.compile("(?i)(\\s*\\([^)]*\\)|\\s+(display field|field|data type|literal))+$");

    private static final Pattern MANY = Pattern.compile("(?i)^list<(.*)>$");
    private static final Pattern CHOICE = Pattern.compile("(?i)^choice<(.*)>$");

    /**
     * A class that the document names by a mark.
     *
     * @param name   the name the document gives it, which is the id of its artifact
     * @param known  the class, as the knowledge base states it
     * @param source the document, by its path under the guide's {@code ike-documents}
     * @param line   the line above the mark that names the class, from 1
     */
    record Named(String name, GuideConcepts.Known known, String source, int line) { }

    private final GuideFacts facts;
    private final GuideConcepts concepts;
    private final Consumer<String> messages;
    private final Map<String, String> names = new LinkedHashMap<>();
    private final Map<String, GuideModel.ModelClass> classes = new LinkedHashMap<>();
    private final Map<String, Set<String>> with = new LinkedHashMap<>();

    /**
     * Writes the classes.
     *
     * @param named    the classes that the document names, each name once
     * @param facts    the facts of the guide
     * @param concepts the knowledge base
     * @param messages where a message for the author goes, with its line of the document
     */
    GuideClasses(List<Named> named, GuideFacts facts, GuideConcepts concepts, Consumer<String> messages) {
        this.facts = facts;
        this.concepts = concepts;
        this.messages = messages;
        // a class that the document names has the document's name wherever another class names it
        named.forEach(each -> names.putIfAbsent(each.known().id(), each.name()));
        Map<String, Set<String>> stands = new LinkedHashMap<>();
        for (Named each : named) {
            Set<String> reached = new LinkedHashSet<>();
            Deque<GuideConcepts.Known> open = new ArrayDeque<>(List.of(each.known()));
            Set<String> seen = new HashSet<>(Set.of(each.known().id()));
            while (!open.isEmpty()) {
                GuideConcepts.Known one = open.removeFirst();
                String name = one == each.known() ? each.name() : name(one);
                Set<GuideConcepts.Known> uses = new LinkedHashSet<>();
                if (!classes.containsKey(name)) {
                    classes.put(name, write(name, one, each, uses));
                    stands.put(name, new LinkedHashSet<>(uses.stream().map(this::name).toList()));
                } else {
                    // written with an earlier class; what it names in turn is still reached from this one
                    write(name, one, null, uses);
                }
                for (GuideConcepts.Known used : uses) {
                    if (seen.add(used.id())) {
                        reached.add(name(used));
                        open.addLast(used);
                    }
                }
            }
            with.put(each.name(), reached);
        }
    }

    /** @return the classes, each once: a class the document names, then those written with it */
    List<GuideModel.ModelClass> classes() {
        return List.copyOf(classes.values());
    }

    /**
     * The classes that a class stands on or names as a type, and those that they name in turn.
     *
     * @param name a class the document names
     * @return their names, the nearest first; empty for a pattern
     */
    List<String> with(String name) {
        return List.copyOf(with.getOrDefault(name, Set.of()));
    }

    /** The name of a class in the guide: the document's own, or its model's name and its name as one word. */
    private String name(GuideConcepts.Known known) {
        return names.computeIfAbsent(known.id(), id -> known.name().replaceAll("[^A-Za-z0-9]+", ""));
    }

    private GuideModel.ModelClass write(String name, GuideConcepts.Known known, Named from, Set<GuideConcepts.Known> uses) {
        GuideConcepts.Known base = known.base().isEmpty() ? null : concepts.classNamed(known.model(), known.base()).orElse(null);
        if (base != null) {
            uses.add(base);
        }
        List<GuideModel.Attribute> attributes = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (GuideConcepts.KnownAttribute attribute : known.attributes()) {
            Matcher list = MANY.matcher(attribute.type());
            boolean many = list.matches();
            String type = known.pattern() ? TYPE_WORDS.matcher(attribute.type()).replaceFirst("") : many ? list.group(1).strip() : attribute.type();
            List<String> stands = known.pattern() ? fieldType(type) : types(type, known, uses);
            if (stands.isEmpty()) {
                if (from != null) {
                    messages.accept(from.source() + ":" + from.line() + ": FHIR has no type for " + (known.pattern()
                            ? "the data type \"" + type + "\" of the field \"" + attribute.name() + "\"; the field"
                            : "\"" + type + "\", the type of the element \"" + attribute.name() + "\"; the element")
                            + " is left out of the logical model \"" + name + "\"");
                }
                continue;
            }
            String word = known.pattern() ? word(attribute.name()) : attribute.name();
            String own = word;
            for (int again = 2; !taken.add(own); again++) {
                own = word + again;
            }
            attributes.add(new GuideModel.Attribute(stands.size() > 1 ? own + "[x]" : own, attribute.type().replaceAll("\\s+", " "),
                    attribute.min().matches("\\d+") ? Integer.parseInt(attribute.min()) : 0,
                    attribute.max().matches("\\d+|\\*") && !(many && attribute.max().equals("1")) ? attribute.max() : many ? "*" : "1", attribute.description(),
                    from == null ? "" : from.source(), from == null ? 0 : from.line(), from == null ? 0 : from.line(),
                    stands.stream().map(this::type).toList()));
        }
        return new GuideModel.ModelClass(name, base == null ? null : name(base), false, known.description(), from == null ? "" : from.source(),
                from == null ? 0 : from.line(), attributes);
    }

    /** FHIR's type for the data type of a pattern's field, by the guide's fact first; empty when there is none. */
    private List<String> fieldType(String type) {
        String stated = facts.get("type." + type, FIELD_TYPES.get(type.toLowerCase(Locale.ROOT)));
        return stated == null ? List.of() : parts(stated);
    }

    /**
     * FHIR's types for a type of a data model.
     *
     * @param written the type, with no list around it
     * @param in      the class whose element has it
     * @param uses    where a class of the same model that the type names is noted
     * @return each type once, with a number sign before the name of a class of the guide; empty when FHIR has no type for
     *         one of them
     */
    private List<String> types(String written, GuideConcepts.Known in, Set<GuideConcepts.Known> uses) {
        Matcher choice = CHOICE.matcher(written);
        Set<String> out = new LinkedHashSet<>();
        Set<GuideConcepts.Known> named = new LinkedHashSet<>();
        for (String part : choice.matches() ? split(choice.group(1)) : List.of(written)) {
            String type = part.replaceFirst("(?i)^interval<", "interval<");
            String stated = facts.get("type." + type, MODEL_TYPES.get(type));
            if (stated != null) {
                out.addAll(parts(stated));
                continue;
            }
            GuideConcepts.Known known = concepts.classNamed(in.model(), type).orElse(null);
            if (known == null) {
                return List.of();
            }
            named.add(known);
            out.add("#" + name(known));
        }
        uses.addAll(named);
        return List.copyOf(out);
    }

    /** The parts of a choice, {@code A | B}, as a fact writes it. */
    private static List<String> parts(String stated) {
        return java.util.Arrays.stream(stated.split("\\|")).map(String::strip).filter(part -> !part.isEmpty()).toList();
    }

    /** The types within a choice: those that a comma parts, with what is between angle brackets whole. */
    static List<String> split(String inner) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inner.length(); i++) {
            char at = inner.charAt(i);
            depth += at == '<' ? 1 : at == '>' ? -1 : 0;
            if (at == ',' && depth == 0) {
                out.add(inner.substring(start, i).strip());
                start = i + 1;
            }
        }
        out.add(inner.substring(start).strip());
        return out;
    }

    /** One type as an element states it. */
    private Object type(String name) {
        return name.startsWith("#") ? GuideJson.object("code", facts.get("canonical") + "/StructureDefinition/" + name.substring(1))
                : GuideModel.type(name, Set.of(), facts.get("canonical"));
    }

    /** A name as one word that starts with a small letter: {@code UCUM code} is {@code ucumCode}. */
    static String word(String name) {
        StringBuilder out = new StringBuilder();
        for (String word : name.replaceAll("\\([^)]*\\)", " ").split("[^A-Za-z0-9]+")) {
            if (word.isEmpty()) {
                continue;
            }
            out.append(out.isEmpty() ? word.toLowerCase(Locale.ROOT) : Character.toUpperCase(word.charAt(0)) + word.substring(1).toLowerCase(Locale.ROOT));
        }
        return out.isEmpty() || !Character.isLetter(out.charAt(0)) ? "field" + out : out.toString();
    }
}
