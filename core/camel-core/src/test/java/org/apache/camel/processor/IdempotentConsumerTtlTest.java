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

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.apache.camel.support.PropertyBindingSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The ids of an Idempotent Consumer with a time to live are forgotten after this time.
 */
public class IdempotentConsumerTtlTest extends ContextTestSupport {

    private final KeyValueIdempotentRepository repo = new KeyValueIdempotentRepository();

    @Test
    public void testIdIsForgottenAfterTheTimeToLive() throws Exception {
        assertEquals(Duration.ofSeconds(2), repo.getTtl());

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("first");
        template.sendBodyAndHeader("direct:start", "first", "messageId", "1");
        template.sendBodyAndHeader("direct:start", "duplicate", "messageId", "1");
        mock.assertIsSatisfied();

        await().atMost(10, TimeUnit.SECONDS).until(() -> !repo.contains("1"));

        mock.reset();
        mock.expectedBodiesReceived("again");
        template.sendBodyAndHeader("direct:start", "again", "messageId", "1");
        mock.assertIsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // as in the properties of a bean in XML or YAML
                PropertyBindingSupport.build().withCamelContext(context).withTarget(repo).withProperty("ttl", "2s").bind();

                from("direct:start")
                        .idempotentConsumer(header("messageId"), repo)
                            .to("mock:result")
                        .end();
            }
        };
    }
}
