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
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.dsl.yaml.support.model.MyFailingProcessor;
import org.apache.camel.model.errorhandler.DeadLetterChannelDefinition;
import org.apache.camel.model.errorhandler.DefaultErrorHandlerDefinition;
import org.apache.camel.model.errorhandler.NoErrorHandlerDefinition;
import org.apache.camel.model.errorhandler.RefErrorHandlerDefinition;
import org.apache.camel.model.errorhandler.SpringTransactionErrorHandlerDefinition;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorHandlerTest extends YamlTestSupport {

    @Test
    void errorHandlerRefWithBean() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myFailingProcessor
                        type: %s
                      - name: myErrorHandler
                        type: org.apache.camel.model.errorhandler.DeadLetterChannelDefinition
                        properties:
                          dead-letter-uri: "mock:on-error"
                          redelivery-delay: 0
                    - errorHandler:
                        refErrorHandler:
                          ref: "myErrorHandler"
                    - from:
                        uri: "direct:start"
                        steps:
                          - process:
                              ref: "myFailingProcessor"
                """.formatted(MyFailingProcessor.class.getName()));

        withMock("mock:on-error", mock -> mock.expectedMessageCount(1));

        context.start();

        withTemplate(t -> t.to("direct:start").withBody("hello").send());

        assertThat(routeErrorHandler()).isInstanceOf(RefErrorHandlerDefinition.class);
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void errorHandlerRef() throws Exception {
        loadRoutes("""
                    - errorHandler:
                        refErrorHandler:
                          ref: "myErrorHandler"
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        assertThat(routeErrorHandler()).isInstanceOf(RefErrorHandlerDefinition.class);

        RefErrorHandlerDefinition errorHandler
                = (RefErrorHandlerDefinition) routeErrorHandler();
        assertThat(errorHandler.getRef()).isEqualTo("myErrorHandler");
    }

    @Test
    void errorHandlerRefInlined() throws Exception {
        loadRoutes("""
                    - errorHandler:
                        refErrorHandler: "myErrorHandler"
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        assertThat(routeErrorHandler()).isInstanceOf(RefErrorHandlerDefinition.class);

        RefErrorHandlerDefinition errorHandler
                = (RefErrorHandlerDefinition) routeErrorHandler();
        assertThat(errorHandler.getRef()).isEqualTo("myErrorHandler");
    }

    @Test
    void errorHandlerDeadLetterChannel() throws Exception {
        loadRoutes("""
                    - errorHandler:
                        deadLetterChannel:
                          deadLetterUri: "mock:on-error"
                          redeliveryPolicy:
                            maximumRedeliveries: 3
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        context.start();

        assertThat(routeErrorHandler()).isInstanceOf(DeadLetterChannelDefinition.class);

        DeadLetterChannelDefinition errorHandler
                = (DeadLetterChannelDefinition) routeErrorHandler();
        assertThat(errorHandler.getDeadLetterUri()).isEqualTo("mock:on-error");
        assertThat(errorHandler.getRedeliveryPolicy().getMaximumRedeliveries()).isEqualTo("3");
    }

    @Test
    void errorHandlerDefaultErrorHandler() throws Exception {
        loadRoutes("""
                    - errorHandler:
                        defaultErrorHandler:
                          useOriginalMessage: true
                          redeliveryPolicy:
                            maximumRedeliveries: 2
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        context.start();

        assertThat(routeErrorHandler())
                .isInstanceOf(DefaultErrorHandlerDefinition.class);

        DefaultErrorHandlerDefinition errorHandler
                = (DefaultErrorHandlerDefinition) routeErrorHandler();
        assertThat(errorHandler.getUseOriginalMessage()).isEqualTo("true");
        assertThat(errorHandler.getRedeliveryPolicy().getMaximumRedeliveries()).isEqualTo("2");
    }

    @Test
    void errorHandlerNo() throws Exception {
        loadRoutes("""
                    - errorHandler:
                        noErrorHandler: {}
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        context.start();

        assertThat(routeErrorHandler()).isInstanceOf(NoErrorHandlerDefinition.class);
    }

    @Test
    void errorHandlerRedeliveryPolicyRef() throws Exception {
        loadRoutes("""
                    - beans:
                      - name: myFailingProcessor
                        type: %s
                      - name: myPolicy
                        type: org.apache.camel.processor.errorhandler.RedeliveryPolicy
                        properties:
                          maximumRedeliveries: 3
                          logStackTrace: true
                    - errorHandler:
                        defaultErrorHandler:
                          useOriginalMessage: true
                          redeliveryPolicyRef: myPolicy
                    - from:
                        uri: "direct:start"
                        steps:
                          - process:
                              ref: "myFailingProcessor"
                """.formatted(MyFailingProcessor.class.getName()));

        context.start();

        assertThat(routeErrorHandler())
                .isInstanceOf(DefaultErrorHandlerDefinition.class);

        DefaultErrorHandlerDefinition errorHandler
                = (DefaultErrorHandlerDefinition) routeErrorHandler();
        assertThat(errorHandler.getUseOriginalMessage()).isEqualTo("true");
        assertThat(errorHandler.hasRedeliveryPolicy()).isFalse();
        assertThat(errorHandler.getRedeliveryPolicyRef()).isEqualTo("myPolicy");
    }

    @Test
    void errorHandlerSpringTransactionErrorHandler() throws Exception {
        loadRoutesNoValidate("""
                    - errorHandler:
                        springTransactionErrorHandler:
                          transactedPolicyRef: "myTxPolicy"
                    - route:
                        from:
                          uri: "direct:start"
                          steps:
                            - to:
                                uri: "mock:result"
                """);

        context.start();

        assertThat(routeErrorHandler())
                .isInstanceOf(SpringTransactionErrorHandlerDefinition.class);

        SpringTransactionErrorHandlerDefinition errorHandler
                = (SpringTransactionErrorHandlerDefinition) routeErrorHandler();
        assertThat(errorHandler.getTransactedPolicyRef()).isEqualTo("myTxPolicy");
    }

    @Test
    void errorDuplicateErrorHandler() {
        var route = """
                    - errorHandler:
                        defaultErrorHandler:
                          useOriginalMessage: true
                          redeliveryPolicy:
                            maximumRedeliveries: 2
                        deadLetterChannel:
                          deadLetterUri: "mock:on-error"
                          redeliveryPolicy:
                            maximumRedeliveries: 3
                """;

        try {
            loadRoutes(route);
            Assertions.fail("Should have thrown exception");
        } catch (Exception e) {
            assertThat(e.getMessage().contains("2 are valid")).isTrue();
        }
    }

    @Test
    void errorHandlerIsForTheRoutesOfItsFileOnly() throws Exception {
        // CAMEL-28956: it was set on the CamelContext, so it was for the routes of all files
        String withErrorHandler = """
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:dead
                - route:
                    id: a
                    from:
                      uri: direct:a
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: a
                - route:
                    id: own
                    errorHandler:
                      noErrorHandler: {}
                    from:
                      uri: direct:own
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: own
                """;
        String other = """
                - route:
                    id: b
                    from:
                      uri: direct:b
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: b
                """;
        // whatever the order of the files
        loadRoutes(other, withErrorHandler);
        loadRoutesExt("yaml", other.replace("id: b", "id: c").replace("direct:b", "direct:c")
                .replace("message: b", "message: c"));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:java").routeId("java").throwException(new IllegalStateException("java"));
            }
        });

        withMock("mock:dead", mock -> mock.expectedMessageCount(1));
        context.start();

        withTemplate(t -> assertThat(t.to("direct:a").withBody("hello").send().getException()).isNull());
        for (String name : List.of("own", "b", "c", "java")) {
            withTemplate(t -> assertThat(t.to("direct:" + name).withBody("hello").send().getException())
                    .as(name).hasMessage(name));
        }
        MockEndpoint.assertIsSatisfied(context);
        assertThat(context.getCamelContextExtension().getErrorHandlerFactory()).isNull();
    }

    @Test
    void errorHandlerAfterTheRoutesOfTheFile() throws Exception {
        loadRoutes("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - to:
                            uri: mock:result
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:dead
                """);
        context.start();

        assertThat(routeErrorHandler()).isInstanceOf(DeadLetterChannelDefinition.class);
    }

    @Test
    void errorHandlerOfTheFileReplacesTheOneOfTheContext() throws Exception {
        context.getCamelContextExtension().setErrorHandlerFactory(new NoErrorHandlerDefinition());
        loadRoutes("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - to:
                            uri: mock:result
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:dead
                """);
        context.start();

        assertThat(routeErrorHandler()).isInstanceOf(DeadLetterChannelDefinition.class);
    }

    @Test
    void errorHandlerOfTheFileIsForItsRouteTemplates() throws Exception {
        loadRoutes("""
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:dead
                - routeTemplate:
                    id: myTemplate
                    parameters:
                      - name: name
                    route:
                      from:
                        uri: "direct:{{name}}"
                        steps:
                          - throwException:
                              exceptionType: java.lang.IllegalStateException
                              message: failed
                """, """
                - templatedRoute:
                    routeTemplateRef: myTemplate
                    routeId: fromTemplate
                    parameters:
                      - name: name
                        value: templated
                """);
        withMock("mock:dead", mock -> mock.expectedMessageCount(1));
        context.start();

        withTemplate(t -> t.to("direct:templated").withBody("hello").send());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void errorHandlerForTheRoutesOfAllFilesIsInARouteConfiguration() throws Exception {
        String route = """
                - route:
                    from:
                      uri: direct:%s
                      steps:
                        - throwException:
                            exceptionType: java.lang.IllegalStateException
                            message: failed
                """;
        loadRoutes("""
                - routeConfiguration:
                    errorHandler:
                      deadLetterChannel:
                        deadLetterUri: mock:all
                """, route.formatted("a"), """
                - errorHandler:
                    deadLetterChannel:
                      deadLetterUri: mock:own
                """ + route.formatted("b"));
        withMock("mock:all", mock -> mock.expectedMessageCount(1));
        // the errorHandler of the file is before the one of the route configuration, as in a RouteBuilder in Java
        withMock("mock:own", mock -> mock.expectedMessageCount(1));
        context.start();

        withTemplate(t -> t.to("direct:a").withBody("hello").send());
        withTemplate(t -> t.to("direct:b").withBody("hello").send());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void whatIsForNoRouteOfItsFileLogsAWarning() throws Exception {
        List<String> warnings = new CopyOnWriteArrayList<>();
        AbstractAppender appender = new AbstractAppender(
                "not-used-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String message = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && message.contains("is not used")) {
                    warnings.add(message);
                }
            }
        };
        appender.start();
        LoggerContext logging = (LoggerContext) LogManager.getContext(false);
        logging.getConfiguration().getRootLogger().addAppender(appender, Level.WARN, null);
        logging.updateLoggers();
        try {
            String route = """
                    - route:
                        from:
                          uri: direct:start
                          steps:
                            - to:
                                uri: mock:result
                    """;
            String errorHandler = """
                    - errorHandler:
                        deadLetterChannel:
                          deadLetterUri: mock:dead
                    """;
            String onException = """
                    - onException:
                        exception:
                          - java.lang.Exception
                        steps:
                          - to:
                              uri: mock:error
                    """;
            loadRoutes(route + errorHandler, onException + route.replace("direct:start", "direct:other"));
            assertThat(warnings).isEmpty();

            loadRoutes(errorHandler + onException);
            assertThat(warnings).singleElement().asString()
                    .startsWith("The onException, errorHandler in ").contains("route-0.yaml is not used")
                    .contains("Use a route configuration without an id");
        } finally {
            logging.getConfiguration().getRootLogger().removeAppender(appender.getName());
            logging.updateLoggers();
            appender.stop();
        }
    }

    /** The error handler of the only route. */
    private ErrorHandlerFactory routeErrorHandler() {
        assertThat(context.getRouteDefinitions()).hasSize(1);
        return context.getRouteDefinitions().get(0).getErrorHandlerFactory();
    }
}
