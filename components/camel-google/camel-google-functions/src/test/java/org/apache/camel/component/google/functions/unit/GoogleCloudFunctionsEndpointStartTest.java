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
package org.apache.camel.component.google.functions.unit;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.testing.MockServiceHelper;
import com.google.cloud.functions.v1.CloudFunctionsServiceClient;
import com.google.cloud.functions.v1.CloudFunctionsServiceSettings;
import org.apache.camel.component.google.functions.GoogleCloudFunctionsComponent;
import org.apache.camel.component.google.functions.GoogleCloudFunctionsComponentConfigurer;
import org.apache.camel.component.google.functions.GoogleCloudFunctionsConfiguration;
import org.apache.camel.component.google.functions.GoogleCloudFunctionsEndpoint;
import org.apache.camel.component.google.functions.mock.MockCloudFunctionsService;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The checks of the endpoint options when the endpoint starts, its service URL, and the options set on the component.
 */
class GoogleCloudFunctionsEndpointStartTest extends CamelTestSupport {

    private GoogleCloudFunctionsEndpoint createEndpoint(String uri) throws Exception {
        GoogleCloudFunctionsComponent component = context.getComponent("google-functions",
                GoogleCloudFunctionsComponent.class);
        return (GoogleCloudFunctionsEndpoint) component.createEndpoint(uri);
    }

    @Test
    void aMissingProjectFailsWhenTheEndpointStarts() throws Exception {
        GoogleCloudFunctionsEndpoint endpoint = createEndpoint("google-functions://myFunction?location=us-central1");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::start);
        assertEquals("The project option must be set on the google-functions endpoint, unless pojoRequest=true",
                e.getMessage());
    }

    @Test
    void aMissingLocationFailsWhenTheEndpointStarts() throws Exception {
        GoogleCloudFunctionsEndpoint endpoint = createEndpoint("google-functions://myFunction?project=myProject");

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::start);
        assertEquals("The location option must be set on the google-functions endpoint, unless pojoRequest=true",
                e.getMessage());
    }

    @Test
    void pojoRequestNeedsNoProjectOrLocation() throws Exception {
        MockServiceHelper mockServiceHelper = new MockServiceHelper(
                UUID.randomUUID().toString(), List.of(new MockCloudFunctionsService()));
        mockServiceHelper.start();
        try (CloudFunctionsServiceClient client = CloudFunctionsServiceClient.create(CloudFunctionsServiceSettings
                .newBuilder().setTransportChannelProvider(mockServiceHelper.createChannelProvider())
                .setCredentialsProvider(NoCredentialsProvider.create()).build())) {
            context.getRegistry().bind("myClient", client);

            GoogleCloudFunctionsEndpoint endpoint
                    = createEndpoint("google-functions://myFunction?pojoRequest=true&client=#myClient");
            endpoint.start();
            assertTrue(endpoint.isStarted());
            endpoint.stop();
        } finally {
            mockServiceHelper.stop();
        }
    }

    @Test
    void noServiceUrlWithoutProjectOrLocation() throws Exception {
        assertNull(createEndpoint("google-functions://myFunction").getServiceUrl());
        assertNull(createEndpoint("google-functions://myFunction?project=myProject").getServiceUrl());
        assertNull(createEndpoint("google-functions://myFunction?location=us-central1").getServiceUrl());
        assertEquals("functions:myProject:myFunction:us-central1",
                createEndpoint("google-functions://myFunction?project=myProject&location=us-central1").getServiceUrl());
    }

    @Test
    void theConfigurationOptionsCanBeSetOnTheComponent() throws Exception {
        GoogleCloudFunctionsComponent component = context.getComponent("google-functions",
                GoogleCloudFunctionsComponent.class);
        PropertyBindingSupport.build().withConfigurer(new GoogleCloudFunctionsComponentConfigurer())
                .withReflection(false).withMandatory(true)
                .bind(context, component, new HashMap<>(
                        Map.of("project", "myProject", "location", "us-central1",
                                "serviceAccountKey", "file:my-key.json")));

        GoogleCloudFunctionsEndpoint endpoint = createEndpoint("google-functions://myFunction");
        assertEquals("myProject", endpoint.getConfiguration().getProject());
        assertEquals("us-central1", endpoint.getConfiguration().getLocation());
        assertEquals("file:my-key.json", endpoint.getConfiguration().getServiceAccountKey());
        assertEquals("functions:myProject:myFunction:us-central1", endpoint.getServiceUrl());
    }

    @Test
    void theComponentConfigurationCanBeReplaced() throws Exception {
        GoogleCloudFunctionsComponent component = context.getComponent("google-functions",
                GoogleCloudFunctionsComponent.class);
        GoogleCloudFunctionsConfiguration configuration
                = new GoogleCloudFunctionsConfiguration();
        configuration.setProject("myProject");
        component.setConfiguration(configuration);

        assertSame(configuration, component.getConfiguration());
        assertEquals("myProject", createEndpoint("google-functions://myFunction").getConfiguration().getProject());
    }
}
