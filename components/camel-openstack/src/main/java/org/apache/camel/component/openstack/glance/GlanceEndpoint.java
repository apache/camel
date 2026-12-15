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
package org.apache.camel.component.openstack.glance;

import org.apache.camel.Category;
import org.apache.camel.Producer;
import org.apache.camel.component.openstack.common.AbstractOpenstackEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.openstack4j.core.transport.Config;

import static org.apache.camel.component.openstack.common.OpenstackConstants.SCHEME_GLANCE;

/**
 * Manage virtual machine images in OpenStack Glance.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = SCHEME_GLANCE, title = "OpenStack Glance", syntax = "openstack-glance:host",
             category = { Category.CONTAINER }, producerOnly = true, headersClass = GlanceConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY, byOption = {
        @BodyType.When(option = "operation", value = "create",
                       carriers = { Carrier.STREAM, Carrier.FILE, Carrier.TEXT, Carrier.BYTES, Carrier.POJO }),
        @BodyType.When(option = "operation", value = "upload",
                       carriers = { Carrier.STREAM, Carrier.FILE, Carrier.TEXT, Carrier.BYTES, Carrier.POJO }) },
                                  description = "For create and upload the image data: an InputStream, a File, a URL or a Payload of "
                                                + "openstack4j, or else a body that converts to an InputStream such as text, bytes or "
                                                + "the file of the file consumer. reserve and update take an Image of openstack4j, or else the fields from "
                                                + "headers such as CamelOpenstackName"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.LIST, Carrier.NULL, Carrier.UNCHANGED }, byOption = {
                   @BodyType.When(option = "operation", value = "reserve", carriers = Carrier.POJO),
                   @BodyType.When(option = "operation", value = "create", carriers = Carrier.POJO),
                   @BodyType.When(option = "operation", value = "upload", carriers = Carrier.POJO),
                   @BodyType.When(option = "operation", value = "update", carriers = Carrier.POJO),
                   @BodyType.When(option = "operation", value = "get", carriers = { Carrier.POJO, Carrier.NULL }),
                   @BodyType.When(option = "operation", value = "getAll", carriers = Carrier.LIST),
                   @BodyType.When(option = "operation", value = "delete", carriers = Carrier.UNCHANGED) },
                                   description = "The Image of openstack4j reserved, created, uploaded, updated or read (null when get finds "
                                                 + "none), a List of them for getAll; delete keeps the body"))
@Deprecated(since = "4.24")
public class GlanceEndpoint extends AbstractOpenstackEndpoint {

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

    @UriParam(description = "The operation to perform: reserve, create, upload, update, get, getAll or delete.")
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

    public GlanceEndpoint(String uri, GlanceComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new GlanceProducer(this, createClient());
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
     * The operation to perform: reserve, create, upload, update, get, getAll or delete.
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
