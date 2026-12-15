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

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.salesforce.eventbus.protobuf.ReplayPreset;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.salesforce.api.dto.analytics.reports.ReportMetadata;
import org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequest;
import org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequest.Action;
import org.apache.camel.component.salesforce.api.dto.bulk.ContentType;
import org.apache.camel.component.salesforce.internal.PayloadFormat;
import org.apache.camel.component.salesforce.internal.dto.EventSchemaFormatEnum;
import org.apache.camel.component.salesforce.internal.dto.NotifyForFieldsEnum;
import org.apache.camel.component.salesforce.internal.dto.NotifyForOperationsEnum;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import tools.jackson.databind.ObjectMapper;

/**
 * Salesforce Endpoint configuration.
 */
@UriParams
public class SalesforceEndpointConfig implements Cloneable {

    // default API version
    public static final String DEFAULT_VERSION = "56.0";

    // general parameter
    public static final String API_VERSION = "apiVersion";

    // parameters for Rest API
    public static final String FORMAT = "format";
    public static final String RAW_PAYLOAD = "rawPayload";

    public static final String SOBJECT_NAME = "CamelSalesforceSObjectName";
    public static final String SOBJECT_ID = "CamelSalesforceSObjectId";
    public static final String SOBJECT_IDS = "CamelSalesforceSObjectIds";
    public static final String SOBJECT_FIELDS = "CamelSalesforceSObjectFields";
    public static final String SOBJECT_EXT_ID_NAME = "CamelSalesforceSObjectIdName";
    public static final String SOBJECT_EXT_ID_VALUE = "CamelSalesforceSObjectIdValue";
    public static final String SOBJECT_BLOB_FIELD_NAME = "CamelSalesforceSObjectBlobFieldName";
    public static final String SOBJECT_CLASS = "CamelSalesforceSObjectClass";
    public static final String SOBJECT_QUERY = "CamelSalesforceSObjectQuery";
    public static final String STREAM_QUERY_RESULT = "CamelSalesforceStreamQueryResult";
    public static final String SOBJECT_SEARCH = "CamelSalesforceSObjectSearch";
    public static final String APEX_METHOD = "CamelSalesforceApexMethod";
    public static final String APEX_URL = "CamelSalesforceApexUrl";
    public static final String COMPOSITE_METHOD = "CamelSalesforceCompositeMethod";
    public static final String LIMIT = "CamelSalesforceLimit";
    public static final String ALL_OR_NONE = "CamelSalesforceAllOrNone";
    public static final String EVENT_NAME = "CamelSalesforceEventName";
    public static final String EVENT_SCHEMA_ID = "CamelSalesforceEventSchemaId";
    public static final String EVENT_SCHEMA_FORMAT = "CamelSalesforceEventSchemaFormat";

    // prefix for parameters in headers
    public static final String APEX_QUERY_PARAM_PREFIX = "CamelSalesforceApexQueryParam.";

    // parameters for Bulk API
    public static final String CONTENT_TYPE = "CamelSalesforceContentType";
    public static final String JOB_ID = "CamelSalesforceJobId";
    public static final String BATCH_ID = "CamelSalesforceBatchId";
    public static final String RESULT_ID = "CamelSalesforceResultId";
    public static final String QUERY_LOCATOR = "CamelSalesforceQueryLocator";
    public static final String LOCATOR = "CamelSalesforceLocator";
    public static final String MAX_RECORDS = "CamelSalesforceMaxRecords";
    public static final String PK_CHUNKING = "CamelSalesforcePkChunking";
    public static final String PK_CHUNKING_CHUNK_SIZE = "CamelSalesforcePkChunkingChunkSize";
    public static final String PK_CHUNKING_PARENT = "CamelSalesforcePkChunkingParent";
    public static final String PK_CHUNKING_START_ROW = "CamelSalesforcePkChunkingStartRow";

    // parameters for Analytics API
    public static final String REPORT_ID = "CamelSalesforceReportId";
    public static final String INCLUDE_DETAILS = "CamelSalesforceIncludeDetails";
    public static final String REPORT_METADATA = "CamelSalesforceReportMetadata";
    public static final String INSTANCE_ID = "CamelSalesforceInstanceId";

    // parameters for Streaming API
    public static final String DEFAULT_REPLAY_ID = "defaultReplayId";
    public static final String FALL_BACK_REPLAY_ID = "fallBackReplayId";
    public static final String INITIAL_REPLAY_ID_MAP = "initialReplayIdMap";
    public static final long REPLAY_FROM_TIP = -1L;

    // parameters for Pub/Sub API
    public static final String REPLAY_PRESET = "replayPreset";
    public static final String PUB_SUB_DESERIALIZE_TYPE = "pubSubDeserializeType";
    public static final String PUB_SUB_POJO_CLASS = "pubSubPojoClass";

    // parameters for Approval API
    public static final String APPROVAL = "approval";

    // parameters for the RAW operation
    public static final String RAW_PATH = "CamelSalesforceRawPath";
    public static final String RAW_METHOD = "CamelSalesforceRawMethod";
    public static final String RAW_QUERY_PARAMETERS = "CamelSalesforceRawQueryParameters";
    public static final String RAW_HTTP_HEADERS = "CamelSalesforceRawHttpHeaders";

    // default maximum authentication retries on failed authentication or
    // expired session
    public static final int DEFAULT_MAX_AUTHENTICATION_RETRIES = 4;

    // default increment and limit for Streaming connection restart attempts
    public static final long DEFAULT_BACKOFF_INCREMENT = 1000L;
    public static final long DEFAULT_MAX_BACKOFF = 30000L;

    public static final String NOT_FOUND_BEHAVIOUR = "notFoundBehaviour";

    public static final String FALL_BACK_TO_LATEST_REPLAY_ID = "fallbackToLatestReplayId";

    // general properties
    @UriParam(defaultValue = DEFAULT_VERSION,
              description = "Salesforce API version, such as 56.0, used in the URLs of the REST, Bulk, Composite and"
                            + " Analytics API calls. The subscribe consumer needs 24.0 or newer and connects to the"
                            + " Streaming API with the version set on the component; getEventSchema needs 40.0 or newer.")
    private String apiVersion = DEFAULT_VERSION;

