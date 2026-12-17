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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.ArrayList;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Resource;
import io.quarkiverse.mcp.server.TextResourceContents;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogDocs;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * The fake worlds of camel-test-dst, from the dstWorlds sections of the catalog (CAMEL-27257): a test of a consumer can
 * extend or copy one (the guide "Writing a fake world" of the camel-test-dst page), and the consumers without one are
 * listed, so an agent asked to test a consumer knows whether there is a world to start from.
 */
@ApplicationScoped
public class DstWorldResources {

    static final String URI = "camel://testing/dst-worlds";

    @Inject
    CatalogService catalogService;

    @Resource(uri = URI,
              name = "camel_testing_dst_worlds",
              title = "Camel Deterministic Simulation Test Worlds",
              description = "The fake worlds of camel-test-dst: for each component, the world class, the fake of the"
                            + " external system, what it covers, the faults it injects, the invariants its tests check,"
                            + " the issues it reproduces and its tests; and the components with a consumer that have no"
                            + " world yet. A deterministic simulation test runs the real consumer under a seeded"
                            + " virtual-time scheduler against the fake.",
              mimeType = "application/json")
    public TextResourceContents dstWorlds() {
        return new TextResourceContents(URI, worlds(catalogService.getDefaultCatalog()).toJson(), "application/json");
    }

    /** The worlds of the catalog by component, and the components with a consumer that have none. */
    static JsonObject worlds(CamelCatalog catalog) {
        JsonArray components = new JsonArray();
        List<String> without = new ArrayList<>();
        int worlds = 0;
        for (String name : catalog.findComponentNames()) {
            ComponentModel model = catalog.componentModel(name);
            if (model == null) {
                continue;
            }
            if (!model.getDstWorlds().isEmpty()) {
                JsonObject c = new JsonObject();
                c.put("component", name);
                c.put("artifactId", model.getArtifactId());
                c.put("worlds", CatalogDocs.dstWorlds(model.getDstWorlds()));
                components.add(c);
                worlds += model.getDstWorlds().size();
            } else if (!model.isProducerOnly()) {
                without.add(name);
            }
        }
        JsonObject result = new JsonObject();
        result.put("components", components);
        result.put("totalWorlds", worlds);
        result.put("consumersWithoutWorld", new JsonArray(without));
        result.put("hint", "camel_catalog_doc name=test-dst docPage=\"Writing a fake world\" is the guide to write a"
                           + " world: copy the world of a component that is alike (a queue, a log, a polling API), and"
                           + " run its tests with mvn test -Dtest=<test> in the component; a failing seed is replayed"
                           + " with -Ddst.seed=<seed>");
        return result;
    }
}
