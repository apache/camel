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
package org.apache.camel.component.fhir;

import java.util.List;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.IRestfulClientFactory;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.impl.GenericClient;
import ca.uhn.fhir.rest.client.interceptor.BasicAuthInterceptor;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import org.apache.camel.component.fhir.internal.FhirHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FhirBugFixesTest {

    @Test
    void sharedFhirContextNotMutatedByEndpoint() throws Exception {
        FhirContext sharedContext = new FhirContext(FhirVersionEnum.R4);
        IRestfulClientFactory originalFactory = sharedContext.getRestfulClientFactory();
        originalFactory.setServerValidationMode(ServerValidationModeEnum.NEVER);
        int originalTimeout = originalFactory.getSocketTimeout();

        FhirConfiguration config = new FhirConfiguration();
        config.setFhirContext(sharedContext);
        config.setServerUrl("http://localhost:8080/fhir");
        config.setSocketTimeout(99999);
        config.setValidationMode("NEVER");

        try (DefaultCamelContext camelContext = new DefaultCamelContext()) {
            IGenericClient client = FhirHelper.createClient(config, camelContext);

            IRestfulClientFactory factoryAfter = sharedContext.getRestfulClientFactory();
            assertNotSame(99999, factoryAfter.getSocketTimeout(),
                    "Shared FhirContext factory should not have endpoint-specific timeout");
            assertEquals(originalTimeout, factoryAfter.getSocketTimeout());
        }
    }

    @Test
    void accessTokenTakesPrecedenceOverUsername() throws Exception {
        FhirConfiguration config = new FhirConfiguration();
        config.setServerUrl("http://localhost:8080/fhir");
        config.setUsername("user");
        config.setPassword("pass");
        config.setAccessToken("my-token");

        try (DefaultCamelContext camelContext = new DefaultCamelContext()) {
            IGenericClient client = FhirHelper.createClient(config, camelContext);
            GenericClient gc = (GenericClient) client;
            List<Object> interceptors = gc.getInterceptorService().getAllRegisteredInterceptors();

            boolean hasBearerToken = interceptors.stream().anyMatch(i -> i instanceof BearerTokenAuthInterceptor);
            boolean hasBasicAuth = interceptors.stream().anyMatch(i -> i instanceof BasicAuthInterceptor);

            assertTrue(hasBearerToken, "Bearer token interceptor should be registered");
            assertFalse(hasBasicAuth, "Basic auth interceptor should NOT be registered when accessToken is set");
        }
    }

    @Test
    void onlyBasicAuthWhenNoAccessToken() throws Exception {
        FhirConfiguration config = new FhirConfiguration();
        config.setServerUrl("http://localhost:8080/fhir");
        config.setUsername("user");
        config.setPassword("pass");

        try (DefaultCamelContext camelContext = new DefaultCamelContext()) {
            IGenericClient client = FhirHelper.createClient(config, camelContext);
            GenericClient gc = (GenericClient) client;
            List<Object> interceptors = gc.getInterceptorService().getAllRegisteredInterceptors();

            boolean hasBearerToken = interceptors.stream().anyMatch(i -> i instanceof BearerTokenAuthInterceptor);
            boolean hasBasicAuth = interceptors.stream().anyMatch(i -> i instanceof BasicAuthInterceptor);

            assertTrue(hasBasicAuth, "Basic auth interceptor should be registered");
            assertFalse(hasBearerToken, "Bearer token interceptor should NOT be registered when no accessToken");
        }
    }
}
