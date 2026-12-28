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
package org.apache.camel.dsl.yaml;

import java.util.List;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.model.InterceptDefinition;
import org.apache.camel.model.InterceptFromDefinition;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.OnCompletionDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.errorhandler.DeadLetterChannelDefinition;
import org.apache.camel.yaml.LwModelToYAMLDumper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that context-scoped EIPs (errorHandler, intercept, interceptFrom, interceptSendToEndpoint, onCompletion) are
 * written as top-level entries before the routes in the YAML dump, and not duplicated in the steps of each route.
 */
class ContextScopedTopLevelYamlDumpTest extends YamlTestSupport {

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void topLevelInterceptIsDumpedAsTopLevel(boolean started) throws Exception {
        loadRoutes("""
                - intercept:
                    steps:
                      - log:
                          message: "intercepted"
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                - route:
                    id: second
                    from:
                      uri: direct:second
                      steps:
                        - to: mock:second
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // written once as top-level, not in the steps of each route
        assertThat(yaml).startsWith("- intercept:");
        assertThat(yaml.split("intercept:", -1)).hasSize(2);
        assertThat(yaml).contains("id: first").contains("id: second");

        // the dump is valid for the YAML DSL schema and applies to all routes
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(2);
        for (String id : List.of("first", "second")) {
            assertThat(context.getRouteDefinition(id).getOutputs().get(0))
                    .isInstanceOf(InterceptDefinition.class);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void topLevelInterceptFromIsDumpedAsTopLevel(boolean started) throws Exception {
        loadRoutes("""
                - interceptFrom:
                    steps:
                      - log:
                          message: "intercepted from"
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                - route:
                    id: second
                    from:
                      uri: direct:second
                      steps:
                        - to: mock:second
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // written once as top-level, not in the steps of each route
        assertThat(yaml).startsWith("- interceptFrom:");
        assertThat(yaml.split("interceptFrom:", -1)).hasSize(2);
        assertThat(yaml).contains("id: first").contains("id: second");

        // the dump is valid for the YAML DSL schema and applies to all routes
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(2);
        for (String id : List.of("first", "second")) {
            assertThat(context.getRouteDefinition(id).getOutputs().get(0))
                    .isInstanceOf(InterceptFromDefinition.class);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void topLevelInterceptSendToEndpointIsDumpedAsTopLevel(boolean started) throws Exception {
        loadRoutes("""
                - interceptSendToEndpoint:
                    uri: mock:*
                    steps:
                      - log:
                          message: "intercepted send"
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                - route:
                    id: second
                    from:
                      uri: direct:second
                      steps:
                        - to: mock:second
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // written once as top-level, not in the steps of each route
        assertThat(yaml).startsWith("- interceptSendToEndpoint:");
        assertThat(yaml.split("interceptSendToEndpoint:", -1)).hasSize(2);
        assertThat(yaml).contains("id: first").contains("id: second");

        // the dump is valid for the YAML DSL schema and applies to all routes
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(2);
        for (String id : List.of("first", "second")) {
            assertThat(context.getRouteDefinition(id).getOutputs().get(0))
                    .isInstanceOf(InterceptSendToEndpointDefinition.class);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void topLevelOnCompletionIsDumpedAsTopLevel(boolean started) throws Exception {
        loadRoutes("""
                - onCompletion:
                    steps:
                      - log:
                          message: "completed"
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                - route:
                    id: second
                    from:
                      uri: direct:second
                      steps:
                        - to: mock:second
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // written once as top-level, not in the steps of each route
        assertThat(yaml).startsWith("- onCompletion:");
        assertThat(yaml.split("onCompletion:", -1)).hasSize(2);
        assertThat(yaml).contains("id: first").contains("id: second");

        // the dump is valid for the YAML DSL schema and applies to all routes
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(2);
        for (String id : List.of("first", "second")) {
            assertThat(context.getRouteDefinition(id).getOutputs().get(0))
                    .isInstanceOf(OnCompletionDefinition.class);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void topLevelErrorHandlerIsDumpedAsTopLevel(boolean started) throws Exception {
        loadRoutes("""
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: log:dead
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                - route:
                    id: second
                    from:
                      uri: direct:second
                      steps:
                        - to: mock:second
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // written once as top-level, not inside any route
        assertThat(yaml).startsWith("- errorHandler:");
        assertThat(yaml.split("errorHandler:", -1)).hasSize(2);
        assertThat(yaml).contains("deadLetterUri: log:dead")
                .contains("id: first").contains("id: second");

        // the dump is valid for the YAML DSL schema and the deadLetter channel is active
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(2);
        assertThat(context.getRouteDefinitions()).extracting(RouteDefinition::getErrorHandlerFactory)
                .allMatch(DeadLetterChannelDefinition.class::isInstance);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void errorHandlersOfSeveralRouteBuildersAreDumpedOnTheirRoutes(boolean started) throws Exception {
        // CAMEL-28956: a top-level errorHandler is for all the routes of the file, so not when they differ
        loadRoutes("""
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: log:dead
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                """);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                errorHandler(deadLetterChannel("log:java"));
                from("direct:second").routeId("second").to("mock:second");
            }
        });
        loadRoutes("""
                - route:
                    id: third
                    from:
                      uri: direct:third
                      steps:
                        - to: mock:third
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        assertThat(yaml).startsWith("- route:").doesNotContain("- errorHandler:");
        assertThat(yaml.substring(0, yaml.indexOf("id: second"))).contains("deadLetterUri: log:dead");
        assertThat(yaml.substring(yaml.indexOf("id: second"), yaml.indexOf("id: third"))).contains("deadLetterUri: log:java");
        assertThat(yaml.substring(yaml.indexOf("id: third"))).doesNotContain("errorHandler");
        // valid for the YAML DSL schema
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutes(yaml);
        assertThat(context.getRouteDefinitions()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void errorHandlerOfARouteConfigurationIsNotDumpedWithTheRoutes(boolean started) throws Exception {
        loadRoutes("""
                - routeConfiguration:
                    errorHandler:
                      deadLetterChannel:
                        deadLetterUri: log:dead
                - route:
                    id: first
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }
        assertThat(yaml).contains("id: first").doesNotContain("errorHandler");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void namedRouteConfigurationInterceptIsNotDumpedAsTopLevel(boolean started) throws Exception {
        // a named route configuration's intercept must NOT be emitted as a top-level entry — it already
        // appears inside the routeConfiguration block and must not be duplicated as a top-level intercept
        loadRoutes("""
                - routeConfiguration:
                    id: myConfig
                    intercept:
                      - intercept:
                          steps:
                            - log:
                                message: "intercepted via config"
                - route:
                    id: first
                    routeConfigurationId: myConfig
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // when dumping only routes, the route configuration's intercept must NOT be hoisted to a top-level
        // entry — it belongs to the named routeConfiguration, not to the top-level route scope
        assertThat(yaml).doesNotContain("- intercept:")
                .contains("id: first");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void namedRouteConfigurationOnCompletionIsNotDumpedAsTopLevel(boolean started) throws Exception {
        // a named route configuration's onCompletion must NOT be emitted as a top-level entry — it already
        // appears inside the routeConfiguration block and must not be duplicated as a top-level onCompletion
        loadRoutes("""
                - routeConfiguration:
                    id: myConfig
                    onCompletion:
                      - onCompletion:
                          steps:
                            - log:
                                message: "completed via config"
                - route:
                    id: first
                    routeConfigurationId: myConfig
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:first
                """);
        if (started) {
            context.start();
        }
        String yaml = dumpRoutes();
        if (started) {
            context.stop();
        }

        // when dumping only routes, the route configuration's onCompletion must NOT be hoisted to a top-level
        // entry — it belongs to the named routeConfiguration, not to the top-level route scope
        assertThat(yaml).doesNotContain("- onCompletion:")
                .contains("id: first");
    }

    @Test
    void namedRouteConfigurationOnCompletionFiresAfterDumpReload() throws Exception {
        // a named route configuration's onCompletion must still fire at runtime after a dump → reload cycle
        // this verifies that the dump bookkeeping does not corrupt the runtime routeScoped flag (CAMEL-25135);
        // note: the route receives the exchange directly (direct:first is the consumer route itself, not an
        // indirect call through direct:); the full indirect-consumer case is covered by RoutesConfigurationOnCompletionTest
        loadRoutes("""
                - routeConfiguration:
                    id: myConfig
                    onCompletion:
                      - onCompletion:
                          steps:
                            - to: mock:completion
                - route:
                    id: first
                    routeConfigurationId: myConfig
                    from:
                      uri: direct:first
                      steps:
                        - to: mock:result
                """);
        context.start();

        // first run: verify onCompletion fires
        withMock("mock:completion", mock -> mock.expectedMessageCount(1));
        withMock("mock:result", mock -> mock.expectedBodiesReceived("Hello World"));
        withTemplate(t -> t.to("direct:first").withBody("Hello World").send());
        MockEndpoint.assertIsSatisfied(context);

        // dump → reload cycle must preserve runtime behaviour
        String dumped = dumpRoutes();
        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        // reload the dumped routes — the named routeConfiguration was not part of the dump
        // (dumpRoutes only dumps routes, not routeConfigurations) so the existing config remains
        loadRoutes(dumped);

        // second run: onCompletion must still fire after reload
        context.getEndpoint("mock:completion", MockEndpoint.class).reset();
        context.getEndpoint("mock:result", MockEndpoint.class).reset();
        withMock("mock:completion", mock -> mock.expectedMessageCount(1));
        withMock("mock:result", mock -> mock.expectedBodiesReceived("Bye World"));
        withTemplate(t -> t.to("direct:first").withBody("Bye World").send());
        MockEndpoint.assertIsSatisfied(context);

        context.stop();
    }

    private String dumpRoutes() throws Exception {
        // as the routes are dumped by camel.main.dumpRoutes, which camel validate normalize uses
        RoutesDefinition routes = new RoutesDefinition();
        for (RouteDefinition route : context.getRouteDefinitions()) {
            routes.getRoutes().add(route);
        }
        return new LwModelToYAMLDumper().dumpModelAsYaml(context, routes, false, true, false, false);
    }
}
