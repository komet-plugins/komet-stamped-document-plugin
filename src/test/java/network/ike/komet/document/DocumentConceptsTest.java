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
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a document names, as its journal's partner lists it: each concept once, where the prose first
 * names it, with how many times it is named; then the concepts only a structured block names; and the
 * statements, which a block names the way it names a concept and which are not concepts: a finding, a
 * parameter, each with its value.
 */
class DocumentConceptsTest {

    private static final String JAW = "0f8fad5b-d9cb-469f-a165-70867728950e";
    private static final String IMPLANT = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

    /** A block's name names the concept derived from the name, as with no store open. */
    private static final Function<String, PublicId> DERIVED = name -> PublicIds.of(LocalConcepts.uuid(name));

    private static List<KlNamedConcept> named(List<String> lines, List<String> blockNames, Function<String, PublicId> identity) {
        return DocumentConcepts.read(lines, blockNames.stream().map(name -> DocumentConcepts.BlockNamed.concept(name, List.of())).toList(),
                identity).named();
    }

    private static String token(String uuid, String label) {
        return KonceptTokens.token(KonceptTokens.Kind.UUID, uuid, label);
    }

    @Test
    void aConceptNamedMoreThanOnceIsListedOnceWithItsCount() {
        List<KlNamedConcept> named = named(List.of(
                "The " + token(JAW, "Jaw") + " carries the " + token(IMPLANT, "Dental implant") + ".",
                "",
                "A " + token(JAW, "jaw") + " that has lost bone needs a graft first."), List.of(), DERIVED);
        assertEquals(2, named.size());
        assertEquals("Jaw", named.get(0).name(), "by the name it is first given");
        assertEquals(2, named.get(0).mentions());
        assertTrue(PublicId.equals(PublicIds.of(UUID.fromString(JAW)), named.get(0).publicId()));
        assertEquals("Dental implant", named.get(1).name(), "in the order the document first names them");
        assertEquals(1, named.get(1).mentions());
    }

    @Test
    void aTokenThatNamesNothingPublicIsLeftOut() {
        List<KlNamedConcept> named = named(List.of(
                "A nid, k:nid=1234[of one store], and prose with no token at all."), List.of(), DERIVED);
        assertTrue(named.isEmpty(), "a nid names a component in one store only: " + named);
    }

    @Test
    void aTokenWithNoLabelIsNamedByItsIdentifierWhenNoStoreCanNameIt() {
        List<KlNamedConcept> named = named(List.of("See k:uuid=" + JAW + " for the bone."), List.of(), DERIVED);
        assertEquals(1, named.size());
        assertEquals(JAW, named.getFirst().name());
    }

    @Test
    void theConceptsOnlyABlockNamesFollowTheProse() {
        List<KlNamedConcept> named = named(
                List.of("The " + token(JAW, "Jaw") + " is where it starts."),
                List.of("Jaw implant decision", "Bone graft first"), DERIVED);
        assertEquals(List.of("Jaw", "Jaw implant decision", "Bone graft first"), named.stream().map(KlNamedConcept::name).toList());
        assertTrue(PublicId.equals(PublicIds.of(LocalConcepts.uuid("Jaw implant decision")), named.get(1).publicId()),
                "a block's concept has the identity its name derives");
    }

    @Test
    void aConceptABlockNamesIsKnownByWhatTheBlocksCallIt() {
        DocumentConcepts.Reading reading = DocumentConcepts.read(
                List.of("The " + token(JAW, "Jaw") + " is where it starts."),
                List.of(DocumentConcepts.BlockNamed.concept("Jaw implant decision", List.of("the decision"))), DERIVED);
        KlNamedConcept jaw = reading.named().get(0);
        KlNamedConcept decision = reading.named().get(1);
        assertTrue(reading.blockName(jaw).isEmpty(), "the prose names the jaw by an identifier: no block says what it is called");
        assertEquals("Jaw implant decision", reading.blockName(decision).orElseThrow().fqn());
        assertEquals(List.of("the decision"), reading.blockName(decision).orElseThrow().others(), "with the other labels it goes by");
    }

    @Test
    void aStatementIsListedApartFromTheConceptsWithItsValue() {
        String sentence = "83 to 95 of every 100 patients did well after the disc was removed and no implant was placed";
        DocumentConcepts.Reading reading = DocumentConcepts.read(List.of(), List.of(
                DocumentConcepts.BlockNamed.concept("Fluorinated ethylene propylene film", List.of()),
                DocumentConcepts.BlockNamed.statement(sentence, "0.83 to 0.95, population share"),
                DocumentConcepts.BlockNamed.statement(sentence, "")), DERIVED);
        assertEquals(2, reading.named().size(), "the finding entered twice is one statement: " + reading.named());
        KlNamedConcept film = reading.named().get(0);
        KlNamedConcept finding = reading.named().get(1);
        assertEquals(KlNamedConcept.Kind.CONCEPT, film.kind());
        assertEquals("", film.value(), "a concept has no value");
        assertEquals(KlNamedConcept.Kind.STATEMENT, finding.kind(), "what is stated with a value is not a concept");
        assertEquals(sentence, finding.name());
        assertEquals("0.83 to 0.95, population share", finding.value());
        assertEquals(2, finding.mentions());
        assertEquals(sentence, reading.blockName(finding).orElseThrow().fqn(), "its sentence names the complex concept it may be given");
        assertTrue(PublicId.equals(PublicIds.of(LocalConcepts.uuid(sentence)), finding.publicId()), "under the identity the sentence derives");
    }

