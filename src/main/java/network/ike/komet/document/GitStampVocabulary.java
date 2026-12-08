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

import design.knowledge.stamp.adoc.identity.Identity;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.entity.EntityHandle;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.entity.transaction.StampedWriter;
import dev.ikm.tinkar.terms.EntityFacade;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.terms.EntityProxy;
import dev.ikm.tinkar.terms.EntityProxy.Concept;
import dev.ikm.tinkar.terms.KernelConcept;
import dev.ikm.tinkar.terms.KernelPattern;
import dev.ikm.komet.terms.KometConcept;
import dev.ikm.tinkar.terms.State;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Seeds the concepts a git STAMP refers to — its author, module and path — into the open
 * datastore when they are not there yet, so a {@link GitStampTerms.GitStamp#openWriter writer}
 * stamped with them resolves. Follows the conversation journal's vocabulary bootstrap: the
 * seed itself stamps as {@link KernelConcept#USER} under {@link KometConcept#DEVELOPMENT_MODULE} on
 * the development path, because an author concept is shared infrastructure, not content.
 * Idempotent and thread-safe.
 */
public final class GitStampVocabulary {

    private static final Logger LOG = LoggerFactory.getLogger(GitStampVocabulary.class);

    private GitStampVocabulary() { }

    /**
     * Seeds what a commit's STAMP refers to, with the author's address in the fully qualified name of its
     * concept ({@link #seedAuthorIfAbsent(Identity)}).
     *
     * @param stamp  the STAMP whose author, module and path concepts must exist
     * @param author the identity the STAMP's author is made from
     */
    public static synchronized void seedIfAbsent(GitStampTerms.GitStamp stamp, Identity author) {
        seedAuthorIfAbsent(author);
        seedIfAbsent(stamp);
    }

    /**
     * @param stamp the STAMP whose author, module and path concepts must exist
     */
    public static synchronized void seedIfAbsent(GitStampTerms.GitStamp stamp) {
        seedConceptIfAbsent(stamp.author(), null);
        // A document's module is a file module: the repository is the record of what is written under
        // it (IKE-Network/ike-issues#1313). A new one is the document's own, written under itself, so it
        // is file data that goes with the document (KEC, 2026-11-22). Stated a kind of File module only
        // where the store holds that parent; a working tree's module of before 2026-11-22 is knowledge
        // and is stated a kind of it the next time something is written under it.
        if (entityAbsent(stamp.module()) && !entityAbsent(KernelConcept.FILE_MODULE)) {
            seedOwnModule(stamp.module());
        } else {
            seedConceptIfAbsent(stamp.module(), entityAbsent(KernelConcept.FILE_MODULE) ? null : KernelConcept.FILE_MODULE);
        }
        seedConceptIfAbsent(stamp.path(), null);
    }

    /**
     * Writes a document's own module under itself, a kind of File module: its concept, its name and
     * its stated parent are file data of the document's, so they are counted, removed and exported
     * with it, and knowledge gains nothing for a document anyone opens (IKE-Network/ike-issues#1313,
     * design {@code design-2026-11-22-knowledge-shared-local}). Its parent is known from the first
     * record on, so none of it reaches the knowledge base's own change sets ({@link ModuleResidence#writeModule}).
     *
     * @param module the module concept, named by {@link DocumentModules#component}
     */
    private static void seedOwnModule(ConceptFacade module) {
        seedOwnModule(module, KernelConcept.FILE_MODULE);
    }

    /**
     * Writes the module of a document kept only in this knowledge base under itself, a kind of
     * Local module (decisions 3 and 4 of {@code plan-2026-11-28-documents-kept-only-here}, settled
     * by KEC on 2026-11-28): there is no file to be its record, so the knowledge base holds its
     * only copy. The module's public id is the document's identity.
     *
     * @param module the module concept, its description the document's title
     */
    static synchronized void seedKeptHereModule(ConceptFacade module) {
        if (entityAbsent(module)) {
            seedOwnModule(module, KernelConcept.LOCAL_MODULE);
        }
    }

    private static void seedOwnModule(ConceptFacade module, ConceptFacade parent) {
        ModuleResidence.writeModule(module, parent, () -> {
            try (StampedWriter writer = StampedWriter.open("git-stamp-vocabulary-module", State.ACTIVE, System.currentTimeMillis(),
                    KernelConcept.USER, module, KernelConcept.DEVELOPMENT_PATH)) {
                writer.concept(module.publicId());
                writer.fullyQualifiedName(module.publicId(), module.description());
                stateParent(writer, module, parent);
                writer.commit();
            }
        });
        LOG.info("Seeded the document module '{}' ({}) under itself, a kind of {}", module.description(),
                module.publicId().asUuidArray()[0], parent.description());
    }

    /**
     * Seeds an annotator named by an annotation's {@code by}, such as the commit narrator, so what it wrote can
     * carry it as its STAMP's author (IKE-Network/ike-issues#1355).
     *
     * @param author the annotator's concept
     */
    public static synchronized void seedAuthorIfAbsent(ConceptFacade author) {
        seedConceptIfAbsent(author, null);
    }

    /**
     * Seeds the author of a commit. Its fully qualified name is the name git gives with the address
     * ({@link GitStampTerms#fullyQualifiedName}), and its regular name is the name alone, which is what
     * review shows. A concept that is there already is left as it is, under the name it was given.
     *
     * @param author an author's identity from the adapter
     * @return the author's concept
     */
    public static synchronized Concept seedAuthorIfAbsent(Identity author) {
        Concept concept = GitStampTerms.concept(author);
        if (entityAbsent(concept)) {
            String qualified = GitStampTerms.fullyQualifiedName(author);
            try (StampedWriter writer = seedWriter()) {
                writer.concept(concept.publicId());
                writer.fullyQualifiedName(concept.publicId(), qualified);
                if (!qualified.equals(author.name())) {
                    regularName(writer, concept, author.name());
                }
                writer.commit();
            }
            LOG.info("Seeded git STAMP author '{}' ({})", qualified, author.uuid());
        }
        return concept;
    }

    /** Writes a concept's English regular name and its US-dialect acceptability, preferred, under identities derived from the concept. */
    private static void regularName(StampedWriter writer, ConceptFacade concept, String text) {
        PublicId description = derived("regular-name:" + concept.publicId().idString());
        writer.semantic(description, KernelPattern.DESCRIPTION_PATTERN.publicId(), concept.publicId(),
                KernelConcept.ENGLISH_LANGUAGE, text,
                KernelConcept.DESCRIPTION_NOT_CASE_SENSITIVE, KernelConcept.REGULAR_NAME_DESCRIPTION_TYPE);
        writer.semantic(derived("us-dialect:" + description.idString()), KernelPattern.US_DIALECT_PATTERN.publicId(),
                description, KernelConcept.PREFERRED);
    }

    private static PublicId derived(String key) {
        return PublicIds.of(design.knowledge.stamp.adoc.identity.Uuid5.of(
                design.knowledge.stamp.adoc.identity.GitIdentityAdapter.NAMESPACE, key));
    }

    private static void seedConceptIfAbsent(ConceptFacade concept, ConceptFacade parent) {
        if (!entityAbsent(concept)) {
            if (parent != null && entityAbsent(dev.ikm.tinkar.terms.EntityProxy.Semantic.make(statedAxiomsId(concept)))) {
                // A module seeded before its store held File module (Ephemeral module until 2026-11-22), as in every store
                // materialized before 2026-10-21: state its parent now, so what is written under
                // it reads as local data saved in a file and its documents are scopes (IKE-Network/ike-issues#1313).
                try (StampedWriter writer = seedWriter()) {
                    stateParent(writer, concept, parent);
                    writer.commit();
                }
                ModuleResidence.clear();
                dev.ikm.tinkar.entity.boundary.EntityBoundaries.clear();
                LOG.info("Stated git STAMP concept '{}' a kind of '{}'", concept.description(), parent.description());
            }
            return;
        }
        try (StampedWriter writer = seedWriter()) {
            writer.concept(concept.publicId());
            writer.fullyQualifiedName(concept.publicId(), concept.description());
            if (parent != null) {
                stateParent(writer, concept, parent);
            }
            writer.commit();
        }
        LOG.info("Seeded git STAMP concept '{}' ({})", concept.description(), concept.publicId().asUuidArray()[0]);
    }

    /** A writer for what is seeded: {@link KernelConcept#USER}, the development module and path, now. */
    static StampedWriter seedWriter() {
        return StampedWriter.open("git-stamp-vocabulary-seed", State.ACTIVE, System.currentTimeMillis(),
                KernelConcept.USER, KometConcept.DEVELOPMENT_MODULE, KernelConcept.DEVELOPMENT_PATH);
    }

    /** The identity of a seeded concept's stated axioms: derived from the concept, so it is written once. */
    private static PublicId statedAxiomsId(ConceptFacade concept) {
        return derived("stated-axioms:" + concept.publicId().idString());
    }

    private static void stateParent(StampedWriter writer, ConceptFacade concept, ConceptFacade parent) {
        dev.ikm.tinkar.entity.graph.adaptor.axiom.LogicalExpressionBuilder leb =
                new dev.ikm.tinkar.entity.graph.adaptor.axiom.LogicalExpressionBuilder();
        leb.NecessarySet(leb.And(new dev.ikm.tinkar.entity.graph.adaptor.axiom.LogicalAxiom.Atom[] {leb.ConceptAxiom(parent)}));
        writer.semantic(statedAxiomsId(concept), KernelPattern.EL_PLUS_PLUS_STATED_AXIOMS_PATTERN.publicId(),
                concept.publicId(), (dev.ikm.tinkar.entity.graph.DiTreeEntity) leb.build().sourceGraph());
    }

    /**
     * Whether the proxy has no chronology in the open store — stricter than a public-id check,
     * since a failed earlier write can leave a minted nid with no entity behind it.
     */
    static boolean entityAbsent(EntityFacade proxy) {
        if (!PrimitiveData.get().hasPublicId(proxy.publicId())) {
            return true;
        }
        try {
            return EntityHandle.get(EntityService.get().nidForPublicId(proxy.publicId()))
                    .entity().filter(e -> !e.canceled())
                    .isEmpty();
        } catch (RuntimeException e) {
            return true;
        }
    }
}