    // Rest API properties
    @UriParam(description = "Payload format of the raw operation, JSON or XML: it sets the Accept and Content-Type"
                            + " headers of the request, unless rawHttpHeaders gives them. The other operations ignore"
                            + " it.")
    private PayloadFormat format = PayloadFormat.JSON;
    @UriParam(description = "Whether to work with the JSON as is instead of DTOs. The REST, apexCall and composite"
                            + " operations give the response as an InputStream (composite then also sends the body as"
                            + " is), and the subscribe consumer gives the message as JSON text: the sObject of a"
                            + " PushTopic event, or the whole message of a platform or change event.")
    private boolean rawPayload;
    @UriParam(displayName = "SObject Name",
              description = "Name of the SObject, such as Account or Merchandise__c, for the SObject operations (such"
                            + " as getSObject, createSObject, upsertSObject, getBasicInfo and getDescription) and the"
                            + " SObject Collections operations. It also selects the DTO class of that name in packages"
                            + " to unmarshal the response to, and for the subscribe consumer the class of the PushTopic"
                            + " records. When not set, the simple class name of a DTO body is used. Can be set per"
                            + " message with the CamelSalesforceSObjectName header.")
    private String sObjectName;
    @UriParam(displayName = "SObject Id",
              description = "Id of the record for getSObject, updateSObject, deleteSObject and getBlobField. When the"
                            + " body is a DTO, its Id field is used instead; when neither this option nor the"
                            + " CamelSalesforceSObjectId header is set, the body is the id.")
    private String sObjectId;
    @UriParam(displayName = "SObject Fields",
              description = "Comma-separated list of the fields to return: for getSObject (all fields when not set),"
                            + " and for compositeRetrieveSObjectCollections, which requires it. Can be set per message"
                            + " with the CamelSalesforceSObjectFields header.")
    private String sObjectFields;
    @UriParam(displayName = "SObject Id Name",
              description = "Name of the external ID field that identifies the record, for getSObjectWithId,"
                            + " upsertSObject, deleteSObjectWithId and compositeUpsertSObjectCollections. Can be set"
                            + " per message with the CamelSalesforceSObjectIdName header.")
    private String sObjectIdName;
    @UriParam(displayName = "SObject Id Value",
              description = "Value of the external ID field (sObjectIdName) that identifies the record, for"
                            + " getSObjectWithId, upsertSObject and deleteSObjectWithId. When the body is a DTO, the"
                            + " value of that field in the DTO is used; otherwise this option, the"
                            + " CamelSalesforceSObjectIdValue header or, except for upsertSObject, the body.")
    private String sObjectIdValue;
    @UriParam(displayName = "SObject Blob Field Name",
              description = "Name of the blob field that getBlobField downloads, such as Body of an Attachment or"
                            + " VersionData of a ContentVersion. Can be set per message with the"
                            + " CamelSalesforceSObjectBlobFieldName header.")
    private String sObjectBlobFieldName;
    @UriParam(displayName = "SObject Class",
              description = "Fully qualified name of the DTO class to unmarshal the response to, usually generated by"
                            + " the camel-salesforce-maven-plugin; for query, queryAll and queryMore a QueryRecords"
                            + " class. Used by the SObject, query, apexCall and compositeRetrieveSObjectCollections"
                            + " operations, and by the subscribe consumer for PushTopic records. When neither this nor"
                            + " sObjectName is set, the producer looks up the class in packages by the type in the"
                            + " response. Can be set per message with the CamelSalesforceSObjectClass header.")
    private String sObjectClass;
    @UriParam(displayName = "SObject Query",
              description = "SOQL query for query, queryAll and the Bulk API v1 createBatchQuery; for queryMore, the"
                            + " nextRecordsUrl of the previous result. When neither this option nor the"
                            + " CamelSalesforceSObjectQuery header is set, the producer uses the body. For the"
                            + " subscribe consumer, the query of the PushTopic to create or update.")
    private String sObjectQuery;
    @UriParam(displayName = "Stream query result", defaultValue = "false",
              description = "Whether query and queryAll give an Iterator over all the matching records instead of"
                            + " one page of results: the following pages are fetched while iterating. Also sets the"
                            + " CamelSalesforceQueryResultTotalSize header. Can be set per message with the"
                            + " CamelSalesforceStreamQueryResult header.")
    private Boolean streamQueryResult = false;
    @UriParam(displayName = "SObject Search",
              description = "SOSL search for the search operation. When neither this option nor the"
                            + " CamelSalesforceSObjectSearch header is set, the body is used.")
    private String sObjectSearch;
    @UriParam(defaultValue = "GET",
              description = "HTTP verb used for the Apex REST invocation, such as GET, POST, PUT, PATCH or DELETE."
                            + " Applies to the apexCall operation and defaults to GET. Can be overridden per message"
                            + " with the CamelSalesforceApexMethod header.")
    private String apexMethod;
    @UriParam(displayName = "Event Name", label = "producer",
              description = "Name of the platform event or change event, such as Order_Event__e or"
                            + " AccountChangeEvent, whose schema getEventSchema returns. Can be set per message with"
                            + " the CamelSalesforceEventName header.")
    private String eventName;
    @UriParam(displayName = "Event Schema Format", label = "producer",
              description = "Format of the schema that getEventSchema returns: EXPANDED (Apache Avro, but not strict"
                            + " about the record complex type) or COMPACT (follows the Apache Avro specification of"
                            + " the record complex type). EXPANDED is sent when not set; Salesforce accepts this"
                            + " parameter from API version 43.0. Can be set per message with the"
                            + " CamelSalesforceEventSchemaFormat header.")
    private EventSchemaFormatEnum eventSchemaFormat;
    @UriParam(displayName = "Event Schema Id", label = "producer",
              description = "Id of the event schema that getEventSchema returns, used when eventName is not set. Can"
                            + " be set per message with the CamelSalesforceEventSchemaId header.")
    private String eventSchemaId;
    @UriParam(label = "producer",
              description = "HTTP method of the composite operation when rawPayload is true, for example GET;"
                            + " defaults to POST. Can be set per message with the CamelSalesforceCompositeMethod"
                            + " header.")
    private String compositeMethod;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether the SObject Collections operations (compositeCreateSObjectCollections,"
                            + " compositeUpdateSObjectCollections, compositeUpsertSObjectCollections and"
                            + " compositeDeleteSObjectCollections) roll back the whole request when one record fails."
                            + " The composite, composite-batch and composite-tree operations do not use it. Can be set"
                            + " per message with the CamelSalesforceAllOrNone header.")
    private boolean allOrNone;
    @UriParam(label = "producer",
              description = "Path of the Apex REST resource to invoke, appended to /services/apexrest/ on the instance"
                            + " URL, for example MyApexClass/. The apexCall operation needs this value, which can be"
                            + " given as this option, in the endpoint path as apexCall/MyApexClass/, or in the"
                            + " CamelSalesforceApexUrl header. Placeholders written in curly braces are resolved from"
                            + " message headers of the same name.")
    private String apexUrl;
    @UriParam(description = "Query parameters to add to the URL of the apexCall operation. The other unknown"
                            + " parameters of an apexCall endpoint URI are added too, a header named"
                            + " CamelSalesforceApexQueryParam. followed by the parameter name adds or overrides one,"
                            + " and a Map body adds its entries.")
    private Map<String, Object> apexQueryParams;

    // Bulk API properties
    @UriParam(description = "Content type of the batch data of the Bulk API v1 createBatch operation, and of"
                            + " createBatchQuery when the body is not a JobInfo: XML, CSV, ZIP_XML or ZIP_CSV (no"
                            + " Content-Type is mapped for JSON and ZIP_JSON). Can be set per message with the"
                            + " CamelSalesforceContentType header.")
    private ContentType contentType;
    @UriParam(description = "Identifies the Bulk API job to act on, for Bulk API v1 operations such as getJob,"
                            + " closeJob, abortJob, createBatch and getResults, and for the bulk2 operations that target"
                            + " an existing job. Operations that accept a JobInfo or BatchInfo message body can take the"
                            + " id from there instead.")
    private String jobId;
    @UriParam(description = "Identifies a batch within a Bulk API v1 job. Required by getBatch, getRequest,"
                            + " getResults, getQueryResultIds and getQueryResult unless a BatchInfo message body"
                            + " supplies it. Not used by Bulk API 2.0.")
    private String batchId;
    @UriParam(description = "Identifies one result set of a completed Bulk API v1 query batch, as returned by the"
                            + " getQueryResultIds operation. Used only by getQueryResult, together with jobId and"
                            + " batchId.")
    private String resultId;
    @UriParam(description = "Query locator of the next page of jobs for bulk2GetAllJobs and bulk2GetAllQueryJobs:"
                            + " the queryLocator value in the nextRecordsUrl of the previous result, when its done"
                            + " property is false. Can be set per message with the CamelSalesforceQueryLocator"
                            + " header.")
    private String queryLocator;
    @UriParam(description = "Locator of the next set of results of a Bulk API 2.0 query job for"
                            + " bulk2GetQueryJobResults, from the Sforce-Locator header of the previous response (which"
                            + " the producer copies into the message headers). Can be set per message with the"
                            + " CamelSalesforceLocator header.")
    private String locator;
    @UriParam(javaType = "java.lang.Integer",
              description = "Maximum number of records per set of results that bulk2GetQueryJobResults returns (the"
                            + " maxRecords parameter); when not set, Salesforce decides. A smaller value avoids"
                            + " timeouts with very large results; get the next set with locator. Can be set per"
                            + " message with the CamelSalesforceMaxRecords header.")
    private Integer maxRecords;
    @UriParam(defaultValue = "false",
              description = "Whether the Bulk API v1 operations send the Sforce-Enable-PKChunking header, so that"
                            + " Salesforce splits a bulk query job on the record ids into several batches. Salesforce"
                            + " acts on it when createJob creates the job. Bulk API 2.0 does PK chunking by itself."
                            + " Can be set per message with the CamelSalesforcePkChunking header.")
    private Boolean pkChunking;
    @UriParam(description = "Number of records per chunk with pkChunking, sent as chunkSize in the"
                            + " Sforce-Enable-PKChunking header. Salesforce defaults to 100,000 and allows up to"
                            + " 250,000.")
    private Integer pkChunkingChunkSize;
    @UriParam(description = "Parent object for pkChunking of a query on a sharing object, sent as parent in the"
                            + " Sforce-Enable-PKChunking header: the chunks are based on the records of the parent"
                            + " object, for example Account for AccountShare.")
    private String pkChunkingParent;
    @UriParam(description = "15-character or 18-character record id to use as the lower boundary of the first chunk"
                            + " with pkChunking, sent as startRow in the Sforce-Enable-PKChunking header, for example"
                            + " to restart a job that failed between batches.")
    private String pkChunkingStartRow;

