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

import network.ike.komet.document.DecisionFigure;
import network.ike.komet.document.DecisionFigureSvg;
import network.ike.komet.document.IncludeResolver;
import org.asciidoctor.Asciidoctor;
import org.asciidoctor.Attributes;
import org.asciidoctor.AttributesBuilder;
import org.asciidoctor.Options;
import org.asciidoctor.SafeMode;
import org.asciidoctor.ast.Cursor;
import org.asciidoctor.ast.Section;
import org.asciidoctor.ast.StructuralNode;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Filter;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Writes the folder of an HL7 implementation guide from one IKE Document
 * ({@code notes/plan-2026-12-23-hl7-ballots.adoc} in ike-dev, stage 2).
 *
 * <p>The IKE Document is an assembly that includes topics. The whole document is converted once,
 * by the AsciiDoc engine Komet loads, and the result is cut into pages along the topics: one
 * topic, one page, with the name of its topic. A heading of the assembly that has topics under
 * it becomes a page that lists them. The text before the first chapter becomes the home page.
 *
 * <p>The export follows the plan's five rules. The IKE Document is the one source. A page is
 * XHTML. A cross reference is a link to the page of its target. The folder contains the IKE
 * Documents, in {@code ike-documents}. A file that someone changed since an export wrote it is
 * not replaced.
 *
 * <p>The document is read as {@link GuideSources}: its lines as the knowledge base has them, so
 * the pages are written from what a person sees on the card, and a document saved only in the
 * knowledge base is exported as one saved in a file is.
 */
public final class GuideExport {

    /** The files of the IKE Document in a guide's folder. */
    static final String DOCUMENTS = "ike-documents/";

    /** The list of what an export wrote, each file with a hash. */
    static final String MANIFEST = DOCUMENTS + "exported-files.tsv";

    /** The list that says, for each page and section, the line of the document it is from. */
    static final String PLACES = DOCUMENTS + "page-sources.tsv";

    /** The list that says, for each picture the export drew, the lines of the document it is from. */
    static final String PICTURES = DOCUMENTS + "picture-sources.tsv";

    /** The file of the messages a guide silences, which people write and the export only starts. */
    static final String SILENCED = "input/ignoreWarnings.txt";

    /** Kinds of section that belong on the home page when they have no topic. */
    private static final Set<String> FRONT = Set.of("preface", "abstract", "dedication", "colophon");

    /** Page names the publisher writes itself. */
    private static final Set<String> TAKEN = Set.of("index", "toc", "artifacts", "searchform", "qa", "history");

    /** An include target that begins with an attribute the build settles: the attribute, then the path under it. */
    private static final Pattern ROOTED = Pattern.compile("^\\{([A-Za-z0-9_][A-Za-z0-9_-]*)}/(.+)$");

    /** The mark of an id the export gives a drawn block, so that the block is found again in the converted text. */
    private static final String DRAWN_ID = "ike-drawn-block-";

    /** The kind of a picture from a file, as {@link GuideSources.Drawn#kind()} names it. */
    public static final String PICTURE = "picture";

    /** True on a thread that is converting, so the engine's own log lines are not printed twice. */
    private static final ThreadLocal<Boolean> CONVERTING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * What an export wrote.
     *
     * @param folder       the guide's folder
     * @param title        the title of the document
     * @param pages        how many pages the guide has
     * @param topics       how many of them are the page of a topic
     * @param documents    how many documents were written into {@code ike-documents}
     * @param pictures     how many picture files were written
     * @param factsStarted whether this export started the file of facts, with names for a trial
     * @param messages     what the author should know of, each with its line of the document where it has one
     */
    public record Written(Path folder, String title, int pages, int topics, int documents, int pictures, boolean factsStarted,
                          List<String> messages) {

        /** Makes one; the messages are copied. */
        public Written {
            messages = List.copyOf(messages);
        }

        /** @return what was written, in a sentence for the card's status line */
        public String sentence() {
            return "Wrote the guide's folder " + folder + ": " + pages + (pages == 1 ? " page" : " pages") + " from " + documents
                    + (documents == 1 ? " document" : " documents")
                    + (pictures == 0 ? "" : ", " + pictures + (pictures == 1 ? " picture" : " pictures")) + "."
                    + (factsStarted ? " The facts of the guide were started with names for a trial, in " + GuideFacts.FILE + "." : "")
                    + (messages.isEmpty() ? "" : " " + messages.size() + (messages.size() == 1 ? " message is" : " messages are")
                    + " in Warnings and Errors.");
        }
    }

    /** One section of the IKE Document, as the engine read it. */
    private static final class Sec {
        private String id;
        private String kind;
        private Path file;
        private int line;
        private int level;
        private Sec parent;
        private final List<Sec> children = new ArrayList<>();
        /** True for the first section of an included file: the title of a topic. */
        private boolean topic;
        /** The page this section's text is on. */
        private Page page;
    }

    /** One page of the guide. */
    private static final class Page {
        private String name;
        private String title;
        private Sec sec;
        private Element content;
        /** True for a page with no text of the author: HL7's own tables, which Jekyll fills in. */
        private boolean fromFacts;
        private final List<Page> children = new ArrayList<>();
    }

    /** A drawn block that the engine read, and where it stands in the document. */
    private record Marked(GuideSources.Drawn drawn, String source, boolean ownId) { }

    private final GuideSources sources;
    private final GuideFacts facts;
    /** The folder the documents are written to for the engine to read, and removed afterwards. */
    private final Path work;
    /** The document the person opened, in {@link #work}. */
    private final Path assembly;
    /** Where each member is written under {@code ike-documents}, by the member's path. */
    private final Map<String, String> placed;
    /** The attributes that name the folder the topics are included from. */
    private final Set<String> roots;
    private final List<String> messages = new ArrayList<>();
    private final Set<String> names = new HashSet<>();
    private final Map<String, Element> byId = new HashMap<>();
    private final Map<String, Marked> marked = new LinkedHashMap<>();
    private final Map<String, byte[]> files = new TreeMap<>();
    private final StringBuilder pictureSources = new StringBuilder("picture\tsource\tfirst line\tlast line\tkind\n");
    private int pictures;
    private Document dom;

