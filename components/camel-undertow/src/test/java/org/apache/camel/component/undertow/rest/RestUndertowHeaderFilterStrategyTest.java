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
package org.apache.camel.component.undertow.rest;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.undertow.BaseUndertowTest;
import org.apache.camel.component.undertow.UndertowHeaderFilterStrategy;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The rest-dsl consumers apply the headerFilterStrategy and transferException options set with endpointProperty.
 */
public class RestUndertowHeaderFilterStrategyTest extends BaseUndertowTest {

    @BindToRegistry("customFilter")
    public UndertowHeaderFilterStrategy customFilter() {
        UndertowHeaderFilterStrategy strategy = new UndertowHeaderFilterStrategy();
        strategy.getInFilter().add("x-custom-id");
        return strategy;
    }

    @Test
    public void customHeaderFilterStrategyIsApplied() throws Exception {
        HttpGet get = new HttpGet("http://localhost:" + getPort() + "/api/echo");
        get.addHeader("X-Custom-Id", "abc");
        get.addHeader("X-Other-Id", "def");
        try (CloseableHttpClient httpClient = HttpClients.createDefault();
             CloseableHttpResponse response = httpClient.execute(get)) {
            assertEquals(200, response.getCode());
            assertEquals("custom=null other=def", EntityUtils.toString(response.getEntity(), "UTF-8"));
        }
    }

    @Test
    public void transferExceptionIsApplied() throws Exception {
        HttpGet get = new HttpGet("http://localhost:" + getPort() + "/api/fail");
        try (CloseableHttpClient httpClient = HttpClients.createDefault();
             CloseableHttpResponse response = httpClient.execute(get)) {
            assertEquals(500, response.getCode());
            assertEquals("application/x-java-serialized-object", response.getFirstHeader("Content-Type").getValue());
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                restConfiguration().component("undertow").host("localhost").port(getPort())
                        .endpointProperty("headerFilterStrategy", "#customFilter")
                        .endpointProperty("muteException", "false")
                        .endpointProperty("transferException", "true");

                rest("/api")
                        .get("/echo").to("direct:echo")
                        .get("/fail").to("direct:fail");

                from("direct:echo")
                        .process(exchange -> exchange.getMessage().setBody(
                                "custom=" + exchange.getMessage().getHeader("X-Custom-Id")
                                                                           + " other="
                                                                           + exchange.getMessage().getHeader("X-Other-Id")));
                from("direct:fail")
                        .throwException(new IllegalArgumentException("Camel cannot do this"));
            }
        };
    }
}
