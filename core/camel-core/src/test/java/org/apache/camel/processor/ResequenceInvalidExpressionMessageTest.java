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

import org.apache.camel.CamelExchangeException;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The error of a message that the resequencer cannot use says why: the expression returned null, failed, or did not
 * give a number (CAMEL-28302).
 */
public class ResequenceInvalidExpressionMessageTest extends ContextTestSupport {

    @Test
    public void testBatchExpressionReturnsNull() {
        Exception e = send("direct:batch", null);

        CamelExchangeException cause = assertInstanceOf(CamelExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().startsWith(
                "Exchange is not valid to be used by the BatchProcessor: the expression header(seqno) returned null"),
                cause.getMessage());
    }

    @Test
    public void testBatchExpressionFails() {
        Exception e = send("direct:batchFails", "1");

        CamelExchangeException cause = assertInstanceOf(CamelExchangeException.class, e.getCause());
        assertTrue(cause.getMessage().startsWith(
                "Exchange is not valid to be used by the BatchProcessor: the expression"), cause.getMessage());
        assertTrue(cause.getMessage().contains(" failed: Forced"), cause.getMessage());
        assertInstanceOf(IllegalStateException.class, cause.getCause());
    }

    @Test
    public void testStreamExpressionReturnsNull() {
        Exception e = send("direct:stream", null);

        IllegalArgumentException cause = findIllegalArgument(e);
        assertEquals("Element cannot be used in comparator: Comparator[header(seqno)]: the sequence expression header(seqno)"
                     + " returned null. The stream resequencer needs a number (long).",
                cause.getMessage());
    }

    @Test
    public void testStreamExpressionIsNotANumber() {
        Exception e = send("direct:stream", "abc");

        IllegalArgumentException cause = findIllegalArgument(e);
        assertEquals("Element cannot be used in comparator: Comparator[header(seqno)]: the sequence expression header(seqno)"
                     + " returned abc (java.lang.String), which is not a number (long).",
                cause.getMessage());
        assertNotNull(cause.getCause(), "The type conversion error should be the cause");
    }

    @Test
    public void testStreamExpressionFails() {
        Exception e = send("direct:streamFails", "1");

        IllegalArgumentException cause = findIllegalArgument(e);
        assertTrue(cause.getMessage().startsWith("Element cannot be used in comparator: Comparator["), cause.getMessage());
        assertTrue(cause.getMessage().contains(" failed: Forced"), cause.getMessage());
        assertInstanceOf(IllegalStateException.class, cause.getCause());
    }

    private Exception send(String uri, String seqno) {
        return assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader(uri, "A", "seqno", seqno));
    }

    private static IllegalArgumentException findIllegalArgument(Throwable e) {
        Throwable t = e;
        while (t != null && !(t instanceof IllegalArgumentException)) {
            t = t.getCause();
        }
        return assertInstanceOf(IllegalArgumentException.class, t, "No IllegalArgumentException in the causes");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:batch").resequence(header("seqno")).batch().timeout(100).to("mock:result");
                from("direct:batchFails").resequence(method(ResequenceInvalidExpressionMessageTest.class, "fail"))
                        .batch().timeout(100).to("mock:result");
                from("direct:stream").resequence(header("seqno")).stream().timeout(100).to("mock:result");
                from("direct:streamFails").resequence(method(ResequenceInvalidExpressionMessageTest.class, "fail"))
                        .stream().timeout(100).to("mock:result");
            }
        };
    }

    public static Object fail(Object body) {
        throw new IllegalStateException("Forced");
    }
}
