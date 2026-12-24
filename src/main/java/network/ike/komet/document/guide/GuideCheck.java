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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Runs HL7's publisher on a guide's folder and reads what it reported
 * ({@code notes/plan-2026-12-23-hl7-ballots.adoc} in ike-dev, stage 2).
 *
 * <p>The publisher is HL7's own program, the one HL7's build runs on a guide. It names a fault by
 * the page it built and a line of that page. The author did not write that page. So each message
 * about a page is traced back: to the section of the IKE Document the line is in, and for a link
 * to the line that states it. The export left the map for that in
 * {@code ike-documents/page-sources.tsv}.
 *
 * <p>The publisher is not part of Komet. It is a program on the person's machine, in the folder
 * {@code hl7-publisher} of their home folder, with the Jekyll it writes pages through beside it.
 * It reads HL7's template and FHIR's packages from the network each time it runs.
 */
public final class GuideCheck {

    /** The system property that names the folder of HL7's publisher, when it is not {@code ~/hl7-publisher}. */
    public static final String HOME = "ike.hl7.publisher.home";

    /** The system property that names the publisher's jar, when it is not the newest in its folder. */
    public static final String JAR = "ike.hl7.publisher";

    /** The system property that names the {@code java} program the publisher runs on. */
    public static final String JAVA = "ike.hl7.java";

    /** The fact that lets a guide of one of HL7's names run, although the publisher then sends its counts. */
    static final String MAY_SEND = "send-usage-statistics";

    /** How long a run may take before it is stopped, in minutes. */
    private static final int MINUTES = 20;

    /** {@code en/page.html#/html/body/... at Line 107, column 6: text}, or {@code output/en/page.html: text}. */
    private static final Pattern ABOUT_A_PAGE = Pattern.compile(
            "^(?:output/)?((?:[a-z]{2}(?:-[A-Za-z]{2})?/)?)([^\\s#:/]+\\.html)(?:#\\S*)?(?: at Line (\\d+), column \\d+)?: (.*)$");

    private static final Pattern NAMED_ANCHOR = Pattern.compile("<a name=\"([^\"]+)\"");

    private static final Pattern QUOTED = Pattern.compile("'([^']+)'");

    /**
     * One line of the publisher's list of messages.
     *
     * @param level  {@code ERROR}, {@code WARNING} or {@code INFORMATION}
     * @param about  the file or the resource the publisher lists it under; empty when it names none
     * @param text   the message
     * @param source the place in the IKE Document the message is about, as a file and a line of the
     *               guide's {@code ike-documents}; empty when the message is about no page the export wrote
     */
    public record Message(String level, String about, String text, String source) { }

