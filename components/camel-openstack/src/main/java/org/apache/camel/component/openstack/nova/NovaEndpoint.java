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
package org.apache.camel.component.openstack.nova;

import org.apache.camel.Category;
import org.apache.camel.Producer;
import org.apache.camel.component.openstack.common.AbstractOpenstackEndpoint;
import org.apache.camel.component.openstack.nova.producer.FlavorsProducer;
import org.apache.camel.component.openstack.nova.producer.KeypairProducer;
import org.apache.camel.component.openstack.nova.producer.ServerProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.openstack4j.core.transport.Config;

import static org.apache.camel.component.openstack.common.OpenstackConstants.SCHEME_NOVA;

/**
 * Manage servers, flavors and key pairs in OpenStack Nova compute.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = SCHEME_NOVA, title = "OpenStack Nova", syntax = "openstack-nova:host",
             category = { Category.CONTAINER }, producerOnly = true, headersClass = NovaConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Read by create only: a Flavor or ServerCreate of openstack4j, or else the fields from headers "
                                                + "such as CamelOpenstackName; for keypairs the public key as text, or no body to have the key "
                                                + "pair generated. The other operations take the id or name from headers"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.LIST, Carrier.TEXT, Carrier.NULL, Carrier.UNCHANGED },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "create", carriers = Carrier.POJO),
                                           @BodyType.When(option = "operation", value = "get",
                                                          carriers = { Carrier.POJO, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "getAll", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "createSnapshot",
                                                          carriers = Carrier.TEXT, javaType = "java.lang.String"),
                                           @BodyType.When(option = "operation", value = "delete",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "The Flavor, Server or Keypair of openstack4j created or read (null when get finds none), a List "
                                                 + "of them for getAll, the id of the image as text for createSnapshot; delete and a server action "
                                                 + "keep the body"))
@Deprecated(since = "4.24")
public class NovaEndpoint extends AbstractOpenstackEndpoint {

    @UriParam(enums = "flavors,servers,keypairs",
              description = "The kind of Nova resource to manage: flavors, servers or keypairs.")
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

    @UriParam(description = "The operation to perform: create, get, getAll or delete; servers also support createSnapshot "
                            + "and action.")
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

    public NovaEndpoint(String uri, NovaComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        switch (getSubsystem()) {
            case NovaConstants.NOVA_SUBSYSTEM_FLAVORS:
                return new FlavorsProducer(this, createClient());
            case NovaConstants.NOVA_SUBSYSTEM_SERVERS:
                return new ServerProducer(this, createClient());
            case NovaConstants.NOVA_SUBSYSTEM_KEYPAIRS:
                return new KeypairProducer(this, createClient());
            default:
                throw new IllegalArgumentException("Can't create producer with subsystem " + subsystem);
        }
    }

    public String getSubsystem() {
        return subsystem;
    }

    /**
     * The kind of Nova resource to manage: flavors, servers or keypairs.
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
     * The operation to perform: create, get, getAll or delete; servers also support createSnapshot and action.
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
