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
package org.apache.camel.component.twilio;

import org.apache.camel.FailedToStartComponentException;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for CAMEL-27976: component configuration shadowing and credential check bugs.
 */
class TwilioComponentTest {

    /**
     * Bug 1: TwilioComponent declared a private {@code configuration} field that shadowed
     * {@code AbstractApiComponent.configuration}. As a result, {@code setConfiguration()} only updated the subclass
     * field, while {@code createEndpointConfiguration()} (in the superclass) always saw {@code null} and never copied
     * component-level options to endpoints.
     * <p>
     * After the fix, {@code getConfiguration()}/{@code setConfiguration()} delegate to the superclass, so the
     * superclass field is kept in sync.
     */
    @Test
    void testSetConfigurationIsVisibleToSuperclass() {
        SuperclassConfigurationTwilioComponent component = new SuperclassConfigurationTwilioComponent();
        TwilioConfiguration cfg = new TwilioConfiguration();
        component.setConfiguration(cfg);

        Assertions.assertSame(cfg, component.getConfiguration(),
                "getConfiguration() must return the instance set via setConfiguration()");
        // createEndpointConfiguration() in AbstractApiComponent reads its own protected field, not getConfiguration(),
        // so that field must hold the instance (it stayed null while TwilioComponent shadowed it)
        Assertions.assertSame(cfg, component.superclassConfiguration(),
                "AbstractApiComponent.configuration must hold the instance set via setConfiguration()");
    }

    /**
     * Gives the test access to the protected {@code configuration} field of {@code AbstractApiComponent}.
     */
    private static final class SuperclassConfigurationTwilioComponent extends TwilioComponent {

        TwilioConfiguration superclassConfiguration() {
            return configuration;
        }
    }

    /**
     * Bug 2: The credential check used {@code &&} instead of {@code ||}, so a username-only configuration passed the
     * start check and failed at runtime with an NPE / HTTP 401.
     * <p>
     * After the fix, {@code ||} is used: having only one of username or password is treated as misconfiguration.
     */
    @Test
    void testStartFailsWithUsernameOnly() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            TwilioComponent component = new TwilioComponent(context);
            component.setUsername("ACxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
            // password intentionally not set
            context.addComponent("twilio", component);

            FailedToStartComponentException ex = Assertions.assertThrows(
                    FailedToStartComponentException.class,
                    context::start,
                    "Component must reject a username-only configuration");
            Assertions.assertInstanceOf(IllegalStateException.class, ex.getCause());
            Assertions.assertTrue(ex.getCause().getMessage().contains("Twilio component configuration is missing"),
                    "Exception message should indicate missing configuration, got: " + ex.getCause().getMessage());
        }
    }

    /**
     * Symmetric case: password-only must also be rejected.
     */
    @Test
    void testStartFailsWithPasswordOnly() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            TwilioComponent component = new TwilioComponent(context);
            component.setPassword("authtoken");
            // username intentionally not set
            context.addComponent("twilio", component);

            FailedToStartComponentException ex = Assertions.assertThrows(
                    FailedToStartComponentException.class,
                    context::start,
                    "Component must reject a password-only configuration");
            Assertions.assertInstanceOf(IllegalStateException.class, ex.getCause());
            Assertions.assertTrue(ex.getCause().getMessage().contains("Twilio component configuration is missing"),
                    "Exception message should indicate missing configuration, got: " + ex.getCause().getMessage());
        }
    }

    /**
     * No credentials at all must also be rejected (pre-existing behaviour preserved).
     */
    @Test
    void testStartFailsWithNoCredentials() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            TwilioComponent component = new TwilioComponent(context);
            context.addComponent("twilio", component);

            FailedToStartComponentException ex = Assertions.assertThrows(
                    FailedToStartComponentException.class,
                    context::start,
                    "Component must reject missing credentials");
            Assertions.assertInstanceOf(IllegalStateException.class, ex.getCause());
        }
    }
}
