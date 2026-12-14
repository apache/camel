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

import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two ways to use the segments: one at a time with the Split EIP, or all at once by an endpoint that takes a batch.
 */
class ChunkerOutputTest extends CamelTestSupport {

    @Test
    void oneSegmentAtATimeWithTheSplitEip() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segment");
        mock.expectedBodiesReceived("One red fox. Two red foxes.", "Two red foxes. Three red foxes.", "Four red foxes.");
        template.sendBody("direct:split", ChunkerSplittersTest.FOXES);
        mock.assertIsSatisfied();
    }

    @Test
    void anEmptyListGivesNoSplitMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:segment");
        mock.expectedMessageCount(0);
        template.sendBody("direct:split", "   ");
        mock.assertIsSatisfied();
    }

    @Test
    void allTheSegmentsAtOnce() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:batch");
        mock.expectedMessageCount(1);
        template.sendBody("direct:batch", ChunkerSplittersTest.FOXES);
        mock.assertIsSatisfied();
        List<?> segments = mock.getReceivedExchanges().get(0).getMessage().getBody(List.class);
        assertThat(segments).hasSize(3).allSatisfy(s -> assertThat(s).isInstanceOf(TextSegment.class));
        assertThat(segments).extracting(s -> ((TextSegment) s).metadata().getString("index"))
                .containsExactly("0", "1", "2");
    }

    @Test
    void anEmptyListIsFilteredOutBeforeABatchEndpoint() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:batch");
        mock.expectedMessageCount(0);
        template.sendBody("direct:batch", "");
        mock.assertIsSatisfied();
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:split")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).end())
                        .split(body())
                        .to("mock:segment");

                from("direct:batch")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).textSegments().end())
                        .filter(simple("${body.size()} > 0"))
                        .to("mock:batch");
            }
        };
    }
}
