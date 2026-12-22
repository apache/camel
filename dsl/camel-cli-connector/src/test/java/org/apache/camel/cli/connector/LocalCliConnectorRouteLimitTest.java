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
package org.apache.camel.cli.connector;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28592: the source, route-dump and route-structure actions pass the limit of the MCP tools and the AI tools of
 * the Camel CLI to their console, which then returns that many routes at most.
 */
class LocalCliConnectorRouteLimitTest {

    @ParameterizedTest
    @ValueSource(strings = { "source", "route-dump", "route-structure" })
    void theLimitReachesTheConsole(String action) throws Exception {
        assertThat(routeIds(action, 2)).containsExactly("a", "b");
    }

    @ParameterizedTest
    @ValueSource(strings = { "source", "route-dump", "route-structure" })
    void withoutALimitAllTheRoutesAreReturned(String action) throws Exception {
        assertThat(routeIds(action, null)).containsExactly("a", "b", "c");
    }

    private static List<String> routeIds(String action, Integer limit) throws Exception {
        try (var context = new DefaultCamelContext()) {
            context.setDevConsole(true);
            // the action is dispatched here: a connector of the context would poll the {pid} files of other tests
            var disabled = new DefaultCliConnectorFactory();
            disabled.setEnabled(false);
            context.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, disabled);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:a").routeId("a").to("log:a");
                    from("direct:b").routeId("b").to("log:b");
                    from("direct:c").routeId("c").to("log:c");
                }
            });
            context.start();
            var connector = new LocalCliConnector(new DefaultCliConnectorFactory());
            connector.setCamelContext(context);
            JsonObject request = new JsonObject();
            request.put("action", action);
            request.put("filter", "*");
            if (limit != null) {
                // a number, as ToolRegistry puts it
                request.put("limit", limit);
            }

            var answer = new AtomicReference<JsonObject>();
            assertThat(connector.dispatch(request, answer::set)).isTrue();

            List<JsonObject> routes = answer.get().getCollection("routes");
            return routes.stream().map(r -> r.getString("routeId")).toList();
        }
    }
}