    // Streaming API properties
    @UriParam(description = "Whether the subscribe consumer updates an existing PushTopic whose query or notifyFor*"
                            + " settings differ from those of the endpoint. When false, such a difference fails the"
                            + " start of the consumer. Only used when sObjectQuery is set.")
    private boolean updateTopic;
    @UriParam(description = "NotifyForFields of the PushTopic that the subscribe consumer creates or updates: which"
                            + " fields Salesforce evaluates to decide whether a change matches the query, ALL,"
                            + " REFERENCED, SELECT or WHERE. When not set, the Salesforce default applies.")
    private NotifyForFieldsEnum notifyForFields;
    @UriParam(description = "NotifyForOperations of the PushTopic that the subscribe consumer creates or updates: ALL,"
                            + " CREATE, EXTENDED or UPDATE. Only for API versions before 29.0; with 29.0 or newer it"
                            + " fails the start of the consumer, use the notifyForOperation options instead.")
    private NotifyForOperationsEnum notifyForOperations;
    @UriParam(description = "Whether creating a record generates a notification: the NotifyForOperationCreate field of"
                            + " the PushTopic that the subscribe consumer creates or updates. For API version 29.0 or"
                            + " newer; with an older version it fails the start of the consumer. When not set, the"
                            + " field is not sent and the Salesforce default applies.")
    private Boolean notifyForOperationCreate;
    @UriParam(description = "Whether updating a record generates a notification: the NotifyForOperationUpdate field of"
                            + " the PushTopic that the subscribe consumer creates or updates. For API version 29.0 or"
                            + " newer; with an older version it fails the start of the consumer. When not set, the"
                            + " field is not sent and the Salesforce default applies.")
    private Boolean notifyForOperationUpdate;
    @UriParam(description = "Whether deleting a record generates a notification: the NotifyForOperationDelete field of"
                            + " the PushTopic that the subscribe consumer creates or updates. For API version 29.0 or"
                            + " newer; with an older version it fails the start of the consumer. When not set, the"
                            + " field is not sent and the Salesforce default applies.")
    private Boolean notifyForOperationDelete;
    @UriParam(description = "Whether undeleting a record generates a notification: the NotifyForOperationUndelete field"
                            + " of the PushTopic that the subscribe consumer creates or updates. For API version 29.0"
                            + " or newer; with an older version it fails the start of the consumer. When not set, the"
                            + " field is not sent and the Salesforce default applies.")
    private Boolean notifyForOperationUndelete;

    // Pub/Sub API properties
    @UriParam(label = "consumer", defaultValue = "100",
              description = "Number of events the pubSubSubscribe consumer asks for in each FetchRequest"
                            + " (num_requested); after each response it asks for more, to keep this many requested."
                            + " Salesforce accepts at most 100.")
    private int pubSubBatchSize = 100;

    @UriParam(label = "consumer", defaultValue = "AVRO",
              description = "How the pubSubSubscribe consumer turns the Avro payload of an event into the message"
                            + " body. AVRO gives a SpecificRecord when a generated class named after the schema is in"
                            + " the com.sforce.eventbus package, otherwise a GenericRecord; SPECIFIC_RECORD always"
                            + " that SpecificRecord class; GENERIC_RECORD a GenericRecord; POJO an object of"
                            + " pubSubPojoClass, read with Avro reflection; JSON the event as JSON text.",
              enums = "AVRO,SPECIFIC_RECORD,GENERIC_RECORD,POJO,JSON")
    private PubSubDeserializeType pubSubDeserializeType = PubSubDeserializeType.AVRO;

    @UriParam(label = "consumer", defaultValue = "LATEST", enums = "LATEST,EARLIEST,CUSTOM",
              description = "Where the pubSubSubscribe consumer starts in the event stream: LATEST receives only new"
                            + " events, EARLIEST all the events Salesforce still retains, CUSTOM the events after"
                            + " pubSubReplayId, which it requires. After an error, the consumer subscribes again after"
                            + " the last event it received.")
    private ReplayPreset replayPreset = ReplayPreset.LATEST;

    @UriParam(label = "consumer",
              description = "Fully qualified name of the class that the pubSubSubscribe consumer reads events into,"
                            + " with Avro reflection, when pubSubDeserializeType is POJO.")
    private String pubSubPojoClass;

    // Analytics API properties
    @UriParam(description = "Id of the report for the Analytics API operations getReportDescription,"
                            + " executeSyncReport, executeAsyncReport, getReportInstances and getReportResults. When"
                            + " neither this option nor the CamelSalesforceReportId header is set, the body is used, or"
                            + " the id of a ReportMetadata body for the execute operations.")
    private String reportId;
    @UriParam(description = "Whether executeSyncReport and executeAsyncReport return the detail rows of the report as"
                            + " well as the summary (the includeDetails parameter). When not set, the parameter is not"
                            + " sent and the Salesforce default (false) applies. Can be set per message with the"
                            + " CamelSalesforceIncludeDetails header.")
    private Boolean includeDetails;
    @UriParam(description = "Report metadata, such as filters, to run executeSyncReport or executeAsyncReport with,"
                            + " instead of the saved settings of the report. A ReportMetadata body takes precedence."
                            + " Can be set per message with the CamelSalesforceReportMetadata header.")
    private ReportMetadata reportMetadata;
    @UriParam(description = "Id of the report instance whose results getReportResults returns, as returned by"
                            + " executeAsyncReport. Can be set per message with the CamelSalesforceInstanceId header.")
    private String instanceId;

    // Streaming API properties
    @UriParam(description = "Replay id the subscribe consumer starts from when neither replayId nor"
                            + " initialReplayIdMap gives one for the channel: -1 receives only new events, -2 all the"
                            + " events Salesforce still retains.",
              defaultValue = "" + REPLAY_FROM_TIP)
    private Long defaultReplayId = REPLAY_FROM_TIP;

    @UriParam(description = "Replay id the subscribe consumer subscribes again with when Salesforce rejects the replay"
                            + " id as invalid, for example because it is too old: -1 for new events only, -2 for all"
                            + " retained events.",
              defaultValue = "" + REPLAY_FROM_TIP)
    private Long fallBackReplayId = REPLAY_FROM_TIP;

    @UriParam(description = "Replay ids that the subscribe consumer starts from, per channel, keyed by topic name or"
                            + " channel name (such as /topic/MyTopic or /event/Order_Event__e). They take precedence"
                            + " over defaultReplayId, and replayId takes precedence over them.")
    private Map<String, Long> initialReplayIdMap;

