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
package org.apache.camel.processor;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * No step of a route runs when the exchange failed before the first step, here as the input type is not valid.
 */
class RouteInputFailureTest extends ContextTestSupport {

    @ParameterizedTest
    @ValueSource(strings = {
            "default", "noErrorHandler", "redelivery", "onExceptionRedelivery", "doTry", "doTryNoErrorHandler", "transacted" })
    void noStepRuns(String route) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        getMockEndpoint("mock:dead").expectedMessageCount(0);

        Exchange exchange = template.send("direct:" + route, e -> {
            e.getMessage().setBody("abc");
            if ("transacted".equals(route)) {
                e.getExchangeExtension().setTransacted(true);
            }
        });

        assertInstanceOf(ValidationException.class, exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(strings = { "deadLetter", "doTryDeadLetter", "handled", "doTryHandled" })
    void theErrorHandlerGetsTheError(String route) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        MockEndpoint dead = getMockEndpoint("mock:dead");
        dead.expectedBodiesReceived("abc");
        dead.message(0).exchangeProperty(Exchange.EXCEPTION_CAUGHT).isInstanceOf(ValidationException.class);

        Exchange exchange = template.send("direct:" + route, e -> e.getMessage().setBody("abc"));

        assertNull(exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "completion", "completionNoErrorHandler", "completionHandled", "completionBeforeConsumer",
            "completionOnFailureOnly" })
    void onCompletionRuns(String route) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        getMockEndpoint("mock:completion").expectedMessageCount(1);

        template.send("direct:" + route, e -> e.getMessage().setBody("abc"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(strings = { "abc", "123" })
    void onCompletionRunsOnceWithContinued(String body) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(1);
        getMockEndpoint("mock:completion").expectedMessageCount(1);

        Exchange exchange = template.send("direct:completionContinued", e -> e.getMessage().setBody(body));

        assertNull(exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(strings = { "default", "redelivery", "noErrorHandler", "deadLetter" })
    void noStepRunsWhenCalledFromOnException(String route) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        getMockEndpoint("mock:dead").expectedMessageCount("deadLetter".equals(route) ? 1 : 0);

        // the exchange has a failure that was handled already
        template.send("direct:onExceptionCalls", e -> {
            e.getMessage().setBody("abc");
            e.getMessage().setHeader("route", route);
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void continuedRunsAllSteps() throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(2);

        Exchange exchange = template.send("direct:continued", e -> e.getMessage().setBody("abc"));

        assertNull(exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "default", "noErrorHandler", "redelivery", "onExceptionRedelivery", "doTry", "deadLetter", "handled",
            "continued" })
    void aValidMessageRunsAllSteps(String route) throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(2);
        getMockEndpoint("mock:dead").expectedMessageCount(0);

        Exchange exchange = template.send("direct:" + route, e -> e.getMessage().setBody("123"));

        assertNull(exchange.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                validator().type("number").withExpression(body().regex("[0-9]+"));

                from("direct:default").inputTypeWithValidate("number")
                        .to("mock:step").to("mock:step");
                from("direct:transacted").inputTypeWithValidate("number")
                        .to("mock:step").to("mock:step");
                from("direct:noErrorHandler").inputTypeWithValidate("number")
                        .errorHandler(noErrorHandler())
                        .to("mock:step").to("mock:step");
                from("direct:redelivery").inputTypeWithValidate("number")
                        .errorHandler(defaultErrorHandler().maximumRedeliveries(2).redeliveryDelay(0))
                        .to("mock:step").to("mock:step");
                from("direct:onExceptionRedelivery").inputTypeWithValidate("number")
                        .onException(ValidationException.class).maximumRedeliveries(2).redeliveryDelay(0).end()
                        .to("mock:step").to("mock:step");
                from("direct:doTry").inputTypeWithValidate("number")
                        .doTry().to("mock:step").doCatch(Exception.class).to("mock:step").end()
                        .to("mock:step");
                from("direct:doTryNoErrorHandler").inputTypeWithValidate("number")
                        .errorHandler(noErrorHandler())
                        .doTry().to("mock:step").doCatch(Exception.class).to("mock:step").end()
                        .to("mock:step");
                from("direct:deadLetter").inputTypeWithValidate("number")
                        .errorHandler(deadLetterChannel("mock:dead").maximumRedeliveries(2).redeliveryDelay(0))
                        .to("mock:step").to("mock:step");
                from("direct:doTryDeadLetter").inputTypeWithValidate("number")
                        .errorHandler(deadLetterChannel("mock:dead"))
                        .doTry().to("mock:step").doCatch(Exception.class).to("mock:step").end();
                from("direct:handled").inputTypeWithValidate("number")
                        .onException(ValidationException.class).handled(true).to("mock:dead").end()
                        .to("mock:step").to("mock:step");
                from("direct:doTryHandled").inputTypeWithValidate("number")
                        .onException(ValidationException.class).handled(true).to("mock:dead").end()
                        .doTry().to("mock:step").doCatch(Exception.class).to("mock:step").end();
                from("direct:continued").inputTypeWithValidate("number")
                        .onException(ValidationException.class).continued(true).end()
                        .to("mock:step").to("mock:step");

                from("direct:onExceptionCalls")
                        .onException(IllegalArgumentException.class).handled(true).toD("direct:${header.route}").end()
                        .throwException(new IllegalArgumentException("Forced"));

                from("direct:completion").inputTypeWithValidate("number")
                        .onCompletion().to("mock:completion").end()
                        .to("mock:step");
                from("direct:completionNoErrorHandler").inputTypeWithValidate("number")
                        .errorHandler(noErrorHandler())
                        .onCompletion().to("mock:completion").end()
                        .to("mock:step");
                from("direct:completionHandled").inputTypeWithValidate("number")
                        .onException(ValidationException.class).handled(true).to("mock:dead").end()
                        .onCompletion().to("mock:completion").end()
                        .to("mock:step");
                from("direct:completionBeforeConsumer").inputTypeWithValidate("number")
                        .onCompletion().modeBeforeConsumer().to("mock:completion").end()
                        .to("mock:step");
                from("direct:completionOnFailureOnly").inputTypeWithValidate("number")
                        .onCompletion().onFailureOnly().to("mock:completion").end()
                        .to("mock:step");
                from("direct:completionContinued").inputTypeWithValidate("number")
                        .onException(ValidationException.class).continued(true).end()
                        .onCompletion().to("mock:completion").end()
                        .to("mock:step");
            }
        };
    }
}
