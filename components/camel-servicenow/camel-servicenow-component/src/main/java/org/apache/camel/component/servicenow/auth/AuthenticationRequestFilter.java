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
package org.apache.camel.component.servicenow.auth;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.ext.Provider;

import org.apache.camel.component.servicenow.ServiceNowConfiguration;

@Provider
@Priority(Priorities.AUTHENTICATION)
public final class AuthenticationRequestFilter implements ClientRequestFilter {
    private final OAuthToken authToken;
    private final String authString;
    private final String apiOrigin;

    public AuthenticationRequestFilter(ServiceNowConfiguration conf) {
        this.authToken = conf.hasOAuthAuthentication() ? new OAuthToken(conf) : null;
        this.authString = conf.hasBasicAuthentication() ? getBasicAuthenticationString(conf) : null;
        this.apiOrigin = conf.getApiUrl() != null ? origin(URI.create(conf.getApiUrl())) : null;
    }

    @Override
    public void filter(ClientRequestContext requestContext) throws IOException {
        // the client only sends requests, and the credentials, to the scheme, host and port of the apiUrl
        String origin = origin(requestContext.getUri());
        if (apiOrigin == null || !apiOrigin.equals(origin)) {
            throw new IllegalStateException(
                    "The request for " + origin + " is not sent, as it is not for the apiUrl " + apiOrigin);
        }

        if (authToken != null) {
            requestContext.getHeaders().add(HttpHeaders.AUTHORIZATION, authToken.getAuthString());
        } else if (authString != null) {
            requestContext.getHeaders().add(HttpHeaders.AUTHORIZATION, authString);
        }
    }

    private static String getBasicAuthenticationString(ServiceNowConfiguration conf) {
        String userAndPassword = conf.getUserName() + ":" + conf.getPassword();
        return "Basic " + Base64.getEncoder().encodeToString(userAndPassword.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The scheme, host and port of the URI in lower case, with the default port of http and https when the URI has
     * none, or null when the URI has no scheme or host.
     */
    private static String origin(URI uri) {
        if (uri == null || uri.getScheme() == null || uri.getHost() == null) {
            return null;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        if (port == -1 && "http".equals(scheme)) {
            port = 80;
        } else if (port == -1 && "https".equals(scheme)) {
            port = 443;
        }
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
    }
}
