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
package org.apache.camel.component.salesforce;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SalesforceEndpointConfigToValueMapTest {

    @Test
    void pkChunkingOptionsAreIncludedInValueMap() {
        SalesforceEndpointConfig config = new SalesforceEndpointConfig();
        config.setPkChunking(true);
        config.setPkChunkingChunkSize(50000);
        config.setPkChunkingParent("Account");
        config.setPkChunkingStartRow("001000000000001");

        Map<String, Object> valueMap = config.toValueMap();

        assertEquals(Boolean.TRUE, valueMap.get(SalesforceEndpointConfig.PK_CHUNKING),
                "PK_CHUNKING must be present in toValueMap()");
        assertEquals(50000, valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_CHUNK_SIZE),
                "PK_CHUNKING_CHUNK_SIZE must be present in toValueMap()");
        assertEquals("Account", valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_PARENT),
                "PK_CHUNKING_PARENT must be present in toValueMap()");
        assertEquals("001000000000001", valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_START_ROW),
                "PK_CHUNKING_START_ROW must be present in toValueMap()");
    }

    @Test
    void pkChunkingOptionsAreNullWhenNotSet() {
        SalesforceEndpointConfig config = new SalesforceEndpointConfig();

        Map<String, Object> valueMap = config.toValueMap();

        assertNull(valueMap.get(SalesforceEndpointConfig.PK_CHUNKING),
                "PK_CHUNKING should be null when not configured");
        assertNull(valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_CHUNK_SIZE),
                "PK_CHUNKING_CHUNK_SIZE should be null when not configured");
        assertNull(valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_PARENT),
                "PK_CHUNKING_PARENT should be null when not configured");
        assertNull(valueMap.get(SalesforceEndpointConfig.PK_CHUNKING_START_ROW),
                "PK_CHUNKING_START_ROW should be null when not configured");
    }
}
