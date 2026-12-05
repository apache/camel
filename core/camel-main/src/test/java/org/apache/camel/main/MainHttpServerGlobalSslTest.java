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
package org.apache.camel.main;

import org.apache.camel.CamelContext;
import org.apache.camel.Service;
import org.apache.camel.support.service.ServiceSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The HTTP server and the HTTP management server use the global SSL context automatically, unless
 * useGlobalSslContextParameters is configured explicitly.
 */
public class MainHttpServerGlobalSslTest {

    @Test
    public void testGlobalSslUsedByDefault() {
        MyHttpServerFactory factory = new MyHttpServerFactory();
        Main main = createMain(factory);
        main.start();
        try {
            assertNotNull(factory.server);
            assertNotNull(factory.management);
            assertTrue(factory.server.isUseGlobalSslContextParameters());
            assertTrue(factory.management.isUseGlobalSslContextParameters());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testServerExplicitNotUsingGlobalSsl() {
        MyHttpServerFactory factory = new MyHttpServerFactory();
        Main main = createMain(factory);
        main.addProperty("camel.server.useGlobalSslContextParameters", "false");
        main.start();
        try {
            assertFalse(factory.server.isUseGlobalSslContextParameters());
            assertTrue(factory.management.isUseGlobalSslContextParameters());
        } finally {
            main.stop();
        }
    }

    @Test
    public void testManagementExplicitNotUsingGlobalSsl() {
        MyHttpServerFactory factory = new MyHttpServerFactory();
        Main main = createMain(factory);
        main.addProperty("camel.server.useGlobalSslContextParameters", "true");
        main.addProperty("camel.management.useGlobalSslContextParameters", "false");
        main.start();
        try {
            assertTrue(factory.server.isUseGlobalSslContextParameters());
            assertFalse(factory.management.isUseGlobalSslContextParameters());
        } finally {
            main.stop();
        }
    }

    private static Main createMain(MyHttpServerFactory factory) {
        Main main = new Main();
        main.bind("myFactory", factory);
        main.addProperty("camel.ssl.enabled", "true");
        main.addProperty("camel.ssl.selfSigned", "true");
        main.addProperty("camel.server.enabled", "true");
        main.addProperty("camel.management.enabled", "true");
        return main;
    }

    public static class MyHttpServerFactory implements MainHttpServerFactory {
        private HttpServerConfigurationProperties server;
        private HttpManagementServerConfigurationProperties management;

        @Override
        public Service newHttpServer(CamelContext camelContext, HttpServerConfigurationProperties configuration) {
            this.server = configuration;
            return new ServiceSupport() {
            };
        }

        @Override
        public Service newHttpManagementServer(
                CamelContext camelContext, HttpManagementServerConfigurationProperties configuration) {
            this.management = configuration;
            return new ServiceSupport() {
            };
        }
    }
}
