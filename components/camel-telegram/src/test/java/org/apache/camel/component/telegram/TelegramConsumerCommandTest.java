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
package org.apache.camel.component.telegram;

import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.telegram.util.TelegramMockRoutes;
import org.apache.camel.component.telegram.util.TelegramTestSupport;
import org.apache.camel.component.telegram.util.TelegramTestUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Tests the CamelTelegramCommand header of received messages.
 */
public class TelegramConsumerCommandTest extends TelegramTestSupport {

    @EndpointInject("mock:telegram")
    private MockEndpoint endpoint;

    @Test
    public void testCommandAtTheStartOfTheMessage() throws Exception {
        endpoint.expectedMinimumMessageCount(2);
        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = endpoint.getExchanges().get(0);
        assertEquals("/start@CamelDevelopmentBot", exchange.getIn().getHeader(TelegramConstants.TELEGRAM_COMMAND));
        assertEquals("/start@CamelDevelopmentBot hello", exchange.getIn().getBody(String.class));
    }

    @Test
    public void testCommandInsideTheTextIsNotACommandOfTheMessage() throws Exception {
        endpoint.expectedMinimumMessageCount(2);
        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = endpoint.getExchanges().get(1);
        assertFalse(exchange.getIn().getHeaders().containsKey(TelegramConstants.TELEGRAM_COMMAND));
    }

    @Override
    protected RoutesBuilder[] createRouteBuilders() {
        return new RoutesBuilder[] {
                getMockRoutes(),
                new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("telegram:bots?authorizationToken=mock-token")
                                .to("mock:telegram");
                    }
                } };
    }

    @Override
    protected TelegramMockRoutes createMockRoutes() {
        return new TelegramMockRoutes(port.getPort())
                .addEndpoint(
                        "getUpdates",
                        "GET",
                        String.class,
                        TelegramTestUtil.stringResource("messages/updates-command.json"),
                        TelegramTestUtil.stringResource("messages/updates-empty.json"));
    }
}
