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
package org.apache.camel.component.micrometer.prometheus;

import org.apache.camel.component.micrometer.eventnotifier.MicrometerEventNotifierService;
import org.apache.camel.component.micrometer.eventnotifier.MicrometerExchangeEventNotifier;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ManagementStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28007: logMetricsOnShutdown must work regardless of the enableExchangeEventNotifier setting.
 */
class MicrometerPrometheusLogMetricsOnShutdownTest {

    private DefaultCamelContext camelContext;

    @BeforeEach
    void setUp() throws Exception {
        camelContext = new DefaultCamelContext();
        camelContext.disableJMX();
    }

    @AfterEach
    void tearDown() throws Exception {
        camelContext.stop();
    }

    /**
     * When enableExchangeEventNotifier=true (default), the existing path via MicrometerExchangeEventNotifier still
     * works: a MicrometerExchangeEventNotifier must be registered.
     */
    @Test
    void logMetricsOnShutdownWithExchangeEventNotifierEnabled() throws Exception {
        MicrometerPrometheus mp = new MicrometerPrometheus();
        mp.setCamelContext(camelContext);
        mp.setEnableExchangeEventNotifier(true);
        mp.setLogMetricsOnShutdown(true);
        mp.setEnableRoutePolicy(false);
        mp.setEnableRouteEventNotifier(false);

        mp.doInit();

        ManagementStrategy ms = camelContext.getManagementStrategy();
        boolean hasExchangeNotifier = ms.getEventNotifiers().stream()
                .anyMatch(n -> n instanceof MicrometerExchangeEventNotifier);
        assertThat(hasExchangeNotifier)
                .as("MicrometerExchangeEventNotifier must be registered when enableExchangeEventNotifier=true")
                .isTrue();
    }

    /**
     * CAMEL-28007 bug 1: when enableExchangeEventNotifier=false, logMetricsOnShutdown was silently ignored because the
     * MicrometerEventNotifierService was never created. The fix must register a MicrometerEventNotifierService directly
     * so shutdown logging still fires.
     */
    @Test
    void logMetricsOnShutdownWithExchangeEventNotifierDisabled() throws Exception {
        MicrometerPrometheus mp = new MicrometerPrometheus();
        mp.setCamelContext(camelContext);
        mp.setEnableExchangeEventNotifier(false);
        mp.setLogMetricsOnShutdown(true);
        mp.setEnableRoutePolicy(false);
        mp.setEnableRouteEventNotifier(false);

        mp.doInit();

        // No MicrometerExchangeEventNotifier should be registered
        ManagementStrategy ms = camelContext.getManagementStrategy();
        boolean hasExchangeNotifier = ms.getEventNotifiers().stream()
                .anyMatch(n -> n instanceof MicrometerExchangeEventNotifier);
        assertThat(hasExchangeNotifier)
                .as("MicrometerExchangeEventNotifier must NOT be registered when enableExchangeEventNotifier=false")
                .isFalse();

        // But a MicrometerEventNotifierService must be registered for shutdown logging
        MicrometerEventNotifierService service = camelContext.hasService(MicrometerEventNotifierService.class);
        assertThat(service)
                .as("MicrometerEventNotifierService must be registered when logMetricsOnShutdown=true even if "
                    + "enableExchangeEventNotifier=false (CAMEL-28007)")
                .isNotNull();
        assertThat(service.isLogMetricsOnShutdown())
                .as("MicrometerEventNotifierService must have logMetricsOnShutdown=true")
                .isTrue();
    }

    /**
     * When both enableExchangeEventNotifier=false and logMetricsOnShutdown=false, no MicrometerEventNotifierService
     * should be created (no overhead).
     */
    @Test
    void noServiceRegisteredWhenBothDisabled() throws Exception {
        MicrometerPrometheus mp = new MicrometerPrometheus();
        mp.setCamelContext(camelContext);
        mp.setEnableExchangeEventNotifier(false);
        mp.setLogMetricsOnShutdown(false);
        mp.setEnableRoutePolicy(false);
        mp.setEnableRouteEventNotifier(false);

        mp.doInit();

        MicrometerEventNotifierService service = camelContext.hasService(MicrometerEventNotifierService.class);
        assertThat(service)
                .as("No MicrometerEventNotifierService should be created when both flags are false")
                .isNull();
    }
}
