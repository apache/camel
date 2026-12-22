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
package org.apache.camel.component.salesforce.internal.client;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.component.salesforce.AuthenticationType;
import org.apache.camel.component.salesforce.SalesforceComponent;
import org.apache.camel.component.salesforce.SalesforceLoginConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.impl.DefaultCamelContext;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.Callback;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A request must fail, and not hang, when logging in again after a 401 fails.
 */
public class SalesforceReloginFailureTest {

    private final SalesforceLoginConfig loginConfig = new SalesforceLoginConfig();
    private Server server;
    private DefaultCamelContext context;
    private volatile int loginStatus = 200;
    private volatile int logoutStatus = 200;

    @BeforeEach
    public void start() throws Exception {
        server = new Server(0);
        server.setHandler(new Handler.Abstract() {
            @Override
            public boolean handle(Request request, Response response, Callback callback) {
                final String path = request.getHttpURI().getPath();
                if (path.endsWith("/oauth2/token")) {
                    if (loginStatus != 200) {
                        reply(response, callback, loginStatus,
                                "{\"error\":\"invalid_grant\",\"error_description\":\"failed\"}");
                    } else {
                        reply(response, callback, 200,
                                "{\"access_token\":\"token\",\"instance_url\":\"" + url()
                                                       + "\",\"id\":\"https://localhost/id/00D000000000000AAA/005000000000000AAA\"}");
                    }
                } else if (path.endsWith("/oauth2/revoke")) {
                    reply(response, callback, logoutStatus, "");
                } else {
                    reply(response, callback, 401, "[{\"errorCode\":\"INVALID_SESSION_ID\",\"message\":\"expired\"}]");
                }
                return true;
            }
        });
        server.start();

        loginConfig.setLoginUrl(url());
        loginConfig.setClientId("id");
        loginConfig.setClientSecret("secret");
        loginConfig.setType(AuthenticationType.CLIENT_CREDENTIALS);

        context = new DefaultCamelContext();
        final SalesforceComponent component = new SalesforceComponent();
        component.setLoginConfig(loginConfig);
        context.addComponent("salesforce", component);
        context.start();
        // logs in
        context.getEndpoint("salesforce:getGlobalObjects?rawPayload=true").createProducer().start();
    }

    @AfterEach
    public void stop() throws Exception {
        context.stop();
        server.stop();
    }

    @Test
    public void shouldFailWithSalesforceErrorWhenUnauthorizedAfterRelogin() throws Exception {
        // the login works again, but the data call still answers 401
        final SalesforceException failure = assertInstanceOf(SalesforceException.class, send().getException());
        assertEquals(401, failure.getStatusCode());
        assertNotNull(failure.getErrors());
        assertEquals("INVALID_SESSION_ID", failure.getErrors().get(0).getErrorCode());
    }

    @Test
    public void shouldFailWhenLoginIsRejected() throws Exception {
        loginStatus = 400;

        final SalesforceException failure = assertInstanceOf(SalesforceException.class, send().getException());
        assertEquals(400, failure.getStatusCode());
    }

    @Test
    public void shouldFailWhenLoginIsUnauthorized() throws Exception {
        loginStatus = 401;

        final SalesforceException failure = assertInstanceOf(SalesforceException.class, send().getException());
        assertEquals(401, failure.getStatusCode());
    }

    @Test
    public void shouldFailWhenLogoutIsUnauthorized() throws Exception {
        logoutStatus = 401;
        loginStatus = 400;

        final SalesforceException failure = assertInstanceOf(SalesforceException.class, send().getException());
        assertEquals(400, failure.getStatusCode());
    }

    @Test
    public void shouldFailWhenLoginThrowsUncheckedException() throws Exception {
        // the JWT flow without a keystore
        loginConfig.setType(AuthenticationType.JWT);

        final SalesforceException failure = assertInstanceOf(SalesforceException.class, send().getException());
        assertEquals(401, failure.getStatusCode());
        assertInstanceOf(RuntimeException.class, failure.getCause());
    }

    private Exchange send() throws Exception {
        final CompletableFuture<Exchange> future = context.createProducerTemplate()
                .asyncSend("salesforce:getGlobalObjects?rawPayload=true", e -> {
                });
        final Exchange exchange = future.get(30, TimeUnit.SECONDS);
        assertNotNull(exchange.getException());
        return exchange;
    }

    private String url() {
        return "http://localhost:" + ((ServerConnector) server.getConnectors()[0]).getLocalPort();
    }

    private static void reply(Response response, Callback callback, int status, String body) {
        response.setStatus(status);
        response.getHeaders().put(HttpHeader.CONTENT_TYPE, "application/json;charset=UTF-8");
        Content.Sink.write(response, true, body, callback);
    }
}
