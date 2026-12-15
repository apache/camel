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

import java.util.concurrent.ExecutorService;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.salesforce.internal.OperationName;
import org.apache.camel.component.salesforce.internal.streaming.SubscriptionHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.eclipse.jetty.client.HttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send requests to the Salesforce REST, Bulk and Apex APIs, publish events with the Pub/Sub API, and receive events
 * from the Streaming and Pub/Sub APIs.
 */
@UriEndpoint(firstVersion = "2.12.0", scheme = "salesforce", title = "Salesforce",
             syntax = "salesforce:operationName:topicName", category = { Category.CLOUD, Category.SAAS },
             headersClass = SalesforceConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.MAP, Carrier.POJO },
                                   byOption = {
                                           @BodyType.When(option = "operationName", value = "pubSubSubscribe",
                                                          carriers = Carrier.POJO),
                                           @BodyType.When(option = "rawPayload", value = "true",
                                                          carriers = { Carrier.TEXT, Carrier.POJO }),
                                           @BodyType.When(option = "pubSubDeserializeType", value = "JSON",
                                                          carriers = { Carrier.TEXT, Carrier.MAP, Carrier.POJO }) },
                                   description = "The subscribe operation gives a push topic record as a Map, or an object of"
                                                 + " sObjectClass (or the DTO of sObjectName), a platform event (/event/)"
                                                 + " as a PlatformEvent, and a change event (/data/) as a Map of the"
                                                 + " changed fields, with the replay id and the change event header in"
                                                 + " headers; rawPayload=true gives the JSON text instead. pubSubSubscribe"
                                                 + " gives an Avro GenericRecord or SpecificRecord, an object of"
                                                 + " pubSubPojoClass with POJO, or JSON text with JSON"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO, Carrier.LIST, Carrier.MAP,
                   Carrier.NULL },
                                  description = "The REST operations send a generated DTO (an AbstractSObjectBase), a"
                                                + " Map or another object as JSON, or JSON text, bytes, a stream or a file"
                                                + " as is. Text in"
                                                + " the body is the id, SOQL or SOSL when the option or header is not set."
                                                + " apexCall takes a Map as query parameters; bulk operations take a"
                                                + " JobInfo, BatchInfo or Job, and createBatch the CSV or XML records as a"
                                                + " stream; composite operations an SObjectComposite, SObjectBatch or"
                                                + " SObjectTree, the SObject collections a List of DTOs; pubSubPublish a"
                                                + " List of events; raw the request as a stream (a body that cannot be"
                                                + " converted to a stream, such as a Map, fails)"),
           producerOut = @BodyType(value = {
                   Carrier.POJO, Carrier.LIST, Carrier.MAP, Carrier.STREAM, Carrier.UNCHANGED, Carrier.NULL },
                                   dependsOn = { "streamQueryResult", "notFoundBehaviour" },
                                   byOption = {
                                           @BodyType.When(option = "operationName", value = "createSObject",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.component.salesforce.api.dto.CreateSObjectResult"),
                                           @BodyType.When(option = "operationName", value = "upsertSObject",
                                                          carriers = { Carrier.POJO, Carrier.UNCHANGED }),
                                           @BodyType.When(option = "operationName", value = "updateSObject",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operationName", value = "deleteSObject",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operationName", value = "deleteSObjectWithId",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operationName", value = "getSObject",
                                                          carriers = Carrier.POJO),
                                           @BodyType.When(option = "operationName", value = "getSObjectWithId",
                                                          carriers = Carrier.POJO),
                                           @BodyType.When(option = "operationName", value = "query",
                                                          carriers = { Carrier.POJO, Carrier.STREAM }),
                                           @BodyType.When(option = "operationName", value = "queryAll",
                                                          carriers = { Carrier.POJO, Carrier.STREAM }),
                                           @BodyType.When(option = "operationName", value = "queryMore",
                                                          carriers = { Carrier.POJO, Carrier.STREAM }),
                                           @BodyType.When(option = "operationName", value = "getBlobField",
                                                          carriers = Carrier.STREAM),
                                           @BodyType.When(option = "operationName", value = "getVersions",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName", value = "apexCall",
                                                          carriers = {
                                                                  Carrier.POJO, Carrier.MAP, Carrier.STREAM,
                                                                  Carrier.UNCHANGED }),
                                           @BodyType.When(option = "operationName", value = "raw",
                                                          carriers = { Carrier.STREAM, Carrier.NULL }),
                                           @BodyType.When(option = "operationName",
                                                          value = "compositeCreateSObjectCollections",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName",
                                                          value = "compositeUpdateSObjectCollections",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName",
                                                          value = "compositeUpsertSObjectCollections",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName",
                                                          value = "compositeRetrieveSObjectCollections",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName",
                                                          value = "compositeDeleteSObjectCollections",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operationName", value = "pubSubPublish",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "rawPayload", value = "true",
                                                          carriers = {
                                                                  Carrier.STREAM, Carrier.POJO, Carrier.LIST,
                                                                  Carrier.UNCHANGED, Carrier.NULL }) },
                                   description = "The response as a DTO: a CreateSObjectResult, the SObject DTO of"
                                                 + " sObjectName or sObjectClass, a QueryRecords class for a query (an"
                                                 + " Iterator of the records with streamQueryResult=true), JobInfo or Job"
                                                 + " for bulk, a List for getVersions, the collections and pubSubPublish;"
                                                 + " a DTO class that is not in packages fails: set sObjectClass or use"
                                                 + " rawPayload. getBlobField, raw and the bulk results give a stream;"
                                                 + " an update or delete with no content leaves the body. rawPayload=true"
                                                 + " gives the JSON of the REST, apexCall and composite responses as a"
                                                 + " stream; format=JSON or XML only sets the content type of raw"))
