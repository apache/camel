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
package org.apache.camel.coap;

import java.net.InetSocketAddress;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.SSLContextServerParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.eclipse.californium.elements.config.CertificateAuthenticationMode;
import org.eclipse.californium.elements.config.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client authentication of a coaps server comes from the clientAuthentication option (the Californium values NONE,
 * WANTED, NEEDED), or else from the server parameters of sslContextParameters (the Camel values NONE, WANT, REQUIRE).
 */
public class CoAPEndpointClientAuthenticationTest {

    private CamelContext context;

    @BeforeEach
    void setup() {
        context = new DefaultCamelContext();
        Properties properties = new Properties();
        properties.put("clientAuth", "REQUIRE");
        context.getPropertiesComponent().setInitialProperties(properties);
        context.start();
    }

    @AfterEach
    void teardown() {
        context.stop();
    }

    private SSLContextParameters sslContextParameters(String serverClientAuthentication) {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setCamelContext(context);
        keyStore.setResource("service.jks");
        keyStore.setPassword("security");
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyStore(keyStore);
        keyManagers.setKeyPassword("security");

        KeyStoreParameters trustStore = new KeyStoreParameters();
        trustStore.setCamelContext(context);
        trustStore.setResource("truststore.jks");
        trustStore.setPassword("storepass");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(trustStore);

        SSLContextParameters parameters = new SSLContextParameters();
        parameters.setCamelContext(context);
        parameters.setKeyManagers(keyManagers);
        parameters.setTrustManagers(trustManagers);
        if (serverClientAuthentication != null) {
            SSLContextServerParameters serverParameters = new SSLContextServerParameters();
            serverParameters.setClientAuthentication(serverClientAuthentication);
            parameters.setServerParameters(serverParameters);
        }
        return parameters;
    }

    private CoAPEndpoint endpoint(String serverClientAuthentication, CertificateAuthenticationMode clientAuthentication) {
        CoAPEndpoint endpoint = context.getEndpoint("coaps://localhost:5684/TestResource", CoAPEndpoint.class);
        endpoint.setSslContextParameters(sslContextParameters(serverClientAuthentication));
        endpoint.setClientAuthentication(clientAuthentication);
        return endpoint;
    }

    @ParameterizedTest
    @CsvSource({ "NONE,false,false", "WANT,false,true", "REQUIRE,true,false", "{{clientAuth}},true,false" })
    void serverParameters(String serverClientAuthentication, boolean required, boolean wanted) {
        CoAPEndpoint endpoint = endpoint(serverClientAuthentication, null);

        assertEquals(required, endpoint.isClientAuthenticationRequired());
        assertEquals(wanted, endpoint.isClientAuthenticationWanted());
        // the DTLS server connector is created with it
        assertDoesNotThrow(
                () -> endpoint.createDTLSConnector(new InetSocketAddress("localhost", 0), false, Configuration.getStandard()));
    }

    @ParameterizedTest
    @CsvSource({ "NONE,false,false", "WANTED,false,true", "NEEDED,true,false" })
    void clientAuthenticationOption(CertificateAuthenticationMode clientAuthentication, boolean required, boolean wanted) {
        CoAPEndpoint endpoint = endpoint(null, clientAuthentication);

        assertEquals(required, endpoint.isClientAuthenticationRequired());
        assertEquals(wanted, endpoint.isClientAuthenticationWanted());
        assertDoesNotThrow(
                () -> endpoint.createDTLSConnector(new InetSocketAddress("localhost", 0), false, Configuration.getStandard()));
    }

    @Test
    void optionWinsOverServerParameters() {
        CoAPEndpoint endpoint = endpoint("REQUIRE", CertificateAuthenticationMode.WANTED);

        assertFalse(endpoint.isClientAuthenticationRequired());
        assertTrue(endpoint.isClientAuthenticationWanted());
    }

    @Test
    void noClientAuthentication() {
        CoAPEndpoint endpoint = endpoint(null, null);

        assertFalse(endpoint.isClientAuthenticationRequired());
        assertFalse(endpoint.isClientAuthenticationWanted());
    }
}
