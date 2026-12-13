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
import dev.ikm.tinkar.common.id.PublicIds;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.entity.EntityService;
import dev.ikm.tinkar.entity.SemanticEntity;
import dev.ikm.tinkar.entity.SemanticEntityVersion;
import dev.ikm.tinkar.terms.ConceptFacade;
import dev.ikm.tinkar.terms.PatternFacade;
import network.ike.foundation.ike.bindings.IkeConcept;
import network.ike.foundation.ike.bindings.IkePattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * The terms a materialized document says where it came from with (ike-lab-documents topic
 * {@code dev-stamped-document-surface}, phase 4; IKE-Network/ike-issues#1307): the <b>Git
 * repository</b> concept and the <b>Git repository pattern</b>, whose fields are the remote URL
 * and the branch the document was read on. A semantic of the pattern is on the document, beside
 * its git source.
 *
 * <p>Both are the IKE starter set's (IKE-Network/ike-issues#1468, row AC2); the plugin proposed
 * them and once named them by stand-in identities of its own. {@link #recorded} reads a
 * document's repository from a knowledge base that has the pattern. {@link #record} does not
 * write one yet: which STAMP the record is written at, and whether a remote that is a folder on
 * one machine belongs in a knowledge base others read, are still to be decided.
 */
public final class GitRepositoryTerms {

    private static final Logger LOG = LoggerFactory.getLogger(GitRepositoryTerms.class);

    /** A git repository a document was materialized from: the starter set's concept. */
    public static final ConceptFacade GIT_REPOSITORY = IkeConcept.GIT_REPOSITORY;

    /** The starter set's pattern: the remote URL, then the branch the document was read on. */
    public static final PatternFacade GIT_REPOSITORY_PATTERN = IkePattern.GIT_REPOSITORY_PATTERN;

    private GitRepositoryTerms() { }

    /** @return whether the knowledge base has the pattern: one built from a starter set of 2026-12 or later */
    public static boolean available() {
        return PrimitiveData.get().hasPublicId(GIT_REPOSITORY_PATTERN.publicId());
    }

    /**
     * What a document's repository semantic records, when one exists.
     *
     * @param remoteUrl     the remote URL
     * @param defaultBranch the default branch
     */
    public record Recorded(String remoteUrl, String defaultBranch) { }

    /**
     * Reads the document's recorded repository, if the store holds the pattern and a semantic.
     *
     * @param anchor the document anchor
     * @return the record, or empty
     */
    public static Optional<Recorded> recorded(PublicId anchor) {
        if (!available()) {
            return Optional.empty();
        }
        long anchorNid = EntityService.get().nidForPublicId(anchor);
        long patternNid = EntityService.get().nidForPublicId(GIT_REPOSITORY_PATTERN.publicId());
        for (SemanticEntity<SemanticEntityVersion> s : EntityService.get().semanticsForComponentOfPattern(anchorNid, patternNid).toList()) {
            SemanticEntityVersion latest = null;
            for (SemanticEntityVersion v : s.versions()) {
                if (!v.canceled() && (latest == null || v.time() > latest.time())) {
                    latest = v;
                }
            }
            if (latest != null && latest.fieldValues().size() >= 2) {
                return Optional.of(new Recorded(String.valueOf(latest.fieldValues().get(0)), String.valueOf(latest.fieldValues().get(1))));
            }
        }
        return Optional.empty();
    }

    /**
     * Records where a document came from. Nothing is written yet (see the class comment), so
     * the answer is always {@code false}.
     *
     * @param anchor        the document anchor
     * @param remoteUrl     the remote URL git reports
     * @param defaultBranch the branch the document was read on
     * @return whether a semantic was written
     */
    public static boolean record(PublicId anchor, String remoteUrl, String defaultBranch) {
        if (!available()) {
            LOG.debug("Not recording the repository of {}: this knowledge base has no Git repository pattern",
                    PublicIds.of(anchor.asUuidArray()).idString());
            return false;
        }
        LOG.debug("Not recording {} on {} as the repository of {}: the write is not built yet",
                remoteUrl, defaultBranch, PublicIds.of(anchor.asUuidArray()).idString());
        return false;
    }
}
