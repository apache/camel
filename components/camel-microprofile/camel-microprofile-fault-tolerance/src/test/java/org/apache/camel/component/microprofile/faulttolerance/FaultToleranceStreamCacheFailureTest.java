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
package org.apache.camel.component.microprofile.faulttolerance;

import java.io.IOException;
import java.io.InputStream;

import org.apache.camel.Exchange;
import org.apache.camel.StreamCacheException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * When stream caching of the message body fails before the circuit breaker, the body may be partly read, so the steps
 * in the circuit breaker must not get the message: only the fallback runs.
 */
public class FaultToleranceStreamCacheFailureTest extends CamelTestSupport {

    @Test
    public void testOnlyFallbackRuns() throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        getMockEndpoint("mock:fallback").expectedMessageCount(1);
        getMockEndpoint("mock:result").expectedBodiesReceived("Fallback message");

        Exchange out = template.request("direct:fallback", e -> e.getIn().setBody("Hello"));

        assertNull(out.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testNoFallback() throws Exception {
        getMockEndpoint("mock:step").expectedMessageCount(0);
        getMockEndpoint("mock:result").expectedMessageCount(0);

        Exchange out = template.request("direct:noFallback", e -> e.getIn().setBody("Hello"));

        assertInstanceOf(StreamCacheException.class, out.getException());
        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:fallback")
                        .process(e -> e.getMessage().setBody(new BrokenInputStream()))
                        .circuitBreaker()
                            .to("mock:step")
                        .onFallback()
                            .transform().constant("Fallback message")
                            .to("mock:fallback")
                        .end()
                        .to("mock:result");

                from("direct:noFallback")
                        .process(e -> e.getMessage().setBody(new BrokenInputStream()))
                        .circuitBreaker()
                            .to("mock:step")
                        .end()
                        .to("mock:result");
            }
        };
    }

    private static class BrokenInputStream extends InputStream {
        private int count;

        @Override
        public int read() throws IOException {
            if (count++ < 10) {
                return 'a';
            }
            throw new IOException("Connection reset");
        }
    }
}
