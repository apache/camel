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
package org.apache.camel.component.huaweicloud.iam;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.huaweicloud.sdk.iam.v3.IamClient;
import com.huaweicloud.sdk.iam.v3.model.KeystoneListUsersForGroupByAdminRequest;
import com.huaweicloud.sdk.iam.v3.model.KeystoneListUsersForGroupByAdminResponse;
import com.huaweicloud.sdk.iam.v3.model.ShowUserRequest;
import com.huaweicloud.sdk.iam.v3.model.ShowUserResponse;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.huaweicloud.iam.constants.IAMProperties;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The exchange properties are converted to String, and the client is created when the producer starts.
 */
public class IAMProducerPropertiesTest extends CamelTestSupport {

    private final AtomicReference<String> requestedUserId = new AtomicReference<>();
    private final AtomicReference<String> requestedGroupId = new AtomicReference<>();

    private final IamClient capturingClient = new IAMMockClient(null) {
        @Override
        public ShowUserResponse showUser(ShowUserRequest request) {
            requestedUserId.set(request.getUserId());
            return super.showUser(request);
        }

        @Override
        public KeystoneListUsersForGroupByAdminResponse keystoneListUsersForGroupByAdmin(
                KeystoneListUsersForGroupByAdminRequest request) {
            requestedGroupId.set(request.getGroupId());
            return super.keystoneListUsersForGroupByAdmin(request);
        }
    };

    private IAMProducer startProducer(IAMEndpoint endpoint) throws Exception {
        endpoint.setCamelContext(context);
        IAMProducer producer = new IAMProducer(endpoint);
        producer.start();
        return producer;
    }

    private IAMEndpoint endpoint(String operation) {
        IAMEndpoint endpoint = new IAMEndpoint("hwcloud-iam:" + operation, operation, null);
        endpoint.setIamClient(capturingClient);
        return endpoint;
    }

    @Test
    public void testUserIdPropertyNotString() throws Exception {
        IAMProducer producer = startProducer(endpoint("getUser"));
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(IAMProperties.USER_ID, 15L);

        producer.process(exchange);

        assertEquals("15", requestedUserId.get());
        assertTrue(exchange.getMessage().getBody(String.class).contains("User 15"));
        producer.stop();
    }

    @Test
    public void testGroupIdPropertyNotString() throws Exception {
        IAMProducer producer = startProducer(endpoint("getGroupUsers"));
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(IAMProperties.GROUP_ID, new StringBuilder("group1_id"));

        producer.process(exchange);

        assertEquals("group1_id", requestedGroupId.get());
        producer.stop();
    }

    @Test
    public void testOperationPropertyNotString() throws Exception {
        IAMProducer producer = startProducer(endpoint("listGroups"));
        Exchange exchange = new DefaultExchange(context);
        exchange.setProperty(IAMProperties.OPERATION, new StringBuilder("getUser"));
        exchange.setProperty(IAMProperties.USER_ID, "user15");

        producer.process(exchange);

        assertEquals("user15", requestedUserId.get());
        producer.stop();
    }

    @Test
    public void testClientCreatedOnceAtStart() throws Exception {
        AtomicInteger created = new AtomicInteger();
        IAMEndpoint endpoint = new IAMEndpoint("hwcloud-iam:listUsers", "listUsers", null) {
            @Override
            public IamClient initClient() {
                created.incrementAndGet();
                return capturingClient;
            }
        };
        IAMProducer producer = startProducer(endpoint);
        assertEquals(1, created.get());

        producer.process(new DefaultExchange(context));
        producer.process(new DefaultExchange(context));

        assertEquals(1, created.get());
        producer.stop();
    }

    @Test
    public void testRouteWithoutCredentialsFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:noCredentials").routeId("noCredentials")
                        .to("hwcloud-iam:listUsers?region=cn-north-4");
            }
        }));

        assertCause(e, "Authentication parameter 'access key (AK)' not found");
    }

    @Test
    public void testUnknownRegionFailsAtStart() {
        IAMEndpoint endpoint = new IAMEndpoint("hwcloud-iam:listUsers", "listUsers", null);
        endpoint.setAccessKey("dummy_access_key");
        endpoint.setSecretKey("dummy_secret_key");
        endpoint.setRegion("no-such-region");

        Exception e = assertThrows(Exception.class, () -> startProducer(endpoint));

        assertCause(e, "no-such-region");
    }

    @Test
    public void testProxyHostWithoutProxyPortFailsAtStart() {
        IAMEndpoint endpoint = new IAMEndpoint("hwcloud-iam:listUsers", "listUsers", null);
        endpoint.setAccessKey("dummy_access_key");
        endpoint.setSecretKey("dummy_secret_key");
        endpoint.setRegion("cn-north-4");
        endpoint.setProxyHost("proxy.example.com");

        Exception e = assertThrows(Exception.class, () -> startProducer(endpoint));

        assertCause(e, "proxyPort");
    }

    private static void assertCause(Throwable e, String message) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof IllegalArgumentException && t.getMessage() != null && t.getMessage().contains(message)) {
                return;
            }
        }
        fail("No IllegalArgumentException with \"" + message + "\" in the causes of " + e);
    }
}
