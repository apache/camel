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
package org.apache.camel.support;

/**
 * Common policy for bounding automatic CamelContext reload attempts after a secret update.
 */
public final class SecretRotationRetryPolicy {

    public static final int DEFAULT_MAX_RELOAD_ATTEMPTS = 10;
    public static final String MAX_RELOAD_ATTEMPTS_PROPERTY = "camel.vault.refresh.maxReloadAttempts";
    public static final String MAX_RELOAD_ATTEMPTS_ENV = "CAMEL_VAULT_REFRESH_MAX_RELOAD_ATTEMPTS";

    private SecretRotationRetryPolicy() {
    }

    /**
     * Gets the configured maximum number of consecutive failed CamelContext reload attempts. The JVM system property
     * takes precedence over the environment variable.
     */
    public static int getMaxReloadAttempts() {
        return parseMaxReloadAttempts(System.getProperty(MAX_RELOAD_ATTEMPTS_PROPERTY),
                System.getenv(MAX_RELOAD_ATTEMPTS_ENV));
    }

    static int parseMaxReloadAttempts(String systemPropertyValue, String environmentValue) {
        String configured = systemPropertyValue;
        if (configured == null || configured.isBlank()) {
            configured = environmentValue;
        }
        if (configured == null || configured.isBlank()) {
            return DEFAULT_MAX_RELOAD_ATTEMPTS;
        }
        try {
            int parsed = Integer.parseInt(configured.trim());
            if (parsed < 1) {
                throw new NumberFormatException("value must be greater than zero");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "The maximum number of secret refresh reload attempts must be a positive integer: "
                                               + configured,
                    e);
        }
    }

    /** Whether the configured number of failed reload attempts has been reached. */
    public static boolean isExhausted(int failedAttempts) {
        return failedAttempts >= getMaxReloadAttempts();
    }

    /** Increments an attempt counter without allowing integer overflow. */
    public static int increment(int attempts) {
        if (attempts < 0) {
            throw new IllegalArgumentException("Failed reload attempts cannot be negative");
        }
        return attempts == Integer.MAX_VALUE ? attempts : attempts + 1;
    }
}
