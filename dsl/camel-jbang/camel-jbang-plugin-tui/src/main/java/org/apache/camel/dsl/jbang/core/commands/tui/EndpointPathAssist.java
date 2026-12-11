/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.DeprecationChecks;
import org.apache.camel.dsl.jbang.core.commands.ai.EndpointPathCompletions;
import org.apache.camel.dsl.jbang.core.commands.ai.KameletDefinitions;

/**
 * The Source tab's side of what the catalog and the Kamelets say about an endpoint: the names for the path of a uri,
 * the properties of a Kamelet, and the deprecated parts of a route as notes (CAMEL-28275). The knowledge is in
 * camel-jbang core ({@link EndpointPathCompletions}, {@link DeprecationChecks}); this turns it into popup items and
 * notes.
 */
final class EndpointPathAssist {

    private EndpointPathAssist() {
    }

    /**
     * The names for the path segment at the cursor of an endpoint uri: the Kamelets of a kamelet: endpoint (the sources
     * of a from, the sinks and actions of a to), the api names and method names of an API component.
     *
     * @param context   "consumer|uri" or "producer|uri", with the uri up to the cursor
     * @param directory the directory of the file, for the project's own Kamelets; may be null
     * @param rootDir   the project root, when the directory of the file is not known
     */
    static List<AutocompletePopup.CompletionItem> pathCompletions(
            CamelCatalog catalog, String context, Path directory, Path rootDir) {
        int bar = context.indexOf('|');
        if (bar < 0) {
            return List.of();
        }
        boolean consumer = "consumer".equals(context.substring(0, bar));
        String before = context.substring(bar + 1);
        List<AutocompletePopup.CompletionItem> items = new ArrayList<>();
        for (EndpointPathCompletions.Suggestion s : EndpointPathCompletions.of(
                catalog, before, consumer, directory != null ? directory : rootDir)) {
            items.add(item(s));
        }
        return items;
    }

    /** The Kamelets the kamelet EIP can call: the sinks and the actions. */
    static List<AutocompletePopup.CompletionItem> kameletNames(Path rootDir) {
        List<AutocompletePopup.CompletionItem> items = new ArrayList<>();
        for (EndpointPathCompletions.Suggestion s : EndpointPathCompletions.kamelets(false, rootDir)) {
            items.add(item(s));
        }
        return items;
    }

    private static AutocompletePopup.CompletionItem item(EndpointPathCompletions.Suggestion s) {
        // the name, and the / that follows an api name whose method comes next
        return new AutocompletePopup.CompletionItem(
                s.name(), s.description(), s.kind(), null, false, null, s.kind(), false, s.name() + s.then());
    }

    /**
     * The properties of the Kamelet a kamelet: uri names, the ones not set yet: what goes under parameters: beside the
     * options of the kamelet component itself (routeId, timeout...), which are all a model or a user saw before
     * (CAMEL-25411).
     */
    static List<AutocompletePopup.CompletionItem> kameletPropertyCompletions(
            String uri, Path directory, Set<String> existingKeys) {
        if (uri == null || !uri.startsWith("kamelet:")) {
            return List.of();
        }
        String name = uri.substring("kamelet:".length());
        int end = name.length();
        for (char c : new char[] { '?', '/' }) {
            int i = name.indexOf(c);
            if (i >= 0) {
                end = Math.min(end, i);
            }
        }
        KameletDefinitions.Definition def = KameletDefinitions.find(name.substring(0, end).trim(), directory);
        if (def == null) {
            return List.of();
        }
        List<AutocompletePopup.CompletionItem> items = new ArrayList<>();
        for (KameletDefinitions.Property p : def.properties()) {
            if (existingKeys.contains(p.name())) {
                continue;
            }
            items.add(new AutocompletePopup.CompletionItem(
                    p.name(), p.description(), p.type() != null ? p.type() : "string", p.defaultValue(), false, null,
                    AutocompletePopup.KAMELET_GROUP + def.name(), p.required()));
        }
        return items;
    }

    /**
     * The notes of a route file, followed by the deprecated components, endpoint options, EIPs and EIP options it uses.
     */
    static List<String> withDeprecations(SourceEditAssist assist, Path file, String content, List<String> notes) {
        CamelCatalog catalog = assist.validationCatalog();
        if (catalog == null || file == null || file.getFileName() == null) {
            return notes;
        }
        List<String> deprecated
                = DeprecationChecks.notes(file.getFileName().toString(), content, catalog, assist.javaSources());
        if (deprecated.isEmpty()) {
            return notes;
        }
        List<String> answer = new ArrayList<>(notes != null ? notes : List.of());
        answer.addAll(deprecated);
        return answer;
    }
}