    /**
     * What one run of the publisher reported.
     *
     * @param folder       the guide's folder
     * @param packageName  the name of the guide's package, with its version
     * @param fhir         the version of FHIR the guide was built on
     * @param publisher    the version of the publisher
     * @param run          when it ran, as the publisher writes it
     * @param errors       how many errors it counted
     * @param warnings     how many warnings
     * @param information  how many messages of information
     * @param brokenLinks  how many links to nothing
     * @param messages     its errors and warnings, each with its place in the IKE Document
     * @param informations its messages of information, each kind once with how many there are
     * @param request      what the QA page says of the publication request, a line for each item it states
     * @param requestClear whether that row states no fault
     * @param silenced     how many messages the guide silences
     * @param unexplained  how many of those have no reason written above them
     */
    public record Found(Path folder, String packageName, String fhir, String publisher, String run, int errors, int warnings, int information,
                        int brokenLinks, List<Message> messages, Map<String, Integer> informations, String request, boolean requestClear,
                        int silenced, int unexplained) {

        /** Makes one; the lists are copied. */
        public Found {
            messages = List.copyOf(messages);
            informations = Collections.unmodifiableMap(new LinkedHashMap<>(informations));
        }

        /** @return whether the publisher counted no error and no broken link: the first condition of a pass */
        public boolean clean() {
            return errors == 0 && brokenLinks == 0;
        }

        /** @return whether the guide passes: clean, the publication request clear, and nothing silenced without a reason */
        public boolean passes() {
            return clean() && requestClear && unexplained == 0;
        }

        /** @return the counts in a sentence for the card's status line */
        public String sentence() {
            return "HL7's publisher " + publisher + " counted " + count(errors, "error") + ", " + count(warnings, "warning") + " and "
                    + count(brokenLinks, "broken link") + " in " + packageName + ". Each is in Warnings and Errors, with its line.";
        }

        /** @return the whole of the report, a line each, for Warnings and Errors */
        public List<String> summary() {
            List<String> lines = new ArrayList<>();
            lines.add("Guide: " + folder);
            lines.add("Package: " + packageName + ", FHIR " + fhir);
            lines.add("Publisher: " + publisher + ", run " + run);
            lines.add("Counts: " + count(errors, "error") + ", " + count(warnings, "warning") + ", " + information + " information, "
                    + count(brokenLinks, "broken link"));
            if (!informations.isEmpty()) {
                lines.add("Information:");
                informations.forEach((kind, times) -> lines.add("  " + times + " x " + kind));
            }
            lines.add("A guide passes on three conditions:");
            lines.add("  1. No errors and no broken links: " + (clean() ? "yes" : "no"));
            lines.add("     The publisher was " + publisher + ". Whether HL7's build uses that version today is for the reader to check.");
            lines.add("  2. The publication request is clear: " + (requestClear ? "yes" : "no"));
            if (request.isEmpty()) {
                lines.add("     The QA page has no row for it.");
            } else {
                request.lines().forEach(line -> lines.add("     " + line));
            }
            lines.add("  3. No message silenced without a reason: " + (unexplained == 0 ? "yes" : "no"));
            lines.add("     " + silenced + " silenced, " + unexplained + " of them with no reason written above it.");
            return lines;
        }

        private static String count(int number, String noun) {
            return number + " " + noun + (number == 1 ? "" : "s");
        }
    }

    /**
     * The programs a run needs.
     *
     * @param publisher the publisher's jar
     * @param java      the {@code java} program it runs on
     * @param gems      the folder of Jekyll's gems beside the publisher, or null when Jekyll is found by the path alone
     */
    public record Tools(Path publisher, Path java, Path gems) {

        /**
         * Finds the programs on this machine.
         *
         * @return them
         * @throws GuideNotDone when the publisher or a Java to run it on is not found, with where each is looked for
         */
        public static Tools find() {
            Path home = Path.of(System.getProperty(HOME, Optional.ofNullable(System.getenv("HL7_PUBLISHER_HOME"))
                    .orElse(System.getProperty("user.home") + File.separator + "hl7-publisher")));
            Path publisher = null;
            String named = System.getProperty(JAR);
            if (named != null && !named.isBlank()) {
                publisher = Path.of(named.strip());
            } else if (Files.isDirectory(home)) {
                try (Stream<Path> files = Files.list(home)) {
                    publisher = files.filter(file -> file.getFileName().toString().matches("publisher.*\\.jar"))
                            .max(Comparator.comparingLong((Path file) -> file.toFile().lastModified())).orElse(null);
                } catch (IOException unreadable) {
                    publisher = null;
                }
            }
            if (publisher == null || !Files.isRegularFile(publisher)) {
                throw new GuideNotDone("HL7's publisher is not on this machine. Komet looks for publisher.jar in " + home + ".",
                        List.of("The publisher is HL7's program, from the releases of HL7/fhir-ig-publisher on GitHub.",
                                "Put its jar in " + home + ", and the gems of Jekyll in " + home.resolve("gems") + "."));
            }
            Path gems = home.resolve("gems");
            return new Tools(publisher, whole(), Files.isDirectory(gems) ? gems : null);
        }

