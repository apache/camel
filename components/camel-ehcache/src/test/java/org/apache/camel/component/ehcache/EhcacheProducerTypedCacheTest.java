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
package org.apache.camel.component.ehcache;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.ehcache.Cache;
import org.ehcache.CacheManager;
import org.ehcache.config.builders.CacheConfigurationBuilder;
import org.ehcache.config.builders.CacheManagerBuilder;
import org.ehcache.config.builders.ResourcePoolsBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The producer converts keys and values to the types of the cache, and looks up a typed cache of the CacheManager
 * without keyType and valueType.
 */
public class EhcacheProducerTypedCacheTest extends CamelTestSupport {

    private static final String TYPED = "typed";
    private static final String UNTYPED = "untyped";

    @BindToRegistry("cacheManager")
    private CacheManager cacheManager;

    @Override
    protected void setupResources() throws Exception {
        cacheManager = CacheManagerBuilder.newCacheManagerBuilder()
                .withCache(TYPED, CacheConfigurationBuilder.newCacheConfigurationBuilder(
                        Long.class, Long.class, ResourcePoolsBuilder.heap(100)))
                .withCache(UNTYPED, CacheConfigurationBuilder.newCacheConfigurationBuilder(
                        Object.class, Object.class, ResourcePoolsBuilder.heap(100)))
                .build(true);
    }

    @Override
    protected void cleanupResources() {
        if (cacheManager != null) {
            cacheManager.close();
        }
    }

    @BeforeEach
    void clearCaches() {
        typedCache().clear();
        cacheManager.getCache(UNTYPED, Object.class, Object.class).clear();
    }

    private Cache<Long, Long> typedCache() {
        return cacheManager.getCache(TYPED, Long.class, Long.class);
    }

    @Test
    void testKeyOptionConvertedToKeyType() {
        Exchange out = template.request("direct:keyOption", e -> e.getMessage().setBody("5"));

        assertNull(out.getException());
        assertEquals(5L, typedCache().get(1L));
    }

    @Test
    void testTypedCacheWithoutKeyTypeAndValueType() throws Exception {
        // added here, as without the types of the existing cache the route does not start
        context.addRoutes(new RouteBuilder() {
            public void configure() {
                from("direct:noTypes")
                        .toF("ehcache://%s?cacheManager=#cacheManager", TYPED);
            }
        });

        Exchange out = template.request("direct:noTypes", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_PUT);
            e.getMessage().setHeader(EhcacheConstants.KEY, "2");
            e.getMessage().setHeader(EhcacheConstants.VALUE, "7");
        });

        assertNull(out.getException());
        assertEquals(7L, typedCache().get(2L));
    }

    @Test
    void testPutAllConvertsEntries() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("3", "30");
        map.put("4", "40");

        Exchange out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_PUT_ALL);
            e.getMessage().setHeader(EhcacheConstants.VALUE, map);
        });

        assertNull(out.getException());
        assertEquals(30L, typedCache().get(3L));
        assertEquals(40L, typedCache().get(4L));
    }

    @Test
    void testPutAllValueHeaderNotMap() {
        Exchange out = template.request("direct:untyped", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_PUT_ALL);
            e.getMessage().setHeader(EhcacheConstants.VALUE, 123);
        });

        assertInstanceOf(NoTypeConversionAvailableException.class, out.getException());
    }

    @Test
    void testGetAllAndRemoveAllConvertKeys() {
        typedCache().put(5L, 50L);
        typedCache().put(6L, 60L);

        Exchange out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_GET_ALL);
            e.getMessage().setHeader(EhcacheConstants.KEYS, Set.of("5", "6"));
        });

        assertNull(out.getException());
        assertEquals(Map.of(5L, 50L, 6L, 60L), out.getMessage().getBody(Map.class));

        out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_REMOVE_ALL);
            e.getMessage().setHeader(EhcacheConstants.KEYS, Set.of("5"));
        });

        assertNull(out.getException());
        assertFalse(typedCache().containsKey(5L));
        assertTrue(typedCache().containsKey(6L));
    }

    @Test
    void testRemoveAndReplaceConvertOldValue() {
        typedCache().put(7L, 70L);

        Exchange out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_REPLACE);
            e.getMessage().setHeader(EhcacheConstants.KEY, "7");
            e.getMessage().setHeader(EhcacheConstants.OLD_VALUE, "70");
            e.getMessage().setBody("71");
        });

        assertNull(out.getException());
        assertEquals(true, out.getMessage().getHeader(EhcacheConstants.ACTION_SUCCEEDED));
        assertEquals(71L, typedCache().get(7L));

        out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_REMOVE);
            e.getMessage().setHeader(EhcacheConstants.KEY, "7");
            e.getMessage().setHeader(EhcacheConstants.OLD_VALUE, "71");
        });

        assertNull(out.getException());
        assertEquals(true, out.getMessage().getHeader(EhcacheConstants.ACTION_SUCCEEDED));
        assertFalse(typedCache().containsKey(7L));
    }

    @Test
    void testReplaceWithoutEntryDoesNotSucceed() {
        Exchange out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_REPLACE);
            e.getMessage().setHeader(EhcacheConstants.KEY, 8L);
            e.getMessage().setBody(80L);
        });

        assertNull(out.getException());
        assertEquals(false, out.getMessage().getHeader(EhcacheConstants.ACTION_SUCCEEDED));
        assertEquals(false, out.getMessage().getHeader(EhcacheConstants.ACTION_HAS_RESULT));
        assertFalse(typedCache().containsKey(8L));
    }

    @Test
    void testPutIfAbsentWithEntryDoesNotSucceed() {
        typedCache().put(9L, 90L);

        Exchange out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_PUT_IF_ABSENT);
            e.getMessage().setHeader(EhcacheConstants.KEY, 9L);
            e.getMessage().setBody(91L);
        });

        assertNull(out.getException());
        assertEquals(false, out.getMessage().getHeader(EhcacheConstants.ACTION_SUCCEEDED));
        assertEquals(90L, out.getMessage().getHeader(EhcacheConstants.OLD_VALUE));
        assertEquals(90L, typedCache().get(9L));

        out = template.request("direct:typed", e -> {
            e.getMessage().setHeader(EhcacheConstants.ACTION, EhcacheConstants.ACTION_PUT_IF_ABSENT);
            e.getMessage().setHeader(EhcacheConstants.KEY, 10L);
            e.getMessage().setBody(100L);
        });

        assertNull(out.getException());
        assertEquals(true, out.getMessage().getHeader(EhcacheConstants.ACTION_SUCCEEDED));
        assertEquals(100L, typedCache().get(10L));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:keyOption")
                        .toF("ehcache://%s?cacheManager=#cacheManager&action=PUT&key=1&keyType=java.lang.Long"
                             + "&valueType=java.lang.Long",
                                TYPED);
                from("direct:typed")
                        .toF("ehcache://%s?cacheManager=#cacheManager&keyType=java.lang.Long&valueType=java.lang.Long",
                                TYPED);
                from("direct:untyped")
                        .toF("ehcache://%s?cacheManager=#cacheManager", UNTYPED);
            }
        };
    }
}
