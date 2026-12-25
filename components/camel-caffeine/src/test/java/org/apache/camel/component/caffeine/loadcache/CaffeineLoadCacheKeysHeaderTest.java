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
package org.apache.camel.component.caffeine.loadcache;

import java.util.Map;
import java.util.Set;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.caffeine.CaffeineConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class CaffeineLoadCacheKeysHeaderTest extends CaffeineLoadCacheTestSupport {

    @BeforeEach
    void fillCache() {
        getTestCache().invalidateAll();
        getTestCache().putAll(Map.of("1", 10, "2", 20, "3", 30));
    }

    @Test
    public void testGetAllWithStringKeys() {
        Object result = template.requestBodyAndHeader("direct:getAll", null, CaffeineConstants.KEYS, "1,3");

        assertEquals(Map.of("1", 10, "3", 30), result);
    }

    @Test
    public void testInvalidateAllWithStringKeys() {
        template.sendBodyAndHeader("direct:invalidateAll", null, CaffeineConstants.KEYS, "1,2");

        assertEquals(Map.of("3", 30), Map.copyOf(getTestCache().asMap()));
    }

    @Test
    public void testInvalidateAllWithInvalidKeysFails() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:invalidateAll", null, CaffeineConstants.KEYS, 123));

        assertInstanceOf(IllegalArgumentException.class, e.getCause());
        // the cache is not emptied
        assertEquals(3, getTestCache().asMap().size());
    }

    @Test
    public void testPutAllWithIntegerKeys() {
        getTestCache().invalidateAll();
        template.sendBody("direct:putAll", Map.of(1, 100, 2, 200));

        // the loader would answer 2 and 3
        assertEquals(100, template.requestBodyAndHeader("direct:get", null, CaffeineConstants.KEY, 1));
        assertEquals(Map.of("1", 100, "2", 200),
                template.requestBodyAndHeader("direct:getAll", null, CaffeineConstants.KEYS, Set.of(1, 2)));
    }

    @Test
    public void testPutSetsOldValue() {
        Exchange first = template.request("direct:put", e -> {
            e.getMessage().setHeader(CaffeineConstants.KEY, "4");
            e.getMessage().setBody(40);
        });
        assertNull(first.getMessage().getHeader(CaffeineConstants.OLD_VALUE));
        assertEquals(false, first.getMessage().getHeader(CaffeineConstants.ACTION_HAS_RESULT));

        Exchange second = template.request("direct:put", e -> {
            e.getMessage().setHeader(CaffeineConstants.KEY, "4");
            e.getMessage().setBody(41);
        });
        assertEquals(40, second.getMessage().getHeader(CaffeineConstants.OLD_VALUE));
        assertEquals(false, second.getMessage().getHeader(CaffeineConstants.ACTION_HAS_RESULT));
        assertEquals(41, getTestCache().getIfPresent("4"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:getAll")
                        .to("caffeine-loadcache://cache?action=GET_ALL");
                from("direct:invalidateAll")
                        .to("caffeine-loadcache://cache?action=INVALIDATE_ALL");
                from("direct:putAll")
                        .to("caffeine-loadcache://cache?action=PUT_ALL");
                from("direct:put")
                        .to("caffeine-loadcache://cache?action=PUT");
                from("direct:get")
                        .to("caffeine-loadcache://cache?action=GET");
            }
        };
    }
}