    // Approval API properties
    @UriParam(label = "producer",
              description = "The approval request for the Salesforce Approval API."
                            + " Options approval.actionType, approval.comments, approval.contextActorId,"
                            + " approval.contextId, approval.nextApproverIds, approval.processDefinitionNameOrId,"
                            + " approval.skipEntryCriteria are bound as nested properties.")
    private ApprovalRequest approval;

    // RAW operation properties
    @UriParam(label = "producer",
              description = "Path of the request of the raw operation, appended to the instance URL, for example"
                            + " /services/data/v56.0/sobjects/Account/. Can be set per message with the"
                            + " CamelSalesforceRawPath header.")
    private String rawPath;
    @UriParam(label = "producer",
              description = "HTTP method of the raw operation, such as GET, POST, PATCH or DELETE. Can be set per"
                            + " message with the CamelSalesforceRawMethod header.")
    private String rawMethod;
    @UriParam(label = "producer",
              description = "Comma-separated names of the message headers that the raw operation sends as query"
                            + " parameters of the same name. The values are URL-encoded, so do not encode them. A"
                            + " missing header fails the request.")
    private String rawQueryParameters;
    @UriParam(label = "producer",
              description = "Comma-separated names of the message headers that the raw operation sends as HTTP"
                            + " headers, for example to set Accept or Content-Type.")
    private String rawHttpHeaders;

    // Salesforce Jetty9 HttpClient, set using reference
    @UriParam(description = "Custom SalesforceHttpClient (a Jetty HTTP client) to use. Set on the component, it"
                            + " replaces the client the component creates; set on an endpoint, only the Bulk, Bulk 2.0,"
                            + " Analytics, Composite and SObject Collections operations use it.")
    private SalesforceHttpClient httpClient;

    // To allow custom ObjectMapper (for registering extra datatype modules)
    @UriParam(description = "Custom Jackson ObjectMapper to marshal and unmarshal the JSON of the REST, Composite,"
                            + " SObject Collections and Bulk 2.0 operations and of the subscribe consumer, for example"
                            + " to register more modules.")
    private ObjectMapper objectMapper;

    // Streaming connection restart attempt backoff interval increment
    @UriParam(javaType = "java.time.Duration", defaultValue = "" + DEFAULT_BACKOFF_INCREMENT,
              description = "Amount, in milliseconds, by which the delay between reconnection attempts grows. For"
                            + " the subscribe consumer (Streaming API), the delay before each handshake or subscribe"
                            + " retry starts at 0; this consumer uses the value set on the component. For the"
                            + " pubSubSubscribe consumer, the delay before subscribing again after an error starts at"
                            + " this value. Login retries use it too.")
    private long backoffIncrement = DEFAULT_BACKOFF_INCREMENT;

    // Streaming connection restart attempt maximum backoff interval
    @UriParam(javaType = "java.time.Duration", defaultValue = "" + DEFAULT_MAX_BACKOFF,
              description = "Upper limit, in milliseconds, of the delay between reconnection attempts. The subscribe"
                            + " consumer (Streaming API) stops retrying the handshake or subscription once the delay"
                            + " exceeds it; this consumer uses the value set on the component. The pubSubSubscribe"
                            + " consumer keeps retrying with at most this delay. Login retries wait at most this long.")
    private long maxBackoff = DEFAULT_MAX_BACKOFF;

    @UriParam(description = "Maximum number of items that the recent operation returns (the limit parameter). Can be"
                            + " set per message with the CamelSalesforceLimit header or the body.")
    private Integer limit;

    @UriParam(defaultValue = "EXCEPTION",
              description = "What the REST operations, such as getSObject, getSObjectWithId, query and apexCall, do"
                            + " when Salesforce answers 404 Not Found: EXCEPTION fails the exchange with a"
                            + " NoSuchSObjectException, NULL sets the message body to null.")
    private NotFoundBehaviour notFoundBehaviour = NotFoundBehaviour.EXCEPTION;

    @UriParam(label = "consumer",
              description = "What the pubSubSubscribe consumer does when Salesforce rejects the replay id as corrupted."
                            + " When true, it subscribes again with the LATEST preset, so the events in between are"
                            + " skipped. When false, it passes an InvalidReplayIdException to the exception handler of"
                            + " the consumer (use bridgeErrorHandler to handle it in the route) and does not subscribe"
                            + " again.",
              defaultValue = "false")
    private boolean fallbackToLatestReplayId;

    public SalesforceEndpointConfig copy() {
        try {
            // nothing to deep copy, getApexQueryParams() is readonly, so no
            // need to deep copy
            return (SalesforceEndpointConfig) super.clone();
        } catch (CloneNotSupportedException ex) {
            throw new RuntimeCamelException(ex);
        }
    }

    public PayloadFormat getFormat() {
        return format;
    }

    /**
     * Payload format of the raw operation, JSON or XML: it sets the Accept and Content-Type headers of the request,
     * unless rawHttpHeaders gives them. The other operations ignore it.
     */
    public void setFormat(PayloadFormat format) {
        this.format = format;
    }

    public boolean isRawPayload() {
        return rawPayload;
    }

