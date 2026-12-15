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
package org.apache.camel.component.knative;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.cloudevents.CloudEvents;
import org.apache.camel.component.knative.spi.KnativeEnvironment;
import org.apache.camel.component.knative.spi.KnativeSinkBinding;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class KnativeConfiguration implements Cloneable {
    @UriParam(description = "The Knative environment: the resources (channels, endpoints and events) that the endpoints look"
                            + " up by type and name, each with the URL to send to or the path to receive on. When not set,"
                            + " the component loads it from environmentPath, else from the CAMEL_KNATIVE_CONFIGURATION"
                            + " environment variable (the JSON itself, or a file: or classpath: location), else uses the"
                            + " single KnativeEnvironment bean in the registry. KnativeResource beans in the registry are"
                            + " looked up as well.")
    private KnativeEnvironment environment;
    @UriParam(description = "The Knative SinkBinding that the producer sends to. Knative injects the URL of the sink into the"
                            + " bound workload as the K_SINK environment variable (read as the property k.sink) and the"
                            + " CloudEvents overrides as K_CE_OVERRIDES (property k.ce.overrides); the component adds a sink"
                            + " resource with that URL and with the name, type, object kind and API version of the binding to"
                            + " the Knative environment. The producer health check is DOWN while K_SINK is not set. Only the"
                            + " component configuration adds the resource: set on an endpoint, only the health check uses it.")
    private KnativeSinkBinding sinkBinding;
    @UriParam(description = "The name of the resource to look up in the Knative environment, for every endpoint of the"
                            + " component, in place of the name in the endpoint URI. For an endpoint of type event, it is also"
                            + " the CloudEvents type that the consumer accepts.")
    private String typeId;
    @UriParam(defaultValue = "1.0", enums = "1.0,1.0.1,1.0.2",
              description = "The version of the CloudEvents specification. The producer, and the consumer reply with"
                            + " replyWithCloudEvent, send it as the ce-specversion attribute when the CamelCloudEventVersion"
                            + " header is not set. All the versions use the attributes of CloudEvents 1.0.")
    private String cloudEventsSpecVersion = CloudEvents.v1_0.version();
    @UriParam(defaultValue = "org.apache.camel.event",
              description = "The CloudEvents type (ce-type) of the events that the producer sends, and of the consumer reply"
                            + " with replyWithCloudEvent, when neither the CamelCloudEventType header nor the event type of the"
                            + " resource in the Knative environment sets one. An endpoint of type event with a name in the URI"
                            + " sends that name as the type instead.")
    private String cloudEventsType = "org.apache.camel.event";
    @UriParam(prefix = "transport.",
              description = "Options of the transport (camel-knative-http), with the transport. prefix, set on the HTTP"
                            + " consumer and producer that the transport creates, for example transport.maxBodySize or"
                            + " transport.basePath of the consumer. Set on the component, they also configure the transport"
                            + " factories that the component discovers. Unknown options are ignored.")
    private Map<String, Object> transportOptions;
    @UriParam(prefix = "filter.",
              description = "Filters of the consumer, with the filter. prefix: the consumer accepts only the HTTP requests"
                            + " where every named header equals the value or matches it as a Java regular expression. The name"
                            + " is a Camel CloudEvents header, such as CamelCloudEventSource (which checks the ce-source HTTP"
                            + " header), or an HTTP header name. A request that does not match goes to the next consumer on the same"
                            + " path. A structured-mode event (Content-Type application/cloudevents+json) has no ce-* HTTP"
                            + " headers, so a filter on a CloudEvents attribute does not accept it.")
    private Map<String, String> filters;
    @UriParam(prefix = "ce.override.",
              description = "CloudEvents attributes to set on the events that the producer sends, and on the consumer reply"
                            + " with replyWithCloudEvent, with the ce.override. prefix. The name is the HTTP header of the"
                            + " attribute, such as ce-type or ce-source (a camelCase name such as ceSource becomes ce-source),"
                            + " and the value replaces the one of the message headers or of the defaults. A value can use"
                            + " property placeholders.")
    private Map<String, String> ceOverride;
    @UriParam(label = "advanced",
              description = "The API version of the Kubernetes object of the resource, such as eventing.knative.dev/v1 for a"
                            + " broker. When set, the endpoint uses only the resources of the Knative environment with this"
                            + " objectApiVersion (or knative.apiVersion metadata).")
    private String apiVersion;
    @UriParam(label = "advanced",
              description = "The kind of the Kubernetes object of the resource, such as Broker or InMemoryChannel. When set,"
                            + " the endpoint uses only the resources of the Knative environment with this objectKind (or"
                            + " knative.kind metadata).")
    private String kind;
    @UriParam(label = "advanced",
              description = "The name of the Kubernetes object of the resource, such as the name of the broker. When set, the"
                            + " endpoint uses only the resources of the Knative environment with this objectName (or"
                            + " knative.name metadata). The producer of an endpoint of type event also looks up the resource"
                            + " by this name, as the name in its URI is the CloudEvents type.")
    private String name;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer replies with a CloudEvent: as the producer does, the reply gets the ce-*"
                            + " HTTP headers from the CamelCloudEvent headers (those of the received event unless the route"
                            + " changes them), the cloudEventsType and the ceOverride options. A Knative broker publishes such"
                            + " a reply as a new event, so give it another type (for example with ceOverride) or the consumer"
                            + " may receive its own reply again; an endpoint of type event replies with the type in its URI,"
                            + " the type it consumes. When false, the reply does not get the CloudEvents attributes. Needs"
                            + " reply.")
    private boolean replyWithCloudEvent;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the consumer sends the message headers and body back in the HTTP response. When false,"
                            + " it answers 204 No Content without a body (or the error status when the exchange failed). When"
                            + " not set, the reply setting of the resource in the Knative environment applies, which is true"
                            + " by default.")
    private Boolean reply;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to leave the stack trace out of the response when the exchange failed: the consumer"
                            + " answers the error status (500 unless the CamelHttpResponseCode header sets one) with an empty"
                            + " body. When false, the body is the stack trace as text/plain. Applies only with reply.")
    private boolean muteException = true;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether the consumer routes each request synchronously. When true, the route runs on a thread of the"
                            + " Vert.x worker pool, which waits until the route is complete, so the size of the worker pool limits"
                            + " how many requests are routed at the same time. When false, the route starts on a worker thread"
                            + " with the asynchronous routing engine, and the worker thread is free as soon as the route continues"
                            + " on another thread (such as an asynchronous producer), so the worker pool no longer limits the"
                            + " requests in flight. Keep it false for a route that calls an asynchronous producer using the same"
                            + " Vert.x as the HTTP server (such as vertx-http in Camel Quarkus): with true, such requests can"
                            + " occupy every worker thread while their producers need a worker thread to complete, and then no"
                            + " request completes. (currently only supported by camel-knative-http)")
    private boolean synchronous;

    // ************************
    //
    // Properties
    //
    // ************************

    public KnativeEnvironment getEnvironment() {
        return environment;
    }

    /**
     * The Knative environment: the resources (channels, endpoints and events) that the endpoints look up by type and
     * name, each with the URL to send to or the path to receive on. When not set, the component loads it from
     * environmentPath, else from the CAMEL_KNATIVE_CONFIGURATION environment variable (the JSON itself, or a file: or
     * classpath: location), else uses the single KnativeEnvironment bean in the registry. KnativeResource beans in the
     * registry are looked up as well.
     */
    public void setEnvironment(KnativeEnvironment environment) {
        this.environment = environment;
    }

    public KnativeSinkBinding getSinkBinding() {
        return sinkBinding;
    }

    /**
     * The Knative SinkBinding that the producer sends to. Knative injects the URL of the sink into the bound workload
     * as the K_SINK environment variable (read as the property k.sink) and the CloudEvents overrides as K_CE_OVERRIDES
     * (property k.ce.overrides); the component adds a sink resource with that URL and with the name, type, object kind
     * and API version of the binding to the Knative environment. The producer health check is DOWN while K_SINK is not
     * set. Only the component configuration adds the resource: set on an endpoint, only the health check uses it.
     */
    public void setSinkBinding(KnativeSinkBinding sinkBinding) {
        this.sinkBinding = sinkBinding;
    }

    public String getTypeId() {
        return typeId;
    }

    /**
     * The name of the resource to look up in the Knative environment, for every endpoint of the component, in place of
     * the name in the endpoint URI. For an endpoint of type event, it is also the CloudEvents type that the consumer
     * accepts.
     */
    public void setTypeId(String typeId) {
        this.typeId = typeId;
    }

    public boolean isReplyWithCloudEvent() {
        return replyWithCloudEvent;
    }

    /**
     * Whether the consumer replies with a CloudEvent: as the producer does, the reply gets the ce-* HTTP headers from
     * the CamelCloudEvent headers (those of the received event unless the route changes them), the cloudEventsType and
     * the ceOverride options. A Knative broker publishes such a reply as a new event, so give it another type (for
     * example with ceOverride) or the consumer may receive its own reply again; an endpoint of type event replies with
     * the type in its URI, the type it consumes. When false, the reply does not get the CloudEvents attributes. Needs
     * reply.
     */
    public void setReplyWithCloudEvent(boolean replyWithCloudEvent) {
        this.replyWithCloudEvent = replyWithCloudEvent;
    }

    public String getCloudEventsSpecVersion() {
        return cloudEventsSpecVersion;
    }

    /**
     * The version of the CloudEvents specification. The producer, and the consumer reply with replyWithCloudEvent, send
     * it as the ce-specversion attribute when the CamelCloudEventVersion header is not set. All the versions use the
     * attributes of CloudEvents 1.0.
     */
    public void setCloudEventsSpecVersion(String cloudEventsSpecVersion) {
        this.cloudEventsSpecVersion = cloudEventsSpecVersion;
    }

    public String getCloudEventsType() {
        return cloudEventsType;
    }

    /**
     * The CloudEvents type (ce-type) of the events that the producer sends, and of the consumer reply with
     * replyWithCloudEvent, when neither the CamelCloudEventType header nor the event type of the resource in the
     * Knative environment sets one. An endpoint of type event with a name in the URI sends that name as the type
     * instead.
     */
    public void setCloudEventsType(String cloudEventsType) {
        this.cloudEventsType = cloudEventsType;
    }

    public Map<String, Object> getTransportOptions() {
        return transportOptions;
    }

    /**
     * Options of the transport (camel-knative-http), with the transport. prefix, set on the HTTP consumer and producer
     * that the transport creates, for example transport.maxBodySize or transport.basePath of the consumer. Set on the
     * component, they also configure the transport factories that the component discovers. Unknown options are ignored.
     */
    public void setTransportOptions(Map<String, Object> transportOptions) {
        this.transportOptions = new HashMap<>(transportOptions);
    }

    /**
     * Add a transport option.
     */
    public void addTransportOptions(String key, Object value) {
        if (this.transportOptions == null) {
            this.transportOptions = new HashMap<>();
        }

        this.transportOptions.put(key, value);
    }

    public Map<String, String> getFilters() {
        return filters;
    }

    /**
     * Filters of the consumer, with the filter. prefix: the consumer accepts only the HTTP requests where every named
     * header equals the value or matches it as a Java regular expression. The name is a Camel CloudEvents header, such
     * as CamelCloudEventSource (which checks the ce-source HTTP header), or an HTTP header name. A request that does
     * not match goes to the next consumer on the same path. A structured-mode event (Content-Type
     * application/cloudevents+json) has no ce-* HTTP headers, so a filter on a CloudEvents attribute does not accept
     * it.
     */
    public void setFilters(Map<String, String> filters) {
        this.filters = new HashMap<>(filters);
    }

    public Map<String, String> getCeOverride() {
        return ceOverride;
    }

    /**
     * CloudEvents attributes to set on the events that the producer sends, and on the consumer reply with
     * replyWithCloudEvent, with the ce.override. prefix. The name is the HTTP header of the attribute, such as ce-type
     * or ce-source (a camelCase name such as ceSource becomes ce-source), and the value replaces the one of the message
     * headers or of the defaults. A value can use property placeholders.
     */
    public void setCeOverride(Map<String, String> ceOverride) {
        this.ceOverride = new HashMap<>(ceOverride);
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The API version of the Kubernetes object of the resource, such as eventing.knative.dev/v1 for a broker. When set,
     * the endpoint uses only the resources of the Knative environment with this objectApiVersion (or knative.apiVersion
     * metadata).
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getKind() {
        return kind;
    }

    /**
     * The kind of the Kubernetes object of the resource, such as Broker or InMemoryChannel. When set, the endpoint uses
     * only the resources of the Knative environment with this objectKind (or knative.kind metadata).
     */
    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the Kubernetes object of the resource, such as the name of the broker. When set, the endpoint uses
     * only the resources of the Knative environment with this objectName (or knative.name metadata). The producer of an
     * endpoint of type event also looks up the resource by this name, as the name in its URI is the CloudEvents type.
     */
    public void setName(String name) {
        this.name = name;
    }

    public Boolean getReply() {
        return reply;
    }

    /**
     * Whether the consumer sends the message headers and body back in the HTTP response. When false, it answers 204 No
     * Content without a body (or the error status when the exchange failed). When not set, the reply setting of the
     * resource in the Knative environment applies, which is true by default.
     */
    public void setReply(Boolean reply) {
        this.reply = reply;
    }

    public boolean isMuteException() {
        return muteException;
    }

    /**
     * Whether to leave the stack trace out of the response when the exchange failed: the consumer answers the error
     * status (500 unless the CamelHttpResponseCode header sets one) with an empty body. When false, the body is the
     * stack trace as text/plain. Applies only with reply.
     */
    public void setMuteException(boolean muteException) {
        this.muteException = muteException;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumer routes each request synchronously. When true, the route runs on a thread of the Vert.x
     * worker pool, which waits until the route is complete, so the size of the worker pool limits how many requests are
     * routed at the same time. When false, the route starts on a worker thread with the asynchronous routing engine,
     * and the worker thread is free as soon as the route continues on another thread (such as an asynchronous
     * producer), so the worker pool no longer limits the requests in flight. Keep it false for a route that calls an
     * asynchronous producer using the same Vert.x as the HTTP server (such as vertx-http in Camel Quarkus): with true,
     * such requests can occupy every worker thread while their producers need a worker thread to complete, and then no
     * request completes. (currently only supported by camel-knative-http)
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    // ************************
    //
    // Cloneable
    //
    // ************************

    public KnativeConfiguration copy() {
        try {
            return (KnativeConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
