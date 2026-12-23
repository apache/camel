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
package org.apache.camel.component.aws2.eventbridge;

import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.identity.spi.AwsCredentialsIdentity;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.utils.SdkAutoCloseable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The SQS client of the consumer with a custom EventBridge client.
 */
class EventbridgeEndpointSqsClientTest extends CamelTestSupport {

    private EventBridgeClient eventbridgeClient;

    @AfterEach
    void closeClient() {
        if (eventbridgeClient != null) {
            eventbridgeClient.close();
        }
    }

    private EventbridgeEndpoint endpointWithCustomClient(AwsCredentialsProvider credentialsProvider, String options) {
        eventbridgeClient = EventBridgeClient.builder()
                .region(Region.EU_CENTRAL_1)
                .credentialsProvider(credentialsProvider)
                .build();
        context.getRegistry().bind("ebClient", eventbridgeClient);
        return context.getEndpoint("aws2-eventbridge://default?ruleName=my-rule&eventbridgeClient=#ebClient" + options,
                EventbridgeEndpoint.class);
    }

    private static AwsCredentialsIdentity credentialsOf(SqsClient sqsClient) {
        return sqsClient.serviceClientConfiguration().credentialsProvider().resolveIdentity().join();
    }

    @Test
    void sqsClientTakesTheRegionAndCredentialsOfTheCustomClient() {
        EventbridgeEndpoint endpoint = endpointWithCustomClient(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("customKey", "customSecret")), "");

        SqsClient sqsClient = endpoint.getSqsClient();

        assertThat(sqsClient.serviceClientConfiguration().region()).isEqualTo(Region.EU_CENTRAL_1);
        assertThat(credentialsOf(sqsClient).accessKeyId()).isEqualTo("customKey");
        assertThat(credentialsOf(sqsClient).secretAccessKey()).isEqualTo("customSecret");
    }

    @Test
    void regionAndCredentialsOptionsWinOverTheCustomClient() {
        EventbridgeEndpoint endpoint = endpointWithCustomClient(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("customKey", "customSecret")),
                "&region=us-west-2&accessKey=optionKey&secretKey=optionSecret");

        SqsClient sqsClient = endpoint.getSqsClient();

        assertThat(sqsClient.serviceClientConfiguration().region()).isEqualTo(Region.US_WEST_2);
        assertThat(credentialsOf(sqsClient).accessKeyId()).isEqualTo("optionKey");
    }

    @Test
    void stoppingTheEndpointDoesNotCloseTheCredentialsOfTheCustomClient() {
        ClosingCredentialsProvider credentialsProvider = new ClosingCredentialsProvider();
        EventbridgeEndpoint endpoint = endpointWithCustomClient(credentialsProvider, "");
        endpoint.start();
        assertThat(credentialsOf(endpoint.getSqsClient()).accessKeyId()).isEqualTo("closingKey");

        endpoint.stop();

        assertThat(credentialsProvider.closed).isFalse();
    }

    private static final class ClosingCredentialsProvider implements AwsCredentialsProvider, SdkAutoCloseable {

        private final AtomicBoolean closed = new AtomicBoolean();

        @Override
        public AwsCredentials resolveCredentials() {
            return AwsBasicCredentials.create("closingKey", "closingSecret");
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
