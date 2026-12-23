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

import design.knowledge.stamp.adoc.model.LineRange;
import dev.ikm.komet.framework.view.ObservableViewNoOverride;
import dev.ikm.komet.framework.view.ViewProperties;
import dev.ikm.komet.layout.context.KlContext;
import dev.ikm.komet.layout_engine.host.MakeCardWindowEvent;
import dev.ikm.komet.preferences.KometPreferences;
import dev.ikm.komet.preferences.KometPreferencesImpl;
import dev.ikm.tinkar.common.id.PublicId;
import dev.ikm.tinkar.common.service.PrimitiveData;
import dev.ikm.tinkar.coordinate.Coordinates;
import dev.ikm.tinkar.entity.boundary.EntityBoundaries;
import dev.ikm.tinkar.entity.boundary.ModuleResidence;
import dev.ikm.tinkar.entity.load.LoadEntitiesFromProtobufFile;
import dev.ikm.tinkar.events.EvtBusFactory;
import dev.ikm.tinkar.events.Subscriber;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import jfx.incubator.scene.control.richtext.RichTextArea;
import network.ike.komet.document.GitDocumentMaterializer.StoredLine;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A card goes to a place in a document, however the place is named, and opens a document at a
 * place in one call that answers once the place stands in view (IKE-Network/ike-issues#1456):
 * the file is read from git once, a reference to another document opens that document, and a
 * click on such a reference shows it on a card of its own.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentGoToIT {

    private static final File PB_STARTER_DATA = new File("target/data/ike-starter-set-reasoned-pb.zip");
    private static final String READ_AT = "network.ike.komet.document.readAt.";

    @TempDir
    static Path root;

    private String home;
    private ViewProperties viewProperties;
    private KometPreferences windows;
    private final List<StampedDocumentCard> cards = new CopyOnWriteArrayList<>();

    @BeforeAll
    void setup() throws Exception {
        assertTrue(PB_STARTER_DATA.exists(), "Starter data must be present at " + PB_STARTER_DATA.getAbsolutePath());
        try {
            HeadlessFx.select();
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // the toolkit outlives a test class
        } catch (RuntimeException | Error noToolkit) {
            Assumptions.abort("no JavaFX toolkit here: " + noToolkit.getMessage());
        }
        Platform.setImplicitExit(false);                            // a test's window closes before the next one's opens
        home = System.getProperty("user.home");
        System.setProperty("user.home", Files.createDirectories(root.resolve("home")).toString());   // no document library, no file of authors
        PrimitiveData.selectControllerByName("Load Memory-Only 64-bit Store");
        PrimitiveData.start();
        assertTrue(new LoadEntitiesFromProtobufFile(PB_STARTER_DATA).compute().getTotalCount() > 0);
        System.setProperty(VertexMaterializer.MODEL_PROPERTY, "vertex");
        viewProperties = onFx(() -> new ObservableViewNoOverride(Coordinates.View.DefaultView()).makeOverridableViewProperties());
        windows = KometPreferencesImpl.getConfigurationRootPreferences().node("document-go-to-" + UUID.randomUUID());
    }

    @AfterEach
    void closeTheCards() throws Exception {
        settle();
        onFx(() -> {
            for (StampedDocumentCard card : cards) {
                card.knowledgeLayoutUnbind();
                card.fxObject().getScene().getWindow().hide();
            }
            return null;
        });
        cards.clear();
    }

    @AfterAll
    void teardown() {
        try {
            windows.removeNode();
        } catch (Exception neverWritten) {
            // a node never flushed has no folder to delete
        }
        System.clearProperty(VertexMaterializer.MODEL_PROPERTY);
        ModuleResidence.clear();
        EntityBoundaries.clear();
        HeadlessFx.hideWindows();                                  // no window may lay itself out against a stopped store
        PrimitiveData.stop();
        System.setProperty("user.home", home);
    }

    @Test
    void aCardIsOnScreenWhileItsWindowShowsItsDocument() throws Exception {
        StampedDocumentCard empty = card();
        StampedDocumentCard card = open(repository("on-screen"));
        GitDocumentMaterializer.StoredDocument document = card.shown().orElseThrow();

        List<StampedDocumentCard> seen = StampedDocumentCard.onScreenCards();
        assertTrue(seen.contains(card), "a card in a showing window, with a document, is one a person can see");
        assertFalse(seen.contains(empty), "a card that shows no document shows nobody one");
        assertTrue(DocumentEditor.committable(document), "a document read from git is kept with a commit, so its bar has Commit");
        String name = card.currentDocument().orElseThrow();
        assertEquals(List.of(document.anchor()), GitDocumentMaterializer.storedDocumentsByName().get(name), "one document goes by this name");
        assertEquals(document.anchor(), GitDocumentMaterializer.storedDocuments().get(name));

        onFx(() -> {
            card.fxObject().getScene().getWindow().hide();
            return null;
        });
        assertFalse(StampedDocumentCard.onScreenCards().contains(card), "a card whose window is closed is seen by nobody, though it is still open in memory");
        assertEquals(card, StampedDocumentCard.showing(document.anchor()), "which is why what a person keeps or discards on a card asks for the cards on screen");
    }

    @Test
    void aFileOpensAtItsLinesInOneCallAndIsReadFromGitOnce() throws Exception {
        Path dir = repository("once");
        // the repository moves on without the document: its last commit is one the document is not in
        Files.writeString(dir.resolve("notes.txt"), "Not the document.\n");
        git(dir, "add", "notes.txt");
        commit(dir, "Add notes beside the document");
        String head = git(dir, "rev-parse", "HEAD");

        StampedDocumentCard card = card();
        Path file = dir.resolve("once.adoc");
        CompletableFuture<DocumentLanding> answer = onFx(() -> card.openAt(file, DocumentPlace.lines(10, 11)));
        DocumentLanding landing = answer.get(60, TimeUnit.SECONDS);
        assertTrue(landing.found(), landing.said());
        assertEquals(DocumentReference.here(DocumentPlace.lines(10, 11)), landing.reference());
        int from = ordinalOf(card, "The study enrolled forty sites.");
        assertEquals(List.of(from, from + 1), selected(card), "the lines asked for are the selection once the answer comes: nothing is asked again");
        await("the eye stands beside the place", () -> card.fxObject().lookup("#" + PlaceEye.ID) instanceof Node eye && eye.isVisible());

        settle();
        Thread.sleep(300);
        settle();
        String status = status(card);
        System.out.println("[go-to] after opening at lines 10 to 11 the card says: " + status);
        assertTrue(status.startsWith("Materialized ") && status.contains(" 1 commit(s) written"),
                "the file is read from git once: a second reading says it wrote no commit. The card says: " + status);
        String read = card.preferences().get(READ_AT + onFx(() -> card.shown().orElseThrow().anchor().asUuidArray()[0]), "");
        assertTrue(!read.isEmpty() && (head.startsWith(read) || read.startsWith(head)), "the card remembers the commit it read the file at: " + read);
        assertEquals(List.of(from, from + 1), selected(card), "and the place stands once everything has settled");
        assertTrue(onFx(() -> card.fxObject().lookup("#" + PlaceEye.ID).isVisible()), "with its eye");

        // a card that shows the file goes to a place in it with nothing read again
        DocumentLanding again = onFx(() -> card.openAt(file, DocumentPlace.anchor("limits"))).get(30, TimeUnit.SECONDS);
        assertTrue(again.found(), again.said());
        assertEquals(List.of(ordinalOf(card, "=== Limits"), ordinalOf(card, "=== Limits")), selected(card));
        assertEquals(status, status(card), "the card read nothing again");
    }

    @Test
    void aPlaceIsNamedByAnAnchorATagAPublicIdAndLinesAtACommit() throws Exception {
        Path dir = repository("places");
        Path file = dir.resolve("places.adoc");
        String first = git(dir, "rev-parse", "HEAD");
        List<String> firstContent = Files.readAllLines(file);
        StampedDocumentCard card = open(dir);

        int limits = ordinalOf(card, "=== Limits");
        assertTrue(go(card, DocumentReference.here(DocumentPlace.anchor("limits"))).found());
        assertEquals(List.of(limits, limits), selected(card), "an anchor is its block's own lines: the heading it stands over");
        assertTrue(go(card, DocumentReference.here(DocumentPlace.top())).found());
        assertTrue(go(card, DocumentReference.parse("<<limits,the limits>>")).found(), "as a cross reference writes it");
        assertEquals(List.of(limits, limits), selected(card));

        int enrolled = ordinalOf(card, "The study enrolled forty sites.");
        assertTrue(go(card, DocumentReference.here(DocumentPlace.tag("enrolment"))).found());
        assertEquals(List.of(enrolled, enrolled + 1), selected(card), "a tag is the lines between its tag lines, as an include shows them");

        int adults = ordinalOf(card, "Only adults were enrolled.");
        assertTrue(go(card, DocumentReference.of(Path.of("places.adoc"), DocumentPlace.lines(adults + 1, adults + 1))).found(),
                "a file the card shows is named by its path in the repository");
        assertEquals(List.of(adults, adults), selected(card));

        int results = ordinalOf(card, "Most sites did well.");
        PublicId line = PrimitiveData.publicId(onFx(() -> card.shown().orElseThrow().lines().get(results).nid()));
        assertTrue(go(card, DocumentReference.here(DocumentPlace.component(line))).found());
        assertEquals(List.of(results, results), selected(card), "a stored line is found by its public id");

        DocumentLanding none = go(card, DocumentReference.here(DocumentPlace.anchor("nowhere")));
        assertFalse(none.found());
        assertEquals("The document has no anchor nowhere.", none.said());
        assertEquals(none.said(), status(card), "the card's footer says why");
        assertEquals(List.of(results, results), selected(card), "and the reader stays where they were");

        // the file moves on: a paragraph is written above. The lines an annotation named at the first commit are found where they stand now.
        List<String> later = new ArrayList<>(firstContent);
        later.addAll(later.indexOf("The opening paragraph.") + 1, List.of("", "A paragraph written later."));
        Files.write(file, later);
        git(dir, "add", "places.adoc");
        commit(dir, "Write a paragraph above");
        onFx(() -> {
            card.open(file);
            return null;
        });
        await("the document is read again", () -> card.shown().orElseThrow().lines().stream().anyMatch(l -> l.text().equals("A paragraph written later."))
                && status(card).startsWith("Materialized "));
        settle();
        int was = firstContent.indexOf("It ran for two years.") + 1;
        int twoYears = ordinalOf(card, "It ran for two years.");
        assertEquals(was + 1, twoYears, "the line stands two lines further down than its number at the first commit");
        LineRange range = LineRange.of(Path.of("places.adoc"), was, was, first, firstContent);
        DocumentLanding annotated = go(card, DocumentReference.of(Path.of("places.adoc"), DocumentPlace.lines(range)));
        assertTrue(annotated.found(), annotated.said());
        assertEquals("", annotated.said(), "its text is as the annotation's hash says");
        assertEquals(List.of(twoYears, twoYears), selected(card), "the line the annotation named, not the line that has its number now");

        assertTrue(go(card, DocumentReference.here(DocumentPlace.top())).found());
        DocumentLanding written = go(card, DocumentReference.parse(range.value()));
        assertTrue(written.found(), written.said());
        assertEquals(List.of(twoYears, twoYears), selected(card), "and by the text an annotation writes: " + range.value());
    }

    @Test
    void aReferenceToAnotherDocumentOpensItAtThePlace() throws Exception {
        Path dir = linked("linked");
        StampedDocumentCard card = card();
        onFx(() -> {
            card.open(dir.resolve("docs/guide.adoc"));
            return null;
        });
        await("the guide is shown", () -> card.shown().isPresent() && status(card).startsWith("Materialized "));
        settle();

        DocumentLanding landing = onFx(() -> card.goTo(DocumentReference.parse("xref:reference.adoc#target[the target section]"))).get(60, TimeUnit.SECONDS);
        assertTrue(landing.found(), landing.said());
        assertEquals(List.of("= Reference"), onFx(() -> card.shown().orElseThrow().lines().stream().map(StoredLine::text).filter(t -> t.startsWith("= ")).toList()),
                "the card shows the document the reference names, found from the guide's folder as an include is");
        int target = ordinalOf(card, "== The target");
        assertEquals(List.of(target, target), selected(card));
        assertTrue(status(card).startsWith("Materialized "), "the footer says what was read, and no longer that the document is being found: " + status(card));

        // an annotation names a file by its path in the repository, which is not a path from the folder of the file shown
        DocumentLanding back = onFx(() -> card.goTo(DocumentReference.parse("docs/guide.adoc:3"))).get(60, TimeUnit.SECONDS);
        assertTrue(back.found(), back.said());
        assertEquals(List.of("= Guide"), onFx(() -> card.shown().orElseThrow().lines().stream().map(StoredLine::text).filter(t -> t.startsWith("= ")).toList()));
        int see = ordinalOf(card, "See xref:reference.adoc#target");
        assertEquals(List.of(see, see), selected(card), "line 3 of the guide as committed");

        DocumentLanding missing = onFx(() -> card.goTo(DocumentReference.parse("xref:absent.adoc#target[]"))).get(60, TimeUnit.SECONDS);
        assertFalse(missing.found());
        assertTrue(missing.said().startsWith("No document absent.adoc"), missing.said());
        assertEquals(missing.said(), status(card));
    }

    @Test
    void aClickOnAReferenceShowsTheOtherDocumentOnACardOfItsOwn() throws Exception {
        Path dir = linked("clicked");
        StampedDocumentCard reader = card();
        onFx(() -> {
            reader.open(dir.resolve("docs/guide.adoc"));
            return null;
        });
        await("the guide is shown", () -> reader.shown().isPresent() && status(reader).startsWith("Materialized "));
        settle();

        // the journal's part: it makes the card an event asks for and hands it back
        List<StampedDocumentCard> made = new CopyOnWriteArrayList<>();
        Subscriber<MakeCardWindowEvent> journal = asked -> Platform.runLater(() -> {
            try {
                StampedDocumentCard next = card();
                made.add(next);
                asked.getOnCreated().accept(next);
            } catch (Exception failed) {
                throw new IllegalStateException(failed);
            }
        });
        UUID topic = onFx(reader::getJournalTopic);
        EvtBusFactory.getDefaultEvtBus().subscribe(topic, MakeCardWindowEvent.class, journal);
        try {
            // the reader clicks the reference where the Reading view draws it in the guide's text
            assertEquals("reference.adoc#target", clickReference(reader), "the reference is a link, as written");
            await("a card of its own shows the other document", () -> made.size() == 1 && made.getFirst().shown().isPresent()
                    && made.getFirst().shown().orElseThrow().lines().stream().anyMatch(l -> l.text().equals("== The target")));
            StampedDocumentCard other = made.getFirst();
            int target = ordinalOf(other, "== The target");
            await("at the place the reference names", () -> other.lineSelection().map(s -> s.min() == target && s.max() == target).orElse(false));
            assertTrue(onFx(() -> reader.shown().orElseThrow().lines().stream().anyMatch(l -> l.text().equals("= Guide"))), "the guide stays on its card");
            settle();
            Thread.sleep(300);
            settle();
            assertTrue(status(other).startsWith("Materialized ") && status(other).contains(" 1 commit(s) written"),
                    "the other document is read from git once and drawn once, though the repository's last commit is not one it is in: " + status(other));
            assertEquals(List.of(target, target), selected(other), "and its place stands");

            // a second click shows the card that has the document: one document, one place
            assertEquals("reference.adoc#target", clickReference(reader));
            settle();
            Thread.sleep(200);
            settle();
            assertEquals(1, made.size(), "no second card is made for a document a card already shows");
            assertTrue(status(reader).startsWith("Shown on its own card: docs/reference.adoc"), "the guide's card says where the document is: " + status(reader));
        } finally {
            EvtBusFactory.getDefaultEvtBus().unsubscribe(journal);
        }
    }

    @Test
    void aReferenceToAFileTheDocumentIncludesStaysOnTheCard() throws Exception {
        Path dir = started("including");
        StringBuilder host = new StringBuilder("""
                = Host
                :sectnums:

                See <<terms,the terms>>, or xref:appendix.adoc#terms[the terms by their file].

                == Filler

                """);
        for (int i = 1; i <= 40; i++) {
            host.append("Paragraph ").append(i).append(" is here to make the document longer than its card.\n\n");
        }
        host.append("""
                [[included]]
                == The included file

                include::appendix.adoc[]
                """);
        Files.writeString(dir.resolve("host.adoc"), host.toString());
        Files.writeString(dir.resolve("appendix.adoc"), """
                [[terms]]
                === Terms

                Site:: A clinic that enrolled people in the study.

                The terms are kept in a file of their own.
                """);
        git(dir, "add", "host.adoc", "appendix.adoc");
        commit(dir, "Add a document and the file it includes");
        StampedDocumentCard card = card();
        onFx(() -> {
            card.open(dir.resolve("host.adoc"));
            return null;
        });
        await("the document is shown with the file it includes", () -> card.shown().isPresent()
                && card.shown().orElseThrow().lines().stream().anyMatch(l -> l.text().equals("= Host")) && status(card).startsWith("Materialized "));
        settle();
        // the included file has no title, so its anchor is the file's own, which no view draws: the place is the heading after it
        int terms = onFx(() -> {
            List<String> shown = card.assembly().orElseThrow().lines().stream().map(line -> line.text()).toList();
            return shown.indexOf("=== Terms");
        });
        assertTrue(terms > 0, "the document shows the file it includes");
        double before = still(card, "Terms");
        assertEquals("", runningHead(card), "the running head names no section while the document stands at its beginning");

        DocumentLanding byFile = onFx(() -> card.goTo(DocumentReference.parse("xref:appendix.adoc#terms[the terms by their file]"))).get(30, TimeUnit.SECONDS);
        settle();
        assertTrue(byFile.found(), byFile.said());
        assertEquals(List.of(terms, terms), selected(card), "the heading the anchor stands before, in the file as this document shows it");
        double moved = still(card, "Terms");
        assertTrue(moved < before - 200, "and the view has moved to it: from " + before + " to " + moved);
        assertTrue(onFx(() -> card.shown().orElseThrow().lines().stream().anyMatch(l -> l.text().equals("= Host"))), "on the same card");

        // a click on the link in the text goes there too, though no area of the Reading view draws the anchor's own block
        assertTrue(go(card, DocumentReference.here(DocumentPlace.top())).found());
        double top = still(card, "Terms");
        assertTrue(top > before - 50, "the view is back at the document's beginning: " + top);
        assertEquals("terms", clickLink(card, true).replaceFirst("^b\\d+$", "terms"), "the reference is a link into the document shown");
        settle();
        await("the click goes to the heading", () -> card.lineSelection().map(s -> s.min() == terms && s.max() == terms).orElse(false));
        settle();
        double movedAgain = still(card, "Terms");
        assertTrue(movedAgain < top - 200, "and the view has moved to it: from " + top + " to " + movedAgain);
    }

    /** Where the first text of the document that ends with the words given stands in its scene, top edge. */
    private static double sceneY(StampedDocumentCard card, String words) throws Exception {
        return onFx(() -> {
            double[] at = {Double.NaN};
            find(card.fxObject(), node -> {
                if (Double.isNaN(at[0]) && node instanceof javafx.scene.text.Text text && text.getText() != null && text.getText().strip().endsWith(words)
                        && inDocumentText(text)) {
                    at[0] = text.localToScene(text.getBoundsInLocal()).getMinY();
                }
            });
            return at[0];
        });
    }

    /** Whether a text is drawn in the document's own text, not in the running head above it or a panel beside it. */
    private static boolean inDocumentText(Node text) {
        for (Node up = text.getParent(); up != null; up = up.getParent()) {
            if (up instanceof RichTextArea) {
                return true;
            }
        }
        return false;
    }

    /** The section the running head above the document names. */
    private static String runningHead(StampedDocumentCard card) throws Exception {
        return onFx(() -> card.fxObject().lookup("#stampedDocumentHeaderSection") instanceof Label section ? section.getText() : null);
    }

    /**
     * Where the first text of the document that ends with the words given stands once its window has stopped laying it out.
     *
     * <p>A document newly shown gives each block its height in the window's first layout pass; until then every
     * block stands a little taller, and what is far down the document stands lower than it will. A place read
     * before that pass is no measure of where the document begins (Reactor Test 429, 2026-12-10: the heading stood
     * 160 points lower than it came to stand). So the place is read after a layout pass of the window, until
     * three passes in a row leave it where it was.
     */
    private static double still(StampedDocumentCard card, String words) throws Exception {
        double was = Double.NaN;
        int same = 0;
        for (int pass = 0; pass < 200 && same < 3; pass++) {
            laidOut(card);
            double is = sceneY(card, words);
            same = is == was ? same + 1 : 0;
            was = is;
        }
        assertTrue(same >= 3, "the view is still being laid out: " + words + " last stood at " + was);
        return was;
    }

    /** Waits for the card's window to lay itself out once more, in a pulse of its own. */
    private static void laidOut(StampedDocumentCard card) throws Exception {
        CompletableFuture<Void> pass = new CompletableFuture<>();
        onFx(() -> {
            Scene scene = card.fxObject().getScene();
            scene.addPostLayoutPulseListener(new Runnable() {
                @Override
                public void run() {
                    scene.removePostLayoutPulseListener(this);
                    pass.complete(null);
                }
            });
            Platform.requestNextPulse();
            return null;
        });
        pass.get(30, TimeUnit.SECONDS);
    }

    private static void find(Node node, java.util.function.Consumer<Node> each) {
        each.accept(node);
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> find(child, each));
        }
    }

    private static final String TEXT = """
            = %s
            :sectnums:

            The opening paragraph.

            == Introduction

            // tag::enrolment[]
            The study enrolled forty sites.
            It ran for two years.
            // end::enrolment[]

            [[limits]]
            === Limits

            Only adults were enrolled.

            == Results

            Most sites did well.

            == Discussion

            The last paragraph.
            """;

    private static DocumentLanding go(StampedDocumentCard card, DocumentReference reference) throws Exception {
        DocumentLanding landing = onFx(() -> card.goTo(reference)).get(30, TimeUnit.SECONDS);
        settle();
        return landing;
    }

    /**
     * Clicks the first reference to another document that the card's Reading view draws, where it is drawn, as a
     * reader's mouse does.
     *
     * @return the reference clicked, as written; null when the view draws none
     */
    private static String clickReference(StampedDocumentCard card) throws Exception {
        return clickLink(card, false);
    }

    /**
     * Clicks the first link the card's Reading view draws, where it is drawn.
     *
     * @param internal whether to click a link into the document shown, rather than a reference to another document
     * @return what the link names: a block's key, or a reference as written; null when the view draws none
     */
    private static String clickLink(StampedDocumentCard card, boolean internal) throws Exception {
        // A view newly shown has nothing to click until its window lays it out: its controls have no skins yet, so
        // the text below them is not found (Reactor Test 430, 2026-12-11). So the link is looked for after a layout
        // pass of the window, and after the next one while none is found.
        for (int pass = 0; pass < 200; pass++) {
            laidOut(card);
            String clicked = clickLinkAsLaidOut(card, internal);
            if (clicked != null) {
                return clicked;
            }
        }
        return null;
    }

    private static String clickLinkAsLaidOut(StampedDocumentCard card, boolean internal) throws Exception {
        return onFx(() -> {
            List<RichTextArea> areas = new ArrayList<>();
            collect(card.fxObject(), areas);
            for (RichTextArea area : areas) {
                Bounds on = area.localToScreen(area.getBoundsInLocal());
                if (!(area.getModel() instanceof LineRunModel lines) || on == null) {
                    continue;
                }
                for (double y = on.getMinY() + 2; y < on.getMaxY(); y += 3) {
                    for (double x = on.getMinX() + 2; x < on.getMaxX(); x += 3) {
                        Optional<String> written = internal ? lines.internalLinkAt(area.getTextPosition(x, y)) : lines.referenceAt(area.getTextPosition(x, y));
                        if (written.isPresent()) {
                            Point2D in = area.screenToLocal(x, y);
                            area.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, in.getX(), in.getY(), x, y, MouseButton.PRIMARY, 1,
                                    false, false, false, false, false, false, false, true, false, true, null));
                            return written.get();
                        }
                    }
                }
            }
            return null;
        });
    }

    private static void collect(Node node, List<RichTextArea> areas) {
        if (node instanceof RichTextArea area && area.isVisible()) {
            areas.add(area);
        }
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> collect(child, areas));
        }
    }

    private static List<Integer> selected(StampedDocumentCard card) throws Exception {
        return onFx(() -> card.lineSelection().map(s -> List.of(s.min(), s.max())).orElse(List.of()));
    }

    private static int ordinalOf(StampedDocumentCard card, String start) throws Exception {
        List<StoredLine> lines = onFx(() -> card.shown().orElseThrow().lines());
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).text().startsWith(start)) {
                return i;
            }
        }
        throw new AssertionError("no line starts “" + start + "”");
    }

    // ── the card ──────────────────────────────────────────────────────────────

    /** A card in a shown window, on no document, in the Reading view. */
    private StampedDocumentCard card() throws Exception {
        StampedDocumentCard card = onFx(() -> {
            StampedDocumentCard made = (StampedDocumentCard) new StampedDocumentCard.Factory()
                    .createCard(windows.node("card-" + UUID.randomUUID()), UUID.randomUUID());
            made.preferences().put("network.ike.komet.document.view", "READING");
            Stage stage = new Stage();
            stage.setScene(new Scene((Parent) made.fxObject(), 1100, 800));
            stage.show();
            made.setSeedParentContext(KlContext.overView(made, viewProperties.nodeView(), "Test journal"));
            made.realize();
            return made;
        });
        cards.add(card);
        return card;
    }

    /** A card on the repository's document, which has the repository's name. */
    private StampedDocumentCard open(Path dir) throws Exception {
        StampedDocumentCard card = card();
        onFx(() -> {
            card.open(dir.resolve(dir.getFileName() + ".adoc"));
            return null;
        });
        await("the document is shown", () -> card.shown().isPresent() && status(card).startsWith("Materialized "));
        settle();
        return card;
    }

    private static String status(StampedDocumentCard card) {
        return ((Label) card.fxObject().lookup("#stampedDocumentStatus")).getText();
    }

    // ── git ───────────────────────────────────────────────────────────────────

    private int day;

    private Path repository(String name) throws Exception {
        Path dir = started(name);
        Files.writeString(dir.resolve(name + ".adoc"), ":topic-id: document-go-to-" + name + "\n" + TEXT.formatted(name));
        git(dir, "add", name + ".adoc");
        commit(dir, "Add the " + name + " document");
        return dir;
    }

    /** A repository with a folder of two documents, one of which refers to a section of the other. */
    private Path linked(String name) throws Exception {
        Path dir = started(name);
        Files.createDirectories(dir.resolve("docs"));
        Files.writeString(dir.resolve("docs/guide.adoc"), """
                = Guide

                See xref:reference.adoc#target[the target section] for what is meant.
                """);
        // a file of the same name at the repository's root is not the one the guide's reference means
        Files.writeString(dir.resolve("reference.adoc"), """
                = Not the reference

                [[target]]
                == Not the target
                """);
        Files.writeString(dir.resolve("docs/reference.adoc"), """
                = Reference

                An opening paragraph.

                [[target]]
                == The target

                What the guide points at.
                """);
        git(dir, "add", "docs/guide.adoc", "docs/reference.adoc", "reference.adoc");
        commit(dir, "Add a guide and what it refers to");
        // the repository moves on without the documents, as most commits of a repository of many documents do
        Files.writeString(dir.resolve("notes.txt"), "Not a document.\n");
        git(dir, "add", "notes.txt");
        commit(dir, "Add notes beside the documents");
        return dir;
    }

    private static Path started(String name) throws Exception {
        Path dir = Files.createDirectories(root.resolve(name));
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.name", "reader");
        git(dir, "config", "user.email", "reader@example.test");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "core.hooksPath", "/dev/null");
        return dir;
    }

    private void commit(Path dir, String message) throws Exception {
        git(dir, "commit", "-q", "--no-gpg-sign", "--date=2026-05-" + String.format("%02d", ++day) + "T12:00:00", "-m", message);
    }

    private static String git(Path dir, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()).strip();
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
        return out;
    }

    // ── JavaFX ────────────────────────────────────────────────────────────────

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!onFx(condition)) {
            if (System.nanoTime() > until) {
                throw new AssertionError("not so after 30 seconds: " + what + openSaying());
            }
            Thread.sleep(20);
        }
    }

    /** Lets what a card reads off the FX thread, and what it then shows and reads in turn, come to an end. */
    private static void settle() throws Exception {
        for (int i = 0; i < 6; i++) {
            assertTrue(ForkJoinPool.commonPool().awaitQuiescence(30, TimeUnit.SECONDS), "the card is still reading");
            onFx(() -> null);
        }
    }

    private static String openSaying() throws Exception {
        return onFx(() -> {
            StringBuilder said = new StringBuilder();
            for (Window window : Window.getWindows()) {
                if (window.getScene() != null && window.getScene().getRoot().lookup("#stampedDocumentStatus") instanceof Label status) {
                    said.append("; the card says: ").append(status.getText());
                }
            }
            return said.toString();
        });
    }

    static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return work.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }
}
