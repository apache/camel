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
package org.apache.camel.util;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityUtilsTest {

    @Test
    void testGetSecurityOptions() {
        Map<String, SecurityUtils.SecurityOption> options = SecurityUtils.getSecurityOptions();
        assertNotNull(options);
        assertFalse(options.isEmpty());
        // verify known entries
        assertNotNull(options.get("trustallcertificates"));
        assertEquals("insecure:ssl", options.get("trustallcertificates").category());

        // acceptAnySpiffeId lives on a bean (SpiffeSSLContextParameters) rather than on a component option, so it
        // only reaches this map through EXTRA_SECURITY_OPTIONS in UpdateSensitizeHelper; guard that it is not lost
        assertNotNull(options.get("acceptanyspiffeid"),
                "acceptAnySpiffeId must stay registered so camel.main.profile=prod can flag it");
        assertEquals("insecure:ssl", options.get("acceptanyspiffeid").category());
        assertEquals("true", options.get("acceptanyspiffeid").insecureValue());
    }

    @Test
    void testHostnameVerificationOptionsAreRegistered() {
        // every option that turns off TLS hostname verification must reach this map, otherwise
        // camel.main.profile=prod cannot refuse it (CAMEL-25409)
        assertTrue(SecurityUtils.isInsecureValue("camel.component.mongodb.tlsAllowInvalidHostnames", true));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.mongodb.tlsAllowInvalidHostnames", false));
        assertTrue(SecurityUtils.isInsecureValue(
                "camel.component.debezium-mongodb.mongodbSslInvalidHostnameAllowed", true));
        assertFalse(SecurityUtils.isInsecureValue(
                "camel.component.debezium-mongodb.mongodbSslInvalidHostnameAllowed", false));
        // hostnameVerification is the inverse: it is the off value that is insecure
        assertTrue(SecurityUtils.isInsecureValue("camel.component.netty-http.hostnameVerification", false));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.netty-http.hostnameVerification", true));
        assertTrue(SecurityUtils.isInsecureValue("camel.component.splunk-hec.skipTlsVerify", true));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.splunk-hec.skipTlsVerify", false));
        // camel-kubernetes trustCerts=true disables certificate verification (CAMEL-25413)
        assertTrue(SecurityUtils.isInsecureValue("camel.component.kubernetes-pods.trustCerts", true));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.kubernetes-pods.trustCerts", false));
        // camel.vault.cyberark.verifySsl=false disables certificate verification (CAMEL-27096)
        assertTrue(SecurityUtils.isInsecureValue("camel.vault.cyberark.verifySsl", false));
        assertFalse(SecurityUtils.isInsecureValue("camel.vault.cyberark.verifySsl", true));
    }

    @Test
    void testIsPlainTextSecret() {
        // plain text values should be detected
        assertTrue(SecurityUtils.isPlainTextSecret("mypassword123"));
        assertTrue(SecurityUtils.isPlainTextSecret("some-api-key"));

        // null and empty should not be considered plain text
        assertFalse(SecurityUtils.isPlainTextSecret(null));
        assertFalse(SecurityUtils.isPlainTextSecret(""));

        // RAW() is a URI encoding wrapper, not a security mechanism
        assertTrue(SecurityUtils.isPlainTextSecret("RAW(mypassword123)"));

        // vault references are secured
        assertFalse(SecurityUtils.isPlainTextSecret("{{vault:aws:mySecret}}"));

        // environment variable placeholders are secured
        assertFalse(SecurityUtils.isPlainTextSecret("${env:MY_PASSWORD}"));
        assertFalse(SecurityUtils.isPlainTextSecret("${ENV:MY_PASSWORD}"));

        // system property placeholders are secured
        assertFalse(SecurityUtils.isPlainTextSecret("${sys:my.password}"));
        assertFalse(SecurityUtils.isPlainTextSecret("${SYS:my.password}"));

        // property placeholders are secured
        assertFalse(SecurityUtils.isPlainTextSecret("{{my.password}}"));
    }

    @Test
    void testIsPlainTextSecretKeyMaterial() {
        // all the content comes from placeholders
        assertFalse(SecurityUtils.isPlainTextSecret("pem:{{env:TLS_CRT}}"));
        assertFalse(SecurityUtils.isPlainTextSecret("pem:{{env:TLS_CRT}}{{env:TLS_KEY}}"));
        assertFalse(SecurityUtils.isPlainTextSecret("pem:{{env:TLS_CRT}}\n{{env:TLS_KEY}}\n"));
        assertFalse(SecurityUtils.isPlainTextSecret("pem-base64:{{aws:tls-client#pem}}"));
        assertFalse(SecurityUtils.isPlainTextSecret("base64:{{aws:tls-client#keystore}}"));

        // some or all of the content is in the value
        assertTrue(SecurityUtils.isPlainTextSecret("pem:-----BEGIN PRIVATE KEY-----"));
        assertTrue(SecurityUtils.isPlainTextSecret("pem:{{env:TLS_CRT}}-----BEGIN PRIVATE KEY-----"));
        assertTrue(SecurityUtils.isPlainTextSecret("pem:-----BEGIN PRIVATE KEY-----{{env:TLS_CRT}}"));
        assertTrue(SecurityUtils.isPlainTextSecret("pem:{{env:TLS_CRT}}secret{{env:TLS_KEY}}"));
        assertTrue(SecurityUtils.isPlainTextSecret("base64:c2VjcmV0"));
        assertTrue(SecurityUtils.isPlainTextSecret("pem:"));
    }

    @Test
    void testGetSecurityOption() {
        // full property key of a component that has this security option
        SecurityUtils.SecurityOption opt = SecurityUtils.getSecurityOption("camel.component.aws2-s3.trustAllCertificates");
        assertNotNull(opt);
        assertEquals("insecure:ssl", opt.category());
        assertEquals("true", opt.insecureValue());

        // kebab-case should be normalized
        opt = SecurityUtils.getSecurityOption("camel.ssl.trust-all-certificates");
        assertNotNull(opt);
        assertEquals("insecure:ssl", opt.category());

        // plain option name
        opt = SecurityUtils.getSecurityOption("allowJavaSerializedObject");
        assertNotNull(opt);
        assertEquals("insecure:serialization", opt.category());

        // unknown option
        assertNull(SecurityUtils.getSecurityOption("camel.component.http.someOtherOption"));
    }

    @Test
    void testIsInsecureValue() {
        // trustAllCertificates=true is insecure
        assertTrue(SecurityUtils.isInsecureValue("camel.ssl.trustAllCertificates", "true"));
        assertTrue(SecurityUtils.isInsecureValue("camel.ssl.trustAllCertificates", "TRUE"));

        // trustAllCertificates=false is safe
        assertFalse(SecurityUtils.isInsecureValue("camel.ssl.trustAllCertificates", "false"));

        // hostnameVerification=false is insecure (inverted semantics)
        assertTrue(SecurityUtils.isInsecureValue("camel.ssl.hostnameVerification", "false"));
        assertFalse(SecurityUtils.isInsecureValue("camel.ssl.hostnameVerification", "true"));

        // sslEndpointAlgorithm=none/false/empty disables hostname verification
        assertTrue(SecurityUtils.isInsecureValue("camel.component.kafka.sslEndpointAlgorithm", "none"));
        assertTrue(SecurityUtils.isInsecureValue("camel.component.kafka.sslEndpointAlgorithm", "false"));
        assertTrue(SecurityUtils.isInsecureValue("camel.component.kafka.sslEndpointAlgorithm", ""));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.kafka.sslEndpointAlgorithm", "https"));

        // unknown option is never insecure
        assertFalse(SecurityUtils.isInsecureValue("camel.component.http.port", "8080"));
    }

    @Test
    void testDetectViolationsSecrets() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.component.http.password", "plaintext");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> k.contains("password"),
                category -> "warn",
                Set.of());

        assertEquals(1, violations.size());
        assertEquals("secret", violations.get(0).category());
        assertEquals("warn", violations.get(0).policy());
        assertTrue(violations.get(0).propertyKey().contains("password"));
    }

    @Test
    void testDetectViolationsInsecureOptions() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.ssl.trustAllCertificates", "true");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "fail",
                Set.of());

        assertEquals(1, violations.size());
        assertEquals("insecure:ssl", violations.get(0).category());
        assertEquals("fail", violations.get(0).policy());
    }

    @Test
    void testDetectViolationsSkipsSecurityConfigProperties() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.security.policy", "fail");
        properties.put("camel.security.allowedProperties", "foo");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> true,
                category -> "fail",
                Set.of());

        assertEquals(0, violations.size());
    }

    @Test
    void testDetectViolationsChecksJasyptPassword() {
        // the master password of camel-jasypt is a secret, though its options are in camel.security
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.security.jasypt.password", "secret");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> k.endsWith("password"),
                category -> "fail",
                Set.of());

        assertEquals(1, violations.size());
        assertEquals("secret", violations.get(0).category());
        assertEquals("camel.security.jasypt.password", violations.get(0).propertyKey());

        // unless allowed explicitly
        violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> k.endsWith("password"),
                category -> "fail",
                Set.of("camel.security.jasypt.password"));
        assertEquals(0, violations.size());
    }

    @Test
    void testDetectViolationsAllowedKeys() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.ssl.trustAllCertificates", "true");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "fail",
                Set.of("camel.ssl.trustAllCertificates"));

        assertEquals(0, violations.size());
    }

    @Test
    void testDetectViolationsWithNullAllowedKeys() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.ssl.trustAllCertificates", "true");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "warn",
                null);

        assertEquals(1, violations.size());
    }

    @Test
    void testDetectViolationsAllowPolicy() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.ssl.trustAllCertificates", "true");
        properties.put("camel.component.http.password", "plaintext");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> k.contains("password"),
                category -> "allow",
                Set.of());

        assertEquals(0, violations.size());
    }

    @Test
    void testDetectViolationsSafeValues() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.ssl.trustAllCertificates", "false");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "fail",
                Set.of());

        assertEquals(0, violations.size());
    }

    @Test
    void testComponentOptionMatchesOnlyItsOwnSecurityOption() {
        // ssl is a security option of camel-hivemq only, and tls of camel-pinecone only
        assertTrue(SecurityUtils.isInsecureValue("camel.component.hivemq.ssl", "false"));
        assertTrue(SecurityUtils.isInsecureValue("camel.component.pinecone.tls", "false"));

        // other components with an option of the same name are not flagged
        assertNull(SecurityUtils.getSecurityOption("camel.component.netty.ssl"));
        assertNull(SecurityUtils.getSecurityOption("camel.component.netty-http.ssl"));
        assertNull(SecurityUtils.getSecurityOption("camel.component.clickhouse.ssl"));
        assertNull(SecurityUtils.getSecurityOption("camel.component.oaipmh.ssl"));
        assertNull(SecurityUtils.getSecurityOption("camel.component.kafka.tls"));
        assertFalse(SecurityUtils.isInsecureValue("camel.component.netty.ssl", "false"));
    }

    @Test
    void testComponentNameMatching() {
        // the component name in the key may use dashes and any case
        assertNotNull(SecurityUtils.getSecurityOption("camel.component.atmosphere-websocket.allowJavaSerializedObject"));
        assertNotNull(SecurityUtils.getSecurityOption("camel.component.HiveMQ.ssl"));
        assertNotNull(SecurityUtils.getSecurityOption("camel.component.hivemq.configuration.ssl"));
        // an alternative scheme of the component matches as well
        assertNotNull(SecurityUtils.getSecurityOption("camel.component.llm.sslEndpointAlgorithm"));
        assertNotNull(SecurityUtils.getSecurityOption("camel.component.openai.sslEndpointAlgorithm"));
    }

    @Test
    void testDataFormatOptionMatchesOnlyItsOwnSecurityOption() {
        assertNotNull(SecurityUtils.getSecurityOption("camel.dataformat.avro.serializablePackages"));
        assertNull(SecurityUtils.getSecurityOption("camel.dataformat.jackson.serializablePackages"));
    }

    @Test
    void testKeysWithoutComponentMatchByName() {
        // keys that do not identify a component, data format or language match by the option name
        assertNotNull(SecurityUtils.getSecurityOption("ssl"));
        assertNotNull(SecurityUtils.getSecurityOption("camel.ssl.trustAllCertificates"));
        assertNotNull(SecurityUtils.getSecurityOption("camel.beans.myClient.trustAllCertificates"));
        // camel-main options have no owning component
        assertNotNull(SecurityUtils.getSecurityOption("camel.main.devConsoleEnabled"));
    }

    @Test
    void testCamelMainOptionsMatchByWholeKey() {
        // the camel-main options flagged insecure:dev, generated from the camel-main metadata
        for (String key : List.of("camel.management.mcpEnabled", "camel.management.openapiUiEnabled",
                "camel.server.jwtAllowMissingIssuerAndAudience", "camel.management.jwtAllowMissingIssuerAndAudience",
                "camel.management.devConsoleEnabled", "camel.main.devConsoleEnabled")) {
            SecurityUtils.SecurityOption option = SecurityUtils.getSecurityOption(key);
            assertNotNull(option, key);
            assertEquals(SecurityUtils.INSECURE_DEV, option.category(), key);
            assertTrue(SecurityUtils.isInsecureValue(key, "true"), key);
            assertFalse(SecurityUtils.isInsecureValue(key, "false"), key);
        }
        // dash case
        assertTrue(SecurityUtils.isInsecureValue("camel.management.mcp-enabled", "true"));
        // an option of a component with the same name is not the camel-main option
        assertNull(SecurityUtils.getSecurityOption("camel.component.foo.mcpEnabled"));
        assertNull(SecurityUtils.getSecurityOption("camel.component.foo.jwtAllowMissingIssuerAndAudience"));
        // a camel-main option that is not boolean is insecure with any value that is not empty
        assertTrue(SecurityUtils.isInsecureValue("camel.chaos.rules", "delay:route1:1000"));
        assertFalse(SecurityUtils.isInsecureValue("camel.chaos.rules", ""));
    }

    @Test
    void testLanguageOptionMatchesOnlyItsOwnLanguage() {
        // nested is declared only by the simple and file languages
        assertTrue(SecurityUtils.isInsecureValue("camel.language.simple.nested", "true"));
        assertTrue(SecurityUtils.isInsecureValue("camel.language.file.nested", "true"));
        assertNull(SecurityUtils.getSecurityOption("camel.language.xpath.nested"));
        // the bare option name, as the security scanner checks an expression in a route, still matches
        assertTrue(SecurityUtils.isInsecureValue("nested", "true"));
        // any other configuration key that merely ends with the same name is not the language option
        assertNull(SecurityUtils.getSecurityOption("camel.beans.foo.nested"));
        assertNull(SecurityUtils.getSecurityOption("camel.main.nested"));
        assertNull(SecurityUtils.getSecurityOption("camel.kamelet.myKamelet.nested"));
        // component options keep matching such keys by name, as camel.beans.* can configure a component bean
        assertNotNull(SecurityUtils.getSecurityOption("camel.beans.myClient.trustAllCertificates"));
    }

    @Test
    void testDetectViolationsIgnoresBeanPropertyNamedLikeALanguageOption() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.beans.foo.nested", "true");
        properties.put("camel.language.simple.nested", "true");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "fail",
                Set.of());

        assertEquals(1, violations.size());
        assertEquals("camel.language.simple.nested", violations.get(0).propertyKey());
        assertEquals(SecurityUtils.INSECURE_DEV, violations.get(0).category());
    }

    @Test
    void testDetectViolationsOnlyForTheOwningComponent() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.component.netty.ssl", "false");
        properties.put("camel.component.kafka.tls", "false");
        properties.put("camel.component.hivemq.ssl", "false");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties,
                (k, v) -> false,
                category -> "fail",
                Set.of());

        assertEquals(1, violations.size());
        assertEquals("camel.component.hivemq.ssl", violations.get(0).propertyKey());
    }

    @Test
    void testChaosRulesIsInsecureWithAnyValue() {
        // camel.chaos.rules (CAMEL-26330) is matched by its whole key, and any value that is not empty is insecure
        SecurityUtils.SecurityOption option = SecurityUtils.getSecurityOption("camel.chaos.rules");
        assertNotNull(option);
        assertEquals("insecure:dev", option.category());
        assertNull(option.insecureValue());
        assertNotNull(SecurityUtils.getSecurityOption("camel.chaos.Rules"));
        assertTrue(SecurityUtils.isInsecureValue("camel.chaos.rules", "endpoint=kafka:orders* error"));
        assertTrue(SecurityUtils.isInsecureValue("camel.chaos.rules", "false"));
        assertFalse(SecurityUtils.isInsecureValue("camel.chaos.rules", ""));
        assertFalse(SecurityUtils.isInsecureValue("camel.chaos.rules", "  "));
        assertFalse(SecurityUtils.isInsecureValue("camel.chaos.rules", null));
    }

    @Test
    void testChaosScenarioIsInsecureWithAnyValue() {
        // a scenario file holds rules (CAMEL-26722)
        SecurityUtils.SecurityOption option = SecurityUtils.getSecurityOption("camel.chaos.scenario");
        assertNotNull(option);
        assertEquals("insecure:dev", option.category());
        assertTrue(SecurityUtils.isInsecureValue("camel.chaos.scenario", "chaos/outage.chaos"));
        assertFalse(SecurityUtils.isInsecureValue("camel.chaos.scenario", ""));
    }

    @Test
    void testOtherRulesOptionsAreNotChaos() {
        // the schematron endpoint has an option rules, and other keys may end with rules
        assertNull(SecurityUtils.getSecurityOption("camel.component.schematron.rules"));
        assertNull(SecurityUtils.getSecurityOption("rules"));
        assertNull(SecurityUtils.getSecurityOption("camel.beans.myBean.rules"));
        assertNull(SecurityUtils.getSecurityOption("camel.chaos.enabled"));
        assertFalse(SecurityUtils.getSecurityOptions().containsKey("rules"));
    }

    @Test
    void testChaosRulesViolation() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("camel.chaos.rules", "endpoint=kafka:orders* error");
        properties.put("camel.component.schematron.rules", "rules.sch");

        List<SecurityViolation> violations = SecurityUtils.detectViolations(
                properties, (k, v) -> false, category -> "fail", Set.of());

        assertEquals(1, violations.size());
        assertEquals("insecure:dev", violations.get(0).category());
        assertEquals("camel.chaos.rules", violations.get(0).propertyKey());
        assertEquals("fail", violations.get(0).policy());
    }
}
