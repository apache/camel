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
package org.apache.camel.component.tahu;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * Two URIs with the same path but other options give two endpoints, each with its own options.
 */
public class TahuEndpointOptionsTest extends CamelTestSupport {

    @Test
    public void edgeEndpointsWithSamePathHaveTheirOwnOptions() {
        String uri = TahuConstants.EDGE_NODE_SCHEME + "://OptionsGroup/OptionsEdgeNode";
        TahuEdgeEndpoint first = context.getEndpoint(
                uri + "?clientId=first&primaryHostId=FirstHost&rebirthDebounceDelay=1000", TahuEdgeEndpoint.class);
        TahuEdgeEndpoint second = context.getEndpoint(
                uri + "?clientId=second&primaryHostId=SecondHost&rebirthDebounceDelay=2000", TahuEdgeEndpoint.class);

        assertNotSame(first, second);
        assertEquals("first", first.getConfiguration().getClientId());
        assertEquals("FirstHost", first.getPrimaryHostId());
        assertEquals(1000L, first.getConfiguration().getRebirthDebounceDelay());
        assertEquals("second", second.getConfiguration().getClientId());
        assertEquals("SecondHost", second.getPrimaryHostId());
        assertEquals(2000L, second.getConfiguration().getRebirthDebounceDelay());
    }

    @Test
    public void hostEndpointsWithSamePathHaveTheirOwnOptions() {
        String uri = TahuConstants.HOST_APP_SCHEME + ":OptionsHost";
        TahuHostEndpoint first = context.getEndpoint(uri + "?clientId=first&keepAliveTimeout=10", TahuHostEndpoint.class);
        TahuHostEndpoint second
                = context.getEndpoint(uri + "?clientId=second&keepAliveTimeout=20", TahuHostEndpoint.class);

        assertNotSame(first, second);
        assertEquals("first", first.getConfiguration().getClientId());
        assertEquals(10, first.getConfiguration().getKeepAliveTimeout());
        assertEquals("second", second.getConfiguration().getClientId());
        assertEquals(20, second.getConfiguration().getKeepAliveTimeout());
    }
}
