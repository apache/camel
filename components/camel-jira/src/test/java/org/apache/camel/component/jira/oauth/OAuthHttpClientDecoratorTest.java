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
package org.apache.camel.component.jira.oauth;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import com.atlassian.httpclient.api.HttpClient;
import com.atlassian.httpclient.api.Request;
import com.atlassian.jira.rest.client.api.AuthenticationHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/**
 * The decorator applies the authentication handler only to the requests for the configured Jira server. The HTTP client
 * is a mock that captures the request, so nothing is sent over the network.
 */
@ExtendWith(MockitoExtension.class)
class OAuthHttpClientDecoratorTest {

    private static final URI SERVER_URI = URI.create("https://jira.example.com/jira");

    private final List<URI> authenticatedUris = new ArrayList<>();

    @Mock
    private HttpClient httpClient;

    private OAuthHttpClientDecorator decorator;

    @BeforeEach
    void createDecorator() {
        AuthenticationHandler authenticationHandler = builder -> {
            authenticatedUris.add(((OAuthHttpClientDecorator.OAuthAuthenticatedRequestBuilder) builder).getUri());
            builder.setHeader("Authorization", "Bearer test-token");
        };
        decorator = new OAuthHttpClientDecorator(httpClient, authenticationHandler, SERVER_URI) {
            @Override
            public void destroy() {
            }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://jira.example.com/jira/rest/api/latest/issue/CAMEL-1",
            "https://jira.example.com:443/jira/rest/api/latest/issue/CAMEL-1",
            "HTTPS://JIRA.EXAMPLE.COM/jira/rest/api/latest/issue/CAMEL-1",
            "https://jira.example.com/rest/api/latest/serverInfo" })
    void authenticatesTheRequestsToTheJiraServer(String uri) {
        decorator.newRequest(URI.create(uri)).get();

        assertEquals(List.of(URI.create(uri)), authenticatedUris);
        assertEquals("Bearer test-token", sentRequest().getHeader("Authorization"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://jira.example.org/jira/rest/api/latest/issue/CAMEL-1/comment",
            "https://jira.example.com:8443/jira/rest/api/latest/issue/CAMEL-1/comment",
            "http://jira.example.com/jira/rest/api/latest/issue/CAMEL-1/comment" })
    void sendsTheRequestsToAnotherServerWithoutAuthentication(String uri) {
        decorator.newRequest(URI.create(uri)).post();

        assertTrue(authenticatedUris.isEmpty());
        Request request = sentRequest();
        assertEquals(URI.create(uri), request.getUri());
        assertNull(request.getHeader("Authorization"));
    }

    @Test
    void eachRequestBuilderKeepsItsOwnUri() {
        URI first = URI.create("https://jira.example.com/jira/rest/api/latest/issue/CAMEL-1");
        URI second = URI.create("https://jira.example.com/jira/rest/api/latest/issue/CAMEL-2");
        Request.Builder firstBuilder = decorator.newRequest(first);
        Request.Builder secondBuilder = decorator.newRequest(second);

        firstBuilder.get();
        secondBuilder.get();

        assertEquals(List.of(first, second), authenticatedUris);
    }

    @Test
    void usesTheUriSetAfterTheBuilderIsCreated() {
        URI uri = URI.create("https://jira.example.com/jira/rest/api/latest/issue/CAMEL-1");
        decorator.newRequest("https://jira.example.com/jira/rest/api/latest/issue/CAMEL-2");
        Request.Builder builder = decorator.newRequest();

        builder.setUri(uri);
        builder.get();

        assertEquals(List.of(uri), authenticatedUris);
    }

    private Request sentRequest() {
        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        verify(httpClient).execute(request.capture());
        return request.getValue();
    }
}
