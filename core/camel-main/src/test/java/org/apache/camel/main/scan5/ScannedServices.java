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
package org.apache.camel.main.scan5;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelContext;
import org.apache.camel.Converter;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.NamedNode;
import org.apache.camel.TypeConverters;
import org.apache.camel.spi.CamelContextCustomizer;
import org.apache.camel.spi.CamelLogger;
import org.apache.camel.spi.EndpointStrategy;
import org.apache.camel.spi.LogListener;
import org.apache.camel.spi.NodeIdFactory;
import org.apache.camel.spi.ThreadPoolProfile;
import org.apache.camel.spi.UuidGenerator;

/**
 * Services that Camel Main finds by package scan, or creates from camel.beans properties. Some record when they are
 * used.
 */
public final class ScannedServices {

    public static final List<String> CALLS = new CopyOnWriteArrayList<>();

    private ScannedServices() {
    }

    @BindToRegistry
    public static class MyUuidGenerator implements UuidGenerator {
        private final AtomicLong counter = new AtomicLong();

        @Override
        public String generateUuid() {
            return "shop-" + counter.incrementAndGet();
        }
    }

    @BindToRegistry(lazy = true)
    public static class MyLazyUuidGenerator extends MyUuidGenerator {
        public MyLazyUuidGenerator() {
            CALLS.add("lazy");
        }
    }

    @BindToRegistry
    public static class MyNodeIdFactory implements NodeIdFactory {
        private final AtomicLong counter = new AtomicLong();

        @Override
        public String createId(NamedNode definition) {
            return "my-" + definition.getShortName() + counter.incrementAndGet();
        }
    }

    @BindToRegistry
    public static class MySecondCustomizer implements CamelContextCustomizer {
        @Override
        public void configure(CamelContext camelContext) {
            // the other services are in use before the customizers are called
            CALLS.add("second:" + camelContext.getUuidGenerator().getClass().getSimpleName());
        }

        @Override
        public int getOrder() {
            return 2;
        }
    }

    @BindToRegistry
    public static class TheFirstCustomizer implements CamelContextCustomizer {
        @Override
        public void configure(CamelContext camelContext) {
            CALLS.add("first");
        }

        @Override
        public int getOrder() {
            return 1;
        }
    }

    @BindToRegistry
    public static class MyLogListener implements LogListener {
        @Override
        public String onLog(Exchange exchange, CamelLogger camelLogger, String message) {
            CALLS.add("log:" + message);
            return message;
        }
    }

    @BindToRegistry
    public static class MyEndpointStrategy implements EndpointStrategy {
        @Override
        public Endpoint registerEndpoint(String uri, Endpoint endpoint) {
            CALLS.add("endpoint:" + uri);
            return endpoint;
        }
    }

    @BindToRegistry
    public static class MyThreadPoolProfile extends ThreadPoolProfile {
        public MyThreadPoolProfile() {
            super("myPool");
            setPoolSize(3);
        }
    }

    @BindToRegistry
    public static class MyConverters implements TypeConverters {
        @Converter
        public Order toOrder(String id) {
            return new Order("bean-" + id);
        }
    }

    public record Order(String id) {
    }
}