public class SalesforceEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(SalesforceEndpoint.class);

    @UriPath(label = "common",
             description = "The Salesforce operation to perform: for the producer a REST, Bulk API v1, Bulk API 2.0,"
                           + " Analytics, Composite, Approval or raw operation, such as getSObject, query, apexCall or"
                           + " bulk2CreateJob, or pubSubPublish; for the consumer subscribe (Streaming API) or"
                           + " pubSubSubscribe (Pub/Sub API).",
             enums = "getVersions,"
                     + "getResources,getGlobalObjects,getBasicInfo,getDescription,getSObject,createSObject,"
                     + "updateSObject,deleteSObject,getSObjectWithId,upsertSObject,deleteSObjectWithId,"
                     + "getBlobField,query,queryMore,queryAll,search,apexCall,recent,getEventSchema,createJob,"
                     + "getJob,closeJob,abortJob,createBatch,getBatch,getAllBatches,getRequest,getResults,"
                     + "createBatchQuery,getQueryResultIds,getQueryResult,getRecentReports,"
                     + "getReportDescription,executeSyncReport,executeAsyncReport,getReportInstances,"
                     + "getReportResults,limits,approval,approvals,composite-tree,composite-batch,composite,"
                     + "compositeRetrieveSObjectCollections,compositeCreateSObjectCollections,"
                     + "compositeUpdateSObjectCollections,compositeUpsertSObjectCollections,"
                     + "compositeDeleteSObjectCollections,"
                     + "bulk2GetAllJobs,bulk2CreateJob,bulk2GetJob,bulk2CreateBatch,bulk2CloseJob,"
                     + "bulk2AbortJob,bulk2DeleteJob,bulk2GetSuccessfulResults,bulk2GetFailedResults,"
                     + "bulk2GetUnprocessedRecords,bulk2CreateQueryJob,bulk2GetQueryJob,"
                     + "bulk2GetAllQueryJobs,bulk2GetQueryJobResults,bulk2AbortQueryJob,bulk2DeleteQueryJob,"
                     + "raw,subscribe,pubSubSubscribe,pubSubPublish")
    @Metadata(required = true)
    private final OperationName operationName;

    @UriPath(label = "common",
             description = "Topic to subscribe or publish to, required by subscribe, pubSubSubscribe and pubSubPublish."
                           + " For subscribe, a PushTopic name such as MyTopic (channel /topic/MyTopic), or a channel such"
                           + " as /event/Order_Event__e for a platform event or /data/AccountChangeEvent for a change"
                           + " event; for the Pub/Sub API operations, a topic such as /event/Order_Event__e.")
    private final String topicName;

    @UriParam
    private final SalesforceEndpointConfig configuration;

    @UriParam(label = "consumer",
              description = "Replay id that the subscribe consumer (Streaming API) starts after, for example the"
                            + " CamelSalesforceReplayId header of the last processed event; -1 for new events only, -2"
                            + " for all the events Salesforce still retains. Takes precedence over initialReplayIdMap"
                            + " and defaultReplayId.")
    private Long replayId;

    @UriParam(label = "consumer",
              description = "Replay id that the pubSubSubscribe consumer starts after when replayPreset is CUSTOM, which"
                            + " requires it, in the base64 form of the CamelSalesforcePubSubReplayId header. Not used with"
                            + " the other presets.")
    private String pubSubReplayId;

    @UriParam(label = "consumer,advanced",
              description = "Whether the subscribe and pubSubSubscribe consumers process the received events on a thread"
                            + " pool, of consumerWorkerPoolSize to consumerWorkerPoolMaxSize threads, instead of the"
                            + " thread that received them, so that events are processed in parallel.")
    private boolean consumerWorkerPoolEnabled;
    @UriParam(label = "consumer,advanced",
              description = "Custom thread pool on which the subscribe and pubSubSubscribe consumers process the received"
                            + " events, for example to process them in parallel. When set, it is used even when"
                            + " consumerWorkerPoolEnabled is false.")
    private ExecutorService consumerWorkerPoolExecutorService;
    @UriParam(label = "consumer,advanced",
              description = "Core number of threads of the thread pool that consumerWorkerPoolEnabled creates.",
              defaultValue = "10")
    private int consumerWorkerPoolSize = 10;
    @UriParam(label = "consumer,advanced",
              description = "Maximum number of threads of the thread pool that consumerWorkerPoolEnabled creates.",
              defaultValue = "20")
    private int consumerWorkerPoolMaxSize = 20;

    public SalesforceEndpoint(String uri, SalesforceComponent salesforceComponent, SalesforceEndpointConfig configuration,
                              OperationName operationName, String topicName) {
        super(uri, salesforceComponent);

        this.configuration = configuration;
        this.operationName = operationName;
        this.topicName = topicName;
    }

    @Override
    public Producer createProducer() throws Exception {
        // producer requires an operation, topicName must be the invalid
        // operation name
        if (operationName == null) {
            throw new IllegalArgumentException(String.format("Invalid Operation %s", topicName));
        }

        return new SalesforceProducer(this);
    }

    protected ExecutorService createExecutorService(Object source) {
        return getCamelContext().getExecutorServiceManager().newThreadPool(source, "SalesforceConsumerWorker",
                consumerWorkerPoolSize, consumerWorkerPoolMaxSize);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer = null;
        switch (operationName) {
            case SUBSCRIBE -> {
                final SubscriptionHelper subscriptionHelper = getComponent().getSubscriptionHelper();
                @SuppressWarnings("resource")
                // NOTE: the resource will be closed by the client according to the component lifecycle.
                StreamingApiConsumer answer = new StreamingApiConsumer(this, processor, subscriptionHelper);
                answer.setExecutorService(consumerWorkerPoolExecutorService);
                consumer = answer;
            }
            case PUBSUB_SUBSCRIBE -> {
                @SuppressWarnings("resource")
                // NOTE: the resource will be closed by the client according to the component lifecycle.
                PubSubApiConsumer answer = new PubSubApiConsumer(this, processor);
                answer.setExecutorService(consumerWorkerPoolExecutorService);
                consumer = answer;
            }
            default -> {
                // NO OP
            }
        }
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public SalesforceComponent getComponent() {
        return (SalesforceComponent) super.getComponent();
    }

    public SalesforceEndpointConfig getConfiguration() {
        return configuration;
    }

    public OperationName getOperationName() {
        return operationName;
    }

    public String getTopicName() {
        return topicName;
    }

    /**
     * Replay id that the subscribe consumer (Streaming API) starts after, for example the CamelSalesforceReplayId
     * header of the last processed event; -1 for new events only, -2 for all the events Salesforce still retains. Takes
     * precedence over initialReplayIdMap and defaultReplayId.
     */
    public void setReplayId(final Long replayId) {
        this.replayId = replayId;
    }

    public Long getReplayId() {
        return replayId;
    }

    public String getPubSubReplayId() {
        return pubSubReplayId;
    }

    /**
     * Replay id that the pubSubSubscribe consumer starts after when replayPreset is CUSTOM, which requires it, in the
     * base64 form of the CamelSalesforcePubSubReplayId header. Not used with the other presets.
     */
    public void setPubSubReplayId(String pubSubReplayId) {
        this.pubSubReplayId = pubSubReplayId;
    }

    public boolean isConsumerWorkerPoolEnabled() {
        return consumerWorkerPoolEnabled;
    }

    /**
     * Whether the subscribe and pubSubSubscribe consumers process the received events on a thread pool, of
     * consumerWorkerPoolSize to consumerWorkerPoolMaxSize threads, instead of the thread that received them, so that
     * events are processed in parallel.
     */
    public void setConsumerWorkerPoolEnabled(boolean consumerWorkerPoolEnabled) {
        this.consumerWorkerPoolEnabled = consumerWorkerPoolEnabled;
    }

    public ExecutorService getConsumerWorkerPoolExecutorService() {
        return consumerWorkerPoolExecutorService;
    }

    /**
     * Custom thread pool on which the subscribe and pubSubSubscribe consumers process the received events, for example
     * to process them in parallel. When set, it is used even when consumerWorkerPoolEnabled is false.
     */
    public void setConsumerWorkerPoolExecutorService(ExecutorService consumerWorkerPoolExecutorService) {
        this.consumerWorkerPoolExecutorService = consumerWorkerPoolExecutorService;
    }

    public int getConsumerWorkerPoolSize() {
        return consumerWorkerPoolSize;
    }

    /**
     * Core number of threads of the thread pool that consumerWorkerPoolEnabled creates.
     */
    public void setConsumerWorkerPoolSize(int consumerWorkerPoolSize) {
        this.consumerWorkerPoolSize = consumerWorkerPoolSize;
    }

    public int getConsumerWorkerPoolMaxSize() {
        return consumerWorkerPoolMaxSize;
    }

    /**
     * Maximum number of threads of the thread pool that consumerWorkerPoolEnabled creates.
     */
    public void setConsumerWorkerPoolMaxSize(int consumerWorkerPoolMaxSize) {
        this.consumerWorkerPoolMaxSize = consumerWorkerPoolMaxSize;
    }

    @Override
    protected void doStart() throws Exception {
        try {
            super.doStart();
        } finally {
            // check if this endpoint has its own http client that needs to be started
            HttpClient httpClient = getConfiguration().getHttpClient();
            if (httpClient == null) {
                httpClient = getComponent().getHttpClient();
            }
            if (httpClient != null && getComponent().getHttpClient() != httpClient) {
                final String endpointUri = getEndpointUri();
                LOG.debug("Starting http client for {} ...", endpointUri);
                httpClient.start();
                LOG.debug("Started http client for {}", endpointUri);
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        try {
            super.doStop();
        } finally {
            // check if this endpoint has its own http client that needs to be stopped
            HttpClient httpClient = getConfiguration().getHttpClient();
            if (httpClient == null) {
                httpClient = getComponent().getHttpClient();
            }
            if (httpClient != null && getComponent().getHttpClient() != httpClient) {
                final String endpointUri = getEndpointUri();
                LOG.debug("Stopping http client for {} ...", endpointUri);
                httpClient.stop();
                LOG.debug("Stopped http client for {}", endpointUri);
            }
        }
    }
}
