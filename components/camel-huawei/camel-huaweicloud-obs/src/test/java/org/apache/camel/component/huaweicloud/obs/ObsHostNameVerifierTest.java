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

import java.io.ByteArrayInputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the host-name matching against a certificate whose subject alternative names are
 * {@code DNS:obs.example.com}, {@code DNS:*.wild.example.com} and {@code IP:10.0.0.1}. A flag-only fix that did not set
 * this verifier would not be exercised by these matches, and {@link ObsTlsHostnameVerificationTest} guards that the
 * verifier is actually installed.
 */
class ObsHostNameVerifierTest {

    // self-signed test certificate, SAN = DNS:obs.example.com, DNS:*.wild.example.com, IP:10.0.0.1 (CN=unused)
    private static final String CERT_DER
            = "MIIC+zCCAeOgAwIBAgIIDIKeNC99vJEwDQYJKoZIhvcNAQEMBQAwETEPMA0GA1UEAxMGdW51c2VkMB4XDTI2MTIxMDA5NDExNVoX"
              + "DTM2MTIwNzA5NDExNVowETEPMA0GA1UEAxMGdW51c2VkMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAoEmc9jOw7ouX"
              + "PA5jZIqzDiPnFW/tjM1AxaKw69e2DVrOrIN3A1Zb5KtslYMiyM9U8/kVkcHfHHM4GBhHAmKTHtx8s4sCKbJhkymNtzkQETzFBOuha"
              + "FLAHjm87h+ENzOE1CjekfVffiimEtbGF+LpYtT0I3XqMbipeKaow2ZTYCSFvj3LRBXmCCaXYKNnee0jDF9aMqJDmK4Lbl3nUDJHSS"
              + "cOcJh4XtWvqeRtMp4JsJ18CKkxGHiYCPUqpoPnX6ta2JyFhA2q71D7M021up3D5xRcN/Eq4SGsq2tvNdtzfzbjsHXTQHXfQ7tOn8l"
              + "CoTKQSUUhiTlfKifbLOHiBn7sAQIDAQABo1cwVTAdBgNVHQ4EFgQUct7QSovmMoS93inmWRyfovCqO1kwNAYDVR0RBC0wK4IPb2Jz"
              + "LmV4YW1wbGUuY29tghIqLndpbGQuZXhhbXBsZS5jb22HBAoAAAEwDQYJKoZIhvcNAQEMBQADggEBAB7Ya/qijwPVEGuPDn98h8xYO"
              + "ogljpwV/8ejJfrxtk0i3T8T8No3JJHMgwkbnfei9SjDCfIzCvtRloNafsSRwQnf1fecA8iK89h8oBMWFvh7yqsqRZoQFaEQ0nS4by"
              + "7tvFafTLvxe9CcrKID2o2brPAddI+siyNB+q0UUgXdtflUmr1qOahut3ORiD/r0IRtMUhnPuXW6h5ZKrRJvgCMBXeYG5OXTYa3hb1"
              + "2td27vYomT6Sb4G6+2xTvTjkAYW22lpPfy/xeLhhLbR2Lf2aAJq2Ls/Va/cZpPr6ZSdvY7d7jl7dg9M2RZ9GaryKamYDe/EjYnEw3"
              + "HOZVYcYiebZH9XM=";

    private static X509Certificate cert;

    @BeforeAll
    static void loadCert() throws Exception {
        cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(CERT_DER)));
    }

    @Test
    void matchesAnExactDnsName() {
        assertTrue(ObsHostNameVerifier.matches("obs.example.com", cert));
        assertTrue(ObsHostNameVerifier.matches("OBS.EXAMPLE.COM", cert), "matching is case-insensitive");
    }

    @Test
    void rejectsADifferentDnsName() {
        assertFalse(ObsHostNameVerifier.matches("other.example.com", cert));
        assertFalse(ObsHostNameVerifier.matches("obs.example.com.attacker.test", cert));
    }

    @Test
    void matchesASingleWildcardLabel() {
        assertTrue(ObsHostNameVerifier.matches("node1.wild.example.com", cert));
    }

    @Test
    void rejectsWhatTheWildcardMustNotCover() {
        assertFalse(ObsHostNameVerifier.matches("wild.example.com", cert), "a wildcard needs a label to match");
        assertFalse(ObsHostNameVerifier.matches("a.b.wild.example.com", cert), "a wildcard matches one label only");
    }

    @Test
    void matchesAnIpAddressName() {
        assertTrue(ObsHostNameVerifier.matches("10.0.0.1", cert));
        assertFalse(ObsHostNameVerifier.matches("10.0.0.2", cert));
    }

    @Test
    void rejectsNullOrBlank() {
        assertFalse(ObsHostNameVerifier.matches(null, cert));
        assertFalse(ObsHostNameVerifier.matches("", cert));
        assertFalse(ObsHostNameVerifier.matches("obs.example.com", null));
    }
}
