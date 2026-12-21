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
package org.apache.camel.language.simple;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

/**
 * The original body is a stream cache that is shared with the current body until the body is replaced, so it must be
 * reset before it is returned, or a second read of ${originalBody} is empty.
 */
public class BodyOriginalMessageStreamCacheTest extends ContextTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setAllowUseOriginalMessage(true);
        context.setStreamCaching(true);
        return context;
    }

    @Test
    public void testOriginalBodyReadTwice() throws Exception {
        MockEndpoint foo = getMockEndpoint("mock:foo");
        foo.expectedBodiesReceived("Bye World");
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedHeaderReceived("first", "World");
        result.expectedHeaderReceived("second", "World");
        result.expectedBodiesReceived("World");

        template.sendBody("direct:start", new ByteArrayInputStream("World".getBytes(StandardCharsets.UTF_8)));

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .transform().simple("Bye ${body}")
                        .to("mock:foo")
                        // record which stream cache the original body is, to check that the spool test uses a file
                        .process(e -> e.getMessage().setHeader("originalType",
                                e.getUnitOfWork().getOriginalInMessage().getBody().getClass().getSimpleName()))
                        .setHeader("first").simple("${originalBody}", String.class)
                        .setHeader("second").simple("${originalBody}", String.class)
                        .setBody(simple("${originalBody}"))
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        };
    }
}
