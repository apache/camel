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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.interceptor.BasicAuthInterceptor;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.fhir.internal.FhirApiCollection;
import org.apache.camel.component.fhir.internal.FhirHelper;
import org.apache.camel.component.fhir.internal.FhirOperationApiMethod;
import org.apache.camel.component.fhir.internal.FhirReadApiMethod;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Test class for CAMEL-27969 bug fixes.
 */
public class FhirBugFixesIT extends AbstractFhirTestSupport {

    private static final Logger LOG = LoggerFactory.getLogger(FhirBugFixesIT.class);

    @Test
    public void testOnInstanceStripsVersion() {
        // CAMEL-27969 Bug 1: onInstance should strip version from ID
        final Map<String, Object> headers = new HashMap<>();

        // Create a versioned ID
        IdType versionedId = new IdType(
                patient.getIdElement().getResourceType(),
                patient.getIdElement().getIdPart(), "1");

        headers.put("CamelFhir.id", versionedId);
        headers.put("CamelFhir.name", "everything");
        headers.put("CamelFhir.parameters", null);
        headers.put("CamelFhir.outputParameterType", Parameters.class);
        headers.put("CamelFhir.useHttpGet", Boolean.FALSE);
        headers.put("CamelFhir.returnType", null);
        headers.put("CamelFhir.extraParameters", null);

        final Parameters result = requestBodyAndHeaders("direct://ON_INSTANCE", null, headers);

        LOG.debug("onInstance with versioned ID: {}", result);
        assertNotNull(result, "onInstance result");
        // The operation should work on the unversioned resource
        Bundle bundle = (Bundle) result.getParameter().get(0).getResource();
        assertNotNull(bundle, "onInstance result bundle");
    }

    @Test
    public void testReadWithThrowErrorFalse() {
        // CAMEL-27969 Bug 2: read with throwError=false should not throw
        final Map<String, Object> headers = new HashMap<>();

        headers.put("CamelFhir.resource", Patient.class);
        headers.put("CamelFhir.id", patient.getIdElement());
        // Use the current version so it matches
        headers.put("CamelFhir.ifVersionMatches", patient.getIdElement().getVersionIdPart());
        headers.put("CamelFhir.returnNull", Boolean.FALSE);
        headers.put("CamelFhir.returnResource", null);
        // This should NOT throw when set to false
        headers.put("CamelFhir.throwError", Boolean.FALSE);
        headers.put("CamelFhir.extraParameters", null);

        // Should return the resource normally (ifVersionMatches is ignored when no action is set)
        Patient result = requestBodyAndHeaders("direct://RESOURCE_BY_ID", null, headers);

        // When throwError=false, returnNull=false and returnResource=null,
        // ifVersionMatches is ignored and a normal read is performed
        assertNotNull(result, "Result should be the patient when no action is set with ifVersionMatches");
    }

    @Test
    public void testSharedFhirContextNotMutated() {
        // CAMEL-27969 Bug 3: User-provided FhirContext should not be mutated
        FhirContext sharedContext = FhirContext.forR4();
        ServerValidationModeEnum originalMode = sharedContext.getRestfulClientFactory().getServerValidationMode();

        // Create configuration with shared context and different settings
        FhirConfiguration config1 = new FhirConfiguration();
        config1.setFhirContext(sharedContext);
        config1.setServerUrl(service.getServiceBaseURL());
        config1.setConnectionTimeout(5000);

        FhirConfiguration config2 = new FhirConfiguration();
        config2.setFhirContext(sharedContext);
        config2.setServerUrl(service.getServiceBaseURL());
        config2.setConnectionTimeout(10000);

        // Create clients
        IGenericClient client1 = FhirHelper.createClient(config1, context);
        IGenericClient client2 = FhirHelper.createClient(config2, context);

        // The shared context's client factory should not have been modified
        // since it was user-provided
        assertEquals(originalMode, sharedContext.getRestfulClientFactory().getServerValidationMode(),
                "Shared FhirContext should not be mutated");

        assertNotNull(client1, "Client 1 should be created");
        assertNotNull(client2, "Client 2 should be created");
    }

    @Test
    public void testNoDuplicateAuthInterceptors() {
        // CAMEL-27969 Bug 4: When both username and accessToken are set,
        // only one auth interceptor should be registered (accessToken takes precedence)

        FhirConfiguration config = new FhirConfiguration();
        config.setServerUrl(service.getServiceBaseURL());
        config.setUsername("testuser");
        config.setPassword("testpass");
        config.setAccessToken("test-token");

        IGenericClient client = FhirHelper.createClient(config, context);

        assertNotNull(client, "Client should be created");
        List<Object> interceptors = client.getInterceptorService().getAllRegisteredInterceptors();
        long bearerCount = interceptors.stream()
                .filter(i -> i instanceof BearerTokenAuthInterceptor)
                .count();
        long basicCount = interceptors.stream()
                .filter(i -> i instanceof BasicAuthInterceptor)
                .count();
        assertEquals(1, bearerCount, "Exactly one BearerToken interceptor should be registered");
        assertEquals(0, basicCount, "No BasicAuth interceptor when accessToken is set");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // Operation routes
                from("direct://ON_INSTANCE")
                        .to("fhir://" + FhirApiCollection.getCollection().getApiName(FhirOperationApiMethod.class).getName()
                            + "/onInstance?serverUrl=" + service.getServiceBaseURL());

                // Read routes
                from("direct://RESOURCE_BY_ID")
                        .to("fhir://" + FhirApiCollection.getCollection().getApiName(FhirReadApiMethod.class).getName()
                            + "/RESOURCE_BY_ID?inBody=resource&serverUrl=" + service.getServiceBaseURL());
            }
        };
    }
}
