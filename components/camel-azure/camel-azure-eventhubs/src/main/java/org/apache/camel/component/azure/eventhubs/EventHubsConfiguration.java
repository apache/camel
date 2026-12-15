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
package org.apache.camel.component.azure.eventhubs;

import java.util.HashMap;
import java.util.Map;

import com.azure.core.amqp.AmqpRetryOptions;
import com.azure.core.amqp.AmqpTransportType;
import com.azure.core.credential.TokenCredential;
import com.azure.messaging.eventhubs.CheckpointStore;
import com.azure.messaging.eventhubs.EventHubProducerAsyncClient;
import com.azure.messaging.eventhubs.models.EventPosition;
import com.azure.storage.common.StorageSharedKeyCredential;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class EventHubsConfiguration implements Cloneable {

    @UriPath(description = "The Event Hubs namespace, the first part of its host name NAMESPACE.servicebus.windows.net."
                           + " The URI path is ignored when connectionString or producerAsyncClient is set and"
                           + " tokenCredential is not.")
    private String namespace;
    @UriPath(description = "The name of the event hub in the namespace. The URI path is ignored when connectionString or"
                           + " producerAsyncClient is set and tokenCredential is not.")
    private String eventHubName;
    @UriParam(label = "security",
              description = "The name of the shared access policy (SAS key name) of the namespace or the event hub."
                            + " With sharedAccessKey, the namespace and the event hub name of the URI path, it builds the"
                            + " connection string when credentialType is CONNECTION_STRING and connectionString is not set.")
    private String sharedAccessName;
    @UriParam(label = "security", security = "secret",
              description = "The primary or secondary key of the shared access policy named by sharedAccessName.")
    private String sharedAccessKey;
    @UriParam(label = "security", security = "secret",
              description = "The connection string of the Event Hubs namespace or of the event hub, with the endpoint,"
                            + " the shared access key name and the key. It must contain EntityPath=NAME with the name"
                            + " of the event hub: add it to a connection string copied from the namespace. Used when"
                            + " credentialType is CONNECTION_STRING; it replaces the namespace and the event hub name of"
                            + " the URI path, sharedAccessName and sharedAccessKey.")
    private String connectionString;
    @UriParam(label = "security", security = "secret",
              description = "The com.azure.core.credential.TokenCredential to authenticate with Microsoft Entra ID, for"
                            + " credentialType TOKEN_CREDENTIAL or AZURE_IDENTITY, with the namespace and the event hub"
                            + " name of the URI path. A DefaultAzureCredential built with a managed identity client id or"
                            + " a tenant id is used as it is.")
    @Metadata(autowired = true)
    private TokenCredential tokenCredential;
    @UriParam(label = "common", defaultValue = "AMQP",
              description = "The transport of the connection to Event Hubs: AMQP (AMQP over TCP, port 5671) or"
                            + " AMQP_WEB_SOCKETS (AMQP over web sockets, port 443, for networks that block port 5671). Not"
                            + " applied to a producerAsyncClient that you provide.")
    private AmqpTransportType amqpTransportType = AmqpTransportType.AMQP;
    @UriParam(label = "common",
              description = "The retry policy (com.azure.core.amqp.AmqpRetryOptions) of the Event Hubs clients that the"
                            + " producer and the consumer create. When not set, the SDK default applies: up to 3 retries,"
                            + " with an exponential delay from 0.8 seconds up to 1 minute, and a timeout of 1 minute per"
                            + " try. Not applied to a producerAsyncClient that you provide.")
    private AmqpRetryOptions amqpRetryOptions;
    @UriParam(label = "consumer", defaultValue = "$Default",
              description = "The consumer group that the consumer reads the events in. Each consumer group has its own"
                            + " checkpoints and partition ownership, so the consumers of one group share the partitions."
                            + " $Default is the consumer group that every event hub has.")
    private String consumerGroupName = "$Default";
    @UriParam(label = "consumer", defaultValue = "500",
              description = "The number of events that the Event Hubs client receives and queues locally for each"
                            + " partition, ahead of their processing, from 1 to 8000. Note: the consumer does not"
                            + " pass this option to its EventProcessorClient, which uses its own default of 500.")
    private int prefetchCount = 500;
    @UriParam(label = "consumer", defaultValue = "BlobCheckpointStore",
              description = "The com.azure.messaging.eventhubs.CheckpointStore in which the EventProcessorClient of the"
                            + " consumer stores the partition ownership and the checkpoints of the consumer group: the"
                            + " consumers of the group share the partitions through it, and a consumer that takes a"
                            + " partition resumes after its last checkpoint. When not set, a BlobCheckpointStore in Azure"
                            + " Blob Storage is created from blobContainerName and blobAccountName with blobAccessKey, or"
                            + " blobStorageSharedKeyCredential.")
    private CheckpointStore checkpointStore;
    @UriParam(label = "consumer",
              description = "The name of the Azure Storage account of the default BlobCheckpointStore, used as"
                            + " https://ACCOUNT.blob.core.windows.net with blobAccessKey. Not used when checkpointStore"
                            + " or blobStorageSharedKeyCredential is set.")
    private String blobAccountName;
    @UriParam(label = "consumer", security = "secret",
              description = "The access key of the Azure Storage account blobAccountName, for the default"
                            + " BlobCheckpointStore. Not used when checkpointStore or blobStorageSharedKeyCredential is"
                            + " set.")
    private String blobAccessKey;
    @UriParam(label = "consumer",
              description = "The name of the blob container in which the default BlobCheckpointStore stores the"
                            + " partition ownership and the checkpoints. The container must exist. Required when"
                            + " checkpointStore is not set.")
    private String blobContainerName;
    @UriParam(label = "consumer", security = "secret",
              description = "The com.azure.storage.common.StorageSharedKeyCredential (account name and access key) of"
                            + " the Azure Storage account of the default BlobCheckpointStore, instead of blobAccountName"
                            + " and blobAccessKey.")
    private StorageSharedKeyCredential blobStorageSharedKeyCredential;
    @UriParam(label = "consumer",
              description = "The position to start reading a partition from when the checkpoint store has no"
                            + " checkpoint for it, as a map from the partition id to a"
                            + " com.azure.messaging.eventhubs.models.EventPosition. A partition with no checkpoint and no"
                            + " entry starts at EventPosition.latest(): only the events enqueued after the consumer"
                            + " starts reading are received.")
    private Map<String, EventPosition> eventPosition = new HashMap<>();
    @UriParam(label = "consumer", defaultValue = "500",
              description = "The number of events of a partition whose exchanges completed successfully, after which"
                            + " the consumer updates the checkpoint of the partition in the checkpoint store, without"
                            + " waiting for checkpointBatchTimeout. A checkpoint never passes an event whose exchange is"
                            + " still in flight; an event whose exchange failed is not received again, and the next"
                            + " checkpoint passes it.")
    private int checkpointBatchSize = 500;
    @UriParam(label = "consumer", defaultValue = "5000",
              description = "The time in milliseconds after which the consumer updates the checkpoint of a partition"
                            + " for the events completed since the last checkpoint, when checkpointBatchSize is not"
                            + " reached first. The time starts with the first event completed after the last checkpoint.")
    private int checkpointBatchTimeout = 5000;
    @UriParam(label = "producer",
              description = "The com.azure.messaging.eventhubs.EventHubProducerAsyncClient that the producer sends the"
                            + " events with, instead of a client that it creates. The producer does not close it, and the"
                            + " credential, transport and retry options do not apply to it. Not used by the consumer.")
    @Metadata(autowired = true)
    private EventHubProducerAsyncClient producerAsyncClient;
    @UriParam(label = "producer",
              description = "The partition key of the events: Event Hubs hashes it to choose the partition, so the"
                            + " events with the same key go to the same partition. The CamelAzureEventHubsPartitionKey"
                            + " header overrides it. Use it to keep related events together; use partitionId to send to"
                            + " one partition. Sending fails when a partition key and a partition id are both set.")
    private String partitionKey;
    @UriParam(label = "producer",
              description = "The id of the partition that the events are sent to. The CamelAzureEventHubsPartitionId"
                            + " header overrides it. When neither a partition id nor a partition key is set, Event Hubs"
                            + " chooses the partition. Sending fails when a partition key and a partition id are both set.")
    private String partitionId;
    @UriParam(label = "security", enums = "AZURE_IDENTITY,CONNECTION_STRING,TOKEN_CREDENTIAL",
              defaultValue = "CONNECTION_STRING",
              description = "How to authenticate: CONNECTION_STRING with connectionString, or with sharedAccessName and"
                            + " sharedAccessKey; TOKEN_CREDENTIAL with the tokenCredential option; AZURE_IDENTITY with a"
                            + " DefaultAzureCredential, the tokenCredential option when it is set, otherwise a new one."
                            + " TOKEN_CREDENTIAL and AZURE_IDENTITY need the namespace and the event hub name of the URI"
                            + " path. When not set, it is TOKEN_CREDENTIAL (or AZURE_IDENTITY for a DefaultAzureCredential)"
                            + " when tokenCredential is set, else CONNECTION_STRING.")
    private CredentialType credentialType;

    public String getNamespace() {
        return namespace;
    }

    /**
     * The Event Hubs namespace, the first part of its host name NAMESPACE.servicebus.windows.net. The URI path is
     * ignored when connectionString or producerAsyncClient is set and tokenCredential is not.
     */
    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public String getEventHubName() {
        return eventHubName;
    }

    /**
     * The name of the event hub in the namespace. The URI path is ignored when connectionString or producerAsyncClient
     * is set and tokenCredential is not.
     */
    public void setEventHubName(String eventHubName) {
        this.eventHubName = eventHubName;
    }

    public String getSharedAccessName() {
        return sharedAccessName;
    }

    /**
     * The name of the shared access policy (SAS key name) of the namespace or the event hub. With sharedAccessKey, the
     * namespace and the event hub name of the URI path, it builds the connection string when credentialType is
     * CONNECTION_STRING and connectionString is not set.
     */
    public void setSharedAccessName(String sharedAccessName) {
        this.sharedAccessName = sharedAccessName;
    }

    public String getSharedAccessKey() {
        return sharedAccessKey;
    }

    /**
     * The primary or secondary key of the shared access policy named by sharedAccessName.
     */
    public void setSharedAccessKey(String sharedAccessKey) {
        this.sharedAccessKey = sharedAccessKey;
    }

    public String getConnectionString() {
        return connectionString;
    }

    /**
     * The connection string of the Event Hubs namespace or of the event hub, with the endpoint, the shared access key
     * name and the key. It must contain EntityPath=NAME with the name of the event hub: add it to a connection string
     * copied from the namespace. Used when credentialType is CONNECTION_STRING; it replaces the namespace and the event
     * hub name of the URI path, sharedAccessName and sharedAccessKey.
     */
    public void setConnectionString(String connectionString) {
        this.connectionString = connectionString;
    }

    public TokenCredential getTokenCredential() {
        return tokenCredential;
    }

    /**
     * The com.azure.core.credential.TokenCredential to authenticate with Microsoft Entra ID, for credentialType
     * TOKEN_CREDENTIAL or AZURE_IDENTITY, with the namespace and the event hub name of the URI path. A
     * DefaultAzureCredential built with a managed identity client id or a tenant id is used as it is.
     */
    public void setTokenCredential(TokenCredential tokenCredential) {
        this.tokenCredential = tokenCredential;
    }

    public AmqpTransportType getAmqpTransportType() {
        return amqpTransportType;
    }

    /**
     * The transport of the connection to Event Hubs: AMQP (AMQP over TCP, port 5671) or AMQP_WEB_SOCKETS (AMQP over web
     * sockets, port 443, for networks that block port 5671). Not applied to a producerAsyncClient that you provide.
     */
    public void setAmqpTransportType(AmqpTransportType amqpTransportType) {
        this.amqpTransportType = amqpTransportType;
    }

    public AmqpRetryOptions getAmqpRetryOptions() {
        return amqpRetryOptions;
    }

    /**
     * The retry policy (com.azure.core.amqp.AmqpRetryOptions) of the Event Hubs clients that the producer and the
     * consumer create. When not set, the SDK default applies: up to 3 retries, with an exponential delay from 0.8
     * seconds up to 1 minute, and a timeout of 1 minute per try. Not applied to a producerAsyncClient that you provide.
     */
    public void setAmqpRetryOptions(AmqpRetryOptions amqpRetryOptions) {
        this.amqpRetryOptions = amqpRetryOptions;
    }

    public String getConsumerGroupName() {
        return consumerGroupName;
    }

    /**
     * The consumer group that the consumer reads the events in. Each consumer group has its own checkpoints and
     * partition ownership, so the consumers of one group share the partitions. $Default is the consumer group that
     * every event hub has.
     */
    public void setConsumerGroupName(String consumerGroupName) {
        this.consumerGroupName = consumerGroupName;
    }

    public int getPrefetchCount() {
        return prefetchCount;
    }

    /**
     * The number of events that the Event Hubs client receives and queues locally for each partition, ahead of their
     * processing, from 1 to 8000. Note: the consumer does not pass this option to its EventProcessorClient, which uses
     * its own default of 500.
     */
    public void setPrefetchCount(int prefetchCount) {
        this.prefetchCount = prefetchCount;
    }

    public EventHubProducerAsyncClient getProducerAsyncClient() {
        return producerAsyncClient;
    }

    /**
     * The com.azure.messaging.eventhubs.EventHubProducerAsyncClient that the producer sends the events with, instead of
     * a client that it creates. The producer does not close it, and the credential, transport and retry options do not
     * apply to it. Not used by the consumer.
     */
    public void setProducerAsyncClient(EventHubProducerAsyncClient producerAsyncClient) {
        this.producerAsyncClient = producerAsyncClient;
    }

    public String getPartitionId() {
        return partitionId;
    }

    /**
     * The id of the partition that the events are sent to. The CamelAzureEventHubsPartitionId header overrides it. When
     * neither a partition id nor a partition key is set, Event Hubs chooses the partition. Sending fails when a
     * partition key and a partition id are both set.
     */
    public void setPartitionId(String partitionId) {
        this.partitionId = partitionId;
    }

    public String getPartitionKey() {
        return partitionKey;
    }

    /**
     * The partition key of the events: Event Hubs hashes it to choose the partition, so the events with the same key go
     * to the same partition. The CamelAzureEventHubsPartitionKey header overrides it. Use it to keep related events
     * together; use partitionId to send to one partition. Sending fails when a partition key and a partition id are
     * both set.
     */
    public void setPartitionKey(String partitionKey) {
        this.partitionKey = partitionKey;
    }

    public CheckpointStore getCheckpointStore() {
        return checkpointStore;
    }

    /**
     * The com.azure.messaging.eventhubs.CheckpointStore in which the EventProcessorClient of the consumer stores the
     * partition ownership and the checkpoints of the consumer group: the consumers of the group share the partitions
     * through it, and a consumer that takes a partition resumes after its last checkpoint. When not set, a
     * BlobCheckpointStore in Azure Blob Storage is created from blobContainerName and blobAccountName with
     * blobAccessKey, or blobStorageSharedKeyCredential.
     */
    public void setCheckpointStore(CheckpointStore checkpointStore) {
        this.checkpointStore = checkpointStore;
    }

    public String getBlobAccountName() {
        return blobAccountName;
    }

    /**
     * The name of the Azure Storage account of the default BlobCheckpointStore, used as
     * https://ACCOUNT.blob.core.windows.net with blobAccessKey. Not used when checkpointStore or
     * blobStorageSharedKeyCredential is set.
     */
    public void setBlobAccountName(String blobAccountName) {
        this.blobAccountName = blobAccountName;
    }

    public String getBlobAccessKey() {
        return blobAccessKey;
    }

    /**
     * The access key of the Azure Storage account blobAccountName, for the default BlobCheckpointStore. Not used when
     * checkpointStore or blobStorageSharedKeyCredential is set.
     */
    public void setBlobAccessKey(String blobAccessKey) {
        this.blobAccessKey = blobAccessKey;
    }

    public String getBlobContainerName() {
        return blobContainerName;
    }

    /**
     * The name of the blob container in which the default BlobCheckpointStore stores the partition ownership and the
     * checkpoints. The container must exist. Required when checkpointStore is not set.
     */
    public void setBlobContainerName(String blobContainerName) {
        this.blobContainerName = blobContainerName;
    }

    public StorageSharedKeyCredential getBlobStorageSharedKeyCredential() {
        return blobStorageSharedKeyCredential;
    }

    /**
     * The com.azure.storage.common.StorageSharedKeyCredential (account name and access key) of the Azure Storage
     * account of the default BlobCheckpointStore, instead of blobAccountName and blobAccessKey.
     */
    public void setBlobStorageSharedKeyCredential(StorageSharedKeyCredential blobStorageSharedKeyCredential) {
        this.blobStorageSharedKeyCredential = blobStorageSharedKeyCredential;
    }

    public Map<String, EventPosition> getEventPosition() {
        return eventPosition;
    }

    /**
     * The position to start reading a partition from when the checkpoint store has no checkpoint for it, as a map from
     * the partition id to a com.azure.messaging.eventhubs.models.EventPosition. A partition with no checkpoint and no
     * entry starts at EventPosition.latest(): only the events enqueued after the consumer starts reading are received.
     */
    public void setEventPosition(Map<String, EventPosition> eventPosition) {
        this.eventPosition = eventPosition;
    }

    public int getCheckpointBatchSize() {
        return checkpointBatchSize;
    }

    /**
     * The number of events of a partition whose exchanges completed successfully, after which the consumer updates the
     * checkpoint of the partition in the checkpoint store, without waiting for checkpointBatchTimeout. A checkpoint
     * never passes an event whose exchange is still in flight; an event whose exchange failed is not received again,
     * and the next checkpoint passes it.
     */
    public void setCheckpointBatchSize(int checkpointBatchSize) {
        this.checkpointBatchSize = checkpointBatchSize;
    }

    public int getCheckpointBatchTimeout() {
        return checkpointBatchTimeout;
    }

    /**
     * The time in milliseconds after which the consumer updates the checkpoint of a partition for the events completed
     * since the last checkpoint, when checkpointBatchSize is not reached first. The time starts with the first event
     * completed after the last checkpoint.
     */
    public void setCheckpointBatchTimeout(int checkpointBatchTimeout) {
        this.checkpointBatchTimeout = checkpointBatchTimeout;
    }

    public CredentialType getCredentialType() {
        return credentialType;
    }

    /**
     * How to authenticate: CONNECTION_STRING with connectionString, or with sharedAccessName and sharedAccessKey;
     * TOKEN_CREDENTIAL with the tokenCredential option; AZURE_IDENTITY with a DefaultAzureCredential, the
     * tokenCredential option when it is set, otherwise a new one. TOKEN_CREDENTIAL and AZURE_IDENTITY need the
     * namespace and the event hub name of the URI path. When not set, it is TOKEN_CREDENTIAL (or AZURE_IDENTITY for a
     * DefaultAzureCredential) when tokenCredential is set, else CONNECTION_STRING.
     */
    public void setCredentialType(CredentialType credentialType) {
        this.credentialType = credentialType;
    }

    public EventHubsConfiguration copy() {
        try {
            return (EventHubsConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
