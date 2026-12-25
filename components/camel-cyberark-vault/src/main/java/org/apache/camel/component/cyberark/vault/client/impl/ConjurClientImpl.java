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
package org.apache.camel.component.cyberark.vault.client.impl;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import javax.net.ssl.SSLContext;

import org.apache.camel.component.cyberark.vault.client.ConjurClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Implementation of ConjurClient using Java HTTP Client to communicate with CyberArk Conjur REST API
 */
public class ConjurClientImpl implements ConjurClient {

    private static final Logger LOG = LoggerFactory.getLogger(ConjurClientImpl.class);

    private final String url;
    private final String account;
    private final String username;
    private final String password;
    private final String apiKey;
    private volatile String authToken;
    private final HttpClient httpClient;

    public ConjurClientImpl(
                            String url, String account, String username,
                            String password, String apiKey, String authToken) {
        this(url, account, username, password, apiKey, authToken, null);
    }

    /**
     * Creates a client that uses the given SSL context for HTTPS connections.
     *
     * @param sslContext the SSL context, or null to use the default SSL context of the JVM
     */
    public ConjurClientImpl(
                            String url, String account, String username,
                            String password, String apiKey, String authToken, SSLContext sslContext) {
        this.url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.account = account;
        this.username = username;
        this.password = password;
        this.apiKey = apiKey;
        this.authToken = authToken;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10));
        if (sslContext != null) {
            builder.sslContext(sslContext);
        }
        this.httpClient = builder.build();
    }

    @Override
    public String retrieveSecret(String secretId) {
        return retrieveSecret(secretId, null);
    }

    @Override
    public String retrieveSecret(String secretId, String version) {
        return retrieveSecret(secretId, version, true);
    }

    private String retrieveSecret(String secretId, String version, boolean retryOnUnauthorized) {
        try {
            // Ensure we have a valid token
            if (authToken == null) {
                authToken = authenticate();
            }

            // the secret ID is one path segment (a / is sent as %2F)
            String encodedSecretId = encodePathSegment(secretId);

            // Build the secrets endpoint URL
            String secretsUrl = String.format("%s/secrets/%s/variable/%s",
                    url, account, encodedSecretId);

            if (version != null && !version.isEmpty()) {
                secretsUrl += "?version=" + URLEncoder.encode(version, StandardCharsets.UTF_8);
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(secretsUrl))
                    .header("Authorization", "Token token=\"" + Base64.getEncoder()
                            .encodeToString(authToken.getBytes(StandardCharsets.UTF_8)) + "\"")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                return response.body();
            } else if (response.statusCode() == 401 && retryOnUnauthorized && canReauthenticate()) {
                // Token expired, re-authenticate and retry once
                LOG.debug("Token expired, re-authenticating");
                authToken = authenticate();
                return retrieveSecret(secretId, version, false);
            } else {
                throw new IOException(
                        "Failed to retrieve secret: HTTP " + response.statusCode() + " - " + response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Error retrieving secret from Conjur: " + secretId, e);
        } catch (IOException e) {
            throw new RuntimeException("Error retrieving secret from Conjur: " + secretId, e);
        }
    }

    @Override
    public String authenticate() {
        try {
            if (apiKey != null) {
                // Authenticate with API key: POST /authn/{account}/{login}/authenticate
                // body = API key, returns a short-lived access token
                return authenticateWithApiKey(username, apiKey);
            } else if (password != null) {
                // Authenticate with password: two steps per the Conjur API.
                // Step 1: GET /authn/{account}/login with HTTP Basic auth (username:password)
                //         returns the API key of the user.
                // Step 2: POST /authn/{account}/{login}/authenticate with that API key
                //         returns a short-lived access token.
                String resolvedApiKey = loginWithPassword(username, password);
                return authenticateWithApiKey(username, resolvedApiKey);
            } else if (authToken != null) {
                // Already have a token
                return authToken;
            } else {
                throw new IllegalStateException("No authentication credentials available");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Error authenticating with Conjur", e);
        } catch (IOException e) {
            throw new RuntimeException("Error authenticating with Conjur", e);
        }
    }

    /**
     * Step 1 of password authentication: GET /authn/{account}/login with HTTP Basic auth. Returns the Conjur API key of
     * the user, which can then be exchanged for an access token.
     */
    private String loginWithPassword(String login, String passwd) throws IOException, InterruptedException {
        String loginUrl = String.format("%s/authn/%s/login", url, account);
        String basicCredentials = Base64.getEncoder()
                .encodeToString((login + ":" + passwd).getBytes(StandardCharsets.UTF_8));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(loginUrl))
                .header("Authorization", "Basic " + basicCredentials)
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 200) {
            LOG.debug("Password login succeeded, obtained API key");
            return response.body();
        } else {
            throw new IOException("Password login failed: HTTP " + response.statusCode() + " - " + response.body());
        }
    }

    /**
     * Exchanges a Conjur API key for a short-lived access token via POST /authn/{account}/{login}/authenticate.
     */
    private String authenticateWithApiKey(String login, String key) throws IOException, InterruptedException {
        String encodedLogin = encodePathSegment(login);
        String authUrl = String.format("%s/authn/%s/%s/authenticate", url, account, encodedLogin);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(authUrl))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(key))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 200) {
            LOG.debug("Successfully authenticated with Conjur");
            return response.body();
        } else {
            throw new IOException("Authentication failed: HTTP " + response.statusCode() + " - " + response.body());
        }
    }

    /**
     * Encodes a value as one segment of the URL path. URLEncoder does form encoding, where a space becomes +, but
     * Conjur reads a + in the path as a plain +, so the space is sent as %20 instead. A + in the value is already
     * encoded as %2B by URLEncoder.
     */
    static String encodePathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Override
    public void createSecret(String secretId, String secretValue) {
        createSecret(secretId, secretValue, true);
    }

    private void createSecret(String secretId, String secretValue, boolean retryOnUnauthorized) {
        try {
            // Ensure we have a valid token
            if (authToken == null) {
                authToken = authenticate();
            }

            // the secret ID is one path segment (a / is sent as %2F)
            String encodedSecretId = encodePathSegment(secretId);

            // Build the secrets endpoint URL for creating/updating
            String secretsUrl = String.format("%s/secrets/%s/variable/%s",
                    url, account, encodedSecretId);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(secretsUrl))
                    .header("Authorization", "Token token=\"" + Base64.getEncoder()
                            .encodeToString(authToken.getBytes(StandardCharsets.UTF_8)) + "\"")
                    .header("Content-Type", "text/plain")
                    .POST(HttpRequest.BodyPublishers.ofString(secretValue))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 201 || response.statusCode() == 200) {
                LOG.debug("Successfully created/updated secret: {}", secretId);
            } else if (response.statusCode() == 401 && retryOnUnauthorized && canReauthenticate()) {
                // Token expired, re-authenticate and retry once
                LOG.debug("Token expired, re-authenticating");
                authToken = authenticate();
                createSecret(secretId, secretValue, false);
            } else {
                throw new IOException(
                        "Failed to create/update secret: HTTP " + response.statusCode() + " - " + response.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Error creating/updating secret in Conjur: " + secretId, e);
        } catch (IOException e) {
            throw new RuntimeException("Error creating/updating secret in Conjur: " + secretId, e);
        }
    }

    /**
     * Whether a new access token can be obtained after Conjur rejects the current one. That needs an API key or a
     * password: a client that only has a pre-authenticated token cannot get a new token.
     */
    private boolean canReauthenticate() {
        return apiKey != null || password != null;
    }

    @Override
    public void close() throws Exception {
        authToken = null;
    }
}
