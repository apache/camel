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
package org.apache.camel.telemetrydev;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DevTraceFormatJsonTest {

    @Test
    void fieldsOfASpan() {
        DevSpanAdapter span = DevSpanAdapter.buildSpan("test");
        span.setTag("spanid", "s1");
        span.setTag("http.method", "GET");

        String json = new DevTraceFormatJson().format(new DevTrace("t1", new ArrayList<>(List.of(span))));

        // a new method of the Span interface must not show up here
        JsonNode node = JsonMapper.shared().readTree(json).get("spans").get(0);
        assertEquals(Set.of("logEntries", "parentSpanId", "spanId", "spanid", "http.method"), Set.copyOf(node.propertyNames()));
    }

}
