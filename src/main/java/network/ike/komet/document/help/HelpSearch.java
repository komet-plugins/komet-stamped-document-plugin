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
package network.ike.komet.document.help;

import dev.ikm.komet.layout.help.KlHelpProvider;
import dev.ikm.komet.markdown.richtext.InlineDecorator;
import dev.ikm.komet.markdown.richtext.MarkdownRichTextRenderer;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import network.ike.komet.document.AsciiDocMarkdown;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Searches help books' topics by the words a person types: a topic matches when every word appears in its title
 * or text, case-insensitively, and topics whose title contains the words come first, then those that use them
 * most. A book is a few dozen topics, read whole, so the search keeps their text and scans it.
 *
 * <p>The help viewer searches its book with it, and the Komet Assistant searches every book with it, so both
 * find the same topics for the same words.
 */
public final class HelpSearch {

    /**
     * A topic as the search reads it.
     *
     * @param bookId  the identifier of the topic's book
     * @param topicId the topic's identifier within its book
     * @param title   its title
     * @param text    its text as read, without markup
     */
    public record Page(String bookId, String topicId, String title, String text) {
    }

    /**
     * A topic that matched.
     *
     * @param bookId  the identifier of the topic's book
     * @param topicId the topic's identifier within its book
     * @param title   its title
     * @param snippet the text around the first word's first use in it
     */
    public record Hit(String bookId, String topicId, String title, String snippet) {
    }

    private static final int SNIPPET_BEFORE = 40;
    private static final int SNIPPET_LENGTH = 140;

    /** The size the text is laid out at; reading it as text, any size reads the same. */
    private static final StyleAttributeMap BASE_STYLE = StyleAttributeMap.builder().setFontSize(13).build();

    private final List<Page> pages;

    /**
     * A search over the given topics.
     *
     * @param pages the topics, in the order a tie between them keeps
     */
    public HelpSearch(List<Page> pages) {
        this.pages = List.copyOf(pages);
    }

    /**
     * A search over every topic in the books' contents, in the books' order and then each book's, each topic
     * read as the help viewer shows it: its AsciiDoc as Markdown, laid out, as text. Laying the text out makes
     * no window, so any thread may call this.
     *
     * @param books the books
     * @return the search
     */
    public static HelpSearch of(List<KlHelpProvider> books) {
        List<Page> pages = new ArrayList<>();
        for (KlHelpProvider book : books) {
            for (KlHelpProvider.Entry entry : book.contents()) {
                Optional<String> source = book.source(entry.topicId());
                if (source.isEmpty()) {
                    continue;
                }
                List<RichParagraph> paragraphs = new ArrayList<>();
                List<String> plain = new ArrayList<>();
                // A renderer of its own for each topic: a renderer keeps the column widths of the tables it laid out.
                new MarkdownRichTextRenderer(13, InlineDecorator.PLAIN)
                        .render(AsciiDocMarkdown.markdown(source.get()), BASE_STYLE, paragraphs, plain);
                // The topic's title heads its text; a snippet that repeated it would say nothing.
                if (!plain.isEmpty() && plain.getFirst().strip().equals(entry.title())) {
                    plain.removeFirst();
                }
                pages.add(new Page(book.bookId(), entry.topicId(), entry.title(), String.join("\n", plain)));
            }
        }
        return new HelpSearch(pages);
    }

    /**
     * Finds the topics that use every word of a query.
     *
     * @param query the words, separated by spaces
     * @return the matching topics, best first; empty for a blank query
     */
    public List<Hit> find(String query) {
        String[] words = Arrays.stream(query.toLowerCase(Locale.ROOT).strip().split("\\s+"))
                .filter(word -> !word.isEmpty()).toArray(String[]::new);
        if (words.length == 0) {
            return List.of();
        }
        record Scored(Hit hit, int titleWords, int uses, int order) { }
        List<Scored> scored = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            Page page = pages.get(i);
            String title = page.title().toLowerCase(Locale.ROOT);
            String text = page.text().toLowerCase(Locale.ROOT);
            int titleWords = 0;
            int uses = 0;
            boolean all = true;
            for (String word : words) {
                boolean inTitle = title.contains(word);
                int count = count(text, word);
                if (!inTitle && count == 0) {
                    all = false;
                    break;
                }
                titleWords += inTitle ? 1 : 0;
                uses += count;
            }
            if (all) {
                scored.add(new Scored(new Hit(page.bookId(), page.topicId(), page.title(), snippet(page.text(), text, words[0])), titleWords, uses, i));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::titleWords).reversed()
                .thenComparing(Comparator.comparingInt(Scored::uses).reversed())
                .thenComparingInt(Scored::order));
        return scored.stream().map(Scored::hit).toList();
    }

    private static int count(String text, String word) {
        int count = 0;
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + word.length())) {
            count++;
        }
        return count;
    }

    private static String snippet(String text, String lower, String word) {
        String flat = text.replaceAll("\\s+", " ");
        int at = lower.replaceAll("\\s+", " ").indexOf(word);
        if (at < 0) {
            return flat.length() <= SNIPPET_LENGTH ? flat : flat.substring(0, SNIPPET_LENGTH).stripTrailing() + "…";
        }
        int start = Math.max(0, at - SNIPPET_BEFORE);
        int space = flat.lastIndexOf(' ', start);
        start = start == 0 || space < 0 ? start : space + 1;
        int end = Math.min(flat.length(), start + SNIPPET_LENGTH);
        return (start > 0 ? "…" : "") + flat.substring(start, end).strip() + (end < flat.length() ? "…" : "");
    }
}
