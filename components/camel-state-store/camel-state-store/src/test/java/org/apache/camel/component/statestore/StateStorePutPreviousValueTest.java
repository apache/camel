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
package org.apache.camel.component.statestore;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The put operation returns the value that the backend replaced, as {@link KeyValueRepository#put} returns it, and does
 * not read the previous value with a separate get.
 */
class StateStorePutPreviousValueTest extends CamelTestSupport {

    private final CountingRepository backend = new CountingRepository();

    @BindToRegistry("backend")
    public KeyValueRepository getBackend() {
        return backend;
    }

    @Test
    void putReturnsTheValueReplacedByTheBackend() {
        backend.put("k", "original");
        // another client writes the key just before our put: the value that our put replaces is "concurrent"
        backend.concurrentWrite = "concurrent";

        Object previous = template.requestBodyAndHeaders("direct:put", "mine", Map.of(StateStoreConstants.KEY, "k"));

        assertThat(previous).isEqualTo("concurrent");
        assertThat(backend.get("k")).isEqualTo("mine");
    }

    @Test
    void putDoesNotReadTheKeyFirst() {
        template.requestBodyAndHeaders("direct:put", "v1", Map.of(StateStoreConstants.KEY, "k"));
        Object previous = template.requestBodyAndHeaders("direct:put", "v2", Map.of(StateStoreConstants.KEY, "k"));

        assertThat(previous).isEqualTo("v1");
        assertThat(backend.gets.get()).isZero();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to("state-store:myStore?namespaced=false&operation=put");
            }
        };
    }

    private static final class CountingRepository extends MemoryKeyValueRepository {

        private final AtomicInteger gets = new AtomicInteger();
        private volatile Object concurrentWrite;

        @Override
        public Object get(String key) {
            gets.incrementAndGet();
            return super.get(key);
        }

        @Override
        public Object put(String key, Object value, Duration ttl) {
            Object other = concurrentWrite;
            if (other != null) {
                concurrentWrite = null;
                super.put(key, other, null);
            }
            return super.put(key, value, ttl);
        }
    }
}
