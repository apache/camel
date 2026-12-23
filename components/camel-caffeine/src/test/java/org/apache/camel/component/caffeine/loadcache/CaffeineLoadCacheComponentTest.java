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

import com.github.benmanes.caffeine.cache.CacheLoader;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.caffeine.CaffeineConfiguration;
import org.apache.camel.component.caffeine.load.CaffeineLoadCacheComponent;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CaffeineLoadCacheComponentTest extends CamelTestSupport {

    @Test
    public void testCreateCacheWithoutCacheLoader() throws Exception {
        // the endpoint starts when the started context resolves it
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("caffeine-loadcache://noLoaderCache?action=GET"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("cacheLoader option is not set"), cause.getMessage());
    }

    @Test
    public void testShutdownClearsCaches() throws Exception {
        TestComponent component = new TestComponent();
        component.setCamelContext(context);
        component.start();

        CaffeineConfiguration configuration = new CaffeineConfiguration();
        configuration.setCacheLoader((CacheLoader<String, String>) key -> key);

        LoadingCache<?, ?> cache = component.getOrCreateCache("myCache", configuration);
        assertSame(cache, component.getOrCreateCache("myCache", configuration));

        component.shutdown();

        assertNotSame(cache, component.getOrCreateCache("myCache", configuration));
    }

    private static final class TestComponent extends CaffeineLoadCacheComponent {
        @Override
        protected LoadingCache<?, ?> getOrCreateCache(String name, CaffeineConfiguration configuration) {
            return super.getOrCreateCache(name, configuration);
        }
    }
}
