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

import dev.ikm.komet.layout.body.KlNamedConcept;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import network.ike.komet.document.GitDocumentMaterializer.StoredBlock;
import network.ike.komet.document.GitDocumentMaterializer.StoredDocument;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a document names, for the journal that is partner to the document's own: the components its prose
 * names by token ({@code k:uuid=…[label]}), and what its structured blocks name, as each block's kind
 * says ({@link StructuredBlockKind#named}). A block names two sorts of thing with the same token. A
 * concept is a material, a hazard, a node of a tree; its identity is the identifier its token gives, or
 * derives from its name ({@link LocalConcepts}). A statement is something stated with a value, a finding
 * or a parameter of a decision, named by a sentence; it is not a concept, and is read apart, with its
 * value. A candidate is words a statement uses where it needs a concept and has none yet; it is read
 * apart too, with the field it stands in. Something named more than once is listed once, where it is first named, with how many times it
 * is named. Nothing here says whether the knowledge base has a concept: that is asked where the list is
 * shown.
 */
final class DocumentConcepts {

    /** The style of the blocks that state statements, which a finding names by {@code anf:name}. */
    private static final String STATEMENT_STYLE = "anf";
    /** How a block names the anf block that states a statement's value. */
    private static final String STATEMENT_REFERENCE = "anf:";
    /** The name an anf block gives its statement, in its attribute line. */
    private static final Pattern BLOCK_ID = Pattern.compile("(?:^|[\\[,\\s])id=([^,\\]\\s]+)");
    /** An anf block's result: an interval, and the concept or candidate that says what the number means. */
    private static final Pattern RESULT = Pattern.compile("^\\s*result::\\s*(\\[[^\\]]*\\])\\s*(?:(?:k:[^\\s\\[]*|candidate)\\[([^\\]]*)\\])?");
    /** An interval as a block writes it. */
    private static final Pattern INTERVAL = Pattern.compile("^\\s*[\\[(]\\s*([^,\\s]+)\\s*,\\s*([^\\])\\s]+)\\s*[\\])]\\s*(.*)$");

    private DocumentConcepts() {
    }

    /**
     * What a structured block calls something whose identity derives from its name: a concept, or a
     * statement, whose complex concept is named by its sentence.
     *
     * @param fqn    the concept's fully qualified name, or the statement's sentence
     * @param others the other labels the document's blocks give it
     */
    record BlockName(String fqn, List<String> others) {
    }

    /**
     * Something a block names, as its kind says, with its name settled across the document's blocks.
     *
     * @param naming   whether it is a concept or a statement
     * @param name     its name: a concept's fully qualified name, a statement's sentence
     * @param publicId a concept's public id, when its token gives one; empty when its identity derives from its name
     * @param others   the other labels the document's blocks give it
     * @param value    a statement's value in words; empty for a concept
     */
    record BlockNamed(StructuredBlockKind.Naming naming, String name, Optional<PublicId> publicId, List<String> others, String value) {

        /** A concept whose identity derives from its name. */
        static BlockNamed concept(String fqn, List<String> others) {
            return new BlockNamed(StructuredBlockKind.Naming.CONCEPT, fqn, Optional.empty(), others, "");
        }

        /** A statement, with its value in words. */
        static BlockNamed statement(String sentence, String value) {
            return new BlockNamed(StructuredBlockKind.Naming.STATEMENT, sentence, Optional.empty(), List.of(), value);
        }

        /** A candidate, with the field it stands in and its disposition. */
        static BlockNamed candidate(String words, String standing) {
            return new BlockNamed(StructuredBlockKind.Naming.CANDIDATE, words, Optional.empty(), List.of(), standing);
        }
    }

    /**
     * What a document names.
     *
     * @param named      the concepts and the statements, each once: the concepts the prose names in the
     *                   order it first names them, then what the blocks name in the order they name it
     * @param blockNames what the blocks call the concepts and the statements whose identities derive from
     *                   their names, by {@link #identifier}
     */
    record Reading(List<KlNamedConcept> named, Map<String, BlockName> blockNames) {

        /** A document that names nothing. */
        static final Reading NONE = new Reading(List.of(), Map.of());

        /**
         * @param concept something the document names
         * @return what the document's blocks call it, when its identity derives from its name; empty for a
         *         concept named by an identifier
         */
        Optional<BlockName> blockName(KlNamedConcept concept) {
            return Optional.ofNullable(blockNames.get(identifier(concept.publicId())));
        }
    }

    /**
     * Reads what an assembly names: the host's and then each included document's, in the order the lines
     * are shown.
     *
     * @param assembly the shown document with what it includes
     * @param identity the concept a block's fully qualified name names, as the view reads the store
     * @return what the assembly names
     */
    static Reading read(DocumentAssembly assembly, Function<String, PublicId> identity) {
        List<String> texts = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (StoredLine line : assembly.lines()) {
            if (seen.add(line.nid())) {                               // a line shown twice, in an abstract and in the body, is one line
                texts.add(line.text());
            }
        }
        List<BlockNamed> named = new ArrayList<>();
        Map<String, String> stated = new HashMap<>();                 // what each anf block of the document states, by the block's name
        Set<StoredDocument> documents = new HashSet<>();
        for (DocumentAssembly.Member member : assembly.members()) {
            StoredDocument document = member.document();
            if (!documents.add(document)) {
                continue;
            }
            LocalConcepts.Names names = StructuredBlocks.names(document);
            for (StoredBlock block : document.blocks().values()) {
                Optional<StructuredBlockKind> kind = StructuredBlocks.kindOf(block);
                if (kind.isEmpty()) {
                    continue;
                }
                StructuredBlockKind.Source source = StructuredBlocks.source(document, block);
                if (STATEMENT_STYLE.equals(kind.get().style())) {
                    Matcher id = BLOCK_ID.matcher(source.parameters());
                    if (id.find()) {
                        result(source.lines()).ifPresent(value -> stated.putIfAbsent(id.group(1), value));
                    }
                }
                for (StructuredBlockKind.Named token : kind.get().named(source)) {
                    // a component's identifier, and a candidate's words, are taken as written; a symbol's name is the document's
                    boolean asWritten = token.publicId().isPresent() || token.naming() == StructuredBlockKind.Naming.CANDIDATE;
                    String name = asWritten ? token.label() : names.fqn(token.identifier(), token.label());
                    List<String> others = asWritten ? List.<String>of() : names.others(token.identifier(), name);
                    named.add(new BlockNamed(token.naming(), name, token.publicId(), others, token.value()));
                }
            }
        }
        // a finding names the anf block that states it: its value is that block's result
        List<BlockNamed> valued = named.stream().map(n -> n.value().startsWith(STATEMENT_REFERENCE)
                ? new BlockNamed(n.naming(), n.name(), n.publicId(), n.others(), stated.getOrDefault(n.value().substring(STATEMENT_REFERENCE.length()), ""))
                : new BlockNamed(n.naming(), n.name(), n.publicId(), n.others(), words(n.value()))).toList();
        return read(texts, valued, identity);
    }

    /**
     * What lines of text and blocks name.
     *
     * @param lines    the document's lines, in order
     * @param named    what its structured blocks name, in order
     * @param identity the concept a fully qualified name names
     * @return what they name
     */
    static Reading read(List<String> lines, List<BlockNamed> named, Function<String, PublicId> identity) {
        Map<String, Found> found = new LinkedHashMap<>();
        for (String line : lines) {
            for (KonceptTokens.Found token : KonceptTokens.find(line)) {
                PublicId id;
                try {
                    id = KonceptTokens.publicId(token.kind(), token.id());
                } catch (IllegalArgumentException notAnIdentifier) {
                    continue;                                         // a token whose identifier is not one names nothing
                }
                if (id == null) {
                    continue;                                         // a nid names a component in one store only
                }
                found.computeIfAbsent(key(id), k -> new Found(KlNamedConcept.Kind.CONCEPT, id, token.name().orElse(token.id()))).mentions++;
            }
        }
        Map<String, BlockName> byIdentifier = new LinkedHashMap<>();
        for (BlockNamed block : named) {
            if (block.naming() == StructuredBlockKind.Naming.STATEMENT) {
                if (block.name().isBlank()) {
                    continue;
                }
                // a statement is counted apart from the concepts; its sentence names the complex concept it may be given
                PublicId itsConcept = identity.apply(block.name());
                PublicId id = itsConcept != null ? itsConcept : PublicIds.of(LocalConcepts.uuid(block.name()));
                Found statement = found.computeIfAbsent("statement:" + LocalConcepts.normal(block.name()),
                        k -> new Found(KlNamedConcept.Kind.STATEMENT, id, block.name()));
                statement.mentions++;
                if (statement.value.isEmpty()) {
                    statement.value = block.value();
                }
                byIdentifier.putIfAbsent(identifier(id), new BlockName(block.name(), block.others()));
            } else if (block.naming() == StructuredBlockKind.Naming.CANDIDATE) {
                if (block.name().isBlank()) {
                    continue;
                }
                // a candidate has no concept yet; a concept the store has under exactly its words is the one a person may mean
                PublicId sameName = identity.apply(block.name());
                PublicId id = sameName != null ? sameName : PublicIds.of(LocalConcepts.uuid(block.name()));
                Found candidate = found.computeIfAbsent("candidate:" + LocalConcepts.normal(block.name()),
                        k -> new Found(KlNamedConcept.Kind.CANDIDATE, id, block.name()));
                candidate.mentions++;
                // where it stands, each place once: a candidate may be a topic in one statement and a method in another
                if (!block.value().isBlank() && !List.of(candidate.value.split("; ")).contains(block.value())) {
                    candidate.value = candidate.value.isEmpty() ? block.value() : candidate.value + "; " + block.value();
                }
            } else if (block.publicId().isPresent()) {
                PublicId id = block.publicId().get();
                found.computeIfAbsent(key(id), k -> new Found(KlNamedConcept.Kind.CONCEPT, id, block.name().isBlank() ? nameOf(id) : block.name())).mentions++;
            } else if (!block.name().isBlank()) {
                PublicId id = identity.apply(block.name());
                if (id != null) {
                    found.computeIfAbsent(key(id), k -> new Found(KlNamedConcept.Kind.CONCEPT, id, block.name())).mentions++;
                    byIdentifier.putIfAbsent(identifier(id), new BlockName(block.name(), block.others()));
                }
            }
        }
        return new Reading(found.values().stream().map(f -> new KlNamedConcept(f.kind, f.id, f.name, f.value, f.mentions)).toList(),
                Map.copyOf(byIdentifier));
    }

    /**
     * What an anf block states, in words: its result's interval, and what the number is a measure of.
     *
     * @param lines the block's lines
     * @return the value, as "0.83 to 0.95, population share"; empty when the block states no result
     */
    static Optional<String> result(List<String> lines) {
        for (String line : lines) {
            Matcher result = RESULT.matcher(line);
            if (result.find()) {
                String interval = words(result.group(1));
                String measure = result.group(2) == null ? "" : result.group(2).strip();
                return Optional.of(measure.isEmpty() ? interval : interval + ", " + measure.substring(0, 1).toLowerCase() + measure.substring(1));
            }
        }
        return Optional.empty();
    }

    /**
     * A value as a block writes it, in words: {@code [0.3,0.7]} reads "0.3 to 0.7", {@code [1,1]} reads
     * "1", and what follows the interval follows it. Anything else is left as it is written.
     *
     * @param value the value as written
     * @return the value in words
     */
    static String words(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        Matcher interval = INTERVAL.matcher(value);
        if (!interval.matches()) {
            return value.strip();
        }
        String low = interval.group(1);
        String high = interval.group(2);
        String rest = interval.group(3).strip();
        return (low.equals(high) ? low : low + " to " + high) + (rest.isEmpty() ? "" : " " + rest);
    }

    /** The name the open store gives a component, else its identifier. */
    private static String nameOf(PublicId id) {
        try {
            if (PrimitiveData.running() && PrimitiveData.get().hasPublicId(id)) {
                return PrimitiveData.textOptional(PrimitiveData.nid(id)).map(String::strip).filter(name -> !name.isEmpty()).orElse(identifier(id));
            }
        } catch (RuntimeException storeCannotSay) {
            // named by its identifier
        }
        return identifier(id);
    }

    /** A public id as one string, whichever order its UUIDs are given in: the least of them. */
    static String identifier(PublicId id) {
        return java.util.Arrays.stream(id.asUuidArray()).map(java.util.UUID::toString).sorted().findFirst().orElse(id.toString());
    }

    /**
     * What one concept is counted under, whichever of its identifiers a text names it by: the component
     * the open store has for the id, else the least of the id's UUIDs.
     */
    private static String key(PublicId id) {
        try {
            if (PrimitiveData.running() && PrimitiveData.get().hasPublicId(id)) {
                return "nid:" + PrimitiveData.nid(id);
            }
        } catch (RuntimeException storeCannotSay) {
            // counted by its identifier
        }
        return identifier(id);
    }

    private static final class Found {
        final KlNamedConcept.Kind kind;
        final PublicId id;
        final String name;
        String value = "";
        int mentions;

        Found(KlNamedConcept.Kind kind, PublicId id, String name) {
            this.kind = kind;
            this.id = id;
            this.name = name;
        }
    }
}
