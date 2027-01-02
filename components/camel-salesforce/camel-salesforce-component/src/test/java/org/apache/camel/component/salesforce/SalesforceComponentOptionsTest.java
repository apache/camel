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
package org.apache.camel.component.salesforce;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks the options of a component that is set up with component options only, without a server.
 */
public class SalesforceComponentOptionsTest {

    private CamelContext context;
    private SalesforceComponent component;

    @BeforeEach
    public void createComponent() {
        context = new DefaultCamelContext();
        component = new SalesforceComponent();
        component.setClientId("ignored");
        component.setClientSecret("ignored");
        component.setRefreshToken("ignored");
        component.setLazyLogin(true);
        context.addComponent("salesforce", component);
    }

    @AfterEach
    public void stopContext() {
        context.stop();
    }

    @Test
    public void loginUrlShouldHaveDefault() {
        context.start();

        assertThat(component.getLoginConfig().getLoginUrl()).isEqualTo(SalesforceLoginConfig.DEFAULT_LOGIN_URL);
    }

    @Test
    public void httpClientPropertiesShouldSetClientProperties() {
        component.setHttpClientProperties(new HashMap<>(
                Map.of("idleTimeout", "1001", "connectTimeout", "1002", "timeout", "1003", "requestBufferSize", "1004",
                        "maxContentLength", "1005")));
        context.start();

        final SalesforceHttpClient client = component.getHttpClient();
        assertThat(client.getIdleTimeout()).isEqualTo(1001);
        assertThat(client.getConnectTimeout()).isEqualTo(1002);
        assertThat(client.getTimeout()).isEqualTo(1003);
        assertThat(client.getRequestBufferSize()).isEqualTo(1004);
        assertThat(client.getMaxContentLength()).isEqualTo(1005);
    }

    @Test
    public void httpOptionsShouldBeUsedWithOtherHttpClientProperties() {
        component.setHttpClientIdleTimeout(1001);
        component.setHttpClientConnectionTimeout(1002);
        component.setHttpRequestTimeout(1003);
        component.setHttpRequestBufferSize(1004);
        component.setHttpClientProperties(Map.of("maxRetries", "7"));
        context.start();

        final SalesforceHttpClient client = component.getHttpClient();
        assertThat(client.getIdleTimeout()).isEqualTo(1001);
        assertThat(client.getConnectTimeout()).isEqualTo(1002);
        assertThat(client.getTimeout()).isEqualTo(1003);
        assertThat(client.getRequestBufferSize()).isEqualTo(1004);
        assertThat(client.getMaxRetries()).isEqualTo(7);
    }

    @Test
    public void createdHttpClientShouldNotBeReusedAfterRestart() {
        context.start();
        final SalesforceHttpClient first = component.getHttpClient();
        final Endpoint endpoint = context.getEndpoint("salesforce:limits");

        component.stop();
        assertThat(first.getWorkerPool().isShutdown()).isTrue();
        component.start();

        assertThat(component.getHttpClient()).isNotSameAs(first);
        assertThat(component.getHttpClient().getWorkerPool().isShutdown()).isFalse();
        assertThat(component.getSession()).isSameAs(component.getHttpClient().getSession());
        assertThat(((SalesforceEndpoint) endpoint).getConfiguration().getHttpClient()).isNull();
    }

    @Test
    public void customHttpClientShouldBeKeptAfterStop() {
        final SalesforceHttpClient custom = new SalesforceHttpClient();
        final SalesforceEndpointConfig config = new SalesforceEndpointConfig();
        config.setHttpClient(custom);
        component.setConfig(config);
        context.start();
        assertThat(component.getHttpClient()).isSameAs(custom);

        component.stop();
        component.start();

        assertThat(component.getHttpClient()).isSameAs(custom);
        assertThat(custom.isStarted()).isTrue();
    }

    @Test
    public void pubSubPojoClassShouldBeRequiredForPojo() {
        context.start();
        final Endpoint endpoint
                = context.getEndpoint("salesforce:pubSubSubscribe:/event/Order_Event__e?pubSubDeserializeType=POJO");

        assertThatThrownBy(() -> endpoint.createConsumer(exchange -> {
        })).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pubSubPojoClass");
    }
}
