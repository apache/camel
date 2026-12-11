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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.ApiMethodModel;
import org.apache.camel.tooling.model.ApiModel;
import org.apache.camel.tooling.model.ComponentModel;

/**
 * What goes in the path of an endpoint uri, between the scheme and the {@code ?}: the Kamelet of a {@code kamelet:}
 * endpoint, and the api name and method name of an API component ({@code box:files/getFileInfo},
 * {@code zendesk:getTicket}). Other components have their own path, which no list can give.
 * <p/>
 * The result is plain data, for any editor: the Source tab of the Camel TUI, a language server.
 */
public final class EndpointPathCompletions {

    /** The api of an API component with a single api, whose uri has the method name only. */
    private static final String DEFAULT_API = "DEFAULT";

    /**
     * A name for the path segment at the cursor.
     *
     * @param name        what is inserted
     * @param description what it is, or null
     * @param kind        kamelet, api or method
     * @param then        what follows the name in the uri: a / when the method name comes next, else empty
     */
    public record Suggestion(String name, String description, String kind, String then) {
    }

    private EndpointPathCompletions() {
    }

    /**
     * The names for the path segment at the end of the given text.
     *
     * @param  catalog   the catalog
     * @param  before    the uri up to the cursor, such as {@code kamelet:aws-} or {@code box:files/}
     * @param  consumer  whether the endpoint is consumed from (from) rather than sent to (to, toD, enrich...)
     * @param  directory the directory of the project, for its own Kamelets; may be null
     * @return           the names, sorted, or empty when the cursor is not in the path or the component has no list
     */
    public static List<Suggestion> of(CamelCatalog catalog, String before, boolean consumer, Path directory) {
        if (before == null) {
            return List.of();
        }
        int colon = before.indexOf(':');
        if (colon <= 0 || before.indexOf('?') >= 0) {
            return List.of();
        }
        String scheme = before.substring(0, colon);
        String path = before.substring(colon + 1);
        if (path.startsWith("//")) {
            // box://files/... is the same as box:files/...
            path = path.substring(2);
        }
        if ("kamelet".equals(scheme)) {
            // kamelet:name/routeId: only the name is known
            return path.indexOf('/') < 0 ? kamelets(consumer, directory) : List.of();
        }
        if (catalog == null) {
            return List.of();
        }
        ComponentModel model = catalog.componentModel(scheme);
        if (model == null || !model.isApi()) {
            return List.of();
        }
        return apiPath(model, path, consumer);
    }

    /** The part of the text the names are matched against: what is typed of the path segment at the cursor. */
    public static String prefix(String before) {
        if (before == null) {
            return "";
        }
        int start = Math.max(before.lastIndexOf(':'), before.lastIndexOf('/'));
        return before.substring(start + 1);
    }

    /**
     * The Kamelets an endpoint can name: the sources for a consumer, the sinks and actions for a producer. The
     * project's own Kamelets hide the ones of the catalog with the same name; the catalog is the one the project runs
     * with. A Kamelet with no type is offered to both.
     */
    public static List<Suggestion> kamelets(boolean consumer, Path directory) {
        Map<String, KameletDefinitions.Definition> all = new LinkedHashMap<>();
        if (directory != null) {
            all.putAll(KameletDefinitions.projectKamelets(directory));
        }
        // the catalog the project runs with (camel.jbang.kameletsVersion), else the one of the Camel CLI
        KameletDefinitions.catalog(KameletDefinitions.projectVersion(directory)).forEach(all::putIfAbsent);
        List<Suggestion> answer = new ArrayList<>();
        for (KameletDefinitions.Definition def : all.values()) {
            if (fits(def.type(), consumer)) {
                String description = def.title() != null ? def.title() : def.description();
                answer.add(new Suggestion(def.name(), firstLine(description), "kamelet", ""));
            }
        }
        answer.sort(Comparator.comparing(Suggestion::name, String.CASE_INSENSITIVE_ORDER));
        return answer;
    }

    private static boolean fits(String type, boolean consumer) {
        if (type == null || type.isBlank()) {
            return true;
        }
        return consumer ? "source".equals(type) : "sink".equals(type) || "action".equals(type);
    }

    /**
     * The api names or method names of an API component. Its api syntax says what the path holds: apiName/methodName,
     * or methodName alone when it has the single api DEFAULT.
     */
    private static List<Suggestion> apiPath(ComponentModel model, String path, boolean consumer) {
        String syntax = model.getApiSyntax();
        if (syntax == null || syntax.isBlank()) {
            return List.of();
        }
        String[] parts = syntax.split("/");
        String[] typed = path.split("/", -1);
        int index = typed.length - 1;
        if (index >= parts.length) {
            return List.of();
        }
        List<ApiModel> apis = new ArrayList<>(model.getApiOptions());
        boolean single = apis.size() == 1 && DEFAULT_API.equals(apis.get(0).getName());
        List<Suggestion> answer = new ArrayList<>();
        if ("apiName".equals(parts[index]) && !single) {
            for (ApiModel api : apis) {
                if ((consumer && api.isProducerOnly()) || (!consumer && api.isConsumerOnly())) {
                    continue;
                }
                boolean more = index + 1 < parts.length;
                answer.add(new Suggestion(api.getName(), firstLine(api.getDescription()), "api", more ? "/" : ""));
            }
        } else if ("methodName".equals(parts[index]) || "apiName".equals(parts[index]) && single) {
            // with a single api, its methods are the first segment (olingo4: apiName/methodName with only DEFAULT)
            String apiName = single ? DEFAULT_API : index > 0 ? typed[index - 1] : null;
            ApiModel api = apiName != null ? find(apis, apiName) : null;
            if (api == null) {
                return List.of();
            }
            for (ApiMethodModel method : api.getMethods()) {
                answer.add(new Suggestion(method.getName(), firstLine(method.getDescription()), "method", ""));
            }
        }
        answer.sort(Comparator.comparing(Suggestion::name, String.CASE_INSENSITIVE_ORDER));
        return answer;
    }

    private static ApiModel find(List<ApiModel> apis, String name) {
        for (ApiModel api : apis) {
            if (api.getName().equals(name) || api.getAliases().contains(name)) {
                return api;
            }
        }
        return null;
    }

    private static String firstLine(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.strip();
        int nl = trimmed.indexOf('\n');
        return nl >= 0 ? trimmed.substring(0, nl).strip() : trimmed;
    }
}
