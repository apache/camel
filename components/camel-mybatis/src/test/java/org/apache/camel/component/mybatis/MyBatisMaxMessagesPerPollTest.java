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
package org.apache.camel.component.mybatis;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.ExchangeFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * maxMessagesPerPoll routes only the first rows of the select: the consumer must create an exchange only for the rows
 * it routes.
 */
public class MyBatisMaxMessagesPerPollTest extends MyBatisTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();
        camelContext.getCamelContextExtension().getExchangeFactory().setStatisticsEnabled(true);
        return camelContext;
    }

    @Test
    public void testOnlyRoutedRowsGetAnExchange() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        mock.expectedPropertyReceived("CamelBatchSize", 1);

        MyBatisConsumer consumer = (MyBatisConsumer) context.getRoute("foo").getConsumer();
        // the select returns 2 rows, but only 1 is routed
        assertEquals(1, consumer.poll());

        MockEndpoint.assertIsSatisfied(context);

        ExchangeFactory factory = context.getCamelContextExtension().getExchangeFactoryManager().getExchangeFactories()
                .stream().filter(f -> f.getConsumer() == consumer).findFirst().orElseThrow();
        assertEquals(1, factory.getStatistics().getCreatedCounter());
        assertEquals(1, factory.getStatistics().getReleasedCounter());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the test polls the consumer itself
                from("mybatis:selectAllAccounts?maxMessagesPerPoll=1&startScheduler=false").routeId("foo")
                        .to("mock:result");
            }
        };
    }

}
