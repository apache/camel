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

package org.apache.camel.test.infra.azure.common;

public final class AzureProperties {
    /**
     * The Floci AZ image of the local Azure services
     */
    public static final String AZURE_CONTAINER = "azure.container";
    /**
     * The Azurite image of the local Blob service. It has a key of its own, so the version of the test-infra metadata
     * is matched by its implementation alias and not by the shared {@code azure} alias of Floci AZ.
     */
    public static final String AZURE_STORAGE_BLOB_CONTAINER = "azure.storage.blob.container";
    /**
     * The key of the Azurite image that the local Queue service ran on. The service now runs on Floci AZ, the image of
     * {@link #AZURE_CONTAINER}.
     *
     * @deprecated the key is no longer in {@code container.properties}
     */
    @Deprecated(since = "4.25.0")
    public static final String AZURE_STORAGE_QUEUE_CONTAINER = "azure.storage.queue.container";
    /**
     * The Artemis image of the AMQP brokers that Floci AZ starts for Event Hubs and Service Bus. Floci AZ copies AMQP
     * libraries patched for one Artemis version into it, so the version must be the one that the Floci AZ image of
     * {@link #AZURE_CONTAINER} expects.
     */
    public static final String AZURE_BROKER_CONTAINER = "azure.broker.container";

    private AzureProperties() {

    }
}
