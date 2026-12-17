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

package org.apache.camel.test.infra.google.pubsub.common;

public final class GooglePubSubProperties {
    public static final String PROJECT_ID = "google.pubsub.project.id";
    public static final String SERVICE_ADDRESS = "google.pubsub.service.address";

    /**
     * The key of the Cloud SDK emulator image that the local Pub/Sub service ran on. The service now runs on Floci GCP,
     * the image of the {@code google.container} key.
     */
    @Deprecated(since = "4.25.0")
    public static final String PUBSUB_CONTAINER = "google.pubsub.container";
    @Deprecated
    public static final String CONTAINER_NAME = PUBSUB_CONTAINER;

    private GooglePubSubProperties() {

    }
}
