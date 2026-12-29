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

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlElementRef;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;
import jakarta.xml.bind.annotation.XmlType;

import org.apache.camel.NamedNode;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;

/**
 * Route messages in a fault tolerance way using Circuit Breaker
 */
@Metadata(label = "eip,error,resilience,routing",
          aliases = { "circuit-breaker" },
          description = "Wraps message processing with a circuit breaker for fault tolerance."
                        + " Prevents cascading failures by short-circuiting calls to an unhealthy service and routing to a fallback")
@XmlRootElement(name = "circuitBreaker")
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(propOrder = { "resilience4jConfiguration", "faultToleranceConfiguration", "outputs", "onFallback" })
@BodyTypes(eipOut = @BodyType(from = "steps",
                              description = "What its steps end with, or what onFallback ends with when they failed or the"
                                            + " circuit is open"),
           eipSteps = @BodyType(Carrier.UNCHANGED))
public class CircuitBreakerDefinition extends OutputDefinition<CircuitBreakerDefinition> {

    @XmlAttribute
    @Metadata(description = "Refers to a circuit breaker configuration to use for configuring the circuit breaker EIP.")
    private String configuration;
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean", defaultValue = "false",
              description = "Whether to inherit Camel error handling during circuit breaker. By default, Camel error handler is turned off.")
    private String inheritErrorHandler;
    @XmlElement
    @Metadata(label = "advanced",
              description = "Configures the circuit breaker to use Resilience4j with the given configuration.")
    private Resilience4jConfigurationDefinition resilience4jConfiguration;
    @XmlElement
    @Metadata(label = "advanced",
              description = "Configures the circuit breaker to use MicroProfile Fault Tolerance with the given configuration.")
    private FaultToleranceConfigurationDefinition faultToleranceConfiguration;
    @XmlElement
    @Metadata(description = "The fallback route path to execute when the circuit breaker triggers.")
    private OnFallbackDefinition onFallback;
    @XmlTransient
    private boolean fallbackViaFluentApi;

    public CircuitBreakerDefinition() {
    }

    protected CircuitBreakerDefinition(CircuitBreakerDefinition source) {
        super(source);
        this.configuration = source.configuration;
        this.inheritErrorHandler = source.inheritErrorHandler;
        this.resilience4jConfiguration
                = source.resilience4jConfiguration != null ? source.resilience4jConfiguration.copyDefinition() : null;
        this.faultToleranceConfiguration
                = source.faultToleranceConfiguration != null ? source.faultToleranceConfiguration.copyDefinition() : null;
        this.onFallback = source.onFallback != null ? source.onFallback.copyDefinition() : null;
        // the copy of the fallback belongs to this copy, not to the circuit breaker it was copied from
        adoptFallback();
    }

    @Override
    public CircuitBreakerDefinition copyDefinition() {
        return new CircuitBreakerDefinition(this);
    }

    @Override
    public String toString() {
        return "CircuitBreaker[" + getOutputs() + "]";
    }

    @Override
    public String getShortName() {
        return "circuitBreaker";
    }

    @Override
    public String getLabel() {
        return "circuitBreaker";
    }

    /**
     * Sets the id of the step before it, as in any block: after {@link #onFallback()} that is the last step of the
     * fallback, or the fallback itself when it has no steps yet.
     */
    @Override
    public CircuitBreakerDefinition id(String id) {
        if (onFallback == null || !fallbackViaFluentApi) {
            return super.id(id);
        }
        List<ProcessorDefinition<?>> steps = onFallback.getOutputs();
        if (steps.isEmpty()) {
            onFallback.setId(id);
        } else {
            steps.get(steps.size() - 1).setId(id);
        }
        return this;
    }

    /**
     * The steps and then the fallback, which is not among the outputs: without it whatever walks the route (its
     * structure and topology, the ids in use, advice with) misses the steps that run when the circuit is open.
     */
    @Override
    public List<NamedNode> getChildren() {
        List<NamedNode> answer = super.getChildren();
        if (onFallback != null) {
            answer.add(onFallback);
        }
        return answer;
    }

    @Override
    public List<ProcessorDefinition<?>> getOutputs() {
        return outputs;
    }

    @XmlElementRef
    @Override
    public void setOutputs(List<ProcessorDefinition<?>> outputs) {
        super.setOutputs(outputs);
    }

    /**
     * Adds the output to the circuit breaker, or to the fallback while the fallback is being built with the fluent Java
     * DSL, as in {@code circuitBreaker().to("a").onFallback().to("b").end()}.
     * <p>
     * A fallback set with {@link #setOnFallback(OnFallbackDefinition)} (XML, YAML and the other DSL loaders) carries
     * its own outputs, so the outputs added here belong to the circuit breaker no matter in which order the loader read
     * the fallback and the steps.
     */
    @Override
    public void addOutput(ProcessorDefinition<?> output) {
        if (onFallback != null && fallbackViaFluentApi) {
            onFallback.addOutput(output);
        } else {
            super.addOutput(output);
        }
    }

    public Resilience4jConfigurationDefinition getResilience4jConfiguration() {
        return resilience4jConfiguration;
    }

    public void setResilience4jConfiguration(Resilience4jConfigurationDefinition resilience4jConfiguration) {
        this.resilience4jConfiguration = resilience4jConfiguration;
    }

    public FaultToleranceConfigurationDefinition getFaultToleranceConfiguration() {
        return faultToleranceConfiguration;
    }

    public void setFaultToleranceConfiguration(FaultToleranceConfigurationDefinition faultToleranceConfiguration) {
        this.faultToleranceConfiguration = faultToleranceConfiguration;
    }

    public String getConfiguration() {
        return configuration;
    }

    public void setConfiguration(String configuration) {
        this.configuration = configuration;
    }

    @Override
    public String getInheritErrorHandler() {
        return inheritErrorHandler;
    }

    @Override
    public void setInheritErrorHandler(String inheritErrorHandler) {
        this.inheritErrorHandler = inheritErrorHandler;
    }

    public OnFallbackDefinition getOnFallback() {
        return onFallback;
    }

    public void setOnFallback(OnFallbackDefinition onFallback) {
        this.onFallback = onFallback;
        this.fallbackViaFluentApi = false;
        adoptFallback();
    }

    /**
     * The fallback and its steps belong to this circuit breaker, as {@link #onFallback()} gives them: a loader (XML,
     * YAML) builds the fallback with its steps before setting it, so their parent is not set, and the steps inside them
     * (the steps of a choice) would have the first step of the fallback as their route, in the message history and the
     * error registry.
     */
    private void adoptFallback() {
        if (onFallback != null) {
            onFallback.setParent(this);
            for (ProcessorDefinition<?> output : onFallback.getOutputs()) {
                output.setParent(this);
            }
        }
    }

    // Fluent API
    // -------------------------------------------------------------------------
    /**
     * Configures the circuit breaker to use Resilience4j.
     * <p>
     * Use <code>end</code> when configuration is complete, to return back to the Circuit Breaker EIP.
     */
    public Resilience4jConfigurationDefinition resilience4jConfiguration() {
        resilience4jConfiguration
                = resilience4jConfiguration == null ? new Resilience4jConfigurationDefinition(this) : resilience4jConfiguration;
        return resilience4jConfiguration;
    }

    /**
     * Configures the circuit breaker to use Resilience4j with the given configuration.
     */
    public CircuitBreakerDefinition resilience4jConfiguration(Resilience4jConfigurationDefinition configuration) {
        resilience4jConfiguration = configuration;
        return this;
    }

    /**
     * Configures the circuit breaker to use MicroProfile Fault Tolerance.
     * <p>
     * Use <code>end</code> when configuration is complete, to return back to the Circuit Breaker EIP.
     */
    public FaultToleranceConfigurationDefinition faultToleranceConfiguration() {
        faultToleranceConfiguration = faultToleranceConfiguration == null
                ? new FaultToleranceConfigurationDefinition(this) : faultToleranceConfiguration;
        return faultToleranceConfiguration;
    }

    /**
     * Configures the circuit breaker to use MicroProfile Fault Tolerance with the given configuration.
     */
    public CircuitBreakerDefinition faultToleranceConfiguration(FaultToleranceConfigurationDefinition configuration) {
        faultToleranceConfiguration = configuration;
        return this;
    }

    /**
     * Refers to a circuit breaker configuration to use for configuring the circuit breaker EIP.
     */
    public CircuitBreakerDefinition configuration(String ref) {
        configuration = ref;
        return this;
    }

    /**
     * Whether to inherit Camel error handling during circuit breaker. By default, Camel error handler is turned off.
     */
    public CircuitBreakerDefinition inheritErrorHandler(boolean inheritErrorHandler) {
        return inheritErrorHandler(Boolean.toString(inheritErrorHandler));
    }

    /**
     * Whether to inherit Camel error handling during circuit breaker. By default, Camel error handler is turned off.
     *
     * @param inheritErrorHandler whether to inherit the error handler, can also be a property placeholder that is
     *                            resolved when the route starts
     */
    public CircuitBreakerDefinition inheritErrorHandler(String inheritErrorHandler) {
        this.inheritErrorHandler = inheritErrorHandler;
        return this;
    }

    /**
     * The fallback route path to execute when the circuit breaker triggers.
     */
    public CircuitBreakerDefinition onFallback() {
        onFallback = new OnFallbackDefinition();
        onFallback.setParent(this);
        fallbackViaFluentApi = true;
        return this;
    }

    /**
     * The fallback route path to execute that will go over the network.
     * <p>
     * If the fallback will go over the network it is another possible point of failure.
     *
     * @deprecated Not supported by any circuit breaker implementation. Use {@link #onFallback()} instead.
     */
    @Deprecated(since = "4.22", forRemoval = true)
    public CircuitBreakerDefinition onFallbackViaNetwork() {
        onFallback = new OnFallbackDefinition();
        onFallback.setFallbackViaNetwork(Boolean.toString(true));
        onFallback.setParent(this);
        fallbackViaFluentApi = true;
        return this;
    }

}
