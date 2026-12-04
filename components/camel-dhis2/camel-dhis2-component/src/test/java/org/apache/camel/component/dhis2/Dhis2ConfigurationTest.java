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
import org.apache.camel.test.junit6.CamelTestSupport;
import org.hisp.dhis.integration.sdk.api.Dhis2Client;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class Dhis2ConfigurationTest extends CamelTestSupport {

    @Test
    void testClientCachingWithSharedConfiguration() throws Exception {
        CamelContext context = context();
        Dhis2Configuration configuration = new Dhis2Configuration();
        configuration.setBaseApiUrl("http://localhost:8080/api");
        configuration.setUsername("admin");
        configuration.setPassword("district");

        Dhis2Component component = new Dhis2Component(context);
        component.setConfiguration(configuration);

        Dhis2Client client1 = component.getClient(configuration);
        Dhis2Client client2 = component.getClient(configuration);

        assertNotNull(client1);
        assertSame(client1, client2, "Shared configuration should return the same cached client");
    }

    @Test
    void testClientCachingWithEqualConfiguration() throws Exception {
        CamelContext context = context();
        Dhis2Configuration sharedConfig = new Dhis2Configuration();
        sharedConfig.setBaseApiUrl("http://localhost:8080/api");
        sharedConfig.setUsername("admin");
        sharedConfig.setPassword("district");

        Dhis2Component component = new Dhis2Component(context);
        component.setConfiguration(sharedConfig);

        Dhis2Configuration equalConfig = new Dhis2Configuration();
        equalConfig.setBaseApiUrl("http://localhost:8080/api");
        equalConfig.setUsername("admin");
        equalConfig.setPassword("district");

        Dhis2Client client1 = component.getClient(sharedConfig);
        Dhis2Client client2 = component.getClient(equalConfig);

        assertNotNull(client1);
        assertSame(client1, client2, "Equal configuration should return the same cached client");
    }

    @Test
    void testClientCachingWithPersonalAccessToken() throws Exception {
        CamelContext context = context();
        Dhis2Configuration configuration = new Dhis2Configuration();
        configuration.setBaseApiUrl("http://localhost:8080/api");
        configuration.setPersonalAccessToken("d2pat_abc123");

        Dhis2Component component = new Dhis2Component(context);
        component.setConfiguration(configuration);

        Dhis2Client client1 = component.getClient(configuration);
        Dhis2Client client2 = component.getClient(configuration);

        assertNotNull(client1);
        assertSame(client1, client2, "Shared PAT configuration should return the same cached client");
    }

    @Test
    void testClientNotCachedForDifferentConfiguration() throws Exception {
        CamelContext context = context();
        Dhis2Configuration sharedConfig = new Dhis2Configuration();
        sharedConfig.setBaseApiUrl("http://localhost:8080/api");
        sharedConfig.setUsername("admin");
        sharedConfig.setPassword("district");

        Dhis2Component component = new Dhis2Component(context);
        component.setConfiguration(sharedConfig);

        Dhis2Configuration endpointConfig = new Dhis2Configuration();
        endpointConfig.setBaseApiUrl("http://localhost:9090/api");
        endpointConfig.setUsername("user");
        endpointConfig.setPassword("pass");

        Dhis2Client sharedClient = component.getClient(sharedConfig);
        Dhis2Client endpointClient = component.getClient(endpointConfig);

        assertNotNull(sharedClient);
        assertNotNull(endpointClient);
        assertNotSame(sharedClient, endpointClient, "Different configuration should return different clients");
    }

    @Test
    void testMissingBaseApiUrlThrowsException() throws Exception {
        CamelContext context = context();
        Dhis2Configuration configuration = new Dhis2Configuration();
        configuration.setUsername("admin");
        configuration.setPassword("district");

        Dhis2Component component = new Dhis2Component(context);

        RuntimeCamelException exception
                = assertThrows(RuntimeCamelException.class, () -> component.getClient(configuration));
        assertEquals("Bad DHIS2 endpoint configuration: baseApiUrl is required when client is not set",
                exception.getMessage());
    }

    @Test
    void testNullBaseApiUrlWithSharedConfigThrowsException() throws Exception {
        CamelContext context = context();
        Dhis2Configuration configuration = new Dhis2Configuration();
        configuration.setUsername("admin");
        configuration.setPassword("district");

        Dhis2Component component = new Dhis2Component(context);
        component.setConfiguration(configuration);

        RuntimeCamelException exception
                = assertThrows(RuntimeCamelException.class, () -> component.getClient(configuration));
        assertEquals("Bad DHIS2 endpoint configuration: baseApiUrl is required when client is not set",
                exception.getMessage());
    }
}
