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
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

public class LoopDoWhileTest extends ContextTestSupport {

    @Test
    public void testLoopDoWhileSimple() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("AAAAAA");
        getMockEndpoint("mock:loop").expectedBodiesReceived("A", "AA", "AAA", "AAAA", "AAAAA");

        template.sendBody("direct:simple", "A");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testLoopDoWhileFunctional() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("AAAAAA");
        getMockEndpoint("mock:loop").expectedBodiesReceived("A", "AA", "AAA", "AAAA", "AAAAA");

        template.sendBody("direct:functional", "A");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testLoopDoWhileZeroIterations() throws Exception {
        // the predicate is evaluated before the first iteration, so a false predicate runs the body zero times
        getMockEndpoint("mock:result").expectedBodiesReceived("AAAAAA");
        getMockEndpoint("mock:loop").expectedMessageCount(0);

        template.sendBody("direct:simple", "AAAAAA");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testLoopDoWhileRunOnceThenLoop() throws Exception {
        getMockEndpoint("mock:page").expectedBodiesReceived("page 1", "page 2", "page 3");
        getMockEndpoint("mock:pages").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:pages", "start", "lastPage", 3);

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testLoopDoWhileRunOnceThenLoopSinglePage() throws Exception {
        // the page before the loop is fetched even when there are no more pages
        getMockEndpoint("mock:page").expectedBodiesReceived("page 1");
        getMockEndpoint("mock:pages").expectedMessageCount(1);

        template.sendBodyAndHeader("direct:pages", "start", "lastPage", 1);

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:simple").loopDoWhile(simple("${body.length} <= 5")).to("mock:loop").transform(body().append("A"))
                        .end().to("mock:result");
                from("direct:functional").loopDoWhile().body(String.class, b -> b.length() <= 5).to("mock:loop").transform()
                        .body(String.class, b -> b += "A").end()
                        .to("mock:result");

                // the run once, then loop example of loop-eip.adoc
                from("direct:pages")
                        .to("direct:fetchPage")
                        .loopDoWhile(simple("${header.morePages}"))
                            .to("direct:fetchPage")
                        .end()
                        .to("mock:pages");
                from("direct:fetchPage")
                        .process(e -> {
                            int page = e.getMessage().getHeader("page", 0, Integer.class) + 1;
                            int lastPage = e.getMessage().getHeader("lastPage", Integer.class);
                            e.getMessage().setHeader("page", page);
                            e.getMessage().setHeader("morePages", page < lastPage);
                            e.getMessage().setBody("page " + page);
                        })
                        .to("mock:page");
            }
        };
    }
}
