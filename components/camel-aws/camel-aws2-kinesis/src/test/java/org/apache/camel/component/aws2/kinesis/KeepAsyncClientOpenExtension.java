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
package org.apache.camel.component.aws2.kinesis;

import org.apache.camel.component.aws2.kinesis.client.KinesisClientFactory;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import software.amazon.awssdk.services.kinesis.KinesisAsyncClient;

/**
 * Keeps one Kinesis async client open for the life of the test JVM.
 * <p>
 * The async clients of the AWS SDK share one Netty event loop group, which is shut down when the last client that uses
 * it is closed, and that shutdown waits for a quiet period of 2 seconds. A test that creates an async client and closes
 * it, with no other client open, waits these 2 seconds. With this client open, closing the client of a test returns at
 * once.
 * <p>
 * The client is never closed: it holds no connection, and the threads of the event loop group are daemon threads, so
 * the JVM of the tests exits without waiting for them.
 */
public class KeepAsyncClientOpenExtension implements BeforeAllCallback {

    @SuppressWarnings("unused")
    private static KinesisAsyncClient keeper;

    @Override
    public void beforeAll(ExtensionContext context) {
        synchronized (KeepAsyncClientOpenExtension.class) {
            if (keeper == null) {
                Kinesis2Configuration configuration = new Kinesis2Configuration();
                configuration.setAccessKey("keeper");
                configuration.setSecretKey("keeper");
                configuration.setRegion("eu-west-1");
                keeper = KinesisClientFactory.getKinesisAsyncClient(configuration);
            }
        }
    }
}
