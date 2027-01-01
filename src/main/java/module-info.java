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

/**
 * The stamped document as a Komet plugin (IKE-Network/ike-issues#1351): AsciiDoc documents kept
 * in git, read and edited line by line with each line's STAMP, on a block surface that pages and
 * prints. Komet stages it into its plugins/ layer with or without the assistant; the assistant and
 * the profile plugins provide {@link network.ike.komet.document.StructuredBlockKind}s that draw
 * their blocks on its surface.
 */
module komet.stamped.document {
    requires dev.ikm.komet.layout;
    requires dev.ikm.komet.framework;
    requires dev.ikm.komet.preferences;
    requires dev.ikm.komet.actions;
    // The toast a removal from the knowledge base is reported with (IKE-Network/ike-issues#1313).
    requires dev.ikm.komet.kview;
    requires dev.ikm.komet.markdown.richtext;
    requires dev.ikm.komet.terms;
    requires dev.ikm.tinkar.entity;
    requires dev.ikm.tinkar.common;
    requires dev.ikm.tinkar.provider.search;
    requires dev.ikm.tinkar.provider.grpc;
    requires dev.ikm.tinkar.events;
    requires org.slf4j;
    requires org.eclipse.collections.api;
    requires javafx.controls;
    requires org.kordamp.ikonli.javafx;
    requires jfx.incubator.richtext;
    requires org.commonmark;
    requires org.commonmark.ext.gfm.tables;
    requires stamp.adoc.core;
    // The tokenizers the Source view colours a document's lines with, as the doc build colours listings (IKE-Network/ike-issues#1442).
    requires network.ike.docs.coloring;
    // A drawing made with ike-docs' figures, such as a process, which a block kind hands the surface.
    requires transitive network.ike.docs.bpmn;
    requires network.ike.docs.linebreak.asciidoctor;
    // The AsciiDoc engine the export of an HL7 guide converts a document with: the engine the line breaks are read with.
    requires org.asciidoctor.asciidoctorj.api;
    // The engine prints each of its messages through the JDK's logger; the export keeps them out of Komet's log and reports them itself.
    requires java.logging;
    requires com.sparrowwallet.toucan;
    requires java.desktop;

    exports network.ike.komet.document;
    exports network.ike.komet.document.print;
    exports network.ike.komet.document.surface;
    exports network.ike.komet.document.surface.print;
    exports network.ike.komet.document.surface.print.settings;
    exports network.ike.komet.document.help;
    // What a document card gives a command that writes the whole document in another form.
    exports network.ike.komet.document.guide;

    // The structured block kinds a document draws, which other plugins provide, and the one a document draws itself.
    uses network.ike.komet.document.StructuredBlockKind;
    provides network.ike.komet.document.StructuredBlockKind
            with network.ike.komet.document.diagram.DiagramBlockKind;

    // The way one concept a document names is written ahead of its block, which the plugin that writes concepts provides.
    uses network.ike.komet.document.DocumentConceptWriter;
    // The concept set a value set's list names, and the form of a questionnaire block, for the export of an HL7 guide:
    // the plugin that has the two provides both readers.
    uses network.ike.komet.document.guide.GuideSetReader;
    uses network.ike.komet.document.guide.GuideFormReader;
    // The commands another plugin adds to the Documents tray and to the document card's More menu.
    uses network.ike.komet.document.DocumentCommand;
    // The two commands of an HL7 guide in the card's More menu: write its folder, and run HL7's publisher on it.
    provides network.ike.komet.document.DocumentCommand
            with network.ike.komet.document.guide.ExportGuideCommand,
                 network.ike.komet.document.guide.CheckGuideCommand;

    // Journal "+" menu entry.
    provides dev.ikm.komet.layout_engine.host.KlCardProvider
            with network.ike.komet.document.StampedDocumentCard.Factory;
    // The document's Komet actions, found through PluggableService like Komet's own. Class-path
    // tests find them through META-INF/services, which lists the same classes.
    provides dev.ikm.komet.actions.KometAction
            with network.ike.komet.document.EditDocumentBlock,
                 network.ike.komet.document.EditDocumentSentence,
                 network.ike.komet.document.AddDocumentBlock,
                 network.ike.komet.document.DeleteDocumentBlock,
                 network.ike.komet.document.RemoveFromKnowledgeBase,
                 network.ike.komet.document.ShareDocument,
                 network.ike.komet.document.MakeDocumentLocal,
                 network.ike.komet.document.DeleteDocument;
    // The documents the Storage window lists (IKE-Network/ike-issues#1313).
    provides dev.ikm.komet.layout.storage.KlStorageProvider
            with network.ike.komet.document.DocumentStorage;
    // IKE Documents as a kind of file that File › Import Dataset… takes in: one .adoc file, or the zip of a library.
    provides dev.ikm.komet.layout.storage.KlFileImportProvider
            with network.ike.komet.document.DocumentFileImport;
    // Documents saved only in this knowledge base that were moved to Komet's Trash (IKE-Network/ike-issues#1313).
    provides dev.ikm.komet.layout.trash.KlTrashProvider
            with network.ike.komet.document.DocumentTrashProvider;
    // The Documents tray of the sidebar.
    provides dev.ikm.komet.layout.tray.KlSidebarTrayProvider
            with network.ike.komet.document.DocumentNavigatorTrayProvider;
    provides dev.ikm.komet.layout.body.KlJournalBodyProvider
            with network.ike.komet.document.DocumentJournalBody.Provider;
    // The viewer that renders AsciiDoc help, for every help book Komet has.
    provides dev.ikm.komet.layout.help.KlHelpViewer.Factory
            with network.ike.komet.document.help.AsciiDocHelpViewerFactory;
    // Saved layouts that name a class by its komet-claude-plugin package still restore.
    // Documents saved in files are dropped from the knowledge base as it opens, and saved to their
    // files as Komet quits (IKE-Network/ike-issues#1313).
    provides dev.ikm.tinkar.common.service.ServiceLifecycle
            with network.ike.komet.document.DocumentFilesLifecycle;
    provides dev.ikm.tinkar.common.service.RenamedClasses
            with network.ike.komet.document.DocumentRenames;

    opens network.ike.komet.document.surface.print.settings;
}
