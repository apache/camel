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
package org.apache.camel.component.rest;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests for RestComponent focusing on URI parsing and endpoint creation behavior.
 */
class RestComponentTest {

    private CamelContext camelContext;
    private RestComponent component;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
        component = new RestComponent();
        component.setCamelContext(camelContext);
        camelContext.addComponent("rest", component);
        camelContext.start();
    }

    @AfterEach
    void tearDown() {
        camelContext.stop();
    }

    // ==================== URI Parsing Tests ====================

    @Test
    void testCreateEndpointParsesMethodAndPath() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost:8080");

        assertThat(endpoint).isInstanceOf(RestEndpoint.class);

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getMethod()).isEqualTo("get");
        assertThat(restEndpoint.getPath()).isEqualTo("users");
        assertThat(restEndpoint.getUriTemplate()).isNull();
    }

    @Test
    void testCreateEndpointParsesMethodPathAndUriTemplate() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users:{id}?host=localhost:8080");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getMethod()).isEqualTo("get");
        assertThat(restEndpoint.getPath()).isEqualTo("users");
        assertThat(restEndpoint.getUriTemplate()).isEqualTo("{id}");
    }

    @Test
    void testCreateEndpointSupportsAllHttpMethods() {
        String[] methods = { "get", "post", "put", "delete", "patch", "head", "options" };

        for (String method : methods) {
            Endpoint endpoint = camelContext.getEndpoint("rest:" + method + ":test?host=localhost");
            RestEndpoint restEndpoint = (RestEndpoint) endpoint;
            assertThat(restEndpoint.getMethod()).isEqualTo(method);
        }
    }

    @Test
    void testCreateEndpointThrowsExceptionForInvalidSyntax() {
        assertThatThrownBy(() -> camelContext.getEndpoint("rest:get"))
                .hasMessageContaining("Invalid syntax");
    }

    @Test
    void testCreateEndpointStripsTrailingSlashFromPath() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users/?host=localhost");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getPath()).isEqualTo("users");
    }

    // ==================== Host Handling Tests ====================

    @Test
    void testCreateEndpointAddsHttpPrefixWhenMissing() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost:8080");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getHost()).isEqualTo("http://localhost:8080");
    }

    @Test
    void testCreateEndpointPreservesHttpScheme() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=http://localhost:8080");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getHost()).isEqualTo("http://localhost:8080");
    }

    @Test
    void testCreateEndpointPreservesHttpsScheme() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=https://localhost:8443");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getHost()).isEqualTo("https://localhost:8443");
    }

    @Test
    void testCreateEndpointUsesHostAndPortOfRestConfiguration() {
        camelContext.getRestConfiguration().setHost("myserver");
        camelContext.getRestConfiguration().setPort(8080);
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getHost()).isEqualTo("http://myserver:8080");
    }

    @Test
    void testPortOfRestConfigurationWithoutHostIsNoHost() {
        // the rest configuration of a consumer often has a port, but no host
        camelContext.getRestConfiguration().setPort(8080);
        RestEndpoint restEndpoint = (RestEndpoint) camelContext.getEndpoint("rest:get:users");

        assertThat(restEndpoint.getHost()).isNull();
        assertThatThrownBy(restEndpoint::createProducer)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Hostname must be configured");
    }

    @Test
    void testEmptyHostIsNoHost() {
        RestEndpoint restEndpoint = (RestEndpoint) camelContext.getEndpoint("rest:get:users?host=");

        assertThat(restEndpoint.getHost()).isEmpty();
        assertThatThrownBy(restEndpoint::createProducer)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Hostname must be configured");
    }

    // ==================== Component Property Propagation Tests ====================

    @Test
    void testComponentConsumerNamePropagatestoEndpoint() {
        component.setConsumerComponentName("servlet");
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getConsumerComponentName()).isEqualTo("servlet");
    }

    @Test
    void testComponentProducerNamePropagatestoEndpoint() {
        component.setProducerComponentName("undertow");
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getProducerComponentName()).isEqualTo("undertow");
    }

    @Test
    void testComponentApiDocPropagatestoEndpoint() {
        component.setApiDoc("swagger.json");
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getApiDoc()).isEqualTo("swagger.json");
    }

    // ==================== Endpoint Options Tests ====================

    @Test
    void testCreateEndpointWithConsumesOption() {
        Endpoint endpoint = camelContext.getEndpoint("rest:post:users?host=localhost&consumes=application/json");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getConsumes()).isEqualTo("application/json");
    }

    @Test
    void testCreateEndpointWithProducesOption() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost&produces=application/xml");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getProduces()).isEqualTo("application/xml");
    }

    @Test
    void testCreateEndpointWithBindingModeOption() {
        Endpoint endpoint = camelContext.getEndpoint("rest:get:users?host=localhost&bindingMode=json");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getBindingMode()).isNotNull();
    }

    @Test
    void testCreateEndpointWithInTypeAndOutType() {
        Endpoint endpoint = camelContext.getEndpoint(
                "rest:post:users?host=localhost&inType=com.example.User&outType=com.example.UserResponse");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getInType()).isEqualTo("com.example.User");
        assertThat(restEndpoint.getOutType()).isEqualTo("com.example.UserResponse");
    }

    @Test
    void testCreateEndpointWithComponentNames() {
        Endpoint endpoint = camelContext.getEndpoint(
                "rest:get:users?host=localhost&consumerComponentName=jetty&producerComponentName=http");

        RestEndpoint restEndpoint = (RestEndpoint) endpoint;
        assertThat(restEndpoint.getConsumerComponentName()).isEqualTo("jetty");
        assertThat(restEndpoint.getProducerComponentName()).isEqualTo("http");
    }
}
