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

import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.stamp.StateSet;
import dev.ikm.tinkar.coordinate.stamp.calculator.Latest;
import dev.ikm.tinkar.coordinate.stamp.calculator.StampCalculator;
import dev.ikm.tinkar.coordinate.stamp.calculator.StampCalculatorWithCache;
import dev.ikm.tinkar.coordinate.view.calculator.ViewCalculator;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.EntityVersion;
import dev.ikm.tinkar.entity.FieldDefinitionForEntity;
import dev.ikm.tinkar.entity.PatternEntityVersion;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.terms.EntityFacade;
import dev.ikm.tinkar.terms.KernelConcept;
import dev.ikm.tinkar.terms.KernelPattern;
import network.ike.komet.document.KonceptTokens;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The knowledge base as the export of an HL7 guide asks it about a concept that a document
 * names. A document names a concept by a mark, {@code k:sctid=398166005[Performed]} or
 * {@code k:uuid=…[Label]}. The export asks for the concept of the mark, and writes it into the
 * guide as a code.
 *
 * <p>A concept is written as the code a public code system gives it, where the knowledge base has
 * such a code for it. They are looked for in this order: its SNOMED CT identifier where the
 * concept is one of the International Edition, its LOINC code, its RxNorm identifier, and last
 * its SNOMED CT identifier where the concept is one of an extension. A concept of an extension is
 * last because HL7's terminology server reads a SNOMED CT code in the International Edition
 * unless a value set names another edition: on 2026-12-24 it knew no code of SNOMED CT's LOINC
 * extension, and it knew the LOINC code that the same concept has.
 *
 * <p>The module of a concept says whether it is one of the International Edition, and its
 * identifier does not. An identifier with the namespace of an extension stays the identifier of a
 * concept that the International Edition has taken in: of the 1,283 active SNOMED CT members of
 * the five concept sets of the statin measure, read on 2026-12-24, 237 have such an identifier,
 * and the module of each is SNOMED CT's core module. A concept with none of these codes is
 * written as a code of the guide's own code
 * system, and that code is the least UUID of its public id, by the knowledge base's own rule for
 * the one UUID of a public id, which is the same in every knowledge base.
 */
@FunctionalInterface
public interface GuideConcepts {

    /** The address FHIR gives SNOMED CT. */
    String SNOMED = "http://snomed.info/sct";

    /** The address FHIR gives LOINC. */
    String LOINC = "http://loinc.org";

    /** The address FHIR gives RxNorm. */
    String RXNORM = "http://www.nlm.nih.gov/research/umls/rxnorm";

    /** SNOMED CT's identifier of its core module, the module of a concept of the International Edition. */
    String SNOMED_CORE_MODULE = "900000000000207008";

    /** SNOMED CT's identifier of its model component module, the module of the International Edition's own metadata. */
    String SNOMED_MODEL_COMPONENT_MODULE = "900000000000012004";

    /** A knowledge base that has no concept: what a document is exported with where none is open. */
    GuideConcepts NONE = (kind, id) -> Optional.empty();

    /**
     * What the knowledge base has of one concept.
     *
     * @param id         the least UUID of its public id
     * @param name       its name under the view
     * @param definition its definition under the view, or empty when it has none
     * @param active     whether it is active under the view
     * @param system     the address of the public code system that has a code for it, or null when none has
     * @param code       its code in that code system, or null when {@code system} is
     */
    record Concept(String id, String name, String definition, boolean active, String system, String code) {

        /** Makes one; a text that is null is empty. */
        public Concept {
            name = name == null ? "" : name.strip();
            definition = definition == null ? "" : definition.strip();
        }

        /** @return whether a public code system has a code for the concept */
        public boolean isPublic() {
            return system != null && code != null;
        }

