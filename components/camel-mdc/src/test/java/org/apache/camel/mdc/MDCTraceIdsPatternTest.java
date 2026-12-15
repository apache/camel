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
package org.apache.camel.mdc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The kept ids follow the selection of the custom headers: a pattern selects them, and an id that is not selected is
 * not added to the MDC.
 */
public class MDCTraceIdsPatternTest extends MDCTraceIdsTest {

    @Override
    protected String customHeaders() {
        return "CAMEL_TRACE_*";
    }

    @Test
    @Override
    void keptIdsAreUsedWhenTheHeadersAreMissing() {
        template.sendBody("direct:kept", "Hello");

        assertEquals("kept-trace", seen.get("kept").get("CAMEL_TRACE_ID"));
        // CAMEL_SPAN_ID does not match the pattern
        assertNull(seen.get("kept").get("CAMEL_SPAN_ID"));
    }

    @Test
    @Override
    void headerWinsAndBothIdsComeFromIt() {
        template.sendBody("direct:header", "Hello");

        // the CAMEL_SPAN_ID header of the message is not selected either
        assertEquals("header-trace", seen.get("header").get("CAMEL_TRACE_ID"));
    }

    @Test
    @Override
    void traceIdHeaderSetInsideABlockDoesNotKeepTheSpanIdOfTheEnclosingStep() {
        template.sendBody("direct:block", "Hello");

        // CAMEL_SPAN_ID is not selected, so it is in no MDC
        assertEquals("kept-trace", seen.get("block").get("CAMEL_TRACE_ID"));
        assertNull(seen.get("block").get("CAMEL_SPAN_ID"));
        assertEquals("header-trace", seen.get("inBlock").get("CAMEL_TRACE_ID"));
        assertNull(seen.get("inBlock").get("CAMEL_SPAN_ID"));
    }
}
