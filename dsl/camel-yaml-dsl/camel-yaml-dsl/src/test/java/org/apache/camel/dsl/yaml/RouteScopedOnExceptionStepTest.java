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

import org.apache.camel.Exchange;
import org.apache.camel.FluentProducerTemplate;
import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.dsl.yaml.support.model.MyException;
import org.apache.camel.dsl.yaml.support.model.MyFailingProcessor;
import org.apache.camel.model.FilterDefinition;
import org.apache.camel.model.LogDefinition;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.PolicyDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.SetBodyDefinition;
import org.apache.camel.model.ThrowExceptionDefinition;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.Policy;
import org.apache.camel.yaml.LwModelToYAMLDumper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28791: an onException written as a route step, with no steps of its own but with an option that tells what to
 * do with the exception (handled, continued, the redelivery options), must not take the steps after it in flow mode:
 * they stay in the route, as in the XML DSL, and as the YAML dump of a Java or XML route with a route scoped
 * onException writes them. The schema does not allow onException as a route step (it belongs at the top level or in a
 * routeConfiguration), so these routes are loaded without schema validation, as the routes loader does.
 */
class RouteScopedOnExceptionStepTest extends YamlTestSupport {

    @Test
    void stepsAfterOnExceptionWithoutStepsStayInTheRoute() throws Exception {
        context.getRegistry().bind("myFailingProcessor", new MyFailingProcessor());

        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - log: "got ${body}"
                        - onException:
                            exception:
                              - org.apache.camel.dsl.yaml.support.model.MyException
                            handled:
                              constant: "true"
                        - filter:
                            simple: "${body} == 'boom'"
                            steps:
                              - process:
                                  ref: "myFailingProcessor"
                        - to: "mock:result"
                - route:
                    id: r2
                    from:
                      uri: "direct:other"
                      steps:
                        - process:
                            ref: "myFailingProcessor"
                """);

        // the steps after the onException are steps of the route (the route is prepared: the onException is first)
        var outputs = context.getRouteDefinition("r1").getOutputs();
        assertThat(outputs).extracting(Object::getClass).containsExactly(
                OnExceptionDefinition.class, LogDefinition.class, FilterDefinition.class, ToDefinition.class);
        assertThat(outputs.get(0).getOutputs()).isEmpty();

        withMock("mock:result", mock -> mock.expectedBodiesReceived("ok"));

        context.start();

        // a normal message runs the rest of the route
        assertThat(send("direct:start", "ok").getException()).isNull();
        // a failing message is handled by the onException of the route
        assertThat(send("direct:start", "boom").getException()).isNull();
        // the onException applies to its own route only
        assertThat(send("direct:other", "other").getException()).isInstanceOf(MyException.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void onExceptionWithoutStepsAsFirstStep() throws Exception {
        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - onException:
                            exception:
                              - java.lang.Exception
                            handled:
                              constant: "true"
                        - to: "mock:result"
                """);

        withMock("mock:result", mock -> mock.expectedBodiesReceived("ok"));

        // the route used to fail to start, as the to was taken by the onException and the route had no outputs
        context.start();

        assertThat(send("direct:start", "ok").getException()).isNull();

