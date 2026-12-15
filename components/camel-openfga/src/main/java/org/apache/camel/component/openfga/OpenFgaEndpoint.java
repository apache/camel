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
package org.apache.camel.component.openfga;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import javax.net.ssl.SSLContext;

import dev.openfga.sdk.api.client.OpenFgaClient;
import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Check authorization against an OpenFGA store, list and read its relationships, and write or delete relationship
 * tuples.
 */
@UriEndpoint(firstVersion = "4.23.0", scheme = "openfga", title = "OpenFGA",
             syntax = "openfga:operation", category = { Category.SECURITY },
             headersClass = OpenFgaConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.LIST,
                                   javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>",
                                   description = "readChanges: one ordered page of change Maps, acknowledged after successful page processing"),
           producerIn = @BodyType(value = Carrier.ANY, dependsOn = "object",
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "batchCheck",
                                                         carriers = {
                                                                 Carrier.LIST, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "operation", value = "writeTuples",
                                                         carriers = { Carrier.MAP, Carrier.LIST, Carrier.POJO }),
                                          @BodyType.When(option = "operation", value = "deleteTuples",
                                                         carriers = { Carrier.MAP, Carrier.LIST, Carrier.POJO }),
                                          @BodyType.When(option = "operation", value = "write", carriers = Carrier.MAP) },
                                  description = "batchCheck: the objects to check, as a List or comma-separated text."
                                                + " writeTuples and deleteTuples: a Map with user, relation and object, a"
                                                + " ClientTupleKey, or a List of them, used only when none of user,"
                                                + " relation and object is configured; text fails, unmarshal JSON first."
                                                + " write: a Map containing writes/deletes collections of Maps with exactly"
                                                + " user, relation and object entries. Other operations do not read the body"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "check",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "batchCheck", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.lang.String>"),
                                           @BodyType.When(option = "operation", value = "listObjects",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.lang.String>"),
                                           @BodyType.When(option = "operation", value = "streamedListObjects",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.apache.camel.component.openfga.OpenFgaObjectIterator"),
                                           @BodyType.When(option = "operation", value = "listRelations",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.lang.String>"),
                                           @BodyType.When(option = "operation", value = "listUsers", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.lang.String>"),
                                           @BodyType.When(option = "operation", value = "readTuples",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>"),
                                           @BodyType.When(option = "operation", value = "readChanges",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<java.util.Map<java.lang.String, java.lang.Object>>"),
                                           @BodyType.When(option = "operation", value = "expand",
                                                          carriers = { Carrier.POJO, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "writeTuples",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "deleteTuples",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "write",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "check, writeTuples, deleteTuples and write keep the body: the verdict is in the"
                                                 + " CamelOpenFgaAllowed header, the count in CamelOpenFgaWrittenTuples or"
                                                 + " CamelOpenFgaDeletedTuples. batchCheck: the allowed objects of the body;"
                                                 + " listObjects, listRelations and listUsers: a List of String identifiers;"
                                                 + " streamedListObjects: a closeable OpenFgaObjectIterator; readTuples and"
                                                 + " readChanges: a List of Maps with user, relation, object and timestamp"
                                                 + " (and operation for a change); expand: the UsersetTree, or null when the"
                                                 + " object or relation does not resolve"))
public class OpenFgaEndpoint extends ScheduledPollEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(OpenFgaEndpoint.class);

    @UriPath(description = "The operation to perform. The operation is taken from the endpoint only: it is deliberately"
                           + " not overridable by a message header, so that an inbound message cannot turn a check into"
                           + " a tuple write, nor a check for one relation into a check for a weaker one.")
    @Metadata(required = true)
    private OpenFgaOperation operation;

    @UriParam
    private OpenFgaConfiguration configuration;

    private volatile OpenFgaAuthorizer authorizer;
    private volatile SSLContext sslContext;
    private volatile OffsetDateTime startTime;
    private OpenFgaStreamingClient streamingClient;
    private boolean ownedStreamingClient;

    public OpenFgaEndpoint(final String uri, final Component component, final OpenFgaConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        OpenFgaClient client = configuration.getOpenFgaClient();
        if (client == null) {
            if (ObjectHelper.isEmpty(configuration.getStoreId())) {
                throw new IllegalArgumentException(
                        "storeId is required: it names the OpenFGA store holding the relationship tuples and the"
                                                   + " authorization model, as returned by 'fga store create'");
            }
            warnAboutUnpinnedModel();
            sslContext = createSslContext();
            client = OpenFgaClientFactory.createClient(configuration, sslContext);
        }
        this.startTime = parseStartTime();
        validateOperationOptions();
        if (operation == OpenFgaOperation.streamedListObjects) {
            require(configuration.getStoreId(), "storeId", "names the store to stream objects from");
            if (configuration.getReadTimeout() <= 0 || configuration.getStreamMaxResults() <= 0
                    || configuration.getStreamMaxLineLength() <= 0) {
                throw new IllegalArgumentException(
                        "Streaming readTimeout, streamMaxResults and streamMaxLineLength must be positive");
            }
            streamingClient = configuration.getStreamingClient();
            if (streamingClient == null) {
                if (configuration.getOpenFgaClient() != null) {
                    throw new IllegalArgumentException(
                            "streamedListObjects with an injected OpenFgaClient requires streamingClient");
                }
                streamingClient = OpenFgaClientFactory.createStreamingClient(configuration, sslContext);
                ownedStreamingClient = true;
            }
        }
        authorizer = new OpenFgaAuthorizer(client, configuration, getCamelContext());
    }

    /**
     * Fails fast on an operation that was given nothing to work with, rather than letting the first exchange discover
     * it - a missing {@code relation} on a check would otherwise surface as a deny, which looks exactly like a policy
     * decision and is a thoroughly misleading thing to debug.
     */
    private void validateOperationOptions() {
        if (operation == OpenFgaOperation.batchCheck && configuration.getBatchCheckMode() == OpenFgaBatchCheckMode.server) {
            if (configuration.getMaxBatchSize() < 1 || configuration.getMaxBatchSize() > 50) {
                throw new IllegalArgumentException("maxBatchSize must be between 1 and 50 for server batch checks");
            }
            if (configuration.getMaxParallelRequests() < 1) {
                throw new IllegalArgumentException("maxParallelRequests must be at least 1 for server batch checks");
            }
        }
        if ((operation == OpenFgaOperation.writeTuples || operation == OpenFgaOperation.write)
                && configuration.getOnDuplicate() == null) {
            throw new IllegalArgumentException("onDuplicate must be error or ignore");
        }
        if ((operation == OpenFgaOperation.deleteTuples || operation == OpenFgaOperation.write)
                && configuration.getOnMissing() == null) {
            throw new IllegalArgumentException("onMissing must be error or ignore");
        }
        switch (operation) {
            case check, batchCheck -> {
                require(configuration.getUser(), "user", "names the subject to authorize");
                require(configuration.getRelation(), "relation", "names the permission to demand");
                if (operation == OpenFgaOperation.check) {
                    require(configuration.getObject(), "object", "names the resource being accessed");
                }
            }
            case listObjects, streamedListObjects -> {
                require(configuration.getUser(), "user", "names the subject to list objects for");
                require(configuration.getRelation(), "relation", "names the relation to list objects through");
                require(configuration.getType(), "type", "names the object type to enumerate");
            }
            case listRelations -> {
                require(configuration.getUser(), "user", "names the subject to list relations for");
                require(configuration.getObject(), "object", "names the object to list relations on");
                require(configuration.getRelations(), "relations", "lists the relations to ask about");
            }
            case listUsers -> {
                require(configuration.getObject(), "object", "names the object to list users of");
                require(configuration.getRelation(), "relation", "names the relation to list users for");
            }
            case expand -> {
                require(configuration.getObject(), "object", "names the object whose relation is expanded");
                require(configuration.getRelation(), "relation", "names the relation to expand");
            }
            default -> {
                // writeTuples, deleteTuples and write take their tuples from the message body, falling back to the
                // user/relation/object triple; readTuples treats user, relation and object as an optional filter and
                // readChanges needs nothing at all - so none of them has anything that must be configured up front
            }
        }
    }

    private void require(String value, String option, String purpose) {
        if (ObjectHelper.isEmpty(value)) {
            throw new IllegalArgumentException(
                    option + " is required for the " + operation + " operation: it " + purpose);
        }
    }

    /**
     * Parses {@code startTime} when the endpoint starts, so a malformed timestamp stops the route rather than failing
     * the first exchange that happens to reach a readChanges.
     */
    private OffsetDateTime parseStartTime() {
        if (ObjectHelper.isEmpty(configuration.getStartTime())) {
            return null;
        }
        try {
            return OffsetDateTime.parse(configuration.getStartTime());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(
                    "startTime '" + configuration.getStartTime() + "' is not an ISO-8601 timestamp, for example"
                                               + " 2026-10-01T00:00:00Z",
                    e);
        }
    }

    /**
     * The parsed {@code startTime}, or null when none was configured.
     */
    OffsetDateTime getStartTime() {
        return startTime;
    }

    /**
     * An endpoint without a pinned {@code authorizationModelId} evaluates against whatever model the store considers
     * latest, which moves the moment somebody writes a new one. That is a reasonable default for getting started and a
     * poor one in production, and it is invisible in the route, so say it once at startup.
     */
    private void warnAboutUnpinnedModel() {
        if (ObjectHelper.isEmpty(configuration.getAuthorizationModelId())) {
            LOG.warn("authorizationModelId is not set on {}: OpenFGA will evaluate against store {}'s latest"
                     + " authorization model, which changes as soon as a new model is written. Pin the model id in"
                     + " production so that a model rollout is a deliberate configuration change.",
                    getEndpointKey(), configuration.getStoreId());
        }
    }

    /**
     * Resolves the endpoint's TLS configuration, falling back to the context's global one when the component opts in.
     */
    private SSLContext createSslContext() throws Exception {
        SSLContextParameters ssl = configuration.getSslContextParameters();
        if (ssl == null) {
            ssl = getComponent().retrieveGlobalSslContextParameters();
        }
        return ssl != null ? ssl.createSSLContext(getCamelContext()) : null;
    }

    /**
     * The TLS configuration the authorization call resolved to, so the producer's readiness check probes the server the
     * same way rather than failing a handshake the authorization call passes.
     */
    SSLContext getSslContext() {
        return sslContext;
    }

    @Override
    protected void doStop() throws Exception {
        // the SDK holds one HttpClient for the life of its client and offers nothing to close it with, so that one is
        // only a reference to drop; the streaming client is ours when the endpoint built it, and its HttpClient is shut
        // down, which Java 21 allows
        if (ownedStreamingClient && streamingClient != null) {
            streamingClient.close();
        }
        streamingClient = null;
        ownedStreamingClient = false;
        authorizer = null;
        super.doStop();
    }

    @Override
    public OpenFgaComponent getComponent() {
        return (OpenFgaComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new OpenFgaProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (operation != OpenFgaOperation.readChanges) {
            throw new UnsupportedOperationException("Only readChanges supports an OpenFGA consumer");
        }
        if (configuration.getCheckpointRepository() == null) {
            throw new IllegalArgumentException("A durable checkpointRepository is required for a readChanges consumer");
        }
        require(configuration.getCheckpointKey(), "checkpointKey", "identifies the durable change-log cursor");
        if (configuration.getChangePollTimeout() <= 0) {
            throw new IllegalArgumentException("changePollTimeout must be positive");
        }
        if (configuration.getPageSize() != null && configuration.getPageSize() <= 0) {
            throw new IllegalArgumentException("pageSize must be positive");
        }
        if (ObjectHelper.isNotEmpty(configuration.getContinuationToken())) {
            throw new IllegalArgumentException(
                    "A readChanges consumer resumes from checkpointRepository, not continuationToken");
        }
        OpenFgaConsumer consumer = new OpenFgaConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    public OpenFgaOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform. The operation is taken from the endpoint only: it is deliberately not overridable by a
     * message header, so that an inbound message cannot turn a check into a tuple write, nor a check for one relation
     * into a check for a weaker one.
     */
    public void setOperation(OpenFgaOperation operation) {
        this.operation = operation;
    }

    /**
     * The endpoint configuration.
     */
    public OpenFgaConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(OpenFgaConfiguration configuration) {
        this.configuration = configuration;
    }

    OpenFgaStreamingClient getStreamingClient() {
        return streamingClient;
    }

    OpenFgaAuthorizer getAuthorizer() {
        return authorizer;
    }
}