        /**
         * A concept with the identifiers the knowledge base has for it, as the code of the first
         * public code system in the order this interface states.
         *
         * @param id         the least UUID of its public id
         * @param name       its name
         * @param definition its definition, or empty
         * @param active     whether it is active
         * @param snomed     its SNOMED CT identifier, or null when it has none
         * @param module     SNOMED CT's identifier of the concept's module, or null when the module has none
         * @param loinc      its LOINC code, or null
         * @param rxnorm     its RxNorm identifier, or null
         * @return the concept
         */
        public static Concept coded(String id, String name, String definition, boolean active, String snomed, String module,
                                    String loinc, String rxnorm) {
            if (snomed != null && international(module)) {
                return new Concept(id, name, definition, active, SNOMED, snomed);
            }
            if (loinc != null) {
                return new Concept(id, name, definition, active, LOINC, loinc);
            }
            if (rxnorm != null) {
                return new Concept(id, name, definition, active, RXNORM, rxnorm);
            }
            return new Concept(id, name, definition, active, snomed == null ? null : SNOMED, snomed);
        }
    }

    /**
     * One part of a concept set's rule that FHIR's own filters state.
     *
     * @param concept the concept the part names, a SNOMED CT concept of the International Edition
     * @param op      what of the concept is in the set, in the words of {@link GuideSetReader}
     */
    record Term(Concept concept, String op) { }

    /**
     * A concept set, as a value set of a guide states it.
     *
     * @param concept  the concept that names the set
     * @param complete whether its specification is complete; a set whose specification is not has no rule and no member
     * @param include  the parts of its rule whose sets are joined, where FHIR's own filters state the rule and each
     *                 part names a SNOMED CT concept of the International Edition; null otherwise
     * @param exclude  the parts whose sets are taken away; empty when none is
     * @param ecl      the rule as SNOMED's ECL, where each concept it names is one of the International Edition;
     *                 null otherwise
     * @param members  its members under the view
     * @param outside  those of its members that are no SNOMED CT concept of the International Edition, which a
     *                 rule of SNOMED CT gives nobody
     */
    record ConceptSet(Concept concept, boolean complete, List<Term> include, List<Term> exclude, String ecl, List<Concept> members,
                      List<Concept> outside) {

        /** Makes one; the lists are copied. */
        public ConceptSet {
            include = include == null ? null : List.copyOf(include);
            exclude = exclude == null ? List.of() : List.copyOf(exclude);
            members = List.copyOf(members);
            outside = List.copyOf(outside);
        }
    }

    /**
     * One attribute of a class, as the knowledge base states it.
     *
     * @param name        its name: the name of an element, or of a pattern's field
     * @param type        its type as the knowledge base writes it: {@code System.String},
     *                    {@code list<QDM.Component>}, or the name of the data type of a pattern's field
     * @param min         the fewest values it takes, as written; empty when the knowledge base states none
     * @param max         the most values it takes, as written; empty when the knowledge base states none
     * @param description what the knowledge base says of it; empty when it says nothing
     */
    record KnownAttribute(String name, String type, String min, String max, String description) {

        /** Makes one; a text that is null, or the word null, is empty. */
        public KnownAttribute {
            name = text(name);
            type = text(type);
            min = text(min);
            max = text(max);
            description = text(description);
        }
    }

    /**
     * A class, as the knowledge base states it: a pattern, or a class of a data model.
     *
     * @param id          the least UUID of the pattern, or of the concept of the class
     * @param name        its name: a pattern's with no word Pattern after it, a class's as its model
     *                    writes it, {@code QDM.Practitioner}
     * @param model       the least UUID of the concept of its data model; empty for a pattern
     * @param pattern     whether it is a pattern
     * @param description what the knowledge base says of it; empty when it says nothing
     * @param base        the name of the class it stands on, as its model writes it; empty when it stands on none
     * @param attributes  its attributes, in order
     */
    record Known(String id, String name, String model, boolean pattern, String description, String base, List<KnownAttribute> attributes) {

        /** Makes one; the attributes are copied, and a text that is null is empty. */
        public Known {
            name = text(name);
            model = text(model);
            description = text(description);
            base = text(base);
            attributes = List.copyOf(attributes);
        }
    }

    /** A text of the knowledge base: one that is null, or the word null, is empty. */
    private static String text(String written) {
        return written == null || written.strip().equals("null") ? "" : written.strip();
    }

