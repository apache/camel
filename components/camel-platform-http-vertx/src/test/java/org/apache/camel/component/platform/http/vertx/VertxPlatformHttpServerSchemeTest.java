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

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The scheme of the server must follow the SSL setup of the server (see VertxPlatformHttpServerSupport.configureSSL),
 * as the dev consoles and the Camel CLI print URLs with it: a server with SSL is not reached with http.
 */
class VertxPlatformHttpServerSchemeTest {

    @Test
    void httpWithoutSsl() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            assertEquals("http", server(context, new VertxPlatformHttpServerConfiguration()).getScheme());
        }
    }

    @Test
    void httpsWithSslContextParameters() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
            configuration.setSslContextParameters(new SSLContextParameters());
            assertEquals("https", server(context, configuration).getScheme());
        }
    }

    @Test
    void httpsWithGlobalSslContextParameters() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.setSSLContextParameters(new SSLContextParameters());
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
            configuration.setUseGlobalSslContextParameters(true);
            assertEquals("https", server(context, configuration).getScheme());
        }
    }

    @Test
    void httpWhenGlobalSslContextParametersAreMissing() throws Exception {
        // using the global SSL configuration without one sets up no SSL
        try (CamelContext context = new DefaultCamelContext()) {
            VertxPlatformHttpServerConfiguration configuration = new VertxPlatformHttpServerConfiguration();
            configuration.setUseGlobalSslContextParameters(true);
            assertEquals("http", server(context, configuration).getScheme());
        }
    }

    private static VertxPlatformHttpServer server(CamelContext context, VertxPlatformHttpServerConfiguration configuration) {
        VertxPlatformHttpServer server = new VertxPlatformHttpServer(configuration);
        server.setCamelContext(context);
        return server;
    }
}
