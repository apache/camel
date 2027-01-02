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
package org.apache.camel.component.hazelcast;

import com.hazelcast.cluster.Member;
import com.hazelcast.core.HazelcastInstance;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * The hazelcast component allows you to work with the Hazelcast distributed data grid / cache.
 */
public abstract class HazelcastDefaultEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    protected HazelcastCommand command;
    @UriPath(description = "The name of the Hazelcast data structure: the map, multimap, replicated map, list, set,"
                           + " queue, topic, ringbuffer or PN counter, or the queue of hazelcast-seda. hazelcast-instance"
                           + " does not use it.")
    @Metadata(required = true)
    protected String cacheName;
    @UriParam(description = "The Hazelcast instance to use. It takes precedence over hazelcastInstanceName,"
                            + " hazelcastConfig, hazelcastConfigUri and the hazelcastInstance option of the component."
                            + " Camel does not shut it down.")
    protected HazelcastInstance hazelcastInstance;
    @UriParam(description = "The name of a Hazelcast instance that is already running in this JVM: a member, or a client"
                            + " when hazelcastMode is client. It takes precedence over hazelcastConfig and"
                            + " hazelcastConfigUri. When no instance has this name, Camel starts one from"
                            + " hazelcastConfig or hazelcastConfigUri, and the endpoint fails when neither is set.")
    protected String hazelcastInstanceName;
    @UriParam(description = "The operation to perform when the message has no CamelHazelcastOperationType header."
                            + " Each data structure supports only some of the operations, and another one fails."
                            + " hazelcast-queue uses add and hazelcast-topic publish when it is not set, and the"
                            + " producers of the other data structures fail without an operation. hazelcast-seda and"
                            + " hazelcast-instance do not use it.")
    private HazelcastOperation defaultOperation;
    @UriParam(description = "The location of a Hazelcast XML configuration file (a client configuration when"
                            + " hazelcastMode is client), from which Camel starts a Hazelcast instance for the endpoint."
                            + " A member configuration that sets an instance name reuses the running member of that"
                            + " name. The file is on the classpath by default; use the file: prefix for a file. Used only"
                            + " when neither hazelcastInstance nor hazelcastInstanceName gives an instance, and when"
                            + " hazelcastConfig is not set.")
    @Metadata(supportFileReference = true)
    private String hazelcastConfigUri;

    protected HazelcastDefaultEndpoint(HazelcastInstance hazelcastInstance, String endpointUri, Component component) {
        this(hazelcastInstance, endpointUri, component, null);
    }

    protected HazelcastDefaultEndpoint(HazelcastInstance hazelcastInstance, String endpointUri, Component component,
                                       String cacheName) {
        super(endpointUri, component);
        this.cacheName = cacheName;
        this.hazelcastInstance = hazelcastInstance;
    }

    @Override
    public String getServiceUrl() {
        var members = hazelcastInstance.getCluster().getMembers();
        if (!members.isEmpty()) {
            Member member = members.iterator().next();
            String host = member.getAddress().getHost();
            int port = member.getAddress().getPort();
            return host + ":" + port;
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "hazelcast";
    }

    @Override
    public abstract Consumer createConsumer(Processor processor) throws Exception;

    @Override
    public abstract Producer createProducer() throws Exception;

    public HazelcastCommand getCommand() {
        return command;
    }

    /**
     * What operation to perform.
     */
    public void setCommand(HazelcastCommand command) {
        this.command = command;
    }

    public String getCacheName() {
        return cacheName;
    }

    /**
     * The name of the Hazelcast data structure: the map, multimap, replicated map, list, set, queue, topic, ringbuffer
     * or PN counter, or the queue of hazelcast-seda. hazelcast-instance does not use it.
     */
    public void setCacheName(String cacheName) {
        this.cacheName = cacheName;
    }

    public HazelcastInstance getHazelcastInstance() {
        return hazelcastInstance;
    }

    /**
     * The Hazelcast instance to use. It takes precedence over hazelcastInstanceName, hazelcastConfig,
     * hazelcastConfigUri and the hazelcastInstance option of the component. Camel does not shut it down.
     */
    public void setHazelcastInstance(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = hazelcastInstance;
    }

    public String getHazelcastInstanceName() {
        return hazelcastInstanceName;
    }

    /**
     * The name of a Hazelcast instance that is already running in this JVM: a member, or a client when hazelcastMode is
     * client. It takes precedence over hazelcastConfig and hazelcastConfigUri. When no instance has this name, Camel
     * starts one from hazelcastConfig or hazelcastConfigUri, and the endpoint fails when neither is set.
     */
    public void setHazelcastInstanceName(String hazelcastInstanceName) {
        this.hazelcastInstanceName = hazelcastInstanceName;
    }

    /**
     * The operation to perform when the message has no CamelHazelcastOperationType header. Each data structure supports
     * only some of the operations, and another one fails. hazelcast-queue uses add and hazelcast-topic publish when it
     * is not set, and the producers of the other data structures fail without an operation. hazelcast-seda and
     * hazelcast-instance do not use it.
     */
    public void setDefaultOperation(HazelcastOperation defaultOperation) {
        this.defaultOperation = defaultOperation;
    }

    public HazelcastOperation getDefaultOperation() {
        return defaultOperation;
    }

    public String getHazelcastConfigUri() {
        return hazelcastConfigUri;
    }

    /**
     * The location of a Hazelcast XML configuration file (a client configuration when hazelcastMode is client), from
     * which Camel starts a Hazelcast instance for the endpoint. A member configuration that sets an instance name
     * reuses the running member of that name. The file is on the classpath by default; use the file: prefix for a file.
     * Used only when neither hazelcastInstance nor hazelcastInstanceName gives an instance, and when hazelcastConfig is
     * not set.
     */
    public void setHazelcastConfigUri(String hazelcastConfigUri) {
        this.hazelcastConfigUri = hazelcastConfigUri;
    }
}