    /**
     * Whether a module is one of SNOMED CT's International Edition: its core module, or its model
     * component module.
     *
     * @param module SNOMED CT's identifier of the module, or null when the module has none
     * @return whether a concept of that module is one of the International Edition
     */
    static boolean international(String module) {
        return SNOMED_CORE_MODULE.equals(module) || SNOMED_MODEL_COMPONENT_MODULE.equals(module);
    }

    /**
     * The concept a mark names.
     *
     * @param kind the kind of the mark's identifier as the document writes it: {@code uuid}, {@code sctid} or {@code id}
     * @param id   the identifier
     * @return the concept, or empty when the knowledge base has no concept of that identifier
     */
    Optional<Concept> find(String kind, String id);

    /**
     * The concept set a mark names.
     *
     * @param kind the kind of the mark's identifier
     * @param id   the identifier
     * @return the set, or empty when the mark names no concept, or a concept that names no set
     */
    default Optional<ConceptSet> set(String kind, String id) {
        return Optional.empty();
    }

    /**
     * The class a mark names: a pattern, or the concept of a class of a data model.
     *
     * @param kind the kind of the mark's identifier
     * @param id   the identifier
     * @return the class, or empty when the mark names neither
     */
    default Optional<Known> known(String kind, String id) {
        return Optional.empty();
    }

    /**
     * A class of a data model, by its name.
     *
     * @param model the least UUID of the concept of the data model
     * @param name  the name of the class as the model writes it
     * @return the class, or empty when the model has no class of that name
     */
    default Optional<Known> classNamed(String model, String name) {
        return Optional.empty();
    }

    /**
     * The open knowledge base, read under a view.
     *
     * @param view the view that a name, a definition, an identifier and a state are read under
     * @return the knowledge base as an export asks it
     */
    static GuideConcepts of(ViewCalculator view) {
        return new OfTheKnowledgeBase(view);
    }

    /** The open knowledge base under a view. */
    final class OfTheKnowledgeBase implements GuideConcepts {

        /** The source of a LOINC code, {@code LOINC Code}. */
        private static final UUID LOINC_CODE = UUID.fromString("9cac8916-1303-5cc9-b503-6fcc7f52b6c5");

        /** The source of the LOINC code of a concept of SNOMED CT's LOINC extension, {@code LOINC code ID}, SNOMED CT 30051010000102. */
        private static final UUID LOINC_CODE_ID = UUID.fromString("81b0d7fe-9cf5-5574-aba1-5e1754fb716c");

        /** The source of an RxNorm identifier, {@code RxNorm Concept Unique Identifier}. */
        private static final UUID RXCUI = UUID.fromString("edcf08eb-f5c1-4893-9a51-53a9d8201d8f");

        /** The pattern whose record on a concept states a class of a data model, {@code Model Class Pattern} of the IKE starter set. */
        private static final UUID MODEL_CLASS_PATTERN = UUID.fromString("d454a7f3-780d-5a37-ba64-ac496189250a");

        /** The pattern whose records on that concept state the elements of the class, {@code Model Element Pattern}. */
        private static final UUID MODEL_ELEMENT_PATTERN = UUID.fromString("2f057ee9-f501-50ad-ae2d-ee91d5de10ba");

        /** The fields of a class's record, from 0: its name, the name of the class it stands on, what is said of it, its model. */
        private static final int CLASS_NAME = 2;
        private static final int CLASS_BASE = 5;
        private static final int CLASS_DESCRIPTION = 13;
        private static final int CLASS_MODEL = 15;

        /** The fields of an element's record, from 0. */
        private static final int ELEMENT_NAME = 0;
        private static final int ELEMENT_TYPE = 1;
        private static final int ELEMENT_MIN = 4;
        private static final int ELEMENT_MAX = 5;
        private static final int ELEMENT_PROHIBITED = 6;
        private static final int ELEMENT_LABEL = 10;
        private static final int ELEMENT_DESCRIPTION = 11;
        private static final int ELEMENT_DEFINITION = 12;

        private final ViewCalculator view;
        /** SNOMED CT's identifier of each module asked about, or the empty text for a module with none. */
        private final Map<Long, String> modules = new HashMap<>();
        /** The concept of each class of a data model, by the nid of its model, a bar, and its name; read once. */
        private Map<String, Long> classes;

