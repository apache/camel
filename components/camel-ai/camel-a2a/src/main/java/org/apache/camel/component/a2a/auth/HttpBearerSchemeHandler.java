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
package org.apache.camel.component.a2a.auth;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.a2a.A2AConfiguration;
import org.apache.camel.component.a2a.A2AConstants;
import org.apache.camel.component.a2a.model.SecurityScheme;
import org.apache.camel.support.OAuthHelper;

/**
 * Handler for HTTP bearer token authentication ({@code type=http, scheme=bearer}). On the producer side, sends the
 * token of the {@code oauthProfile} when one is configured, and fails when that token cannot be resolved: the static
 * {@code bearerToken} is sent only when no profile is set. On the consumer side, validates the Bearer token via the
 * camel-oauth SPI when an {@code oauthProfile} is configured. Falls back to static comparison against
 * {@code bearerToken} config when no profile is set. Fails closed when neither is available.
 */
public class HttpBearerSchemeHandler implements A2ASecuritySchemeHandler {

    private static final String BEARER_PREFIX = "Bearer ";

    @Override
    public String schemeType() {
        return "http";
    }

    @Override
    public void applyCredentials(Exchange exchange, SecurityScheme scheme, A2AConfiguration config, CamelContext context) {
        if (config.getOauthProfile() != null) {
            // the token of the profile is the only credential: the static bearer token does not replace it
            try {
                String token = OAuthHelper.resolveOAuthToken(context, config.getOauthProfile());
                exchange.getMessage().setHeader(A2AConstants.HEADER_AUTHORIZATION, BEARER_PREFIX + token);
            } catch (Exception e) {
                throw new RuntimeCamelException(
                        "Failed to acquire bearer token for profile '"
                                                + config.getOauthProfile() + "': " + e.getMessage(),
                        e);
            }
            return;
        }

        if (config.getBearerToken() != null) {
            exchange.getMessage().setHeader(A2AConstants.HEADER_AUTHORIZATION, BEARER_PREFIX + config.getBearerToken());
        }
    }

    @Override
    public A2AUserProfile validateCredentials(Exchange exchange, SecurityScheme scheme, A2AConfiguration config) {
        String token = BearerTokenExtractor.extractBearerToken(exchange);
        return BearerTokenExtractor.validateBearerToken(exchange, token, config, "bearer");
    }
}
