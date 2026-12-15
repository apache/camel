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
package org.apache.camel.component.netty.ssl;

import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.SSLContextClientParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The algorithm that the producer, and a consumer in client mode, set on their client engine.
 */
class SSLEngineFactoryEndpointIdentificationTest {

    private CamelContext context;

    @BeforeEach
    void createContext() {
        context = new DefaultCamelContext();
        Properties properties = new Properties();
        properties.setProperty("algorithm", "LDAPS");
        context.getPropertiesComponent().setInitialProperties(properties);
        context.start();
    }

    @AfterEach
    void stopContext() {
        context.stop();
    }

    @Test
    void noneByDefault() {
        assertNull(SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, false, null));

        SSLContextParameters parameters = new SSLContextParameters();
        assertNull(SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, false, parameters));

        parameters.setClientParameters(new SSLContextClientParameters());
        assertNull(SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, false, parameters));
    }

    @Test
    void httpsWithHostnameVerification() {
        assertEquals("HTTPS", SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, true, null));
    }

    @Test
    void theAlgorithmOfTheClientParameters() {
        assertEquals("LDAPS", SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, false,
                parametersWithAlgorithm("LDAPS")));
    }

    @Test
    void theAlgorithmOfTheClientParametersMayUseAPlaceholder() {
        assertEquals("LDAPS", SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, false,
                parametersWithAlgorithm("{{algorithm}}")));
    }

    @Test
    void hostnameVerificationTakesPrecedence() {
        assertEquals("HTTPS", SSLEngineFactory.getClientEndpointIdentificationAlgorithm(context, true,
                parametersWithAlgorithm("LDAPS")));
    }

    private static SSLContextParameters parametersWithAlgorithm(String algorithm) {
        SSLContextClientParameters clientParameters = new SSLContextClientParameters();
        clientParameters.setEndpointIdentificationAlgorithm(algorithm);
        SSLContextParameters answer = new SSLContextParameters();
        answer.setClientParameters(clientParameters);
        return answer;
    }
}
