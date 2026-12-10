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
package org.apache.camel.component.dhis2;

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.hisp.dhis.integration.sdk.Dhis2ClientBuilder;
import org.hisp.dhis.integration.sdk.api.Dhis2Client;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

public class Dhis2ComponentTestCase {
    @Test
    public void testGetClientThrowsExceptionGivenDhis2ConfigurationWithDhis2ClientAndBaseApiUrl() {
        Dhis2Configuration dhis2Configuration = new Dhis2Configuration();
        dhis2Configuration.setBaseApiUrl("https://play.dhis2.org/40.2.2/api");
        dhis2Configuration
                .setClient(Dhis2ClientBuilder.newClient("https://play.dhis2.org/40.2.2/api", "admin", "district").build());

        Dhis2Component dhis2Component = new Dhis2Component();
        RuntimeCamelException runtimeCamelException
                = assertThrows(RuntimeCamelException.class, () -> dhis2Component.getClient(dhis2Configuration));
        assertEquals(
                "Bad DHIS2 endpoint configuration: client option is mutually exclusive to baseApiUrl, username, password, and personalAccessToken. Either set (1) `client`, or (2) `baseApiUrl` and `username` and `password`, or (3) `baseApiUrl` and `personalAccessToken`",
                runtimeCamelException.getMessage());
    }

    @ParameterizedTest
    @CsvSource({ "admin,district,secret", ",district,secret", "admin,,secret" })
    public void testGetClientThrowsExceptionGivenDhis2ConfigurationWithNonEmptyMutuallyExclusiveCredentials(
            String username, String password, String personalAccessToken) {
        Dhis2Configuration dhis2Configuration = new Dhis2Configuration();
        dhis2Configuration.setBaseApiUrl("https://play.dhis2.org/40.2.2/api");
        dhis2Configuration.setUsername(username);
        dhis2Configuration.setPassword(password);
        dhis2Configuration.setPersonalAccessToken(personalAccessToken);

        Dhis2Component dhis2Component = new Dhis2Component();
        RuntimeCamelException runtimeCamelException
                = assertThrows(RuntimeCamelException.class, () -> dhis2Component.getClient(dhis2Configuration));
        assertEquals(
                "Bad DHIS2 authentication configuration: Personal access token authentication and basic authentication are mutually exclusive. Either set `personalAccessToken` or both `username` and `password`",
                runtimeCamelException.getMessage());
    }

    @ParameterizedTest
    @CsvSource(value = { "admin,district,' '", "' ',' ',secret" })
    public void testGetClientDoesNotThrowExceptionGivenDhis2ConfigurationWithEmptyMutuallyExclusiveCredentials(
            String username, String password, String personalAccessToken) {
        Dhis2Configuration dhis2Configuration = new Dhis2Configuration();
        dhis2Configuration.setBaseApiUrl("https://play.dhis2.org/40.2.2/api");
        dhis2Configuration.setUsername(username);
        dhis2Configuration.setPassword(password);
        dhis2Configuration.setPersonalAccessToken(personalAccessToken);

        Dhis2Component dhis2Component = new Dhis2Component();
        assertDoesNotThrow(() -> {
            dhis2Component.getClient(dhis2Configuration);
        });
    }

    @Test
    public void testGetClientThrowsExceptionGivenMissingBaseApiUrl() {
        Dhis2Configuration dhis2Configuration = new Dhis2Configuration();
        dhis2Configuration.setUsername("admin");
        dhis2Configuration.setPassword("district");

        Dhis2Component dhis2Component = new Dhis2Component();
        IllegalArgumentException exception
                = assertThrows(IllegalArgumentException.class, () -> dhis2Component.getClient(dhis2Configuration));
        assertEquals("baseApiUrl must be set when client is not provided", exception.getMessage());
    }

    @Test
    public void testGetClientThrowsExceptionGivenEmptyBaseApiUrl() {
        Dhis2Configuration dhis2Configuration = new Dhis2Configuration();
        dhis2Configuration.setBaseApiUrl("   ");
        dhis2Configuration.setUsername("admin");
        dhis2Configuration.setPassword("district");

        Dhis2Component dhis2Component = new Dhis2Component();
        IllegalArgumentException exception
                = assertThrows(IllegalArgumentException.class, () -> dhis2Component.getClient(dhis2Configuration));
        assertEquals("baseApiUrl must be set when client is not provided", exception.getMessage());
    }

    @Test
    void testSharedClientIsReturnedForEndpointsWithSameConnectionSettings() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            Dhis2Component component = new Dhis2Component(context);

            Dhis2Configuration config = new Dhis2Configuration();
            config.setBaseApiUrl("https://play.dhis2.org/40.2.2/api");
            config.setUsername("admin");
            config.setPassword("district");
            component.setConfiguration(config);

            context.addComponent("dhis2", component);
            context.start();

            Dhis2Endpoint e1 = context.getEndpoint("dhis2://get/resource?path=organisationUnits", Dhis2Endpoint.class);
            Dhis2Endpoint e2 = context.getEndpoint("dhis2://get/resource?path=dataElements", Dhis2Endpoint.class);

            Dhis2Client client1 = e1.getClient();
            Dhis2Client client2 = e2.getClient();

            assertSame(client1, client2,
                    "Two endpoints with identical connection settings should share the same Dhis2Client instance");
        }
    }
}
