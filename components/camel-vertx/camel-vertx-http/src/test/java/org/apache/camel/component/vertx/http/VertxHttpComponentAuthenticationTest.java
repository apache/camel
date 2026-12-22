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
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.vertx.http.VertxHttpAuthenticationAuthorityTest.BASIC_FOO_BAR;
import static org.apache.camel.component.vertx.http.VertxHttpAuthenticationAuthorityTest.NO_AUTHORIZATION;
import static org.apache.camel.component.vertx.http.VertxHttpAuthenticationAuthorityTest.echoAuthorization;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The credentials set on the vertx-http component apply to every endpoint, the one of the rest producer included, and
 * are only sent to the scheme, host and port of that endpoint.
 */
public class VertxHttpComponentAuthenticationTest extends VertxHttpTestSupport {

    @Test
    public void componentCredentialsAreSentForRestProducerUri() {
        String result = template.requestBodyAndHeader("direct:rest", null, "id", "123", String.class);
        assertEquals("rest:" + BASIC_FOO_BAR, result);
    }

    @Test
    public void componentCredentialsAreNotSentToAnotherHostFromHttpUriHeader() {
        String result = template.requestBodyAndHeader(getProducerUri() + "/auth", null, Exchange.HTTP_URI,
                "http://127.0.0.1:" + getPort() + "/auth", String.class);
        assertEquals(NO_AUTHORIZATION, result);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                VertxHttpComponent component = getContext().getComponent("vertx-http", VertxHttpComponent.class);
                component.setBasicAuthUsername("foo");
                component.setBasicAuthPassword("bar");

                restConfiguration()
                        .producerComponent("vertx-http")
                        .host("localhost").port(getPort());

                from("direct:rest")
                        .to("rest:get:rest/{id}");

                from(getTestServerUri() + "/rest/123")
                        .process(echoAuthorization("rest:"));

                from(getTestServerUri() + "/auth")
                        .process(echoAuthorization(""));
            }
        };
    }
}