    /**
     * Whether to work with the JSON as is instead of DTOs. The REST, apexCall and composite operations give the
     * response as an InputStream (composite then also sends the body as is), and the subscribe consumer gives the
     * message as JSON text: the sObject of a PushTopic event, or the whole message of a platform or change event.
     */
    public void setRawPayload(boolean rawPayload) {
        this.rawPayload = rawPayload;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * Salesforce API version, such as 56.0, used in the URLs of the REST, Bulk, Composite and Analytics API calls. The
     * subscribe consumer needs 24.0 or newer and connects to the Streaming API with the version set on the component;
     * getEventSchema needs 40.0 or newer.
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getSObjectName() {
        return sObjectName;
    }

    /**
     * Name of the SObject, such as Account or Merchandise__c, for the SObject operations (such as getSObject,
     * createSObject, upsertSObject, getBasicInfo and getDescription) and the SObject Collections operations. It also
     * selects the DTO class of that name in packages to unmarshal the response to, and for the subscribe consumer the
     * class of the PushTopic records. When not set, the simple class name of a DTO body is used. Can be set per message
     * with the CamelSalesforceSObjectName header.
     */
    public void setSObjectName(String sObjectName) {
        this.sObjectName = sObjectName;
    }

    public String getSObjectId() {
        return sObjectId;
    }

    /**
     * Id of the record for getSObject, updateSObject, deleteSObject and getBlobField. When the body is a DTO, its Id
     * field is used instead; when neither this option nor the CamelSalesforceSObjectId header is set, the body is the
     * id.
     */
    public void setSObjectId(String sObjectId) {
        this.sObjectId = sObjectId;
    }

    public String getSObjectFields() {
        return sObjectFields;
    }

    /**
     * Comma-separated list of the fields to return: for getSObject (all fields when not set), and for
     * compositeRetrieveSObjectCollections, which requires it. Can be set per message with the
     * CamelSalesforceSObjectFields header.
     */
    public void setSObjectFields(String sObjectFields) {
        this.sObjectFields = sObjectFields;
    }

    public String getSObjectIdName() {
        return sObjectIdName;
    }

    /**
     * Name of the external ID field that identifies the record, for getSObjectWithId, upsertSObject,
     * deleteSObjectWithId and compositeUpsertSObjectCollections. Can be set per message with the
     * CamelSalesforceSObjectIdName header.
     */
    public void setSObjectIdName(String sObjectIdName) {
        this.sObjectIdName = sObjectIdName;
    }

    public String getSObjectIdValue() {
        return sObjectIdValue;
    }

    /**
     * Value of the external ID field (sObjectIdName) that identifies the record, for getSObjectWithId, upsertSObject
     * and deleteSObjectWithId. When the body is a DTO, the value of that field in the DTO is used; otherwise this
     * option, the CamelSalesforceSObjectIdValue header or, except for upsertSObject, the body.
     */
    public void setSObjectIdValue(String sObjectIdValue) {
        this.sObjectIdValue = sObjectIdValue;
    }

    public String getSObjectBlobFieldName() {
        return sObjectBlobFieldName;
    }

    /**
     * Name of the blob field that getBlobField downloads, such as Body of an Attachment or VersionData of a
     * ContentVersion. Can be set per message with the CamelSalesforceSObjectBlobFieldName header.
     */
    public void setSObjectBlobFieldName(String sObjectBlobFieldName) {
        this.sObjectBlobFieldName = sObjectBlobFieldName;
    }

    public String getSObjectClass() {
        return sObjectClass;
    }

    /**
     * Fully qualified name of the DTO class to unmarshal the response to, usually generated by the
     * camel-salesforce-maven-plugin; for query, queryAll and queryMore a QueryRecords class. Used by the SObject,
     * query, apexCall and compositeRetrieveSObjectCollections operations, and by the subscribe consumer for PushTopic
     * records. When neither this nor sObjectName is set, the producer looks up the class in packages by the type in the
     * response. Can be set per message with the CamelSalesforceSObjectClass header.
     */
    public void setSObjectClass(String sObjectClass) {
        this.sObjectClass = sObjectClass;
    }

    public String getSObjectQuery() {
        return sObjectQuery;
    }

    /**
     * SOQL query for query, queryAll and the Bulk API v1 createBatchQuery; for queryMore, the nextRecordsUrl of the
     * previous result. When neither this option nor the CamelSalesforceSObjectQuery header is set, the producer uses
     * the body. For the subscribe consumer, the query of the PushTopic to create or update.
     */
    public void setSObjectQuery(String sObjectQuery) {
        this.sObjectQuery = sObjectQuery;
    }

    public String getSObjectSearch() {
        return sObjectSearch;
    }

    public Boolean getStreamQueryResult() {
        return streamQueryResult;
    }

    /**
     * Whether query and queryAll give an Iterator over all the matching records instead of one page of results: the
     * following pages are fetched while iterating. Also sets the CamelSalesforceQueryResultTotalSize header. Can be set
     * per message with the CamelSalesforceStreamQueryResult header.
     */
    public void setStreamQueryResult(Boolean streamQueryResult) {
        this.streamQueryResult = streamQueryResult;
    }

    /**
     * SOSL search for the search operation. When neither this option nor the CamelSalesforceSObjectSearch header is
     * set, the body is used.
     */
    public void setSObjectSearch(String sObjectSearch) {
        this.sObjectSearch = sObjectSearch;
    }

    public String getApexMethod() {
        return apexMethod;
    }

    /**
     * HTTP verb used for the Apex REST invocation, such as GET, POST, PUT, PATCH or DELETE. Applies to the apexCall
     * operation and defaults to GET. Can be overridden per message with the CamelSalesforceApexMethod header.
     */
    public void setApexMethod(String apexMethod) {
        this.apexMethod = apexMethod;
    }

    public String getApexUrl() {
        return apexUrl;
    }

    /**
     * Path of the Apex REST resource to invoke, appended to /services/apexrest/ on the instance URL, for example
     * MyApexClass/. The apexCall operation needs this value, which can be given as this option, in the endpoint path as
     * apexCall/MyApexClass/, or in the CamelSalesforceApexUrl header. Placeholders written in curly braces are resolved
     * from message headers of the same name.
     */
    public void setApexUrl(String apexUrl) {
        this.apexUrl = apexUrl;
    }

    public Map<String, Object> getApexQueryParams() {
        final Map<String, Object> value = Optional.ofNullable(apexQueryParams).orElse(Collections.emptyMap());

        return Collections.unmodifiableMap(value);
    }

    /**
     * Query parameters to add to the URL of the apexCall operation. The other unknown parameters of an apexCall
     * endpoint URI are added too, a header named CamelSalesforceApexQueryParam. followed by the parameter name adds or
     * overrides one, and a Map body adds its entries.
     */
    public void setApexQueryParams(Map<String, Object> apexQueryParams) {
        this.apexQueryParams = apexQueryParams;
    }

    public String getCompositeMethod() {
        return compositeMethod;
    }

    /**
     * HTTP method of the composite operation when rawPayload is true, for example GET; defaults to POST. Can be set per
     * message with the CamelSalesforceCompositeMethod header.
     */
    public void setCompositeMethod(String compositeMethod) {
        this.compositeMethod = compositeMethod;
    }

    public boolean isAllOrNone() {
        return allOrNone;
    }

    /**
     * Whether the SObject Collections operations (compositeCreateSObjectCollections, compositeUpdateSObjectCollections,
     * compositeUpsertSObjectCollections and compositeDeleteSObjectCollections) roll back the whole request when one
     * record fails. The composite, composite-batch and composite-tree operations do not use it. Can be set per message
     * with the CamelSalesforceAllOrNone header.
     */
    public void setAllOrNone(boolean allOrNone) {
        this.allOrNone = allOrNone;
    }

    public ApprovalRequest getApproval() {
        return approval;
    }

    /**
     * The approval request for the Salesforce Approval API. Options approval.actionType, approval.comments,
     * approval.contextActorId, approval.contextId, approval.nextApproverIds, approval.processDefinitionNameOrId,
     * approval.skipEntryCriteria are bound as nested properties.
     */
    public void setApproval(final ApprovalRequest approval) {
        this.approval = approval;
    }

    public ContentType getContentType() {
        return contentType;
    }

    /**
     * Content type of the batch data of the Bulk API v1 createBatch operation, and of createBatchQuery when the body is
     * not a JobInfo: XML, CSV, ZIP_XML or ZIP_CSV (no Content-Type is mapped for JSON and ZIP_JSON). Can be set per
     * message with the CamelSalesforceContentType header.
     */
    public void setContentType(ContentType contentType) {
        this.contentType = contentType;
    }

    public String getJobId() {
        return jobId;
    }

    /**
     * Identifies the Bulk API job to act on, for Bulk API v1 operations such as getJob, closeJob, abortJob, createBatch
     * and getResults, and for the bulk2 operations that target an existing job. Operations that accept a JobInfo or
     * BatchInfo message body can take the id from there instead.
     */
    public void setJobId(String jobId) {
        this.jobId = jobId;
    }

    public String getBatchId() {
        return batchId;
    }

    /**
     * Identifies a batch within a Bulk API v1 job. Required by getBatch, getRequest, getResults, getQueryResultIds and
     * getQueryResult unless a BatchInfo message body supplies it. Not used by Bulk API 2.0.
     */
    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getResultId() {
        return resultId;
    }

    /**
     * Identifies one result set of a completed Bulk API v1 query batch, as returned by the getQueryResultIds operation.
     * Used only by getQueryResult, together with jobId and batchId.
     */
    public void setResultId(String resultId) {
        this.resultId = resultId;
    }

    public boolean isUpdateTopic() {
        return updateTopic;
    }

    public String getQueryLocator() {
        return queryLocator;
    }

    /**
     * Query locator of the next page of jobs for bulk2GetAllJobs and bulk2GetAllQueryJobs: the queryLocator value in
     * the nextRecordsUrl of the previous result, when its done property is false. Can be set per message with the
     * CamelSalesforceQueryLocator header.
     */
    public void setQueryLocator(String queryLocator) {
        this.queryLocator = queryLocator;
    }

    public String getLocator() {
        return locator;
    }

    /**
     * Locator of the next set of results of a Bulk API 2.0 query job for bulk2GetQueryJobResults, from the
     * Sforce-Locator header of the previous response (which the producer copies into the message headers). Can be set
     * per message with the CamelSalesforceLocator header.
     */
    public void setLocator(String locator) {
        this.locator = locator;
    }

    public Integer getMaxRecords() {
        return maxRecords;
    }

    /**
     * Maximum number of records per set of results that bulk2GetQueryJobResults returns (the maxRecords parameter);
     * when not set, Salesforce decides. A smaller value avoids timeouts with very large results; get the next set with
     * locator. Can be set per message with the CamelSalesforceMaxRecords header.
     */
    public void setMaxRecords(Integer maxRecords) {
        this.maxRecords = maxRecords;
    }

    public Boolean getPkChunking() {
        return pkChunking;
    }

    /**
     * Whether the Bulk API v1 operations send the Sforce-Enable-PKChunking header, so that Salesforce splits a bulk
     * query job on the record ids into several batches. Salesforce acts on it when createJob creates the job. Bulk API
     * 2.0 does PK chunking by itself. Can be set per message with the CamelSalesforcePkChunking header.
     */
    public void setPkChunking(Boolean pkChunking) {
        this.pkChunking = pkChunking;
    }

    public Integer getPkChunkingChunkSize() {
        return pkChunkingChunkSize;
    }

    /**
     * Number of records per chunk with pkChunking, sent as chunkSize in the Sforce-Enable-PKChunking header. Salesforce
     * defaults to 100,000 and allows up to 250,000.
     */
    public void setPkChunkingChunkSize(Integer pkChunkingChunkSize) {
        this.pkChunkingChunkSize = pkChunkingChunkSize;
    }

    public String getPkChunkingParent() {
        return pkChunkingParent;
    }

    /**
     * Parent object for pkChunking of a query on a sharing object, sent as parent in the Sforce-Enable-PKChunking
     * header: the chunks are based on the records of the parent object, for example Account for AccountShare.
     */
    public void setPkChunkingParent(String pkChunkingParent) {
        this.pkChunkingParent = pkChunkingParent;
    }

    public String getPkChunkingStartRow() {
        return pkChunkingStartRow;
    }

    /**
     * 15-character or 18-character record id to use as the lower boundary of the first chunk with pkChunking, sent as
     * startRow in the Sforce-Enable-PKChunking header, for example to restart a job that failed between batches.
     */
    public void setPkChunkingStartRow(String pkChunkingStartRow) {
        this.pkChunkingStartRow = pkChunkingStartRow;
    }

    /**
     * Whether the subscribe consumer updates an existing PushTopic whose query or notifyFor* settings differ from those
     * of the endpoint. When false, such a difference fails the start of the consumer. Only used when sObjectQuery is
     * set.
     */
    public void setUpdateTopic(boolean updateTopic) {
        this.updateTopic = updateTopic;
    }

    public NotifyForFieldsEnum getNotifyForFields() {
        return notifyForFields;
    }

    /**
     * NotifyForFields of the PushTopic that the subscribe consumer creates or updates: which fields Salesforce
     * evaluates to decide whether a change matches the query, ALL, REFERENCED, SELECT or WHERE. When not set, the
     * Salesforce default applies.
     */
    public void setNotifyForFields(NotifyForFieldsEnum notifyForFields) {
        this.notifyForFields = notifyForFields;
    }

    public NotifyForOperationsEnum getNotifyForOperations() {
        return notifyForOperations;
    }

    /**
     * NotifyForOperations of the PushTopic that the subscribe consumer creates or updates: ALL, CREATE, EXTENDED or
     * UPDATE. Only for API versions before 29.0; with 29.0 or newer it fails the start of the consumer, use the
     * notifyForOperation options instead.
     */
    public void setNotifyForOperations(NotifyForOperationsEnum notifyForOperations) {
        this.notifyForOperations = notifyForOperations;
    }

    public Boolean getNotifyForOperationCreate() {
        return notifyForOperationCreate;
    }

    /**
     * Whether creating a record generates a notification: the NotifyForOperationCreate field of the PushTopic that the
     * subscribe consumer creates or updates. For API version 29.0 or newer; with an older version it fails the start of
     * the consumer. When not set, the field is not sent and the Salesforce default applies.
     */
    public void setNotifyForOperationCreate(Boolean notifyForOperationCreate) {
        this.notifyForOperationCreate = notifyForOperationCreate;
    }

    public Boolean getNotifyForOperationUpdate() {
        return notifyForOperationUpdate;
    }

    /**
     * Whether updating a record generates a notification: the NotifyForOperationUpdate field of the PushTopic that the
     * subscribe consumer creates or updates. For API version 29.0 or newer; with an older version it fails the start of
     * the consumer. When not set, the field is not sent and the Salesforce default applies.
     */
    public void setNotifyForOperationUpdate(Boolean notifyForOperationUpdate) {
        this.notifyForOperationUpdate = notifyForOperationUpdate;
    }

    public Boolean getNotifyForOperationDelete() {
        return notifyForOperationDelete;
    }

    /**
     * Whether deleting a record generates a notification: the NotifyForOperationDelete field of the PushTopic that the
     * subscribe consumer creates or updates. For API version 29.0 or newer; with an older version it fails the start of
     * the consumer. When not set, the field is not sent and the Salesforce default applies.
     */
    public void setNotifyForOperationDelete(Boolean notifyForOperationDelete) {
        this.notifyForOperationDelete = notifyForOperationDelete;
    }

    public Boolean getNotifyForOperationUndelete() {
        return notifyForOperationUndelete;
    }

    /**
     * Whether undeleting a record generates a notification: the NotifyForOperationUndelete field of the PushTopic that
     * the subscribe consumer creates or updates. For API version 29.0 or newer; with an older version it fails the
     * start of the consumer. When not set, the field is not sent and the Salesforce default applies.
     */
    public void setNotifyForOperationUndelete(Boolean notifyForOperationUndelete) {
        this.notifyForOperationUndelete = notifyForOperationUndelete;
    }

    public String getReportId() {
        return reportId;
    }

    /**
     * Id of the report for the Analytics API operations getReportDescription, executeSyncReport, executeAsyncReport,
     * getReportInstances and getReportResults. When neither this option nor the CamelSalesforceReportId header is set,
     * the body is used, or the id of a ReportMetadata body for the execute operations.
     */
    public void setReportId(String reportId) {
        this.reportId = reportId;
    }

    public Boolean getIncludeDetails() {
        return includeDetails;
    }

    /**
     * Whether executeSyncReport and executeAsyncReport return the detail rows of the report as well as the summary (the
     * includeDetails parameter). When not set, the parameter is not sent and the Salesforce default (false) applies.
     * Can be set per message with the CamelSalesforceIncludeDetails header.
     */
    public void setIncludeDetails(Boolean includeDetails) {
        this.includeDetails = includeDetails;
    }

    public ReportMetadata getReportMetadata() {
        return reportMetadata;
    }

    /**
     * Report metadata, such as filters, to run executeSyncReport or executeAsyncReport with, instead of the saved
     * settings of the report. A ReportMetadata body takes precedence. Can be set per message with the
     * CamelSalesforceReportMetadata header.
     */
    public void setReportMetadata(ReportMetadata reportMetadata) {
        this.reportMetadata = reportMetadata;
    }

    public String getInstanceId() {
        return instanceId;
    }

    /**
     * Id of the report instance whose results getReportResults returns, as returned by executeAsyncReport. Can be set
     * per message with the CamelSalesforceInstanceId header.
     */
    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

    /**
     * Custom SalesforceHttpClient (a Jetty HTTP client) to use. Set on the component, it replaces the client the
     * component creates; set on an endpoint, only the Bulk, Bulk 2.0, Analytics, Composite and SObject Collections
     * operations use it.
     */
    public void setHttpClient(SalesforceHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public SalesforceHttpClient getHttpClient() {
        return httpClient;
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    public long getBackoffIncrement() {
        return backoffIncrement;
    }

    /**
     * Amount, in milliseconds, by which the delay between reconnection attempts grows. For the subscribe consumer
     * (Streaming API), the delay before each handshake or subscribe retry starts at 0; this consumer uses the value set
     * on the component. For the pubSubSubscribe consumer, the delay before subscribing again after an error starts at
     * this value. Login retries use it too.
     */
    public void setBackoffIncrement(long backoffIncrement) {
        this.backoffIncrement = backoffIncrement;
    }

    public long getMaxBackoff() {
        return maxBackoff;
    }

    /**
     * Upper limit, in milliseconds, of the delay between reconnection attempts. The subscribe consumer (Streaming API)
     * stops retrying the handshake or subscription once the delay exceeds it; this consumer uses the value set on the
     * component. The pubSubSubscribe consumer keeps retrying with at most this delay. Login retries wait at most this
     * long.
     */
    public void setMaxBackoff(long maxBackoff) {
        this.maxBackoff = maxBackoff;
    }

    /**
     * Custom Jackson ObjectMapper to marshal and unmarshal the JSON of the REST, Composite, SObject Collections and
     * Bulk 2.0 operations and of the subscribe consumer, for example to register more modules.
     */
    public void setObjectMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> toValueMap() {

        final Map<String, Object> valueMap = new HashMap<>();
        valueMap.put(FORMAT, format.toString().toLowerCase());
        valueMap.put(API_VERSION, apiVersion);

        valueMap.put(SOBJECT_NAME, sObjectName);
        valueMap.put(SOBJECT_ID, sObjectId);
        valueMap.put(SOBJECT_FIELDS, sObjectFields);
        valueMap.put(SOBJECT_EXT_ID_NAME, sObjectIdName);
        valueMap.put(SOBJECT_BLOB_FIELD_NAME, sObjectBlobFieldName);
        valueMap.put(SOBJECT_EXT_ID_VALUE, sObjectIdValue);
        valueMap.put(SOBJECT_CLASS, sObjectClass);
        valueMap.put(SOBJECT_QUERY, sObjectQuery);
        valueMap.put(STREAM_QUERY_RESULT, streamQueryResult);
        valueMap.put(SOBJECT_SEARCH, sObjectSearch);
        valueMap.put(APEX_METHOD, apexMethod);
        valueMap.put(APEX_URL, apexUrl);
        // apexQueryParams are handled explicitly in AbstractRestProcessor
        valueMap.put(COMPOSITE_METHOD, compositeMethod);
        valueMap.put(ALL_OR_NONE, allOrNone);
        valueMap.put(LIMIT, limit);
        valueMap.put(APPROVAL, approval);
        valueMap.put(EVENT_NAME, eventName);
        valueMap.put(EVENT_SCHEMA_FORMAT, eventSchemaFormat);
        valueMap.put(EVENT_SCHEMA_ID, eventSchemaId);

        // add bulk API properties
        if (contentType != null) {
            valueMap.put(CONTENT_TYPE, contentType.value());
        }
        valueMap.put(JOB_ID, jobId);
        valueMap.put(BATCH_ID, batchId);
        valueMap.put(RESULT_ID, resultId);
        valueMap.put(PK_CHUNKING, pkChunking);
        valueMap.put(PK_CHUNKING_CHUNK_SIZE, pkChunkingChunkSize);
        valueMap.put(PK_CHUNKING_PARENT, pkChunkingParent);
        valueMap.put(PK_CHUNKING_START_ROW, pkChunkingStartRow);
        if (locator != null) {
            valueMap.put(LOCATOR, locator);
        }
        if (maxRecords != null) {
            valueMap.put(MAX_RECORDS, maxRecords);
        }
        if (queryLocator != null) {
            valueMap.put(QUERY_LOCATOR, queryLocator);
        }

        // add analytics API properties
        valueMap.put(REPORT_ID, reportId);
        valueMap.put(INCLUDE_DETAILS, includeDetails);
        valueMap.put(REPORT_METADATA, reportMetadata);
        valueMap.put(INSTANCE_ID, instanceId);

        // add streaming API properties
        valueMap.put(DEFAULT_REPLAY_ID, defaultReplayId);
        valueMap.put(FALL_BACK_REPLAY_ID, fallBackReplayId);
        valueMap.put(INITIAL_REPLAY_ID_MAP, initialReplayIdMap);

        // add Pub/Sub API properties
        valueMap.put(REPLAY_PRESET, replayPreset);
        valueMap.put(PUB_SUB_DESERIALIZE_TYPE, pubSubDeserializeType);
        valueMap.put(PUB_SUB_POJO_CLASS, pubSubPojoClass);

        valueMap.put(NOT_FOUND_BEHAVIOUR, notFoundBehaviour);

        valueMap.put(RAW_PATH, rawPath);
        valueMap.put(RAW_METHOD, rawMethod);
        valueMap.put(RAW_HTTP_HEADERS, rawHttpHeaders);
        valueMap.put(RAW_QUERY_PARAMETERS, rawQueryParameters);

        valueMap.put(FALL_BACK_TO_LATEST_REPLAY_ID, fallbackToLatestReplayId);

        return Collections.unmodifiableMap(valueMap);
    }

    public Long getDefaultReplayId() {
        return defaultReplayId;
    }

    /**
     * Replay id the subscribe consumer starts from when neither replayId nor initialReplayIdMap gives one for the
     * channel: -1 receives only new events, -2 all the events Salesforce still retains.
     */
    public void setDefaultReplayId(Long defaultReplayId) {
        this.defaultReplayId = defaultReplayId;
    }

    public Map<String, Long> getInitialReplayIdMap() {
        return Optional.ofNullable(initialReplayIdMap).orElse(Collections.emptyMap());
    }

    /**
     * Replay ids that the subscribe consumer starts from, per channel, keyed by topic name or channel name (such as
     * /topic/MyTopic or /event/Order_Event__e). They take precedence over defaultReplayId, and replayId takes
     * precedence over them.
     */
    public void setInitialReplayIdMap(Map<String, Long> initialReplayIdMap) {
        this.initialReplayIdMap = initialReplayIdMap;
    }

    public Long getFallBackReplayId() {
        return fallBackReplayId;
    }

    /**
     * Replay id the subscribe consumer subscribes again with when Salesforce rejects the replay id as invalid, for
     * example because it is too old: -1 for new events only, -2 for all retained events.
     */
    public void setFallBackReplayId(Long fallBackReplayId) {
        this.fallBackReplayId = fallBackReplayId;
    }

    public ReplayPreset getReplayPreset() {
        return replayPreset;
    }

    /**
     * Where the pubSubSubscribe consumer starts in the event stream: LATEST receives only new events, EARLIEST all the
     * events Salesforce still retains, CUSTOM the events after pubSubReplayId, which it requires. After an error, the
     * consumer subscribes again after the last event it received.
     */
    public void setReplayPreset(ReplayPreset replayPreset) {
        this.replayPreset = replayPreset;
    }

    public PubSubDeserializeType getPubSubDeserializeType() {
        return pubSubDeserializeType;
    }

    /**
     * How the pubSubSubscribe consumer turns the Avro payload of an event into the message body. AVRO gives a
     * SpecificRecord when a generated class named after the schema is in the com.sforce.eventbus package, otherwise a
     * GenericRecord; SPECIFIC_RECORD always that SpecificRecord class; GENERIC_RECORD a GenericRecord; POJO an object
     * of pubSubPojoClass, read with Avro reflection; JSON the event as JSON text.
     */
    public void setPubSubDeserializeType(PubSubDeserializeType pubSubDeserializeType) {
        this.pubSubDeserializeType = pubSubDeserializeType;
    }

    public String getPubSubPojoClass() {
        return pubSubPojoClass;
    }

    /**
     * Fully qualified name of the class that the pubSubSubscribe consumer reads events into, with Avro reflection, when
     * pubSubDeserializeType is POJO.
     */
    public void setPubSubPojoClass(String pubSubPojoClass) {
        this.pubSubPojoClass = pubSubPojoClass;
    }

    public Integer getLimit() {
        return limit;
    }

    /**
     * Maximum number of items that the recent operation returns (the limit parameter). Can be set per message with the
     * CamelSalesforceLimit header or the body.
     */
    public void setLimit(final Integer limit) {
        this.limit = limit;
    }

    public Action getApprovalActionType() {
        if (approval == null) {
            return null;
        }

        return approval.getActionType();
    }

    public String getApprovalComments() {
        if (approval == null) {
            return null;
        }

        return approval.getComments();
    }

    public String getApprovalContextActorId() {
        if (approval == null) {
            return null;
        }

        return approval.getContextActorId();
    }

    public String getApprovalContextId() {
        if (approval == null) {
            return null;
        }

        return approval.getContextId();
    }

    public List<String> getApprovalNextApproverIds() {
        if (approval == null) {
            return null;
        }

        return approval.getNextApproverIds();
    }

    public String getApprovalProcessDefinitionNameOrId() {
        if (approval == null) {
            return null;
        }

        return approval.getProcessDefinitionNameOrId();
    }

    public boolean isApprovalSkipEntryCriteria() {
        if (approval == null) {
            return false;
        }

        return approval.isSkipEntryCriteria();
    }

    /**
     * Represents the kind of action to take: Submit, Approve, or Reject.
     *
     * @param actionType
     */
    public void setApprovalActionType(final Action actionType) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setActionType(actionType);
    }

    /**
     * The comment to add to the history step associated with this request.
     *
     * @param comments
     */
    public void setApprovalComments(final String comments) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setComments(comments);
    }

    /**
     * The ID of the submitter who’s requesting the approval record.
     *
     * @param contextActorId
     */
    public void setApprovalContextActorId(final String contextActorId) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setContextActorId(contextActorId);
    }