        /**
         * A whole JDK's {@code java}. Komet's own runtime is cut down to the modules Komet uses,
         * and the publisher uses others, so it does not run on that one.
         */
        private static Path whole() {
            List<String> homes = new ArrayList<>();
            String named = System.getProperty(JAVA);
            if (named != null && !named.isBlank() && Files.isExecutable(Path.of(named.strip()))) {
                return Path.of(named.strip());
            }
            Optional.ofNullable(System.getenv("JAVA_HOME")).ifPresent(homes::add);
            // The one path the fleet's machines keep the pinned JDK at.
            homes.add(System.getProperty("user.home") + "/Library/Java/JavaVirtualMachines/jdk-27.jdk/Contents/Home");
            if (Files.isExecutable(Path.of("/usr/libexec/java_home"))) {
                try {
                    Process asked = new ProcessBuilder("/usr/libexec/java_home").redirectErrorStream(true).start();
                    String answer = new String(asked.getInputStream().readAllBytes()).strip();
                    if (asked.waitFor(10, TimeUnit.SECONDS) && asked.exitValue() == 0 && !answer.isEmpty()) {
                        homes.add(answer.lines().findFirst().orElse(answer));
                    }
                } catch (IOException | InterruptedException notAnswered) {
                    if (notAnswered instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            String program = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
            for (String home : homes) {
                Path java = Path.of(home, "bin", program);
                if (Files.isExecutable(java) && Files.isDirectory(Path.of(home, "jmods"))) {
                    return java;
                }
            }
            for (String folder : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
                if (!folder.isBlank() && Files.isExecutable(Path.of(folder, program))) {
                    return Path.of(folder, program);
                }
            }
            throw new GuideNotDone("No Java was found to run HL7's publisher on. Komet's own Java has only the parts Komet uses.",
                    List.of("Install a JDK, or name its java program with the system property " + JAVA + "."));
        }
    }

    private GuideCheck() {
    }

    /**
     * Runs HL7's publisher on a guide's folder that an export wrote, and reads what it reported.
     * Call off the JavaFX thread: a run takes from twenty seconds to minutes.
     *
     * @param folder the guide's folder
     * @return what the publisher reported
     * @throws GuideNotDone when the publisher was not run, or did not finish, with the reason in words for the person
     */
    public static Found check(Path folder) {
        GuideFacts facts = GuideFacts.of(folder);
        refuseToSend(facts);
        Tools tools = Tools.find();
        Path log;
        int exit;
        try {
            log = Files.createTempFile("hl7-publisher-", ".log");
            ProcessBuilder run = new ProcessBuilder(tools.java().toString(), "-Xmx6g", "-jar", tools.publisher().toString(), "-ig", folder.toString());
            run.directory(folder.toFile());
            run.redirectErrorStream(true);
            run.redirectOutput(log.toFile());
            // Jekyll is a program of Ruby's. Komet started from the Dock has none of a shell's path.
            Map<String, String> environment = run.environment();
            List<String> path = new ArrayList<>();
            if (tools.gems() != null) {
                environment.put("GEM_HOME", tools.gems().toString());
                environment.put("GEM_PATH", tools.gems().toString());
                path.add(tools.gems().resolve("bin").toString());
            }
            path.add("/opt/homebrew/bin");
            path.add("/usr/local/bin");
            path.add(environment.getOrDefault("PATH", "/usr/bin:/bin"));
            environment.put("PATH", String.join(File.pathSeparator, path));
            // The run's own results are read, never those of a run before it.
            Files.deleteIfExists(folder.resolve("output/qa.json"));
            Files.deleteIfExists(folder.resolve("output/qa.txt"));
            Process process = run.start();
            if (!process.waitFor(MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new GuideNotDone("HL7's publisher was stopped after " + MINUTES + " minutes. Its log is " + log + ".");
            }
            exit = process.exitValue();
        } catch (IOException notRun) {
            throw new GuideNotDone("HL7's publisher could not be run: " + notRun.getMessage());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new GuideNotDone("The run of HL7's publisher was stopped.");
        }
        if (!Files.exists(folder.resolve("output/qa.json")) || !Files.exists(folder.resolve("output/qa.txt"))) {
            throw new GuideNotDone("HL7's publisher did not finish: it ended with " + exit + " and wrote no list of messages. Its log is " + log + ".",
                    tail(log, 12));
        }
        try {
            Found found = read(folder);
            Files.deleteIfExists(log);
            return found;
        } catch (IOException unreadable) {
            throw new GuideNotDone("What HL7's publisher reported could not be read: " + unreadable.getMessage());
        }
    }

    /**
     * Refuses a guide for which the publisher sends its usage statistics whatever the guide asks,
     * unless a fact of the guide says the person means it to.
     *
     * @param facts the guide's facts
     * @throws GuideNotDone for such a guide
     */
    static void refuseToSend(GuideFacts facts) {
        if (facts.sendsUsageStatistics() && !facts.get(MAY_SEND, "no").equalsIgnoreCase("yes")) {
            throw new GuideNotDone("HL7's publisher was not run: the guide is the package " + facts.get("package-id")
                    + ", and for a package of that name the publisher sends counts of what the guide uses to tx.fhir.org.",
                    List.of("A guide cannot ask the publisher not to send them for a name that contains one of these: " + String.join(" ", GuideFacts.NAMES_THAT_SEND),
                            "For a trial, give the guide a package-id outside those names, such as local.xprod.uv.<code>, in " + facts.file() + ".",
                            "To run the guide under this name all the same, add the line \"" + MAY_SEND + " = yes\" to that file."));
        }
    }

    private static List<String> tail(Path log, int lines) {
        try {
            List<String> all = Files.readAllLines(log);
            return all.subList(Math.max(0, all.size() - lines), all.size());
        } catch (IOException unreadable) {
            return List.of();
        }
    }

    /**
     * Reads what the publisher last reported on a guide's folder.
     *
     * @param folder the guide's folder
     * @return the report
     * @throws IOException  when a file of the report cannot be read
     * @throws GuideNotDone when the folder has no report
     */
    public static Found read(Path folder) throws IOException {
        Path output = folder.resolve("output");
        if (!Files.exists(output.resolve("qa.json")) || !Files.exists(output.resolve("qa.txt"))) {
            throw new GuideNotDone("HL7's publisher has not finished a run in " + folder + ".");
        }
        Map<?, ?> summary = (Map<?, ?>) GuideJson.read(Files.readString(output.resolve("qa.json")));
        List<String> text = Files.readAllLines(output.resolve("qa.txt"));
        List<Place> places = places(folder);
        String publisher = "";
        for (String line : text) {
            if (line.startsWith("IG Publisher Version:")) {
                publisher = line.substring(line.indexOf(':') + 1).strip();
            }
        }
        List<Message> messages = new ArrayList<>();
        Map<String, Integer> informations = new LinkedHashMap<>();
        for (String level : List.of("ERROR", "WARNING", "INFORMATION")) {
            for (Message message : messages(text)) {
                if (!message.level().equals(level)) {
                    continue;
                }
                if (level.equals("INFORMATION")) {
                    informations.merge(message.text().replaceAll("\\[\\d+\\]", "[n]"), 1, Integer::sum);
                } else {
                    messages.add(new Message(level, message.about(), message.text(), source(folder, message.text(), places)));
                }
            }
        }
        Path page = output.resolve("qa.html");
        String request = Files.exists(page) ? row(Files.readString(page), "Publication Request") : "";
        boolean requestClear = !request.isEmpty() && !request.contains("No publication") && !request.contains("must ")
                && !request.contains("not allowed") && !request.contains("wrong");
        int[] silenced = silenced(folder.resolve(GuideExport.SILENCED));
        return new Found(folder, summary.get("package-id") + " " + summary.get("ig-ver"), String.valueOf(summary.get("version")), publisher,
                String.valueOf(summary.get("dateISO8601")), number(summary.get("errs")), number(summary.get("warnings")), number(summary.get("hints")),
                number(summary.get("broken-links")), messages, informations, request, requestClear, silenced[0], silenced[1]);
    }

    // ---- the publisher's list --------------------------------------------------------

    private static List<Message> messages(List<String> text) {
        List<Message> out = new ArrayList<>();
        String about = "";
        for (String line : text) {
            if (line.startsWith("== ") && line.endsWith(" ==")) {
                about = line.substring(3, line.length() - 3).strip();
                if (about.equals("n/a")) {
                    about = "";
                }
                continue;
            }
            for (String level : List.of("ERROR", "WARNING", "INFORMATION")) {
                if (line.startsWith(level + ": ")) {
                    out.add(new Message(level, about, line.substring(level.length() + 2).strip(), ""));
                }
            }
        }
        return out;
    }

    /** The text of one row of the table at the top of the QA page. */
    private static String row(String html, String label) {
        int at = html.indexOf(label);
        if (at < 0) {
            return "";
        }
        // The publisher spells the next row's label so.
        int end = html.indexOf("Supressed Messages", at);
        String part = html.substring(at + label.length(), end < 0 ? Math.min(html.length(), at + 4000) : end);
        // The row is a table of its own: each of its rows is a line, a name and what the request states for it.
        part = part.replaceAll("(?i)</td>\\s*<td[^>]*>", ": ").replaceAll("(?i)</tr>|</table>", "\n");
        part = part.replaceAll("<[^>]+>", " ").replace("&quot;", "\"").replace("&amp;", "&").replace("&#39;", "'");
        List<String> lines = new ArrayList<>();
        for (String line : part.split("\n")) {
            String read = line.replaceAll("\\s+", " ").replaceFirst("^[\\s:]+", "").strip();
            if (!read.isEmpty()) {
                lines.add(read);
            }
        }
        return String.join("\n", lines);
    }

    /**
     * Counts the messages a guide silences, and those with no reason. HL7's file lists each
     * message on a line; a line that starts with # is a comment. A reason is a comment above the
     * message, with no blank line between.
     */
    private static int[] silenced(Path file) throws IOException {
        int count = 0;
        int bare = 0;
        if (Files.exists(file)) {
            boolean reason = false;
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("==")) {
                    reason = false;
                } else if (trimmed.startsWith("#")) {
                    reason = true;
                } else {
                    count++;
                    bare += reason ? 0 : 1;
                }
            }
        }
        return new int[] {count, bare};
    }

    // ---- from a built page back to the IKE Document ------------------------------------

    /** Where one page, or one section of a page, starts in the IKE Document. */
    private record Place(String page, String anchor, String source, int line) { }

    private static List<Place> places(Path folder) throws IOException {
        List<Place> out = new ArrayList<>();
        Path map = folder.resolve(GuideExport.PLACES);
        if (Files.exists(map)) {
            for (String line : Files.readAllLines(map)) {
                String[] cells = line.split("\t", -1);
                if (cells.length == 4 && !cells[0].equals("page")) {
                    out.add(new Place(cells[0], cells[1], cells[2], Integer.parseInt(cells[3])));
                }
            }
        }
        return out;
    }

    /**
     * The place in the IKE Document of a message about a built page, or empty when the message is
     * not about a page the export wrote.
     */
    private static String source(Path folder, String text, List<Place> places) throws IOException {
        Matcher about = ABOUT_A_PAGE.matcher(text);
        if (!about.matches()) {
            return "";
        }
        String page = about.group(2);
        Place place = null;
        for (Place candidate : places) {
            if (candidate.page().equals(page) && candidate.anchor().isEmpty()) {
                place = candidate;
            }
        }
        if (place == null) {
            return "";
        }
        boolean section = false;
        Path built = folder.resolve("output").resolve(about.group(1)).resolve(page);
        if (about.group(3) != null && Files.exists(built)) {
            // The last heading of the document above the line the publisher names.
            List<String> lines = Files.readAllLines(built);
            int upTo = Math.min(lines.size(), Integer.parseInt(about.group(3)));
            for (int i = 0; i < upTo; i++) {
                Matcher anchor = NAMED_ANCHOR.matcher(lines.get(i));
                while (anchor.find()) {
                    for (Place candidate : places) {
                        if (candidate.page().equals(page) && candidate.anchor().equals(anchor.group(1))) {
                            place = candidate;
                            section = true;
                        }
                    }
                }
            }
        }
        // A message about a link quotes its target. The line of the document that states it:
        Matcher quoted = QUOTED.matcher(about.group(4));
        Path source = folder.resolve(place.source());
        if (quoted.find() && Files.exists(source)) {
            int end = Integer.MAX_VALUE;
            for (Place candidate : places) {
                if (candidate.source().equals(place.source()) && candidate.line() > place.line()) {
                    end = Math.min(end, candidate.line());
                }
            }
            List<String> lines = Files.readAllLines(source);
            List<Integer> found = new ArrayList<>();
            for (int i = place.line() - 1; i < Math.min(lines.size(), end - 1); i++) {
                if (lines.get(i).contains(quoted.group(1))) {
                    found.add(i + 1);
                }
            }
            if (found.size() == 1) {
                return place.source() + ":" + found.getFirst();
            }
        }
        return place.source() + ":" + place.line() + (section ? ", in the section that starts at that line" : ", in the topic that starts at that line");
    }

    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
