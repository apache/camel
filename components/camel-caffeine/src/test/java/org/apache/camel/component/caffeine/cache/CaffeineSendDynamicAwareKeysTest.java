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
package org.apache.camel.component.caffeine.cache;

import java.util.Map;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.caffeine.CaffeineConstants;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class CaffeineSendDynamicAwareKeysTest extends CaffeineCacheTestSupport {

    @Test
    public void testGetAllWithKeysOption() throws Exception {
        getTestCache().putAll(Map.of("k1", "v1", "k2", "v2", "k3", "v3"));

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);
        // the keys header used by toD is removed again afterwards
        mock.expectedHeaderReceived(CaffeineConstants.KEYS, null);

        template.sendBodyAndHeader("direct:getAll", null, "myKeys", "k1,k3");

        MockEndpoint.assertIsSatisfied(context);

        Map<?, ?> result = mock.getReceivedExchanges().get(0).getMessage().getBody(Map.class);
        assertEquals(Map.of("k1", "v1", "k3", "v3"), result);
    }

    @Test
    public void testInvalidateAllWithKeysOption() throws Exception {
        getTestCache().putAll(Map.of("k1", "v1", "k2", "v2", "k3", "v3"));

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:invalidateAll", null, "myKeys", "k1,k2");

        MockEndpoint.assertIsSatisfied(context);

        assertEquals(Map.of("k3", "v3"), Map.copyOf(getTestCache().asMap()));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:getAll")
                        .toD("caffeine-cache://cache?action=GET_ALL&keys=${header.myKeys}")
                        .to("mock:result");

                from("direct:invalidateAll")
                        .toD("caffeine-cache://cache?action=INVALIDATE_ALL&keys=${header.myKeys}")
                        .to("mock:result");
            }
        };
    }
}
