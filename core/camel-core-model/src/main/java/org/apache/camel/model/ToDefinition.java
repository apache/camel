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

import org.apache.camel.Endpoint;
import org.apache.camel.ExchangePattern;
import org.apache.camel.builder.EndpointProducerBuilder;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DslArg;

/**
 * Sends the message to a static endpoint
 */
@Metadata(label = "eip,endpoint,routing",
          aliases = { "sink", "egress" },
          description = "Sends the message to a fixed endpoint URI")
@XmlRootElement(name = "to")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipIn = @BodyType(from = "producerIn",
                             byOption = @BodyType.When(option = "variableSend", value = "*", carriers = Carrier.ANY),
                             description = "With variableSend the variable is sent, and the body is not read"),
           eipOut = @BodyType(from = "producerOut",
                              byOption = @BodyType.When(option = "variableReceive", value = "*",
                                                        carriers = Carrier.UNCHANGED),
                              description = "What the producer of the endpoint leaves. With variableReceive the reply goes"
                                            + " into the variable, and the body stays as it was"))
public class ToDefinition extends SendDefinition<ToDefinition> {

    @XmlAttribute
    @Metadata(description = "To use a variable as the source for the message body to send."
                            + " This makes it handy to use variables for user data and to easily control what data to use for sending and receiving."
                            + " The headers of the current message are still used.")
    private String variableSend;
    @XmlAttribute
    @Metadata(description = "To use a variable to store the received message body (only body, not headers)."
                            + " This makes it handy to use variables for user data and to easily control what data to use for sending and receiving."
                            + " The received body is stored only in this variable, and not on the current message.")
    private String variableReceive;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "org.apache.camel.ExchangePattern", enums = "InOnly,InOut",
              description = "Sets the optional ExchangePattern to use. If not specified the default exchange pattern is used.")
    @DslArg(position = 0, renderType = "enumString", typeName = "ExchangePattern")
    private String pattern;

    public ToDefinition() {
    }

    protected ToDefinition(ToDefinition source) {
        super(source);
        this.variableSend = source.variableSend;
        this.variableReceive = source.variableReceive;
        this.pattern = source.pattern;
    }

    public ToDefinition(String uri) {
        this();
        setUri(uri);
    }

    public ToDefinition(Endpoint endpoint) {
        this();
        setEndpoint(endpoint);
    }

    public ToDefinition(EndpointProducerBuilder endpointDefinition) {
        this();
        setEndpointProducerBuilder(endpointDefinition);
    }

    public ToDefinition(String uri, ExchangePattern pattern) {
        this(uri);
        this.pattern = pattern.name();
    }

    public ToDefinition(Endpoint endpoint, ExchangePattern pattern) {
        this(endpoint);
        this.pattern = pattern.name();
    }

    public ToDefinition(EndpointProducerBuilder endpoint, ExchangePattern pattern) {
        this(endpoint);
        this.pattern = pattern.name();
    }

    @Override
    public String getShortName() {
        return "to";
    }

    @Override
    public String toString() {
        return getLabel();
    }

    @Override
    public String getPattern() {
        return pattern;
    }

    public void setPattern(String pattern) {
        this.pattern = pattern;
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

    public ToDefinition copyDefinition() {
        return new ToDefinition(this);
    }
}
