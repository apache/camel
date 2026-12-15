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

import org.apache.camel.Exchange;
import org.apache.camel.component.salesforce.api.SalesforceReportResultsToListConverter;
import org.apache.camel.spi.Metadata;

public final class SalesforceConstants {

    // Streaming headers
    /**
     * Replay id of the received Streaming API event. Give it as replayId, or in initialReplayIdMap, to receive the
     * events after it.
     */
    @Metadata(label = "consumer",
              description = "Replay id of the received Streaming API event. Give it as replayId, or in initialReplayIdMap,"
                            + " to receive the events after it.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_REPLAY_ID = "CamelSalesforceReplayId";
    /**
     * Universally unique id (EventUuid) of the received Streaming API event, when the event has one.
     */
    @Metadata(label = "consumer",
              description = "Universally unique id (EventUuid) of the received Streaming API event, when the event has one.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_EVENT_UUID = "CamelSalesforceEventUuid";
    /**
     * Id of the schema of the received change event, from the schema field of the Streaming API message.
     */
    @Metadata(label = "consumer",
              description = "Id of the schema of the received change event, from the schema field of the Streaming API"
                            + " message.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_EVENT_SCHEMA = "CamelSalesforceChangeEventSchema";
    /**
     * For change and platform events, the last segment of the configured topic name, such as AccountChangeEvent. For
     * PushTopic messages, the Salesforce event type of the notification, such as created.
     */
    @Metadata(label = "consumer",
              description = "For change and platform events, the last segment of the configured topic name, such as"
                            + " AccountChangeEvent. For PushTopic messages, the Salesforce event type of the"
                            + " notification, such as created.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_EVENT_TYPE = "CamelSalesforceEventType";
    /**
     * Time of the Salesforce transaction that produced the change event, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "Time of the Salesforce transaction that produced the change event, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_TIMESTAMP = "CamelSalesforceCommitTimestamp";
    /**
     * Id of the Salesforce user whose transaction produced the change event, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "Id of the Salesforce user whose transaction produced the change event, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_USER = "CamelSalesforceCommitUser";
    /**
     * System change number of the Salesforce transaction that produced the change event, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "System change number of the Salesforce transaction that produced the change event, from"
                            + " the ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_COMMIT_NUMBER = "CamelSalesforceCommitNumber";
    /**
     * Ids of the records affected by the change event, from the ChangeEventHeader. Holds more than one id when a single
     * transaction changed several records.
     */
    @Metadata(label = "consumer",
              description = "Ids of the records affected by the change event, from the ChangeEventHeader. Holds more"
                            + " than one id when a single transaction changed several records.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_RECORD_IDS = "CamelSalesforceRecordIds";
    /**
     * Kind of change carried by the change event, from the ChangeEventHeader, for example CREATE or UPDATE.
     */
    @Metadata(label = "consumer",
              description = "Kind of change carried by the change event, from the ChangeEventHeader, for example"
                            + " CREATE or UPDATE.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_TYPE = "CamelSalesforceChangeType";
    /**
     * Identifies the Salesforce API and client that made the change, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "Identifies the Salesforce API and client that made the change, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_CHANGE_ORIGIN = "CamelSalesforceChangeOrigin";
    /**
     * Key shared by every change event produced by the same Salesforce transaction, from the ChangeEventHeader. Use it
     * to group events that belong to one transaction.
     */
    @Metadata(label = "consumer",
              description = "Key shared by every change event produced by the same Salesforce transaction, from the"
                            + " ChangeEventHeader. Use it to group events that belong to one transaction.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_TRANSACTION_KEY = "CamelSalesforceTransactionKey";
    /**
     * Position of this change event within its Salesforce transaction, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "Position of this change event within its Salesforce transaction, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_SEQUENCE_NUMBER = "CamelSalesforceSequenceNumber";
    /**
     * True when this change event is the last one of its Salesforce transaction, from the ChangeEventHeader. Use it
     * together with CamelSalesforceTransactionKey to detect the end of a transaction.
     */
    @Metadata(label = "consumer",
              description = "True when this change event is the last one of its Salesforce transaction, from the"
                            + " ChangeEventHeader. Use it together with CamelSalesforceTransactionKey to detect the"
                            + " end of a transaction.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_IS_TRANSACTION_END = "CamelSalesforceIsTransactionEnd";
    /**
     * Name of the Salesforce object the change event applies to, such as Account, from the ChangeEventHeader.
     */
    @Metadata(label = "consumer",
              description = "Name of the Salesforce object the change event applies to, such as Account, from the"
                            + " ChangeEventHeader.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_ENTITY_NAME = "CamelSalesforceEntityName";
    /**
     * Id of the schema of the received platform event, from the schema field of the Streaming API message.
     */
    @Metadata(label = "consumer",
              description = "Id of the schema of the received platform event, from the schema field of the Streaming API"
                            + " message.",
              javaType = "Object")
    public static final String HEADER_SALESFORCE_PLATFORM_EVENT_SCHEMA = "CamelSalesforcePlatformEventSchema";
    /**
     * Creation time of the event. Platform events supply a ZonedDateTime taken from the event payload, while PushTopic
     * notifications supply the raw createdDate value as a String.
     */
    @Metadata(label = "consumer",
              description = "Creation time of the event. Platform events supply a ZonedDateTime taken from the event"
                            + " payload, while PushTopic notifications supply the raw createdDate value as a String.",
              javaType = "java.time.ZonedDateTime")
    public static final String HEADER_SALESFORCE_CREATED_DATE = "CamelSalesforceCreatedDate";
    /**
     * Name of the PushTopic the message was received from. Set for PushTopic messages only.
     */
    @Metadata(label = "consumer",
              description = "Name of the PushTopic the message was received from. Set for PushTopic messages only.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_TOPIC_NAME = "CamelSalesforceTopicName";
    /**
     * Streaming API channel the message was received on, such as /topic/MyTopic or /data/AccountChangeEvent.
     */
    @Metadata(label = "consumer",
              description = "Streaming API channel the message was received on, such as /topic/MyTopic or"
                            + " /data/AccountChangeEvent.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_CHANNEL = "CamelSalesforceChannel";
    /**
     * Client id of the Streaming API subscription that received the message. Set only when the server supplies one.
     */
    @Metadata(label = "consumer",
              description = "Client id of the Streaming API subscription that received the message. Set only when the"
                            + " server supplies one.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_CLIENT_ID = "CamelSalesforceClientId";

    // Pub/Sub API headers
    /**
     * Replay id of the received Pub/Sub API event, base64-encoded. Give it as pubSubReplayId, with replayPreset CUSTOM,
     * to receive the events after it.
     */
    @Metadata(label = "consumer",
              description = "Replay id of the received Pub/Sub API event, base64-encoded. Give it as pubSubReplayId, with"
                            + " replayPreset CUSTOM, to receive the events after it.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_REPLAY_ID = "CamelSalesforcePubSubReplayId";
    /**
     * Id of the received Pub/Sub API event.
     */
    @Metadata(label = "consumer", description = "Id of the received Pub/Sub API event.", javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_EVENT_ID = "CamelSalesforcePubSubEventId";
    /**
     * Id of the Pub/Sub API call that delivered the event, which Salesforce uses to trace errors.
     */
    @Metadata(label = "consumer",
              description = "Id of the Pub/Sub API call that delivered the event, which Salesforce uses to trace errors.",
              javaType = "String")
    public static final String HEADER_SALESFORCE_PUBSUB_RPC_ID = "CamelSalesforcePubSubRpcId";

    /**
     * Total number of records that match the SOQL query, set by query and queryAll when streamQueryResult is true.
     */
    @Metadata(label = "producer",
              description = "Total number of records that match the SOQL query, set by query and queryAll when"
                            + " streamQueryResult is true.",
              javaType = "int")
    public static final String HEADER_SALESFORCE_QUERY_RESULT_TOTAL_SIZE = "CamelSalesforceQueryResultTotalSize";

    // operation parameters that the producer takes from a header before the endpoint option
    /**
     * Name of the SObject, such as Account, for the SObject and SObject Collections operations, instead of the
     * sObjectName option. It also selects the DTO class of that name to unmarshal the response to. getBasicInfo and
     * getDescription take the body when neither is set.
     */
    @Metadata(label = "producer",
              description = "Name of the SObject, such as Account, for the SObject and SObject Collections operations,"
                            + " instead of the sObjectName option. It also selects the DTO class of that name to"
                            + " unmarshal the response to. getBasicInfo and getDescription take the body when neither is"
                            + " set.",
              javaType = "String")
    public static final String SOBJECT_NAME = SalesforceEndpointConfig.SOBJECT_NAME;
    /**
     * Id of the record for getSObject, updateSObject, deleteSObject and getBlobField, instead of the sObjectId option.
     * Not used when the body is a DTO, whose Id field is used; when neither is set, the body is the id.
     */
    @Metadata(label = "producer",
              description = "Id of the record for getSObject, updateSObject, deleteSObject and getBlobField, instead of"
                            + " the sObjectId option. Not used when the body is a DTO, whose Id field is used; when"
                            + " neither is set, the body is the id.",
              javaType = "String")
    public static final String SOBJECT_ID = SalesforceEndpointConfig.SOBJECT_ID;
    /**
     * Ids of the records for compositeRetrieveSObjectCollections, which requires it, and
     * compositeDeleteSObjectCollections, which takes the body when it is not set. A List of String or a comma-separated
     * String.
     */
    @Metadata(label = "producer",
              description = "Ids of the records for compositeRetrieveSObjectCollections, which requires it, and"
                            + " compositeDeleteSObjectCollections, which takes the body when it is not set. A List of"
                            + " String or a comma-separated String.",
              javaType = "List<String> or String")
    public static final String SOBJECT_IDS = SalesforceEndpointConfig.SOBJECT_IDS;
    /**
     * Fields to return, for getSObject and compositeRetrieveSObjectCollections, instead of the sObjectFields option. A
     * comma-separated String, or a List of String for compositeRetrieveSObjectCollections.
     */
    @Metadata(label = "producer",
              description = "Fields to return, for getSObject and compositeRetrieveSObjectCollections, instead of the"
                            + " sObjectFields option. A comma-separated String, or a List of String for"
                            + " compositeRetrieveSObjectCollections.",
              javaType = "String")
    public static final String SOBJECT_FIELDS = SalesforceEndpointConfig.SOBJECT_FIELDS;
    /**
     * Name of the external ID field that identifies the record, for getSObjectWithId, upsertSObject,
     * deleteSObjectWithId and compositeUpsertSObjectCollections, instead of the sObjectIdName option.
     */
    @Metadata(label = "producer",
              description = "Name of the external ID field that identifies the record, for getSObjectWithId,"
                            + " upsertSObject, deleteSObjectWithId and compositeUpsertSObjectCollections, instead of the"
                            + " sObjectIdName option.",
              javaType = "String")
    public static final String SOBJECT_EXT_ID_NAME = SalesforceEndpointConfig.SOBJECT_EXT_ID_NAME;
    /**
     * Value of the external ID field that identifies the record, for getSObjectWithId, upsertSObject and
     * deleteSObjectWithId, instead of the sObjectIdValue option. Not used when the body is a DTO, whose field value is
     * used.
     */
    @Metadata(label = "producer",
              description = "Value of the external ID field that identifies the record, for getSObjectWithId,"
                            + " upsertSObject and deleteSObjectWithId, instead of the sObjectIdValue option. Not used"
                            + " when the body is a DTO, whose field value is used.",
              javaType = "String")
    public static final String SOBJECT_EXT_ID_VALUE = SalesforceEndpointConfig.SOBJECT_EXT_ID_VALUE;
    /**
     * Name of the blob field that getBlobField downloads, such as Body of an Attachment, instead of the
     * sObjectBlobFieldName option.
     */
    @Metadata(label = "producer",
              description = "Name of the blob field that getBlobField downloads, such as Body of an Attachment, instead"
                            + " of the sObjectBlobFieldName option.",
              javaType = "String")
    public static final String SOBJECT_BLOB_FIELD_NAME = SalesforceEndpointConfig.SOBJECT_BLOB_FIELD_NAME;
    /**
     * Fully qualified name of the DTO class to unmarshal the response to, instead of the sObjectClass option.
     */
    @Metadata(label = "producer",
              description = "Fully qualified name of the DTO class to unmarshal the response to, instead of the"
                            + " sObjectClass option.",
              javaType = "String")
    public static final String SOBJECT_CLASS = SalesforceEndpointConfig.SOBJECT_CLASS;
    /**
     * SOQL query for query, queryAll and the Bulk API v1 createBatchQuery, or the nextRecordsUrl of the previous result
     * for queryMore, instead of the sObjectQuery option. When neither is set, the body is used.
     */
    @Metadata(label = "producer",
              description = "SOQL query for query, queryAll and the Bulk API v1 createBatchQuery, or the"
                            + " nextRecordsUrl of the previous result for queryMore, instead of the sObjectQuery option."
                            + " When neither is set, the body is used.",
              javaType = "String")
    public static final String SOBJECT_QUERY = SalesforceEndpointConfig.SOBJECT_QUERY;
    /**
     * Whether query and queryAll give an Iterator over all the matching records instead of one page of results, instead
     * of the streamQueryResult option.
     */
    @Metadata(label = "producer",
              description = "Whether query and queryAll give an Iterator over all the matching records instead of one"
                            + " page of results, instead of the streamQueryResult option.",
              javaType = "Boolean")
    public static final String STREAM_QUERY_RESULT = SalesforceEndpointConfig.STREAM_QUERY_RESULT;
    /**
     * SOSL search for the search operation, instead of the sObjectSearch option. When neither is set, the body is used.
     */
    @Metadata(label = "producer",
              description = "SOSL search for the search operation, instead of the sObjectSearch option. When neither is"
                            + " set, the body is used.",
              javaType = "String")
    public static final String SOBJECT_SEARCH = SalesforceEndpointConfig.SOBJECT_SEARCH;
    /**
     * HTTP method of the apexCall operation, such as GET or POST, instead of the apexMethod option. GET when neither is
     * set.
     */
    @Metadata(label = "producer",
              description = "HTTP method of the apexCall operation, such as GET or POST, instead of the apexMethod option."
                            + " GET when neither is set.",
              javaType = "String")
    public static final String APEX_METHOD = SalesforceEndpointConfig.APEX_METHOD;
    /**
     * Path of the Apex REST resource for apexCall, appended to /services/apexrest/, instead of the apexUrl option.
     * Placeholders in curly braces are replaced by the URL-encoded values of the message headers of the same name.
     */
    @Metadata(label = "producer",
              description = "Path of the Apex REST resource for apexCall, appended to /services/apexrest/, instead of"
                            + " the apexUrl option. Placeholders in curly braces are replaced by the URL-encoded values of"
                            + " the message headers of the same name.",
              javaType = "String")
    public static final String APEX_URL = SalesforceEndpointConfig.APEX_URL;
    /**
     * The prefix of the headers that add or override a query parameter of the apexCall operation: the header
     * CamelSalesforceApexQueryParam.name holds the parameter name.
     */
    @Metadata(label = "producer",
              description = "The prefix of the headers that add or override a query parameter of the apexCall"
                            + " operation: the header CamelSalesforceApexQueryParam.name holds the parameter name.",
              javaType = "Object")
    public static final String APEX_QUERY_PARAM_PREFIX = SalesforceEndpointConfig.APEX_QUERY_PARAM_PREFIX;
    /**
     * HTTP method of the composite operation when rawPayload is true, such as GET, instead of the compositeMethod
     * option. POST when neither is set.
     */
    @Metadata(label = "producer",
              description = "HTTP method of the composite operation when rawPayload is true, such as GET, instead of"
                            + " the compositeMethod option. POST when neither is set.",
              javaType = "String")
    public static final String COMPOSITE_METHOD = SalesforceEndpointConfig.COMPOSITE_METHOD;
    /**
     * Maximum number of items that the recent operation returns, instead of the limit option. When neither is set, the
     * body is used if it converts to an Integer.
     */
    @Metadata(label = "producer",
              description = "Maximum number of items that the recent operation returns, instead of the limit option."
                            + " When neither is set, the body is used if it converts to an Integer.",
              javaType = "Integer")
    public static final String LIMIT = SalesforceEndpointConfig.LIMIT;
    /**
     * Whether the SObject Collections operations roll back the whole request when one record fails, instead of the
     * allOrNone option.
     */
    @Metadata(label = "producer",
              description = "Whether the SObject Collections operations roll back the whole request when one record"
                            + " fails, instead of the allOrNone option.",
              javaType = "Boolean")
    public static final String ALL_OR_NONE = SalesforceEndpointConfig.ALL_OR_NONE;
    /**
     * Name of the platform event or change event whose schema getEventSchema returns, instead of the eventName option.
     */
    @Metadata(label = "producer",
              description = "Name of the platform event or change event whose schema getEventSchema returns, instead of"
                            + " the eventName option.",
              javaType = "String")
    public static final String EVENT_NAME = SalesforceEndpointConfig.EVENT_NAME;
    /**
     * Id of the event schema that getEventSchema returns when no event name is set, instead of the eventSchemaId
     * option.
     */
    @Metadata(label = "producer",
              description = "Id of the event schema that getEventSchema returns when no event name is set, instead of"
                            + " the eventSchemaId option.",
              javaType = "String")
    public static final String EVENT_SCHEMA_ID = SalesforceEndpointConfig.EVENT_SCHEMA_ID;
    /**
     * Format of the schema that getEventSchema returns, EXPANDED or COMPACT, instead of the eventSchemaFormat option.
     */
    @Metadata(label = "producer",
              description = "Format of the schema that getEventSchema returns, EXPANDED or COMPACT, instead of the"
                            + " eventSchemaFormat option.",
              javaType = "org.apache.camel.component.salesforce.internal.dto.EventSchemaFormatEnum")
    public static final String EVENT_SCHEMA_FORMAT = SalesforceEndpointConfig.EVENT_SCHEMA_FORMAT;
    /**
     * The approval request of the approval operation, instead of the approval option. The headers with the approval.
     * prefix set its properties, such as approval.ContextId for contextId, and the values of an ApprovalRequest body
     * take precedence over both.
     */
    @Metadata(label = "producer",
              description = "The approval request of the approval operation, instead of the approval option. The"
                            + " headers with the approval. prefix set its properties, such as approval.ContextId for"
                            + " contextId, and the values of an ApprovalRequest body take precedence"
                            + " over both.",
              javaType = "org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequest")
    public static final String APPROVAL = SalesforceEndpointConfig.APPROVAL;
    // the prefix of the headers that set a property of the approval request, documented with the approval header
    public static final String APPROVAL_PREFIX = "approval.";
    /**
     * Content type of the batch data of the Bulk API v1 createBatch and createBatchQuery operations, such as CSV or
     * XML, instead of the contentType option.
     */
    @Metadata(label = "producer",
              description = "Content type of the batch data of the Bulk API v1 createBatch and createBatchQuery"
                            + " operations, such as CSV or XML, instead of the contentType option.",
              javaType = "String")
    public static final String CONTENT_TYPE = SalesforceEndpointConfig.CONTENT_TYPE;
    /**
     * Id of the Bulk API job to act on, for the Bulk API v1 and bulk2 operations that target an existing job, instead
     * of the jobId option. Not used when the body is a JobInfo, whose id is used.
     */
    @Metadata(label = "producer",
              description = "Id of the Bulk API job to act on, for the Bulk API v1 and bulk2 operations that target an"
                            + " existing job, instead of the jobId option. Not used when the body is a JobInfo, whose id"
                            + " is used.",
              javaType = "String")
    public static final String JOB_ID = SalesforceEndpointConfig.JOB_ID;
    /**
     * Id of a batch of a Bulk API v1 job, for getBatch, getRequest, getResults, getQueryResultIds and getQueryResult,
     * instead of the batchId option. Not used when the body is a BatchInfo, whose id is used.
     */
    @Metadata(label = "producer",
              description = "Id of a batch of a Bulk API v1 job, for getBatch, getRequest, getResults,"
                            + " getQueryResultIds and getQueryResult, instead of the batchId option. Not used when the"
                            + " body is a BatchInfo, whose id is used.",
              javaType = "String")
    public static final String BATCH_ID = SalesforceEndpointConfig.BATCH_ID;
    /**
     * Id of a result set of a Bulk API v1 query batch, for getQueryResult, instead of the resultId option.
     */
    @Metadata(label = "producer",
              description = "Id of a result set of a Bulk API v1 query batch, for getQueryResult, instead of the resultId"
                            + " option.",
              javaType = "String")
    public static final String RESULT_ID = SalesforceEndpointConfig.RESULT_ID;
    /**
     * Query locator of the next page of jobs for bulk2GetAllJobs and bulk2GetAllQueryJobs, instead of the queryLocator
     * option.
     */
    @Metadata(label = "producer",
              description = "Query locator of the next page of jobs for bulk2GetAllJobs and bulk2GetAllQueryJobs,"
                            + " instead of the queryLocator option.",
              javaType = "String")
    public static final String QUERY_LOCATOR = SalesforceEndpointConfig.QUERY_LOCATOR;
    /**
     * Locator of the next set of results of bulk2GetQueryJobResults, from the Sforce-Locator header of the previous
     * response, instead of the locator option.
     */
    @Metadata(label = "producer",
              description = "Locator of the next set of results of bulk2GetQueryJobResults, from the Sforce-Locator"
                            + " header of the previous response, instead of the locator option.",
              javaType = "String")
    public static final String LOCATOR = SalesforceEndpointConfig.LOCATOR;
    /**
     * Maximum number of records per set of results that bulk2GetQueryJobResults returns, instead of the maxRecords
     * option.
     */
    @Metadata(label = "producer",
              description = "Maximum number of records per set of results that bulk2GetQueryJobResults returns, instead"
                            + " of the maxRecords option.",
              javaType = "Integer")
    public static final String MAX_RECORDS = SalesforceEndpointConfig.MAX_RECORDS;
    /**
     * Whether the Bulk API v1 operations send the Sforce-Enable-PKChunking header, so that Salesforce splits a bulk
     * query job on the record ids into several batches.
     */
    @Metadata(label = "producer",
              description = "Whether the Bulk API v1 operations send the Sforce-Enable-PKChunking header, so that"
                            + " Salesforce splits a bulk query job on the record ids into several batches.",
              javaType = "Boolean")
    public static final String PK_CHUNKING = SalesforceEndpointConfig.PK_CHUNKING;
    /**
     * Number of records per chunk when CamelSalesforcePkChunking is true, sent as chunkSize in the
     * Sforce-Enable-PKChunking header.
     */
    @Metadata(label = "producer",
              description = "Number of records per chunk when CamelSalesforcePkChunking is true, sent as chunkSize in the"
                            + " Sforce-Enable-PKChunking header.",
              javaType = "Integer")
    public static final String PK_CHUNKING_CHUNK_SIZE = SalesforceEndpointConfig.PK_CHUNKING_CHUNK_SIZE;
    /**
     * Parent object for PK chunking of a query on a sharing object when CamelSalesforcePkChunking is true, sent as
     * parent in the Sforce-Enable-PKChunking header.
     */
    @Metadata(label = "producer",
              description = "Parent object for PK chunking of a query on a sharing object when CamelSalesforcePkChunking"
                            + " is true, sent as parent in the Sforce-Enable-PKChunking header.",
              javaType = "String")
    public static final String PK_CHUNKING_PARENT = SalesforceEndpointConfig.PK_CHUNKING_PARENT;
    /**
     * Record id to use as the lower boundary of the first chunk when CamelSalesforcePkChunking is true, sent as
     * startRow in the Sforce-Enable-PKChunking header.
     */
    @Metadata(label = "producer",
              description = "Record id to use as the lower boundary of the first chunk when CamelSalesforcePkChunking is"
                            + " true, sent as startRow in the Sforce-Enable-PKChunking header.",
              javaType = "String")
    public static final String PK_CHUNKING_START_ROW = SalesforceEndpointConfig.PK_CHUNKING_START_ROW;
    /**
     * Id of the report for the Analytics API operations, instead of the reportId option. When neither is set, the body
     * is used, or the id of a ReportMetadata body for the execute operations.
     */
    @Metadata(label = "producer",
              description = "Id of the report for the Analytics API operations, instead of the reportId option. When"
                            + " neither is set, the body is used, or the id of a ReportMetadata body for the execute"
                            + " operations.",
              javaType = "String")
    public static final String REPORT_ID = SalesforceEndpointConfig.REPORT_ID;
    /**
     * Whether executeSyncReport and executeAsyncReport return the detail rows of the report, instead of the
     * includeDetails option. The converter of report results to a List of rows also reads it: false leaves out the
     * detail rows (true by default).
     */
    @Metadata(label = "producer",
              description = "Whether executeSyncReport and executeAsyncReport return the detail rows of the report,"
                            + " instead of the includeDetails option. The converter of report results to a List of rows"
                            + " also reads it: false leaves out the detail rows (true by default).",
              javaType = "Boolean")
    public static final String INCLUDE_DETAILS = SalesforceEndpointConfig.INCLUDE_DETAILS;
    /**
     * Report metadata, such as filters, to run executeSyncReport or executeAsyncReport with, instead of the
     * reportMetadata option. A ReportMetadata body takes precedence.
     */
    @Metadata(label = "producer",
              description = "Report metadata, such as filters, to run executeSyncReport or executeAsyncReport with,"
                            + " instead of the reportMetadata option. A ReportMetadata body takes precedence.",
              javaType = "org.apache.camel.component.salesforce.api.dto.analytics.reports.ReportMetadata")
    public static final String REPORT_METADATA = SalesforceEndpointConfig.REPORT_METADATA;
    /**
     * Id of the report instance whose results getReportResults returns, instead of the instanceId option.
     */
    @Metadata(label = "producer",
              description = "Id of the report instance whose results getReportResults returns, instead of the instanceId"
                            + " option.",
              javaType = "String")
    public static final String INSTANCE_ID = SalesforceEndpointConfig.INSTANCE_ID;
    /**
     * Whether the converter of report results to a List of rows adds the row of column labels. True when not set.
     */
    @Metadata(label = "producer",
              description = "Whether the converter of report results to a List of rows adds the"
                            + " row of column labels. True when not set.",
              javaType = "Boolean")
    public static final String INCLUDE_HEADERS = SalesforceReportResultsToListConverter.INCLUDE_HEADERS;
    /**
     * Whether the converter of report results to a List of rows adds the summary values. True when not set.
     */
    @Metadata(label = "producer",
              description = "Whether the converter of report results to a List of rows adds the"
                            + " summary values. True when not set.",
              javaType = "Boolean")
    public static final String INCLUDE_SUMMARY = SalesforceReportResultsToListConverter.INCLUDE_SUMMARY;
    /**
     * Path of the request of the raw operation, appended to the instance URL, instead of the rawPath option.
     */
    @Metadata(label = "producer",
              description = "Path of the request of the raw operation, appended to the instance URL, instead of the"
                            + " rawPath option.",
              javaType = "String")
    public static final String RAW_PATH = SalesforceEndpointConfig.RAW_PATH;
    /**
     * HTTP method of the raw operation, such as GET or POST, instead of the rawMethod option.
     */
    @Metadata(label = "producer",
              description = "HTTP method of the raw operation, such as GET or POST, instead of the rawMethod option.",
              javaType = "String")
    public static final String RAW_METHOD = SalesforceEndpointConfig.RAW_METHOD;
    /**
     * Comma-separated names of the message headers that the raw operation sends as query parameters, instead of the
     * rawQueryParameters option.
     */
    @Metadata(label = "producer",
              description = "Comma-separated names of the message headers that the raw operation sends as query"
                            + " parameters, instead of the rawQueryParameters option.",
              javaType = "String")
    public static final String RAW_QUERY_PARAMETERS = SalesforceEndpointConfig.RAW_QUERY_PARAMETERS;
    /**
     * Comma-separated names of the message headers that the raw operation sends as HTTP headers, instead of the
     * rawHttpHeaders option.
     */
    @Metadata(label = "producer",
              description = "Comma-separated names of the message headers that the raw operation sends as HTTP headers,"
                            + " instead of the rawHttpHeaders option.",
              javaType = "String")
    public static final String RAW_HTTP_HEADERS = SalesforceEndpointConfig.RAW_HTTP_HEADERS;

    // HTTP headers of the Salesforce APIs
    /**
     * The prefix of the Salesforce HTTP headers, such as Sforce-Limit-Info or Sforce-Locator. The producer sends the
     * message headers whose name starts with Sforce, in any case, as HTTP headers of the request, and copies the
     * response headers that start with Sforce to the message headers.
     */
    @Metadata(label = "producer",
              description = "The prefix of the Salesforce HTTP headers, such as Sforce-Limit-Info or Sforce-Locator."
                            + " The producer sends the message headers whose name starts with Sforce, in any case, as"
                            + " HTTP headers of the request, and copies the response headers that start with Sforce to"
                            + " the message headers.",
              javaType = "String")
    public static final String SFORCE_HEADER_PREFIX = "Sforce";
    /**
     * The prefix of other Salesforce HTTP request headers. The producer sends the message headers whose name starts
     * with x-sfdc, in any case, as HTTP headers of the request.
     */
    @Metadata(label = "producer",
              description = "The prefix of other Salesforce HTTP request headers. The producer sends the message"
                            + " headers whose name starts with x-sfdc, in any case, as HTTP headers of the request.",
              javaType = "String")
    public static final String X_SFDC_HEADER_PREFIX = "x-sfdc";
    /**
     * The HTTP status code of the response of the Salesforce API, as a String. Not set when the request got no
     * response.
     */
    @Metadata(label = "producer",
              description = "The HTTP status code of the response of the Salesforce API, as a String. Not set when the"
                            + " request got no response.",
              javaType = "String")
    public static final String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;
    /**
     * The HTTP reason phrase of the response of the Salesforce API. Not set when the request got no response.
     */
    @Metadata(label = "producer",
              description = "The HTTP reason phrase of the response of the Salesforce API. Not set when the request got"
                            + " no response.",
              javaType = "String")
    public static final String HTTP_RESPONSE_TEXT = Exchange.HTTP_RESPONSE_TEXT;

    private SalesforceConstants() {

    }
}
