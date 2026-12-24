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

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * The facts of an HL7 guide that the IKE Document does not state: the name of its package, its
 * address, its version, the work group that sponsors it. They are a file of the guide's folder,
 * {@value #FILE}, which a person writes. The first export of a document into a folder starts the
 * file with names for a trial, and no export replaces it.
 *
 * <p>A file may name another with {@code extends}. The facts of that file stand wherever this
 * file states none of its own, so a guide for a trial can be the guide for HL7 with another
 * name of its package.
 */
public final class GuideFacts {

    /** The file of the facts, in the guide's folder. */
    public static final String FILE = "ike-documents/guide-facts.properties";

    /**
     * The words in the name of a package for which HL7's publisher sends its usage statistics
     * whatever the guide asks: read in publisher 3.0.11, {@code PublisherIGLoader}.
     */
    static final List<String> NAMES_THAT_SEND = List.of("hl7.", "argonaut.", "ihe.");

    private final Properties properties = new Properties();
    private final Path file;

    private GuideFacts(Path file) {
        this.file = file;
    }

    /**
     * Reads the facts of a guide's folder.
     *
     * @param folder the guide's folder
     * @return the facts
     * @throws GuideNotDone when the folder has no file of facts, or the file cannot be read
     */
    public static GuideFacts of(Path folder) {
        Path file = folder.resolve(FILE).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new GuideNotDone("The guide's folder has no file of facts, " + FILE + ". Export the document into the folder first.");
        }
        GuideFacts facts = new GuideFacts(file);
        List<Path> chain = new ArrayList<>();
        try {
            for (Path next = file; next != null; ) {
                if (chain.contains(next)) {
                    throw new GuideNotDone("The facts of the guide cannot be read: " + next + " extends itself.");
                }
                chain.addFirst(next);
                Properties one = read(next);
                String parent = one.getProperty("extends");
                next = parent == null || parent.isBlank() ? null : next.getParent().resolve(parent.strip()).normalize();
            }
            for (Path one : chain) {
                facts.properties.putAll(read(one));
            }
        } catch (IOException unreadable) {
            throw new GuideNotDone("The facts of the guide cannot be read: " + unreadable.getMessage());
        }
        return facts;
    }

    private static Properties read(Path file) throws IOException {
        Properties one = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            one.load(reader);
        }
        return one;
    }

    /**
     * Starts the file of facts of a folder that has none, with names for a trial. The names that
     * HL7 gives are stand-ins, and the file says which. A folder that has the file is left as it is.
     *
     * @param folder   the guide's folder
     * @param title    the title of the document
     * @param fileName the name of the document's file, from which the guide's short name is made
     * @return whether the file was started
     * @throws IOException when the file cannot be written
     */
    public static boolean start(Path folder, String title, String fileName) throws IOException {
        Path file = folder.resolve(FILE);
        if (Files.exists(file)) {
            return false;
        }
        String code = code(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                # The facts of this HL7 guide that the IKE Document does not state.
                #
                # Komet started this file once, with names for a trial, and does not replace it.
                # Change a value here, then export the document again.
                #
                # HL7 gives four of these when it approves a project: the name of the package,
                # the address, the code for Jira, and the work group that sponsors the guide.
                # Until then each of the four below is a stand-in.

                # The guide. HL7 names a cross-product guide hl7.xprod.uv.<code>.
                # A trial runs under a name outside HL7's, because HL7's publisher sends counts
                # of what a guide uses to a server of FHIR's for every package of HL7's names.
                package-id = local.xprod.uv.%1$s
                # HL7's template stops unless the id of the guide's resource starts with "hl7.".
                resource-id = hl7.xprod.uv.%1$s
                canonical = http://hl7.org/xprod/ig/uv/%1$s
                name = %2$s
                description = %3$s
                version = 0.1.0
                status = draft
                standards-status = draft
                release-label = ci-build
                copyright-year = %4$s+
                # A guide of text alone is built on FHIR R5. FHIR R4 requires a guide to list a resource.
                fhir-version = 5.0.0
                jira-code = %1$s

                # A trial asks HL7's publisher not to send its counts.
                usage-stats-opt-out = true

                # The sponsor: the code of an HL7 work group, and how HL7 writes a publisher.
                work-group = fhir
                publisher = HL7 International / FHIR Infrastructure
                publisher-url = http://www.hl7.org/Special/committees/fiwg

                # HL7's template for a cross-product guide.
                template = https://github.com/HL7/ig-template-other
                """.formatted(code, name(code), escaped(title), Year.now().getValue()), StandardCharsets.UTF_8);
        return true;
    }

    /**
     * States one more fact in the file of facts of a folder, at its end, under a line that says
     * what the fact is. The export states so what it learns at its first run on a folder, and
     * replaces nothing a person wrote.
     *
     * @param folder  the guide's folder
     * @param key     the fact
     * @param value   its value
     * @param comment what the fact is, in a sentence for a person who reads the file
     * @throws IOException when the file cannot be written
     */
    static void state(Path folder, String key, String value, String comment) throws IOException {
        Path file = folder.resolve(FILE);
        String before = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(file, before + (before.isEmpty() || before.endsWith("\n") ? "" : "\n") + "\n# " + comment + "\n"
                + key + " = " + escaped(value) + "\n", StandardCharsets.UTF_8);
    }

    /** A file's name as the short name of a guide: lower-case letters, digits and hyphens. */
    static String code(String fileName) {
        String stem = fileName.replaceFirst("^.*/", "").replaceFirst("\\.[A-Za-z0-9]+$", "");
        String code = stem.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return code.isEmpty() ? "guide" : code;
    }

    /** A short name as FHIR writes the name of a resource: words run together, each with a capital. */
    private static String name(String code) {
        StringBuilder out = new StringBuilder();
        for (String word : code.split("-")) {
            if (!word.isEmpty()) {
                out.append(Character.toUpperCase(word.charAt(0))).append(word, 1, word.length());
            }
        }
        return Character.isLetter(out.charAt(0)) ? out.toString() : "Guide" + out;
    }

    /** A value as a properties file writes it. */
    private static String escaped(String value) {
        return value.replace("\\", "\\\\").replace("\n", " ").strip();
    }

    /**
     * A fact the guide cannot be written without.
     *
     * @param key the fact
     * @return its value
     * @throws GuideNotDone when the file states none
     */
    public String get(String key) {
        String value = get(key, null);
        if (value == null) {
            throw new GuideNotDone("The facts of the guide have no value for " + key + ". They are in " + file + ".");
        }
        return value;
    }

    /**
     * A fact the guide can be written without.
     *
     * @param key       the fact
     * @param otherwise what stands when the file states none
     * @return its value, or {@code otherwise}
     */
    public String get(String key, String otherwise) {
        String value = properties.getProperty(key);
        return value == null || value.isBlank() ? otherwise : value.strip();
    }

    /** @return the file the facts were read from */
    public Path file() {
        return file;
    }

    /**
     * Whether HL7's publisher sends its usage statistics for this guide whatever the guide asks:
     * it does for a package of one of HL7's names.
     *
     * @return whether the name of the package is one of those
     */
    public boolean sendsUsageStatistics() {
        String name = get("package-id", "");
        return NAMES_THAT_SEND.stream().anyMatch(name::contains);
    }
}
