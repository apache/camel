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
package org.apache.camel.component.dapr;

import org.apache.camel.spi.Metadata;

public class DaprConstants {

    private static final String HEADER_PREFIX = "CamelDapr";

    @Metadata(label = "producer", description = "The service to call with the invokeService operation: the app ID of"
                                                + " a Dapr application, the name of an HTTPEndpoint resource, or the"
                                                + " URL of a non-Dapr endpoint.",
              javaType = "String")
    public static final String SERVICE_TO_INVOKE = HEADER_PREFIX + "ServiceToInvoke";
    @Metadata(label = "producer", description = "The method to call on the service with the invokeService operation:"
                                                + " the path that follows /method/ in the Dapr invocation URL.",
              javaType = "String")
    public static final String METHOD_TO_INVOKE = HEADER_PREFIX + "MethodToInvoke";
    @Metadata(label = "producer", description = "The HTTP method of the invokeService operation, in upper case, such"
                                                + " as GET or POST. Not used when an HttpExtension is set.",
              javaType = "String")
    public static final String VERB = HEADER_PREFIX + "Verb";
    @Metadata(label = "producer", description = "The query parameters of the invokeService request. Not used when an"
                                                + " HttpExtension is set.",
              javaType = "Map<String, List<String>>")
    public static final String QUERY_PARAMETERS = HEADER_PREFIX + "QueryParameters";
    @Metadata(label = "producer", description = "The HTTP headers of the invokeService request. Not used when an"
                                                + " HttpExtension is set.",
              javaType = "Map<String, String>")
    public static final String HTTP_HEADERS = HEADER_PREFIX + "HttpHeaders";
    @Metadata(label = "producer", description = "The HttpExtension (HTTP method, query parameters and HTTP headers)"
                                                + " of the invokeService operation. Takes precedence over the"
                                                + " httpExtension and verb options and the CamelDaprVerb,"
                                                + " CamelDaprQueryParameters and CamelDaprHttpHeaders headers.",
              javaType = "io.dapr.client.domain.HttpExtension")
    public static final String HTTP_EXTENSION = HEADER_PREFIX + "HttpExtension";
    @Metadata(label = "producer", description = "The operation on the state store, in place of the stateOperation"
                                                + " option.",
              javaType = "org.apache.camel.component.dapr.StateOperation", defaultValue = "get",
              enums = "save, saveBulk, get, getBulk, delete, executeTransaction")
    public static final String STATE_OPERATION = HEADER_PREFIX + "StateOperation";
    @Metadata(label = "producer",
              description = "The name of the Dapr state store component of the state operation.",
              javaType = "String")
    public static final String STATE_STORE = HEADER_PREFIX + "StateStore";
    @Metadata(label = "producer",
              description = "The name of the Dapr secret store component of the secret operation. This header is"
                            + " ignored unless the endpoint enables allowSecretStoreAndKeyFromHeaders=true (disabled"
                            + " by default).",
              javaType = "String")
    public static final String SECRET_STORE = HEADER_PREFIX + "SecretStore";
    @Metadata(label = "producer",
              description = "The name of the Dapr configuration store component of the configuration operation.",
              javaType = "String")
    public static final String CONFIG_STORE = HEADER_PREFIX + "ConfigStore";
    @Metadata(label = "producer",
              description = "The key of the value in the state store for the state save, get and delete operations,"
                            + " or the name of the secret to get with the secret operation. For the secret operation,"
                            + " this header is ignored unless the endpoint enables"
                            + " allowSecretStoreAndKeyFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String KEY = HEADER_PREFIX + "Key";
    @Metadata(label = "producer", description = "The ETag of the value in the state store, for optimistic concurrency"
                                                + " of the state save and delete operations.",
              javaType = "String")
    public static final String E_TAG = HEADER_PREFIX + "ETag";
    @Metadata(label = "producer", description = "The concurrency mode of the state save, get and delete operations:"
                                                + " FIRST_WRITE or LAST_WRITE.",
              javaType = "io.dapr.client.domain.StateOptions.Concurrency")
    public static final String CONCURRENCY = HEADER_PREFIX + "Concurrency";
    @Metadata(label = "producer", description = "The consistency level of the state save, get and delete operations:"
                                                + " EVENTUAL or STRONG.",
              javaType = "io.dapr.client.domain.StateOptions.Consistency")
    public static final String CONSISTENCY = HEADER_PREFIX + "Consistency";
    @Metadata(label = "producer",
              description = "Additional key-value pairs to be passed to the Dapr building block, in place of the"
                            + " metadata option. For the secret operation, this header is ignored unless the endpoint"
                            + " enables allowSecretStoreAndKeyFromHeaders=true (disabled by default).",
              javaType = "Map<String, String>")
    public static final String METADATA = HEADER_PREFIX + "Metadata";
    @Metadata(label = "producer", description = "The states (key, value and optional ETag and options of each) to"
                                                + " save with the state saveBulk operation. Required for saveBulk.",
              javaType = "List<io.dapr.client.domain.State<?>>")
    public static final String STATES = HEADER_PREFIX + "States";
    @Metadata(label = "producer", description = "The keys of the values to get with the state getBulk operation."
                                                + " Required for getBulk.",
              javaType = "List<String>")
    public static final String KEYS = HEADER_PREFIX + "Keys";
    @Metadata(label = "producer", description = "The operations (upsert or delete) to run in one transaction with the"
                                                + " state executeTransaction operation. Required for"
                                                + " executeTransaction.",
              javaType = "List<io.dapr.client.domain.TransactionalStateOperation<?>>")
    public static final String TRANSACTIONS = HEADER_PREFIX + "Transactions";
    @Metadata(label = "common",
              description = "The name of the Dapr pub/sub component to publish to with the pubSub operation.",
              javaType = "String")
    public static final String PUBSUB_NAME = HEADER_PREFIX + "PubSubName";
    @Metadata(label = "common", description = "The topic to publish to with the pubSub operation.",
              javaType = "String")
    public static final String TOPIC = HEADER_PREFIX + "Topic";
    @Metadata(label = "common", description = "The content type of the event data that the pubSub operation"
                                              + " publishes.",
              javaType = "String")
    public static final String CONTENT_TYPE = HEADER_PREFIX + "ContentType";
    @Metadata(label = "consumer",
              description = "The ID of the received CloudEvent.",
              javaType = "String")
    public static final String ID = HEADER_PREFIX + "ID";
    @Metadata(label = "consumer",
              description = "The source of the received CloudEvent: a URI that identifies the application that"
                            + " published the event.",
              javaType = "String")
    public static final String SOURCE = HEADER_PREFIX + "Source";
    @Metadata(label = "consumer", description = "The type of the received CloudEvent.", javaType = "String")
    public static final String TYPE = HEADER_PREFIX + "Type";
    @Metadata(label = "consumer", description = "The version of the CloudEvents specification of the received event"
                                                + " (specversion).",
              javaType = "String")
    public static final String SPECIFIC_VERSION = HEADER_PREFIX + "SpecificVersion";
    @Metadata(label = "consumer", description = "The content type of the data of the received CloudEvent"
                                                + " (datacontenttype).",
              javaType = "String")
    public static final String DATA_CONTENT_TYPE = HEADER_PREFIX + "DataContentType";
    @Metadata(label = "consumer", description = "The binary data of the received CloudEvent (data_base64), if any.",
              javaType = "byte[]")
    public static final String BINARY_DATA = HEADER_PREFIX + "BinaryData";
    @Metadata(label = "consumer", description = "The time at which the received CloudEvent occurred.",
              javaType = "java.time.OffsetDateTime")
    public static final String TIME = HEADER_PREFIX + "Time";
    @Metadata(label = "consumer", description = "The W3C traceparent of the received CloudEvent, with the trace ID"
                                                + " and the span ID.",
              javaType = "String")
    public static final String TRACE_PARENT = HEADER_PREFIX + "TraceParent";
    @Metadata(label = "consumer", description = "The W3C tracestate of the received CloudEvent, with vendor-specific"
                                                + " trace context.",
              javaType = "String")
    public static final String TRACE_STATE = HEADER_PREFIX + "TraceState";
    @Metadata(label = "producer", description = "The name of the Dapr output binding component to call with the"
                                                + " invokeBinding operation.",
              javaType = "String")
    public static final String BINDING_NAME = HEADER_PREFIX + "BindingName";
    @Metadata(label = "producer", description = "The operation of the output binding to call with the invokeBinding"
                                                + " operation, such as create, get, delete or list.",
              javaType = "String")
    public static final String BINDING_OPERATION = HEADER_PREFIX + "BindingOperation";
    @Metadata(label = "producer",
              description = "The keys of the configuration items to get with the configuration operation, as a"
                            + " comma-separated String or a Collection of keys.",
              javaType = "String")
    public static final String CONFIG_KEYS = HEADER_PREFIX + "ConfigKeys";
    @Metadata(label = "consumer", description = "The ID of the subscription to configuration changes that received"
                                                + " the change.",
              javaType = "String")
    public static final String SUBSCRIPTION_ID = HEADER_PREFIX + "SubscriptionId";
    @Metadata(label = "common", description = "The ConfigurationItem (value, version and metadata) of each key, as"
                                              + " received from Dapr: the items read by the configuration producer,"
                                              + " or the items changed for the configuration consumer.",
              javaType = "Map<String, io.dapr.client.domain.ConfigurationItem")
    public static final String RAW_CONFIG_RESPONSE = HEADER_PREFIX + "RawConfigResponse";
    @Metadata(label = "producer", description = "The operation on the distributed lock, in place of the lockOperation"
                                                + " option.",
              javaType = "org.apache.camel.component.dapr.LockOperation", defaultValue = "tryLock",
              enums = "tryLock, unlock")
    public static final String LOCK_OPERATION = HEADER_PREFIX + "LockOperation";
    @Metadata(label = "producer", description = "The name of the Dapr lock store component of the lock operation.",
              javaType = "String")
    public static final String STORE_NAME = HEADER_PREFIX + "StoreName";
    @Metadata(label = "producer", description = "The ID of the resource to lock or unlock with the lock operation.",
              javaType = "String")
    public static final String RESOURCE_ID = HEADER_PREFIX + "ResourceId";
    @Metadata(label = "producer", description = "The ID of the owner of the lock: only the owner that acquired the"
                                                + " lock can unlock it.",
              javaType = "String")
    public static final String LOCK_OWNER = HEADER_PREFIX + "LockOwner";
    @Metadata(label = "producer", description = "The time in seconds after which the lock expires, if not unlocked"
                                                + " before. Required for tryLock.",
              javaType = "Integer")
    public static final String EXPIRY_IN_SECONDS = HEADER_PREFIX + "ExpiryInSeconds";
    @Metadata(label = "producer", description = "The operation of the workflow client, in place of the"
                                                + " workflowOperation option.",
              javaType = "org.apache.camel.component.dapr.WorkflowOperation", defaultValue = "scheduleNew",
              enums = "scheduleNew, terminate, purge, suspend, resume, state, waitForInstanceStart, "
                      + "waitForInstanceCompletion, raiseEvent")
    public static final String WORKFLOW_OPERATION = HEADER_PREFIX + "WorkflowOperation";
    @Metadata(label = "producer", description = "The fully qualified name of the workflow class to start with the"
                                                + " scheduleNew workflow operation: a class that implements"
                                                + " io.dapr.workflows.Workflow.",
              javaType = "String")
    public static final String WORKFLOW_CLASS = HEADER_PREFIX + "WorkflowClass";
    @Metadata(label = "producer", description = "The version of the workflow to start with the scheduleNew workflow"
                                                + " operation.",
              javaType = "String")
    public static final String WORKFLOW_VERSION = HEADER_PREFIX + "WorkflowVersion";
    @Metadata(label = "producer", description = "The ID of the workflow instance of the workflow operation. The"
                                                + " terminate, purge, suspend, resume and raiseEvent operations also"
                                                + " set it on the result.",
              javaType = "String")
    public static final String WORKFLOW_INSTANCE_ID = HEADER_PREFIX + "WorkflowInstanceId";
    @Metadata(label = "producer", description = "The time at which the scheduleNew workflow operation starts the new"
                                                + " workflow instance.",
              javaType = "java.time.Instant")
    public static final String WORKFLOW_START_TIME = HEADER_PREFIX + "WorkflowStartTime";
    @Metadata(label = "producer", description = "The reason for suspending or resuming the workflow instance. The"
                                                + " suspend and resume operations also set it on the result.",
              javaType = "String")
    public static final String REASON = HEADER_PREFIX + "SuspendReason";
    @Metadata(label = "producer", description = "The ID of the workflow instance that the scheduleNew workflow"
                                                + " operation started.",
              javaType = "String")
    public static final String NEW_WORKFLOW_INSTANCE_ID = HEADER_PREFIX + "NewWorkflowInstanceId";
    @Metadata(label = "producer",
              description = "Whether the state, waitForInstanceStart and waitForInstanceCompletion workflow"
                            + " operations also fetch the inputs, outputs and custom status of the workflow instance.",
              javaType = "boolean")
    public static final String GET_WORKFLOW_IO = HEADER_PREFIX + "GetWorkflowIO";
    @Metadata(label = "producer", description = "The name of the workflow, set by the state, waitForInstanceStart and"
                                                + " waitForInstanceCompletion workflow operations.",
              javaType = "String")
    public static final String WORKFLOW_NAME = HEADER_PREFIX + "WorkflowName";
    @Metadata(label = "producer", description = "The time in UTC at which the workflow instance was created, set by"
                                                + " the state and wait workflow operations.",
              javaType = "java.time.Instant")
    public static final String WORKFLOW_CREATED_AT = HEADER_PREFIX + "WorkflowCreatedAt";
    @Metadata(label = "producer", description = "The time in UTC at which the workflow instance was last updated, set"
                                                + " by the state and wait workflow operations.",
              javaType = "java.time.Instant")
    public static final String WORKFLOW_UPDATED_AT = HEADER_PREFIX + "WorkflowUpdatedAt";
    @Metadata(label = "producer", description = "The serialized input of the workflow instance, if any, set by the"
                                                + " state and wait workflow operations when the inputs and outputs"
                                                + " are fetched.",
              javaType = "String")
    public static final String WORKFLOW_SERIALIZED_INPUT = HEADER_PREFIX + "WorkflowSerializedInput";
    @Metadata(label = "producer", description = "The serialized output of the workflow instance, if any, set by the"
                                                + " state and wait workflow operations when the inputs and outputs"
                                                + " are fetched.",
              javaType = "String")
    public static final String WORKFLOW_SERIALIZED_OUTPUT = HEADER_PREFIX + "WorkflowSerializedOutput";
    @Metadata(label = "producer", description = "The failure details of the workflow instance when it failed,"
                                                + " otherwise null, set by the state and wait workflow operations.",
              javaType = "io.dapr.workflows.client.WorkflowFailureDetails")
    public static final String WORKFLOW_FAILURE_DETAILS = HEADER_PREFIX + "WorkflowFailureDetails";
    @Metadata(label = "producer", description = "Whether the workflow instance exists and is running, set by the"
                                                + " state and wait workflow operations.",
              javaType = "boolean")
    public static final String IS_WORKFLOW_RUNNING = HEADER_PREFIX + "IsWorkflowRunning";
    @Metadata(label = "producer", description = "Whether the workflow instance is in a terminal state (completed,"
                                                + " failed or terminated), set by the state and wait workflow"
                                                + " operations.",
              javaType = "boolean")
    public static final String IS_WORKFLOW_COMPLETED = HEADER_PREFIX + "IsWorkflowCompleted";
    @Metadata(label = "producer", description = "How long the waitForInstanceStart and waitForInstanceCompletion"
                                                + " workflow operations wait for the workflow instance to start or to"
                                                + " complete, before they fail.",
              javaType = "java.time.Duration")
    public static final String TIMEOUT = HEADER_PREFIX + "Timeout";
    @Metadata(label = "producer", description = "The name of the event to send to the workflow instance with the"
                                                + " raiseEvent workflow operation. Event names are case-insensitive."
                                                + " The raiseEvent operation also sets it on the result.",
              javaType = "String")
    public static final String EVENT_NAME = HEADER_PREFIX + "EventName";
}