    private GuideExport(GuideSources sources, GuideFacts facts, Path work) {
        this.sources = sources;
        this.facts = facts;
        this.work = work;
        this.roots = new LinkedHashSet<>();
        this.placed = place(sources, roots, messages);
        this.assembly = work.resolve(placed.get(sources.host().path()));
    }

    /**
     * Writes the guide's folder from a document. Call off the JavaFX thread: the conversion of a
     * long document takes seconds.
     *
     * @param sources the document, with the documents it includes
     * @param folder  the guide's folder, by its full path; it is made when it does not exist
     * @return what was written
     * @throws GuideNotDone when nothing was written, with the reason in words for the person
     */
    public static Written export(GuideSources sources, Path folder) {
        if (!folder.isAbsolute()) {
            throw new GuideNotDone("Give the full path of the guide's folder.");
        }
        if (Files.exists(folder) && !Files.isDirectory(folder)) {
            throw new GuideNotDone(folder + " is a file. Choose a folder for the guide.");
        }
        Path work = null;
        try {
            Files.createDirectories(folder);
            String hostName = fileName(sources.host().path());
            boolean started = GuideFacts.start(folder, titleOf(sources.host(), hostName), hostName);
            GuideFacts facts = GuideFacts.of(folder);
            work = Files.createTempDirectory("ike-guide-").toRealPath();
            return new GuideExport(sources, facts, work).export(folder, started);
        } catch (IOException | UncheckedIOException failed) {
            throw new GuideNotDone("The guide's folder could not be written: " + failed.getMessage());
        } finally {
            remove(work);
        }
    }

    /** The title a document's first line states, or its file's name when it states none. */
    private static String titleOf(GuideSources.Member host, String otherwise) {
        return host.lines().stream().filter(line -> line.startsWith("= ")).findFirst().map(line -> line.substring(2).strip()).orElse(otherwise);
    }

    private static void remove(Path folder) {
        if (folder == null) {
            return;
        }
        try (Stream<Path> all = Files.walk(folder)) {
            all.sorted(Comparator.reverseOrder()).forEach(each -> each.toFile().delete());
        } catch (IOException left) {
            // A folder of the system's temporary files that stays is the system's to clear.
        }
    }

    // ---- where each document is written ------------------------------------------------

    /**
     * Where each member is written under {@code ike-documents}, so that each include line finds
     * its file there as it is written. The document the person opened is written by its name. A
     * topic included through an attribute, {@code {adoc}/network.ike.lab/anf/a.adoc}, is written
     * by the path under the attribute, and the engine is given that folder as the attribute. A
     * document included by a path is written at that path beside the document that includes it.
     */
    private static Map<String, String> place(GuideSources sources, Set<String> roots, List<String> messages) {
        Map<String, String> placed = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        placed.put(sources.host().path(), fileName(sources.host().path()));
        taken.add(fileName(sources.host().path()));
        Set<GuideSources.Include> refused = new LinkedHashSet<>();
        for (boolean more = true; more; ) {
            more = false;
            for (GuideSources.Include include : sources.includes()) {
                if (include.child() == null || !placed.containsKey(include.in()) || refused.contains(include)) {
                    continue;
                }
                String place = placeOf(include, placed.get(include.in()), roots);
                String already = placed.get(include.child());
                if (place == null || (already == null && taken.contains(place)) || (already != null && !already.equals(place))) {
                    refused.add(include);
                    messages.add(placed.get(include.in()) + ":" + include.line() + ": the include of \"" + include.target() + "\" is not written into the guide"
                            + (include.target().strip().startsWith(IncludeResolver.BY_IDENTITY) ? ": an include that names a document by its ID is not exported yet"
                            : place == null ? ": its file is outside the folder of the document, or its path has an attribute inside it"
                            : ": another document is written under the same name"));
                } else if (already == null) {
                    placed.put(include.child(), place);
                    taken.add(place);
                    more = true;
                }
            }
        }
        return placed;
    }

    private static String placeOf(GuideSources.Include include, String includer, Set<String> roots) {
        String target = include.target().strip();
        if (target.startsWith(IncludeResolver.BY_IDENTITY)) {
            return null;
        }
        Matcher rooted = ROOTED.matcher(target);
        String path;
        if (rooted.matches()) {
            path = rooted.group(2);
        } else {
            Path parent = Path.of(includer).getParent();
            path = parent == null ? target : parent.resolve(target).toString();
        }
        if (path.contains("{") || path.startsWith("/")) {
            return null;
        }
        String normal = Path.of(path).normalize().toString().replace('\\', '/');
        if (normal.isEmpty() || normal.startsWith("..")) {
            return null;
        }
        if (rooted.matches()) {
            roots.add(rooted.group(1));
        }
        return normal;
    }

    private static String fileName(String path) {
        return path.replaceFirst("^.*/", "");
    }

    // ---- the export ----------------------------------------------------------------------

