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
package org.apache.camel.reifier;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Predicate;
import org.apache.camel.builder.Builder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.ValueBuilder;
import org.apache.camel.component.log.ConsumingAppender;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.model.validator.PredicateValidatorDefinition;
import org.apache.camel.processor.aggregate.UseLatestAggregationStrategy;
import org.apache.camel.reifier.validator.ValidatorReifier;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A constant is used as written, so a Simple function in it reaches the message as text. The route still starts, and a
 * WARN names simple.
 */
public class ConstantWithSimpleWarningTest extends ContextTestSupport {

    private static final String LOGGER = AbstractReifier.class.getName();
    private static final String APPENDER = "ConstantWithSimpleWarningTest";

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private Appender appender;

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @BeforeEach
    public void captureWarnings() {
        // test classes run in parallel in one JVM: keep only the WARNs about the routes of this test
        appender = ConsumingAppender.newAppender(LOGGER, APPENDER, Level.WARN, event -> {
            String message = event.getMessage().getFormattedMessage();
            if (event.getLevel().isMoreSpecificThan(Level.WARN) && message.contains("constant-with-simple-")) {
                warnings.add(message);
            }
        });
        // the routes the tests add are created at once in a started context
        context.start();
    }

    @AfterEach
    public void stopCapture() {
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().removeLogger(LOGGER);
        logging.updateLoggers();
        appender.stop();
    }

