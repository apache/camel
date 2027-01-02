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
package org.apache.camel.component.jooq;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.jooq.Result;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.apache.camel.component.jooq.db.Tables.BOOK_STORE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The fetch operation keeps the headers of the message, also when the exchange has a reply (InOut).
 */
public class JooqFetchHeadersTest extends BaseJooqTest {

    @ParameterizedTest
    @EnumSource(ExchangePattern.class)
    public void testFetchWithQueryOption(ExchangePattern pattern) {
        assertFetch("direct:query", pattern, null);
    }

    @ParameterizedTest
    @EnumSource(ExchangePattern.class)
    public void testFetchWithResultQueryInBody(ExchangePattern pattern) {
        assertFetch("direct:body", pattern, create.selectFrom(BOOK_STORE));
    }

    private void assertFetch(String uri, ExchangePattern pattern, Object body) {
        Exchange exchange = template.send(uri, pattern, e -> {
            e.getMessage().setHeader("mine", "keep");
            e.getMessage().setBody(body);
        });

        assertNull(exchange.getException());
        assertEquals("keep", exchange.getMessage().getHeader("mine"));
        assertInstanceOf(Result.class, exchange.getMessage().getBody());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        JooqComponent jooqComponent = (JooqComponent) context().getComponent("jooq");
        JooqConfiguration jooqConfiguration = new JooqConfiguration();
        jooqConfiguration.setDatabaseConfiguration(create.configuration());
        jooqComponent.setConfiguration(jooqConfiguration);

        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:query")
                        .to("jooq://org.apache.camel.component.jooq.db.tables.records.BookStoreRecord?operation=fetch&query=select * from book_store");

                from("direct:body")
                        .to("jooq://org.apache.camel.component.jooq.db.tables.records.BookStoreRecord?operation=fetch");
            }
        };
    }
}
