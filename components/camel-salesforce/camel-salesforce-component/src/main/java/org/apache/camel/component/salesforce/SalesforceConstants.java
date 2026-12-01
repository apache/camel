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

import org.apache.camel.spi.Metadata;

public final class SalesforceConstants {

    // Streaming headers
    @Metadata(label = "consumer", description = "The replay ID of the event, which the subscribe consumer sets when the event"
                                                + " has one. Use it as replayId to subscribe after this event when the"
                                                + " component starts again.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_REPLAY_ID = "CamelSalesforceReplayId";
    @Metadata(label = "consumer", description = "The EventUuid of the event, which the subscribe consumer sets when the event"
                                                + " has one. It is the UUID that identifies a platform event message.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_EVENT_UUID = "CamelSalesforceEventUuid";
    @Metadata(label = "consumer", description = "The schema ID of the change event, which the subscribe consumer takes from"
                                                + " the schema field of the message. Use it as eventSchemaId to get the event"
                                                + " schema with getEventSchema.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_EVENT_SCHEMA = "CamelSalesforceChangeEventSchema";
    @Metadata(label = "consumer",
              description = "For change and platform events, the last segment of the configured topic name, such as"
                            + " AccountChangeEvent. For PushTopic messages, the Salesforce event type of the"
                            + " notification, such as created.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_EVENT_TYPE = "CamelSalesforceEventType";
    @Metadata(label = "consumer",
              description = "The date and time of the change, which the subscribe consumer takes from the ChangeEventHeader."
                            + " Salesforce represents it as the number of milliseconds since January 1, 1970 00:00:00 GMT.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_TIMESTAMP = "CamelSalesforceCommitTimestamp";
    @Metadata(label = "consumer",
              description = "The ID of the user that ran the change operation, which the subscribe consumer takes from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_USER = "CamelSalesforceCommitUser";
    @Metadata(label = "consumer",
              description = "System change number of the Salesforce transaction that produced the change event, from"
                            + " the ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_NUMBER = "CamelSalesforceCommitNumber";
    @Metadata(label = "consumer",
              description = "The recordIds field of the change event, which the subscribe consumer takes from the"
                            + " ChangeEventHeader. It holds several IDs when Salesforce merges the same change of several"
                            + " records into one event.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_RECORD_IDS = "CamelSalesforceRecordIds";
    @Metadata(label = "consumer",
              description = "Kind of change carried by the change event, from the ChangeEventHeader, for example"
                            + " CREATE or UPDATE.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_TYPE = "CamelSalesforceChangeType";
    @Metadata(label = "consumer",
              description = "The Salesforce API and the API client ID that initiated the change, which the subscribe consumer"
                            + " takes from the ChangeEventHeader. Salesforce populates it only for changes done by API apps"
                            + " or from Lightning Experience. Salesforce appends the API client ID only when the API call"
                            + " sets one.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_ORIGIN = "CamelSalesforceChangeOrigin";
    @Metadata(label = "consumer",
              description = "Key shared by every change event produced by the same Salesforce transaction, from the"
                            + " ChangeEventHeader. Use it to group events that belong to one transaction.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_TRANSACTION_KEY = "CamelSalesforceTransactionKey";
    @Metadata(label = "consumer",
              description = "Position of this change event within its Salesforce transaction, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_SEQUENCE_NUMBER = "CamelSalesforceSequenceNumber";
    @Metadata(label = "consumer",
              description = "True when this change event is the last one of its Salesforce transaction, from the"
                            + " ChangeEventHeader. Use it together with CamelSalesforceTransactionKey to detect the"
                            + " end of a transaction.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_IS_TRANSACTION_END = "CamelSalesforceIsTransactionEnd";
    @Metadata(label = "consumer",
              description = "Name of the Salesforce object the change event applies to, such as Account, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_ENTITY_NAME = "CamelSalesforceEntityName";
    @Metadata(label = "consumer", description = "The schema ID of the platform event, which the subscribe consumer takes from"
                                                + " the schema field of the message. Use it as eventSchemaId to get the event"
                                                + " schema with getEventSchema.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_PLATFORM_EVENT_SCHEMA = "CamelSalesforcePlatformEventSchema";
    @Metadata(label = "consumer",
              description = "Creation time of the event. Platform events supply a ZonedDateTime taken from the event"
                            + " payload, while PushTopic notifications supply the raw createdDate value as a String.",
              javaType = "java.time.ZonedDateTime")
    public static final String HEADER_SALESFORCE_CREATED_DATE = "CamelSalesforceCreatedDate";
    @Metadata(label = "consumer",
              description = "The topicName of the endpoint, such as MyTopic, which the subscribe consumer sets for PushTopic"
                            + " messages. The consumer does not set it for platform events and change events.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_TOPIC_NAME = "CamelSalesforceTopicName";
    @Metadata(label = "consumer",
              description = "Streaming API channel the message was received on, such as /topic/MyTopic or"
                            + " /data/AccountChangeEvent.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_CHANNEL = "CamelSalesforceChannel";
    @Metadata(label = "consumer",
              description = "The clientId of the Bayeux message, which the subscribe consumer sets when the message has one."
                            + " In CometD, a clientId identifies a session, not a subscription.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_CLIENT_ID = "CamelSalesforceClientId";

    // Pub/Sub API headers
    @Metadata(label = "consumer", description = "The replay ID of the event, Base64-encoded, which the pubSubSubscribe"
                                                + " consumer sets. Use it as pubSubReplayId, with replayPreset CUSTOM, to"
                                                + " subscribe again after this event.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_REPLAY_ID = "CamelSalesforcePubSubReplayId";
    @Metadata(label = "consumer", description = "The event ID, which the pubSubSubscribe consumer sets. For a platform event,"
                                                + " it is the event UUID.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_EVENT_ID = "CamelSalesforcePubSubEventId";
    @Metadata(label = "consumer", description = "The RPC ID of the FetchResponse that held the event, which the"
                                                + " pubSubSubscribe consumer sets. Salesforce Customer Support uses it to"
                                                + " troubleshoot issues with the Subscribe call.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_RPC_ID = "CamelSalesforcePubSubRpcId";

    @Metadata(label = "producer", description = "The totalSize of the query response, which the producer sets for query and"
                                                + " queryAll when streamQueryResult is true. It is the total number of"
                                                + " records that the query returns.",
              javaType = "int")
    public static final String HEADER_SALESFORCE_QUERY_RESULT_TOTAL_SIZE = "CamelSalesforceQueryResultTotalSize";

    private SalesforceConstants() {

    }
}
