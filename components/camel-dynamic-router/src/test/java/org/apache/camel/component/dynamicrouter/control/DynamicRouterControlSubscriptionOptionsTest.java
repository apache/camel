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
package org.apache.camel.component.dynamicrouter.control;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.apache.camel.test.infra.core.annotations.ContextFixture;
import org.apache.camel.test.infra.core.annotations.RouteFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.ERROR_INVALID_PRIORITY;
import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.ERROR_NO_PRIORITY;
import static org.apache.camel.component.dynamicrouter.control.DynamicRouterControlConstants.ERROR_NO_SUBSCRIPTION_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The subscription options of the control endpoint: a generated subscription ID, the predicateBean option, a missing or
 * invalid priority, and the onPrepareProcessor option of the Dynamic Router.
 */
public class DynamicRouterControlSubscriptionOptionsTest {

    @RegisterExtension
    static CamelContextExtension contextExtension = new DefaultCamelContextExtension();

    CamelContext context;

    ProducerTemplate template;

    @ContextFixture
    public void bindBeans(CamelContext context) {
        Predicate onlyFoo = exchange -> "foo".equals(exchange.getMessage().getBody(String.class));
        context.getRegistry().bind("onlyFoo", Predicate.class, onlyFoo);
        Processor prepare = exchange -> exchange.getMessage().setHeader("prepared", true);
        context.getRegistry().bind("prepare", Processor.class, prepare);
    }

    @RouteFixture
    public void createRouteBuilder(CamelContext context) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:subscribeWithoutId")
                        .to("dynamic-router-control:subscribe?subscribeChannel=generated"
                            + "&destinationUri=mock:generated&priority=1&predicate=true");
                from("direct:generated").to("dynamic-router:generated?recipientMode=allMatch");

                from("direct:subscribeWithPredicateBean")
                        .to("dynamic-router-control:subscribe?subscribeChannel=bean&subscriptionId=onlyFoo"
                            + "&destinationUri=mock:bean&priority=1&predicateBean=#onlyFoo");
                from("direct:bean").to("dynamic-router:bean");

                from("direct:subscribeWithoutPriority")
                        .to("dynamic-router-control:subscribe?subscribeChannel=noPriority&subscriptionId=a"
                            + "&destinationUri=mock:noPriority&predicate=true");

                from("direct:updateWithoutId")
                        .to("dynamic-router-control:update?subscribeChannel=generated"
                            + "&destinationUri=mock:generated&priority=1&predicate=true");
                from("direct:unsubscribeWithoutId")
                        .to("dynamic-router-control:unsubscribe?subscribeChannel=generated");

                from("direct:subscribePrepare")
                        .to("dynamic-router-control:subscribe?subscribeChannel=prepare&subscriptionId=all"
                            + "&destinationUri=mock:prepare&priority=1&predicate=true");
                from("direct:prepare").to("dynamic-router:prepare?onPrepareProcessor=#prepare");
            }
        });
    }

    @BeforeEach
    void setUp() {
        context = contextExtension.getContext();
        template = contextExtension.getProducerTemplate();
        MockEndpoint.resetMocks(context);
    }

    @Test
    void subscribeWithoutIdGeneratesId() throws Exception {
        String first = template.requestBody("direct:subscribeWithoutId", "", String.class);
        String second = template.requestBody("direct:subscribeWithoutId", "", String.class);
        assertTrue(first != null && !first.isBlank(), "a subscription ID is generated");
        assertNotEquals(first, second);

        MockEndpoint mock = contextExtension.getMockEndpoint("mock:generated");
        mock.expectedBodiesReceived("hello", "hello");
        template.sendBody("direct:generated", "hello");
        mock.assertIsSatisfied();
    }

    @Test
    void updateAndUnsubscribeNeedSubscriptionId() {
        CamelExecutionException update = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:updateWithoutId", ""));
        assertInstanceOf(IllegalArgumentException.class, update.getCause());
        assertEquals(String.format(ERROR_NO_SUBSCRIPTION_ID, "update"), update.getCause().getMessage());

        CamelExecutionException unsubscribe = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:unsubscribeWithoutId", ""));
        assertInstanceOf(IllegalArgumentException.class, unsubscribe.getCause());
        assertEquals(String.format(ERROR_NO_SUBSCRIPTION_ID, "remove"), unsubscribe.getCause().getMessage());
    }

    @Test
    void predicateBeanOptionIsUsed() throws Exception {
        // the body is not a Predicate: the predicateBean of the endpoint is the predicate of the subscription
        assertEquals("onlyFoo", template.requestBody("direct:subscribeWithPredicateBean", "not a predicate"));

        MockEndpoint mock = contextExtension.getMockEndpoint("mock:bean");
        mock.expectedBodiesReceived("foo");
        template.sendBody("direct:bean", "bar");
        template.sendBody("direct:bean", "foo");
        mock.assertIsSatisfied();
    }

    @Test
    void missingPriorityFails() {
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:subscribeWithoutPriority", ""));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals(ERROR_NO_PRIORITY, ex.getCause().getMessage());
    }

    @Test
    void invalidPriorityHeaderFails() {
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:subscribeWithoutPriority", "",
                        DynamicRouterControlConstants.CONTROL_PRIORITY, "high"));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals(String.format(ERROR_INVALID_PRIORITY, "high"), ex.getCause().getMessage());
    }

    @Test
    void onPrepareProcessorIsUsed() throws Exception {
        template.sendBody("direct:subscribePrepare", "");

        MockEndpoint mock = contextExtension.getMockEndpoint("mock:prepare");
        mock.expectedBodiesReceived("hello");
        mock.expectedHeaderReceived("prepared", true);
        template.sendBody("direct:prepare", "hello");
        mock.assertIsSatisfied();
    }
}
