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
package org.apache.camel.component.google.secret.manager.unit;

import com.google.cloud.secretmanager.v1.SecretManagerServiceClient;
import org.apache.camel.Exchange;
import org.apache.camel.component.google.secret.manager.GoogleSecretManagerConstants;
import org.apache.camel.component.google.secret.manager.GoogleSecretManagerEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * The operations that need the CamelGoogleSecretManagerSecretId header fail with a message that names it when it is
 * missing, and the service URL of the endpoint is the protocol and the project.
 */
class GoogleSecretManagerSecretIdHeaderTest extends CamelTestSupport {

    private static final String ENDPOINT = "google-secret-manager://myProject?client=#smClient";

    private final SecretManagerServiceClient client = mock(SecretManagerServiceClient.class);

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("smClient", client);
    }

    @ParameterizedTest
    @ValueSource(strings = { "createSecret", "getSecretVersion", "deleteSecret" })
    void missingSecretIdHeaderFailsWithAMessageThatNamesIt(String operation) {
        Exchange exchange = template.request(ENDPOINT + "&operation=" + operation, e -> e.getIn().setBody("hello"));

        assertSecretIdRequired(exchange, operation);
    }

    @ParameterizedTest
    @ValueSource(strings = { "createSecret", "getSecretVersion", "deleteSecret" })
    void emptySecretIdHeaderFailsWithAMessageThatNamesIt(String operation) {
        Exchange exchange = template.request(ENDPOINT + "&operation=" + operation, e -> {
            e.getIn().setHeader(GoogleSecretManagerConstants.SECRET_ID, "");
            e.getIn().setBody("hello");
        });

        assertSecretIdRequired(exchange, operation);
    }

    @Test
    void serviceUrlIsTheProtocolAndTheProject() {
        GoogleSecretManagerEndpoint endpoint = context.getEndpoint(ENDPOINT, GoogleSecretManagerEndpoint.class);

        assertEquals("secrets-manager:myProject", endpoint.getServiceUrl());
    }

    private void assertSecretIdRequired(Exchange exchange, String operation) {
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertTrue(cause.getMessage().contains(GoogleSecretManagerConstants.SECRET_ID), cause.getMessage());
        assertTrue(cause.getMessage().contains(operation), cause.getMessage());
        verifyNoInteractions(client);
    }
}