        private OfTheKnowledgeBase(ViewCalculator view) {
            this.view = view;
        }

        /** What is read of one concept: the concept, and whether it is a SNOMED CT concept of the International Edition. */
        private record Read(Concept concept, boolean international) { }

        @Override
        public Optional<Concept> find(String kind, String id) {
            try {
                long nid = nid(kind, id);
                return nid == 0 || !EntityHandle.get(nid).isConcept() ? Optional.empty() : read(nid).map(Read::concept);
            } catch (RuntimeException notOne) {
                // an identifier that is not one of its kind, or a knowledge base that cannot say
                return Optional.empty();
            }
        }

        /** The nid of the component a mark names, or 0 when the knowledge base has none of that identifier. */
        private static long nid(String kind, String id) {
            PublicId named = KonceptTokens.publicId(kind, id);
            return named == null || !PrimitiveData.running() || !PrimitiveData.get().hasPublicId(named) ? 0 : PrimitiveData.nid(named);
        }

        private Optional<Read> read(long nid) {
            // A view that shows active components alone has no version of an inactive concept. The
            // concept is in the knowledge base all the same, so its state is read with both allowed.
            StampCalculator both = StampCalculatorWithCache.getCalculator(
                    view.viewCoordinateRecord().stampCoordinate().toStampCoordinateRecord().withAllowedStates(StateSet.ACTIVE_AND_INACTIVE));
            Latest<EntityVersion> latest = both.latest(nid);
            if (!latest.isPresent()) {
                return Optional.empty();
            }
            String[] codes = identifiers(nid);
            String module = modules.computeIfAbsent(latest.get().moduleNid(), each -> {
                String snomed = identifiers(each)[0];
                return snomed == null ? "" : snomed;
            });
            Concept concept = Concept.coded(PrimitiveData.publicId(nid).leastUuid().toString(), name(nid), definition(nid), latest.get().active(),
                    codes[0], module.isEmpty() ? null : module, codes[1], codes[2]);
            return Optional.of(new Read(concept, codes[0] != null && international(module)));
        }

        private String name(long nid) {
            return view.languageCalculator().getRegularDescriptionText(nid)
                    .or(() -> view.languageCalculator().getFullyQualifiedNameText(nid))
                    .orElseGet(() -> PrimitiveData.textOptional(nid).orElse(""));
        }

        private String definition(long nid) {
            return view.languageCalculator().getDefinitionDescriptionText(nid).orElse("");
        }

        @Override
        public Optional<ConceptSet> set(String kind, String id) {
            try {
                long nid = nid(kind, id);
                GuideSetReader reader = GuideSetReader.provided().orElse(null);
                if (nid == 0 || reader == null || !EntityHandle.get(nid).isConcept()) {
                    return Optional.empty();
                }
                GuideSetReader.Read set = reader.read(nid, view).orElse(null);
                Read named = set == null ? null : read(nid).orElse(null);
                if (named == null) {
                    return Optional.empty();
                }
                List<Concept> members = new ArrayList<>();
                List<Concept> outside = new ArrayList<>();
                for (long member : set.members()) {
                    Read one = read(member).orElse(null);
                    if (one != null) {
                        members.add(one.concept());
                        if (!one.international()) {
                            outside.add(one.concept());
                        }
                    }
                }
                Comparator<Concept> byCode = Comparator.comparing((Concept one) -> one.isPublic() ? one.system() : "")
                        .thenComparing(one -> one.isPublic() ? one.code() : one.id());
                members.sort(byCode);
                outside.sort(byCode);
                boolean international = true;
                for (long referenced : set.referenced()) {
                    international &= read(referenced).map(Read::international).orElse(false);
                }
                List<Term> include = international && set.include() != null ? terms(set.include()) : null;
                List<Term> exclude = include == null ? List.of() : terms(set.exclude());
                return Optional.of(new ConceptSet(named.concept(), set.complete(), exclude == null ? null : include, exclude == null ? List.of() : exclude,
                        international ? set.ecl() : null, members, outside));
            } catch (RuntimeException notOne) {
                return Optional.empty();
            }
        }

