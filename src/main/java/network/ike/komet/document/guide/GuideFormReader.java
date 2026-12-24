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

import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Reads the text of a questionnaire block, for the export of an HL7 guide. The plugin that has the
 * block provides this service. The document plugin gives it the text between the block's fences,
 * and writes the form it returns as FHIR's Questionnaire.
 *
 * <p>The form has what FHIR's Questionnaire has a place for: the questions, the choices, and their
 * codes. The ANF statement that an answer makes is not among them. It stays in the document.
 */
public interface GuideFormReader {

    /**
     * A data element of a repository, as a form names it.
     *
     * @param reference the element in its repository, {@code nih-cde:ojlstTmIMj}
     * @param name      its name there; empty when the form states none
     */
    record Element(String reference, String name) { }

    /**
     * One choice of a question.
     *
     * @param label what the person reads and chooses
     * @param code  its code or codes as the form writes them, {@code NCIt:C25594:C16210}; empty when it has none
     */
    record Choice(String label, String code) { }

    /**
     * The unit of a question that is answered by a number.
     *
     * @param kind  the kind of the unit's identifier, {@code sctid} or {@code uuid}; empty when the form states none
     * @param id    the identifier
     * @param label the unit as the person reads it
     */
    record Unit(String kind, String id, String label) { }

    /** What stands directly in a form: a question, or a group of questions. */
    sealed interface Item permits Question, Group { }

    /**
     * One question.
     *
     * @param id       its name in the block
     * @param label    the question as the person reads it
     * @param elements the data elements it is for, its own first, then the one its shared list is the values of
     * @param code     its code or codes as the form writes them; empty when it has none
     * @param list     the name of the list its choices are from, when it shares the list; empty when the choices are its own
     * @param choices  its choices, in order; empty for a question that is answered by a number
     * @param unit     the unit of a question that is answered by a number; null for a question with choices
     * @param line     the line of the question in the block's text, from 1
     */
    record Question(String id, String label, List<Element> elements, String code, String list, List<Choice> choices, Unit unit,
                    int line) implements Item {

        /** Makes one; the lists are copied. */
        public Question {
            elements = List.copyOf(elements);
            choices = List.copyOf(choices);
        }
    }

    /**
     * Questions asked under one heading.
     *
     * @param label     the heading
     * @param elements  the data element the heading is for; empty when the form names none
     * @param questions its questions, in order
     */
    record Group(String label, List<Element> elements, List<Question> questions) implements Item {

        /** Makes one; the lists are copied. */
        public Group {
            elements = List.copyOf(elements);
            questions = List.copyOf(questions);
        }
    }

    /**
     * A form.
     *
     * @param title    its title
     * @param source   the form it was taken from, in its repository, {@code nih-cde:FJKBiPuDC}; empty when it names none
     * @param items    its questions and its groups, in order
     * @param problems what of the text could not be read, a sentence for each; a form with a problem is not whole
     */
    record Form(String title, String source, List<Item> items, List<String> problems) {

        /** Makes one; the lists are copied. */
        public Form {
            items = List.copyOf(items);
            problems = List.copyOf(problems);
        }
    }

    /** @return the style of the block it reads, the first word of the line above the block, {@code questionnaire} */
    String style();

    /**
     * Reads the text of a block.
     *
     * @param content the lines between the block's fences
     * @return the form, with what could not be read among its problems
     */
    Form read(String content);

    /** @return the reader a plugin provides, when one does */
    static Optional<GuideFormReader> provided() {
        return ServiceLoader.load(GuideFormReader.class, GuideFormReader.class.getClassLoader()).findFirst();
    }
}