    private Written export(Path folder, boolean factsStarted) throws IOException {
        for (GuideSources.Member member : sources.members()) {
            String place = placed.get(member.path());
            if (place != null) {
                Path file = work.resolve(place);
                Files.createDirectories(file.getParent());
                Files.writeString(file, member.text(), StandardCharsets.UTF_8);
                files.put(DOCUMENTS + place, bytes(member.text()));
            }
        }

        List<Sec> top = new ArrayList<>();
        String title;
        String xhtml;
        quietEngineLog();
        CONVERTING.set(Boolean.TRUE);
        try (Asciidoctor engine = Asciidoctor.Factory.create()) {
            engine.registerLogHandler(record -> {
                // A cross reference with no target is reported below, with its line.
                if (record.getMessage().startsWith("possible invalid reference")) {
                    return;
                }
                Cursor at = record.getCursor();
                String place = at == null || at.getFile() == null ? "" : shown(Path.of(at.getFile())) + ":" + at.getLineNumber() + ": ";
                messages.add(place + "the AsciiDoc engine, " + record.getSeverity() + ": " + record.getMessage());
            });
            // The template of the guide numbers the headings and draws the contents and the
            // note labels, so the document's own switches for those are turned off.
            AttributesBuilder attributes = Attributes.builder()
                    .attribute("sectnums!", "")
                    .attribute("icons!", "")
                    .attribute("toc!", "");
            for (String root : roots) {
                attributes.attribute(root, work.toString());
            }
            Options options = Options.builder()
                    .backend("xhtml5")
                    .standalone(false)
                    .safe(SafeMode.UNSAFE)
                    .sourcemap(true)
                    .baseDir(work.toFile())
                    .attributes(attributes.build())
                    .build();
            org.asciidoctor.ast.Document document = engine.loadFile(assembly.toFile(), options);
            title = plain(document.getDoctitle() == null ? fileName(sources.host().path()) : document.getDoctitle());
            sections(document, null, top);
            xhtml = document.convert();
        } catch (RuntimeException failed) {
            throw new GuideNotDone("The document could not be converted: " + (failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage()));
        } finally {
            CONVERTING.set(Boolean.FALSE);
        }
        // A block Komet draws is a listing to the engine, and the engine says it does not know its style.
        messages.removeIf(message -> message.contains("the AsciiDoc engine") && message.contains("unknown style")
                && marked.values().stream().anyMatch(each -> message.startsWith(each.source() + ":")));

        try {
            dom = GuideXhtml.parse(xhtml, messages::add);
        } catch (Exception notWellFormed) {
            throw new GuideNotDone("The converted document is not well-formed XHTML: " + notWellFormed.getMessage());
        }
        Element whole = dom.getDocumentElement();
        for (Element element : GuideXhtml.elements(whole)) {
            if (element.hasAttribute("id")) {
                byId.putIfAbsent(element.getAttribute("id"), element);
            }
        }

        // The pages.
        Page home = new Page();
        home.name = "index";
        home.title = facts.get("home-title", "Home");
        home.content = GuideXhtml.element(dom, "div");
        names.addAll(TAKEN);
        Element preamble = byId.get("preamble");
        if (preamble != null && preamble.getParentNode() == whole) {
            for (Node node : body(preamble, null)) {
                home.content.appendChild(node);
            }
        }
        List<Page> pages = new ArrayList<>();
        for (Sec sec : top) {
            if (sec.level < 1) {
                messages.add(shown(sec.file) + ":" + sec.line + ": a part of a book is not handled; its chapters are written as if it were a chapter");
            }
            if (sec.topic || hasTopic(sec) || !FRONT.contains(sec.kind)) {
                pages.add(page(sec));
            } else {
                Element div = sectionOf(sec);
                home.content.appendChild(div);
                shift(div, 1);
                assign(sec, home);
            }
        }
        if (pages.isEmpty()) {
            // A document with no heading under its title is one page: the home page has all of it.
            for (Node node : GuideXhtml.children(whole)) {
                home.content.appendChild(node);
            }
        }
        List<Page> all = new ArrayList<>();
        all.add(home);
        flatten(pages, all);
        for (Page page : all) {
            if (page != home && !page.children.isEmpty()) {
                page.content.appendChild(list(page.children));
            }
        }
        if (!pages.isEmpty()) {
            home.content.appendChild(GuideXhtml.element(dom, "h3", facts.get("contents-heading", "Contents")));
            home.content.appendChild(list(pages));
        }
        links(all);
        drawn();
        Page details = details();
        all.add(details);
        for (Page page : all) {
            forTemplate(page);
        }

        // The files.
        // A guide has two names: the id of its resource, which HL7's template reads, and the
        // name of its package, which the publisher reads. They are the same unless a fact says not.
        String id = facts.get("resource-id", facts.get("package-id"));
        for (Page page : all) {
            files.put("input/pagecontent/" + page.name + ".xml", bytes(written(page)));
        }
        files.put("input/includes/menu.xml", bytes(menu(pages, details)));
        List<Page> tree = new ArrayList<>(pages);
        tree.add(details);
        // The guide's own resource is kept where HL7's tools keep it, in a folder of resources.
        // The publisher stops when a guide has no such folder, and Git keeps no empty folder.
        String resource = "input/resources/ImplementationGuide-" + id + ".json";
        files.put(resource, bytes(GuideJson.write(resource(id, title, home, tree))));
        files.put("ig.ini", bytes("[IG]\nig = " + resource + "\ntemplate = " + facts.get("template") + "\n"));
        if (facts.get("publication-path", null) != null) {
            files.put("publication-request.json", bytes(GuideJson.write(request(title))));
        }
        files.put(".gitignore", bytes("/output/\n/temp/\n/template/\n/input-cache/\n"));
        StringBuilder map = new StringBuilder("page\tanchor\tsource\tline\n");
        places(top, map);
        files.put(PLACES, bytes(map.toString()));
        if (pictures > 0) {
            files.put(PICTURES, bytes(pictureSources.toString()));
        }

        write(folder);
        // The publisher reports an error without the file of silenced messages. People write
        // that file, each message under its reason, so the export only starts it.
        Path silenced = folder.resolve(SILENCED);
        if (!Files.exists(silenced)) {
            Files.writeString(silenced, "== Suppressed Messages ==\n");
        }
        int topics = 0;
        for (Page page : all) {
            topics += page.sec != null && page.sec.topic ? 1 : 0;
        }
        return new Written(folder, title, all.size(), topics, (int) files.keySet().stream()
                .filter(name -> name.startsWith(DOCUMENTS) && name.endsWith(".adoc")).count(), pictures, factsStarted, messages);
    }

    /**
     * Keeps the engine's messages out of Komet's log while an export converts: the engine prints
     * each through the JDK's logger as well as giving it to the export, which reports it with its
     * line. The filter stays, and lets through every line of another thread.
     */
    private static void quietEngineLog() {
        Logger engineLog = Logger.getLogger("asciidoctor");
        synchronized (CONVERTING) {
            Filter before = engineLog.getFilter();
            if (!(before instanceof Quiet)) {
                engineLog.setFilter(new Quiet(before));
            }
        }
    }

