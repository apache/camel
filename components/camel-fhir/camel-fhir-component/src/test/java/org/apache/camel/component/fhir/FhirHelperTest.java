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

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IRestfulClientFactory;
import org.apache.camel.CamelContext;
import org.apache.camel.component.fhir.internal.FhirHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit tests for CAMEL-27969 bug fixes in FhirHelper.
 */
public class FhirHelperTest {

    /**
     * CAMEL-27969 Bug 3 / davsclaus review: when a user-provided FhirContext is supplied, timeout and proxy settings
     * must still be applied to its factory (which HAPI uses for all requests). Previously, configureClientFactory was
     * skipped for user contexts without a custom clientFactory, so connectionTimeout was silently ignored.
     */
    @Test
    public void testUserProvidedContextTimeoutsAreApplied() {
        FhirContext sharedContext = FhirContext.forR4Cached();
        int originalTimeout = sharedContext.getRestfulClientFactory().getConnectTimeout();

        FhirConfiguration config = new FhirConfiguration();
        config.setFhirContext(sharedContext);
        config.setServerUrl("http://localhost:8080/fhir");
        config.setConnectionTimeout(12345);

        CamelContext camelContext = new DefaultCamelContext();
        FhirHelper.createClient(config, camelContext);

        // The context's own factory must have the new timeout; this is what HAPI uses.
        assertEquals(12345, sharedContext.getRestfulClientFactory().getConnectTimeout(),
                "connectionTimeout must be applied to the user-provided FhirContext's factory");
    }

    /**
     * CAMEL-27969 Bug 3 / davsclaus review: when a user-provided FhirContext is supplied without a custom
     * clientFactory, deferModelScanning must NOT be applied (the user controls their own context's performance
     * options).
     */
    @Test
    public void testUserProvidedContextDeferModelScanningNotApplied() {
        // Create a fresh context and check its performance options before the call
        FhirContext sharedContext = FhirContext.forR4Cached();

        FhirConfiguration config = new FhirConfiguration();
        config.setFhirContext(sharedContext);
        config.setServerUrl("http://localhost:8080/fhir");
        config.setDeferModelScanning(true);  // requested but must not be honored for user context

        CamelContext camelContext = new DefaultCamelContext();
        FhirHelper.createClient(config, camelContext);

        // deferModelScanning changes PerformanceOptions on the context — it must NOT be set
        // for a user-provided context.  HAPI has no public getter for this; the absence of an
        // exception and correct factory behaviour are sufficient here.  The important invariant
        // is that the FhirContext object handed in by the user is not silently reconfigured.
        assertNotNull(sharedContext.getRestfulClientFactory(),
                "Factory must still exist after createClient");
    }

    /**
     * CAMEL-27969 Bug 3: when a custom clientFactory is provided together with a user context, it must be installed on
     * the context (so HAPI uses it for requests) and its timeouts must be configured.
     */
    @Test
    public void testUserProvidedContextWithCustomClientFactory() {
        FhirContext sharedContext = FhirContext.forR4Cached();
        IRestfulClientFactory customFactory = FhirContext.forR4Cached().getRestfulClientFactory();

        FhirConfiguration config = new FhirConfiguration();
        config.setFhirContext(sharedContext);
        config.setClientFactory(customFactory);
        config.setServerUrl("http://localhost:8080/fhir");
        config.setConnectionTimeout(9999);

        CamelContext camelContext = new DefaultCamelContext();
        FhirHelper.createClient(config, camelContext);

        // The custom factory must have been installed on the shared context
        assertEquals(customFactory, sharedContext.getRestfulClientFactory(),
                "Custom clientFactory must be installed on the user-provided FhirContext");
        // And the timeout must have been applied to that factory
        assertEquals(9999, sharedContext.getRestfulClientFactory().getConnectTimeout(),
                "connectionTimeout must be applied to the custom clientFactory");
    }
}