    @Test
    public void simpleFunctionInConstantWarnsOnceAndIsUsedAsWritten() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:body").routeId("constant-with-simple-body")
                        .setBody(constant("password=secret sku ${header.sku} ${header.size}"));
            }
        });

        assertThat(warnings).singleElement().asString()
                .contains("in route constant-with-simple-body", "${header.sku}", "Use simple")
                // the rest of the constant may be a secret
                .doesNotContain("secret");

        for (int i = 0; i < 2; i++) {
            assertThat(template.requestBodyAndHeader("direct:body", "hello", "sku", "1", String.class))
                    .isEqualTo("password=secret sku ${header.sku} ${header.size}");
        }
        // the WARN comes once, when the route is created, not for each message
        assertThat(warnings).hasSize(1);
    }

    @Test
    public void predicateWarns() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:filter").routeId("constant-with-simple-filter")
                        .filter().constant("${header.ok}").to("mock:ok");
            }
        });

        assertThat(warnings).singleElement().asString().contains("constant-with-simple-filter", "${header.ok}");
    }

    @Test
    public void resultTypeWarns() throws Exception {
        addHeaderRoute("constant-with-simple-type", "greeting", "Hello ${body}", String.class);

        assertThat(warnings).singleElement().asString().contains("constant-with-simple-type", "${body}");
    }

    @Test
    public void alternativeSyntaxWarns() throws Exception {
        addHeaderRoute("constant-with-simple-alt", "greeting", "Hello $simple{body}", null);

        assertThat(warnings).singleElement().asString().contains("constant-with-simple-alt", "$simple{body}");
    }

    @Test
    public void resourceNameWarns() throws Exception {
        // the name of the resource is not evaluated either: the route fails to start, and the WARN tells why
        assertThatThrownBy(() -> addHeaderRoute("constant-with-simple-resource", "text",
                "resource:classpath:${header.name}.txt", String.class))
                .hasMessageContaining("Cannot load resource classpath:${header.name}.txt");

        assertThat(warnings).singleElement().asString().contains("constant-with-simple-resource", "${header.name}");
    }

    @Test
    public void templateTextDoesNotWarn() throws Exception {
        // the docs of the template components set the template like this, and the engine evaluates the function
        addHeaderRoute("constant-with-simple-template", "CamelVelocityTemplate", "Hi ${body}", null);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:templates").routeId("constant-with-simple-templates")
                        .setProperty("myTemplate", constant("Hi ${body}"))
                        .setVariable("TEMPLATE", constant("Hi ${body}"))
                        .setHeaders("CamelThymeleafTemplate", constant("Hi [(${body})]"))
                        .setVariables("mailTemplate", constant("Hi ${body}"));
            }
        });

        assertThat(warnings).isEmpty();
    }

    @Test
    public void everyNamedValueWarns() throws Exception {
        // only the name with template in it is left alone, also when the names are set together
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:named").routeId("constant-with-simple-named")
                        .setProperty("a", constant("${header.property}"))
                        .setVariable("b", constant("${header.variable}"))
                        .setHeaders("myTemplate", constant("${header.no}"), "c", constant("${header.headers}"))
                        .setVariables("myTemplate", constant("${header.no}"), "d", constant("${header.variables}"));
            }
        });

        assertThat(warnings).hasSize(4)
                .anySatisfy(w -> assertThat(w).contains("${header.property}"))
                .anySatisfy(w -> assertThat(w).contains("${header.variable}"))
                .anySatisfy(w -> assertThat(w).contains("${header.headers}"))
                .anySatisfy(w -> assertThat(w).contains("${header.variables}"));
    }

    @Test
    public void strayStartDoesNotLogTheTextAfterIt() throws Exception {
        addHeaderRoute("constant-with-simple-stray", "json", "{\"a\":\"b${c\",\"password\":\"secret\"}", null);

        assertThat(warnings).singleElement().asString().contains("has the expression ${c:").doesNotContain("secret");
    }

    @Test
    public void aggregateCompletionWarns() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:aggregate").routeId("constant-with-simple-aggregate")
                        .aggregate(constant(true), new UseLatestAggregationStrategy())
                        .completionPredicate(constant("${header.last}")).completionSize(constant("${header.size}"))
                        .to("mock:aggregate");
            }
        });

        assertThat(warnings).hasSize(2)
                .anySatisfy(w -> assertThat(w).contains("${header.last}"))
                .anySatisfy(w -> assertThat(w).contains("${header.size}"));
    }

    @Test
    public void onExceptionWarnsOnceForEachConstant() throws Exception {
        // an error handler is created for each step and exception class, which must not repeat the WARN
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(IOException.class, IllegalStateException.class)
                        .onWhen(constant("${header.when}"))
                        .retryWhile(constant("${header.retry}"))
                        .handled((Predicate) constant("${header.ok}"));

                from("direct:error").routeId("constant-with-simple-error")
                        .to("mock:a").to("mock:b").to("mock:c");
            }
        });

        assertThat(warnings).hasSize(3)
                .anySatisfy(w -> assertThat(w).contains("${header.when}"))
                .anySatisfy(w -> assertThat(w).contains("${header.retry}"))
                .anySatisfy(w -> assertThat(w).contains("${header.ok}"));
    }

    @Test
    public void constantWithoutRouteWarns() throws Exception {
        // a validator belongs to the CamelContext, so there is no route to name; XML and YAML set its constant like this
        PredicateValidatorDefinition definition = new PredicateValidatorDefinition();
        definition.setType("constant-with-simple");
        definition.setExpression(new ConstantExpression("${header.constant-with-simple-validator}"));

        ValidatorReifier.reifier(context, definition).createValidator().close();

        assertThat(warnings).singleElement().asString()
                .startsWith("The constant has the expression ${header.constant-with-simple-validator}");
    }

    @Test
    public void uriOfEnrichDoesNotWarn() throws Exception {
        // the uri is kept as a constant, and its component evaluates the function for each message
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:enrich").routeId("constant-with-simple-enrich")
                        .enrich("language:simple:Hello ${body}");
                from("direct:pollEnrich").routeId("constant-with-simple-poll")
                        .pollEnrich(fileUri("?doneFileName=${file:name}.done"));
            }
        });

        assertThat(warnings).isEmpty();
        assertThat(template.requestBody("direct:enrich", "World", String.class)).isEqualTo("Hello World");
    }

    @Test
    public void uriListDoesNotWarn() throws Exception {
        // as for enrich, the component evaluates the function for each message
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:recipientList").routeId("constant-with-simple-recipients")
                        .recipientList(constant("language:simple:Hello ${body}"));
                from("direct:routingSlip").routeId("constant-with-simple-slip")
                        .routingSlip(constant("language:simple:Hello ${body}"));
                // not called, as a constant never ends the dynamic router
                from("direct:dynamicRouter").routeId("constant-with-simple-router")
                        .dynamicRouter(constant("language:simple:Hello ${body}"));
            }
        });

        assertThat(warnings).isEmpty();
        assertThat(template.requestBody("direct:recipientList", "World", String.class)).isEqualTo("Hello World");
        assertThat(template.requestBody("direct:routingSlip", "World", String.class)).isEqualTo("Hello World");
    }

    @Test
    public void constantWithoutSimpleFunctionDoesNotWarn() throws Exception {
        addHeaderRoute("constant-with-simple-text", "a", "costs $5 {each}", null);
        addHeaderRoute("constant-with-simple-env", "b", "${HOME}/data", null);
        // simple evaluates it, and so does a header name
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:simple").routeId("constant-with-simple-none")
                        .setHeader("${header.name}", constant("x"))
                        // an object whose text has a function
                        .setHeader("c").constant(List.of("${body}"))
                        .setBody(simple("sku ${header.sku}"));
            }
        });

        assertThat(warnings).isEmpty();
    }

    private void addHeaderRoute(String routeId, String name, String value, Class<?> resultType) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:" + routeId).routeId(routeId)
                        .setHeader(name, resultType != null ? expression(value, resultType) : constant(value));
            }

            private ValueBuilder expression(String value, Class<?> resultType) {
                return Builder.constant(value, resultType);
            }
        });
    }
}
