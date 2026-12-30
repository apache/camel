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

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.BeanScope;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Expression;
import org.apache.camel.LoggingLevel;
import org.apache.camel.NamedNode;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.builder.DataFormatClause;
import org.apache.camel.builder.EndpointConsumerBuilder;
import org.apache.camel.builder.EndpointProducerBuilder;
import org.apache.camel.builder.EnrichClause;
import org.apache.camel.builder.ExpressionClause;
import org.apache.camel.builder.ProcessClause;
import org.apache.camel.model.chunker.DocumentSplitterDefinition;
import org.apache.camel.model.dataformat.CustomDataFormat;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.model.language.LanguageExpression;
import org.apache.camel.processor.loadbalancer.LoadBalancer;
import org.apache.camel.resume.ConsumerListener;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.spi.AsEndpointUri;
import org.apache.camel.spi.AsPredicate;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Policy;
import org.apache.camel.spi.PredicateExceptionFactory;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.ExpressionAdapter;
import org.slf4j.Logger;

/**
 * Base class for processor types that most XML types extend.
 */
@XmlAccessorType(XmlAccessType.FIELD)
@SuppressWarnings("rawtypes")
public abstract class ProcessorDefinition<Type extends ProcessorDefinition<Type>>
        extends OptionalIdentifiedDefinition<Type>
        implements Block, CopyableDefinition<ProcessorDefinition>, DisabledAwareDefinition {
    @XmlTransient
    private static final AtomicInteger COUNTER = new AtomicInteger();
    @XmlAttribute
    @Metadata(label = "advanced", javaType = "java.lang.Boolean",
              description = "Whether to disable this EIP from the route during build time. Once an EIP has been disabled then it cannot be enabled later at runtime.")
    protected String disabled;
    @XmlTransient
    private final Deque<Block> blocks = new LinkedList<>();
    @XmlTransient
    private ProcessorDefinition<?> parent;
    @XmlTransient
    private RouteConfigurationDefinition routeConfiguration;
    @XmlTransient
    private final List<InterceptStrategy> interceptStrategies = new ArrayList<>();
    @XmlTransient
    private final int index;
    @XmlTransient
    private String inheritErrorHandler; // used for camel-jta

    protected ProcessorDefinition() {
        // every time we create a definition we should inc the counter
        index = COUNTER.getAndIncrement();
    }

    protected ProcessorDefinition(ProcessorDefinition source) {
        super(source);
        this.disabled = source.disabled;
        this.blocks.addAll(source.blocks);
        this.parent = source.parent;
        this.routeConfiguration = source.routeConfiguration;
        this.interceptStrategies.addAll(source.interceptStrategies);
        this.index = source.index;
    }

    private static <T extends ExpressionNode> ExpressionClause<T> createAndSetExpression(T result) {
        ExpressionClause<T> clause = new ExpressionClause<>(result);
        result.setExpression(clause);
        return clause;
    }

    public int getIndex() {
        return index;
    }

    // else to use an optional attribute in JAXB2
    public abstract List<ProcessorDefinition<?>> getOutputs();

    @Override
    public List<NamedNode> getChildren() {
        return new ArrayList<>(getOutputs());
    }

    public boolean isTopLevelOnly() {
        return false;
    }

    public boolean isAbstract() {
        return false;
    }

    public boolean isWrappingEntireOutput() {
        return false;
    }

    @Override
    public void addOutput(ProcessorDefinition<?> output) {
        // grab camel context depends on if this is a regular route or a route
        // configuration
        CamelContext context = this.getCamelContext();
        if (context == null) {
            RouteDefinition route = ProcessorDefinitionHelper.getRoute(this);
            if (route != null) {
                context = route.getCamelContext();
            } else {
                RouteConfigurationDefinition rc = this.getRouteConfiguration();
                if (rc != null) {
                    context = rc.getCamelContext();
                }
            }
        }

        // inject context
        CamelContextAware.trySetCamelContext(output, context);

        if (!(this instanceof OutputNode)) {
            ProcessorDefinition p = getParent();
            p.addOutput(output);
            return;
        }

        if (!blocks.isEmpty()) {
            // let the Block deal with the output
            Block block = blocks.getLast();
            block.addOutput(output);
            return;
        }

        // validate that top-level is only added on the route (eg top level) (or
        // still allow if using advice-with)
        boolean parentIsRoute = RouteDefinition.class.isAssignableFrom(this.getClass())
                || AdviceWithDefinition.class.isAssignableFrom(this.getClass());
        boolean parentIsAlreadyTop = this.isTopLevelOnly();
        boolean nestedOnCompletion = output instanceof OnCompletionDefinition && this instanceof OnCompletionDefinition;
        if (nestedOnCompletion || (output.isTopLevelOnly() && !parentIsRoute && !parentIsAlreadyTop)) {
            throw new IllegalArgumentException(RouteDefinitionHelper.topLevelViolationMessage(this, output));
        }

        output.setParent(this);
        configureChild(output);
        getOutputs().add(output);

        if (context != null && (context.isSourceLocationEnabled()
                || context.isDebugging() || context.isDebugStandby()
                || context.isTracing() || context.isTracingStandby())) {
            // we want to capture source location:line for every output (also when debugging
            // or tracing enabled/standby)
            Resource resource = ProcessorDefinitionHelper.getResource(this);
            ProcessorDefinitionHelper.prepareSourceLocation(resource, output);
        }
    }

    public void clearOutput() {
        getOutputs().clear();
        blocks.clear();
    }

    /**
     * Strategy to execute any custom logic before the {@link Processor} is created.
     */
    public void preCreateProcessor() {
        // noop
    }

    /**
     * Strategy for children to do any custom configuration
     *
     * @param output the child to be added as output to this
     */
    public void configureChild(ProcessorDefinition<?> output) {
        // noop
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Sends the exchange to the given endpoint
     *
     * @param  uri the endpoint to send to
     * @return     the builder
     */
    public Type to(@AsEndpointUri String uri) {
        addOutput(new ToDefinition(uri));
        return asType();
    }

    /**
     * Sends the exchange to the given endpoint
     *
     * @param  uri             the endpoint to send to
     * @param  variableSend    to use a variable as the source for the message body to send.
     * @param  variableReceive to use a variable to store the received message body (only body, not headers).
     * @return                 the builder
     */
    public Type toV(@AsEndpointUri String uri, String variableSend, String variableReceive) {
        ToDefinition to = new ToDefinition(uri);
        to.setVariableSend(variableSend);
        to.setVariableReceive(variableReceive);
        addOutput(to);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @return the builder
     */
    public ToDynamicDefinition toD() {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  uri the dynamic endpoint to send to (resolved using simple language by default)
     * @return     the builder
     */
    public Type toD(@AsEndpointUri String uri) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setUri(uri);
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  uri             the dynamic endpoint to send to (resolved using simple language by default)
     * @param  variableSend    to use a variable as the source for the message body to send.
     * @param  variableReceive to use a variable to store the received message body (only body, not headers).
     * @return                 the builder
     */
    public Type toD(@AsEndpointUri String uri, String variableSend, String variableReceive) {
        ToDynamicDefinition answer = new ToDynamicDefinition(uri);
        answer.setVariableSend(variableSend);
        answer.setVariableReceive(variableReceive);
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  endpointProducerBuilder the dynamic endpoint to send to (resolved using simple language by default)
     * @return                         the builder
     */
    public Type toD(@AsEndpointUri EndpointProducerBuilder endpointProducerBuilder) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setEndpointProducerBuilder(endpointProducerBuilder);
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  endpointProducerBuilder the dynamic endpoint to send to (resolved using simple language by default)
     * @param  variableSend            to use a variable as the source for the message body to send.
     * @param  variableReceive         to use a variable to store the received message body (only body, not headers).
     * @return                         the builder
     */
    public Type toD(
            @AsEndpointUri EndpointProducerBuilder endpointProducerBuilder, String variableSend,
            String variableReceive) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setEndpointProducerBuilder(endpointProducerBuilder);
        answer.setVariableSend(variableSend);
        answer.setVariableReceive(variableReceive);
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  uri       the dynamic endpoint to send to (resolved using simple language by default)
     * @param  cacheSize sets the maximum size used by the {@link org.apache.camel.spi.ProducerCache} which is used to
     *                   cache and reuse producers.
     * @return           the builder
     */
    public Type toD(@AsEndpointUri String uri, int cacheSize) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setUri(uri);
        answer.setCacheSize(Integer.toString(cacheSize));
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  endpointProducerBuilder the dynamic endpoint to send to (resolved using simple language by default)
     * @param  cacheSize               sets the maximum size used by the {@link org.apache.camel.spi.ProducerCache}
     *                                 which is used to cache and reuse producers.
     * @return                         the builder
     */
    public Type toD(@AsEndpointUri EndpointProducerBuilder endpointProducerBuilder, int cacheSize) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setEndpointProducerBuilder(endpointProducerBuilder);
        answer.setCacheSize(Integer.toString(cacheSize));
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  uri                   the dynamic endpoint to send to (resolved using simple language by default)
     * @param  ignoreInvalidEndpoint ignore the invalidate endpoint exception when try to create a producer with that
     *                               endpoint
     * @return                       the builder
     */
    public Type toD(@AsEndpointUri String uri, boolean ignoreInvalidEndpoint) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setUri(uri);
        answer.setIgnoreInvalidEndpoint(Boolean.toString(ignoreInvalidEndpoint));
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given dynamic endpoint
     *
     * @param  endpointProducerBuilder the dynamic endpoint to send to (resolved using simple language by default)
     * @param  ignoreInvalidEndpoint   ignore the invalidate endpoint exception when try to create a producer with that
     *                                 endpoint
     * @return                         the builder
     */
    public Type toD(@AsEndpointUri EndpointProducerBuilder endpointProducerBuilder, boolean ignoreInvalidEndpoint) {
        ToDynamicDefinition answer = new ToDynamicDefinition();
        answer.setEndpointProducerBuilder(endpointProducerBuilder);
        answer.setIgnoreInvalidEndpoint(Boolean.toString(ignoreInvalidEndpoint));
        addOutput(answer);
        return asType();
    }

    /**
     * Sends the exchange to the given endpoint
     *
     * @param  uri  the String formatted endpoint uri to send to
     * @param  args arguments for the string formatting of the uri
     * @return      the builder
     */
    public Type toF(@AsEndpointUri String uri, Object... args) {
        addOutput(new ToDefinition(String.format(uri, args)));
        return asType();
    }

    /**
     * Sends the exchange to the given endpoint
     *
     * @param  endpoint the endpoint to send to
     * @return          the builder
     */
    public Type to(Endpoint endpoint) {
        addOutput(new ToDefinition(endpoint));
        return asType();
    }

    /**
     * Sends the exchange to the given endpoint
     *
     * @param  endpoint the endpoint to send to
     * @return          the builder
     */
    public Type to(@AsEndpointUri EndpointProducerBuilder endpoint) {
        addOutput(new ToDefinition(endpoint));
        return asType();
    }

    /**
     * Sends the exchange with certain exchange pattern to the given endpoint
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern the pattern to use for the message exchange
     * @param  uri     the endpoint to send to
     * @return         the builder
     */
    public Type to(ExchangePattern pattern, @AsEndpointUri String uri) {
        addOutput(new ToDefinition(uri, pattern));
        return asType();
    }

    /**
     * Sends the exchange with certain exchange pattern to the given endpoint
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern  the pattern to use for the message exchange
     * @param  endpoint the endpoint to send to
     * @return          the builder
     */
    public Type to(ExchangePattern pattern, Endpoint endpoint) {
        addOutput(new ToDefinition(endpoint, pattern));
        return asType();
    }

    /**
     * Sends the exchange with certain exchange pattern to the given endpoint
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern  the pattern to use for the message exchange
     * @param  endpoint the endpoint to send to
     * @return          the builder
     */
    public Type to(ExchangePattern pattern, EndpointProducerBuilder endpoint) {
        addOutput(new ToDefinition(endpoint, pattern));
        return asType();
    }

    /**
     * Sends the exchange to a list of endpoints, one after the other, as {@code to(a).to(b)} does. To send to one
     * endpoint with variables, use {@link #toV(String, String, String)}.
     *
     * @param  uris                     list of endpoints to send to
     * @return                          the builder
     * @throws IllegalArgumentException if a uri is null or empty
     */
    public Type to(@AsEndpointUri String... uris) {
        checkUris(uris);
        for (String uri : uris) {
            addOutput(new ToDefinition(uri));
        }
        return asType();
    }

    /**
     * Sends the exchange to a list of endpoints
     *
     * @param  endpoints list of endpoints to send to
     * @return           the builder
     */
    public Type to(Endpoint... endpoints) {
        for (Endpoint endpoint : endpoints) {
            addOutput(new ToDefinition(endpoint));
        }
        return asType();
    }

    /**
     * Sends the exchange to a list of endpoints
     *
     * @param  endpoints list of endpoints to send to
     * @return           the builder
     */
    public Type to(@AsEndpointUri EndpointProducerBuilder... endpoints) {
        for (EndpointProducerBuilder endpoint : endpoints) {
            addOutput(new ToDefinition(endpoint));
        }
        return asType();
    }

    /**
     * Sends the exchange to a list of endpoints
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern                  the pattern to use for the message exchanges
     * @param  uris                     list of endpoints to send to
     * @return                          the builder
     * @throws IllegalArgumentException if a uri is null or empty
     */
    public Type to(ExchangePattern pattern, @AsEndpointUri String... uris) {
        checkUris(uris);
        for (String uri : uris) {
            addOutput(new ToDefinition(uri, pattern));
        }
        return asType();
    }

    /**
     * A null or empty uri in {@code to(String...)} is refused here, where the route is built, so the stack trace has
     * the line of the route. Otherwise the route fails to start with "Either 'uri' or 'ref' must be specified", which
     * names no uri. {@code to(uri, null, "name")} is most often a {@code toV} with variables, so the message says so
     * (CAMEL-28576).
     */
    private static void checkUris(String[] uris) {
        if (uris == null) {
            throw new IllegalArgumentException("to(String...) needs the uris of the endpoints to send to");
        }
        for (int i = 0; i < uris.length; i++) {
            if (uris[i] == null || uris[i].isBlank()) {
                StringJoiner list = new StringJoiner(", ", "to(", ")");
                for (String uri : uris) {
                    list.add(uri == null ? "null" : "\"" + uri + "\"");
                }
                String msg = list + ": to(String...) sends to each uri in turn, and uri " + (i + 1) + " of "
                             + uris.length + " is " + (uris[i] == null ? "null" : "empty")
                             + ". To send to one endpoint with variables, use toV(uri, variableSend, variableReceive)";
                if (uris.length == 3 && uris[0] != null && !uris[0].isBlank()) {
                    msg += ", such as " + list.toString().replaceFirst("^to\\(", "toV(");
                }
                throw new IllegalArgumentException(msg);
            }
        }
    }

    /**
     * Sends the exchange to a list of endpoints
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern   the pattern to use for the message exchanges
     * @param  endpoints list of endpoints to send to
     * @return           the builder
     */
    public Type to(ExchangePattern pattern, Endpoint... endpoints) {
        for (Endpoint endpoint : endpoints) {
            addOutput(new ToDefinition(endpoint, pattern));
        }
        return asType();
    }

    /**
     * Sends the exchange to a list of endpoints
     * <p>
     * Notice the existing MEP is preserved
     *
     * @param  pattern   the pattern to use for the message exchanges
     * @param  endpoints list of endpoints to send to
     * @return           the builder
     */
    public Type to(ExchangePattern pattern, @AsEndpointUri EndpointProducerBuilder... endpoints) {
        for (EndpointProducerBuilder endpoint : endpoints) {
            addOutput(new ToDefinition(endpoint, pattern));
        }
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/exchange-pattern.html">ExchangePattern:</a> set the {@link ExchangePattern} into
     * the {@link Exchange}.
     * <p>
     * The pattern set on the {@link Exchange} will be changed from this point going forward.
     *
     * @param  exchangePattern instance of {@link ExchangePattern}
     * @return                 the builder
     */
    public Type setExchangePattern(ExchangePattern exchangePattern) {
        addOutput(new SetExchangePatternDefinition(exchangePattern));
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/exchange-pattern.html">ExchangePattern:</a> set the {@link ExchangePattern} into
     * the {@link Exchange}.
     * <p>
     * The pattern set on the {@link Exchange} will be changed from this point going forward.
     *
     * @param  exchangePattern the exchange pattern
     * @return                 the builder
     */
    public Type setExchangePattern(String exchangePattern) {
        addOutput(new SetExchangePatternDefinition(exchangePattern));
        return asType();
    }

    /**
     * Sets the id of this node.
     * <p>
     * <b>Important:</b> If you want to set the id of the route, then you <b>must</b> use {@link #routeId(String)}
     * instead.
     *
     * @param  id the id
     * @return    the builder
     */
    @Override
    public Type id(String id) {
        // special for choice otherwise
        if (this instanceof ChoiceDefinition cbr) {
            if (cbr.getOtherwise() != null) {
                if (cbr.getOtherwise().getOutputs().isEmpty()) {
                    cbr.getOtherwise().id(id);
                } else {
                    var last = cbr.getOtherwise().getOutputs().get(cbr.getOtherwise().getOutputs().size() - 1);
                    last.id(id);
                }
            } else if (!cbr.getWhenClauses().isEmpty()) {
                var last = cbr.getWhenClauses().get(cbr.getWhenClauses().size() - 1);
                if (last.getOutputs().isEmpty()) {
                    last.setId(id);
                } else {
                    var p = last.getOutputs().get(last.getOutputs().size() - 1);
                    p.id(id);
                }
            } else {
                cbr.setId(id);
            }
            return asType();
        }

        if (this instanceof OutputNode && getOutputs().isEmpty()) {
            // set id on this
            setId(id);
        } else {
            List<ProcessorDefinition<?>> outputs = null;
            if (this instanceof NoOutputDefinition<Type>) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else if (this instanceof OutputExpressionNode) {
                outputs = getOutputs();
            } else if (this instanceof ExpressionNode) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else {
                outputs = getOutputs();
            }

            // set it on last output as this is what the user means to do
            // for Block(s) with non empty getOutputs() the id probably refers
            // to the last definition in the current Block
            if (!blocks.isEmpty()) {
                if (blocks.getLast() instanceof ProcessorDefinition) {
                    ProcessorDefinition<?> block = (ProcessorDefinition<?>) blocks.getLast();
                    if (!block.getOutputs().isEmpty()) {
                        outputs = block.getOutputs();
                    }
                }
            }
            if (outputs != null && !outputs.isEmpty()) {
                // set id on last output
                outputs.get(outputs.size() - 1).setId(id);
            } else {
                // the output could be empty
                setId(id);
            }
        }

        return asType();
    }

    /**
     * Set the route id for this route.
     * <p>
     * <b>Important: </b> Each route in the same {@link org.apache.camel.CamelContext} must have a <b>unique</b> route
     * id. If you use the API from {@link org.apache.camel.CamelContext} or {@link ModelCamelContext} to add routes,
     * then any new routes which have a route id that matches an old route, then the old route is replaced by the new
     * route.
     *
     * @param  id the route id, should be unique
     * @return    the builder
     */
    public Type routeId(String id) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            if (route.hasCustomIdAssigned()) {
                throw new IllegalArgumentException("You can only set routeId one time per route.");
            }
            route.setId(id);
        }

        return asType();
    }

    /**
     * Set the route group for this route.
     *
     * @param  group the route group
     * @return       the builder
     */
    public Type routeGroup(String group) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            route.setGroup(group);
        }

        return asType();
    }

    /**
     * Set the route description for this route
     *
     * @param  description the route description
     * @return             the builder
     */
    public Type routeDescription(String description) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            route.setDescription(description);
        }

        return asType();
    }

    /**
     * Set the route note for this route
     *
     * @param  note the route note
     * @return      the builder
     */
    public Type routeNote(String note) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            route.setNote(note);
        }

        return asType();
    }

    /**
     * Sets a prefix to use for all node ids (not route id).
     *
     * @param  prefixId the prefix
     * @return          the builder
     */
    public Type nodePrefixId(String prefixId) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            route.setNodePrefixId(prefixId);
        }

        return asType();
    }

    /**
     * Sets the description of this node.
     * <p>
     * <b>Important:</b> If you want to set the description of the route, then you <b>must</b> use
     * {@link #routeDescription(String)} instead.
     *
     * @param  description the description
     * @return             the builder
     */
    @Override
    public Type description(String description) {
        // special for choice otherwise
        if (this instanceof ChoiceDefinition cbr) {
            if (cbr.getOtherwise() != null) {
                if (cbr.getOtherwise().getOutputs().isEmpty()) {
                    cbr.getOtherwise().description(description);
                } else {
                    var last = cbr.getOtherwise().getOutputs().get(cbr.getOtherwise().getOutputs().size() - 1);
                    last.description(description);
                }
            } else if (!cbr.getWhenClauses().isEmpty()) {
                var last = cbr.getWhenClauses().get(cbr.getWhenClauses().size() - 1);
                if (last.getOutputs().isEmpty()) {
                    last.setDescription(description);
                } else {
                    var p = last.getOutputs().get(last.getOutputs().size() - 1);
                    p.description(description);
                }
            } else {
                cbr.setDescription(description);
            }
            return asType();
        }

        if (this instanceof OutputNode && getOutputs().isEmpty()) {
            // set description on this
            setDescription(description);
        } else {
            List<ProcessorDefinition<?>> outputs = null;
            if (this instanceof NoOutputDefinition<Type>) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else if (this instanceof OutputExpressionNode) {
                outputs = getOutputs();
            } else if (this instanceof ExpressionNode) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else {
                outputs = getOutputs();
            }

            // set it on last output as this is what the user means to do
            // for Block(s) with non empty getOutputs() the id probably refers
            // to the last definition in the current Block
            if (!blocks.isEmpty()) {
                if (blocks.getLast() instanceof ProcessorDefinition) {
                    ProcessorDefinition<?> block = (ProcessorDefinition<?>) blocks.getLast();
                    if (!block.getOutputs().isEmpty()) {
                        outputs = block.getOutputs();
                    }
                }
            }
            if (outputs != null && !outputs.isEmpty()) {
                // set description on last output
                outputs.get(outputs.size() - 1).setDescription(description);
            } else {
                // the output could be empty
                setDescription(description);
            }
        }

        return asType();
    }

    /**
     * Sets the note of this node.
     *
     * @param  note the note
     * @return      the builder
     */
    @Override
    public Type note(String note) {
        // special for choice otherwise
        if (this instanceof ChoiceDefinition cbr) {
            if (cbr.getOtherwise() != null) {
                if (cbr.getOtherwise().getOutputs().isEmpty()) {
                    cbr.getOtherwise().note(note);
                } else {
                    var last = cbr.getOtherwise().getOutputs().get(cbr.getOtherwise().getOutputs().size() - 1);
                    last.note(note);
                }
            } else if (!cbr.getWhenClauses().isEmpty()) {
                var last = cbr.getWhenClauses().get(cbr.getWhenClauses().size() - 1);
                if (last.getOutputs().isEmpty()) {
                    last.note(note);
                } else {
                    var p = last.getOutputs().get(last.getOutputs().size() - 1);
                    p.note(note);
                }
            } else {
                cbr.setNote(note);
            }
            return asType();
        }

        if (this instanceof OutputNode && getOutputs().isEmpty()) {
            // set note on this
            setNote(note);
        } else {
            List<ProcessorDefinition<?>> outputs = null;
            if (this instanceof NoOutputDefinition<Type>) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else if (this instanceof OutputExpressionNode) {
                outputs = getOutputs();
            } else if (this instanceof ExpressionNode) {
                // this does not accept output so it should be on the parent
                if (getParent() != null) {
                    outputs = getParent().getOutputs();
                }
            } else {
                outputs = getOutputs();
            }

            // set it on last output as this is what the user means to do
            // for Block(s) with non empty getOutputs() the id probably refers
            // to the last definition in the current Block
            if (!blocks.isEmpty()) {
                if (blocks.getLast() instanceof ProcessorDefinition) {
                    ProcessorDefinition<?> block = (ProcessorDefinition<?>) blocks.getLast();
                    if (!block.getOutputs().isEmpty()) {
                        outputs = block.getOutputs();
                    }
                }
            }
            if (outputs != null && !outputs.isEmpty()) {
                // set note on last output
                outputs.get(outputs.size() - 1).setNote(note);
            } else {
                // the output could be empty
                setNote(note);
            }
        }

        return asType();
    }

    /**
     * Whether to disable this EIP from the route during build time. Once an EIP has been disabled then it cannot be
     * enabled later at runtime.
     */
    public Type disabled() {
        return disabled("true");
    }

    /**
     * Whether to disable this EIP from the route during build time. Once an EIP has been disabled then it cannot be
     * enabled later at runtime.
     */
    public Type disabled(boolean disabled) {
        return disabled(disabled ? "true" : "false");
    }

    /**
     * Whether to disable this EIP from the route during build time. Once an EIP has been disabled then it cannot be
     * enabled later at runtime.
     */
    public Type disabled(String disabled) {
        if (this instanceof OutputNode && getOutputs().isEmpty()) {
            // set id on this
            setDisabled(disabled);
        } else {
            // set it on last output as this is what the user means to do
            // for Block(s) with non empty getOutputs() the id probably refers
            // to the last definition in the current Block
            final List<ProcessorDefinition<?>> definitions = getProcessorDefinitions();
            if (!getOutputs().isEmpty()) {
                definitions.get(definitions.size() - 1).setDisabled(disabled);
            } else {
                // the output could be empty
                setDisabled(disabled);
            }
        }

        return asType();
    }

    private List<ProcessorDefinition<?>> getProcessorDefinitions() {
        List<ProcessorDefinition<?>> outputs = getOutputs();
        if (!blocks.isEmpty()) {
            if (blocks.getLast() instanceof ProcessorDefinition) {
                ProcessorDefinition<?> block = (ProcessorDefinition<?>) blocks.getLast();
                if (!block.getOutputs().isEmpty()) {
                    outputs = block.getOutputs();
                }
            }
        }
        return outputs;
    }

    /**
     * <a href="http://camel.apache.org/multicast.html">Multicast EIP:</a> Multicasts messages to all its child outputs;
     * so that each processor and destination gets a copy of the original message to avoid the processors interfering
     * with each other.
     *
     * @return the builder
     */
    public MulticastDefinition multicast() {
        MulticastDefinition answer = new MulticastDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/multicast.html">Multicast EIP:</a> Multicasts messages to all its child outputs;
     * so that each processor and destination gets a copy of the original message to avoid the processors interfering
     * with each other.
     *
     * @param  aggregationStrategy the strategy used to aggregate responses for every part
     * @param  parallelProcessing  if is <code>true</code> camel will fork thread to call the endpoint producer
     * @return                     the builder
     */
    public MulticastDefinition multicast(AggregationStrategy aggregationStrategy, boolean parallelProcessing) {
        MulticastDefinition answer = new MulticastDefinition();
        addOutput(answer);
        answer.setAggregationStrategy(aggregationStrategy);
        answer.setParallelProcessing(Boolean.toString(parallelProcessing));
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/multicast.html">Multicast EIP:</a> Multicasts messages to all its child outputs;
     * so that each processor and destination gets a copy of the original message to avoid the processors interfering
     * with each other.
     *
     * @param  aggregationStrategy the strategy used to aggregate responses for every part
     * @return                     the builder
     */
    public MulticastDefinition multicast(AggregationStrategy aggregationStrategy) {
        MulticastDefinition answer = new MulticastDefinition();
        addOutput(answer);
        answer.setAggregationStrategy(aggregationStrategy);
        return answer;
    }

    /**
     * Routes the message to a sequence of processors which is grouped together as one logical name.
     *
     * @return the builder
     */
    public StepDefinition step() {
        StepDefinition answer = new StepDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Routes the message to a sequence of processors which is grouped together as one logical name.
     *
     * @param  id unique id of the step within the camel context
     * @return    the builder
     */
    public StepDefinition step(String id) {
        StepDefinition answer = new StepDefinition();
        answer.setId(id);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href= "https://camel.apache.org/components/latest/eips/pipeline-eip.html">Pipes and Filters EIP:</a> Creates a
     * {@link org.apache.camel.processor.Pipeline} so that the message will get processed by each endpoint in turn and
     * for request/response the output of one endpoint will be the input of the next endpoint
     *
     * @return the builder
     */
    public PipelineDefinition pipeline() {
        PipelineDefinition answer = new PipelineDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * <a href= "https://camel.apache.org/components/latest/eips/pipeline-eip.html">Pipes and Filters EIP:</a> Creates a
     * {@link org.apache.camel.processor.Pipeline} of the list of endpoints so that the message will get processed by
     * each endpoint in turn and for request/response the output of one endpoint will be the input of the next endpoint
     *
     * @param  uris list of endpoints
     * @return      the builder
     */
    public Type pipeline(@AsEndpointUri String... uris) {
        PipelineDefinition answer = new PipelineDefinition();
        addOutput(answer);
        answer.to(uris);
        return asType();
    }

    /**
     * <a href= "https://camel.apache.org/components/latest/eips/pipeline-eip.html">Pipes and Filters EIP:</a> Creates a
     * {@link org.apache.camel.processor.Pipeline} of the list of endpoints so that the message will get processed by
     * each endpoint in turn and for request/response the output of one endpoint will be the input of the next endpoint
     *
     * @param  endpoints list of endpoints
     * @return           the builder
     */
    public Type pipeline(Endpoint... endpoints) {
        PipelineDefinition answer = new PipelineDefinition();
        addOutput(answer);
        answer.to(endpoints);
        return asType();
    }

    /**
     * Continues processing the {@link org.apache.camel.Exchange} using asynchronous routing engine.
     *
     * @return the builder
     */
    public ThreadsDefinition threads() {
        ThreadsDefinition answer = new ThreadsDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Continues processing the {@link org.apache.camel.Exchange} using asynchronous routing engine.
     *
     * @param  poolSize the core pool size
     * @return          the builder
     */
    public ThreadsDefinition threads(int poolSize) {
        ThreadsDefinition answer = new ThreadsDefinition();
        answer.setPoolSize(Integer.toString(poolSize));
        addOutput(answer);
        return answer;
    }

    /**
     * Continues processing the {@link org.apache.camel.Exchange} using asynchronous routing engine.
     *
     * @param  poolSize    the core pool size
     * @param  maxPoolSize the maximum pool size
     * @return             the builder
     */
    public ThreadsDefinition threads(int poolSize, int maxPoolSize) {
        ThreadsDefinition answer = new ThreadsDefinition();
        answer.setPoolSize(Integer.toString(poolSize));
        answer.setMaxPoolSize(Integer.toString(maxPoolSize));
        addOutput(answer);
        return answer;
    }

    /**
     * Continues processing the {@link org.apache.camel.Exchange} using asynchronous routing engine.
     *
     * @param  poolSize    the core pool size
     * @param  maxPoolSize the maximum pool size
     * @param  threadName  the thread pool name
     * @return             the builder
     */
    public ThreadsDefinition threads(int poolSize, int maxPoolSize, String threadName) {
        ThreadsDefinition answer = new ThreadsDefinition();
        answer.setPoolSize(Integer.toString(poolSize));
        answer.setMaxPoolSize(Integer.toString(maxPoolSize));
        answer.setThreadName(threadName);
        addOutput(answer);
        return answer;
    }

    /**
     * Ends the current block
     *
     * @return the builder
     */
    public ProcessorDefinition<?> end() {
        ProcessorDefinition<?> defn = this;

        // when using choice .. when .. otherwise - doTry .. doCatch ..
        // doFinally we should always
        // end the choice/try definition to avoid having to use 2 x end() in the
        // route
        // this is counter intuitive for end users
        // TODO (camel-3.0): this should be done inside of TryDefinition or even
        // better
        // in Block(s) in general, but the api needs to be revisited for that.
        if (defn instanceof TryDefinition || defn instanceof ChoiceDefinition) {
            popBlock();
        }

        if (blocks.isEmpty()) {
            if (parent == null) {
                return this.endParent();
            }
            return parent.endParent();
        }
        popBlock();
        return this.endParent();
    }

    /**
     * Strategy to allow {@link ProcessorDefinition}s to have special logic when using end() in the DSL to return back
     * to the intended parent.
     * <p>
     * For example a content based router we return back to the {@link ChoiceDefinition} when we end() from a
     * {@link WhenDefinition}.
     *
     * @return the end
     */
    public ProcessorDefinition<?> endParent() {
        return this;
    }

    /**
     * Ends the current block and returns back to the {@link ChoiceDefinition choice()} DSL.
     * <p>
     * <b>Important:</b> If you want to end the entire choice block, then use {@link #end()} instead. The purpose of
     * {@link #endChoice()} is to return <i>control</i> back to the {@link ChoiceDefinition choice()} DSL, so you can
     * add subsequent <code>when</code> and <code>otherwise</code> to the choice. There can be situations where you
     * would need to use {@link #endChoice()} often when you add additional EIPs inside the <code>when</code>'s, and the
     * DSL <i>loses</i> scope when using a regular {@link #end()}, and you would need to use this {@link #endChoice()}
     * to return back the scope to the {@link ChoiceDefinition choice()} DSL.
     * <p>
     * For more details and examples see the
     * <a href="https://camel.apache.org/components/latest/eips/choice-eip.html">Choice EIP</a> documentation.
     *
     * @return                          the choice builder
     * @throws IllegalArgumentException if ending the current block does not get back to a choice
     */
    public ChoiceDefinition endChoice() {
        ProcessorDefinition<?> def = this;

        // are we already a choice
        if (def instanceof ChoiceDefinition cho) {
            return cho;
        }

        // end and find the choice
        def = end();
        if (def instanceof RouteDefinition) {
            // okay that was too far down so go back up
            def = this;
        }

        // are we already a choice?
        if (def instanceof ChoiceDefinition choice) {
            return choice;
        } else {
            throw wrongBlock("endChoice()", "choice", ChoiceDefinition.class, def);
        }
    }

    /**
     * The error when an endXxx() method does not get back to its block: the block is further out, as only the current
     * block is ended, or there is none (CAMEL-28621). Names only the EIP that was reached, as its steps can have values
     * that do not belong in an error.
     */
    private static IllegalArgumentException wrongBlock(
            String method, String block, Class<?> type, ProcessorDefinition<?> reached) {
        if (isInside(type, reached)) {
            return new IllegalArgumentException(
                    method + " reached " + reached.getShortName() + ", which is not a " + block
                                                + ": close the inner blocks with end() first, such as end()." + method);
        }
        return new IllegalArgumentException(
                method + " has no " + block + " to go back to: call it only inside a " + block + " block");
    }

    private static boolean isInside(Class<?> type, ProcessorDefinition<?> definition) {
        for (ProcessorDefinition<?> p = definition.getParent(); p != null; p = p.getParent()) {
            if (type.isInstance(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ends the current block and returns back to the {@link TryDefinition doTry()} DSL.
     *
     * @return                          the builder
     * @throws IllegalArgumentException if ending the current block does not get back to a doTry
     */
    public TryDefinition endDoTry() {
        ProcessorDefinition<?> def = this;

        // are we already a try?
        if (def instanceof TryDefinition td) {
            // then we need special logic to end
            def = td.onEndDoTry();
        } else {
            // okay end this and get back to the try
            def = end();
            if (def instanceof CatchDefinition || def instanceof FinallyDefinition) {
                // we ended a block inside doCatch or doFinally, so go back to the try that owns it
                def = def.getParent();
            }
        }
        if (def instanceof TryDefinition answer) {
            return answer;
        }
        throw wrongBlock("endDoTry()", "doTry", TryDefinition.class, def);
    }

    /**
     * Ends the current block inside doCatch, such as a filter, and returns back to the {@link CatchDefinition
     * doCatch()} DSL.
     *
     * @return                          the builder
     * @throws IllegalArgumentException if ending the current block does not get back to a doCatch
     */
    public CatchDefinition endDoCatch() {
        ProcessorDefinition<?> def = this;

        // are we already a doCatch?
        if (def instanceof CatchDefinition catchDefinition) {
            return catchDefinition;
        }

        // okay end this and get back to the doCatch
        def = end();
        if (def instanceof CatchDefinition answer) {
            return answer;
        }
        if (this instanceof TryDefinition && !isInside(CatchDefinition.class, def)) {
            // doCatch() returns the doTry, so without an inner block endDoCatch() is called on the doTry itself
            throw new IllegalArgumentException(
                    "endDoCatch() closes a block inside doCatch, such as a filter, and no such block is open:"
                                               + " remove endDoCatch(), and use end() to end the doTry");
        }
        throw wrongBlock("endDoCatch()", "doCatch", CatchDefinition.class, def);
    }

    /**
     * Ends the current block and returns back to the {@link CircuitBreakerDefinition circuitBreaker()} DSL.
     *
     * @return                          the builder
     * @throws IllegalArgumentException if ending the current block does not get back to a circuitBreaker
     */
    public CircuitBreakerDefinition endCircuitBreaker() {
        ProcessorDefinition<?> def = this;

        // are we already a circuit breaker?
        if (def instanceof CircuitBreakerDefinition circuitBreakerDefinition) {
            return circuitBreakerDefinition;
        }

        // okay end this and get back to the circuit breaker
        def = end();
        if (def instanceof CircuitBreakerDefinition answer) {
            return answer;
        }
        throw wrongBlock("endCircuitBreaker()", "circuitBreaker", CircuitBreakerDefinition.class, def);
    }

    /**
     * <a href="http://camel.apache.org/idempotent-consumer.html">Idempotent consumer EIP:</a> Creates an
     * {@link org.apache.camel.processor.idempotent.IdempotentConsumer IdempotentConsumer} using a fluent builder.
     */
    public ExpressionClause<IdempotentConsumerDefinition> idempotentConsumer() {
        IdempotentConsumerDefinition answer = new IdempotentConsumerDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/idempotent-consumer.html">Idempotent consumer EIP:</a> Creates an
     * {@link org.apache.camel.processor.idempotent.IdempotentConsumer IdempotentConsumer} to avoid duplicate messages
     *
     * @param  messageIdExpression expression to test of duplicate messages
     * @return                     the builder
     */
    public IdempotentConsumerDefinition idempotentConsumer(Expression messageIdExpression) {
        IdempotentConsumerDefinition answer = new IdempotentConsumerDefinition();
        answer.setExpression(ExpressionNodeHelper.toExpressionDefinition(messageIdExpression));
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/idempotent-consumer.html">Idempotent consumer EIP:</a> Creates an
     * {@link org.apache.camel.processor.idempotent.IdempotentConsumer IdempotentConsumer} to avoid duplicate messages
     *
     * @param  messageIdExpression  expression to test of duplicate messages
     * @param  idempotentRepository the repository to use for duplicate check
     * @return                      the builder
     */
    public IdempotentConsumerDefinition idempotentConsumer(
            Expression messageIdExpression, IdempotentRepository idempotentRepository) {
        IdempotentConsumerDefinition answer = new IdempotentConsumerDefinition(
                messageIdExpression,
                idempotentRepository);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/message-filter.html">Message Filter EIP:</a> Creates a predicate expression
     * which only if it is <code>true</code> then the exchange is forwarded to the destination
     *
     * @return the clause used to create the filter expression
     */
    @AsPredicate
    public ExpressionClause<? extends FilterDefinition> filter() {
        FilterDefinition filter = new FilterDefinition();
        addOutput(filter);
        return createAndSetExpression(filter);
    }

    /**
     * <a href="http://camel.apache.org/message-filter.html">Message Filter EIP:</a> Creates a predicate which is
     * applied and only if it is <code>true</code> then the exchange is forwarded to the destination
     *
     * @param  predicate predicate to use
     * @return           the builder
     */
    public FilterDefinition filter(@AsPredicate Predicate predicate) {
        FilterDefinition filter = new FilterDefinition(predicate);
        addOutput(filter);
        return filter;
    }

    /**
     * <a href="http://camel.apache.org/message-filter.html">Message Filter EIP:</a> Creates a predicate expression
     * which only if it is <code>true</code> then the exchange is forwarded to the destination
     *
     * @param  expression the predicate expression to use
     * @return            the builder
     */
    public FilterDefinition filter(@AsPredicate ExpressionDefinition expression) {
        FilterDefinition filter = new FilterDefinition(expression);
        addOutput(filter);
        return filter;
    }

    /**
     * <a href="http://camel.apache.org/message-filter.html">Message Filter EIP:</a> Creates a predicate language
     * expression which only if it is <code>true</code> then the exchange is forwarded to the destination
     *
     * @param  language   language for expression
     * @param  expression the expression
     * @return            the builder
     */
    public FilterDefinition filter(String language, @AsPredicate String expression) {
        return filter(new LanguageExpression(language, expression));
    }

    /**
     * Creates a validation expression which only if it is <code>true</code> then the exchange is forwarded to the
     * destination. Otherwise a {@link org.apache.camel.support.processor.PredicateValidationException} is thrown.
     *
     * @param  expression the predicate
     * @return            the builder
     */
    public Type validate(@AsPredicate ExpressionDefinition expression) {
        ValidateDefinition answer = new ValidateDefinition(expression);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a validation expression which only if it is <code>true</code> then the exchange is forwarded to the
     * destination. Otherwise a {@link org.apache.camel.support.processor.PredicateValidationException} is thrown.
     *
     * @param  predicate the predicate
     * @return           the builder
     */
    public Type validate(@AsPredicate Predicate predicate) {
        ValidateDefinition answer = new ValidateDefinition(predicate);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a validation expression which only if it is <code>true</code> then the exchange is forwarded to the
     * destination. Otherwise a {@link org.apache.camel.support.processor.PredicateValidationException} is thrown.
     *
     * @return the builder
     */
    @AsPredicate
    public ExpressionClause<ProcessorDefinition<Type>> validate() {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        ValidateDefinition answer = new ValidateDefinition((Expression) clause);
        addOutput(answer);
        return clause;
    }

    /**
     * Creates a validation expression which only if it is <code>true</code> then the exchange is forwarded to the
     * destination. Otherwise a {@link org.apache.camel.support.processor.PredicateValidationException} is thrown.
     *
     * @return the builder
     */
    public ExpressionClause<ProcessorDefinition<Type>> validate(PredicateExceptionFactory predicateExceptionFactory) {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        ValidateDefinition answer = new ValidateDefinition((Expression) clause);
        answer.predicateExceptionFactory(predicateExceptionFactory);
        addOutput(answer);
        return clause;
    }

    /**
     * Creates a Cache EIP that caches the result of the nested processing steps.
     * <p>
     * The cache key is computed from the given expression. On cache hit, the cached value is set as the message body
     * and the nested steps are skipped. On cache miss, the nested steps execute and the result is cached.
     *
     * @return the clause to set the cache key expression
     * @since  4.23
     */
    public ExpressionClause<CacheDefinition> cache() {
        CacheDefinition answer = new CacheDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * Creates a Cache EIP that caches the result of the nested processing steps.
     * <p>
     * The cache key is computed from the given expression. On cache hit, the cached value is set as the message body
     * and the nested steps are skipped. On cache miss, the nested steps execute and the result is cached.
     *
     * @param  cacheKeyExpression expression to compute the cache key
     * @return                    the builder
     * @since                     4.23
     */
    public CacheDefinition cache(Expression cacheKeyExpression) {
        CacheDefinition answer = new CacheDefinition(cacheKeyExpression);
        addOutput(answer);
        return answer;
    }

    /**
     * Creates a Circuit Breaker EIP.
     * <p>
     * This requires having an implementation on the classpath such as camel-microprofile-fault-tolerance.
     *
     * @return the builder
     */
    public CircuitBreakerDefinition circuitBreaker() {
        CircuitBreakerDefinition answer = new CircuitBreakerDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Creates an A2A Sub Task EIP.
     * <p>
     * This requires having camel-a2a on the classpath.
     *
     * @return the builder
     */
    public A2ASubTaskDefinition a2aSubTask() {
        A2ASubTaskDefinition answer = new A2ASubTaskDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Creates a Kamelet EIP.
     * <p>
     * This requires having camel-kamelet on the classpath.
     *
     * @return the builder
     */
    public KameletDefinition kamelet(String name) {
        KameletDefinition answer = new KameletDefinition();
        answer.setName(name);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/load-balancer.html">Load Balancer EIP:</a> Creates a loadbalance
     *
     * @return the builder
     */
    public LoadBalanceDefinition loadBalance() {
        LoadBalanceDefinition answer = new LoadBalanceDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/load-balancer.html">Load Balancer EIP:</a> Creates a loadbalance
     *
     * @param  loadBalancer a custom load balancer to use
     * @return              the builder
     */
    public LoadBalanceDefinition loadBalance(LoadBalancer loadBalancer) {
        LoadBalanceDefinition answer = new LoadBalanceDefinition();
        addOutput(answer);
        return answer.loadBalance(loadBalancer);
    }

    /**
     * Creates a log message to be logged at INFO level.
     *
     * @param  logLanguage to use a custom log language such as groovy
     * @param  message     the log message (you can use simple language syntax)
     * @return             the builder
     */
    public Type log(String logLanguage, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLogLanguage(logLanguage);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at INFO level.
     *
     * @param  logLanguage  to use a custom log language such as groovy
     * @param  loggingLevel the logging level to use
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(String logLanguage, LoggingLevel loggingLevel, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        answer.setLogLanguage(logLanguage);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at INFO level.
     *
     * @param  message the log message (you can use simple language syntax)
     * @return         the builder
     */
    public Type log(String message) {
        LogDefinition answer = new LogDefinition(message);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at the given level.
     *
     * @param  loggingLevel the logging level to use
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(LoggingLevel loggingLevel, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at the given level and name.
     *
     * @param  loggingLevel the logging level to use
     * @param  logName      the log name to use
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(LoggingLevel loggingLevel, String logName, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        answer.setLogName(logName);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at the given level using provided logger.
     *
     * @param  loggingLevel the logging level to use
     * @param  logger       the logger to use
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(LoggingLevel loggingLevel, Logger logger, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        answer.setLogger(logger);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at the given level and name.
     *
     * @param  loggingLevel the logging level to use
     * @param  logName      the log name to use
     * @param  marker       log marker name
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(LoggingLevel loggingLevel, String logName, String marker, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        answer.setLogName(logName);
        answer.setMarker(marker);
        addOutput(answer);
        return asType();
    }

    /**
     * Creates a log message to be logged at the given level using provided logger.
     *
     * @param  loggingLevel the logging level to use
     * @param  logger       the logger to use
     * @param  marker       log marker name
     * @param  message      the log message (you can use simple language syntax)
     * @return              the builder
     */
    public Type log(LoggingLevel loggingLevel, Logger logger, String marker, String message) {
        LogDefinition answer = new LogDefinition(message);
        answer.setLoggingLevel(loggingLevel.name());
        answer.setLogger(logger);
        answer.setMarker(marker);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/content-based-router.html">Content Based Router EIP:</a> Creates a choice of one
     * or more predicates with an otherwise clause
     *
     * @return the builder for a choice expression
     */
    public ChoiceDefinition choice() {
        ChoiceDefinition answer = new ChoiceDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Routes to a fixed endpoint using a literal selector lookup.
     *
     * @param  selector the expression to evaluate once per entry
     * @return          the switch builder
     */
    public SwitchDefinition doSwitch(Expression selector) {
        SwitchDefinition answer = new SwitchDefinition(selector);
        addOutput(answer);
        return answer;
    }

    /**
     * Routes to a fixed endpoint using a literal selector lookup.
     *
     * @return the selector expression builder
     */
    public ExpressionClause<SwitchDefinition> doSwitch() {
        SwitchDefinition answer = new SwitchDefinition();
        ExpressionClause<SwitchDefinition> clause = new ExpressionClause<>(answer);
        answer.setSelector(new ExpressionSubElementDefinition((Expression) clause));
        addOutput(answer);
        return clause;
    }

    /**
     * Creates a try/catch block
     *
     * @return the builder for a tryBlock expression
     */
    public TryDefinition doTry() {
        TryDefinition answer = new TryDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/recipient-list.html">Recipient List EIP:</a> Creates a dynamic recipient list
     * allowing you to route messages to a number of dynamically specified recipients.
     * <p>
     * Will use comma as default delimiter.
     *
     * @param  recipients expression to decide the destinations
     * @return            the builder
     */
    public RecipientListDefinition<Type> recipientList(@AsEndpointUri Expression recipients) {
        RecipientListDefinition<Type> answer = new RecipientListDefinition<>(recipients);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/recipient-list.html">Recipient List EIP:</a> Creates a dynamic recipient list
     * allowing you to route messages to a number of dynamically specified recipients
     *
     * @param  recipients expression to decide the destinations
     * @param  delimiter  a custom delimiter to use
     * @return            the builder
     */
    public RecipientListDefinition<Type> recipientList(@AsEndpointUri Expression recipients, String delimiter) {
        RecipientListDefinition<Type> answer = new RecipientListDefinition<>(recipients);
        answer.setDelimiter(delimiter);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/recipient-list.html">Recipient List EIP:</a> Creates a dynamic recipient list
     * allowing you to route messages to a number of dynamically specified recipients
     *
     * @param  delimiter a custom delimiter to use
     * @return           the builder
     */
    @AsEndpointUri
    public ExpressionClause<RecipientListDefinition<Type>> recipientList(String delimiter) {
        RecipientListDefinition<Type> answer = new RecipientListDefinition<>();
        answer.setDelimiter(delimiter);
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/recipient-list.html">Recipient List EIP:</a> Creates a dynamic recipient list
     * allowing you to route messages to a number of dynamically specified recipients
     *
     * @return the expression clause to configure the expression to decide the destinations
     */
    @AsEndpointUri
    public ExpressionClause<RecipientListDefinition<Type>> recipientList() {
        RecipientListDefinition<Type> answer = new RecipientListDefinition<>();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/routing-slip.html">Routing Slip EIP:</a> Creates a routing slip allowing you to
     * route a message consecutively through a series of processing steps where the sequence of steps is not known at
     * design time and can vary for each message.
     * <p>
     * The route slip will be evaluated <i>once</i>, use {@link #dynamicRouter()} if you need even more dynamic routing.
     *
     * @param  expression   to decide the destinations
     * @param  uriDelimiter is the delimiter that will be used to split up the list of URIs in the routing slip.
     * @return              the builder
     */
    public RoutingSlipDefinition<Type> routingSlip(@AsEndpointUri Expression expression, String uriDelimiter) {
        RoutingSlipDefinition<Type> answer = new RoutingSlipDefinition<>(expression, uriDelimiter);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/routing-slip.html">Routing Slip EIP:</a> Creates a routing slip allowing you to
     * route a message consecutively through a series of processing steps where the sequence of steps is not known at
     * design time and can vary for each message.
     * <p>
     * The list of URIs will be split based on the default delimiter {@link RoutingSlipDefinition#DEFAULT_DELIMITER}
     * <p>
     * The route slip will be evaluated <i>once</i>, use {@link #dynamicRouter()} if you need even more dynamic routing.
     *
     * @param  expression to decide the destinations
     * @return            the builder
     */
    public RoutingSlipDefinition<Type> routingSlip(@AsEndpointUri Expression expression) {
        RoutingSlipDefinition<Type> answer = new RoutingSlipDefinition<>(expression);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/routing-slip.html">Routing Slip EIP:</a> Creates a routing slip allowing you to
     * route a message consecutively through a series of processing steps where the sequence of steps is not known at
     * design time and can vary for each message.
     * <p>
     * The list of URIs will be split based on the default delimiter {@link RoutingSlipDefinition#DEFAULT_DELIMITER}
     * <p>
     * The route slip will be evaluated <i>once</i>, use {@link #dynamicRouter()} if you need even more dynamic routing.
     *
     * @return the expression clause to configure the expression to decide the destinations
     */
    public ExpressionClause<RoutingSlipDefinition<Type>> routingSlip() {
        RoutingSlipDefinition<Type> answer = new RoutingSlipDefinition<>();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/dynamic-router.html">Dynamic Router EIP:</a> Creates a dynamic router allowing
     * you to route a message consecutively through a series of processing steps where the sequence of steps is not
     * known at design time and can vary for each message.
     * <p>
     * <br>
     * <b>Important:</b> The expression will be invoked repeatedly until it returns <code>null</code>, so be sure it
     * does that, otherwise it will be invoked endlessly.
     *
     * @param  expression to decide the destinations, which will be invoked repeatedly until it evaluates
     *                    <code>null</code> to indicate no more destinations.
     * @return            the builder
     */
    public DynamicRouterDefinition<Type> dynamicRouter(@AsEndpointUri Expression expression) {
        DynamicRouterDefinition<Type> answer = new DynamicRouterDefinition<>(expression);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/dynamic-router.html">Dynamic Router EIP:</a> Creates a dynamic router allowing
     * you to route a message consecutively through a series of processing steps where the sequence of steps is not
     * known at design time and can vary for each message.
     * <p>
     * <br>
     * <b>Important:</b> The expression will be invoked repeatedly until it returns <code>null</code>, so be sure it
     * does that, otherwise it will be invoked endlessly.
     *
     * @return the expression clause to configure the expression to decide the destinations, which will be invoked
     *         repeatedly until it evaluates <code>null</code> to indicate no more destinations.
     */
    @AsEndpointUri
    public ExpressionClause<DynamicRouterDefinition<Type>> dynamicRouter() {
        DynamicRouterDefinition<Type> answer = new DynamicRouterDefinition<>();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/sampling.html">Sampling Throttler</a> Creates a sampling throttler allowing you
     * to extract a sample of exchanges from the traffic on a route. It is configured with a sampling period, during
     * which only a single exchange is allowed to pass through. All other exchanges will be stopped.
     * <p>
     * Default period is one second.
     *
     * @return the builder
     */
    public SamplingDefinition sample() {
        SamplingDefinition answer = new SamplingDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/sampling.html">Sampling Throttler</a> Creates a sampling throttler allowing you
     * to extract a sample of exchanges from the traffic through a route. It is configured with a sampling period during
     * which only a single exchange is allowed to pass through. All other exchanges will be stopped.
     *
     * @param  samplePeriod this is the sample interval, only one exchange is allowed through in this interval
     * @return              the builder
     */
    public SamplingDefinition sample(Duration samplePeriod) {
        SamplingDefinition answer = new SamplingDefinition(samplePeriod);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/sampling.html">Sampling Throttler</a> Creates a sampling throttler allowing you
     * to extract a sample of exchanges from the traffic through a route. It is configured with a sampling period during
     * which only a single exchange is allowed to pass through. All other exchanges will be stopped.
     *
     * @param  samplePeriod this is the sample interval, only one exchange is allowed through in this interval
     * @return              the builder
     */
    public SamplingDefinition sample(String samplePeriod) {
        SamplingDefinition answer = new SamplingDefinition(samplePeriod);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/sampling.html">Sampling Throttler</a> Creates a sampling throttler allowing you
     * to extract a sample of exchanges from the traffic through a route. It is configured with a sampling message
     * frequency during which only a single exchange is allowed to pass through. All other exchanges will be stopped.
     *
     * @param  messageFrequency this is the sample message frequency, only one exchange is allowed through for this many
     *                          messages received
     * @return                  the builder
     */
    public SamplingDefinition sample(long messageFrequency) {
        SamplingDefinition answer = new SamplingDefinition(messageFrequency);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/splitter.html">Splitter EIP:</a> Creates a splitter allowing you split a message
     * into a number of pieces and process them individually.
     * <p>
     * This splitter responds with the original input message. You can use a custom {@link AggregationStrategy} to
     * control what to respond from the splitter.
     *
     * @return the expression clause builder for the expression on which to split
     */
    public ExpressionClause<SplitDefinition> split() {
        SplitDefinition answer = new SplitDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/splitter.html">Splitter EIP:</a> Creates a splitter allowing you split a message
     * into a number of pieces and process them individually.
     * <p>
     * This splitter responds with the original input message. You can use a custom {@link AggregationStrategy} to
     * control what to respond from the splitter.
     *
     * @param  expression the expression on which to split the message
     * @return            the builder
     */
    public SplitDefinition split(Expression expression) {
        SplitDefinition answer = new SplitDefinition(expression);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/splitter.html">Splitter EIP:</a> Creates a splitter allowing you split a message
     * into a number of pieces and process them individually.
     * <p>
     * This splitter responds with the original input message. You can use a custom {@link AggregationStrategy} to
     * control what to respond from the splitter.
     *
     * @param  expression the expression on which to split the message
     * @param  delimiter  a custom delimiter to use
     * @return            the builder
     */
    public SplitDefinition split(Expression expression, String delimiter) {
        SplitDefinition answer = new SplitDefinition(expression);
        answer.setDelimiter(delimiter);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/splitter.html">Splitter EIP:</a> Creates a splitter allowing you split a message
     * into a number of pieces and process them individually.
     * <p>
     * The splitter responds with the answer produced by the given {@link AggregationStrategy}.
     *
     * @param  expression          the expression on which to split
     * @param  aggregationStrategy the strategy used to aggregate responses for every part
     * @return                     the builder
     */
    public SplitDefinition split(Expression expression, AggregationStrategy aggregationStrategy) {
        SplitDefinition answer = new SplitDefinition(expression);
        addOutput(answer);
        answer.setAggregationStrategy(aggregationStrategy);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/resequencer.html">Resequencer EIP:</a> Creates a resequencer allowing you to
     * reorganize messages based on some comparator.
     *
     * @return the expression clause for the expressions on which to compare messages in order
     */
    public ExpressionClause<ResequenceDefinition> resequence() {
        ResequenceDefinition answer = new ResequenceDefinition();
        ExpressionClause<ResequenceDefinition> clause = new ExpressionClause<>(answer);
        answer.setExpression(clause);
        addOutput(answer);
        return clause;
    }

    /**
     * <a href="http://camel.apache.org/resequencer.html">Resequencer EIP:</a> Creates a resequencer allowing you to
     * reorganize messages based on some comparator.
     *
     * @param  expression the expression on which to compare messages in order
     * @return            the builder
     */
    public ResequenceDefinition resequence(Expression expression) {
        ResequenceDefinition answer = new ResequenceDefinition(expression);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/aggregator.html">Aggregator EIP:</a> Creates an aggregator allowing you to
     * combine a number of messages together into a single message.
     *
     * @return the expression clause to be used as builder to configure the correlation expression
     */
    public ExpressionClause<AggregateDefinition> aggregate() {
        AggregateDefinition answer = new AggregateDefinition();
        ExpressionClause<AggregateDefinition> clause = new ExpressionClause<>(answer);
        answer.setExpression(clause);
        addOutput(answer);
        return clause;
    }

    /**
     * <a href="http://camel.apache.org/aggregator.html">Aggregator EIP:</a> Creates an aggregator allowing you to
     * combine a number of messages together into a single message.
     *
     * @param  aggregationStrategy the strategy used for the aggregation
     * @return                     the expression clause to be used as builder to configure the correlation expression
     */
    public ExpressionClause<AggregateDefinition> aggregate(AggregationStrategy aggregationStrategy) {
        AggregateDefinition answer = new AggregateDefinition();
        ExpressionClause<AggregateDefinition> clause = new ExpressionClause<>(answer);
        answer.setExpression(clause);
        answer.setAggregationStrategy(aggregationStrategy);
        addOutput(answer);
        return clause;
    }

    /**
     * <a href="http://camel.apache.org/aggregator.html">Aggregator EIP:</a> Creates an aggregator allowing you to
     * combine a number of messages together into a single message.
     *
     * @param  correlationExpression the expression used to calculate the correlation key. For a JMS message this could
     *                               be the expression <code>header("JMSDestination")</code> or
     *                               <code>header("JMSCorrelationID")</code>
     * @return                       the builder
     */
    public AggregateDefinition aggregate(Expression correlationExpression) {
        AggregateDefinition answer = new AggregateDefinition(correlationExpression);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/aggregator.html">Aggregator EIP:</a> Creates an aggregator allowing you to
     * combine a number of messages together into a single message.
     *
     * @param  correlationExpression the expression used to calculate the correlation key. For a JMS message this could
     *                               be the expression <code>header("JMSDestination")</code> or
     *                               <code>header("JMSCorrelationID")</code>
     * @param  aggregationStrategy   the strategy used for the aggregation
     * @return                       the builder
     */
    public AggregateDefinition aggregate(Expression correlationExpression, AggregationStrategy aggregationStrategy) {
        AggregateDefinition answer = new AggregateDefinition(correlationExpression, aggregationStrategy);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/delayer.html">Delayer EIP:</a> Creates a delayer allowing you to delay the
     * delivery of messages to some destination.
     *
     * @param  delay an expression to calculate the delay time in millis
     * @return       the builder
     */
    public DelayDefinition delay(Expression delay) {
        DelayDefinition answer = new DelayDefinition(delay);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/delayer.html">Delayer EIP:</a> Creates a delayer allowing you to delay the
     * delivery of messages to some destination.
     *
     * @return the expression clause to create the expression
     */
    public ExpressionClause<DelayDefinition> delay() {
        DelayDefinition answer = new DelayDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/delayer.html">Delayer EIP:</a> Creates a delayer allowing you to delay the
     * delivery of messages to some destination.
     *
     * @param  delay the delay in millis
     * @return       the builder
     */
    public DelayDefinition delay(long delay) {
        return delay(new ConstantExpression(Long.toString(delay)));
    }

    /**
     * <a href="http://camel.apache.org/throttler.html">Throttler EIP:</a> Creates a throttler using a fluent builder.
     *
     * @return the builder
     */
    public ExpressionClause<ThrottleDefinition> throttle() {
        ThrottleDefinition answer = new ThrottleDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * <a href="http://camel.apache.org/throttler.html">Throttler EIP:</a> Creates a throttler allowing you to ensure
     * that a specific endpoint does not get overloaded, or that we don't exceed an agreed SLA with some external
     * service.
     * <p>
     * Setting the maximumConcurrentRequest will ensure that no more than the specified number of messages will flow to
     * the endpoint at any given time.
     *
     * @param  maximumConcurrentRequests the maximum number of concurrent messages
     * @return                           the builder
     */
    public ThrottleDefinition throttle(long maximumConcurrentRequests) {
        return throttle(new ConstantExpression(Long.toString(maximumConcurrentRequests)));
    }

    /**
     * <a href="http://camel.apache.org/throttler.html">Throttler EIP:</a> Creates a throttler allowing you to ensure
     * that a specific endpoint does not get overloaded, or that we don't exceed an agreed SLA with some external
     * service.
     * <p>
     * Setting the maximumConcurrentRequest will ensure that no more than the specified number of messages will flow to
     * the endpoint at any given time.
     *
     * @param  maximumConcurrentRequests an expression to calculate the maximum concurrent request count
     * @return                           the builder
     */
    public ThrottleDefinition throttle(Expression maximumConcurrentRequests) {
        ThrottleDefinition answer = new ThrottleDefinition(maximumConcurrentRequests);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/throttler.html">Throttler EIP:</a> Creates a throttler allowing you to ensure
     * that a specific endpoint does not get overloaded, or that we don't exceed an agreed SLA with some external
     * service. Here another parameter correlationExpressionKey is introduced for the functionality which will throttle
     * based on the key expression to group exchanges. This will make key-based throttling instead of overall
     * throttling.
     * <p>
     * Setting the maximumConcurrentRequest will ensure that no more than the specified number of messages will flow to
     * the endpoint at any given time.
     *
     * @param  maximumConcurrentRequests an expression to calculate the maximum concurrent request count
     * @param  correlationExpressionKey  is a correlation key that can throttle by the given key instead of overall
     *                                   throttling
     * @return                           the builder
     */
    public ThrottleDefinition throttle(Expression maximumConcurrentRequests, long correlationExpressionKey) {
        ThrottleDefinition answer = new ThrottleDefinition(
                maximumConcurrentRequests, new ConstantExpression(Long.toString(correlationExpressionKey)));
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/throttler.html">Throttler EIP:</a> Creates a throttler allowing you to ensure
     * that a specific endpoint does not get overloaded, or that we don't exceed an agreed SLA with some external
     * service. Here another parameter correlationExpressionKey is introduced for the functionality which will throttle
     * based on the key expression to group exchanges. This will make key-based throttling instead of overall
     * throttling.
     * <p>
     * Setting the maximumConcurrentRequest will ensure that no more than the specified number of messages will flow to
     * the endpoint at any given time.
     *
     * @param  maximumConcurrentRequests an expression to calculate the maximum concurrent request count
     * @param  correlationExpressionKey  is a correlation key as an expression that can throttle by the given key
     *                                   instead of overall throttling
     * @return                           the builder
     */
    public ThrottleDefinition throttle(Expression maximumConcurrentRequests, Expression correlationExpressionKey) {
        ThrottleDefinition answer = new ThrottleDefinition(maximumConcurrentRequests, correlationExpressionKey);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/loop.html">Loop EIP:</a> Creates a loop allowing to process the a message a
     * number of times and possibly process them in a different way. Useful mostly for testing.
     *
     * @return the clause used to create the loop expression
     */
    public ExpressionClause<LoopDefinition> loop() {
        LoopDefinition loop = new LoopDefinition();
        addOutput(loop);
        return createAndSetExpression(loop);
    }

    /**
     * <a href="http://camel.apache.org/loop.html">Loop EIP:</a> Creates a loop allowing to process the a message a
     * number of times and possibly process them in a different way.
     *
     * @param  expression the loop expression
     * @return            the builder
     */
    public LoopDefinition loop(Expression expression) {
        LoopDefinition loop = new LoopDefinition(expression);
        addOutput(loop);
        return loop;
    }

    /**
     * <a href="http://camel.apache.org/loop.html">Loop EIP:</a> Creates a while loop allowing to process the a message
     * while the predicate matches and possibly process them in a different way.
     *
     * @param  predicate the while loop predicate
     * @return           the builder
     */
    public LoopDefinition loopDoWhile(@AsPredicate Predicate predicate) {
        LoopDefinition loop = new LoopDefinition(predicate);
        addOutput(loop);
        return loop;
    }

    /**
     * <a href="http://camel.apache.org/loop.html">Loop EIP:</a> Creates a loop allowing to process the a message a
     * number of times and possibly process them in a different way using a fluent builder.
     *
     * @return the builder
     */
    public ExpressionClause<LoopDefinition> loopDoWhile() {
        LoopDefinition loop = new LoopDefinition();
        loop.setDoWhile(Boolean.toString(true));
        addOutput(loop);
        return createAndSetExpression(loop);
    }

    /**
     * <a href="http://camel.apache.org/loop.html">Loop EIP:</a> Creates a loop allowing to process the a message a
     * number of times and possibly process them in a different way.
     *
     * @param  count the number of times
     * @return       the builder
     */
    public LoopDefinition loop(int count) {
        LoopDefinition loop = new LoopDefinition(new ConstantExpression(Integer.toString(count)));
        addOutput(loop);
        return loop;
    }

    /**
     * Sets the exception on the {@link org.apache.camel.Exchange}
     *
     * @param  exception the exception to throw
     * @return           the builder
     */
    public Type throwException(Exception exception) {
        ThrowExceptionDefinition answer = new ThrowExceptionDefinition();
        answer.setException(exception);
        addOutput(answer);
        return asType();
    }

    /**
     * Sets the exception on the {@link org.apache.camel.Exchange}
     *
     * @param  type    the exception class to use
     * @param  message the given message as caused message (supports simple language)
     * @return         the builder
     */
    public Type throwException(Class<? extends Exception> type, String message) {
        ThrowExceptionDefinition answer = new ThrowExceptionDefinition();
        answer.setExceptionClass(type);
        answer.setMessage(message);
        addOutput(answer);
        return asType();
    }

    /**
     * Marks the exchange for rollback only.
     * <p>
     * Does <b>not</b> set any exception as opposed to {@link #rollback()} methods.
     *
     * @return the builder
     * @see    #rollback()
     * @see    #rollback(String)
     * @see    #markRollbackOnlyLast()
     */
    public Type markRollbackOnly() {
        RollbackDefinition answer = new RollbackDefinition();
        answer.setMarkRollbackOnly(Boolean.toString(true));
        addOutput(answer);
        return asType();
    }

    /**
     * Marks the exchange for rollback only, but only for the last (current) transaction.
     * <p>
     * A last rollback is used when you have nested transactions and only want the last local transaction to rollback,
     * where as the outer transaction can still be completed
     * <p>
     * Does <b>not</b> set any exception as opposed to {@link #rollback()} methods.
     *
     * @return the builder
     * @see    #rollback()
     * @see    #rollback(String)
     * @see    #markRollbackOnly()
     */
    public Type markRollbackOnlyLast() {
        RollbackDefinition answer = new RollbackDefinition();
        answer.setMarkRollbackOnlyLast(Boolean.toString(true));
        addOutput(answer);
        return asType();
    }

    /**
     * Marks the exchange for rollback only and sets an exception with a default message.
     * <p>
     * This is done by setting a {@link org.apache.camel.RollbackExchangeException} on the Exchange and mark it for
     * rollback.
     *
     * @return the builder
     * @see    #markRollbackOnly()
     */
    public Type rollback() {
        return rollback(null);
    }

    /**
     * Marks the exchange for rollback and sets an exception with the provided message.
     * <p>
     * This is done by setting a {@link org.apache.camel.RollbackExchangeException} on the Exchange and mark it for
     * rollback.
     *
     * @param  message an optional message used for logging purpose why the rollback was triggered
     * @return         the builder
     * @see            #markRollbackOnly()
     */
    public Type rollback(String message) {
        RollbackDefinition answer = new RollbackDefinition(message);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/wiretap.html">WireTap EIP:</a> Sends messages to all its child outputs; so that
     * each processor and destination gets a copy of the original message to avoid the processors interfering with each
     * other using {@link ExchangePattern#InOnly}.
     *
     * @param  endpoint the endpoint to wiretap to
     * @return          the builder
     */
    public WireTapDefinition<Type> wireTap(Endpoint endpoint) {
        WireTapDefinition answer = new WireTapDefinition();
        answer.setUri(endpoint.getEndpointUri());
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/wiretap.html">WireTap EIP:</a> Sends messages to all its child outputs; so that
     * each processor and destination gets a copy of the original message to avoid the processors interfering with each
     * other using {@link ExchangePattern#InOnly}.
     *
     * @param  endpoint the endpoint to wiretap to
     * @return          the builder
     */
    public WireTapDefinition<Type> wireTap(@AsEndpointUri EndpointProducerBuilder endpoint) {
        WireTapDefinition answer = new WireTapDefinition();
        answer.setEndpointProducerBuilder(endpoint);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/wiretap.html">WireTap EIP:</a> Sends messages to all its child outputs; so that
     * each processor and destination gets a copy of the original message to avoid the processors interfering with each
     * other using {@link ExchangePattern#InOnly}.
     *
     * @param  endpoint     the endpoint to wiretap to
     * @param  variableSend to use a variable as the source for the message body to send.
     * @return              the builder
     */
    public WireTapDefinition<Type> wireTap(@AsEndpointUri EndpointProducerBuilder endpoint, String variableSend) {
        WireTapDefinition answer = new WireTapDefinition();
        answer.setEndpointProducerBuilder(endpoint);
        answer.setVariableSend(variableSend);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/wiretap.html">WireTap EIP:</a> Sends messages to all its child outputs; so that
     * each processor and destination gets a copy of the original message to avoid the processors interfering with each
     * other using {@link ExchangePattern#InOnly}.
     *
     * @param  uri the dynamic endpoint to wiretap to (resolved using simple language by default)
     * @return     the builder
     */
    public WireTapDefinition<Type> wireTap(@AsEndpointUri String uri) {
        WireTapDefinition answer = new WireTapDefinition();
        answer.setUri(uri);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/wiretap.html">WireTap EIP:</a> Sends messages to all its child outputs; so that
     * each processor and destination gets a copy of the original message to avoid the processors interfering with each
     * other using {@link ExchangePattern#InOnly}.
     *
     * @param  uri          the dynamic endpoint to wiretap to (resolved using simple language by default)
     * @param  variableSend to use a variable as the source for the message body to send.
     * @return              the builder
     */
    public WireTapDefinition<Type> wireTap(@AsEndpointUri String uri, String variableSend) {
        WireTapDefinition answer = new WireTapDefinition();
        answer.setUri(uri);
        answer.setVariableSend(variableSend);
        addOutput(answer);
        return answer;
    }

    /**
     * Pushes the given block on the stack as current block
     *
     * @param block the block
     */
    void pushBlock(Block block) {
        blocks.add(block);
    }

    /**
     * Pops the block off the stack as current block
     *
     * @return the block
     */
    Block popBlock() {
        return blocks.isEmpty() ? null : blocks.removeLast();
    }

    public Type startupOrder(int startupOrder) {
        ProcessorDefinition<?> def = this;

        RouteDefinition route = ProcessorDefinitionHelper.getRoute(def);
        if (route != null) {
            route.startupOrder(startupOrder);
        }

        return asType();
    }

    /**
     * Stops continue routing the current {@link org.apache.camel.Exchange} and marks it as completed.
     *
     * @return the builder
     */
    public Type stop() {
        StopDefinition stop = new StopDefinition();
        addOutput(stop);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptionType the exception to catch
     * @return               the exception builder to configure
     */
    public OnExceptionDefinition onException(Class<? extends Throwable> exceptionType) {
        if (this.getRouteConfiguration() != null) {
            // this is part of route configuration
            return this.getRouteConfiguration().onException(exceptionType);
        }
        OnExceptionDefinition answer = new OnExceptionDefinition(exceptionType);
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptionType1 the first exception to catch
     * @param  exceptionType2 the second exception to catch
     * @return                the exception builder to configure
     */
    public OnExceptionDefinition onException(
            Class<? extends Throwable> exceptionType1, Class<? extends Throwable> exceptionType2) {
        if (this.getRouteConfiguration() != null) {
            // this is part of route configuration
            return this.getRouteConfiguration().onException(exceptionType1, exceptionType2);
        }
        OnExceptionDefinition answer = new OnExceptionDefinition(Arrays.asList(exceptionType1, exceptionType2));
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptionType1 the first exception to catch
     * @param  exceptionType2 the second exception to catch
     * @param  exceptionType3 the third exception to catch
     * @return                the exception builder to configure
     */
    public OnExceptionDefinition onException(
            Class<? extends Throwable> exceptionType1, Class<? extends Throwable> exceptionType2,
            Class<? extends Throwable> exceptionType3) {
        if (this.getRouteConfiguration() != null) {
            // this is part of route configuration
            return this.getRouteConfiguration().onException(exceptionType1, exceptionType2, exceptionType3);
        }
        OnExceptionDefinition answer = new OnExceptionDefinition(
                Arrays.asList(exceptionType1, exceptionType2, exceptionType3));
        addOutput(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptions list of exceptions to catch
     * @return            the exception builder to configure
     */
    @SafeVarargs
    public final OnExceptionDefinition onException(Class<? extends Throwable>... exceptions) {
        if (this.getRouteConfiguration() != null) {
            // this is part of route configuration
            return this.getRouteConfiguration().onException(exceptions);
        }
        OnExceptionDefinition answer = new OnExceptionDefinition(Arrays.asList(exceptions));
        addOutput(answer);
        return answer;
    }

    /**
     * Apply a {@link Policy}.
     * <p>
     * Policy can be used for transactional policies.
     *
     * @param  policy the policy to apply
     * @return        the policy builder to configure
     */
    public PolicyDefinition policy(Policy policy) {
        PolicyDefinition answer = new PolicyDefinition(policy);
        addOutput(answer);
        return answer;
    }

    /**
     * Apply a {@link Policy}.
     * <p>
     * Policy can be used for transactional policies.
     *
     * @param  ref reference to lookup a policy in the registry
     * @return     the policy builder to configure
     */
    public PolicyDefinition policy(String ref) {
        PolicyDefinition answer = new PolicyDefinition();
        answer.setRef(ref);
        addOutput(answer);
        return answer;
    }

    /**
     * Marks this route as transacted and uses the default transacted policy found in the registry.
     *
     * @return the policy builder to configure
     */
    public TransactedDefinition transacted() {
        TransactedDefinition answer = new TransactedDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * Marks this route as transacted.
     *
     * @param  ref reference to lookup a transacted policy in the registry
     * @return     the policy builder to configure
     */
    public TransactedDefinition transacted(String ref) {
        TransactedDefinition answer = new TransactedDefinition();
        answer.setRef(ref);
        addOutput(answer);
        return answer;
    }

    /**
     * Starts a saga block: the steps added to the saga, until {@link #end()}, take part in the saga. With the AUTO
     * completion mode, a saga started by this block is completed when the block ends, and the steps after the block run
     * outside the saga. A saga that the block joins, or a MANUAL saga, stays active after the block.
     *
     * @return the saga definition
     */
    public SagaDefinition saga() {
        SagaDefinition answer = new SagaDefinition();
        addOutput(answer);
        return answer;
    }

    // Transformers
    // -------------------------------------------------------------------------

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds the custom processor
     * to this destination which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  processor                the custom {@link Processor}
     * @return                          the builder
     * @throws IllegalArgumentException if the processor is null
     */
    public Type process(Processor processor) {
        if (processor == null) {
            // refused here, where the route is built, so the stack trace has the line of the route
            throw new IllegalArgumentException(
                    "process(Processor) needs a Processor, and it is null: set the field or variable before the route is built");
        }
        ProcessDefinition answer = new ProcessDefinition(processor);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds the custom processor
     * reference to this destination which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  ref reference to a {@link Processor} to lookup in the registry
     * @return     the builder
     */
    public Type process(String ref) {
        ProcessDefinition answer = new ProcessDefinition();
        answer.setRef(ref);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds the custom processor
     * using a fluent builder to this destination which could be a final destination, or could be a transformation in a
     * pipeline
     *
     * @return the builder
     */
    public ProcessClause<ProcessorDefinition<Type>> process() {
        ProcessClause<ProcessorDefinition<Type>> clause = new ProcessClause<>(this);
        ProcessDefinition answer = new ProcessDefinition(clause);

        addOutput(answer);
        return clause;
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean the bean to invoke, or a reference to a bean if the type is a String
     * @return      the builder
     */
    public Type bean(Object bean) {
        BeanDefinition answer = new BeanDefinition();
        setBeanOrRef(answer, bean);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean the bean to invoke, or a reference to a bean if the type is a String
     * @return      the builder
     */
    private static void setBeanOrRef(BeanDefinition answer, Object bean) {
        if (bean instanceof String str) {
            // type:com.foo.MyBean refers to the class of the bean
            if (str.startsWith("type:")) {
                answer.setBeanType(str.substring(5));
            } else {
                answer.setRef(str);
            }
        } else {
            answer.setBean(bean);
        }
    }

    public Type bean(Supplier<Object> bean) {
        return bean(bean.get());
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean   the bean to invoke (if String then a reference to a bean, prefix with type: to specify FQN java
     *                class)
     * @param  method the method name to invoke on the bean (can be used to avoid ambiguity)
     * @return        the builder
     */
    public Type bean(Object bean, String method) {
        BeanDefinition answer = new BeanDefinition();
        setBeanOrRef(answer, bean);
        answer.setMethod(method);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean   the bean to invoke, or a reference to a bean if the type is a String
     * @param  method the method name to invoke on the bean (can be used to avoid ambiguity)
     * @return        the builder
     */
    public Type bean(Supplier<Object> bean, String method) {
        return bean(bean.get(), method);
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean   the bean to invoke, or a reference to a bean if the type is a String
     * @param  method the method name to invoke on the bean (can be used to avoid ambiguity)
     * @param  scope  bean scope to use (singleton, request, prototype)
     * @return        the builder
     */
    public Type bean(Supplier<Object> bean, String method, BeanScope scope) {
        return bean(bean.get(), method, scope);
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean  the bean to invoke, or a reference to a bean if the type is a String
     * @param  scope bean scope to use (singleton, request, prototype)
     * @return       the builder
     */
    public Type bean(Object bean, BeanScope scope) {
        BeanDefinition answer = new BeanDefinition();
        setBeanOrRef(answer, bean);
        answer.setScope(scope);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  bean   the bean to invoke, or a reference to a bean if the type is a String
     * @param  method the method name to invoke on the bean (can be used to avoid ambiguity)
     * @param  scope  bean scope to use (singleton, request, prototype)
     * @return        the builder
     */
    public Type bean(Object bean, String method, BeanScope scope) {
        BeanDefinition answer = new BeanDefinition();
        setBeanOrRef(answer, bean);
        answer.setMethod(method);
        answer.setScope(scope);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  beanType the bean class, Camel will instantiate an object at runtime
     * @return          the builder
     */
    public Type bean(Class<?> beanType) {
        BeanDefinition answer = new BeanDefinition();
        answer.setBeanType(beanType);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  beanType the bean class, Camel will instantiate an object at runtime
     * @param  scope    bean scope to use (singleton, request, prototype)
     * @return          the builder
     */
    public Type bean(Class<?> beanType, BeanScope scope) {
        BeanDefinition answer = new BeanDefinition();
        answer.setBeanType(beanType);
        answer.setScope(scope);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  beanType the bean class, Camel will instantiate an object at runtime
     * @param  method   the method name to invoke on the bean (can be used to avoid ambiguity)
     * @return          the builder
     */
    public Type bean(Class<?> beanType, String method) {
        BeanDefinition answer = new BeanDefinition();
        answer.setBeanType(beanType);
        answer.setMethod(method);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a bean which is
     * invoked which could be a final destination, or could be a transformation in a pipeline
     *
     * @param  beanType the bean class, Camel will instantiate an object at runtime
     * @param  method   the method name to invoke on the bean (can be used to avoid ambiguity)
     * @param  scope    bean scope to use (singleton, request, prototype)
     * @return          the builder
     */
    public Type bean(Class<?> beanType, String method, BeanScope scope) {
        BeanDefinition answer = new BeanDefinition();
        answer.setBeanType(beanType);
        answer.setMethod(method);
        answer.setScope(scope);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a processor which sets
     * the body on the IN message
     *
     * @return an expression builder clause to set the body
     */
    public ExpressionClause<ProcessorDefinition<Type>> setBody() {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        SetBodyDefinition answer = new SetBodyDefinition(clause);
        addOutput(answer);
        return clause;
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a processor which sets
     * the body on the IN message
     *
     * @param  expression the expression used to set the body
     * @return            the builder
     */
    public Type setBody(Expression expression) {
        SetBodyDefinition answer = new SetBodyDefinition(expression);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a processor which sets
     * the body on the IN message
     *
     * @param  function the function that provides a value to the IN message body
     * @return          the builder
     */
    public <Result> Type setBody(Function<Exchange, Result> function) {
        SetBodyDefinition answer = new SetBodyDefinition(new ExpressionAdapter() {
            @Override
            public Result evaluate(Exchange exchange) {
                return function.apply(exchange);
            }
        });
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a processor which sets
     * the body on the OUT message
     *
     * @param  expression the expression used to set the body
     * @return            the builder
     */
    public Type transform(Expression expression) {
        TransformDefinition answer = new TransformDefinition(expression);
        addOutput(answer);
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/message-translator.html">Message Translator EIP:</a> Adds a processor which sets
     * the body on the OUT message
     *
     * @return an expression builder clause to set the body
     */
    public ExpressionClause<ProcessorDefinition<Type>> transform() {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        TransformDefinition answer = new TransformDefinition(clause);
        addOutput(answer);
        return clause;
    }

    /**
     * To transform the message using known data types.
     *
     * @param  fromType the data type representing the input of the transformation
     * @param  toType   the data type representing the output of the transformation.
     * @return          the builder
     */
    public Type transformDataType(DataType fromType, DataType toType) {
        TransformDataTypeDefinition answer = new TransformDataTypeDefinition(fromType, toType);
        addOutput(answer);
        return asType();
    }

    /**
     * To transform the message using known data types.
     *
     * @param  fromType the data type representing the input of the transformation
     * @param  toType   the data type representing the output of the transformation.
     * @return          the builder
     */
    public Type transformDataType(String fromType, String toType) {
        return transformDataType(new DataType(fromType), new DataType(toType));
    }

    /**
     * To transform the message using known data types.
     *
     * @param  toType the data type representing the output of the transformation.
     * @return        the builder
     */
    public Type transformDataType(DataType toType) {
        TransformDataTypeDefinition answer = new TransformDataTypeDefinition(null, toType);
        addOutput(answer);
        return asType();
    }

    /**
     * To transform the message using known data types.
     *
     * @param  toType the data type representing the output of the transformation.
     * @return        the builder
     */
    public Type transformDataType(String toType) {
        return transformDataType(new DataType(toType));
    }

    /**
     * Executes a script (do not change the message body).
     *
     * @param  expression the expression used as the script.
     * @return            the builder
     */
    public Type script(Expression expression) {
        ScriptDefinition answer = new ScriptDefinition(expression);
        addOutput(answer);
        return asType();
    }

    /**
     * Executes a script (do not change the message body).
     *
     * @return an expression builder clause to use as script.
     */
    public ExpressionClause<ProcessorDefinition<Type>> script() {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        ScriptDefinition answer = new ScriptDefinition(clause);
        addOutput(answer);
        return clause;
    }

    /**
     * Adds a processor which sets the header on the IN message
     *
     * @param  name the header name
     * @return      an expression builder clause to set the header
     */
    public ExpressionClause<ProcessorDefinition<Type>> setHeader(String name) {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        SetHeaderDefinition answer = new SetHeaderDefinition(name, clause);
        addOutput(answer);
        return clause;
    }

    /**
     * Adds a processor which sets the header on the IN message
     *
     * @param  name       the header name
     * @param  expression the expression used to set the header
     * @return            the builder
     */
    public Type setHeader(String name, Expression expression) {
        SetHeaderDefinition answer = new SetHeaderDefinition(name, expression);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets several headers on the IN message
     *
     * @param  headerNamesAndValues a sequence of header names and values or a Map containing names and values
     * @return                      the builder
     */
    public Type setHeaders(Object... headerNamesAndValues) {
        SetHeadersDefinition answer = new SetHeadersDefinition(headerNamesAndValues);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the header on the IN message
     *
     * @param  name     the header name
     * @param  supplier the supplier used to set the header
     * @return          the builder
     */
    public Type setHeader(String name, final Supplier<Object> supplier) {
        SetHeaderDefinition answer = new SetHeaderDefinition(name, new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return supplier.get();
            }
        });
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the variable
     *
     * @param  name the variable name
     * @return      an expression builder clause to set the variable
     */
    public ExpressionClause<ProcessorDefinition<Type>> setVariable(String name) {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        SetVariableDefinition answer = new SetVariableDefinition(name, clause);
        addOutput(answer);
        return clause;
    }

    /**
     * Adds a processor which sets several variables on the exchange
     *
     * @param  variableNamesAndValues a sequence of variable names and values or a Map containing names and values
     * @return                        the builder
     */
    public Type setVariables(Object... variableNamesAndValues) {
        SetVariablesDefinition answer = new SetVariablesDefinition(variableNamesAndValues);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the variable
     *
     * @param  name       the variable name
     * @param  expression the expression used to set the variable
     * @return            the builder
     */
    public Type setVariable(String name, Expression expression) {
        SetVariableDefinition answer = new SetVariableDefinition(name, expression);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the variable
     *
     * @param  name     the variable name
     * @param  supplier the supplier used to set the variable
     * @return          the builder
     */
    public Type setVariable(String name, final Supplier<Object> supplier) {
        SetVariableDefinition answer = new SetVariableDefinition(name, new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return supplier.get();
            }
        });
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the exchange property
     *
     * @param  name       the property name
     * @param  expression the expression used to set the property
     * @return            the builder
     */
    public Type setProperty(String name, Expression expression) {
        SetPropertyDefinition answer = new SetPropertyDefinition(name, expression);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the exchange property
     *
     * @param  name     the property name
     * @param  supplier the supplier used to set the property
     * @return          the builder
     */
    public Type setProperty(String name, final Supplier<Object> supplier) {
        SetPropertyDefinition answer = new SetPropertyDefinition(name, new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                return supplier.get();
            }
        });

        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which sets the exchange property
     *
     * @param  name the property name
     * @return      an expression builder clause to set the property
     */
    public ExpressionClause<ProcessorDefinition<Type>> setProperty(String name) {
        ExpressionClause<ProcessorDefinition<Type>> clause = new ExpressionClause<>(this);
        SetPropertyDefinition answer = new SetPropertyDefinition(name, clause);
        addOutput(answer);
        return clause;
    }

    /**
     * Adds a processor which removes the header on the IN message
     *
     * @param  name the header name
     * @return      the builder
     */
    public Type removeHeader(String name) {
        RemoveHeaderDefinition answer = new RemoveHeaderDefinition(name);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the headers on the IN message
     *
     * @param  pattern a pattern to match header names to be removed
     * @return         the builder
     */
    public Type removeHeaders(String pattern) {
        RemoveHeadersDefinition answer = new RemoveHeadersDefinition(pattern);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the headers on the IN message
     *
     * @param  pattern         a pattern to match header names to be removed
     * @param  excludePatterns one or more pattern of header names that should be excluded (= preserved)
     * @return                 the builder
     */
    public Type removeHeaders(String pattern, String... excludePatterns) {
        RemoveHeadersDefinition answer = new RemoveHeadersDefinition(pattern, excludePatterns);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the variable
     *
     * @param  name the variable name
     * @return      the builder
     */
    public Type removeVariable(String name) {
        RemoveVariableDefinition answer = new RemoveVariableDefinition(name);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the exchange property
     *
     * @param  name the property name
     * @return      the builder
     */
    public Type removeProperty(String name) {
        RemovePropertyDefinition answer = new RemovePropertyDefinition(name);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the properties in the exchange
     *
     * @param  pattern a pattern to match properties names to be removed
     * @return         the builder
     */
    public Type removeProperties(String pattern) {
        RemovePropertiesDefinition answer = new RemovePropertiesDefinition(pattern);
        addOutput(answer);
        return asType();
    }

    /**
     * Adds a processor which removes the properties in the exchange
     *
     * @param  pattern         a pattern to match properties names to be removed
     * @param  excludePatterns one or more pattern of properties names that should be excluded (= preserved)
     * @return                 the builder
     */
    public Type removeProperties(String pattern, String... excludePatterns) {
        RemovePropertiesDefinition answer = new RemovePropertiesDefinition(pattern, excludePatterns);
        addOutput(answer);
        return asType();
    }

    /**
     * Converts the IN message body to the specified type
     *
     * @param  type the type to convert to
     * @return      the builder
     */
    public Type convertBodyTo(Class<?> type) {
        addOutput(new ConvertBodyDefinition(type));
        return asType();
    }

    /**
     * Converts the IN message body to the specified type
     *
     * @param  type      the type to convert to
     * @param  mandatory whether to use mandatory type conversion or not
     * @return           the builder
     */
    public Type convertBodyTo(Class<?> type, boolean mandatory) {
        addOutput(new ConvertBodyDefinition(type, mandatory));
        return asType();
    }

    /**
     * Converts the IN message body to the specified type
     *
     * @param  type    the type to convert to
     * @param  charset the charset to use by type converters (not all converters support specific charset)
     * @return         the builder
     */
    public Type convertBodyTo(Class<?> type, String charset) {
        addOutput(new ConvertBodyDefinition(type, charset));
        return asType();
    }

    /**
     * Converts the IN message header to the specified type
     *
     * @param  name the header name
     * @param  type the type to convert to
     * @return      the builder
     */
    public Type convertHeaderTo(String name, Class<?> type) {
        addOutput(new ConvertHeaderDefinition(name, type));
        return asType();
    }

    /**
     * Converts the IN message header to the specified type
     *
     * @param  name   the header name
     * @param  toName to use another header to store the result
     * @param  type   the type to convert to
     * @return        the builder
     */
    public Type convertHeaderTo(String name, String toName, Class<?> type) {
        addOutput(new ConvertHeaderDefinition(name, toName, type));
        return asType();
    }

    /**
     * Converts the IN message header to the specified type
     *
     * @param  name      the header name
     * @param  type      the type to convert to
     * @param  mandatory whether to use mandatory type conversion or not
     * @return           the builder
     */
    public Type convertHeaderTo(String name, Class<?> type, boolean mandatory) {
        addOutput(new ConvertHeaderDefinition(name, type, mandatory));
        return asType();
    }

    /**
     * Converts the IN message header to the specified type
     *
     * @param  name    the header name
     * @param  type    the type to convert to
     * @param  charset the charset to use by type converters (not all converters support specific charset)
     * @return         the builder
     */
    public Type convertHeaderTo(String name, Class<?> type, String charset) {
        addOutput(new ConvertHeaderDefinition(name, type, charset));
        return asType();
    }

    /**
     * Converts the variable to the specified type
     *
     * @param  name the variable name
     * @param  type the type to convert to
     * @return      the builder
     */
    public Type convertVariableTo(String name, Class<?> type) {
        addOutput(new ConvertVariableDefinition(name, type));
        return asType();
    }

    /**
     * Converts the variable to the specified type
     *
     * @param  name   the variable name
     * @param  toName to use another variable to store the result
     * @param  type   the type to convert to
     * @return        the builder
     */
    public Type convertVariableTo(String name, String toName, Class<?> type) {
        addOutput(new ConvertVariableDefinition(name, toName, type));
        return asType();
    }

    /**
     * Converts the variable to the specified type
     *
     * @param  name      the variable name
     * @param  type      the type to convert to
     * @param  mandatory whether to use mandatory type conversion or not
     * @return           the builder
     */
    public Type convertVariableTo(String name, Class<?> type, boolean mandatory) {
        addOutput(new ConvertVariableDefinition(name, type, mandatory));
        return asType();
    }

    /**
     * Converts the variable to the specified type
     *
     * @param  name    the variable name
     * @param  type    the type to convert to
     * @param  charset the charset to use by type converters (not all converters support specific charset)
     * @return         the builder
     */
    public Type convertVariableTo(String name, Class<?> type, String charset) {
        addOutput(new ConvertVariableDefinition(name, type, charset));
        return asType();
    }

    /**
     * Sorts the expression using a default sorting based on toString representation.
     *
     * @param  expression the expression, must be convertible to {@link List}
     * @return            the builder
     */
    public Type sort(Expression expression) {
        return sort(expression, null);
    }

    /**
     * Sorts the expression using the given comparator
     *
     * @param  expression the expression, must be convertible to {@link List}
     * @param  comparator the comparator to use for sorting
     * @return            the builder
     */
    public <T> Type sort(Expression expression, Comparator<T> comparator) {
        addOutput(new SortDefinition<>(expression, comparator));
        return asType();
    }

    /**
     * Sorts the expression
     *
     * @return the builder
     */
    public <T> ExpressionClause<SortDefinition<T>> sort() {
        SortDefinition<T> answer = new SortDefinition<>();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * The <a href="http://camel.apache.org/claim-check.html">Claim Check EIP</a> allows you to replace message content
     * with a claim check (a unique key), which can be used to retrieve the message content at a later time.
     */
    public ClaimCheckDefinition claimCheck() {
        ClaimCheckDefinition answer = new ClaimCheckDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * The <a href="http://camel.apache.org/claim-check.html">Claim Check EIP</a> allows you to replace message content
     * with a claim check (a unique key), which can be used to retrieve the message content at a later time.
     *
     * @param operation the claim check operation to use.
     */
    public Type claimCheck(ClaimCheckOperation operation) {
        ClaimCheckDefinition answer = new ClaimCheckDefinition();
        answer.setOperation(operation.name());
        addOutput(answer);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/claim-check.html">Claim Check EIP</a> allows you to replace message content
     * with a claim check (a unique key), which can be used to retrieve the message content at a later time.
     *
     * @param operation the claim check operation to use.
     * @param key       the unique key to use for the get and set operations, can be <code>null</code> for push/pop
     *                  operations
     */
    public Type claimCheck(ClaimCheckOperation operation, String key) {
        return claimCheck(operation, key, null);
    }

    /**
     * The <a href="http://camel.apache.org/claim-check.html">Claim Check EIP</a> allows you to replace message content
     * with a claim check (a unique key), which can be used to retrieve the message content at a later time.
     *
     * @param operation the claim check operation to use.
     * @param key       the unique key to use for the get and set operations, can be <code>null</code> for push/pop
     *                  operations
     * @param filter    describes what data to include/exclude when merging data back when using get or pop operations.
     */
    public Type claimCheck(ClaimCheckOperation operation, String key, String filter) {
        ClaimCheckDefinition answer = new ClaimCheckDefinition();
        answer.setOperation(operation.name());
        answer.setKey(key);
        answer.setFilter(filter);
        addOutput(answer);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     * <p>
     * The difference between this and {@link #pollEnrich(String)} is that this uses a producer to obtain the additional
     * data, where as pollEnrich uses a polling consumer.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.Enricher
     */
    public Type enrich(@AsEndpointUri String resourceUri) {
        return enrich(resourceUri, null);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.Enricher
     */
    public Type enrich(@AsEndpointUri String resourceUri, AggregationStrategy aggregationStrategy) {
        return enrich(resourceUri, aggregationStrategy, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     * <p>
     * The difference between this and {@link #pollEnrich(String)} is that this uses a producer to obtain the additional
     * data, where as pollEnrich uses a polling consumer.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.Enricher
     */
    public Type enrich(@AsEndpointUri EndpointProducerBuilder resourceUri) {
        return enrich(resourceUri, null);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.Enricher
     */
    public Type enrich(@AsEndpointUri EndpointProducerBuilder resourceUri, AggregationStrategy aggregationStrategy) {
        return enrich(resourceUri, aggregationStrategy, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder. <blockquote>
     *
     * <pre>
     * {@code
     * fom("direct:start")
     *         .enrichWith("direct:resource")
     *         .body(String.class, (o, n) -> n + o);
     * }
     * </pre>
     *
     * </blockquote>
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.Enricher
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(@AsEndpointUri String resourceUri) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        enrich(resourceUri, clause);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder.
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(
            @AsEndpointUri String resourceUri,
            boolean aggregateOnException) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        enrich(resourceUri, clause, aggregateOnException, false);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder.
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(
            @AsEndpointUri String resourceUri, boolean aggregateOnException, boolean shareUnitOfWork) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        enrich(resourceUri, clause, aggregateOnException, shareUnitOfWork);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder. <blockquote>
     *
     * <pre>
     * {@code
     * fom("direct:start")
     *         .enrichWith("direct:resource")
     *         .body(String.class, (o, n) -> n + o);
     * }
     * </pre>
     *
     * </blockquote>
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.Enricher
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(@AsEndpointUri EndpointProducerBuilder resourceUri) {
        // same as the other endpoint builder variants (the uri may be dynamic)
        return enrichWith(resourceUri, false, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder.
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(
            @AsEndpointUri EndpointProducerBuilder resourceUri, boolean aggregateOnException) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        enrich(resourceUri, clause, aggregateOnException, false);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder.
     */
    public EnrichClause<ProcessorDefinition<Type>> enrichWith(
            @AsEndpointUri EndpointProducerBuilder resourceUri, boolean aggregateOnException, boolean shareUnitOfWork) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        enrich(resourceUri, clause, aggregateOnException, shareUnitOfWork);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @return                      the builder
     * @see                         org.apache.camel.processor.Enricher
     */
    public Type enrich(
            @AsEndpointUri String resourceUri, AggregationStrategy aggregationStrategy, boolean aggregateOnException) {
        return enrich(resourceUri, aggregationStrategy, aggregateOnException, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @param  shareUnitOfWork      whether to share unit of work
     * @return                      the builder
     * @see                         org.apache.camel.processor.Enricher
     */
    public Type enrich(
            @AsEndpointUri String resourceUri, AggregationStrategy aggregationStrategy, boolean aggregateOnException,
            boolean shareUnitOfWork) {
        EnrichDefinition answer = new EnrichDefinition();
        answer.setExpression(new ConstantExpression(resourceUri));
        answer.setAggregationStrategy(aggregationStrategy);
        answer.setAggregateOnException(Boolean.toString(aggregateOnException));
        answer.setShareUnitOfWork(Boolean.toString(shareUnitOfWork));
        addOutput(answer);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @return                      the builder
     * @see                         org.apache.camel.processor.Enricher
     */
    public Type enrich(
            @AsEndpointUri EndpointProducerBuilder resourceUri, AggregationStrategy aggregationStrategy,
            boolean aggregateOnException) {
        return enrich(resourceUri, aggregationStrategy, aggregateOnException, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @param  shareUnitOfWork      whether to share unit of work
     * @return                      the builder
     * @see                         org.apache.camel.processor.Enricher
     */
    public Type enrich(
            @AsEndpointUri EndpointProducerBuilder resourceUri, AggregationStrategy aggregationStrategy,
            boolean aggregateOnException, boolean shareUnitOfWork) {
        EnrichDefinition answer = new EnrichDefinition();
        answer.setEndpointProducerBuilder(resourceUri);
        answer.setAggregationStrategy(aggregationStrategy);
        answer.setAggregateOnException(Boolean.toString(aggregateOnException));
        answer.setShareUnitOfWork(Boolean.toString(shareUnitOfWork));
        addOutput(answer);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code>.
     * <p>
     * The difference between this and {@link #pollEnrich(String)} is that this uses a producer to obtain the additional
     * data, where as pollEnrich uses a polling consumer.
     *
     * @return an expression builder clause to set the expression to use for computing the endpoint to use
     * @see    org.apache.camel.processor.PollEnricher
     */
    @AsEndpointUri
    public ExpressionClause<EnrichDefinition> enrich() {
        EnrichDefinition answer = new EnrichDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * This method will <code>block</code> until data is available, use the method with timeout if you do not want to
     * risk waiting a long time before data is available from the resourceUri.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri String resourceUri) {
        return pollEnrich(resourceUri, null);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * This method will <b>block</b> until data is available, use the method with timeout if you do not want to risk
     * waiting a long time before data is available from the resourceUri.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri String resourceUri, AggregationStrategy aggregationStrategy) {
        return pollEnrich(resourceUri, -1, aggregationStrategy);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  timeout             timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri String resourceUri, long timeout, AggregationStrategy aggregationStrategy) {
        return pollEnrich(resourceUri, timeout, aggregationStrategy, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri            URI of resource endpoint for obtaining additional data.
     * @param  timeout                timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategyRef Reference of aggregation strategy to aggregate input data and additional data.
     * @return                        the builder
     * @see                           org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri String resourceUri, long timeout, String aggregationStrategyRef) {
        return pollEnrich(resourceUri, timeout, aggregationStrategyRef, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * This method will <code>block</code> until data is available, use the method with timeout if you do not want to
     * risk waiting a long time before data is available from the resourceUri.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @return             the builder
     * @see                org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(EndpointConsumerBuilder resourceUri) {
        return pollEnrich(resourceUri, -1, (String) null, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * This method will <b>block</b> until data is available, use the method with timeout if you do not want to risk
     * waiting a long time before data is available from the resourceUri.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(EndpointConsumerBuilder resourceUri, AggregationStrategy aggregationStrategy) {
        return pollEnrich(resourceUri, -1, aggregationStrategy);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri         URI of resource endpoint for obtaining additional data.
     * @param  timeout             timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategy aggregation strategy to aggregate input data and additional data.
     * @return                     the builder
     * @see                        org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(EndpointConsumerBuilder resourceUri, long timeout, AggregationStrategy aggregationStrategy) {
        return pollEnrich(resourceUri, timeout, aggregationStrategy, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri            URI of resource endpoint for obtaining additional data.
     * @param  timeout                timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategyRef Reference of aggregation strategy to aggregate input data and additional data.
     * @return                        the builder
     * @see                           org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(EndpointConsumerBuilder resourceUri, long timeout, String aggregationStrategyRef) {
        return pollEnrich(resourceUri, timeout, aggregationStrategyRef, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(@AsEndpointUri String resourceUri) {
        return pollEnrichWith(resourceUri, -1);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(@AsEndpointUri String resourceUri, long timeout) {
        return pollEnrichWith(resourceUri, timeout, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(
            @AsEndpointUri String resourceUri, long timeout, boolean aggregateOnException) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        pollEnrich(resourceUri, timeout, clause, aggregateOnException);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(EndpointConsumerBuilder resourceUri) {
        return pollEnrichWith(resourceUri, -1);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(EndpointConsumerBuilder resourceUri, long timeout) {
        return pollEnrichWith(resourceUri, timeout, false);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> and with an aggregation strategy created using a fluent
     * builder using a {@link org.apache.camel.PollingConsumer} to poll the endpoint.
     */
    public EnrichClause<ProcessorDefinition<Type>> pollEnrichWith(
            EndpointConsumerBuilder resourceUri, long timeout, boolean aggregateOnException) {
        EnrichClause<ProcessorDefinition<Type>> clause = new EnrichClause<>(this);
        pollEnrich(resourceUri, timeout, clause, aggregateOnException);
        return clause;
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  timeout              timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @return                      the builder
     * @see                         org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri String resourceUri, long timeout, AggregationStrategy aggregationStrategy,
            boolean aggregateOnException) {
        return pollEnrich(new ConstantExpression(resourceUri), timeout, aggregationStrategy, aggregateOnException);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri            URI of resource endpoint for obtaining additional data.
     * @param  timeout                timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategyRef Reference of aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException   whether to call
     *                                {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                                if an exception was thrown.
     * @return                        the builder
     * @see                           org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri String resourceUri, long timeout, String aggregationStrategyRef,
            boolean aggregateOnException) {
        return pollEnrich(new ConstantExpression(resourceUri), timeout, aggregationStrategyRef, aggregateOnException);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @param  timeout     timeout in millis to wait at most for data to be available.
     * @return             the builder
     * @see                org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri String resourceUri, long timeout) {
        return pollEnrich(resourceUri, timeout, (String) null);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri          URI of resource endpoint for obtaining additional data.
     * @param  timeout              timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @return                      the builder
     * @see                         org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri EndpointConsumerBuilder resourceUri, long timeout, AggregationStrategy aggregationStrategy,
            boolean aggregateOnException) {
        PollEnrichDefinition pollEnrich = new PollEnrichDefinition();
        pollEnrich.setEndpointConsumerBuilder(resourceUri);
        pollEnrich.setTimeout(Long.toString(timeout));
        pollEnrich.setAggregationStrategy(aggregationStrategy);
        pollEnrich.setAggregateOnException(Boolean.toString(aggregateOnException));
        addOutput(pollEnrich);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri            URI of resource endpoint for obtaining additional data.
     * @param  timeout                timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategyRef Reference of aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException   whether to call
     *                                {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                                if an exception was thrown.
     * @return                        the builder
     * @see                           org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri EndpointConsumerBuilder resourceUri, long timeout, String aggregationStrategyRef,
            boolean aggregateOnException) {
        PollEnrichDefinition pollEnrich = new PollEnrichDefinition();
        pollEnrich.setEndpointConsumerBuilder(resourceUri);
        pollEnrich.setTimeout(Long.toString(timeout));
        pollEnrich.setAggregationStrategy(aggregationStrategyRef);
        pollEnrich.setAggregateOnException(Boolean.toString(aggregateOnException));
        addOutput(pollEnrich);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  resourceUri URI of resource endpoint for obtaining additional data.
     * @param  timeout     timeout in millis to wait at most for data to be available.
     * @return             the builder
     * @see                org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(@AsEndpointUri EndpointConsumerBuilder resourceUri, long timeout) {
        return pollEnrich(resourceUri, timeout, (String) null);
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  expression             to use an expression to dynamically compute the endpoint to poll from
     * @param  timeout                timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategyRef Reference of aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException   whether to call
     *                                {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                                if an exception was thrown.
     * @return                        the builder
     * @see                           org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri Expression expression, long timeout, String aggregationStrategyRef,
            boolean aggregateOnException) {
        PollEnrichDefinition pollEnrich = new PollEnrichDefinition();
        pollEnrich.setExpression(expression);
        pollEnrich.setTimeout(Long.toString(timeout));
        pollEnrich.setAggregationStrategy(aggregationStrategyRef);
        pollEnrich.setAggregateOnException(Boolean.toString(aggregateOnException));
        addOutput(pollEnrich);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @param  expression           to use an expression to dynamically compute the endpoint to poll from
     * @param  timeout              timeout in millis to wait at most for data to be available.
     * @param  aggregationStrategy  aggregation strategy to aggregate input data and additional data.
     * @param  aggregateOnException whether to call
     *                              {@link AggregationStrategy#aggregate(org.apache.camel.Exchange, org.apache.camel.Exchange)}
     *                              if an exception was thrown.
     * @return                      the builder
     * @see                         org.apache.camel.processor.PollEnricher
     */
    public Type pollEnrich(
            @AsEndpointUri Expression expression, long timeout, AggregationStrategy aggregationStrategy,
            boolean aggregateOnException) {
        PollEnrichDefinition pollEnrich = new PollEnrichDefinition();
        pollEnrich.setExpression(expression);
        pollEnrich.setTimeout(Long.toString(timeout));
        pollEnrich.setAggregationStrategy(aggregationStrategy);
        pollEnrich.setAggregateOnException(Boolean.toString(aggregateOnException));
        addOutput(pollEnrich);
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  uri the endpoint to poll from
     * @return     the builder
     */
    public Type poll(@AsEndpointUri String uri) {
        addOutput(new PollDefinition(uri));
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  uri     the endpoint to poll from
     * @param  timeout timeout in millis when polling from the external service.
     * @return         the builder
     */
    public Type poll(@AsEndpointUri String uri, long timeout) {
        PollDefinition poll = new PollDefinition(uri);
        poll.setTimeout(String.valueOf(timeout));
        addOutput(poll);
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  endpoint the endpoint to poll from
     * @return          the builder
     */
    public Type poll(Endpoint endpoint) {
        addOutput(new PollDefinition(endpoint));
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  endpoint the endpoint to poll from
     * @param  timeout  timeout in millis when polling from the external service.
     * @return          the builder
     */
    public Type poll(Endpoint endpoint, long timeout) {
        PollDefinition poll = new PollDefinition(endpoint);
        poll.setTimeout(String.valueOf(timeout));
        addOutput(poll);
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  endpoint the endpoint to poll from
     * @return          the builder
     */
    public Type poll(@AsEndpointUri EndpointConsumerBuilder endpoint) {
        addOutput(new PollDefinition(endpoint));
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  endpoint the endpoint to poll from
     * @param  timeout  timeout in millis when polling from the external service.
     * @return          the builder
     */
    public Type poll(@AsEndpointUri EndpointConsumerBuilder endpoint, long timeout) {
        PollDefinition poll = new PollDefinition(endpoint);
        poll.setTimeout(String.valueOf(timeout));
        addOutput(poll);
        return asType();
    }

    /**
     * Polls a message from the given endpoint
     *
     * @param  uri             the endpoint to poll from
     * @param  timeout         timeout in millis when polling from the external service.
     * @param  variableReceive to use a variable to store the received message body (only body, not headers).
     * @return                 the builder
     */
    public Type pollV(@AsEndpointUri String uri, long timeout, String variableReceive) {
        PollDefinition poll = new PollDefinition(uri);
        poll.setTimeout(String.valueOf(timeout));
        poll.setVariableReceive(variableReceive);
        addOutput(poll);
        return asType();
    }

    /**
     * The <a href="http://camel.apache.org/content-enricher.html">Content Enricher EIP</a> enriches an exchange with
     * additional data obtained from a <code>resourceUri</code> using a {@link org.apache.camel.PollingConsumer} to poll
     * the endpoint.
     * <p>
     * The difference between this and {@link #enrich(String)} is that this uses a consumer to obtain the additional
     * data, where as enrich uses a producer.
     * <p>
     * The timeout controls which operation to use on {@link org.apache.camel.PollingConsumer}. If timeout is negative,
     * we use <code>receive</code>. If timeout is 0 then we use <code>receiveNoWait</code> otherwise we use
     * <code>receive(timeout)</code>.
     *
     * @return an expression builder clause to set the expression to use for computing the endpoint to poll from
     * @see    org.apache.camel.processor.PollEnricher
     */
    @AsEndpointUri
    public ExpressionClause<PollEnrichDefinition> pollEnrich() {
        PollEnrichDefinition answer = new PollEnrichDefinition();
        addOutput(answer);
        return createAndSetExpression(answer);
    }

    /**
     * Adds an onCompletion {@link org.apache.camel.spi.Synchronization} hook that invokes this route as a callback when
     * the {@link org.apache.camel.Exchange} has finished being processed. The hook invokes callbacks for either
     * onComplete or onFailure.
     * <p>
     * Will by default always trigger when the {@link org.apache.camel.Exchange} is complete (either with success or
     * failed). <br>
     * You can limit the callback to either onComplete or onFailure by invoking the nested builder method.
     * <p>
     * For onFailure the caused exception is stored as a property on the {@link org.apache.camel.Exchange} with the key
     * {@link org.apache.camel.Exchange#EXCEPTION_CAUGHT}.
     *
     * @return the builder
     */
    public OnCompletionDefinition onCompletion() {
        OnCompletionDefinition answer = new OnCompletionDefinition();

        // remove all on completions if they are global scoped and we add a route scoped
        // which
        // should override the global
        answer.removeAllOnCompletionDefinition(this);

        // create new block with the onCompletion
        popBlock();
        addOutput(answer);
        pushBlock(answer);
        return answer;
    }

    // DataFormat support
    // -------------------------------------------------------------------------

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using a
     * {@link DataFormat} expression to define the format of the input message and the output will be set on the out
     * message body.
     *
     * @return the expression to create the {@link DataFormat}
     */
    public DataFormatClause<ProcessorDefinition<Type>> unmarshal() {
        return new DataFormatClause<>(this, DataFormatClause.Operation.Unmarshal);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormatType the dataformat
     * @return                the builder
     */
    public Type unmarshal(DataFormatDefinition dataFormatType) {
        return unmarshal(dataFormatType, false);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormatType the dataformat
     * @param  allowNullBody  {@code true} if {@code null} is allowed as value of a body to unmarshall, {@code false}
     *                        otherwise
     * @return                the builder
     */
    public Type unmarshal(DataFormatDefinition dataFormatType, boolean allowNullBody) {
        addOutput(new UnmarshalDefinition(dataFormatType).allowNullBody(allowNullBody));
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormat the dataformat
     * @return            the builder
     */
    public Type unmarshal(DataFormat dataFormat) {
        return unmarshal(dataFormat, false);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormat    the dataformat
     * @param  allowNullBody {@code true} if {@code null} is allowed as value of a body to unmarshall, {@code false}
     *                       otherwise
     * @return               the builder
     */
    public Type unmarshal(DataFormat dataFormat, boolean allowNullBody) {
        return unmarshal(new DataFormatDefinition(dataFormat), allowNullBody);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} reference in the {@link org.apache.camel.spi.Registry} and sets the output on the out message
     * body.
     *
     * @param  dataTypeRef reference to a {@link DataFormat} to lookup in the registry
     * @return             the builder
     */
    public Type unmarshal(String dataTypeRef) {
        return unmarshal(dataTypeRef, false);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Unmarshals the in body using the specified
     * {@link DataFormat} reference in the {@link org.apache.camel.spi.Registry} and sets the output on the out message
     * body.
     *
     * @param  dataTypeRef reference to a {@link DataFormat} to lookup in the registry
     * @return             the builder
     */
    public Type unmarshal(String dataTypeRef, boolean allowNullBody) {
        return unmarshal(new CustomDataFormat(dataTypeRef), allowNullBody);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Marshals the in body using a
     * {@link DataFormat} expression to define the format of the output which will be added to the out body.
     *
     * @return the expression to create the {@link DataFormat}
     */
    public DataFormatClause<ProcessorDefinition<Type>> marshal() {
        return new DataFormatClause<>(this, DataFormatClause.Operation.Marshal);
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Marshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormatType the dataformat
     * @return                the builder
     */
    public Type marshal(DataFormatDefinition dataFormatType) {
        addOutput(new MarshalDefinition(dataFormatType));
        return asType();
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Marshals the in body using the specified
     * {@link DataFormat} and sets the output on the out message body.
     *
     * @param  dataFormat the dataformat
     * @return            the builder
     */
    public Type marshal(DataFormat dataFormat) {
        return marshal(new DataFormatDefinition(dataFormat));
    }

    /**
     * <a href="http://camel.apache.org/data-format.html">DataFormat:</a> Marshals the in body the specified
     * {@link DataFormat} reference in the {@link org.apache.camel.spi.Registry} and sets the output on the out message
     * body.
     *
     * @param  dataTypeRef reference to a {@link DataFormat} to lookup in the registry
     * @return             the builder
     */
    public Type marshal(String dataTypeRef) {
        addOutput(new MarshalDefinition(new CustomDataFormat(dataTypeRef)));
        return asType();
    }

    @SuppressWarnings("unchecked")
    Type asType() {
        return (Type) this;
    }

    /**
     * This defines the route as resumable, which allows the route to work with the endpoints and components to manage
     * the state of consumers and resume upon restart.
     *
     * @return the builder
     */
    public ResumableDefinition resumable() {
        ResumableDefinition answer = new ResumableDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * This defines the route as resumable, which allows the route to work with the endpoints and components to manage
     * the state of consumers and resume upon restart.
     *
     * @param  resumeStrategy the resume strategy
     * @return                the builder
     */
    public Type resumable(ResumeStrategy resumeStrategy) {
        ResumableDefinition answer = new ResumableDefinition();
        answer.setResumeStrategy(resumeStrategy);
        addOutput(answer);
        return asType();
    }

    /**
     * This defines the route as resumable, which allows the route to work with the endpoints and components to manage
     * the state of consumers and resume upon restart.
     *
     * @param  resumeStrategy the resume strategy
     * @return                the builder
     */
    public Type resumable(String resumeStrategy) {
        ResumableDefinition answer = new ResumableDefinition();
        answer.setResumeStrategy(resumeStrategy);
        addOutput(answer);
        return asType();
    }

    /**
     * This enables pausable consumers, which allows the consumer to pause work until a certain condition allows it to
     * resume operation
     *
     * @return the builder
     */
    public PausableDefinition pausable() {
        PausableDefinition answer = new PausableDefinition();
        addOutput(answer);
        return answer;
    }

    /**
     * This enables pausable consumers, which allows the consumer to pause work until a certain condition allows it to
     * resume operation. Please note that the check method is called only if the consumer has been paused due to an
     * error on the routh.
     *
     * @param  consumerListener the consumer listener to use for consumer events
     * @return                  the builder
     */
    public Type pausable(ConsumerListener consumerListener, java.util.function.Predicate<?> untilCheck) {
        PausableDefinition answer = new PausableDefinition();
        answer.setConsumerListener(consumerListener);
        answer.setUntilCheck(untilCheck);
        addOutput(answer);
        return asType();
    }

    /**
     * This enables pausable consumers, which allows the consumer to pause work until a certain condition allows it to
     * resume operation. Please note that the check method is called only if the consumer has been paused due to an
     * error on the routh.
     *
     * @param  consumerListenerRef the resume strategy
     * @return                     the builder
     */
    public Type pausable(String consumerListenerRef, java.util.function.Predicate<?> untilCheck) {
        PausableDefinition answer = new PausableDefinition();
        answer.setConsumerListener(consumerListenerRef);
        answer.setUntilCheck(untilCheck);
        addOutput(answer);
        return asType();
    }

    /**
     * This enables pausable consumers, which allows the consumer to pause work until a certain condition allows it to
     * resume operation. Please note that the check method is called only if the consumer has been paused due to an
     * error on the routh.
     *
     * @param  consumerListenerRef the resume strategy
     * @return                     the builder
     */
    public Type pausable(String consumerListenerRef, String untilCheck) {
        PausableDefinition answer = new PausableDefinition();
        answer.setConsumerListener(consumerListenerRef);
        answer.setUntilCheck(untilCheck);
        addOutput(answer);
        return asType();
    }

    /**
     * This enables tokenization/chunking of blocks of text so that the elements of a message are separated in text
     * segments as a composite message
     *
     * @param      tokenizerDefinition The tokenizer
     * @return                         the builder
     * @deprecated                     use {@link #chunk(DocumentSplitterDefinition)} (the Chunk EIP of
     *                                 camel-langchain4j-chunker)
     */
    @Deprecated(since = "4.25.0")
    public Type tokenize(TokenizerImplementationDefinition tokenizerDefinition) {
        addOutput(new TokenizerDefinition(tokenizerDefinition));
        return asType();
    }

    /**
     * Chunk EIP: chunks the text or the document of the body into a List of segments of bounded size, in order, for
     * embedding and retrieval-augmented generation (RAG). It has no nested steps: split the List with the Split EIP to
     * process each segment, or send it to an endpoint that takes a batch. Needs camel-langchain4j-chunker.
     *
     * @param  splitter the document splitter, such as {@code chunker().recursive().maxSegmentSize(1000).end()}
     * @return          the builder
     */
    public Type chunk(DocumentSplitterDefinition splitter) {
        addOutput(new ChunkDefinition(splitter));
        return asType();
    }

    // Properties
    // -------------------------------------------------------------------------

    @Override
    public ProcessorDefinition<?> getParent() {
        return parent;
    }

    public void setParent(ProcessorDefinition<?> parent) {
        this.parent = parent;
    }

    public RouteConfigurationDefinition getRouteConfiguration() {
        return routeConfiguration;
    }

    public void setRouteConfiguration(RouteConfigurationDefinition routeConfiguration) {
        this.routeConfiguration = routeConfiguration;
    }

    public List<InterceptStrategy> getInterceptStrategies() {
        return interceptStrategies;
    }

    public void addInterceptStrategy(InterceptStrategy strategy) {
        this.interceptStrategies.add(strategy);
    }

    @Override
    public String getDisabled() {
        return disabled;
    }

    @Override
    public void setDisabled(String disabled) {
        this.disabled = disabled;
    }

    public String getInheritErrorHandler() {
        return inheritErrorHandler;
    }

    public void setInheritErrorHandler(String inheritErrorHandler) {
        this.inheritErrorHandler = inheritErrorHandler;
    }

    @Override
    public String getLabel() {
        return "";
    }
}
