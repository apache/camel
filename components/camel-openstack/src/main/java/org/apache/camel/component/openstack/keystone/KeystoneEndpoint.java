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
package org.apache.camel.component.openstack.keystone;

import org.apache.camel.Category;
import org.apache.camel.Producer;
import org.apache.camel.component.openstack.common.AbstractOpenstackEndpoint;
import org.apache.camel.component.openstack.keystone.producer.DomainProducer;
import org.apache.camel.component.openstack.keystone.producer.GroupProducer;
import org.apache.camel.component.openstack.keystone.producer.ProjectProducer;
import org.apache.camel.component.openstack.keystone.producer.RegionProducer;
import org.apache.camel.component.openstack.keystone.producer.UserProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.openstack4j.core.transport.Config;

import static org.apache.camel.component.openstack.common.OpenstackConstants.SCHEME_KEYSTONE;

/**
 * Manage regions, domains, projects, users and groups in the OpenStack Keystone identity service.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = SCHEME_KEYSTONE, title = "OpenStack Keystone",
             syntax = "openstack-keystone:host", category = { Category.CONTAINER }, producerOnly = true,
             headersClass = KeystoneConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Read by create and update only: a Region, Domain, Project, User or Group of openstack4j, or "
                                                + "else the fields from headers such as CamelOpenstackName. The other operations take the ids from "
                                                + "headers"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.LIST, Carrier.VALUE, Carrier.NULL, Carrier.UNCHANGED },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "create", carriers = Carrier.POJO),
                                           @BodyType.When(option = "operation", value = "get",
                                                          carriers = { Carrier.POJO, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "getAll", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "update", carriers = Carrier.POJO),
                                           @BodyType.When(option = "operation", value = "delete", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "addUserToGroup",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "operation", value = "checkUserGroup",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "removeUserFromGroup",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "The Region, Domain, Project, User or Group of openstack4j created, read or updated (null when "
                                                 + "get finds none), a List of them for getAll, true or false for checkUserGroup; delete, "
                                                 + "addUserToGroup and removeUserFromGroup keep the body"))
@Deprecated(since = "4.24")
public class KeystoneEndpoint extends AbstractOpenstackEndpoint {

    @UriParam(enums = "regions,domains,projects,users,groups",
              description = "The kind of Keystone resource to manage: regions, domains, projects, users or groups.")
    @Metadata(required = true)
    String subsystem;
    @UriPath(description = "The URL of the OpenStack Identity service (Keystone) to authenticate with, for example "
                           + "http://controller:5000/v3.")
    @Metadata(required = true)
    private String host;
    @UriParam(defaultValue = "default",
              description = "The name of the domain the user belongs to, used to authenticate with Identity API V3.")
    private String domain = "default";

    @UriParam(description = "The ID of the project to scope the authentication to.")
    @Metadata(required = true)
    private String project;

    @UriParam(description = "The operation to perform: create, get, getAll, update or delete, and for groups also "
                            + "addUserToGroup, checkUserGroup and removeUserFromGroup.")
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

    public KeystoneEndpoint(String uri, KeystoneComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        switch (getSubsystem()) {
            case KeystoneConstants.REGIONS:
                return new RegionProducer(this, createClient());
            case KeystoneConstants.DOMAINS:
                return new DomainProducer(this, createClient());
            case KeystoneConstants.PROJECTS:
                return new ProjectProducer(this, createClient());
            case KeystoneConstants.USERS:
                return new UserProducer(this, createClient());
            case KeystoneConstants.GROUPS:
                return new GroupProducer(this, createClient());
            default:
                throw new IllegalArgumentException("Can't create producer with subsystem " + subsystem);
        }
    }

    public String getSubsystem() {
        return subsystem;
    }

    /**
     * The kind of Keystone resource to manage: regions, domains, projects, users or groups.
     */
    public void setSubsystem(String subsystem) {
        this.subsystem = subsystem;
    }

    @Override
    public String getDomain() {
        return domain;
    }

    /**
     * The name of the domain the user belongs to, used to authenticate with Identity API V3.
     */
    public void setDomain(String domain) {
        this.domain = domain;
    }

    @Override
    public String getProject() {
        return project;
    }

    /**
     * The ID of the project to scope the authentication to.
     */
    public void setProject(String project) {
        this.project = project;
    }

    @Override
    public String getOperation() {
        return operation;
    }

    /**
     * The operation to perform: create, get, getAll, update or delete, and for groups also addUserToGroup,
     * checkUserGroup and removeUserFromGroup.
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

    // V2 API is not supported (is deprecated)
    @Override
    public String getApiVersion() {
        return V3;
    }
}
