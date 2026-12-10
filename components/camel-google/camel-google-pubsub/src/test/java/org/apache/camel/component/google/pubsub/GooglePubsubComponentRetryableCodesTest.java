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
package org.apache.camel.component.google.pubsub;

import java.util.Set;

import com.google.api.gax.rpc.StatusCode;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.pubsub.v1.stub.SubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import org.apache.camel.PropertyBindingException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.PropertyBindingSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that invalid {@code synchronousPullRetryableCodes} values are rejected when configured rather than failing
 * every pull and acknowledgement attempt in a loop, that valid custom codes are applied to the stub settings, and that
 * {@code maxAckExtensionPeriod} configures the subscriber with {@link java.time.Duration}.
 */
class GooglePubsubComponentRetryableCodesTest {

    private final DefaultCamelContext context = new DefaultCamelContext();

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DEADLINE_EXCEDED",
            "deadline_exceeded",
            "ABORTED, INVALID"
    })
    void invalidRetryableCodesFailAtConfiguration(String codes) {
        GooglePubsubComponent component = new GooglePubsubComponent();

        assertThatThrownBy(() -> component.setSynchronousPullRetryableCodes(codes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DEADLINE_EXCEEDED")
                .hasMessageContaining("UNAVAILABLE");
        assertThat(component.getSynchronousPullRetryableCodes()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   ", "," })
    void blankRetryableCodesAreTreatedAsUnset(String codes) throws Exception {
        GooglePubsubComponent component = new GooglePubsubComponent();
        component.setEndpoint("localhost:1");
        component.setAuthenticate(false);
        component.setSynchronousPullRetryableCodes(codes);
        context.addComponent("google-pubsub", component);
        context.start();

        GooglePubsubEndpoint endpoint = context.getEndpoint(
                "google-pubsub:project:sub?synchronousPull=true", GooglePubsubEndpoint.class);
        SubscriberStubSettings settings = component.createSubscriberStubSettingsBuilder(endpoint).build();

        assertThat(settings.pullSettings().getRetryableCodes())
                .doesNotContain(StatusCode.Code.DEADLINE_EXCEEDED)
                .contains(StatusCode.Code.UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DEADLINE_EXCEEDED,",
            ",DEADLINE_EXCEEDED",
            "DEADLINE_EXCEEDED,,RESOURCE_EXHAUSTED"
    })
    void blankEntriesInRetryableCodesAreSkipped(String codes) throws Exception {
        GooglePubsubComponent component = new GooglePubsubComponent();
        component.setEndpoint("localhost:1");
        component.setAuthenticate(false);
        component.setSynchronousPullRetryableCodes(codes);
        context.addComponent("google-pubsub", component);
        context.start();

        GooglePubsubEndpoint endpoint = context.getEndpoint(
                "google-pubsub:project:sub?synchronousPull=true", GooglePubsubEndpoint.class);
        SubscriberStubSettings settings = component.createSubscriberStubSettingsBuilder(endpoint).build();

        assertThat(settings.pullSettings().getRetryableCodes())
                .contains(StatusCode.Code.DEADLINE_EXCEEDED, StatusCode.Code.UNAVAILABLE);
    }

    @Test
    void invalidRetryableCodesFailPropertyBinding() {
        GooglePubsubComponent component = new GooglePubsubComponent();
        context.addComponent("google-pubsub", component);
        context.start();

        assertThatThrownBy(() -> PropertyBindingSupport.build()
                .withCamelContext(context)
                .withTarget(component)
                .withProperty("synchronousPullRetryableCodes", "DEADLINE_EXCEDED")
                .bind())
                .isInstanceOf(PropertyBindingException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validRetryableCodesAreAppliedToSubscriberStub() throws Exception {
        GooglePubsubComponent component = new GooglePubsubComponent();
        component.setEndpoint("localhost:1");
        component.setAuthenticate(false);
        component.setSynchronousPullRetryableCodes("DEADLINE_EXCEEDED, RESOURCE_EXHAUSTED");
        context.addComponent("google-pubsub", component);
        context.start();

        GooglePubsubEndpoint endpoint = context.getEndpoint(
                "google-pubsub:project:sub?synchronousPull=true", GooglePubsubEndpoint.class);
        SubscriberStubSettings settings = component.createSubscriberStubSettingsBuilder(endpoint).build();
        Set<StatusCode.Code> retryableCodes = settings.pullSettings().getRetryableCodes();

        assertThat(retryableCodes).contains(
                StatusCode.Code.DEADLINE_EXCEEDED,
                StatusCode.Code.RESOURCE_EXHAUSTED,
                StatusCode.Code.UNAVAILABLE);

        try (SubscriberStub stub = component.getSubscriberStub(endpoint)) {
            assertThat(stub).isNotNull();
        }
    }

    @Test
    void clearingRetryableCodesWithNullRestoresDefaults() throws Exception {
        GooglePubsubComponent component = new GooglePubsubComponent();
        component.setEndpoint("localhost:1");
        component.setAuthenticate(false);
        component.setSynchronousPullRetryableCodes("DEADLINE_EXCEEDED");
        component.setSynchronousPullRetryableCodes(null);
        context.addComponent("google-pubsub", component);
        context.start();

        GooglePubsubEndpoint endpoint = context.getEndpoint(
                "google-pubsub:project:sub?synchronousPull=true", GooglePubsubEndpoint.class);
        SubscriberStubSettings settings = component.createSubscriberStubSettingsBuilder(endpoint).build();

        assertThat(settings.pullSettings().getRetryableCodes())
                .doesNotContain(StatusCode.Code.DEADLINE_EXCEEDED)
                .contains(StatusCode.Code.UNAVAILABLE);
    }

    @Test
    void getSubscriberAppliesMaxAckExtensionPeriod() throws Exception {
        GooglePubsubComponent component = new GooglePubsubComponent();
        component.setEndpoint("localhost:1");
        component.setAuthenticate(false);
        context.addComponent("google-pubsub", component);
        context.start();

        GooglePubsubEndpoint endpoint = context.getEndpoint(
                "google-pubsub:project:sub?maxAckExtensionPeriod=120", GooglePubsubEndpoint.class);
        Subscriber subscriber = component.getSubscriber(
                "projects/project/subscriptions/sub", (message, consumer) -> consumer.ack(), endpoint);

        assertThat(subscriber).isNotNull();
    }
}
