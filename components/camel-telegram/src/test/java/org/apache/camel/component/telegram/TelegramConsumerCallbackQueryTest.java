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
import org.apache.camel.component.telegram.model.IncomingCallbackQuery;
import org.apache.camel.component.telegram.util.TelegramMockRoutes;
import org.apache.camel.component.telegram.util.TelegramTestSupport;
import org.apache.camel.component.telegram.util.TelegramTestUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests the reception of callback queries, from a button of a message and from a button of an inline message.
 */
public class TelegramConsumerCallbackQueryTest extends TelegramTestSupport {

    @EndpointInject("mock:telegram")
    private MockEndpoint endpoint;

    @Test
    public void testCallbackQueryOfAMessageSetsTheChatId() throws Exception {
        endpoint.expectedMinimumMessageCount(2);
        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = endpoint.getExchanges().get(0);
        IncomingCallbackQuery query = exchange.getIn().getBody(IncomingCallbackQuery.class);
        assertNotNull(query);
        assertEquals("test data", query.getData());
        assertEquals("1585844777", exchange.getIn().getHeader(TelegramConstants.TELEGRAM_CHAT_ID));
    }

    @Test
    public void testCallbackQueryOfAnInlineMessageHasNoChatId() throws Exception {
        endpoint.expectedMinimumMessageCount(2);
        MockEndpoint.assertIsSatisfied(context);

        Exchange exchange = endpoint.getExchanges().get(1);
        IncomingCallbackQuery query = exchange.getIn().getBody(IncomingCallbackQuery.class);
        assertNotNull(query);
        assertEquals("inline data", query.getData());
        assertFalse(exchange.getIn().getHeaders().containsKey(TelegramConstants.TELEGRAM_CHAT_ID));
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
                        TelegramTestUtil.stringResource("messages/updates-callback-query.json"),
                        TelegramTestUtil.stringResource("messages/updates-empty.json"));
    }
}
