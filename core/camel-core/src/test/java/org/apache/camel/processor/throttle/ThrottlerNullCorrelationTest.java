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
package org.apache.camel.processor.throttle;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ThrottlerNullCorrelationTest extends ContextTestSupport {

    @Test
    public void testTotalRequestsNullCorrelation() {
        Exception e = assertThrows(Exception.class, () -> template.requestBody("direct:total", "Hello"));
        assertCorrelationNull(e);
    }

    @Test
    public void testConcurrentRequestsNullCorrelation() {
        Exception e = assertThrows(Exception.class, () -> template.requestBody("direct:concurrent", "Hello"));
        assertCorrelationNull(e);
    }

    @Test
    public void testCorrelationValueStillPasses() {
        assertEquals("Hello", template.requestBodyAndHeader("direct:total", "Hello", "region", "eu", String.class));
        assertEquals("Hello",
                template.requestBodyAndHeader("direct:concurrent", "Hello", "region", "eu", String.class));
        // an empty correlation value is a group of its own, as before
        assertEquals("Hello", template.requestBodyAndHeader("direct:total", "Hello", "region", "", String.class));
    }

    private static void assertCorrelationNull(Exception e) {
        boolean found = false;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            assertFalse(cause instanceof NullPointerException,
                    "a NullPointerException without a message is the bug: " + cause);
            if (cause instanceof RuntimeExchangeException && cause.getMessage() != null
                    && cause.getMessage().contains("The correlationExpression was evaluated as null")) {
                found = true;
            }
        }
        assertTrue(found, "expected a RuntimeExchangeException that says the correlationExpression was evaluated "
                          + "as null in the cause chain of " + e);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:total").throttle(3).correlationExpression(header("region")).to("mock:result");
                from("direct:concurrent").throttle(3).concurrentRequestsMode()
                        .correlationExpression(header("region")).to("mock:result");
            }
        };
    }
}
