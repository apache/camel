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
    @UriParam(defaultValue = DEFAULT_VERSION)
    private String apiVersion = DEFAULT_VERSION;

    // Rest API properties
    @UriParam(description = "The format of the request and response of the raw operation, JSON or XML. The producer sets the"
                            + " Accept and Content-Type headers of the request from it, unless rawHttpHeaders gives them. If"
                            + " not set, the producer uses JSON.")
    private PayloadFormat format = PayloadFormat.JSON;
    @UriParam(description = "Whether the producer and the subscribe consumer use JSON text instead of DTOs. The producer"
                            + " returns the response as an InputStream for apexCall, composite or a REST API operation, such"
                            + " as getSObject. The Bulk API, Bulk API 2.0, Reports API, raw, pubSubPublish and the other"
                            + " composite operations do not use this option.")
    private boolean rawPayload;
    @UriParam(displayName = "SObject Name")
    private String sObjectName;
    @UriParam(displayName = "SObject Id",
              description = "The ID of the record for getSObject, updateSObject, deleteSObject and getBlobField. The Id of a"
                            + " DTO body replaces the CamelSalesforceSObjectId header, which replaces this option. When the"
                            + " header and the option are not set, the producer reads the ID from a text body.")
    private String sObjectId;
    @UriParam(displayName = "SObject Fields",
              description = "A comma-separated list of the fields that getSObject and compositeRetrieveSObjectCollections"
                            + " return. The producer requires it for compositeRetrieveSObjectCollections. The"
                            + " CamelSalesforceSObjectFields header replaces this option.")
    private String sObjectFields;
    @UriParam(displayName = "SObject Id Name",
              description = "The name of the external ID field for getSObjectWithId, upsertSObject, deleteSObjectWithId and"
                            + " compositeUpsertSObjectCollections. The CamelSalesforceSObjectIdName header replaces this"
                            + " option.")
    private String sObjectIdName;
    @UriParam(displayName = "SObject Id Value",
              description = "The value of the external ID field for getSObjectWithId, upsertSObject and deleteSObjectWithId."
                            + " The DTO field named by sObjectIdName replaces the CamelSalesforceSObjectIdValue header, which"
                            + " replaces this option. When the header and the option are not set, getSObjectWithId and"
                            + " deleteSObjectWithId read the value from a text body.")
    private String sObjectIdValue;
    @UriParam(displayName = "SObject Blob Field Name",
              description = "The name of the blob field that getBlobField gets from the record. The"
                            + " CamelSalesforceSObjectBlobFieldName header replaces this option.")
    private String sObjectBlobFieldName;
    @UriParam(displayName = "SObject Class")
    private String sObjectClass;
    @UriParam(displayName = "SObject Query",
              description = "The SOQL query for query, queryAll and createBatchQuery, or the nextRecordsUrl of the previous"
                            + " response for queryMore. For the subscribe consumer, it is the query of the PushTopic, which"
                            + " the consumer creates when it does not exist. The CamelSalesforceSObjectQuery header replaces"
                            + " it for the producer, which reads the query from a text body when neither is set.")
    private String sObjectQuery;
    @UriParam(displayName = "Stream query result", defaultValue = "false",
              description = "Whether query and queryAll return an Iterator over all records, which gets the next batch of"
                            + " results when needed. Otherwise, the body holds the first batch, and queryMore gets the next"
                            + " one. The CamelSalesforceStreamQueryResult header replaces this option.")
    private Boolean streamQueryResult = false;
    @UriParam(displayName = "SObject Search",
              description = "The SOSL search for the search operation. The CamelSalesforceSObjectSearch header replaces this"
                            + " option, and when neither is set, the producer reads the search from the body.")
    private String sObjectSearch;
    @UriParam(defaultValue = "GET",
              description = "The HTTP method of the apexCall operation, such as GET, POST, PUT, PATCH or DELETE. The"
                            + " CamelSalesforceApexMethod header replaces this option.")
    private String apexMethod;
    @UriParam(displayName = "Event Name", label = "producer",
              description = "The name of the platform event whose schema getEventSchema gets, such as Low_Ink__e. It replaces"
                            + " eventSchemaId, and the CamelSalesforceEventName header replaces this option.")
    private String eventName;
    @UriParam(displayName = "Event Schema Format", label = "producer",
              description = "The payloadFormat of the event schema that getEventSchema gets. If not set, the producer"
                            + " requests EXPANDED, which does not strictly adhere to the Avro record complex type, unlike"
                            + " COMPACT. The CamelSalesforceEventSchemaFormat header replaces this option.")
    private EventSchemaFormatEnum eventSchemaFormat;
    @UriParam(displayName = "Event Schema Id", label = "producer",
              description = "The schema ID of the event schema that getEventSchema gets when eventName is not set. The"
                            + " CamelSalesforceEventSchemaId header replaces this option.")
    private String eventSchemaId;
    @UriParam(label = "producer",
              description = "The HTTP method of the composite operation when rawPayload is true. If not set, the producer"
                            + " uses POST. The CamelSalesforceCompositeMethod header replaces this option.")
    private String compositeMethod;
    @UriParam(label = "producer", defaultValue = "false", description = "Whether Salesforce rolls back the entire request"
                                                                        + " when a record fails, for"
                                                                        + " compositeCreateSObjectCollections,"
                                                                        + " compositeUpdateSObjectCollections,"
                                                                        + " compositeUpsertSObjectCollections and"
                                                                        + " compositeDeleteSObjectCollections. The"
                                                                        + " CamelSalesforceAllOrNone header replaces this"
                                                                        + " option.")
    private boolean allOrNone;
    @UriParam(label = "producer")
    private String apexUrl;
    @UriParam(description = "The query parameters that the apexCall operation adds to the URL of the Apex REST resource. A"
                            + " header such as CamelSalesforceApexQueryParam.id replaces the parameter id of this option, and"
                            + " a Map body entry replaces both.")
    private Map<String, Object> apexQueryParams;

    // Bulk API properties
    @UriParam
    private ContentType contentType;
    @UriParam
    private String jobId;
    @UriParam
    private String batchId;
    @UriParam
    private String resultId;
    @UriParam(description = "The query locator of the next set of jobs for bulk2GetAllJobs and bulk2GetAllQueryJobs. It is"
                            + " the value of the queryLocator parameter in the nextRecordsUrl of the previous set. The"
                            + " CamelSalesforceQueryLocator header replaces this option.")
    private String queryLocator;
    @UriParam(description = "The locator of the set of results that bulk2GetQueryJobResults gets, from the Sforce-Locator"
                            + " header of the previous response. If not set, Salesforce returns the first set. The"
                            + " CamelSalesforceLocator header replaces this option.")
    private String locator;
    @UriParam(javaType = "java.lang.Integer",
              description = "The maximum number of records in each set of results that bulk2GetQueryJobResults gets. The"
                            + " CamelSalesforceMaxRecords header replaces this option.")
    private Integer maxRecords;
    @UriParam(defaultValue = "false")
    private Boolean pkChunking;
    @UriParam
    private Integer pkChunkingChunkSize;
    @UriParam
    private String pkChunkingParent;
    @UriParam
    private String pkChunkingStartRow;

    // Streaming API properties
    @UriParam(description = "Whether the subscribe consumer updates an existing PushTopic whose Query, NotifyForFields or"
                            + " NotifyForOperation fields differ from the options. If false, the consumer fails to start in"
                            + " that case. The consumer compares the fields only when sObjectQuery is set.")
    private boolean updateTopic;
    @UriParam(description = "The NotifyForFields field of the PushTopic that the subscribe consumer creates or updates: which"
                            + " fields Salesforce evaluates for a notification. If not set, Salesforce uses its default,"
                            + " Referenced, for a new PushTopic.")
    private NotifyForFieldsEnum notifyForFields;
    @UriParam(description = "The NotifyForOperations field of the PushTopic that the subscribe consumer creates or updates:"
                            + " which record events may generate a notification. Salesforce makes the field read-only from"
                            + " API version 29.0. With such an apiVersion, the consumer fails to start when this option and"
                            + " sObjectQuery are set.")
    private NotifyForOperationsEnum notifyForOperations;
    @UriParam(description = "The NotifyForOperationCreate field of the PushTopic that the subscribe consumer creates or"
                            + " updates: whether a create operation generates a notification. If not set, Salesforce uses its"
                            + " default, true, for a new PushTopic.")
    private Boolean notifyForOperationCreate;
    @UriParam(description = "The NotifyForOperationUpdate field of the PushTopic that the subscribe consumer creates or"
                            + " updates: whether an update operation generates a notification. If not set, Salesforce uses"
                            + " its default, true, for a new PushTopic.")
    private Boolean notifyForOperationUpdate;
    @UriParam(description = "The NotifyForOperationDelete field of the PushTopic that the subscribe consumer creates or"
                            + " updates: whether a delete operation generates a notification. If not set, Salesforce uses its"
                            + " default, true, for a new PushTopic.")
    private Boolean notifyForOperationDelete;
    @UriParam(description = "The NotifyForOperationUndelete field of the PushTopic that the subscribe consumer creates or"
                            + " updates: whether an undelete operation generates a notification. If not set, Salesforce uses"
                            + " its default, true, for a new PushTopic.")
    private Boolean notifyForOperationUndelete;

    // Pub/Sub API properties
    @UriParam(label = "consumer", defaultValue = "100",
              description = "The maximum number of events that the pubSubSubscribe consumer requests at a time, the"
                            + " num_requested of a FetchRequest. Salesforce counts more than 100 requested events as 100.")
    private int pubSubBatchSize = 100;

    @UriParam(label = "consumer", defaultValue = "AVRO",
              description = "The type to which the pubSubSubscribe consumer converts the Avro payload of each event. AVRO"
                            + " gives a SpecificRecord if a class in com.sforce.eventbus has the full schema name, else a"
                            + " GenericRecord. POJO gives an object of pubSubPojoClass, and JSON gives JSON text.",
              enums = "AVRO,SPECIFIC_RECORD,GENERIC_RECORD,POJO,JSON")
    private PubSubDeserializeType pubSubDeserializeType = PubSubDeserializeType.AVRO;

    @UriParam(label = "consumer", description = "The replay_preset with which the pubSubSubscribe consumer starts. LATEST"
                                                + " starts at the tip of the stream, EARLIEST at the earliest retained"
                                                + " events, and CUSTOM after pubSubReplayId.",
              defaultValue = "LATEST",
              enums = "LATEST,EARLIEST,CUSTOM")
    private ReplayPreset replayPreset = ReplayPreset.LATEST;

    @UriParam(label = "consumer", description = "The fully qualified name of the class to which the pubSubSubscribe consumer"
                                                + " converts each event when pubSubDeserializeType is POJO.")
    private String pubSubPojoClass;

    // Analytics API properties
    @UriParam(description = "The ID of the report for getReportDescription, executeSyncReport, executeAsyncReport,"
                            + " getReportInstances and getReportResults. The CamelSalesforceReportId header replaces this"
                            + " option, and for executeSyncReport and executeAsyncReport, the ID of a ReportMetadata body"
                            + " replaces both. When the header and the option are not set, the producer reads the ID from a"
                            + " text body.")
    private String reportId;
    @UriParam(description = "Whether executeSyncReport and executeAsyncReport ask for the details of the report with the"
                            + " summary data, the includeDetails parameter of Salesforce. If not set, the producer does not"
                            + " send the parameter. The CamelSalesforceIncludeDetails header replaces this option.")
    private Boolean includeDetails;
    @UriParam(description = "The report metadata, such as filters, with which executeSyncReport and executeAsyncReport run"
                            + " the report. A ReportMetadata body replaces the CamelSalesforceReportMetadata header, which"
                            + " replaces this option.")
    private ReportMetadata reportMetadata;
    @UriParam(description = "The instance ID of an asynchronous report run, whose results getReportResults gets. The"
                            + " CamelSalesforceInstanceId header replaces this option.")
    private String instanceId;

    // Streaming API properties
    @UriParam(description = "The replay ID with which the subscribe consumer first subscribes when neither replayId nor"
                            + " initialReplayIdMap gives one. With -1, Salesforce sends only new events, and with -2 also the"
                            + " stored events of the retention window.",
              defaultValue = "" + REPLAY_FROM_TIP)
    private Long defaultReplayId = REPLAY_FROM_TIP;

    @UriParam(description = "The replay ID with which the subscribe consumer subscribes again when Salesforce rejects its"
                            + " replay ID as invalid.",
              defaultValue = "" + REPLAY_FROM_TIP)
    private Long fallBackReplayId = REPLAY_FROM_TIP;

    @UriParam(description = "The replay IDs with which the subscribe consumer first subscribes, by topic or channel name,"
                            + " such as /topic/MyTopic. The replayId option replaces it, and it replaces defaultReplayId.")
    private Map<String, Long> initialReplayIdMap;

    // Approval API properties
    @UriParam(label = "producer",
              description = "The approval request for the approval operation, which calls the Process Approvals resource of"
                            + " the REST API."
                            + " Options approval.actionType, approval.comments, approval.contextActorId,"
                            + " approval.contextId, approval.nextApproverIds, approval.processDefinitionNameOrId,"
                            + " approval.skipEntryCriteria are bound as nested properties.")
    private ApprovalRequest approval;

    // RAW operation properties
    @UriParam(label = "producer",
              description = "The path that the raw operation appends to the instance URL, such as"
                            + " /services/data/v56.0/sobjects/Account/. The CamelSalesforceRawPath header replaces this"
                            + " option.")
    private String rawPath;
    @UriParam(label = "producer",
              description = "The HTTP method of the raw operation, such as GET or POST. The CamelSalesforceRawMethod header"
                            + " replaces this option.")
    private String rawMethod;
    @UriParam(label = "producer",
              description = "A comma-separated list of the names of the message headers that the raw operation sends as query"
                            + " parameters. The producer URL-encodes the header values, and fails when a header is missing."
                            + " The CamelSalesforceRawQueryParameters header replaces this option.")
    private String rawQueryParameters;
    @UriParam(label = "producer",
              description = "A comma-separated list of the names of the message headers that the raw operation sends as HTTP"
                            + " headers. The producer fails when a header is missing. The CamelSalesforceRawHttpHeaders"
                            + " header replaces this option.")
    private String rawHttpHeaders;

    // Salesforce Jetty9 HttpClient, set using reference
    @UriParam(description = "To use a custom SalesforceHttpClient, which extends the Jetty HttpClient, to connect to"
                            + " Salesforce.")
    private SalesforceHttpClient httpClient;

    // To allow custom ObjectMapper (for registering extra datatype modules)
    @UriParam
    private ObjectMapper objectMapper;

    // Streaming connection restart attempt backoff interval increment
    @UriParam(javaType = "java.time.Duration", defaultValue = "" + DEFAULT_BACKOFF_INCREMENT,
              description = "The amount by which the subscribe and pubSubSubscribe consumers increase a retry delay with each"
                            + " use, up to maxBackoff. The retries with a delay are logins and subscriptions, and for the"
                            + " subscribe consumer also CometD handshakes. The subscribe consumer uses the value of the"
                            + " component, not the value of the endpoint.")
    private long backoffIncrement = DEFAULT_BACKOFF_INCREMENT;

    // Streaming connection restart attempt maximum backoff interval
    @UriParam(javaType = "java.time.Duration", defaultValue = "" + DEFAULT_MAX_BACKOFF,
              description = "The longest delay that the subscribe and pubSubSubscribe consumers wait before a retry. When the"
                            + " next delay would be longer, the subscribe consumer stops retrying a CometD handshake or a"
                            + " subscription. The subscribe consumer uses the value of the component, not the value of the"
                            + " endpoint.")
    private long maxBackoff = DEFAULT_MAX_BACKOFF;

    @UriParam(description = "The maximum number of recently viewed items that the recent operation returns. The"
                            + " CamelSalesforceLimit header replaces this option, and when neither is set, the producer reads"
                            + " a number from the body. Without a limit, Salesforce returns at most 200 records.")
    private Integer limit;

    @UriParam(defaultValue = "EXCEPTION",
              description = "The handling of the HTTP status 404 that Salesforce returns to apexCall or a REST API operation,"
                            + " such as getSObject. EXCEPTION fails the exchange, and NULL sets the body to null. The Bulk"
                            + " API, Bulk API 2.0, Reports API, raw and all composite operations fail on a 404 with either"
                            + " value.")
    private NotFoundBehaviour notFoundBehaviour = NotFoundBehaviour.EXCEPTION;

    @UriParam(label = "consumer",
              description = "Whether the pubSubSubscribe consumer subscribes again with the LATEST replay_preset when"
                            + " Salesforce reports its replay ID as corrupted. If false, the consumer passes an"
                            + " InvalidReplayIdException to its exception handler and does not subscribe again.",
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

    public void setFormat(PayloadFormat format) {
        this.format = format;
    }

    public boolean isRawPayload() {
        return rawPayload;
    }

    public void setRawPayload(boolean rawPayload) {
        this.rawPayload = rawPayload;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * Salesforce API version.
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getSObjectName() {
        return sObjectName;
    }

    /**
     * SObject name if required or supported by API
     */
    public void setSObjectName(String sObjectName) {
        this.sObjectName = sObjectName;
    }

    public String getSObjectId() {
        return sObjectId;
    }

    public void setSObjectId(String sObjectId) {
        this.sObjectId = sObjectId;
    }

    public String getSObjectFields() {
        return sObjectFields;
    }

    public void setSObjectFields(String sObjectFields) {
        this.sObjectFields = sObjectFields;
    }

    public String getSObjectIdName() {
        return sObjectIdName;
    }

    public void setSObjectIdName(String sObjectIdName) {
        this.sObjectIdName = sObjectIdName;
    }

    public String getSObjectIdValue() {
        return sObjectIdValue;
    }

    public void setSObjectIdValue(String sObjectIdValue) {
        this.sObjectIdValue = sObjectIdValue;
    }

    public String getSObjectBlobFieldName() {
        return sObjectBlobFieldName;
    }

    public void setSObjectBlobFieldName(String sObjectBlobFieldName) {
        this.sObjectBlobFieldName = sObjectBlobFieldName;
    }

    public String getSObjectClass() {
        return sObjectClass;
    }

    /**
     * Fully qualified SObject class name, usually generated using camel-salesforce-maven-plugin
     */
    public void setSObjectClass(String sObjectClass) {
        this.sObjectClass = sObjectClass;
    }

    public String getSObjectQuery() {
        return sObjectQuery;
    }

    public void setSObjectQuery(String sObjectQuery) {
        this.sObjectQuery = sObjectQuery;
    }

    public String getSObjectSearch() {
        return sObjectSearch;
    }

    public Boolean getStreamQueryResult() {
        return streamQueryResult;
    }

    public void setStreamQueryResult(Boolean streamQueryResult) {
        this.streamQueryResult = streamQueryResult;
    }

    public void setSObjectSearch(String sObjectSearch) {
        this.sObjectSearch = sObjectSearch;
    }

    public String getApexMethod() {
        return apexMethod;
    }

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

    public void setApexQueryParams(Map<String, Object> apexQueryParams) {
        this.apexQueryParams = apexQueryParams;
    }

    public String getCompositeMethod() {
        return compositeMethod;
    }

    public void setCompositeMethod(String compositeMethod) {
        this.compositeMethod = compositeMethod;
    }

    public boolean isAllOrNone() {
        return allOrNone;
    }

    public void setAllOrNone(boolean allOrNone) {
        this.allOrNone = allOrNone;
    }

    public ApprovalRequest getApproval() {
        return approval;
    }

    /**
     * The approval request for Approval API.
     *
     * @param approval
     */
    public void setApproval(final ApprovalRequest approval) {
        this.approval = approval;
    }

    public ContentType getContentType() {
        return contentType;
    }

    /**
     * Bulk API content type, one of XML, CSV, ZIP_XML, ZIP_CSV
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

    public void setQueryLocator(String queryLocator) {
        this.queryLocator = queryLocator;
    }

    public String getLocator() {
        return locator;
    }

    public void setLocator(String locator) {
        this.locator = locator;
    }

    public Integer getMaxRecords() {
        return maxRecords;
    }

    public void setMaxRecords(Integer maxRecords) {
        this.maxRecords = maxRecords;
    }

    public Boolean getPkChunking() {
        return pkChunking;
    }

    /**
     * Use PK Chunking. Only for use in original Bulk API. Bulk 2.0 API performs PK chunking automatically, if
     * necessary.
     */
    public void setPkChunking(Boolean pkChunking) {
        this.pkChunking = pkChunking;
    }

    public Integer getPkChunkingChunkSize() {
        return pkChunkingChunkSize;
    }

    /**
     * Chunk size for use with PK Chunking. If unspecified, salesforce default is 100,000. Maximum size is 250,000.
     */
    public void setPkChunkingChunkSize(Integer pkChunkingChunkSize) {
        this.pkChunkingChunkSize = pkChunkingChunkSize;
    }

    public String getPkChunkingParent() {
        return pkChunkingParent;
    }

    /**
     * Specifies the parent object when you're enabling PK chunking for queries on sharing objects. The chunks are based
     * on the parent object's records rather than the sharing object's records. For example, when querying on
     * AccountShare, specify Account as the parent object. PK chunking is supported for sharing objects as long as the
     * parent object is supported.
     */
    public void setPkChunkingParent(String pkChunkingParent) {
        this.pkChunkingParent = pkChunkingParent;
    }

    public String getPkChunkingStartRow() {
        return pkChunkingStartRow;
    }

    /**
     * Specifies the 15-character or 18-character record ID to be used as the lower boundary for the first chunk. Use
     * this parameter to specify a starting ID when restarting a job that failed between batches.
     */
    public void setPkChunkingStartRow(String pkChunkingStartRow) {
        this.pkChunkingStartRow = pkChunkingStartRow;
    }

    public void setUpdateTopic(boolean updateTopic) {
        this.updateTopic = updateTopic;
    }

    public NotifyForFieldsEnum getNotifyForFields() {
        return notifyForFields;
    }

    public void setNotifyForFields(NotifyForFieldsEnum notifyForFields) {
        this.notifyForFields = notifyForFields;
    }

    public NotifyForOperationsEnum getNotifyForOperations() {
        return notifyForOperations;
    }

    public void setNotifyForOperations(NotifyForOperationsEnum notifyForOperations) {
        this.notifyForOperations = notifyForOperations;
    }

    public Boolean getNotifyForOperationCreate() {
        return notifyForOperationCreate;
    }

    public void setNotifyForOperationCreate(Boolean notifyForOperationCreate) {
        this.notifyForOperationCreate = notifyForOperationCreate;
    }

    public Boolean getNotifyForOperationUpdate() {
        return notifyForOperationUpdate;
    }

    public void setNotifyForOperationUpdate(Boolean notifyForOperationUpdate) {
        this.notifyForOperationUpdate = notifyForOperationUpdate;
    }

    public Boolean getNotifyForOperationDelete() {
        return notifyForOperationDelete;
    }

    public void setNotifyForOperationDelete(Boolean notifyForOperationDelete) {
        this.notifyForOperationDelete = notifyForOperationDelete;
    }

    public Boolean getNotifyForOperationUndelete() {
        return notifyForOperationUndelete;
    }

    public void setNotifyForOperationUndelete(Boolean notifyForOperationUndelete) {
        this.notifyForOperationUndelete = notifyForOperationUndelete;
    }

    public String getReportId() {
        return reportId;
    }

    public void setReportId(String reportId) {
        this.reportId = reportId;
    }

    public Boolean getIncludeDetails() {
        return includeDetails;
    }

    public void setIncludeDetails(Boolean includeDetails) {
        this.includeDetails = includeDetails;
    }

    public ReportMetadata getReportMetadata() {
        return reportMetadata;
    }

    public void setReportMetadata(ReportMetadata reportMetadata) {
        this.reportMetadata = reportMetadata;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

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

    public void setBackoffIncrement(long backoffIncrement) {
        this.backoffIncrement = backoffIncrement;
    }

    public long getMaxBackoff() {
        return maxBackoff;
    }

    public void setMaxBackoff(long maxBackoff) {
        this.maxBackoff = maxBackoff;
    }

    /**
     * Custom Jackson ObjectMapper to use when serializing/deserializing Salesforce objects.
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
     * Default replayId setting if no value is found in {@link #initialReplayIdMap}
     *
     * @param defaultReplayId
     */
    public void setDefaultReplayId(Long defaultReplayId) {
        this.defaultReplayId = defaultReplayId;
    }

    public Map<String, Long> getInitialReplayIdMap() {
        return Optional.ofNullable(initialReplayIdMap).orElse(Collections.emptyMap());
    }

    public void setInitialReplayIdMap(Map<String, Long> initialReplayIdMap) {
        this.initialReplayIdMap = initialReplayIdMap;
    }

    public Long getFallBackReplayId() {
        return fallBackReplayId;
    }

    /**
     * ReplayId to fall back to after an Invalid Replay Id response
     */
    public void setFallBackReplayId(Long fallBackReplayId) {
        this.fallBackReplayId = fallBackReplayId;
    }

    /**
     * ReplayPreset for Pub/Sub API
     */
    public ReplayPreset getReplayPreset() {
        return replayPreset;
    }

    public void setReplayPreset(ReplayPreset replayPreset) {
        this.replayPreset = replayPreset;
    }

    /**
     * Type of deserialization for Pub/Sub API events
     *
     * @return
     */
    public PubSubDeserializeType getPubSubDeserializeType() {
        return pubSubDeserializeType;
    }

    public void setPubSubDeserializeType(PubSubDeserializeType pubSubDeserializeType) {
        this.pubSubDeserializeType = pubSubDeserializeType;
    }

    /**
     * Class to deserialize Pub/Sub API events to
     *
     * @return
     */
    public String getPubSubPojoClass() {
        return pubSubPojoClass;
    }

    public void setPubSubPojoClass(String pubSubPojoClass) {
        this.pubSubPojoClass = pubSubPojoClass;
    }

    public Integer getLimit() {
        return limit;
    }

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

    public void setNotFoundBehaviour(final NotFoundBehaviour notFoundBehaviour) {
        this.notFoundBehaviour = notFoundBehaviour;
    }

    public String getRawPath() {
        return rawPath;
    }

    public void setRawPath(String rawPath) {
        this.rawPath = rawPath;
    }

    public String getRawMethod() {
        return rawMethod;
    }

    public void setRawMethod(String rawMethod) {
        this.rawMethod = rawMethod;
    }

    public String getRawQueryParameters() {
        return rawQueryParameters;
    }

    public void setRawQueryParameters(String rawQueryParameters) {
        this.rawQueryParameters = rawQueryParameters;
    }

    public String getRawHttpHeaders() {
        return rawHttpHeaders;
    }

    public void setRawHttpHeaders(String rawHttpHeaders) {
        this.rawHttpHeaders = rawHttpHeaders;
    }

    public int getPubSubBatchSize() {
        return pubSubBatchSize;
    }

    public void setPubSubBatchSize(int pubSubBatchSize) {
        this.pubSubBatchSize = pubSubBatchSize;
    }

    public String getEventName() {
        return eventName;
    }

    public void setEventName(String eventName) {
        this.eventName = eventName;
    }

    public EventSchemaFormatEnum getEventSchemaFormat() {
        return eventSchemaFormat;
    }

    public void setEventSchemaFormat(EventSchemaFormatEnum eventSchemaFormat) {
        this.eventSchemaFormat = eventSchemaFormat;
    }

    public String getEventSchemaId() {
        return eventSchemaId;
    }

    public void setEventSchemaId(String eventSchemaId) {
        this.eventSchemaId = eventSchemaId;
    }

    public boolean isFallbackToLatestReplayId() {
        return fallbackToLatestReplayId;
    }

    public void setFallbackToLatestReplayId(boolean fallbackToLatestReplayId) {
        this.fallbackToLatestReplayId = fallbackToLatestReplayId;
    }

}