    /** Drops the engine's log lines of a converting thread, and asks the filter before it of every other. */
    private record Quiet(Filter before) implements Filter {
        @Override
        public boolean isLoggable(java.util.logging.LogRecord record) {
            return !CONVERTING.get() && (before == null || before.isLoggable(record));
        }
    }

    // ---- the sections of the document ------------------------------------------------

    private void sections(StructuralNode node, Sec parent, List<Sec> into) {
        List<StructuralNode> blocks;
        try {
            blocks = node.getBlocks();
        } catch (RuntimeException notAContainer) {
            return;
        }
        if (blocks == null) {
            return;
        }
        for (StructuralNode block : blocks) {
            Cursor at = block.getSourceLocation();
            Path file = at == null || at.getFile() == null ? null : real(Path.of(at.getFile()));
            if (block instanceof Section section) {
                Sec sec = new Sec();
                sec.id = section.getId();
                sec.kind = section.getSectionName();
                sec.level = section.getLevel();
                sec.file = file;
                sec.line = at == null ? 0 : at.getLineNumber();
                sec.parent = parent;
                sec.topic = file != null && !file.equals(assembly) && !inTopic(parent);
                into.add(sec);
                sections(section, sec, sec.children);
            } else {
                if (file != null && mark(block, file, at.getLineNumber())) {
                    continue;
                }
                sections(block, parent, new ArrayList<>());
            }
        }
    }

    /** A file the engine names, as the file of {@link #work} it is. */
    private Path real(Path file) {
        try {
            return file.toRealPath();
        } catch (IOException notThere) {
            return file.toAbsolutePath().normalize();
        }
    }

    private static boolean inTopic(Sec sec) {
        return sec != null && (sec.topic || inTopic(sec.parent));
    }

    private static boolean hasTopic(Sec sec) {
        for (Sec child : sec.children) {
            if (child.topic || hasTopic(child)) {
                return true;
            }
        }
        return false;
    }

    // ---- the blocks Komet draws ----------------------------------------------------------

    /**
     * Notes a block the engine read that Komet draws, and gives it an id when it has none, so
     * the block is found again in the converted text.
     *
     * @return whether the block is one Komet draws
     */
    private boolean mark(StructuralNode block, Path file, int line) {
        String source = shown(file);
        String member = placed.entrySet().stream().filter(each -> each.getValue().equals(source)).map(Map.Entry::getKey).findFirst().orElse(null);
        if (member == null) {
            return false;
        }
        for (GuideSources.Drawn drawn : sources.drawn().apply(member)) {
            if (drawn.first() <= line && line <= drawn.last() && marked.values().stream().noneMatch(each -> each.drawn() == drawn)) {
                boolean own = block.getId() != null && !block.getId().isBlank();
                String id = own ? block.getId() : DRAWN_ID + (marked.size() + 1);
                if (!own) {
                    block.setId(id);
                }
                // The engine numbers a picture and no drawn block. Komet numbers both, and the author has
                // read Komet's numbers, so the caption and each reference to it are written with Komet's.
                String label = drawn.label().isEmpty() ? "" : drawn.label() + ". ";
                String engines = block.getCaption() == null ? "" : block.getCaption();
                if (!engines.equals(label)) {
                    block.setCaption(label);
                }
                marked.put(id, new Marked(drawn, source, own));
                return true;
            }
        }
        return false;
    }