        /** The parts of a rule with the concept of each, or null when the knowledge base has no version of one. */
        private List<Term> terms(List<GuideSetReader.Term> parts) {
            List<Term> out = new ArrayList<>();
            for (GuideSetReader.Term part : parts) {
                Read one = read(part.concept()).orElse(null);
                if (one == null || !one.international()) {
                    return null;
                }
                out.add(new Term(one.concept(), part.op()));
            }
            return out;
        }

        @Override
        public Optional<Known> known(String kind, String id) {
            try {
                long nid = nid(kind, id);
                if (nid == 0) {
                    return Optional.empty();
                }
                EntityHandle handle = EntityHandle.get(nid);
                return handle.asPattern().isPresent() ? pattern(nid) : handle.isConcept() ? classOf(nid) : Optional.empty();
            } catch (RuntimeException notOne) {
                return Optional.empty();
            }
        }

        /** A pattern as a class: each field is an attribute, with the name of its meaning and of its data type. */
        private Optional<Known> pattern(long nid) {
            Latest<EntityVersion> latest = view.stampCalculator().latest(nid);
            if (!latest.isPresent() || !(latest.get() instanceof PatternEntityVersion version)) {
                return Optional.empty();
            }
            List<KnownAttribute> attributes = new ArrayList<>();
            for (FieldDefinitionForEntity field : version.fieldDefinitions()) {
                String type = name(field.dataTypeNid());
                // A field has one value. A field whose data type is a list or a set has any number.
                boolean many = type.toLowerCase(java.util.Locale.ROOT).matches(".*\\b(list|set)\\b.*");
                attributes.add(new KnownAttribute(name(field.meaningNid()), type, many ? "0" : "1", many ? "*" : "1", definition(field.meaningNid())));
            }
            String name = name(nid).replaceFirst("\\s*\\([^)]*\\)\\s*$", "").replaceFirst("\\s+Pattern$", "");
            return Optional.of(new Known(PrimitiveData.publicId(nid).leastUuid().toString(), name, "", true, definition(nid), "", attributes));
        }

        /** The class of a data model that a concept is, by the record of the starter set's pattern on it. */
        private Optional<Known> classOf(long nid) {
            PublicId classPattern = dev.ikm.tinkar.common.id.PublicIds.of(MODEL_CLASS_PATTERN);
            PublicId elementPattern = dev.ikm.tinkar.common.id.PublicIds.of(MODEL_ELEMENT_PATTERN);
            if (!PrimitiveData.get().hasPublicId(classPattern) || !PrimitiveData.get().hasPublicId(elementPattern)) {
                return Optional.empty();
            }
            List<Object> record = null;
            for (SemanticEntity<SemanticEntityVersion> semantic : EntityService.get()
                    .semanticsForComponentOfPattern(nid, PrimitiveData.nid(classPattern)).toList()) {
                Latest<SemanticEntityVersion> latest = view.stampCalculator().latest(semantic);
                if (latest.isPresent() && latest.get().active() && latest.get().fieldValues().size() > CLASS_MODEL) {
                    record = new ArrayList<>(latest.get().fieldValues().toList());
                    break;
                }
            }
            if (record == null) {
                return Optional.empty();
            }
            List<SemanticEntity<SemanticEntityVersion>> elements = new ArrayList<>(EntityService.get()
                    .semanticsForComponentOfPattern(nid, PrimitiveData.nid(elementPattern)).toList());
            // The records were written in the order of the model's file, and a nid is given in the order of writing.
            elements.sort(Comparator.comparingLong(SemanticEntity::nid));
            List<KnownAttribute> attributes = new ArrayList<>();
            for (SemanticEntity<SemanticEntityVersion> semantic : elements) {
                Latest<SemanticEntityVersion> latest = view.stampCalculator().latest(semantic);
                if (!latest.isPresent() || !latest.get().active() || latest.get().fieldValues().size() <= ELEMENT_DEFINITION) {
                    continue;
                }
                List<Object> fields = latest.get().fieldValues().toList();
                if (Boolean.TRUE.equals(fields.get(ELEMENT_PROHIBITED))) {
                    // an element of the class it stands on that this class does not have
                    continue;
                }
                String said = written(fields.get(ELEMENT_DEFINITION));
                said = said.isEmpty() ? written(fields.get(ELEMENT_DESCRIPTION)) : said;
                said = said.isEmpty() ? written(fields.get(ELEMENT_LABEL)) : said;
                attributes.add(new KnownAttribute(written(fields.get(ELEMENT_NAME)), written(fields.get(ELEMENT_TYPE)), written(fields.get(ELEMENT_MIN)),
                        written(fields.get(ELEMENT_MAX)), said));
            }
            String model = record.get(CLASS_MODEL) instanceof EntityFacade facade ? PrimitiveData.publicId(facade.nid()).leastUuid().toString() : "";
            return Optional.of(new Known(PrimitiveData.publicId(nid).leastUuid().toString(), written(record.get(CLASS_NAME)), model, false,
                    written(record.get(CLASS_DESCRIPTION)), written(record.get(CLASS_BASE)), attributes));
        }

