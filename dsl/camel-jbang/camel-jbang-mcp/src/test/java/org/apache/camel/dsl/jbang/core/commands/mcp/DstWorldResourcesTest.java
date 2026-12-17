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

import io.quarkiverse.mcp.server.TextResourceContents;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** CAMEL-27257: the fake worlds of camel-test-dst, from the catalog of the server. */
class DstWorldResourcesTest {

    @Test
    void theWorldsOfTheCatalogAndTheConsumersWithoutOne() throws Exception {
        DstWorldResources resources = new DstWorldResources();
        resources.catalogService = new CatalogService();

        TextResourceContents contents = resources.dstWorlds();

        assertThat(contents.uri()).isEqualTo("camel://testing/dst-worlds");
        assertThat(contents.mimeType()).isEqualTo("application/json");
        JsonObject result = (JsonObject) Jsoner.deserialize(contents.text());
        JsonArray components = result.getCollection("components");
        JsonObject sqs = components.stream().map(JsonObject.class::cast)
                .filter(c -> "aws2-sqs".equals(c.getString("component"))).findFirst().orElseThrow();
        assertThat(sqs.getString("artifactId")).isEqualTo("camel-aws2-sqs");
        JsonObject world = (JsonObject) ((JsonArray) sqs.getCollection("worlds")).get(0);
        assertThat(world.getString("name")).isEqualTo("SqsWorld");
        assertThat(world.getString("javaType")).isEqualTo("org.apache.camel.component.aws2.sqs.dst.SqsWorld");
        assertThat(world.getString("fake")).startsWith("FakeSqs");
        assertThat((JsonArray) world.getCollection("covers")).isNotEmpty();
        assertThat((JsonArray) world.getCollection("faults")).isNotEmpty();
        assertThat((JsonArray) world.getCollection("invariants")).isNotEmpty();
        assertThat((JsonArray) world.getCollection("tests")).contains("SqsVisibilityDstTest");
        assertThat(result.getInteger("totalWorlds")).isGreaterThanOrEqualTo(components.size());

        // a consumer without a world, and no producer-only component
        JsonArray without = result.getCollection("consumersWithoutWorld");
        assertThat(without).contains("file", "timer").doesNotContain("aws2-sqs", "kafka", "log");
        assertThat(result.getString("hint")).contains("Writing a fake world").contains("-Ddst.seed=");
    }
}
