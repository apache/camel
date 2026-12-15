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
package org.apache.camel.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.EndpointProducerBuilder;
import org.apache.camel.spi.AsEndpointUri;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DslArg;

/**
 * Sends the message to a dynamic endpoint
 */
@Metadata(label = "eip,endpoint,routing",
          aliases = { "sink", "egress" },
          description = "Sends the message to an endpoint URI computed dynamically from an expression,"
                        + " allowing the destination to vary per message")
@XmlRootElement(name = "toD")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipIn = @BodyType(from = "producerIn",
                             byOption = @BodyType.When(option = "variableSend", value = "*", carriers = Carrier.ANY),
                             description = "With variableSend the variable is sent, and the body is not read"),
           eipOut = @BodyType(from = "producerOut",
                              byOption = @BodyType.When(option = "variableReceive", value = "*",
                                                        carriers = Carrier.UNCHANGED),
                              description = "What the producer of the endpoint leaves. With variableReceive the reply goes"
                                            + " into the variable, and the body stays as it was"))
public class ToDynamicDefinition extends NoOutputDefinition<ToDynamicDefinition> {

    @XmlTransient
    protected EndpointProducerBuilder endpointProducerBuilder;

    @XmlAttribute
    @Metadata(required = true,
              description = "The uri of the endpoint to send to. The uri can be dynamic computed using the simple language.")
    @DslArg
    private String uri;
    @XmlAttribute
    @Metadata(description = "To use a variable as the source for the message body to send. This makes it handy to use variables for user data and to easily control what data to use for sending and receiving."
                            + " The headers of the current message are still used.")
    private String variableSend;
    @XmlAttribute
    @Metadata(description = "To use a variable to store the received message body (only body, not headers). This makes it handy to use variables for user data and to easily control what data to use for sending and receiving."
                            + " The received body is stored only in this variable, and not on the current message.")
    private String variableReceive;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.ExchangePattern", enums = "InOnly,InOut",
              description = "Sets the optional ExchangePattern used to invoke this endpoint.")
    private String pattern;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Integer",
              description = "Sets the maximum size used by the ProducerCache which is used to cache and reuse producers when uris are reused. Use 0 for default cache size, or -1 to turn cache off.")
    private String cacheSize;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether to ignore invalid endpoint URIs and skip sending the message.")
    private String ignoreInvalidEndpoint;
    @XmlAttribute
    @Metadata(label = "advanced", defaultValue = "true", javaType = "java.lang.Boolean",
              description = "Whether to allow components to optimise toD if they are SendDynamicAware.")
    private String allowOptimisedComponents;
    @XmlAttribute
    @Metadata(label = "advanced", defaultValue = "true", javaType = "java.lang.Boolean",
              description = "Whether to auto startup components when toD is starting up.")
    private String autoStartComponents;
    @XmlAttribute
    @Metadata(label = "advanced,security",
              description = "Sets an optional comma-separated allow-list of component schemes that the dynamic recipient"
                            + " may resolve to (e.g. http,https). When set, a dynamic endpoint whose scheme is not in the"
                            + " list is rejected. This is a defence-in-depth restriction, useful for low-code / Kamelet"
                            + " deployments; by default (unset) any scheme is allowed.")
    private String allowedSchemes;

    public ToDynamicDefinition() {
    }

    public ToDynamicDefinition(String uri) {
        this.uri = uri;
    }

    protected ToDynamicDefinition(ToDynamicDefinition source) {
        super(source);
        this.endpointProducerBuilder = source.endpointProducerBuilder;
        this.uri = source.uri;
        this.variableSend = source.variableSend;
        this.variableReceive = source.variableReceive;
        this.pattern = source.pattern;
        this.cacheSize = source.cacheSize;
        this.ignoreInvalidEndpoint = source.ignoreInvalidEndpoint;
        this.allowOptimisedComponents = source.allowOptimisedComponents;
        this.autoStartComponents = source.autoStartComponents;
        this.allowedSchemes = source.allowedSchemes;
    }

    @Override
    public String getShortName() {
        return "toD";
    }

    @Override
    public String toString() {
        return "DynamicTo[" + getLabel() + "]";
    }

    @Override
    public String getLabel() {
        return "toD[" + uri + "]";
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * The uri of the endpoint to send to. The uri can be dynamic computed using the simple language.
     */
    public ToDynamicDefinition uri(@AsEndpointUri String uri) {
        setUri(uri);
        return this;
    }

    /**
     * The uri of the endpoint to send to.
     *
     * @param endpointProducerBuilder the dynamic endpoint to send to (resolved using simple language by default)
     */
    public ToDynamicDefinition uri(@AsEndpointUri EndpointProducerBuilder endpointProducerBuilder) {
        setEndpointProducerBuilder(endpointProducerBuilder);
        return this;
    }

    /**
     * To use a variable to store the received message body (only body, not headers). This makes it handy to use
     * variables for user data and to easily control what data to use for sending and receiving. The received body is
     * stored only in this variable, and not on the current message.
     */
    public ToDynamicDefinition variableReceive(String variableReceive) {
        setVariableReceive(variableReceive);
        return this;
    }

    /**
     * To use a variable as the source for the message body to send. This makes it handy to use variables for user data
     * and to easily control what data to use for sending and receiving. The headers of the current message are still
     * used.
     */
    public ToDynamicDefinition variableSend(String variableSend) {
        setVariableSend(variableSend);
        return this;
    }

    /**
     * Sets the optional ExchangePattern used to invoke this endpoint.
     */
    public ToDynamicDefinition pattern(ExchangePattern pattern) {
        return pattern(pattern.name());
    }

    /**
     * Sets the optional ExchangePattern used to invoke this endpoint.
     */
    public ToDynamicDefinition pattern(String pattern) {
        setPattern(pattern);
        return this;
    }

    /**
     * Sets the maximum size used by the ProducerCache which is used to cache and reuse producers when uris are reused.
     * Use 0 for default cache size, or -1 to turn cache off.
     *
     * @param  cacheSize the cache size, use <code>0</code> for default cache size, or <code>-1</code> to turn cache
     *                   off.
     * @return           the builder
     */
    public ToDynamicDefinition cacheSize(int cacheSize) {
        return cacheSize(Integer.toString(cacheSize));
    }

    /**
     * Sets the maximum size used by the ProducerCache which is used to cache and reuse producers when uris are reused.
     * Use 0 for default cache size, or -1 to turn cache off.
     *
     * @param  cacheSize the cache size, use <code>0</code> for default cache size, or <code>-1</code> to turn cache
     *                   off.
     * @return           the builder
     */
    public ToDynamicDefinition cacheSize(String cacheSize) {
        setCacheSize(cacheSize);
        return this;
    }

    /**
     * Whether to ignore invalid endpoint URIs and skip sending the message.
     */
    public ToDynamicDefinition ignoreInvalidEndpoint(boolean ignoreInvalidEndpoint) {
        return ignoreInvalidEndpoint(Boolean.toString(ignoreInvalidEndpoint));
    }

    /**
     * Whether to ignore invalid endpoint URIs and skip sending the message.
     */
    public ToDynamicDefinition ignoreInvalidEndpoint(String ignoreInvalidEndpoint) {
        setIgnoreInvalidEndpoint(ignoreInvalidEndpoint);
        return this;
    }

    /**
     * Whether to allow components to optimise toD if they are SendDynamicAware.
     *
     * @return the builder
     */
    public ToDynamicDefinition allowOptimisedComponents(boolean allowOptimisedComponents) {
        return allowOptimisedComponents(Boolean.toString(allowOptimisedComponents));
    }

    /**
     * Whether to allow components to optimise toD if they are SendDynamicAware.
     *
     * @return the builder
     */
    public ToDynamicDefinition allowOptimisedComponents(String allowOptimisedComponents) {
        setAllowOptimisedComponents(allowOptimisedComponents);
        return this;
    }

    /**
     * Whether to auto startup components when toD is starting up.
     *
     * @return the builder
     */
    public ToDynamicDefinition autoStartComponents(String autoStartComponents) {
        setAutoStartComponents(autoStartComponents);
        return this;
    }

    /**
     * Sets an optional comma-separated allow-list of component schemes that the dynamic recipient may resolve to (e.g.
     * http,https). When set, a dynamic endpoint whose scheme is not in the list is rejected. This is a defence-in-depth
     * restriction, useful for low-code / Kamelet deployments; by default (unset) any scheme is allowed.
     *
     * @return the builder
     */
    public ToDynamicDefinition allowedSchemes(String allowedSchemes) {
        setAllowedSchemes(allowedSchemes);
        return this;
    }

    // Properties
    // -------------------------------------------------------------------------

    public String getUri() {
        return uri;
    }

    public void setUri(String uri) {
        this.uri = uri;
    }

    public EndpointProducerBuilder getEndpointProducerBuilder() {
        return endpointProducerBuilder;
    }

    public void setEndpointProducerBuilder(EndpointProducerBuilder endpointProducerBuilder) {
        this.endpointProducerBuilder = endpointProducerBuilder;
    }

    public String getVariableSend() {
        return variableSend;
    }

    public void setVariableSend(String variableSend) {
        this.variableSend = variableSend;
    }

    public String getVariableReceive() {
        return variableReceive;
    }

    public void setVariableReceive(String variableReceive) {
        this.variableReceive = variableReceive;
    }

    public String getPattern() {
        return pattern;
    }

    public void setPattern(String pattern) {
        this.pattern = pattern;
    }

    public String getCacheSize() {
        return cacheSize;
    }

    public void setCacheSize(String cacheSize) {
        this.cacheSize = cacheSize;
    }

    public String getIgnoreInvalidEndpoint() {
        return ignoreInvalidEndpoint;
    }

    public void setIgnoreInvalidEndpoint(String ignoreInvalidEndpoint) {
        this.ignoreInvalidEndpoint = ignoreInvalidEndpoint;
    }

    public String getAllowOptimisedComponents() {
        return allowOptimisedComponents;
    }

    public void setAllowOptimisedComponents(String allowOptimisedComponents) {
        this.allowOptimisedComponents = allowOptimisedComponents;
    }

    public String getAutoStartComponents() {
        return autoStartComponents;
    }

    public void setAutoStartComponents(String autoStartComponents) {
        this.autoStartComponents = autoStartComponents;
    }

    public String getAllowedSchemes() {
        return allowedSchemes;
    }

    public void setAllowedSchemes(String allowedSchemes) {
        this.allowedSchemes = allowedSchemes;
    }

    public ToDynamicDefinition copyDefinition() {
        return new ToDynamicDefinition(this);
    }
}
