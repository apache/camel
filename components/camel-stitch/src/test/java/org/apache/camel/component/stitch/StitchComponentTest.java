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
package org.apache.camel.component.stitch;

import java.net.SocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import io.netty.resolver.AddressResolverGroup;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.stitch.client.StitchClient;
import org.apache.camel.component.stitch.client.StitchRegion;
import org.apache.camel.component.stitch.client.models.StitchRequestBody;
import org.apache.camel.component.stitch.client.models.StitchResponse;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.ConnectionObserver;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;
import reactor.netty.transport.TransportConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StitchComponentTest extends CamelTestSupport {

    @Test
    void testNormalProperties() {
        final String uri = "stitch:my_table?token=mytoken&region=north_america";

        final StitchEndpoint endpoint = context.getEndpoint(uri, StitchEndpoint.class);

        assertEquals("my_table", endpoint.getConfiguration().getTableName());
        assertEquals("mytoken", endpoint.getConfiguration().getToken());
        assertEquals(StitchRegion.NORTH_AMERICA, endpoint.getConfiguration().getRegion());
    }

    @Test
    void testIfNotAllProperties() {
        final String uri2 = "stitch:my_table?region=north_america";

        assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri2, StitchEndpoint.class));
    }

    @Test
    void testTokenNotNeededWithStitchClient() {
        final StitchClient client = new StitchClient() {
            @Override
            public Mono<StitchResponse> batch(StitchRequestBody requestBody) {
                return Mono.empty();
            }

            @Override
            public void close() {
                // noop
            }
        };
        context.getRegistry().bind("myClient", client);

        final StitchEndpoint endpoint = context.getEndpoint("stitch:my_table?stitchClient=#myClient", StitchEndpoint.class);

        assertSame(client, endpoint.getConfiguration().getStitchClient());
    }

    @Test
    void testStopDoesNotDisposeConnectionProviderAndRestartCreatesNewClient() throws Exception {
        final RecordingConnectionProvider connectionProvider = new RecordingConnectionProvider();
        context.getRegistry().bind("myProvider", connectionProvider);
        final StitchEndpoint endpoint = context.getEndpoint(
                "stitch:my_table?token=mytoken&connectionProvider=#myProvider", StitchEndpoint.class);

        endpoint.start();
        final StitchClient first = endpoint.getStitchClient();
        assertNotNull(first);

        endpoint.stop();
        // the connection provider of the user can be shared with others
        assertFalse(connectionProvider.isDisposed());
        assertNull(endpoint.getStitchClient());

        endpoint.start();
        assertNotNull(endpoint.getStitchClient());
        assertNotSame(first, endpoint.getStitchClient());
        endpoint.stop();
        assertFalse(connectionProvider.isDisposed());
    }

    @Test
    void testStopDoesNotDisposeHttpClient() throws Exception {
        final RecordingConnectionProvider connectionProvider = new RecordingConnectionProvider();
        context.getRegistry().bind("myHttpClient", HttpClient.create(connectionProvider));
        final StitchEndpoint endpoint = context.getEndpoint(
                "stitch:my_table?token=mytoken&httpClient=#myHttpClient", StitchEndpoint.class);

        endpoint.start();
        endpoint.stop();

        assertFalse(connectionProvider.isDisposed());
    }

    /**
     * Records whether it is disposed (a fresh PooledConnectionProvider reports itself disposed while it has no pools).
     */
    private static final class RecordingConnectionProvider implements ConnectionProvider {
        private final AtomicBoolean disposed = new AtomicBoolean();

        @Override
        public Mono<? extends Connection> acquire(
                TransportConfig config, ConnectionObserver observer, Supplier<? extends SocketAddress> remoteAddress,
                AddressResolverGroup<?> resolverGroup) {
            return Mono.error(new UnsupportedOperationException("not used in the test"));
        }

        @Override
        public Mono<Void> disposeLater() {
            return Mono.fromRunnable(() -> disposed.set(true));
        }

        @Override
        public boolean isDisposed() {
            return disposed.get();
        }
    }
}
