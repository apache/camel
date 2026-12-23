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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.huaweicloud.sdk.iam.v3.IamClient;
import com.huaweicloud.sdk.iam.v3.model.KeystoneListUsersForGroupByAdminRequest;
import com.huaweicloud.sdk.iam.v3.model.KeystoneListUsersForGroupByAdminResponse;
import com.huaweicloud.sdk.iam.v3.model.ShowUserRequest;
import com.huaweicloud.sdk.iam.v3.model.ShowUserResponse;
import org.apache.camel.Exchange;
import org.apache.camel.component.huaweicloud.iam.constants.IAMProperties;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The exchange properties are converted to String, and concurrent first messages create one client.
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
    public void testConcurrentFirstMessagesCreateOneClient() throws Exception {
        AtomicInteger created = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        IAMEndpoint endpoint = new IAMEndpoint("hwcloud-iam:listUsers", "listUsers", null) {
            @Override
            public IamClient initClient() {
                created.incrementAndGet();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return capturingClient;
            }
        };
        IAMProducer producer = startProducer(endpoint);
        AtomicReference<Exception> failure = new AtomicReference<>();
        Runnable send = () -> {
            try {
                producer.process(new DefaultExchange(context));
            } catch (Exception e) {
                failure.set(e);
            }
        };

        Thread first = new Thread(send, "first");
        first.start();
        await().atMost(20, TimeUnit.SECONDS).until(() -> created.get() == 1);
        Thread second = new Thread(send, "second");
        second.start();
        // the second message either waits for the first one to create the client, or creates one too
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> created.get() == 2 || second.getState() == Thread.State.BLOCKED);
        release.countDown();
        first.join(20000);
        second.join(20000);

        assertNull(failure.get());
        assertEquals(1, created.get());
        producer.stop();
    }
}
