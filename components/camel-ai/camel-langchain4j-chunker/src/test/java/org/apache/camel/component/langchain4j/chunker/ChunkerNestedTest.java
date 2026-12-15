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
package org.apache.camel.component.langchain4j.chunker;

import java.util.List;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The chunker inside other EIPs, where Camel creates its processor as a child processor.
 */
class ChunkerNestedTest extends CamelTestSupport {

    @Test
    void insideAFilterAndASplit() throws Exception {
        MockEndpoint filtered = getMockEndpoint("mock:filtered");
        filtered.expectedMessageCount(1);
        MockEndpoint split = getMockEndpoint("mock:split");
        split.expectedMessageCount(2);

        template.sendBodyAndHeader("direct:filter", ChunkerSplittersTest.FOXES, "chunk", true);
        template.sendBody("direct:split", List.of("aa bb", "cc dd"));
        MockEndpoint.assertIsSatisfied(context);

        assertThat(filtered.getReceivedExchanges().get(0).getMessage().getBody(List.class))
                .containsExactly("One red fox. Two red foxes.", "Three red foxes. Four red foxes.");
        assertThat(split.getReceivedExchanges()).extracting(e -> e.getMessage().getBody(List.class))
                .containsExactly(List.of("aa", "bb"), List.of("cc", "dd"));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:filter")
                        .filter(header("chunk"))
                            .chunk(chunker().recursive().maxSegmentSize(32).end())
                            .to("mock:filtered")
                        .end();

                from("direct:split")
                        .split(body())
                            .chunk(chunker().word().maxSegmentSize(3).end())
                            .to("mock:split")
                        .end();
            }
        };
    }
}
