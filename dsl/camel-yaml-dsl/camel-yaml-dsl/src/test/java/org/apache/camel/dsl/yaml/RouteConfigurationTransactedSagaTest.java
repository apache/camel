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

import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.model.Model;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteConfigurationsDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.saga.InMemorySagaService;
import org.apache.camel.spi.Policy;
import org.apache.camel.yaml.LwModelToYAMLDumper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transacted and saga of a route configuration in the YAML DSL (CAMEL-27580)
 */
class RouteConfigurationTransactedSagaTest extends YamlTestSupport {

    @Test
    void routeConfigurationTransacted() throws Exception {
        bindTagPolicy();
        loadRoutes("""
                - routeConfiguration:
                    id: tx
                    transacted:
                      ref: myPolicy
                - route:
                    id: a
                    routeConfigurationId: tx
                    from:
                      uri: direct:a
                      steps:
                        - to: mock:a
                - route:
                    id: b
                    from:
                      uri: direct:b
                      steps:
                        - to: mock:b
                """);
        context.start();

        MockEndpoint a = context.getEndpoint("mock:a", MockEndpoint.class);
        a.expectedHeaderReceived("policy", "myPolicy");
        MockEndpoint b = context.getEndpoint("mock:b", MockEndpoint.class);
        b.expectedMessageCount(1);
        b.message(0).header("policy").isNull();

        context.createProducerTemplate().sendBody("direct:a", "x");
        context.createProducerTemplate().sendBody("direct:b", "x");

        MockEndpoint.assertIsSatisfied(context);
        assertThat(context.getRouteDefinition("a").getOutputs()).singleElement()
                .isInstanceOfSatisfying(TransactedDefinition.class, tx -> assertThat(tx.getRef()).isEqualTo("myPolicy"));
    }

    @Test
    void routeConfigurationSagaCompensates() throws Exception {
        context.addService(new InMemorySagaService());
        loadRoutes("""
                - routeConfiguration:
                    id: saga
                    saga:
                      compensation: direct:compensate
                - route:
                    id: a
                    routeConfigurationId: saga
                    from:
                      uri: direct:a
                      steps:
                        - to: mock:a
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: Forced
                - route:
                    id: compensate
                    from:
                      uri: direct:compensate
                      steps:
                        - to: mock:compensate
                """);
        context.start();

        context.getEndpoint("mock:a", MockEndpoint.class).expectedMessageCount(1);
        context.getEndpoint("mock:compensate", MockEndpoint.class).expectedMessageCount(1);

        assertThatThrownBy(() -> context.createProducerTemplate().sendBody("direct:a", "x"))
                .hasRootCauseInstanceOf(IllegalStateException.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void routeConfigurationTransactedIsDumpedWithTheConfigurationNotTheRoute() throws Exception {
        bindTagPolicy();
        loadRoutes("""
                - routeConfiguration:
                    id: tx
                    transacted:
                      ref: myPolicy
                - route:
                    id: a
                    routeConfigurationId: tx
                    from:
                      uri: direct:a
                      steps:
                        - setBody:
                            constant: hello
                        - to: mock:a
                """);
        Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        LwModelToYAMLDumper dumper = new LwModelToYAMLDumper();

        // the route is dumped as written, without the transacted of the route configuration around its steps
        RoutesDefinition routes = new RoutesDefinition();
        routes.getRoutes().add(model.getRouteDefinition("a"));
        String routesYaml = dumper.dumpModelAsYaml(context, routes, false, true, false, false);
        assertThat(routesYaml).doesNotContain("transacted").contains("- setBody:", "- to:");

        // the route configuration is dumped with its transacted, and loads again with the same content
        RouteConfigurationsDefinition configs = new RouteConfigurationsDefinition();
        configs.getRouteConfigurations().addAll(model.getRouteConfigurationDefinitions());
        String configYaml = dumper.dumpModelAsYaml(context, configs, false, true, false, false);
        assertThat(configYaml).contains("transacted").contains("myPolicy");

        model.removeRouteConfiguration(model.getRouteConfigurationDefinition("tx"));
        loadRoutes(configYaml);
        RouteConfigurationDefinition config = model.getRouteConfigurationDefinition("tx");
        assertThat(config.getTransacted()).isNotNull();
        assertThat(config.getTransacted().getRef()).isEqualTo("myPolicy");
        assertThat(config.getTransacted().getOutputs()).isEmpty();
    }

    private void bindTagPolicy() {
        context.getRegistry().bind("myPolicy", new Policy() {
            @Override
            public void beforeWrap(Route route, NamedNode definition) {
                // noop
            }

            @Override
            public Processor wrap(Route route, Processor processor) {
                return exchange -> {
                    exchange.getMessage().setHeader("policy", "myPolicy");
                    processor.process(exchange);
                };
            }
        });
    }
}
