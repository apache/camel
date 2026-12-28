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
package org.apache.camel.telemetry;

import java.util.Set;

import org.apache.camel.telemetry.mock.MockTracer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class SemanticConventionTest {

    @Test
    public void testParse() {
        assertEquals(Set.of(), SemanticConvention.parse(null));
        assertEquals(Set.of(), SemanticConvention.parse(" "));
        assertEquals(Set.of(SemanticConvention.HTTP), SemanticConvention.parse("http"));
        assertEquals(Set.of(SemanticConvention.HTTP), SemanticConvention.parse(" HTTP ,, http"));
        assertEquals(Set.of(SemanticConvention.HTTP, SemanticConvention.DATABASE),
                SemanticConvention.parse("http,database"));
    }

    @Test
    public void testUnknownAreaFails() {
        MockTracer tracer = new MockTracer();

        Exception e = assertThrows(IllegalArgumentException.class, () -> tracer.setStableSemanticConventions("http,foo"));

        assertEquals("Unknown semantic convention: foo. Supported: http, database", e.getMessage());
        assertNull(tracer.getStableSemanticConventions());
    }

}
