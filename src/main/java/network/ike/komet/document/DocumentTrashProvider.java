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

import dev.ikm.komet.layout.trash.KlTrash;
import dev.ikm.komet.layout.trash.KlTrashItem;
import dev.ikm.komet.layout.trash.KlTrashProvider;
import dev.ikm.tinkar.common.id.PublicId;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The documents in Komet's Trash: those saved only in this knowledge base that were moved there
 * ({@link DocumentTrash}). Put Back lists a document again where it lived; Delete erases it.
 */
public final class DocumentTrashProvider implements KlTrashProvider {

    /** What the Trash calls each of these items. */
    static final String KIND = "document";

    /** Creates the provider; called by the service loader. */
    public DocumentTrashProvider() {
    }

    @Override
    public String sourceName() {
        return "Documents";
    }

    @Override
    public List<KlTrashItem> items() {
        return DocumentTrash.entries().stream()
                .map(entry -> new KlTrashItem(this, entry.anchor().asUuidArray()[0].toString(), KIND, entry.name(), entry.trashedAt()))
                .toList();
    }

    @Override
    public void putBack(List<KlTrashItem> items) {
        anchorsOf(items).forEach(DocumentTrash::putBack);
    }

    @Override
    public KlTrash.Deleted delete(List<KlTrashItem> items) {
        DocumentTrash.Emptied emptied = DocumentTrash.delete(anchorsOf(items));
        return new KlTrash.Deleted(emptied.deleted(), emptied.problems());
    }

    @Override
    public void onChange(Runnable listener) {
        DocumentTrash.onChange(listener);
    }

    @Override
    public void stopListening(Runnable listener) {
        DocumentTrash.stopListening(listener);
    }

    private static List<PublicId> anchorsOf(List<KlTrashItem> items) {
        Map<String, PublicId> byId = DocumentTrash.entries().stream()
                .collect(Collectors.toMap(entry -> entry.anchor().asUuidArray()[0].toString(), DocumentTrash.Entry::anchor, (a, b) -> a));
        return items.stream().map(item -> byId.get(item.id())).filter(java.util.Objects::nonNull).toList();
    }
}
