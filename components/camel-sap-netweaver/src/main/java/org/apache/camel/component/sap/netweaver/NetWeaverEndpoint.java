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
package org.apache.camel.component.sap.netweaver;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Send HTTP GET requests to SAP NetWeaver Gateway OData services.
 */
@UriEndpoint(firstVersion = "2.12.0", scheme = "sap-netweaver", title = "SAP NetWeaver", syntax = "sap-netweaver:url",
             producerOnly = true, category = { Category.SAAS },
             headersClass = NetWeaverConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body is not sent: the producer makes a GET of the OData command in the"
                                                + " CamelNetWeaverCommand header"),
           producerOut = @BodyType(value = { Carrier.MAP, Carrier.LIST, Carrier.NULL },
                                   byOption = {
                                           @BodyType.When(option = "flatternMap", value = "false",
                                                          carriers = { Carrier.MAP, Carrier.NULL }),
                                           @BodyType.When(option = "jsonAsMap", value = "false",
                                                          carriers = { Carrier.TEXT, Carrier.NULL }),
                                           @BodyType.When(option = "json", value = "false",
                                                          carriers = { Carrier.TEXT, Carrier.NULL }) },
                                   description = "The JSON response read into a Map; when it has one entry, such as the d of"
                                                 + " OData, the value of that entry instead, a Map or a List. Null for a response"
                                                 + " without a body; a JSON array or a response that is not JSON fails. With"
                                                 + " jsonAsMap=false or json=false the response as text"))
public class NetWeaverEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriPath(description = "The URL of the SAP NetWeaver Gateway OData service, such as"
                           + " https://host:port/sap/opu/odata/IWFND/RMTSAMPLEFLIGHT. The URL is resolved as a Camel"
                           + " endpoint URI, so an http or https URL uses the camel-http component, and the OData command"
                           + " of the CamelNetWeaverCommand header is appended to its path.")
    @Metadata(required = true)
    private String url;
    @UriParam(defaultValue = "true",
              description = "Whether to ask the service for JSON, by sending the HTTP header Accept: application/json."
                            + " When false, no Accept header is sent and the service returns its default format (Atom XML"
                            + " for an OData V2 service of SAP NetWeaver Gateway), which is set as text in the message body.")
    private boolean json = true;
    @UriParam(defaultValue = "true",
              description = "Whether to read the JSON response into a java.util.Map (with Jackson) and set it as the message"
                            + " body. When false, the JSON is set as text. Only used when json is true.")
    private boolean jsonAsMap = true;
    @UriParam(defaultValue = "true",
              description = "Whether to set the value of the single entry as the message body, instead of the Map, when"
                            + " the JSON Map has only one entry (such as the d root of an OData V2 response). Only used when"
                            + " json and jsonAsMap are true.")
    private boolean flatternMap = true;
    @UriParam(description = "The user name to log in to SAP NetWeaver Gateway with HTTP Basic authentication. The"
                            + " credentials are sent when the server asks for them, and only to the host and port of the"
                            + " url.")
    @Metadata(required = true, security = "secret")
    private String username;
    @UriParam(description = "The password to log in to SAP NetWeaver Gateway with HTTP Basic authentication.")
    @Metadata(required = true, security = "secret")
    private String password;

    public NetWeaverEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public String getServiceUrl() {
        return url;
    }

    @Override
    public String getServiceProtocol() {
        return "http";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (username != null) {
            return Map.of("username", username);
        }
        return null;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new NetWeaverProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not supported");
    }

    public String getUrl() {
        return url;
    }

    /**
     * The URL of the SAP NetWeaver Gateway OData service, such as
     * https://host:port/sap/opu/odata/IWFND/RMTSAMPLEFLIGHT. The URL is resolved as a Camel endpoint URI, so an http or
     * https URL uses the camel-http component, and the OData command of the CamelNetWeaverCommand header is appended to
     * its path.
     */
    public void setUrl(String url) {
        this.url = url;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name to log in to SAP NetWeaver Gateway with HTTP Basic authentication. The credentials are sent when
     * the server asks for them, and only to the host and port of the url.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password to log in to SAP NetWeaver Gateway with HTTP Basic authentication.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public boolean isJson() {
        return json;
    }

    /**
     * Whether to ask the service for JSON, by sending the HTTP header Accept: application/json. When false, no Accept
     * header is sent and the service returns its default format (Atom XML for an OData V2 service of SAP NetWeaver
     * Gateway), which is set as text in the message body.
     */
    public void setJson(boolean json) {
        this.json = json;
    }

    public boolean isJsonAsMap() {
        return jsonAsMap;
    }

    /**
     * Whether to read the JSON response into a java.util.Map (with Jackson) and set it as the message body. When false,
     * the JSON is set as text. Only used when json is true.
     */
    public void setJsonAsMap(boolean jsonAsMap) {
        this.jsonAsMap = jsonAsMap;
    }

    public boolean isFlatternMap() {
        return flatternMap;
    }

    /**
     * Whether to set the value of the single entry as the message body, instead of the Map, when the JSON Map has only
     * one entry (such as the d root of an OData V2 response). Only used when json and jsonAsMap are true.
     */
    public void setFlatternMap(boolean flatternMap) {
        this.flatternMap = flatternMap;
    }
}
