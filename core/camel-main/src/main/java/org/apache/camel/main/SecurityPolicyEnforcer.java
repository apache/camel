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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.util.SecurityUtils;
import org.apache.camel.util.SecurityViolation;
import org.slf4j.Logger;

/**
 * Publishes the violations returned by {@link SecurityUtils#detectViolations} and enforces their effective policies.
 * Each runtime supplies its own logger and the name of its property for exemptions.
 *
 * @since 4.25.0
 */
public final class SecurityPolicyEnforcer {

    private final Logger log;
    private final String allowedPropertiesKey;

    public SecurityPolicyEnforcer(Logger log, String allowedPropertiesKey) {
        this.log = log;
        this.allowedPropertiesKey = allowedPropertiesKey;
    }

    /**
     * Registers the result on the context, logs warnings and reports all failures in one exception.
     *
     * @return                       the result registered for this startup, even when there are no violations
     * @throws RuntimeCamelException if any violation has the fail policy
     */
    public SecurityPolicyResult enforce(CamelContext context, List<SecurityViolation> violations) {
        return enforce(context, violations, null);
    }

    // Route beans become available after the initial configuration check.
    void enforceAdditional(CamelContext context, List<SecurityViolation> violations) {
        if (!violations.isEmpty()) {
            enforce(context, violations, context.getCamelContextExtension().getContextPlugin(SecurityPolicyResult.class));
        }
    }

    private SecurityPolicyResult enforce(
            CamelContext context, List<SecurityViolation> violations, SecurityPolicyResult previous) {
        // Keep the full result for health checks, but only act on the new violations.
        List<SecurityViolation> all = violations;
        if (previous != null && previous.hasViolations()) {
            all = new ArrayList<>(previous.getViolations());
            all.addAll(violations);
        }
        SecurityPolicyResult result = new SecurityPolicyResult(all);
        context.getCamelContextExtension().addContextPlugin(SecurityPolicyResult.class, result);

        List<String> failures = new ArrayList<>();
        for (SecurityViolation violation : violations) {
            if ("fail".equals(violation.policy())) {
                failures.add(violation.toString());
            } else {
                log.warn("SECURITY WARNING: {}", violation);
            }
        }

        if (!failures.isEmpty()) {
            throw new RuntimeCamelException(
                    "Security policy violations detected (policy=fail):\n - " + String.join("\n - ", failures)
                                            + "\nTo allow specific properties, add them to " + allowedPropertiesKey
                                            + " or change the policy to 'warn' or 'allow'.");
        }
        return result;
    }
}
