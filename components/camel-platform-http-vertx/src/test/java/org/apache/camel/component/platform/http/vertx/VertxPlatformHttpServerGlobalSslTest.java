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
package org.apache.camel.component.platform.http.vertx;

import io.vertx.core.http.HttpServerOptions;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * useGlobalSslContextParameters without a global SSL configuration leaves the server without TLS, which is told with a
 * WARN.
 */
public class VertxPlatformHttpServerGlobalSslTest {

    @Test
    public void testGlobalSslAskedForButMissing() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
            configuration.setUseGlobalSslContextParameters(true);

            assertTrue(VertxPlatformHttpServerSupport.isGlobalSslMissing(configuration, context));
            HttpServerOptions options
                    = VertxPlatformHttpServerSupport.configureSSL(new HttpServerOptions(), configuration, context);
            assertFalse(options.isSsl());
        }
    }

    @Test
    public void testGlobalSslConfigured() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.setSSLContextParameters(new SSLContextParameters());
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
            configuration.setUseGlobalSslContextParameters(true);

            assertFalse(VertxPlatformHttpServerSupport.isGlobalSslMissing(configuration, context));
        }
    }

    @Test
    public void testGlobalSslNotAskedFor() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();

            assertFalse(VertxPlatformHttpServerSupport.isGlobalSslMissing(configuration, context));
        }
    }
}
