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

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElementRef;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.CamelContext;
import org.apache.camel.NamedNode;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;

/**
 * Route to be executed when Circuit Breaker EIP executes fallback
 */
@Metadata(label = "eip,error,resilience,routing",
          aliases = { "fallback" },
          description = "Defines the fallback route that executes when the Circuit Breaker trips or the primary route fails")
@XmlRootElement(name = "onFallback")
@XmlAccessorType(XmlAccessType.FIELD)
@BodyTypes(eipOut = @BodyType(from = "steps",
                              description = "What its steps end with"),
           eipSteps = @BodyType(value = Carrier.UNCHANGED,
                                description = "The body the circuit breaker got"))
public class OnFallbackDefinition extends OptionalIdentifiedDefinition<OnFallbackDefinition>
        implements CopyableDefinition<OnFallbackDefinition>, Block, OutputNode {

    @XmlTransient
    private ProcessorDefinition<?> parent;
    @XmlAttribute
    @Metadata(label = "advanced", defaultValue = "false", javaType = "java.lang.Boolean",
              deprecationNote = "Not supported by any circuit breaker implementation.",
              description = "Whether the fallback goes over the network. If so, the fallback is executed on a separate thread-pool to avoid exhausting the main thread-pool.")
    @Deprecated(since = "4.22", forRemoval = true)
    private String fallbackViaNetwork;
    @XmlElementRef
    @Metadata(description = "The processing steps to execute as fallback.")
    private List<ProcessorDefinition<?>> outputs = new ArrayList<>();

    public OnFallbackDefinition() {
    }

    protected OnFallbackDefinition(OnFallbackDefinition source) {
        super(source);
        this.parent = source.parent;
        this.fallbackViaNetwork = source.fallbackViaNetwork;
        this.outputs = ProcessorDefinitionHelper.deepCopyDefinitions(source.outputs);
    }

    @Override
    public OnFallbackDefinition copyDefinition() {
        return new OnFallbackDefinition(this);
    }

    @Override
    public List<NamedNode> getChildren() {
        return new ArrayList<>(outputs);
    }

    public List<ProcessorDefinition<?>> getOutputs() {
        return outputs;
    }

    public void setOutputs(List<ProcessorDefinition<?>> outputs) {
        this.outputs = outputs;
    }

    @Override
    public String toString() {
        if (Boolean.toString(true).equals(fallbackViaNetwork)) {
            return "OnFallbackViaNetwork[" + getOutputs() + "]";
        } else if (fallbackViaNetwork == null || Boolean.toString(false).equals(fallbackViaNetwork)) {
            return "OnFallback[" + getOutputs() + "]";
        } else {
            return "OnFallback[viaNetwork=" + fallbackViaNetwork + "," + getOutputs() + "]";
        }
    }

    @Override
    public String getShortName() {
        return "onFallback";
    }

    @Override
    public String getLabel() {
        String name;
        if (Boolean.toString(true).equals(fallbackViaNetwork)) {
            name = "OnFallbackViaNetwork";
        } else if (fallbackViaNetwork == null || Boolean.toString(false).equals(fallbackViaNetwork)) {
            name = "onFallback";
        } else {
            name = "onFallback(viaNetwork=" + fallbackViaNetwork + ")";
        }
        return getOutputs().stream().map(ProcessorDefinition::getLabel)
                .collect(Collectors.joining(",", name + "[", "]"));
    }

    @Deprecated(since = "4.22", forRemoval = true)
    public String getFallbackViaNetwork() {
        return fallbackViaNetwork;
    }

    @Deprecated(since = "4.22", forRemoval = true)
    public void setFallbackViaNetwork(String fallbackViaNetwork) {
        this.fallbackViaNetwork = fallbackViaNetwork;
    }

    @Override
    public ProcessorDefinition<?> getParent() {
        return parent;
    }

    public void setParent(ProcessorDefinition<?> parent) {
        this.parent = parent;
    }

    @Override
    public void addOutput(ProcessorDefinition<?> output) {
        output.setParent(getParent());
        outputs.add(output);

        // grab camel context depends on if this is a regular route or a route configuration
        CamelContext context = this.getCamelContext();
        if (context == null) {
            RouteDefinition route = ProcessorDefinitionHelper.getRoute(this);
            if (route != null) {
                context = route.getCamelContext();
            }
        }

        if (context != null && (context.isSourceLocationEnabled()
                || context.isDebugging() || context.isDebugStandby()
                || context.isTracing() || context.isTracingStandby())) {
            // we want to capture source location:line for every output (also when debugging or tracing enabled/standby)
            Resource resource = ProcessorDefinitionHelper.getResource(this);
            ProcessorDefinitionHelper.prepareSourceLocation(resource, output);
        }
    }

}
