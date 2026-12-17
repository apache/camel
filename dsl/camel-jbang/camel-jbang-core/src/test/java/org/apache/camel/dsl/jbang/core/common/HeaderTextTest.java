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
package org.apache.camel.dsl.jbang.core.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeaderTextTest {

    @Test
    void linesWithEqualsOrColon() {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("a", "1");
        expected.put("b", "two");
        assertEquals(expected, HeaderText.parse("headers", "a=1\nb: two"));
    }

    @Test
    void theFirstSeparatorSplitsTheLine() {
        assertEquals(Map.of("Authorization", "Bearer a=b"), HeaderText.parse("headers", "Authorization: Bearer a=b"));
        assertEquals(Map.of("CamelFile", "a:b"), HeaderText.parse("headers", "CamelFile=a:b"));
    }

    @Test
    void jsonObjectKeepsTheParsedValues() {
        Map<String, Object> parsed = HeaderText.parse("headers", "{\"n\": 1, \"ok\": true}");
        assertEquals(2, parsed.size());
        assertEquals(true, parsed.get("ok"));
        assertEquals("1", String.valueOf(parsed.get("n")));
    }

    @Test
    void blankGivesNull() {
        assertNull(HeaderText.parse("headers", null));
        assertNull(HeaderText.parse("headers", "  \n "));
    }

    @Test
    void aLineWithoutSeparatorIsRefused() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> HeaderText.parse("headers", "novalue"));
        assertTrue(e.getMessage().contains("headers") && e.getMessage().contains("novalue"), e.getMessage());
    }

    @Test
    void badJsonIsRefused() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> HeaderText.parse("headers", "{bad"));
        assertTrue(e.getMessage().contains("JSON"), e.getMessage());
    }
}
