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
package org.apache.camel.component.resilience4j;

import java.io.FileNotFoundException;
import java.io.IOException;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.Model;
import org.apache.camel.model.Resilience4jConfigurationDefinition;
import org.apache.camel.spi.CircuitBreakerConstants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The record and ignore exceptions of a named configuration, and of the default configuration.
 */
public class ResilienceNamedConfigurationExceptionTest extends CamelTestSupport {

    @Test
    public void testRecordedExceptionRunsTheFallback() {
        assertEquals("Fallback message", template.requestBody("direct:named", "io"));
    }

    @Test
    public void testRecordedExceptionWithInlineConfigurationRunsTheFallback() {
        assertEquals("Fallback message", template.requestBody("direct:namedAndInline", "io"));
    }

    @Test
    public void testIgnoredException() {
        for (String uri : new String[] { "direct:named", "direct:namedAndInline", "direct:default" }) {
            Exchange out = template.request(uri, e -> e.getMessage().setBody("file"));
            assertEquals("file", out.getMessage().getBody(), uri);
            assertEquals(true, out.getProperty(CircuitBreakerConstants.RESPONSE_IGNORED), uri);
        }
    }

    @Test
    public void testRecordedExceptionWithoutFallbackFails() {
        Exception e = assertThrows(CamelExecutionException.class, () -> template.requestBody("direct:noFallback", "io"));
        assertNotNull(ObjectHelper.getException(IOException.class, e));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                Model model = getContext().getCamelContextExtension().getContextPlugin(Model.class);
                model.setResilience4jConfiguration(
                        new Resilience4jConfigurationDefinition().ignoreException(FileNotFoundException.class));
                model.addResilience4jConfiguration("myConfig",
                        new Resilience4jConfigurationDefinition().recordException(IOException.class));

                from("direct:named")
                        .circuitBreaker().configuration("myConfig")
                            .process(e -> fail(e))
                        .onFallback()
                            .transform().constant("Fallback message")
                        .end();

                from("direct:namedAndInline")
                        .circuitBreaker().configuration("myConfig")
                            .resilience4jConfiguration().minimumNumberOfCalls(5).end()
                            .process(e -> fail(e))
                        .onFallback()
                            .transform().constant("Fallback message")
                        .end();

                from("direct:default")
                        .circuitBreaker()
                            .process(e -> fail(e))
                        .onFallback()
                            .transform().constant("Fallback message")
                        .end();

                from("direct:noFallback")
                        .circuitBreaker().configuration("myConfig")
                            .process(e -> fail(e))
                        .end();
            }
        };
    }

    private static void fail(Exchange exchange) throws IOException {
        if ("file".equals(exchange.getMessage().getBody(String.class))) {
            throw new FileNotFoundException("unknown.txt");
        }
        throw new IOException("Host not found");
    }

}
