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
              description = "The HTTP method of the invokeService operation, in upper case: GET, POST, PUT, DELETE,"
                            + " PATCH, HEAD, CONNECT, OPTIONS or TRACE. Not used when an HttpExtension is set with"
                            + " the httpExtension option or the CamelDaprHttpExtension header.")
    private String verb = "POST";
    @UriParam(label = "producer",
              description = "The HttpExtension (HTTP method, query parameters and HTTP headers) of the invokeService"
                            + " operation. A text value is converted to the HttpExtension constant of that HTTP"
                            + " method, without query parameters or HTTP headers: GET, POST, PUT, DELETE, HEAD,"
                            + " CONNECT, OPTIONS or TRACE (any case), and NONE for any other value. When set, the"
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
                            + " get configuration items (producer) or to subscribe to their changes (consumer).")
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

    public void setOperation(DaprOperation operation) {
        this.operation = operation;
    }

    /**
     * The <b>client</b>
     */
    public DaprClient getClient() {
        return client;
    }

    public void setClient(DaprClient client) {
        this.client = client;
    }

    /**
     * The <b>preview client</b>
     */
    public DaprPreviewClient getPreviewClient() {
        return previewClient;
    }

    public void setPreviewClient(DaprPreviewClient previewClient) {
        this.previewClient = previewClient;
    }

    /**
     * The <b>preview client</b>
     */
    public DaprWorkflowClient getWorkflowClient() {
        return workflowClient;
    }

    public void setWorkflowClient(DaprWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    /**
     * The <b>target service</b> to invoke.
     * <p>
     * This can be one of the following:
     * <ul>
     * <li>A Dapr App ID</li>
     * <li>A named HTTPEndpoint resource</li>
     * <li>A fully qualified domain name (FQDN) or public URL</li>
     * </ul>
     */
    public String getServiceToInvoke() {
        return serviceToInvoke;
    }

    public void setServiceToInvoke(String serviceToInvoke) {
        this.serviceToInvoke = serviceToInvoke;
    }

    /**
     * The <b>method or route</b> to invoke on the target service.
     * <p>
     * This defines the specific method or endpoint to invoke on the target service, such as a method name or route
     * path.
     */
    public String getMethodToInvoke() {
        return methodToInvoke;
    }

    public void setMethodToInvoke(String methodToInvoke) {
        this.methodToInvoke = methodToInvoke;
    }

    /**
     * The <b>HTTP verb</b> to use for service invocation.
     * <p>
     * This defines the type of HTTP request to send when invoking the service method. Defaults to POST.
     */
    public String getVerb() {
        return verb;
    }

    public void setVerb(String verb) {
        this.verb = verb;
    }

    /**
     * The <b>HttpExtension</b> to use for service invocation.
     * <p>
     * Minimal HttpExtension object without query parameters and headers. Takes precedence over defined verb, query
     * parameter and headers.
     */
    public HttpExtension getHttpExtension() {
        return httpExtension;
    }

    public void setHttpExtension(HttpExtension httpExtension) {
        this.httpExtension = httpExtension;
    }

    /**
     * The <b>state operation</b> to perform on the state store. enums: save, saveBulk, get, getBulk, delete,
     * executeTransaction
     */
    public StateOperation getStateOperation() {
        return stateOperation;
    }

    public void setStateOperation(StateOperation stateOperation) {
        this.stateOperation = stateOperation;
    }

    /**
     * The name of the Dapr <b>state store</b> to interact with.
     * <p>
     * Required for all state management operations.
     */
    public String getStateStore() {
        return stateStore;
    }

    public void setStateStore(String stateStore) {
        this.stateStore = stateStore;
    }

    /**
     * The name of the Dapr <b>secret store</b> to interact with.
     * <p>
     * Required for all secret management operations.
     */
    public String getSecretStore() {
        return secretStore;
    }

    public void setSecretStore(String secretStore) {
        this.secretStore = secretStore;
    }

    /**
     * The name of the Dapr <b>configuration store</b> to interact with.
     * <p>
     * Required for all configuration management operations.
     */
    public String getConfigStore() {
        return configStore;
    }

    public void setConfigStore(String configStore) {
        this.configStore = configStore;
    }

    /**
     * The key used to identify the <b>state/secret object</b> within the specified state/secret store.
     * <p>
     * Required for all state management operations.
     */
    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    /**
     * Additional key-value pairs to pass to the Dapr building block.
     */
    public Map<String, String> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, String> metadata) {
        this.metadata = metadata;
    }

    /**
     * Whether the <b>CamelDaprSecretStore</b>, <b>CamelDaprKey</b> and <b>CamelDaprMetadata</b> headers may override
     * the secret store, the key and the metadata of the endpoint for the secret operation.
     */
    public boolean isAllowSecretStoreAndKeyFromHeaders() {
        return allowSecretStoreAndKeyFromHeaders;
    }

    public void setAllowSecretStoreAndKeyFromHeaders(boolean allowSecretStoreAndKeyFromHeaders) {
        this.allowSecretStoreAndKeyFromHeaders = allowSecretStoreAndKeyFromHeaders;
    }

    /**
     * ETag used for <b>optimistic concurrency</b> during state save or delete operations.
     * <p>
     * Ensures the operation is applied only if the ETag matches the current state version.
     */
    public String getETag() {
        return eTag;
    }

    public void setETag(String eTag) {
        this.eTag = eTag;
    }

    /**
     * <b>Concurrency</b> mode to use with state operations.
     * <p>
     * 'FIRST_WRITE' enforces that only the first write succeeds 'LAST_WRITE' allows the latest write to overwrite
     * previous versions
     */
    public Concurrency getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(Concurrency concurrency) {
        this.concurrency = concurrency;
    }

    /**
     * <b>Consistency</b> level to use with state operations.
     * <p>
     * 'EVENTUAL' allows for faster, potentially out-of-order writes 'STRONG' ensures writes are immediately visible and
     * consistent
     */
    public Consistency getConsistency() {
        return consistency;
    }

    public void setConsistency(Consistency consistency) {
        this.consistency = consistency;
    }

    /**
     * The name of the Dapr <b>Pub/Sub component</b> to use.
     *
     * <p>
     * This identifies which underlying messaging system Dapr will interact with for publishing or subscribing to
     * events.
     */
    public String getPubSubName() {
        return pubSubName;
    }

    public void setPubSubName(String pubSubName) {
        this.pubSubName = pubSubName;
    }

    /**
     * The name of the <b>topic</b> to subscribe to.
     *
     * <p>
     * The topic must exist in the Pub/Sub component configured under the given pubsubName.
     */
    public String getTopic() {
        return topic;
    }

    public void setTopic(String topic) {
        this.topic = topic;
    }

    /**
     * The <b>content type</b> for the Pub/Sub component to use.
     */
    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    /**
     * The <b>name</b> of the Dapr binding to invoke.
     */
    public String getBindingName() {
        return bindingName;
    }

    public void setBindingName(String bindingName) {
        this.bindingName = bindingName;
    }

    /**
     * The <b>operation</b> to perform on the binding.
     */
    public String getBindingOperation() {
        return bindingOperation;
    }

    public void setBindingOperation(String bindingOperation) {
        this.bindingOperation = bindingOperation;
    }

    /**
     * Comma separated list of <b>keys</b> for configuration operation.
     */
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

    public void setConfigKeys(String configKeys) {
        this.configKeys = configKeys;
    }

    /**
     * The <b>lock operation</b> to perform on the store. Required for DaprOperation.lock operation
     */
    public LockOperation getLockOperation() {
        return lockOperation;
    }

    public void setLockOperation(LockOperation lockOperation) {
        this.lockOperation = lockOperation;
    }

    /**
     * The lock <b>store name</b>
     */
    public String getStoreName() {
        return storeName;
    }

    public void setStoreName(String storeName) {
        this.storeName = storeName;
    }

    /**
     * The <b>resource Id</b> for the lock
     */
    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    /**
     * The <b>lock owner</b> identifier for the lock
     */
    public String getLockOwner() {
        return lockOwner;
    }

    public void setLockOwner(String lockOwner) {
        this.lockOwner = lockOwner;
    }

    /**
     * The <b>expiry time</b> in seconds for the lock
     */
    public Integer getExpiryInSeconds() {
        return expiryInSeconds;
    }

    public void setExpiryInSeconds(Integer expiryInSeconds) {
        this.expiryInSeconds = expiryInSeconds;
    }

    /**
     * The <b>workflow operation</b> to perform. Required for DaprOperation.workflow operation
     */
    public WorkflowOperation getWorkflowOperation() {
        return workflowOperation;
    }

    public void setWorkflowOperation(WorkflowOperation workflowOperation) {
        this.workflowOperation = workflowOperation;
    }

    /**
     * The FQCN of the <b>class</b> which implements io.dapr.workflows.Workflow
     */
    public String getWorkflowClass() {
        return workflowClass;
    }

    public void setWorkflowClass(String workflowClass) {
        this.workflowClass = workflowClass;
    }

    /**
     * The <b>version</b> of the workflow to start
     */
    public String getWorkflowVersion() {
        return workflowVersion;
    }

    public void setWorkflowVersion(String workflowVersion) {
        this.workflowVersion = workflowVersion;
    }

    /**
     * The <b>instance ID</b> of the workflow to start
     */
    public String getWorkflowInstanceId() {
        return workflowInstanceId;
    }

    public void setWorkflowInstanceId(String workflowInstanceId) {
        this.workflowInstanceId = workflowInstanceId;
    }

    /**
     * The <b>start time</b> of the new workflow
     */
    public Instant getWorkflowStartTime() {
        return workflowStartTime;
    }

    public void setWorkflowStartTime(Instant workflowStartTime) {
        this.workflowStartTime = workflowStartTime;
    }

    /**
     * <b>Reason</b> for suspending/resuming the workflow instance
     */
    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    /**
     * Set <b>true</b> to fetch the workflow instance's inputs, outputs, and custom status, or <b>false</b> to omit
     */
    public boolean isGetWorkflowIO() {
        return getWorkflowIO;
    }

    public void setGetWorkflowIO(boolean getWorkflowIO) {
        this.getWorkflowIO = getWorkflowIO;
    }

    /**
     * The amount of <b>time to wait for the workflow instance to start/complete
     */
    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    /**
     * The name of the <b>event</b>. Event names are case-insensitive
     */
    public String getEventName() {
        return eventName;
    }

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
