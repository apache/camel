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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28999: the calls of a contract-first Rest DSL in the topology of source files.
 */
class ContractFirstTopologyTest {

    private static final String CONTRACT = """
            openapi: 3.0.3
            info: {title: t, version: "1"}
            paths:
              /order:
                get:
                  operationId: getOrder
                post:
                  operationId: noRoute
              /order/{id}:
                delete:
                  summary: has no id
            """;

    @TempDir
    Path dir;

    private JsonObject topology() {
        JsonArray nodes = new JsonArray();
        nodes.add(node("getOrder", "direct"));
        nodes.add(node("GENOPID_DELETE.order._id_", "direct"));
        nodes.add(node("other", "direct"));
        JsonObject api = node("shop-api", "rest-openapi");
        api.put("from", "rest-openapi:api/openapi.yaml");
        nodes.add(api);
        JsonObject answer = new JsonObject();
        answer.put("nodes", nodes);
        answer.put("edges", new JsonArray());
        return answer;
    }

    private static JsonObject node(String id, String scheme) {
        JsonObject node = new JsonObject();
        node.put("routeId", id);
        node.put("from", scheme + ":" + id);
        node.put("fromScheme", scheme);
        return node;
    }

    @Test
    void theRoutesOfTheOperationsAreCalled() throws Exception {
        Files.createDirectories(dir.resolve("api"));
        Files.writeString(dir.resolve("api/openapi.yaml"), CONTRACT);
        JsonObject jo = topology();

        CamelRouteTopologyAction.addContractFirstEdges(jo, List.of(dir.resolve("app.camel.yaml").toString()));

        JsonArray edges = jo.getJsonArray("edges");
        assertThat(edges).hasSize(2);
        JsonObject edge = edges.getJsonObject(0);
        assertThat(edge.getString("fromRouteId")).isEqualTo("shop-api");
        assertThat(edge.getString("toRouteId")).isEqualTo("getOrder");
        assertThat(edge.getString("endpoint")).isEqualTo("direct:getOrder");
        assertThat(edge.getBoolean("reply")).isTrue();
        assertThat(edges.getJsonObject(1).getString("toRouteId")).isEqualTo("GENOPID_DELETE.order._id_");
    }

    @Test
    void aContractThatIsNotFound() {
        JsonObject jo = topology();

        CamelRouteTopologyAction.addContractFirstEdges(jo, List.of(dir.resolve("app.camel.yaml").toString()));

        assertThat(jo.getJsonArray("edges")).isEmpty();
    }
}
