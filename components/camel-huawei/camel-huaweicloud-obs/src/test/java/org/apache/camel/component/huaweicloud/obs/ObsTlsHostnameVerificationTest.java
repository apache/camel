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
package org.apache.camel.component.huaweicloud.obs;

import com.obs.services.ObsConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The OBS configuration the endpoint builds verifies the server certificate and the server host name by default, and
 * verifies neither when {@code ignoreSslVerification} is set. The host-name verifier must be set together with the
 * strict flag: the SDK's strict path rejects every connection when no verifier is supplied.
 */
class ObsTlsHostnameVerificationTest {

    private final CamelContext context = new DefaultCamelContext();

    @AfterEach
    void tearDown() {
        context.stop();
    }

    private OBSEndpoint endpoint(String options) {
        return context.getEndpoint(
                "hwcloud-obs:listBuckets?endpoint=obs.example.com&accessKey=ak&secretKey=sk" + options,
                OBSEndpoint.class);
    }

    @Test
    void hostNameAndCertificateAreVerifiedByDefault() {
        ObsConfiguration configuration = endpoint("").buildObsConfiguration();
        assertTrue(configuration.isStrictHostnameVerification());
        assertTrue(configuration.isValidateCertificate());
        // the strict flag alone makes the SDK reject every connection, so a real verifier must be set with it
        assertInstanceOf(ObsHostNameVerifier.class, configuration.getHostnameVerifier());
    }

    @Test
    void hostNameAndCertificateAreNotVerifiedWhenSslVerificationIsIgnored() {
        ObsConfiguration configuration = endpoint("&ignoreSslVerification=true").buildObsConfiguration();
        assertFalse(configuration.isStrictHostnameVerification());
        assertFalse(configuration.isValidateCertificate());
        // strict verification is off, so no verifier is needed and none is set
        assertNull(configuration.getHostnameVerifier());
    }
}
