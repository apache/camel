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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.converter.stream.FileInputStreamCache;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A spooled body cannot be read after its exchange completed. The error must say so, and the way out that it advises
 * (request the body with an in-memory result type, such as String) must work.
 */
public class StreamCachingSpoolRequestBodyTest extends ContextTestSupport {

    private static final String BODY = "This body is longer than the spool threshold";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setStreamCaching(true);
        context.getStreamCachingStrategy().setSpoolDirectory(testDirectory().toFile());
        context.getStreamCachingStrategy().setSpoolEnabled(true);
        context.getStreamCachingStrategy().setSpoolThreshold(16);
        return context;
    }

    @Test
    public void testReadResultAfterExchangeCompleted() {
        Object result = template.requestBody("direct:start", spooledBody());

        InputStream cache = assertInstanceOf(FileInputStreamCache.class, result);
        IOException e = assertThrows(IOException.class, cache::read);
        assertTrue(e.getMessage().contains("deleted when the exchange completes"), e.getMessage());
    }

    @Test
    public void testResultTypeIsConvertedBeforeExchangeCompleted() {
        assertEquals(BODY, template.requestBody("direct:start", spooledBody(), String.class));
    }

    private static InputStream spooledBody() {
        // a plain ByteArrayInputStream is never spooled, as it is in memory already
        return new BufferedInputStream(new ByteArrayInputStream(BODY.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .process(e -> assertInstanceOf(FileInputStreamCache.class, e.getMessage().getBody()));
            }
        };
    }
}
