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
package org.apache.camel.component.openstack.swift;

import org.apache.camel.Category;
import org.apache.camel.Producer;
import org.apache.camel.component.openstack.common.AbstractOpenstackEndpoint;
import org.apache.camel.component.openstack.swift.producer.ContainerProducer;
import org.apache.camel.component.openstack.swift.producer.ObjectProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.openstack4j.core.transport.Config;

import static org.apache.camel.component.openstack.common.OpenstackConstants.SCHEME_SWIFT;

/**
 * Store and retrieve objects and manage containers in OpenStack Swift object storage.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = SCHEME_SWIFT, title = "OpenStack Swift", syntax = "openstack-swift:host",
             category = { Category.CONTAINER }, producerOnly = true, headersClass = SwiftConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "For create of an object the content: an InputStream, a File, a URL or a Payload of openstack4j, "
                                                + "or else a body that converts to an InputStream such as text, bytes or the file of the file "
                                                + "consumer. createUpdateMetadata and deleteMetadata take the metadata as a Map. The containers take a "
                                                + "CreateUpdateContainerOptions or ContainerListOptions of openstack4j, or else headers"),
           producerOut = @BodyType(value = {
                   Carrier.TEXT, Carrier.POJO, Carrier.LIST, Carrier.MAP, Carrier.NULL, Carrier.UNCHANGED },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "getAll", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "getMetadata", carriers = Carrier.MAP),
                                           @BodyType.When(option = "operation", value = "delete", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "createUpdateMetadata",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "deleteMetadata",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "For objects: the ETag as text after create, the SwiftObject of openstack4j for get (its "
                                                 + "download() gives the content), a List of them for getAll. For containers: a List of "
                                                 + "SwiftContainer for get and getAll; create and update keep the body. getMetadata gives a Map of "
                                                 + "the metadata; delete and the metadata updates keep the body"))
@Deprecated(since = "4.24")
public class SwiftEndpoint extends AbstractOpenstackEndpoint {

    @UriParam(enums = "objects,containers", description = "The kind of Swift resource to manage: objects or containers.")
    @Metadata(required = true)
    String subsystem;
    @UriPath(description = "The URL of the OpenStack Identity service (Keystone) to authenticate with, for example "
                           + "http://controller:5000/v3.")
    @Metadata(required = true)
    private String host;
    @UriParam(defaultValue = "default",
              description = "The name of the domain the user belongs to, used to authenticate with Identity API V3 (not used "
                            + "with V2).")
    private String domain = "default";
    @UriParam(description = "The ID of the project to scope the authentication to (the tenant ID with Identity API V2).")
    @Metadata(required = true)
    private String project;

    @UriParam(description = "The operation to perform: create, get, getAll, delete, getMetadata or createUpdateMetadata; "
                            + "containers also support update and deleteMetadata.")
    private String operation;

    @UriParam(description = "The name of the OpenStack user to authenticate as.")
    @Metadata(required = true, security = "secret")
    private String username;

    @UriParam(description = "The password of the OpenStack user.")
    @Metadata(required = true, security = "secret")
    private String password;

    @UriParam(description = "The openstack4j client configuration (org.openstack4j.core.transport.Config), for example to "
                            + "set connection and read timeouts, an SSLContext or a proxy. When not set, the openstack4j "
                            + "defaults are used.")
    private Config config;

    @UriParam(defaultValue = V3, enums = "V2,V3",
              description = "The version of the OpenStack Identity API to authenticate with: V3 or V2.")
    private String apiVersion = V3;

    public SwiftEndpoint(String uri, SwiftComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        switch (subsystem) {
            case SwiftConstants.SWIFT_SUBSYSTEM_OBJECTS:
                return new ObjectProducer(this, createClient());
            case SwiftConstants.SWIFT_SUBSYSTEM_CONTAINERS:
                return new ContainerProducer(this, createClient());
            default:
                throw new IllegalArgumentException("Can't create producer with subsystem " + subsystem);
        }
    }

    public String getSubsystem() {
        return subsystem;
    }

    /**
     * The kind of Swift resource to manage: objects or containers.
     */
    public void setSubsystem(String subsystem) {
        this.subsystem = subsystem;
    }

    @Override
    public String getDomain() {
        return domain;
    }

    /**
     * The name of the domain the user belongs to, used to authenticate with Identity API V3 (not used with V2).
     */
    public void setDomain(String domain) {
        this.domain = domain;
    }

    @Override
    public String getProject() {
        return project;
    }

    /**
     * The ID of the project to scope the authentication to (the tenant ID with Identity API V2).
     */
    public void setProject(String project) {
        this.project = project;
    }

    @Override
    public String getOperation() {
        return operation;
    }

    /**
     * The operation to perform: create, get, getAll, delete, getMetadata or createUpdateMetadata; containers also
     * support update and deleteMetadata.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    @Override
    public String getUsername() {
        return username;
    }

    /**
     * The name of the OpenStack user to authenticate as.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    @Override
    public String getPassword() {
        return password;
    }

    /**
     * The password of the OpenStack user.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    public String getHost() {
        return host;
    }

    /**
     * The URL of the OpenStack Identity service (Keystone) to authenticate with, for example http://controller:5000/v3.
     */
    public void setHost(String host) {
        this.host = host;
    }

    @Override
    public Config getConfig() {
        return config;
    }

    /**
     * The openstack4j client configuration (org.openstack4j.core.transport.Config), for example to set connection and
     * read timeouts, an SSLContext or a proxy. When not set, the openstack4j defaults are used.
     */
    public void setConfig(Config config) {
        this.config = config;
    }

    @Override
    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The version of the OpenStack Identity API to authenticate with: V3 or V2.
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }
}
