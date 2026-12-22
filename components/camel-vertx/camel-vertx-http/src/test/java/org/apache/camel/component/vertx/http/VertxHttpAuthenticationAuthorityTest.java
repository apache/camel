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
package org.apache.camel.component.vertx.http;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The basic credentials and the bearer token of the endpoint are only sent to the scheme, host and port of the endpoint
 * URI, also when the {@link Exchange#HTTP_URI} header names another target.
 */
public class VertxHttpAuthenticationAuthorityTest extends VertxHttpTestSupport {

    static final String BASIC_FOO_BAR = "Basic Zm9vOmJhcg==";
    static final String NO_AUTHORIZATION = "none";

    @RegisterExtension
    AvailablePortFinder.Port otherPort = AvailablePortFinder.find();

    private String basicAuthUri() {
        return getProducerUri() + "/auth?basicAuthUsername=foo&basicAuthPassword=bar";
    }

    private String bearerTokenUri() {
        return getProducerUri() + "/auth?bearerToken=ABC123";
    }

    @Test
    public void basicCredentialsAreSentToTheEndpointHost() {
        String result = template.requestBody(basicAuthUri(), null, String.class);
        assertEquals(BASIC_FOO_BAR, result);
    }

    @Test
    public void bearerTokenIsSentToTheEndpointHost() {
        String result = template.requestBody(bearerTokenUri(), null, String.class);
        assertEquals("Bearer ABC123", result);
    }

    @Test
    public void credentialsAreSentWhenHttpUriHeaderNamesTheEndpointHost() {
        String result = template.requestBodyAndHeader(basicAuthUri(), null, Exchange.HTTP_URI,
                getTestServerUrl() + "/other", String.class);
        assertEquals("other:" + BASIC_FOO_BAR, result);
    }

    @Test
    public void basicCredentialsAreNotSentToAnotherHostFromHttpUriHeader() {
        String result = template.requestBodyAndHeader(basicAuthUri(), null, Exchange.HTTP_URI,
                "http://127.0.0.1:" + getPort() + "/auth", String.class);
        assertEquals(NO_AUTHORIZATION, result);
    }

    @Test
    public void bearerTokenIsNotSentToAnotherHostFromHttpUriHeader() {
        String result = template.requestBodyAndHeader(bearerTokenUri(), null, Exchange.HTTP_URI,
                "http://127.0.0.1:" + getPort() + "/auth", String.class);
        assertEquals(NO_AUTHORIZATION, result);
    }

    @Test
    public void credentialsAreNotSentToAnotherPortOfTheSameHost() {
        String result = template.requestBodyAndHeader(basicAuthUri(), null, Exchange.HTTP_URI,
                "http://localhost:" + otherPort.getPort() + "/auth", String.class);
        assertEquals("otherPort:" + NO_AUTHORIZATION, result);
    }

    static Processor echoAuthorization(String prefix) {
        return exchange -> {
            String authorization = exchange.getMessage().getHeader("Authorization", String.class);
            exchange.getMessage().setBody(prefix + (authorization != null ? authorization : NO_AUTHORIZATION));
        };
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(getTestServerUri() + "/auth")
                        .process(echoAuthorization(""));

                from(getTestServerUri() + "/other")
                        .process(echoAuthorization("other:"));

                fromF("undertow:http://localhost:%d/auth", otherPort.getPort())
                        .process(echoAuthorization("otherPort:"));
            }
        };
    }
}
