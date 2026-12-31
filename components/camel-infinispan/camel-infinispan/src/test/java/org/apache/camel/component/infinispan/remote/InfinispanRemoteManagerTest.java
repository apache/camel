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
package org.apache.camel.component.infinispan.remote;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Message;
import org.apache.camel.component.infinispan.InfinispanConstants;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.infinispan.client.hotrod.Flag;
import org.infinispan.client.hotrod.RemoteCache;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InfinispanRemoteManagerTest {

    @Test
    void missingCacheFailsWithTheCacheName() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager manager = new InfinispanRemoteManager(context, configuration());
            manager.start();
            try {
                assertThatThrownBy(() -> manager.getCache("products"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The cache products does not exist on the Infinispan server");
            } finally {
                manager.stop();
            }
        }
    }

    @Test
    void missingDefaultCacheFailsOnFirstUseNotOnManagerStart() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager manager = new InfinispanRemoteManager(context, configuration());
            // the manager start does not resolve the cache, so it does not fail for a missing default cache:
            // a consumer resolves it in its own start and fails there, a producer or repository on first use
            manager.start();
            try {
                assertThatThrownBy(manager::getCache)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The default cache does not exist on the Infinispan server");
                assertThatThrownBy(() -> manager.getCache(""))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The default cache does not exist on the Infinispan server");
            } finally {
                manager.stop();
            }
        }
    }

    @Test
    void missingCacheWithFlagsFailsWithTheCacheName() throws Exception {
        InfinispanRemoteConfiguration conf = configuration();
        conf.setFlags(Flag.FORCE_RETURN_VALUE);
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteManager manager = new InfinispanRemoteManager(context, conf);
            manager.start();
            try {
                assertThatThrownBy(() -> InfinispanRemoteUtil.getCacheWithFlags(manager, "products",
                        Flag.FORCE_RETURN_VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The cache products does not exist on the Infinispan server");
            } finally {
                manager.stop();
            }
        }
    }

    @Test
    void producerWorksOnceTheCacheIsCreatedAfterStart() throws Exception {
        FakeServer server = new FakeServer();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteComponent component = new InfinispanRemoteComponent(context);
            InfinispanRemoteEndpoint endpoint
                    = new InfinispanRemoteEndpoint("infinispan:products", "products", component, configuration(server));
            InfinispanRemoteProducer producer = (InfinispanRemoteProducer) endpoint.createProducer();
            producer.setCamelContext(context);

            // the endpoint and the producer start although the cache does not exist yet: the producer
            // resolves the cache per message, so only the message fails, naming the cache
            endpoint.start();
            producer.start();
            try {
                assertThatThrownBy(() -> producer.onPut(putMessage(context)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The cache products does not exist on the Infinispan server");

                server.createCache();

                producer.onPut(putMessage(context));
                assertThat(server.value("1")).isEqualTo("one");
            } finally {
                producer.stop();
                endpoint.stop();
            }
        }
    }

    @Test
    void repositoryWorksOnceTheCacheIsCreatedAfterStart() throws Exception {
        FakeServer server = new FakeServer();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteIdempotentRepository repository = new InfinispanRemoteIdempotentRepository("products");
            repository.setCamelContext(context);
            repository.setConfiguration(configuration(server));

            // the repository starts although the cache does not exist yet: it resolves the cache on
            // first use, so only that use fails, naming the cache, and the failed lookup is not kept
            repository.start();
            try {
                assertThatThrownBy(() -> repository.add("1"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("The cache products does not exist on the Infinispan server");

                server.createCache();

                assertThat(repository.add("1")).isTrue();
                assertThat(repository.add("1")).isFalse();
                assertThat(repository.contains("1")).isTrue();
            } finally {
                repository.shutdown();
            }
        }
    }

    @Test
    void consumerStopRemovesTheListenerFromTheCacheItStartedWith() throws Exception {
        FakeServer server = new FakeServer();
        server.createCache();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            InfinispanRemoteComponent component = new InfinispanRemoteComponent(context);
            InfinispanRemoteEndpoint endpoint
                    = new InfinispanRemoteEndpoint("infinispan:products", "products", component, configuration(server));
            InfinispanRemoteConsumer consumer = (InfinispanRemoteConsumer) endpoint.createConsumer(exchange -> {
            });

            endpoint.start();
            consumer.start();
            try {
                // the cache goes away on the server while the consumer runs: stopping the consumer
                // removes its listener from the cache it started with, without resolving it again
                server.deleteCache();
            } finally {
                consumer.stop();
                endpoint.stop();
            }
            assertThat(server.listenerRemoved).isTrue();
        }
    }

    private static Message putMessage(DefaultCamelContext context) {
        Message message = new DefaultExchange(context).getMessage();
        message.setHeader(InfinispanConstants.KEY, "1");
        message.setHeader(InfinispanConstants.VALUE, "one");
        return message;
    }

    private static InfinispanRemoteConfiguration configuration() {
        return configuration(new FakeServer());
    }

    private static InfinispanRemoteConfiguration configuration(FakeServer server) {
        InfinispanRemoteConfiguration conf = new InfinispanRemoteConfiguration();
        conf.setEmbeddingStoreEnabled(false);
        conf.setCacheContainer(server.cacheManager());
        return conf;
    }

    /**
     * A server that does not have the cache until {@link #createCache()} is called: as the Hot Rod client,
     * {@code RemoteCacheManager.getCache} gives {@code null} for it until then, and the cache after that.
     */
    private static final class FakeServer {
        private final Map<Object, Object> values = new HashMap<>();
        private final RemoteCache<Object, Object> cache = cacheProxy();
        private volatile boolean cacheCreated;
        private volatile boolean listenerRemoved;

        void createCache() {
            cacheCreated = true;
        }

        void deleteCache() {
            cacheCreated = false;
        }

        Object value(Object key) {
            return values.get(key);
        }

        RemoteCacheManager cacheManager() {
            return new RemoteCacheManager(false) {
                @Override
                @SuppressWarnings("unchecked")
                public <K, V> RemoteCache<K, V> getCache() {
                    return cacheCreated ? (RemoteCache<K, V>) cache : null;
                }

                @Override
                @SuppressWarnings("unchecked")
                public <K, V> RemoteCache<K, V> getCache(String cacheName) {
                    return cacheCreated ? (RemoteCache<K, V>) cache : null;
                }
            };
        }

        @SuppressWarnings("unchecked")
        private RemoteCache<Object, Object> cacheProxy() {
            Object[] self = new Object[1];
            self[0] = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { RemoteCache.class },
                    (proxy, method, args) -> switch (method.getName()) {
                        case "toString" -> "FakeRemoteCache";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "getName" -> "products";
                        case "withFlags" -> self[0];
                        case "put" -> values.put(args[0], args[1]);
                        case "putIfAbsent" -> values.putIfAbsent(args[0], args[1]);
                        case "containsKey" -> values.containsKey(args[0]);
                        case "addClientListener" -> null;
                        case "removeClientListener" -> {
                            listenerRemoved = true;
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            return (RemoteCache<Object, Object>) self[0];
        }
    }
}
