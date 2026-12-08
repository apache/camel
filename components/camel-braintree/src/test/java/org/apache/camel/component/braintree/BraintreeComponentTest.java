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
package org.apache.camel.component.braintree;

import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.braintreegateway.BraintreeGateway;
import com.braintreegateway.Environment;
import org.apache.camel.component.braintree.internal.BraintreeApiName;
import org.apache.camel.component.braintree.internal.BraintreeLogHandler;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BraintreeComponentTest {

    @Test
    public void testLoggerConfiguration() {
        BraintreeConfiguration configuration = createBraintreeConfiguration();
        configuration.setHttpLogLevel(Level.WARNING.getName());

        BraintreeComponent component = new BraintreeComponent();
        component.createEndpoint("braintree:clientToken", "generate", BraintreeApiName.CLIENT_TOKEN, configuration);

        BraintreeGateway braintreeGateway = component.getGateway(configuration);
        Logger logger = braintreeGateway.getConfiguration().getLogger();
        assertEquals(Level.WARNING, logger.getLevel());
        assertEquals(1, logger.getHandlers().length);
        assertTrue(logger.getHandlers()[0] instanceof BraintreeLogHandler);
    }

    @Test
    public void testBraintreeLogHandlerDisabled() {
        BraintreeConfiguration configuration = createBraintreeConfiguration();

        BraintreeComponent component = new BraintreeComponent();
        component.setConfiguration(configuration);
        component.getConfiguration().setLogHandlerEnabled(false);
        component.createEndpoint("", "", BraintreeApiName.CLIENT_TOKEN, configuration);

        BraintreeGateway braintreeGateway = component.getGateway(configuration);
        Logger logger = braintreeGateway.getConfiguration().getLogger();
        assertEquals(0, logger.getHandlers().length);
    }

    @Test
    public void testEndpointsWithSameConfigurationShareGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeGateway first = component.getGateway(createBraintreeConfiguration());
        BraintreeConfiguration other = createBraintreeConfiguration();
        other.setEnvironment("sandbox");
        BraintreeGateway second = component.getGateway(other);

        assertSame(first, second);
    }

    @Test
    public void testEndpointsWithDifferentKeysOfSameMerchantUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeConfiguration first = createBraintreeConfiguration();
        BraintreeConfiguration second = createBraintreeConfiguration();
        second.setPublicKey("other-public-key");
        second.setPrivateKey("other-private-key");

        BraintreeGateway firstGateway = component.getGateway(first);
        BraintreeGateway secondGateway = component.getGateway(second);

        assertNotSame(firstGateway, secondGateway);
        assertEquals("dummy-public-key", firstGateway.getConfiguration().getPublicKey());
        assertEquals("other-public-key", secondGateway.getConfiguration().getPublicKey());
        assertEquals("other-private-key", secondGateway.getConfiguration().getPrivateKey());
    }

    @Test
    public void testEndpointsWithDifferentEnvironmentOfSameMerchantUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeConfiguration first = createBraintreeConfiguration();
        first.setEnvironment("production");
        BraintreeConfiguration second = createBraintreeConfiguration();

        BraintreeGateway firstGateway = component.getGateway(first);
        BraintreeGateway secondGateway = component.getGateway(second);

        assertNotSame(firstGateway, secondGateway);
        assertEquals(Environment.PRODUCTION, firstGateway.getConfiguration().getEnvironment());
        assertEquals(Environment.SANDBOX, secondGateway.getConfiguration().getEnvironment());
    }

    @Test
    public void testEndpointsWithDifferentReadTimeoutOrProxyUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeGateway plain = component.getGateway(createBraintreeConfiguration());

        BraintreeConfiguration withTimeout = createBraintreeConfiguration();
        withTimeout.setHttpReadTimeout(5000);
        BraintreeGateway timeoutGateway = component.getGateway(withTimeout);

        BraintreeConfiguration withProxy = createBraintreeConfiguration();
        withProxy.setProxyHost("localhost");
        withProxy.setProxyPort(3128);
        BraintreeGateway proxyGateway = component.getGateway(withProxy);

        assertNotSame(plain, timeoutGateway);
        assertNotSame(plain, proxyGateway);
        assertNotSame(timeoutGateway, proxyGateway);
        assertEquals(5000, timeoutGateway.getConfiguration().getTimeout());
        assertTrue(proxyGateway.getConfiguration().usesProxy());
    }

    @Test
    public void testEndpointsWithSameAccessTokenShareGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeConfiguration first = createAccessTokenConfiguration("access_token$sandbox$merchant-a$first");
        BraintreeConfiguration second = createAccessTokenConfiguration("access_token$sandbox$merchant-a$first");
        // with an access token, the environment, merchant and keys come from the token
        second.setMerchantId("other-merchant-id");
        second.setPublicKey("other-public-key");

        assertSame(component.getGateway(first), component.getGateway(second));
    }

    @Test
    public void testEndpointsWithDifferentAccessTokensUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeGateway first
                = component.getGateway(createAccessTokenConfiguration("access_token$sandbox$merchant-a$first"));
        BraintreeGateway second
                = component.getGateway(createAccessTokenConfiguration("access_token$sandbox$merchant-a$second"));

        assertNotSame(first, second);
    }

    @Test
    public void testAccessTokenAndKeyEndpointsOfSameMerchantUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeGateway keys = component.getGateway(createBraintreeConfiguration());
        BraintreeGateway token
                = component.getGateway(createAccessTokenConfiguration("access_token$sandbox$dummy-merchant-id$first"));

        assertNotSame(keys, token);
    }

    @Test
    public void testEndpointsWithDifferentHttpLoggingOptionsUseTheirOwnGateway() {
        BraintreeComponent component = new BraintreeComponent();

        BraintreeGateway plain = component.getGateway(createBraintreeConfiguration());

        BraintreeConfiguration withLogName = createBraintreeConfiguration();
        withLogName.setHttpLogName("camel.braintree.test." + UUID.randomUUID());
        BraintreeGateway logNameGateway = component.getGateway(withLogName);

        BraintreeConfiguration withLogLevel = createBraintreeConfiguration();
        withLogLevel.setHttpLogLevel(Level.FINE.getName());
        BraintreeGateway logLevelGateway = component.getGateway(withLogLevel);

        BraintreeConfiguration withoutLogHandler = createBraintreeConfiguration();
        withoutLogHandler.setLogHandlerEnabled(false);
        BraintreeGateway noLogHandlerGateway = component.getGateway(withoutLogHandler);

        assertNotSame(plain, logNameGateway);
        assertNotSame(plain, logLevelGateway);
        assertNotSame(plain, noLogHandlerGateway);
        assertNotSame(logNameGateway, logLevelGateway);
        assertNotSame(logLevelGateway, noLogHandlerGateway);
    }

    @Test
    public void testGatewaysAreRecreatedAfterComponentRestart() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            BraintreeComponent component = new BraintreeComponent(context);
            component.start();
            BraintreeGateway before = component.getGateway(createBraintreeConfiguration());
            component.stop();

            component.start();
            BraintreeGateway after = component.getGateway(createBraintreeConfiguration());
            component.stop();

            assertNotSame(before, after);
        }
    }

    private BraintreeConfiguration createAccessTokenConfiguration(String accessToken) {
        BraintreeConfiguration configuration = new BraintreeConfiguration();
        configuration.setAccessToken(accessToken);
        return configuration;
    }

    private BraintreeConfiguration createBraintreeConfiguration() {
        BraintreeConfiguration configuration = new BraintreeConfiguration();
        configuration.setEnvironment("SANDBOX");
        configuration.setMerchantId("dummy-merchant-id");
        configuration.setPublicKey("dummy-public-key");
        configuration.setPrivateKey("dummy-private-key");
        return configuration;
    }

}