        private static String written(Object field) {
            return field instanceof String text ? text : "";
        }

        @Override
        public synchronized Optional<Known> classNamed(String model, String name) {
            try {
                PublicId classPattern = dev.ikm.tinkar.common.id.PublicIds.of(MODEL_CLASS_PATTERN);
                if (model == null || model.isEmpty() || !PrimitiveData.running() || !PrimitiveData.get().hasPublicId(classPattern)) {
                    return Optional.empty();
                }
                if (classes == null) {
                    Map<String, Long> found = new ConcurrentHashMap<>();
                    EntityService.get().forEachSemanticOfPattern(PrimitiveData.nid(classPattern), semantic -> {
                        Latest<SemanticEntityVersion> latest = view.stampCalculator().latest(semantic);
                        if (latest.isPresent() && latest.get().active() && latest.get().fieldValues().size() > CLASS_MODEL
                                && latest.get().fieldValues().get(CLASS_MODEL) instanceof EntityFacade of) {
                            found.putIfAbsent(PrimitiveData.publicId(of.nid()).leastUuid() + "|" + written(latest.get().fieldValues().get(CLASS_NAME)),
                                    semantic.referencedComponentNid());
                        }
                    });
                    classes = found;
                }
                Long nid = classes.get(model + "|" + name);
                return nid == null ? Optional.empty() : classOf(nid);
            } catch (RuntimeException notOne) {
                return Optional.empty();
            }
        }

        /**
         * The identifiers the knowledge base has for a component under the view.
         *
         * @param nid the component
         * @return its SNOMED CT identifier, its LOINC code and its RxNorm identifier, each null when it has none
         */
        private String[] identifiers(long nid) {
            String snomed = null;
            String loinc = null;
            String rxnorm = null;
            for (SemanticEntity<SemanticEntityVersion> semantic : EntityService.get()
                    .semanticsForComponentOfPattern(nid, KernelPattern.IDENTIFIER_PATTERN.nid()).toList()) {
                Latest<SemanticEntityVersion> identifier = view.stampCalculator().latest(semantic);
                if (!identifier.isPresent()) {
                    continue;
                }
                String value = null;
                EntityFacade source = null;
                for (Object field : identifier.get().fieldValues()) {
                    if (field instanceof String text) {
                        value = text.strip();
                    } else if (field instanceof EntityFacade facade) {
                        source = facade;
                    }
                }
                if (value == null || value.isEmpty() || source == null) {
                    continue;
                }
                if (source.nid() == KernelConcept.SCTID.nid()) {
                    snomed = snomed == null ? value : snomed;
                } else if (has(source, LOINC_CODE) || has(source, LOINC_CODE_ID)) {
                    loinc = loinc == null ? value : loinc;
                } else if (has(source, RXCUI)) {
                    rxnorm = rxnorm == null ? value : rxnorm;
                }
            }
            return new String[] {snomed, loinc, rxnorm};
        }

        private static boolean has(EntityFacade source, UUID id) {
            for (UUID one : source.publicId().asUuidArray()) {
                if (one.equals(id)) {
                    return true;
                }
            }
            return false;
        }
    }
}