    /**
     * Writes each drawn block as picture files, and the block on its page as those pictures: a
     * picture from a file is copied, and a figure Komet draws from the block's text is written
     * as an SVG file. Where each picture is from is a line of {@value #PICTURES}.
     */
    private void drawn() throws IOException {
        Map<Path, String> copied = new HashMap<>();
        for (Map.Entry<String, Marked> each : marked.entrySet()) {
            Element block = byId.get(each.getKey());
            Marked mark = each.getValue();
            GuideSources.Drawn drawn = mark.drawn();
            if (block == null) {
                messages.add(mark.source() + ":" + drawn.first() + ": the " + drawn.kind() + " is not in the converted text; it is written as the engine wrote it");
                continue;
            }
            if (!mark.ownId()) {
                block.removeAttribute("id");
            }
            String stem = fileName(mark.source()).replaceFirst("\\.[A-Za-z0-9]+$", "").replaceAll("[^A-Za-z0-9.-]", "-");
            if (drawn.picture() != null) {
                Element image = GuideXhtml.elements(block).stream().filter(element -> GuideXhtml.name(element).equals("img")).findFirst().orElse(null);
                if (image == null || !Files.isRegularFile(drawn.picture())) {
                    messages.add(mark.source() + ":" + drawn.first() + ": the picture " + drawn.picture().getFileName() + " could not be read; the page names it as the document does");
                    continue;
                }
                String name = copied.get(drawn.picture());
                if (name == null) {
                    name = pictureName(drawn.picture().getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "-"));
                    copied.put(drawn.picture(), name);
                    files.put("input/images/" + name, Files.readAllBytes(drawn.picture()));
                    pictures++;
                }
                image.setAttribute("src", name);
                pictureSources.append(name).append('\t').append(DOCUMENTS).append(mark.source()).append('\t').append(drawn.first()).append('\t')
                        .append(drawn.last()).append('\t').append(drawn.kind()).append('\n');
                continue;
            }
            if (drawn.figures().isEmpty()) {
                if (drawn.kind().equals(PICTURE)) {
                    messages.add(mark.source() + ":" + drawn.first() + ": the file of the picture was not found; the page names it as the document does");
                }
                // a block Komet numbers and shows as its text is written as the engine wrote it, with Komet's label
                continue;
            }
            // The block becomes a picture as the engine writes one: the pictures, then the title beneath them.
            Element title = null;
            for (Node child : GuideXhtml.children(block)) {
                if (title == null && child instanceof Element element && GuideXhtml.hasClass(element, "title")) {
                    title = element;
                }
                block.removeChild(child);
            }
            String label = drawn.label().isEmpty() ? "" : drawn.label() + ". ";
            String words = title == null ? "" : GuideXhtml.text(title).strip();
            words = words.startsWith(label) ? words.substring(label.length()) : words;
            block.setAttribute("class", "imageblock");
            for (int i = 0; i < drawn.figures().size(); i++) {
                String name = pictureName(stem + "-line-" + drawn.first() + (drawn.figures().size() == 1 ? "" : "-" + (i + 1)) + ".svg");
                files.put("input/images/" + name, bytes(DecisionFigureSvg.write(drawn.figures().get(i))));
                pictures++;
                Element image = GuideXhtml.element(dom, "img");
                image.setAttribute("src", name);
                image.setAttribute("alt", words.isEmpty() ? said(drawn.figures().get(i), drawn.kind()) : words);
                image.setAttribute("style", "max-width: 100%");
                Element content = GuideXhtml.element(dom, "div");
                content.setAttribute("class", "content");
                content.appendChild(image);
                block.appendChild(content);
                pictureSources.append(name).append('\t').append(DOCUMENTS).append(mark.source()).append('\t').append(drawn.first()).append('\t')
                        .append(drawn.last()).append('\t').append(drawn.kind()).append('\n');
            }
            if (title != null) {
                block.appendChild(title);
            }
        }
    }

    /**
     * The words of a figure with no caption, for a reader who cannot see it: its text in the order
     * it is drawn, as an ANF statement's topic and result. A figure with no text is named by its kind.
     */
    private static String said(DecisionFigure figure, String kind) {
        StringBuilder words = new StringBuilder();
        for (DecisionFigure.Mark mark : figure.marks()) {
            if (mark instanceof DecisionFigure.Text text && !text.text().isBlank()) {
                words.append(words.isEmpty() ? "" : " ").append(text.text().strip());
            }
        }
        return words.isEmpty() ? kind : kind + ": " + words;
    }

    /** A name for a picture file that no other picture of the guide has. */
    private String pictureName(String wanted) {
        String name = wanted;
        int dot = wanted.lastIndexOf('.');
        for (int n = 2; files.containsKey("input/images/" + name); n++) {
            name = dot < 0 ? wanted + "-" + n : wanted.substring(0, dot) + "-" + n + wanted.substring(dot);
        }
        return name;
    }

    // ---- the pages -------------------------------------------------------------------

    private Page page(Sec sec) {
        Element div = sectionOf(sec);
        Element heading = byId.get(sec.id);
        Page page = new Page();
        page.sec = sec;
        page.title = GuideXhtml.text(heading);
        page.name = name(sec.id);
        page.content = GuideXhtml.element(dom, "div");
        Map<Element, Sec> own = new IdentityHashMap<>();
        if (!sec.topic) {
            for (Sec child : sec.children) {
                if (child.topic || hasTopic(child)) {
                    own.put(sectionOf(child), child);
                }
            }
        }
        for (Node node : body(div, heading)) {
            Sec child = node instanceof Element element ? own.get(element) : null;
            if (child != null) {
                page.children.add(page(child));
            } else {
                page.content.appendChild(node);
            }
        }
        // The template writes the title of the page as a second-level heading, so the
        // first heading inside a page is third-level.
        shift(page.content, 1 - sec.level);
        assign(sec, page);
        return page;
    }

    /** The {@code div} the engine wrote for a section: the parent of its heading. */
    private Element sectionOf(Sec sec) {
        Element heading = sec.id == null ? null : byId.get(sec.id);
        if (heading == null || !GuideXhtml.name(heading).matches("h[1-6]")) {
            throw new GuideNotDone(shown(sec.file) + ":" + sec.line + ": the section has no heading with an id in the converted text"
                    + (sec.id == null ? "" : " (" + sec.id + ")") + ".");
        }
        return (Element) heading.getParentNode();
    }

    /** The nodes of a section after its heading; the engine wraps those of a chapter in a body. */
    private static List<Node> body(Element div, Element heading) {
        for (Node child : GuideXhtml.children(div)) {
            if (child instanceof Element element && GuideXhtml.hasClass(element, "sectionbody")) {
                return GuideXhtml.children(element);
            }
        }
        List<Node> after = new ArrayList<>();
        for (Node node = heading == null ? div.getFirstChild() : heading.getNextSibling(); node != null; node = node.getNextSibling()) {
            after.add(node);
        }
        return after;
    }

    private String name(String id) {
        String base = id.replaceAll("^_+", "").replace('_', '-').replaceAll("[^A-Za-z0-9.-]", "-");
        if (base.isEmpty()) {
            base = "page";
        }
        String name = base;
        for (int n = 2; !names.add(name); n++) {
            name = base + "-" + n;
        }
        return name;
    }

    private void assign(Sec sec, Page page) {
        sec.page = page;
        for (Sec child : sec.children) {
            if (child.page == null) {
                assign(child, page);
            }
        }
    }

    private static void flatten(List<Page> pages, List<Page> into) {
        for (Page page : pages) {
            into.add(page);
            flatten(page.children, into);
        }
    }

    private void shift(Element root, int by) {
        if (by == 0) {
            return;
        }
        for (Element element : GuideXhtml.elements(root)) {
            String name = GuideXhtml.name(element);
            if (name.matches("h[1-6]")) {
                int level = name.charAt(1) - '0' + by;
                if (level < 3 || level > 6) {
                    messages.add("a heading is at a level a page does not have: \"" + GuideXhtml.text(element) + "\"");
                    level = Math.max(3, Math.min(6, level));
                }
                dom.renameNode(element, GuideXhtml.NS, "h" + level);
            }
        }
    }

    private Element list(List<Page> pages) {
        Element list = GuideXhtml.element(dom, "ul");
        for (Page page : pages) {
            Element item = GuideXhtml.element(dom, "li");
            Element link = GuideXhtml.element(dom, "a", page.title);
            link.setAttribute("href", page.name + ".html");
            item.appendChild(link);
            if (!page.children.isEmpty()) {
                item.appendChild(list(page.children));
            }
            list.appendChild(item);
        }
        return list;
    }

    /** Writes each cross reference as a link to the page of its target. */
    private void links(List<Page> all) throws IOException {
        Map<String, Page> pageOf = new HashMap<>();
        Map<String, Page> where = new HashMap<>();
        for (Page page : all) {
            if (page.sec != null) {
                pageOf.put(page.sec.id, page);
            }
            for (Element element : GuideXhtml.elements(page.content)) {
                if (element.hasAttribute("id")) {
                    where.putIfAbsent(element.getAttribute("id"), page);
                }
            }
        }
        for (Page page : all) {
            for (Element link : GuideXhtml.elements(page.content)) {
                String href = link.getAttribute("href");
                if (!GuideXhtml.name(link).equals("a") || !href.startsWith("#")) {
                    continue;
                }
                String target = href.substring(1);
                if (pageOf.containsKey(target)) {
                    link.setAttribute("href", pageOf.get(target).name + ".html");
                } else if (where.containsKey(target)) {
                    if (where.get(target) != page) {
                        link.setAttribute("href", where.get(target).name + ".html#" + target);
                    }
                } else {
                    messages.add(lineOf(page, target) + "a cross reference to \"" + target
                            + "\", which is not in this document; its words are written with no link");
                    Node parent = link.getParentNode();
                    for (Node child : GuideXhtml.children(link)) {
                        parent.insertBefore(child, link);
                    }
                    parent.removeChild(link);
                }
            }
        }
    }

    /** The place in the page's source where a cross reference to the target is written. */
    private String lineOf(Page page, String target) throws IOException {
        Path file = page.sec == null || page.sec.file == null ? assembly : page.sec.file;
        List<String> lines = Files.readAllLines(file);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.contains("xref:" + target + "[") || line.contains("xref:" + target + ".adoc")
                    || line.contains("<<" + target + ">>") || line.contains("<<" + target + ",")) {
                return shown(file) + ":" + (i + 1) + ": ";
            }
        }
        return shown(file) + ": ";
    }

    /**
     * Turns the engine's marks into the marks the guide's template draws.
     *
     * <p>The template reads a page as a flat run: each heading is a child of the page, and
     * the named anchor before it is the address of its section. From those it numbers the
     * sections and writes the list of contents at the top of the page. So the engine's
     * {@code div} around each section is taken away, and the id of each heading moves to
     * an anchor before it. A table gets the template's grid, a note becomes a block quote,
     * and a title of a block becomes a paragraph in bold, because the template has no rule
     * for the engine's own.
     *
     * <p>The engine also puts the body of a listing, a picture, an example and a sidebar in a
     * {@code div} of class {@code content}. The publisher's own style sheet, {@code fhir.css},
     * sets every {@code div.content} 180 pixels in from the left, behind a rule, for a page of
     * its own. So that {@code div} is taken away too, and what it contains stays in its place.
     */
    private void forTemplate(Page page) {
        Element root = page.content;
        for (Element element : GuideXhtml.elements(root)) {
            if (element != root && GuideXhtml.name(element).equals("div")
                    && element.getAttribute("class").matches("sect[0-9]|sectionbody|content")) {
                Node parent = element.getParentNode();
                for (Node child : GuideXhtml.children(element)) {
                    parent.insertBefore(child, element);
                }
                parent.removeChild(element);
            }
        }
        Set<String> anchors = new HashSet<>();
        for (Element element : GuideXhtml.elements(root)) {
            if (element.hasAttribute("id")) {
                anchors.add(element.getAttribute("id"));
            }
        }
        for (Element element : GuideXhtml.elements(root)) {
            String name = GuideXhtml.name(element);
            if (name.matches("h[3-6]")) {
                if (element.getParentNode() != root) {
                    messages.add(page.name + ": the heading \"" + GuideXhtml.text(element)
                            + "\" is inside a block; the template numbers only a heading that stands alone");
                }
                String id = element.getAttribute("id");
                if (id.isEmpty()) {
                    String base = GuideXhtml.text(element).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
                    id = base.isEmpty() ? "section" : base;
                    for (int n = 2; !anchors.add(id); n++) {
                        id = base + "-" + n;
                    }
                }
                element.removeAttribute("id");
                Element anchor = GuideXhtml.element(dom, "a");
                anchor.setAttribute("name", id);
                element.getParentNode().insertBefore(anchor, element);
            } else if (name.equals("table") && GuideXhtml.hasClass(element, "tableblock")) {
                GuideXhtml.addClass(element, "grid");
            } else if (name.equals("div") && GuideXhtml.hasClass(element, "admonitionblock")) {
                note(element);
            } else if (name.equals("div") && GuideXhtml.hasClass(element, "title")) {
                Element bold = GuideXhtml.element(dom, "b");
                for (Node child : GuideXhtml.children(element)) {
                    bold.appendChild(child);
                }
                Element paragraph = GuideXhtml.element(dom, "p");
                paragraph.appendChild(bold);
                element.getParentNode().replaceChild(paragraph, element);
            }
        }
    }

    /**
     * The page of the tables HL7 asks every guide to show: its statements of intellectual
     * property, what it depends on, and how it stands across versions of FHIR. The publisher
     * writes each table; the page only names where they go.
     */
    private Page details() {
        Page page = new Page();
        page.name = name("guide-details");
        page.title = facts.get("details-title", "Guide Details");
        page.fromFacts = true;
        page.content = GuideXhtml.element(dom, "div");
        String[][] parts = {
                {"Intellectual Property", "ip-statements.xhtml"},
                {"Dependencies", "dependency-table.xhtml"},
                {"Cross-Version Analysis", "cross-version-analysis.xhtml"},
                {"Global Profiles", "globals-table.xhtml"}};
        for (String[] part : parts) {
            page.content.appendChild(GuideXhtml.element(dom, "h3", part[0]));
            page.content.appendChild(dom.createTextNode("\n{% include " + part[1] + " %}\n"));
        }
        return page;
    }

    /** The engine writes a note as a table of a label and a text; the guide gets a block quote. */
    private void note(Element block) {
        Element label = null;
        Element content = null;
        for (Element element : GuideXhtml.elements(block)) {
            if (GuideXhtml.name(element).equals("td") && GuideXhtml.hasClass(element, "icon")) {
                label = element;
            } else if (GuideXhtml.name(element).equals("td") && GuideXhtml.hasClass(element, "content")) {
                content = element;
            }
        }
        if (label == null || content == null) {
            return;
        }
        Element quote = GuideXhtml.element(dom, "blockquote");
        Element first = GuideXhtml.element(dom, "p");
        first.appendChild(GuideXhtml.element(dom, "b", GuideXhtml.text(label) + "."));
        quote.appendChild(first);
        boolean inline = true;
        for (Node child : GuideXhtml.children(content)) {
            if (child instanceof Element element && Set.of("div", "p", "ul", "ol", "table", "pre", "dl").contains(GuideXhtml.name(element))) {
                inline = false;
            }
            if (inline) {
                if (child.getNodeType() == Node.TEXT_NODE && first.getChildNodes().getLength() == 1) {
                    child.setNodeValue(" " + child.getNodeValue().stripLeading());
                }
                first.appendChild(child);
            } else {
                quote.appendChild(child);
            }
        }
        block.getParentNode().replaceChild(quote, block);
    }

    /** The page as a file; text that Jekyll would read as its own commands is marked as text. */
    private String written(Page page) {
        String text = GuideXhtml.write(page.content);
        if (!page.fromFacts && (text.contains("{{") || text.contains("{%"))) {
            if (text.contains("endraw")) {
                messages.add(page.name + ": the text has both braces that Jekyll reads as a command and the word endraw; check the page");
            }
            page.content.insertBefore(dom.createTextNode("{% raw %}"), page.content.getFirstChild());
            page.content.appendChild(dom.createTextNode("{% endraw %}"));
            text = GuideXhtml.write(page.content);
        }
        return text;
    }

    // ---- the other files of the guide -------------------------------------------------

    private String menu(List<Page> pages, Page details) {
        Map<String, List<Page>> groups = new LinkedHashMap<>();
        for (Page page : pages) {
            String group = page.sec.kind.equals("appendix") ? facts.get("menu-appendices", "Appendices") : facts.get("menu-main", "Specification");
            groups.computeIfAbsent(group, key -> new ArrayList<>()).add(page);
        }
        StringBuilder out = new StringBuilder("<ul xmlns=\"" + GuideXhtml.NS + "\" class=\"nav navbar-nav\">\n");
        out.append("  <li><a href=\"index.html\">").append(xml(facts.get("home-title", "Home"))).append("</a></li>\n");
        for (Map.Entry<String, List<Page>> group : groups.entrySet()) {
            out.append("  <li class=\"dropdown\">\n");
            // The template refuses "#" here, and the publisher's check of links refuses a page
            // that does not exist. HL7's own PIQI guide names a real page; so does this.
            out.append("    <a data-toggle=\"dropdown\" href=\"toc.html\" class=\"dropdown-toggle\">").append(xml(group.getKey())).append("<b class=\"caret\"></b></a>\n");
            out.append("    <ul class=\"dropdown-menu\">\n");
            for (Page page : group.getValue()) {
                out.append("      <li><a href=\"").append(page.name).append(".html\">").append(xml(page.title)).append("</a></li>\n");
            }
            out.append("    </ul>\n  </li>\n");
        }
        out.append("  <li><a href=\"toc.html\">Table of Contents</a></li>\n");
        out.append("  <li><a href=\"").append(details.name).append(".html\">").append(xml(details.title)).append("</a></li>\n</ul>\n");
        return out.toString();
    }

    /**
     * The request that HL7's staff check before a publication. A first publication also
     * states the title, the place of the continuous build, a category, an introduction,
     * and the country and authority of its entry in the registry of guides.
     */
    private Map<String, Object> request(String title) {
        boolean first = facts.get("publication-first", "false").equals("true");
        return GuideJson.object(
                "package-id", facts.get("package-id"),
                "version", facts.get("version"),
                "path", facts.get("publication-path"),
                "mode", facts.get("publication-mode", "working"),
                "status", facts.get("publication-status"),
                "sequence", facts.get("publication-sequence"),
                "desc", facts.get("publication-desc"),
                "first", first ? Boolean.TRUE : null,
                "title", first ? title : null,
                "ci-build", first ? facts.get("publication-ci-build") : null,
                "category", first ? facts.get("publication-category") : null,
                "introduction", first ? facts.get("publication-introduction") : null,
                // Publisher 3.0.11 also asks a first publication for its entry in the registry of guides.
                "registry-description", first ? facts.get("registry-description", facts.get("description")) : null,
                "registry-country", first ? facts.get("registry-country") : null,
                "registry-authority", first ? facts.get("registry-authority") : null);
    }

    private Map<String, Object> resource(String id, String title, Page home, List<Page> pages) {
        String tools = "http://hl7.org/fhir/tools/StructureDefinition/";
        String core = "http://hl7.org/fhir/StructureDefinition/";
        List<Object> extensions = new ArrayList<>();
        extensions.add(GuideJson.object("url", core + "structuredefinition-standards-status", "valueCode", facts.get("standards-status")));
        extensions.add(GuideJson.object("url", core + "structuredefinition-wg", "valueCode", facts.get("work-group")));
        List<Object> parameters = new ArrayList<>();
        for (String[] parameter : new String[][] {
                {"copyrightyear", facts.get("copyright-year")},
                {"releaselabel", facts.get("release-label")},
                {"jira-code", facts.get("jira-code", null)},
                {"usage-stats-opt-out", facts.get("usage-stats-opt-out", null)}}) {
            if (parameter[1] != null) {
                parameters.add(GuideJson.object(
                        "extension", List.of(
                                GuideJson.object("url", "code", "valueCode", parameter[0]),
                                GuideJson.object("url", "value", "valueString", parameter[1])),
                        "url", tools + "ig-parameter"));
            }
        }
        List<Object> telecom = new ArrayList<>();
        telecom.add(GuideJson.object("system", "url", "value", facts.get("publisher-url")));
        if (facts.get("publisher-email", null) != null) {
            telecom.add(GuideJson.object("system", "email", "value", facts.get("publisher-email")));
        }
        // FHIR R4 names the file of a page once, as nameUrl. R5 names it twice: the file it is
        // written from and the file it is published as. HL7's template finds the page by the first.
        boolean r4 = facts.get("fhir-version").startsWith("4");
        List<Object> tree = new ArrayList<>();
        tree.add(node(home, r4));
        for (Page page : pages) {
            tree.add(node(page, r4));
        }
        Map<String, Object> root = file("toc.html", r4);
        root.putAll(GuideJson.object("title", "Table of Contents", "generation", "html", "page", tree));
        return GuideJson.object(
                "resourceType", "ImplementationGuide",
                "id", id,
                "extension", extensions,
                "url", facts.get("canonical") + "/ImplementationGuide/" + id,
                "version", facts.get("version"),
                "name", facts.get("name"),
                "title", facts.get("title", title),
                "status", facts.get("status"),
                "publisher", facts.get("publisher"),
                "contact", List.of(GuideJson.object("name", facts.get("publisher"), "telecom", telecom)),
                "description", facts.get("description", title),
                "jurisdiction", facts.get("jurisdiction", null) == null ? null : List.of(GuideJson.object("coding", List.of(GuideJson.object(
                        "system", "http://unstats.un.org/unsd/methods/m49/m49.htm",
                        "code", facts.get("jurisdiction"))))),
                "packageId", facts.get("package-id"),
                "license", facts.get("license", "CC0-1.0"),
                "fhirVersion", List.of(facts.get("fhir-version")),
                "definition", GuideJson.object(
                        "extension", parameters,
                        "page", root));
    }

    private static Map<String, Object> node(Page page, boolean r4) {
        List<Object> children = new ArrayList<>();
        for (Page child : page.children) {
            children.add(node(child, r4));
        }
        Map<String, Object> node = file(page.name + ".html", r4);
        node.putAll(GuideJson.object("title", page.title, "generation", "html", "page", children.isEmpty() ? null : children));
        return node;
    }

    private static Map<String, Object> file(String name, boolean r4) {
        return r4 ? GuideJson.object("nameUrl", name) : GuideJson.object("sourceUrl", name, "name", name);
    }

    /** One line for each section: the page and anchor it is on, and the line of the source it is from. */
    private void places(List<Sec> secs, StringBuilder out) {
        for (Sec sec : secs) {
            if (sec.page != null && sec.file != null && sec.file.startsWith(work)) {
                out.append(sec.page.name).append(".html\t").append(sec.page.sec == sec ? "" : sec.id).append('\t')
                        .append(DOCUMENTS).append(shown(sec.file)).append('\t').append(sec.line).append('\n');
            }
            places(sec.children, out);
        }
    }

    /** A file of {@link #work} by its path under {@code ike-documents}; any other file by its own path. */
    private String shown(Path source) {
        if (source == null) {
            return "the document";
        }
        Path file = real(source);
        return file.startsWith(work) ? work.relativize(file).toString().replace('\\', '/') : source.toString();
    }

    // ---- writing, with no silent overwrite ----------------------------------------------

    /**
     * Writes the files, unless one of them was changed since an export wrote it: then nothing is
     * written. A file the last export wrote that this one does not is removed when it is as that
     * export left it.
     */
    private void write(Path folder) throws IOException {
        Map<String, String> wrote = new HashMap<>();
        Path manifest = folder.resolve(MANIFEST);
        if (Files.exists(manifest)) {
            for (String line : Files.readAllLines(manifest)) {
                int tab = line.indexOf('\t');
                if (tab > 0) {
                    wrote.put(line.substring(tab + 1), line.substring(0, tab));
                }
            }
        }
        List<String> refused = new ArrayList<>();
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Path target = folder.resolve(file.getKey());
            if (Files.exists(target)) {
                String now = sha256(Files.readAllBytes(target));
                if (!now.equals(sha256(file.getValue())) && !now.equals(wrote.get(file.getKey()))) {
                    refused.add(file.getKey() + (wrote.containsKey(file.getKey())
                            ? ": changed since Komet wrote it" : ": not written by Komet"));
                }
            }
        }
        List<String> gone = new ArrayList<>();
        for (Map.Entry<String, String> old : wrote.entrySet()) {
            Path target = folder.resolve(old.getKey());
            if (!files.containsKey(old.getKey()) && Files.exists(target)) {
                if (sha256(Files.readAllBytes(target)).equals(old.getValue())) {
                    gone.add(old.getKey());
                } else {
                    refused.add(old.getKey() + ": no longer part of the guide, and changed since Komet wrote it");
                }
            }
        }
        if (!refused.isEmpty()) {
            List<String> list = new ArrayList<>(refused);
            list.add("Komet replaces a file of the guide only as it last wrote it. Move a change into the IKE Document."
                    + " To have Komet write a file again, delete the file and export again.");
            throw new GuideNotDone("Nothing was written: " + refused.size() + (refused.size() == 1 ? " file of the guide has" : " files of the guide have")
                    + " changes that Komet did not make.", list);
        }
        StringBuilder list = new StringBuilder();
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Path target = folder.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.write(target, file.getValue());
            list.append(sha256(file.getValue())).append('\t').append(file.getKey()).append('\n');
        }
        for (String each : gone) {
            Files.delete(folder.resolve(each));
        }
        Files.createDirectories(manifest.getParent());
        Files.writeString(manifest, list.toString());
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException noSha256) {
            throw new IllegalStateException(noSha256);
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String xml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** A title as plain text: the engine gives it with its marks and its numbered characters. */
    private static String plain(String title) {
        String text = title.replaceAll("<[^>]+>", "");
        Matcher matcher = Pattern.compile("&#(\\d+);").matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(Character.toString(Integer.parseInt(matcher.group(1)))));
        }
        matcher.appendTail(out);
        return out.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
    }
}