        MockEndpoint.assertIsSatisfied(context);
    }

    // an onException with no option and no steps is not configured without steps, so in flow mode it keeps taking the
    // steps after it, which is the only way such a route starts
    @Test
    void onExceptionWithoutOptionsKeepsTakingTheStepsAfterIt() throws Exception {
        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - throwException:
                            exceptionType: org.apache.camel.dsl.yaml.support.model.MyException
                            message: boom
                        - onException:
                            exception:
                              - org.apache.camel.dsl.yaml.support.model.MyException
                        - to: "mock:error"
                """);

        var outputs = context.getRouteDefinition("r1").getOutputs();
        assertThat(outputs).extracting(Object::getClass).containsExactly(
                OnExceptionDefinition.class, ThrowExceptionDefinition.class);
        assertThat(outputs.get(0).getOutputs()).singleElement().isInstanceOf(ToDefinition.class);

        withMock("mock:error", mock -> mock.expectedBodiesReceived("x"));

        context.start();

        // the to is the step of the onException, which does not handle the exception
        assertThat(send("direct:start", "x").getException()).isInstanceOf(MyException.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    // a transacted or a policy with no steps of its own wraps the rest of the route, but an onException after it stays
    // a step of the route, as in the XML DSL, with or without steps of its own
    @ParameterizedTest
    @CsvSource({ "transacted,false", "transacted,true", "policy,false", "policy,true" })
    void onExceptionAfterWrappingEipWithoutStepsIsNotWrapped(String eip, boolean withSteps) throws Exception {
        context.getRegistry().bind("myPolicy", new Policy() {
            @Override
            public void beforeWrap(Route route, NamedNode definition) {
                // noop
            }

            @Override
            public Processor wrap(Route route, Processor processor) {
                return processor;
            }
        });

        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - %s:
                            ref: "myPolicy"
                        - onException:
                            exception:
                              - org.apache.camel.dsl.yaml.support.model.MyException
                            handled:
                              constant: "true"
                %s
                        - filter:
                            simple: "${body} == 'boom'"
                            steps:
                              - throwException:
                                  exceptionType: org.apache.camel.dsl.yaml.support.model.MyException
                                  message: boom
                        - to: "mock:result"
                """.formatted(eip, withSteps ? "            steps:\n              - to: \"mock:error\"" : ""));

        // the onException is a step of the route, and the transacted or policy has the other steps
        var outputs = context.getRouteDefinition("r1").getOutputs();
        assertThat(outputs).extracting(Object::getClass).containsExactly(
                OnExceptionDefinition.class, "policy".equals(eip) ? PolicyDefinition.class : TransactedDefinition.class);
        assertThat(outputs.get(1).getOutputs()).extracting(Object::getClass).containsExactly(
                FilterDefinition.class, ToDefinition.class);

        withMock("mock:result", mock -> mock.expectedBodiesReceived("ok"));
        withMock("mock:error", mock -> mock.expectedMessageCount(withSteps ? 1 : 0));

        context.start();

        assertThat(send("direct:start", "ok").getException()).isNull();
        assertThat(send("direct:start", "boom").getException()).isNull();

        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void javaRouteWithRouteScopedOnExceptionLoadsBackFromItsYamlDump(boolean prepared) throws Exception {
        RouteBuilder builder = new RouteBuilder(context) {
            @Override
            public void configure() {
                from("direct:start").routeId("r1")
                        .log("got ${body}")
                        .onException(MyException.class).handled(true).end()
                        .filter(simple("${body} == 'boom'"))
                            .throwException(MyException.class, "boom")
                        .end()
                        .setBody(constant("done"))
                        .to("mock:result");
            }
        };
        RoutesDefinition routes;
        if (prepared) {
            // adding the routes prepares them: the onException is moved to the start of the route
            context.addRoutes(builder);
            routes = new RoutesDefinition();
            routes.getRoutes().add(context.getRouteDefinition("r1"));
        } else {
            // the route as written: the onException comes after the log
            builder.configure();
            routes = builder.getRouteCollection();
        }
        assertThat(routes.getRoutes()).singleElement().extracting(RouteDefinition::isPrepared).isEqualTo(prepared);
        String yaml = new LwModelToYAMLDumper().dumpModelAsYaml(context, routes, false, true, false, false);

        // the onException is written as a step of the route, with no steps of its own
        assertThat(yaml).contains("- onException:").doesNotStartWith("- onException:");

        context.removeRouteDefinitions(List.copyOf(context.getRouteDefinitions()));
        loadRoutesNoValidate(yaml);

        RouteDefinition route = context.getRouteDefinition("r1");
        assertThat(route.getOutputs()).extracting(Object::getClass).containsExactly(
                OnExceptionDefinition.class, LogDefinition.class, FilterDefinition.class, SetBodyDefinition.class,
                ToDefinition.class);
        OnExceptionDefinition onException = (OnExceptionDefinition) route.getOutputs().get(0);
        assertThat(onException.getOutputs()).isEmpty();
        assertThat(onException.isRouteScoped()).isTrue();

        withMock("mock:result", mock -> mock.expectedBodiesReceived("done"));

        context.start();

        assertThat(send("direct:start", "ok").getException()).isNull();
        assertThat(send("direct:start", "boom").getException()).isNull();

        MockEndpoint.assertIsSatisfied(context);
    }

    // onCompletion and the interceptors are not complete without steps of their own, so in flow mode they keep taking
    // the steps after them
    @ParameterizedTest
    @ValueSource(strings = {
            "onCompletion: {}",
            "intercept: {}",
            "interceptFrom: {}",
            "interceptSendToEndpoint:\n    uri: \"mock:other\"" })
    void eipThatNeedsStepsKeepsTakingTheStepsAfterIt(String eip) throws Exception {
        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - log: "got ${body}"
                        - %s
                        - setBody:
                            constant: "done"
                        - to: "mock:result"
                """.formatted(eip.replace("\n", "\n" + " ".repeat(10))));

        // the setBody and the to are steps of the EIP, not of the route
        var outputs = context.getRouteDefinition("r1").getOutputs();
        assertThat(outputs).hasSize(2);
        assertThat(outputs).noneMatch(o -> o instanceof SetBodyDefinition || o instanceof ToDefinition);
    }

    @Test
    void onExceptionNestedInAnotherEipIsRejected() {
        assertThatThrownBy(() -> loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - filter:
                            simple: "${body} == 'x'"
                            steps:
                              - onException:
                                  exception:
                                    - java.lang.Exception
                                  handled:
                                    constant: "true"
                              - to: "mock:result"
                """))
                .hasStackTraceContaining("The output must be added as top-level on the route");
    }

    // the steps of the compact notation and of the from of a route template are the steps of a route as well
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void stepsAfterOnExceptionWithoutStepsStayInTheRouteOfFromAndRouteTemplate(boolean template) throws Exception {
        String steps = """
                    from:
                      uri: "direct:start"
                      steps:
                        - log: "got ${body}"
                        - onException:
                            exception:
                              - org.apache.camel.dsl.yaml.support.model.MyException
                            handled:
                              constant: "true"
                        - filter:
                            simple: "${body} == 'boom'"
                            steps:
                              - throwException:
                                  exceptionType: org.apache.camel.dsl.yaml.support.model.MyException
                                  message: boom
                        - to: "mock:result"
                """;
        if (template) {
            loadRoutesNoValidate("""
                    - routeTemplate:
                        id: myTemplate
                    %s
                    - templatedRoute:
                        routeTemplateRef: myTemplate
                        routeId: r1
                    """.formatted(steps.stripTrailing()));
        } else {
            // the compact notation: from at the top level
            loadRoutesNoValidate("- " + steps.stripLeading());
        }

        withMock("mock:result", mock -> mock.expectedBodiesReceived("ok"));

        context.start();

        assertThat(send("direct:start", "ok").getException()).isNull();
        assertThat(send("direct:start", "boom").getException()).isNull();

        MockEndpoint.assertIsSatisfied(context);
    }

    // inside the explicit steps of an EIP, an onException is not a step of the route: this only pins that flow mode is
    // unchanged there, it is not the intended semantics (the XML DSL keeps the steps after it as siblings, and in either
    // DSL such a nested onException does not handle the exceptions of the route)
    @Test
    void onExceptionInExplicitTransactedStepsIsUnchanged() throws Exception {
        loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - transacted:
                            ref: "myPolicy"
                            steps:
                              - log: "got ${body}"
                              - onException:
                                  exception:
                                    - java.lang.Exception
                                  handled:
                                    constant: "true"
                              - to: "mock:error"
                """);

        var transacted = context.getRouteDefinition("r1").getOutputs().get(0);
        assertThat(transacted.getOutputs()).extracting(Object::getClass).containsExactly(
                LogDefinition.class, OnExceptionDefinition.class);
        assertThat(transacted.getOutputs().get(1).getOutputs()).singleElement().isInstanceOf(ToDefinition.class);
    }

    // an onException after EIPs that took the steps after them in flow mode, which are not all wrapping the rest of the
    // route (a policy in a saga), is not a step of the route: it is still rejected
    @Test
    void onExceptionAfterPolicyInSagaIsRejected() {
        assertThatThrownBy(() -> loadRoutesNoValidate("""
                - route:
                    id: r1
                    from:
                      uri: "direct:start"
                      steps:
                        - saga: {}
                        - policy:
                            ref: "myPolicy"
                        - onException:
                            exception:
                              - java.lang.Exception
                            handled:
                              constant: "true"
                        - to: "mock:result"
                """))
                .hasStackTraceContaining("The output must be added as top-level on the route");
    }

    private Exchange send(String uri, Object body) throws Exception {
        try (FluentProducerTemplate template = context.createFluentProducerTemplate()) {
            return template.to(uri).withBody(body).send();
        }
    }
}
