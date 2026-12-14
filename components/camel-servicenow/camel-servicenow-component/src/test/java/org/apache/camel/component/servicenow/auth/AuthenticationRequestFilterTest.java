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
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;

import org.apache.camel.component.servicenow.ServiceNowConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks which requests the filter adds the Authorization header to.
 */
class AuthenticationRequestFilterTest {

    private static final String BASIC_AUTHORIZATION
            = "Basic " + Base64.getEncoder().encodeToString("user:password".getBytes(StandardCharsets.UTF_8));

    private final MultivaluedMap<String, Object> headers = new MultivaluedHashMap<>();
    private final AuthenticationRequestFilter filter;

    AuthenticationRequestFilterTest() {
        ServiceNowConfiguration configuration = new ServiceNowConfiguration();
        configuration.setApiUrl("https://instance.service-now.com/api");
        configuration.setUserName("user");
        configuration.setPassword("password");
        filter = new AuthenticationRequestFilter(configuration);
    }

    private ClientRequestContext requestContext(String uri) {
        return (ClientRequestContext) Proxy.newProxyInstance(
                ClientRequestContext.class.getClassLoader(), new Class<?>[] { ClientRequestContext.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUri" -> URI.create(uri);
                    case "getHeaders" -> headers;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://instance.service-now.com/api/now/table/incident",
            "https://instance.service-now.com:443/api/now/table/incident",
            "HTTPS://Instance.Service-Now.com/api/now/attachment" })
    void requestForTheApiUrlGetsTheAuthorizationHeader(String uri) throws IOException {
        filter.filter(requestContext(uri));

        assertEquals(List.of(BASIC_AUTHORIZATION), headers.get(HttpHeaders.AUTHORIZATION));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://instance.service-now.com/api/now/table/incident",
            "https://other.service-now.com/api/now/table/incident",
            "https://instance.service-now.com:8443/api/now/table/incident" })
    void requestForAnotherSchemeHostOrPortFails(String uri) {
        ClientRequestContext requestContext = requestContext(uri);

        assertThrows(IllegalStateException.class, () -> filter.filter(requestContext));
        assertTrue(headers.isEmpty());
    }
}
