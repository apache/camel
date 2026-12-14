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
package org.apache.camel.component.http;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.OAuthClientAuthenticationFactory;
import org.apache.camel.spi.OAuthClientConfig;

/**
 * Stub {@link OAuthClientAuthenticationFactory} for tests: returns a deterministic token per profile without calling a
 * real token endpoint.
 * <p>
 * The default token for a profile is {@code "stub-token-for-<profileName>"}. Use {@link #setToken(String, String)} to
 * override the token for a specific profile during a test, and {@link #resetTokens()} to restore defaults between
 * tests.
 * <p>
 * Registered via {@code src/test/resources/META-INF/services/org/apache/camel/oauth-client-authentication-factory}.
 */
public class StubOAuthClientAuthenticationFactory implements OAuthClientAuthenticationFactory {

    static final String CALLER_PROPERTY = "StubOAuthCaller";

    private static final ConcurrentMap<String, String> TOKEN_OVERRIDES = new ConcurrentHashMap<>();
    private static final Set<String> ON_BEHALF_OF_CALLER = ConcurrentHashMap.newKeySet();

    static String tokenFor(String profileName) {
        return TOKEN_OVERRIDES.getOrDefault(profileName, "stub-token-for-" + profileName);
    }

    static void setToken(String profileName, String token) {
        TOKEN_OVERRIDES.put(profileName, token);
    }

    /**
     * Makes the profile act on behalf of the caller, as a token exchange profile of camel-oauth does.
     */
    static void setOnBehalfOfCaller(String profileName) {
        ON_BEHALF_OF_CALLER.add(profileName);
    }

    static void resetTokens() {
        TOKEN_OVERRIDES.clear();
        ON_BEHALF_OF_CALLER.clear();
    }

    @Override
    public String resolveToken(OAuthClientConfig config) {
        throw new UnsupportedOperationException("Only named profiles are supported by this stub");
    }

    @Override
    public String resolveToken(CamelContext context, String profileName) {
        return tokenFor(profileName);
    }

    /**
     * Acts on behalf of the caller named by the {@link #CALLER_PROPERTY} exchange property, when set.
     */
    @Override
    public String resolveToken(Exchange exchange, String profileName) {
        String caller = exchange.getProperty(CALLER_PROPERTY, String.class);
        return caller != null ? "stub-token-on-behalf-of-" + caller : tokenFor(profileName);
    }

    @Override
    public boolean isOnBehalfOfCaller(CamelContext context, String profileName) {
        return ON_BEHALF_OF_CALLER.contains(profileName);
    }

    @Override
    public String resolveToken(CamelContext context) {
        throw new UnsupportedOperationException("Only named profiles are supported by this stub");
    }
}