    @Test
    void aStatementAndAConceptOfOneNameAreListedApart() {
        List<KlNamedConcept> named = DocumentConcepts.read(List.of(), List.of(
                DocumentConcepts.BlockNamed.concept("Cost of one wear test", List.of()),
                DocumentConcepts.BlockNamed.statement("Cost of one wear test", "100000 US dollar")), DERIVED).named();
        assertEquals(List.of(KlNamedConcept.Kind.CONCEPT, KlNamedConcept.Kind.STATEMENT), named.stream().map(KlNamedConcept::kind).toList());
    }

    @Test
    void aConceptABlockNamesByAnIdentifierHasThatIdentityAndNoNameToCreateItBy() {
        PublicId year = PublicIds.of(UUID.fromString(JAW));
        DocumentConcepts.Reading reading = DocumentConcepts.read(List.of(), List.of(
                new DocumentConcepts.BlockNamed(StructuredBlockKind.Naming.CONCEPT, "year", java.util.Optional.of(year), List.of(), "")), DERIVED);
        KlNamedConcept named = reading.named().getFirst();
        assertTrue(PublicId.equals(year, named.publicId()), "the identifier's identity, not one derived from the label");
        assertEquals("year", named.name());
        assertTrue(reading.blockName(named).isEmpty(), "another knowledge base supplies it: it is not created here by name");
    }

    @Test
    void aCandidateIsListedOnceWithEveryPlaceItStands() {
        DocumentConcepts.Reading reading = DocumentConcepts.read(List.of(), List.of(
                DocumentConcepts.BlockNamed.candidate("Tissue reaction to wear particles", "topic, pending"),
                DocumentConcepts.BlockNamed.candidate("Clinical report", "method, pending"),
                DocumentConcepts.BlockNamed.candidate("Tissue reaction to wear particles", "topic, pending"),
                DocumentConcepts.BlockNamed.candidate("tissue reaction to wear particles", "subject of information, pending")), DERIVED);
        assertEquals(2, reading.named().size(), "the same words are one candidate: " + reading.named());
        KlNamedConcept reaction = reading.named().getFirst();
        assertEquals(KlNamedConcept.Kind.CANDIDATE, reaction.kind());
        assertEquals("Tissue reaction to wear particles", reaction.name());
        assertEquals(3, reaction.mentions());
        assertEquals("topic, pending; subject of information, pending", reaction.value(), "each place it stands, once");
        assertTrue(reading.blockName(reaction).isEmpty(), "a candidate is not created by its words: deciding what it is comes first");
    }

    @Test
    void aValueIsReadInWords() {
        assertEquals("0.3 to 0.7", DocumentConcepts.words("[0.3,0.7]"));
        assertEquals("1", DocumentConcepts.words("[1,1]"), "a range of one value is the value");
        assertEquals("100000 US dollar", DocumentConcepts.words("[100000,100000] US dollar"), "what follows the interval follows it");
        assertEquals("", DocumentConcepts.words(""));
        assertEquals("derived", DocumentConcepts.words(" derived "), "what is not an interval is left as written");
    }

    @Test
    void anAnfBlocksResultIsItsStatementsValue() {
        assertEquals("0.83 to 0.95, population share", DocumentConcepts.result(List.of(
                "[anf,type=performance,id=five-studies]", "--",
                "topic:: candidate[Doing well after the operation] disp=PENDING",
                "result:: [0.83,0.95] candidate[Population share] disp=PENDING",
                "timing:: [5,29] k:Year[year] @id=258707000", "--")).orElseThrow());
        assertEquals("1, presence", DocumentConcepts.result(List.of("result:: [1,1] k:Presence[presence] @id=705057003")).orElseThrow());
        assertTrue(DocumentConcepts.result(List.of("topic:: candidate[A request with no result] disp=PENDING")).isEmpty());
    }

    @Test
    void aBlockNameAndAProseTokenOfOneIdentityAreOneConcept() {
        String decision = LocalConcepts.uuid("Jaw implant decision").toString();
        List<KlNamedConcept> named = named(
                List.of("As the " + token(decision, "decision") + " has it."),
                List.of("Jaw implant decision"), DERIVED);
        assertEquals(1, named.size(), "one identity, one concept: " + named);
        assertEquals(2, named.getFirst().mentions(), "named in the prose and by the block");
    }
}
