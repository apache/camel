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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.dapr.client.DaprClient;
import io.dapr.client.DaprPreviewClient;
import io.dapr.client.domain.HttpExtension;
import io.dapr.client.domain.StateOptions.Concurrency;
import io.dapr.client.domain.StateOptions.Consistency;
import io.dapr.workflows.client.DaprWorkflowClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class DaprConfiguration implements Cloneable {

    @UriPath(label = "producer", enums = "invokeService, state, pubSub, invokeBinding, secret, configuration, lock, workflow",
             description = "The Dapr building block to use: invokeService (service invocation), state (state"
                           + " management), pubSub (publish and subscribe), invokeBinding (output bindings), secret"
                           + " (secrets), configuration, lock (distributed lock) or workflow. The consumer supports"
                           + " only pubSub (subscribe to a topic) and configuration (subscribe to configuration"
                           + " changes).")
    @Metadata(required = true)
    private DaprOperation operation;
    @UriParam(label = "common",
              description = "The DaprClient for service invocation, state, publishing to pub/sub, bindings, secrets"
                            + " and configuration (also the configuration consumer). When not set, the endpoint"
                            + " builds one with DaprClientBuilder, which connects to the Dapr sidecar given by the"
                            + " Dapr properties, such as DAPR_SIDECAR_IP and DAPR_GRPC_PORT.")
    @Metadata(autowired = true)
    private DaprClient client;
    @UriParam(label = "common",
              description = "The DaprPreviewClient for the lock operation and the pubSub consumer (streaming"
                            + " subscription to a topic). When not set, one is built with DaprClientBuilder from the"
                            + " Dapr properties.")
    @Metadata(autowired = true)
    private DaprPreviewClient previewClient;
    @UriParam(label = "producer",
              description = "The DaprWorkflowClient for the workflow operation. When not set, the endpoint creates"
                            + " one from the Dapr properties.")
    @Metadata(autowired = true)
    private DaprWorkflowClient workflowClient;
    @UriParam(label = "producer",
              description = "The service to call with the invokeService operation: the app ID of a Dapr application,"
                            + " the name of an HTTPEndpoint resource, or the URL of a non-Dapr endpoint.")
    private String serviceToInvoke;
    @UriParam(label = "producer",
              description = "The method to call on the service with the invokeService operation: the path that"
                            + " follows /method/ in the Dapr invocation URL, such as orders or api/orders.")
    private String methodToInvoke;
    @UriParam(label = "producer", defaultValue = "POST",
              description = "The HTTP method of the invokeService operation: GET, POST, PUT, DELETE, PATCH, HEAD,"
                            + " CONNECT, OPTIONS or TRACE (any case). Not used when an HttpExtension is set with"
                            + " the httpExtension option or the CamelDaprHttpExtension header.")
    private String verb = "POST";
    @UriParam(label = "producer",
              description = "The HttpExtension (HTTP method, query parameters and HTTP headers) of the invokeService"
                            + " operation. A text value is converted to the HttpExtension constant of that HTTP"
                            + " method, without query parameters or HTTP headers: GET, POST, PUT, DELETE, PATCH,"
                            + " HEAD, CONNECT, OPTIONS, TRACE or NONE (any case); any other value fails. When set, the"
                            + " verb option and the CamelDaprVerb, CamelDaprQueryParameters and CamelDaprHttpHeaders"
                            + " headers are not used.")
    @Metadata(autowired = true)
    private HttpExtension httpExtension;
    @UriParam(label = "producer", enums = "save, saveBulk, get, getBulk, delete, executeTransaction", defaultValue = "get",
              description = "The operation on the state store: save (one key), saveBulk (the states of the"
                            + " CamelDaprStates header), get (one key), getBulk (the keys of the CamelDaprKeys"
                            + " header), delete (one key) or executeTransaction (the operations of the"
                            + " CamelDaprTransactions header in one transaction).")
    private StateOperation stateOperation = StateOperation.get;
    @UriParam(label = "producer",
              description = "The name of the Dapr state store component of the state operation. Required for the"
                            + " state operation.")
    private String stateStore;
    @UriParam(label = "producer",
              description = "The name of the Dapr secret store component of the secret operation. Required for the"
                            + " secret operation.")
    private String secretStore;
    @UriParam(label = "common",
              description = "The name of the Dapr configuration store component of the configuration operation, to"
                            + " get configuration items (producer) or to subscribe to their changes (consumer)."
                            + " Required for the configuration operation.")
    private String configStore;
    @UriParam(label = "producer",
              description = "The key of the value in the state store for the state save, get and delete operations,"
                            + " or the name of the secret to get with the secret operation. When the secret operation"
                            + " has no key, it gets all the secrets of the secret store.")
    private String key;
    @UriParam(label = "producer", prefix = "metadata.", multiValue = true,
              description = "Additional key-value pairs to pass as metadata to the Dapr building block, such as"
                            + " metadata.namespace=production. Used by the state get, getBulk, delete and"
                            + " executeTransaction operations, pubSub, invokeBinding, secret and configuration; the"
                            + " state save and saveBulk, invokeService, lock and workflow operations and the"
                            + " consumers do not pass it. The CamelDaprMetadata header takes the place of these for"
                            + " one message, except for the secret operation unless allowSecretStoreAndKeyFromHeaders"
                            + " is enabled.")
    private Map<String, String> metadata;
    @UriParam(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the secret store, the key and the metadata of the endpoint"
                            + " with the CamelDaprSecretStore, CamelDaprKey and CamelDaprMetadata headers for the"
                            + " secret operation. Disabled by default; enable it only when the header source is"
                            + " trusted, since it lets a message choose the secret store and the secret that the"
                            + " secret operation reads.")
    private boolean allowSecretStoreAndKeyFromHeaders;
    @UriParam(label = "producer",
              description = "The ETag of the value in the state store, for optimistic concurrency of the state save"
                            + " and delete operations: the state store applies the change only when the ETag matches"
                            + " the current ETag of the value.")
    private String eTag;
    @UriParam(label = "producer",
              description = "The concurrency mode of the state save, get and delete operations: FIRST_WRITE"
                            + " (first-write-wins) or LAST_WRITE (last-write-wins). When not set, the state store"
                            + " applies its default, which is last-write-wins.",
              enums = "FIRST_WRITE, LAST_WRITE")
    private Concurrency concurrency;
    @UriParam(label = "producer",
              description = "The consistency level of the state save, get and delete operations: EVENTUAL or STRONG."
                            + " When not set, the state store applies its default, which is eventual consistency.",
              enums = "EVENTUAL, STRONG")
    private Consistency consistency;
    @UriParam(label = "common",
              description = "The name of the Dapr pub/sub component to publish to (producer) or to subscribe to"
                            + " (consumer) with the pubSub operation. Required for the pubSub operation.")
    private String pubSubName;
    @UriParam(label = "common", endpointIdentity = true,
              description = "The topic to publish to (producer) or to subscribe to (consumer) in the pub/sub"
                            + " component given by pubSubName. Required for the pubSub operation.")
    private String topic;
    @UriParam(label = "common",
              description = "The content type of the event data that the pubSub producer publishes. When not set, the"
                            + " Dapr client uses the content type of its serializer, application/json by default.")
    private String contentType;
    @UriParam(label = "producer",
              description = "The name of the Dapr output binding component to call with the invokeBinding operation.")
    private String bindingName;
    @UriParam(label = "producer",
              description = "The operation of the output binding to call with the invokeBinding operation, such as"
                            + " create, get, delete or list. The supported operations depend on the binding"
                            + " component.")
    private String bindingOperation;
    @UriParam(label = "common",
              description = "The keys of the configuration items to get (producer) or whose changes to receive"
                            + " (consumer) with the configuration operation, as a comma-separated list. Required for"
                            + " the configuration operation.")
    private String configKeys;
    @UriParam(label = "producer", enums = "tryLock, unlock", defaultValue = "tryLock",
              description = "The operation on the distributed lock: tryLock acquires the lock (the message body is"
                            + " then true when acquired, false otherwise), unlock releases it.")
    private LockOperation lockOperation = LockOperation.tryLock;
    @UriParam(label = "producer",
              description = "The name of the Dapr lock store component of the lock operation. Required for the lock"
                            + " operation.")
    private String storeName;
    @UriParam(label = "producer",
              description = "The ID of the resource to lock or unlock with the lock operation. Required for the lock"
                            + " operation.")
    private String resourceId;
    @UriParam(label = "producer",
              description = "The ID of the owner of the lock: only the owner that acquired the lock can unlock it."
                            + " Required for the lock operation.")
    private String lockOwner;
    @UriParam(label = "producer",
              description = "The time in seconds after which the lock expires, if not unlocked before. Required for"
                            + " the tryLock lock operation.")
    private Integer expiryInSeconds;
    @UriParam(label = "producer",
              enums = "scheduleNew, terminate, purge, suspend, resume, state, waitForInstanceStart, waitForInstanceCompletion, raiseEvent",
              defaultValue = "scheduleNew",
              description = "The operation of the workflow client: scheduleNew (start a new workflow instance),"
                            + " terminate, purge (delete the state of a completed or terminated instance), suspend,"
                            + " resume, state (get the state of an instance), waitForInstanceStart,"
                            + " waitForInstanceCompletion or raiseEvent (send an event to an instance).")
    private WorkflowOperation workflowOperation = WorkflowOperation.scheduleNew;
    @UriParam(label = "producer",
              description = "The fully qualified name of the workflow class to start with the scheduleNew workflow"
                            + " operation: a class that implements io.dapr.workflows.Workflow and is registered in"
                            + " the workflow runtime. Required for scheduleNew.")
    private String workflowClass;
    @UriParam(label = "producer", description = "The version of the workflow to start with the scheduleNew workflow"
                                                + " operation.")
    private String workflowVersion;
    @UriParam(label = "producer",
              description = "The ID of the workflow instance. For scheduleNew it is the ID of the new instance, and"
                            + " the Dapr client generates a random UUID when it is not set; the other workflow"
                            + " operations require it.")
    private String workflowInstanceId;
    @UriParam(label = "producer",
              description = "The time at which the scheduleNew workflow operation starts the new workflow instance."
                            + " When not set, the instance starts right away.")
    private Instant workflowStartTime;
    @UriParam(label = "producer",
              description = "The reason for suspending or resuming the workflow instance. Required for the suspend"
                            + " and resume workflow operations.")
    private String reason;
    @UriParam(label = "producer",
              description = "Whether the state, waitForInstanceStart and waitForInstanceCompletion workflow"
                            + " operations also fetch the inputs, outputs and custom status of the workflow instance.")
    private boolean getWorkflowIO;
    @UriParam(label = "producer",
              description = "How long the waitForInstanceStart and waitForInstanceCompletion workflow operations wait"
                            + " for the workflow instance to start or to complete, before they fail. Required for"
                            + " these operations.")
    private Duration timeout;
    @UriParam(label = "producer",
              description = "The name of the event to send to the workflow instance with the raiseEvent workflow"
                            + " operation. Event names are case-insensitive.")
    private String eventName;

    public DaprOperation getOperation() {
        return operation;
    }

    /**
     * The Dapr building block to use: invokeService (service invocation), state (state management), pubSub (publish and
     * subscribe), invokeBinding (output bindings), secret (secrets), configuration, lock (distributed lock) or
     * workflow. The consumer supports only pubSub (subscribe to a topic) and configuration (subscribe to configuration
     * changes).
     */
    public void setOperation(DaprOperation operation) {
        this.operation = operation;
    }

    public DaprClient getClient() {
        return client;
    }

    /**
     * The DaprClient for service invocation, state, publishing to pub/sub, bindings, secrets and configuration (also
     * the configuration consumer). When not set, the endpoint builds one with DaprClientBuilder, which connects to the
     * Dapr sidecar given by the Dapr properties, such as DAPR_SIDECAR_IP and DAPR_GRPC_PORT.
     */
    public void setClient(DaprClient client) {
        this.client = client;
    }

    public DaprPreviewClient getPreviewClient() {
        return previewClient;
    }

    /**
     * The DaprPreviewClient for the lock operation and the pubSub consumer (streaming subscription to a topic). When
     * not set, one is built with DaprClientBuilder from the Dapr properties.
     */
    public void setPreviewClient(DaprPreviewClient previewClient) {
        this.previewClient = previewClient;
    }

    public DaprWorkflowClient getWorkflowClient() {
        return workflowClient;
    }

    /**
     * The DaprWorkflowClient for the workflow operation. When not set, the endpoint creates one from the Dapr
     * properties.
     */
    public void setWorkflowClient(DaprWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public String getServiceToInvoke() {
        return serviceToInvoke;
    }

    /**
     * The service to call with the invokeService operation: the app ID of a Dapr application, the name of an
     * HTTPEndpoint resource, or the URL of a non-Dapr endpoint.
     */
    public void setServiceToInvoke(String serviceToInvoke) {
        this.serviceToInvoke = serviceToInvoke;
    }

    public String getMethodToInvoke() {
        return methodToInvoke;
    }

    /**
     * The method to call on the service with the invokeService operation: the path that follows /method/ in the Dapr
     * invocation URL, such as orders or api/orders.
     */
    public void setMethodToInvoke(String methodToInvoke) {
        this.methodToInvoke = methodToInvoke;
    }

    public String getVerb() {
        return verb;
    }

    /**
     * The HTTP method of the invokeService operation: GET, POST, PUT, DELETE, PATCH, HEAD, CONNECT, OPTIONS or TRACE
     * (any case). Not used when an HttpExtension is set with the httpExtension option or the CamelDaprHttpExtension
     * header.
     */
    public void setVerb(String verb) {
        this.verb = verb;
    }

    public HttpExtension getHttpExtension() {
        return httpExtension;
    }

    /**
     * The HttpExtension (HTTP method, query parameters and HTTP headers) of the invokeService operation. A text value
     * is converted to the HttpExtension constant of that HTTP method, without query parameters or HTTP headers: GET,
     * POST, PUT, DELETE, PATCH, HEAD, CONNECT, OPTIONS, TRACE or NONE (any case); any other value fails. When set, the
     * verb option and the CamelDaprVerb, CamelDaprQueryParameters and CamelDaprHttpHeaders headers are not used.
     */
    public void setHttpExtension(HttpExtension httpExtension) {
        this.httpExtension = httpExtension;
    }

    public StateOperation getStateOperation() {
        return stateOperation;
    }

    /**
     * The operation on the state store: save (one key), saveBulk (the states of the CamelDaprStates header), get (one
     * key), getBulk (the keys of the CamelDaprKeys header), delete (one key) or executeTransaction (the operations of
     * the CamelDaprTransactions header in one transaction).
     */
    public void setStateOperation(StateOperation stateOperation) {
        this.stateOperation = stateOperation;
    }

    public String getStateStore() {
        return stateStore;
    }

    /**
     * The name of the Dapr state store component of the state operation. Required for the state operation.
     */
    public void setStateStore(String stateStore) {
        this.stateStore = stateStore;
    }

    public String getSecretStore() {
        return secretStore;
    }

    /**
     * The name of the Dapr secret store component of the secret operation. Required for the secret operation.
     */
    public void setSecretStore(String secretStore) {
        this.secretStore = secretStore;
    }

    public String getConfigStore() {
        return configStore;
    }

    /**
     * The name of the Dapr configuration store component of the configuration operation, to get configuration items
     * (producer) or to subscribe to their changes (consumer). Required for the configuration operation.
     */
    public void setConfigStore(String configStore) {
        this.configStore = configStore;
    }

    public String getKey() {
        return key;
    }

    /**
     * The key of the value in the state store for the state save, get and delete operations, or the name of the secret
     * to get with the secret operation. When the secret operation has no key, it gets all the secrets of the secret
     * store.
     */
    public void setKey(String key) {
        this.key = key;
    }

    public Map<String, String> getMetadata() {
        return metadata;
    }

    /**
     * Additional key-value pairs to pass as metadata to the Dapr building block, such as metadata.namespace=production.
     * Used by the state get, getBulk, delete and executeTransaction operations, pubSub, invokeBinding, secret and
     * configuration; the state save and saveBulk, invokeService, lock and workflow operations and the consumers do not
     * pass it. The CamelDaprMetadata header takes the place of these for one message, except for the secret operation
     * unless allowSecretStoreAndKeyFromHeaders is enabled.
     */
    public void setMetadata(Map<String, String> metadata) {
        this.metadata = metadata;
    }

    public boolean isAllowSecretStoreAndKeyFromHeaders() {
        return allowSecretStoreAndKeyFromHeaders;
    }

    /**
     * Whether to allow overriding the secret store, the key and the metadata of the endpoint with the
     * CamelDaprSecretStore, CamelDaprKey and CamelDaprMetadata headers for the secret operation. Disabled by default;
     * enable it only when the header source is trusted, since it lets a message choose the secret store and the secret
     * that the secret operation reads.
     */
    public void setAllowSecretStoreAndKeyFromHeaders(boolean allowSecretStoreAndKeyFromHeaders) {
        this.allowSecretStoreAndKeyFromHeaders = allowSecretStoreAndKeyFromHeaders;
    }

    public String getETag() {
        return eTag;
    }

    /**
     * The ETag of the value in the state store, for optimistic concurrency of the state save and delete operations: the
     * state store applies the change only when the ETag matches the current ETag of the value.
     */
    public void setETag(String eTag) {
        this.eTag = eTag;
    }

    public Concurrency getConcurrency() {
        return concurrency;
    }

    /**
     * The concurrency mode of the state save, get and delete operations: FIRST_WRITE (first-write-wins) or LAST_WRITE
     * (last-write-wins). When not set, the state store applies its default, which is last-write-wins.
     */
    public void setConcurrency(Concurrency concurrency) {
        this.concurrency = concurrency;
    }

    public Consistency getConsistency() {
        return consistency;
    }

    /**
     * The consistency level of the state save, get and delete operations: EVENTUAL or STRONG. When not set, the state
     * store applies its default, which is eventual consistency.
     */
    public void setConsistency(Consistency consistency) {
        this.consistency = consistency;
    }

    public String getPubSubName() {
        return pubSubName;
    }

    /**
     * The name of the Dapr pub/sub component to publish to (producer) or to subscribe to (consumer) with the pubSub
     * operation. Required for the pubSub operation.
     */
    public void setPubSubName(String pubSubName) {
        this.pubSubName = pubSubName;
    }

    public String getTopic() {
        return topic;
    }

    /**
     * The topic to publish to (producer) or to subscribe to (consumer) in the pub/sub component given by pubSubName.
     * Required for the pubSub operation.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public String getContentType() {
        return contentType;
    }

    /**
     * The content type of the event data that the pubSub producer publishes. When not set, the Dapr client uses the
     * content type of its serializer, application/json by default.
     */
    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getBindingName() {
        return bindingName;
    }

    /**
     * The name of the Dapr output binding component to call with the invokeBinding operation.
     */
    public void setBindingName(String bindingName) {
        this.bindingName = bindingName;
    }

    public String getBindingOperation() {
        return bindingOperation;
    }

    /**
     * The operation of the output binding to call with the invokeBinding operation, such as create, get, delete or
     * list. The supported operations depend on the binding component.
     */
    public void setBindingOperation(String bindingOperation) {
        this.bindingOperation = bindingOperation;
    }

    public String getConfigKeys() {
        return configKeys;
    }

    public List<String> getConfigKeysAsList() {
        if (configKeys != null) {
            return List.of(configKeys.split(","));
        } else {
            return null;
        }
    }

    /**
     * The keys of the configuration items to get (producer) or whose changes to receive (consumer) with the
     * configuration operation, as a comma-separated list. Required for the configuration operation.
     */
    public void setConfigKeys(String configKeys) {
        this.configKeys = configKeys;
    }

    public LockOperation getLockOperation() {
        return lockOperation;
    }

    /**
     * The operation on the distributed lock: tryLock acquires the lock (the message body is then true when acquired,
     * false otherwise), unlock releases it.
     */
    public void setLockOperation(LockOperation lockOperation) {
        this.lockOperation = lockOperation;
    }

    public String getStoreName() {
        return storeName;
    }

    /**
     * The name of the Dapr lock store component of the lock operation. Required for the lock operation.
     */
    public void setStoreName(String storeName) {
        this.storeName = storeName;
    }

    public String getResourceId() {
        return resourceId;
    }

    /**
     * The ID of the resource to lock or unlock with the lock operation. Required for the lock operation.
     */
    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    public String getLockOwner() {
        return lockOwner;
    }

    /**
     * The ID of the owner of the lock: only the owner that acquired the lock can unlock it. Required for the lock
     * operation.
     */
    public void setLockOwner(String lockOwner) {
        this.lockOwner = lockOwner;
    }

    public Integer getExpiryInSeconds() {
        return expiryInSeconds;
    }

    /**
     * The time in seconds after which the lock expires, if not unlocked before. Required for the tryLock lock
     * operation.
     */
    public void setExpiryInSeconds(Integer expiryInSeconds) {
        this.expiryInSeconds = expiryInSeconds;
    }

    public WorkflowOperation getWorkflowOperation() {
        return workflowOperation;
    }

    /**
     * The operation of the workflow client: scheduleNew (start a new workflow instance), terminate, purge (delete the
     * state of a completed or terminated instance), suspend, resume, state (get the state of an instance),
     * waitForInstanceStart, waitForInstanceCompletion or raiseEvent (send an event to an instance).
     */
    public void setWorkflowOperation(WorkflowOperation workflowOperation) {
        this.workflowOperation = workflowOperation;
    }

    public String getWorkflowClass() {
        return workflowClass;
    }

    /**
     * The fully qualified name of the workflow class to start with the scheduleNew workflow operation: a class that
     * implements io.dapr.workflows.Workflow and is registered in the workflow runtime. Required for scheduleNew.
     */
    public void setWorkflowClass(String workflowClass) {
        this.workflowClass = workflowClass;
    }

    public String getWorkflowVersion() {
        return workflowVersion;
    }

    /**
     * The version of the workflow to start with the scheduleNew workflow operation.
     */
    public void setWorkflowVersion(String workflowVersion) {
        this.workflowVersion = workflowVersion;
    }

    public String getWorkflowInstanceId() {
        return workflowInstanceId;
    }

    /**
     * The ID of the workflow instance. For scheduleNew it is the ID of the new instance, and the Dapr client generates
     * a random UUID when it is not set; the other workflow operations require it.
     */
    public void setWorkflowInstanceId(String workflowInstanceId) {
        this.workflowInstanceId = workflowInstanceId;
    }

    public Instant getWorkflowStartTime() {
        return workflowStartTime;
    }

    /**
     * The time at which the scheduleNew workflow operation starts the new workflow instance. When not set, the instance
     * starts right away.
     */
    public void setWorkflowStartTime(Instant workflowStartTime) {
        this.workflowStartTime = workflowStartTime;
    }

    public String getReason() {
        return reason;
    }

    /**
     * The reason for suspending or resuming the workflow instance. Required for the suspend and resume workflow
     * operations.
     */
    public void setReason(String reason) {
        this.reason = reason;
    }

    public boolean isGetWorkflowIO() {
        return getWorkflowIO;
    }

    /**
     * Whether the state, waitForInstanceStart and waitForInstanceCompletion workflow operations also fetch the inputs,
     * outputs and custom status of the workflow instance.
     */
    public void setGetWorkflowIO(boolean getWorkflowIO) {
        this.getWorkflowIO = getWorkflowIO;
    }

    public Duration getTimeout() {
        return timeout;
    }

    /**
     * How long the waitForInstanceStart and waitForInstanceCompletion workflow operations wait for the workflow
     * instance to start or to complete, before they fail. Required for these operations.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public String getEventName() {
        return eventName;
    }

    /**
     * The name of the event to send to the workflow instance with the raiseEvent workflow operation. Event names are
     * case-insensitive.
     */
    public void setEventName(String eventName) {
        this.eventName = eventName;
    }

    public DaprConfiguration copy() {
        try {
            return (DaprConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