    /**
     * The ID of the item that is being acted upon.
     *
     * @param contextId
     */
    public void setApprovalContextId(final String contextId) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setContextId(contextId);
    }

    /**
     * If the process requires specification of the next approval, the ID of the user to be assigned the next request.
     *
     * @param nextApproverIds
     */
    public void setApprovalNextApproverIds(final List<String> nextApproverIds) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setNextApproverIds(nextApproverIds);
    }

    /**
     * If the process requires specification of the next approval, the ID of the user to be assigned the next request.
     *
     * @param nextApproverId
     */
    public void setApprovalNextApproverIds(String nextApproverId) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setNextApproverIds(nextApproverId);
    }

    /**
     * The developer name or ID of the process definition.
     *
     * @param processDefinitionNameOrId
     */
    public void setApprovalProcessDefinitionNameOrId(final String processDefinitionNameOrId) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setProcessDefinitionNameOrId(processDefinitionNameOrId);
    }

    /**
     * Determines whether to evaluate the entry criteria for the process (true) or not (false) if the process definition
     * name or ID isn't null. If the process definition name or ID isn't specified, this argument is ignored, and
     * standard evaluation is followed based on process order. By default, the entry criteria isn't skipped if it's not
     * set by this request.
     *
     * @param skipEntryCriteria
     */
    public void setApprovalSkipEntryCriteria(final boolean skipEntryCriteria) {
        if (approval == null) {
            approval = new ApprovalRequest();
        }

        approval.setSkipEntryCriteria(skipEntryCriteria);
    }

    public NotFoundBehaviour getNotFoundBehaviour() {
        return notFoundBehaviour;
    }

    /**
     * What the REST operations, such as getSObject, getSObjectWithId, query and apexCall, do when Salesforce answers
     * 404 Not Found: EXCEPTION fails the exchange with a NoSuchSObjectException, NULL sets the message body to null.
     */
    public void setNotFoundBehaviour(final NotFoundBehaviour notFoundBehaviour) {
        this.notFoundBehaviour = notFoundBehaviour;
    }

    public String getRawPath() {
        return rawPath;
    }

    /**
     * Path of the request of the raw operation, appended to the instance URL, for example
     * /services/data/v56.0/sobjects/Account/. Can be set per message with the CamelSalesforceRawPath header.
     */
    public void setRawPath(String rawPath) {
        this.rawPath = rawPath;
    }

    public String getRawMethod() {
        return rawMethod;
    }

    /**
     * HTTP method of the raw operation, such as GET, POST, PATCH or DELETE. Can be set per message with the
     * CamelSalesforceRawMethod header.
     */
    public void setRawMethod(String rawMethod) {
        this.rawMethod = rawMethod;
    }

    public String getRawQueryParameters() {
        return rawQueryParameters;
    }

    /**
     * Comma-separated names of the message headers that the raw operation sends as query parameters of the same name.
     * The values are URL-encoded, so do not encode them. A missing header fails the request.
     */
    public void setRawQueryParameters(String rawQueryParameters) {
        this.rawQueryParameters = rawQueryParameters;
    }

    public String getRawHttpHeaders() {
        return rawHttpHeaders;
    }

    /**
     * Comma-separated names of the message headers that the raw operation sends as HTTP headers, for example to set
     * Accept or Content-Type.
     */
    public void setRawHttpHeaders(String rawHttpHeaders) {
        this.rawHttpHeaders = rawHttpHeaders;
    }

    public int getPubSubBatchSize() {
        return pubSubBatchSize;
    }

    /**
     * Number of events the pubSubSubscribe consumer asks for in each FetchRequest (num_requested); after each response
     * it asks for more, to keep this many requested. Salesforce accepts at most 100.
     */
    public void setPubSubBatchSize(int pubSubBatchSize) {
        this.pubSubBatchSize = pubSubBatchSize;
    }

    public String getEventName() {
        return eventName;
    }

    /**
     * Name of the platform event or change event, such as Order_Event__e or AccountChangeEvent, whose schema
     * getEventSchema returns. Can be set per message with the CamelSalesforceEventName header.
     */
    public void setEventName(String eventName) {
        this.eventName = eventName;
    }

    public EventSchemaFormatEnum getEventSchemaFormat() {
        return eventSchemaFormat;
    }

    /**
     * Format of the schema that getEventSchema returns: EXPANDED (Apache Avro, but not strict about the record complex
     * type) or COMPACT (follows the Apache Avro specification of the record complex type). EXPANDED is sent when not
     * set; Salesforce accepts this parameter from API version 43.0. Can be set per message with the
     * CamelSalesforceEventSchemaFormat header.
     */
    public void setEventSchemaFormat(EventSchemaFormatEnum eventSchemaFormat) {
        this.eventSchemaFormat = eventSchemaFormat;
    }

    public String getEventSchemaId() {
        return eventSchemaId;
    }

    /**
     * Id of the event schema that getEventSchema returns, used when eventName is not set. Can be set per message with
     * the CamelSalesforceEventSchemaId header.
     */
    public void setEventSchemaId(String eventSchemaId) {
        this.eventSchemaId = eventSchemaId;
    }

    public boolean isFallbackToLatestReplayId() {
        return fallbackToLatestReplayId;
    }

    /**
     * What the pubSubSubscribe consumer does when Salesforce rejects the replay id as corrupted. When true, it
     * subscribes again with the LATEST preset, so the events in between are skipped. When false, it passes an
     * InvalidReplayIdException to the exception handler of the consumer (use bridgeErrorHandler to handle it in the
     * route) and does not subscribe again.
     */
    public void setFallbackToLatestReplayId(boolean fallbackToLatestReplayId) {
        this.fallbackToLatestReplayId = fallbackToLatestReplayId;
    }

}
