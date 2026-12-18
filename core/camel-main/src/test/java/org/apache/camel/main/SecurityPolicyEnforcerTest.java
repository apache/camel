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
package org.apache.camel.main;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.SecurityUtils;
import org.apache.camel.util.SecurityViolation;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class SecurityPolicyEnforcerTest {

    private final Logger log = mock(Logger.class);
    private final SecurityPolicyEnforcer enforcer = new SecurityPolicyEnforcer(log, "camel.security.allowedProperties");

    @Test
    void publishesWarningsAndFailuresEvenWhenStartupFails() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            List<SecurityViolation> violations = SecurityUtils.detectViolations(
                    Map.of("camel.ssl.keyStorePassword", "test-secret-value", "camel.ssl.trustAllCertificates", "true"),
                    (key, value) -> MainHelper.containsSensitive(context, key, value),
                    category -> "secret".equals(category) ? "warn" : "fail", Set.of());

            RuntimeCamelException failure
                    = assertThrows(RuntimeCamelException.class, () -> enforcer.enforce(context, violations));

            SecurityPolicyResult result = context.getCamelContextExtension().getContextPlugin(SecurityPolicyResult.class);
            assertEquals(2, result.getViolationCount());
            assertEquals(violations, result.getViolations());
            SecurityViolation warning = violations.stream().filter(v -> "warn".equals(v.policy())).findFirst().orElseThrow();
            verify(log).warn("SECURITY WARNING: {}", warning);
            verifyNoMoreInteractions(log);
            assertFalse(warning.toString().contains("test-secret-value"));
            assertTrue(failure.getMessage().contains("camel.ssl.trustAllCertificates"));
            assertFalse(failure.getMessage().contains("keyStorePassword"));
            assertFalse(failure.getMessage().contains("test-secret-value"));
        }
    }

    @Test
    void logsEachWarningOnceAcrossStartupChecks() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SecurityViolation property = new SecurityViolation("insecure:ssl", "camel.ssl.trustAllCertificates", "TLS", "warn");
            SecurityViolation bean = new SecurityViolation("secret", "camel.beans.client.password", "Plain text", "warn");

            SecurityPolicyResult initial = enforcer.enforce(context, List.of(property));
            enforcer.enforceAdditional(context, List.of());
            assertSame(initial, context.getCamelContextExtension().getContextPlugin(SecurityPolicyResult.class));

            enforcer.enforceAdditional(context, List.of(bean));
            SecurityPolicyResult combined = context.getCamelContextExtension().getContextPlugin(SecurityPolicyResult.class);
            assertEquals(List.of(property, bean), combined.getViolations());
            verify(log).warn("SECURITY WARNING: {}", property);
            verify(log).warn("SECURITY WARNING: {}", bean);
            verifyNoMoreInteractions(log);
        }
    }

    @Test
    void freshCheckReplacesPreviousResult() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            SecurityViolation warning = new SecurityViolation("secret", "camel.beans.client.password", "Plain text", "warn");
            enforcer.enforce(context, List.of(warning));

            SecurityPolicyResult clean = enforcer.enforce(context, List.of());
            assertSame(clean, context.getCamelContextExtension().getContextPlugin(SecurityPolicyResult.class));
            assertFalse(clean.hasViolations());
        }
    }
}
