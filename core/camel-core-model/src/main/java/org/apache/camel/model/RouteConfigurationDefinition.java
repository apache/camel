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
import java.util.Arrays;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.model.errorhandler.RefErrorHandlerDefinition;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceAware;

/**
 * Reusable configuration for Camel route(s).
 */
@Metadata(label = "configuration",
          description = "Defines reusable configuration that is automatically applied to matching routes, such as shared error handling or interceptors")
@XmlRootElement(name = "routeConfiguration")
@XmlAccessorType(XmlAccessType.FIELD)
public class RouteConfigurationDefinition extends OptionalIdentifiedDefinition<RouteConfigurationDefinition>
        implements PreconditionContainer, ResourceAware {

    @XmlTransient
    private Resource resource;
    @XmlElement
    @Metadata(description = "Error handler to use for routes that have not already been configured with an error handler.")
    private ErrorHandlerDefinition errorHandler;
    @XmlElement(name = "intercept")
    @Metadata(description = "Interceptors that intercept every processing step of the main route path.")
    private List<InterceptDefinition> intercepts = new ArrayList<>();
    @XmlElement(name = "interceptFrom")
    @Metadata(description = "Interceptors that intercept incoming messages on route inputs.")
    private List<InterceptFromDefinition> interceptFroms = new ArrayList<>();
    @XmlElement(name = "interceptSendToEndpoint")
    @Metadata(description = "Interceptors that intercept messages being sent to an endpoint.")
    private List<InterceptSendToEndpointDefinition> interceptSendTos = new ArrayList<>();
    @XmlElement(name = "onException")
    @Metadata(description = "Exception clauses for catching and handling certain exceptions.")
    private List<OnExceptionDefinition> onExceptions = new ArrayList<>();
    @XmlElement(name = "onCompletion")
    @Metadata(description = "On completion callbacks for custom routing when the exchange is complete.")
    private List<OnCompletionDefinition> onCompletions = new ArrayList<>();
    @XmlElement
    @Metadata(description = "Transacted policy that wraps the routes in a transaction (for routes that do not have a transacted of their own). It only holds the settings of the transacted policy, it cannot have steps.")
    private TransactedDefinition transacted;
    @XmlElement
    @Metadata(description = "Saga that wraps the routes (for routes that do not have a saga of their own). It only holds the settings of the saga, it cannot have steps.")
    private SagaDefinition saga;
    @XmlAttribute
    @Metadata(label = "advanced",
              description = "Predicate in simple language to evaluate whether this route configuration should be included or not.")
    private String precondition;

    public RouteConfigurationDefinition() {
    }

    @Override
    public String toString() {
        return "RoutesConfiguration: " + getId();
    }

    @Override
    public String getShortName() {
        return "routesConfiguration";
    }

    @Override
    public String getLabel() {
        return "RoutesConfiguration " + getId();
    }

    @Override
    public Resource getResource() {
        return resource;
    }

    @Override
    public void setResource(Resource resource) {
        this.resource = resource;
    }

    public ErrorHandlerDefinition getErrorHandler() {
        return errorHandler;
    }

    public void setErrorHandler(ErrorHandlerDefinition errorHandler) {
        this.errorHandler = errorHandler;
    }

    public List<OnExceptionDefinition> getOnExceptions() {
        return onExceptions;
    }

    public void setOnExceptions(List<OnExceptionDefinition> onExceptions) {
        this.onExceptions = onExceptions;
    }

    public List<OnCompletionDefinition> getOnCompletions() {
        return onCompletions;
    }

    public void setOnCompletions(List<OnCompletionDefinition> onCompletions) {
        this.onCompletions = onCompletions;
    }

    public List<InterceptDefinition> getIntercepts() {
        return intercepts;
    }

    public void setIntercepts(List<InterceptDefinition> intercepts) {
        this.intercepts = intercepts;
    }

    public List<InterceptFromDefinition> getInterceptFroms() {
        return interceptFroms;
    }

    public void setInterceptFroms(List<InterceptFromDefinition> interceptFroms) {
        this.interceptFroms = interceptFroms;
    }

    public List<InterceptSendToEndpointDefinition> getInterceptSendTos() {
        return interceptSendTos;
    }

    public void setInterceptSendTos(List<InterceptSendToEndpointDefinition> interceptSendTos) {
        this.interceptSendTos = interceptSendTos;
    }

    public TransactedDefinition getTransacted() {
        return transacted;
    }

    public void setTransacted(TransactedDefinition transacted) {
        this.transacted = transacted;
    }

    public SagaDefinition getSaga() {
        return saga;
    }

    public void setSaga(SagaDefinition saga) {
        this.saga = saga;
    }

    @Override
    public String getPrecondition() {
        return precondition;
    }

    @Override
    public void setPrecondition(String precondition) {
        this.precondition = precondition;
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Sets the error handler to use, for routes that has not already been configured with an error handler.
     *
     * @param  ref reference to existing error handler
     * @return     the builder
     */
    public RouteConfigurationDefinition errorHandler(String ref) {
        ErrorHandlerDefinition def = new ErrorHandlerDefinition();
        def.setErrorHandlerType(new RefErrorHandlerDefinition(ref));
        setErrorHandler(def);
        return this;
    }

    /**
     * Sets the error handler to use, for routes that has not already been configured with an error handler.
     *
     * @param  errorHandler the error handler
     * @return              the builder
     */
    public RouteConfigurationDefinition errorHandler(ErrorHandlerFactory errorHandler) {
        ErrorHandlerDefinition def = new ErrorHandlerDefinition();
        def.setErrorHandlerType(errorHandler);
        setErrorHandler(def);
        return this;
    }

    /**
     * Sets the predicate of the precondition in simple language to evaluate in order to determine if this route
     * configuration should be included or not.
     *
     * @param  precondition the predicate corresponding to the test to evaluate.
     * @return              the builder
     */
    public RouteConfigurationDefinition precondition(String precondition) {
        setPrecondition(precondition);
        return this;
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptionType the exception to catch
     * @return               the exception builder to configure
     */
    public OnExceptionDefinition onException(Class<? extends Throwable> exceptionType) {
        OnExceptionDefinition answer = new OnExceptionDefinition(exceptionType);
        answer.setRouteConfiguration(this);
        onExceptions.add(answer);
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
        OnExceptionDefinition answer = new OnExceptionDefinition(Arrays.asList(exceptions));
        answer.setRouteConfiguration(this);
        onExceptions.add(answer);
        return answer;
    }

    /**
     * <a href="http://camel.apache.org/oncompletion.html">On completion</a> callback for doing custom routing when the
     * {@link org.apache.camel.Exchange} is complete.
     *
     * @return the on completion builder to configure
     */
    public OnCompletionDefinition onCompletion() {
        OnCompletionDefinition answer = new OnCompletionDefinition();
        answer.setRouteConfiguration(this);
        if (getId() == null || "*".equals(getId())) {
            // route configuration with no id (or wildcard id "*") applies globally to all routes,
            // so the onCompletion must not be route-scoped: the de-duplication
            // in OnCompletionProcessor.shouldSkip() relies on routeScoped=false
            // to fire only once per exchange (for the consumer route).
            answer.setRouteScoped(false);
        }
        // named route configurations keep routeScoped=true (the model default) so that
        // OnCompletionProcessor uses the route-visit tracking mechanism and fires correctly
        // even when the opted-in route is called indirectly from a consumer route
        // (e.g. REST DSL → direct:). A per-configuration dedup key prevents double-firing
        // when multiple routes share the same named configuration.
        onCompletions.add(answer);
        return answer;
    }

    /**
     * Adds a route for an interceptor that intercepts every processing step of the main route path.
     *
     * @return the builder
     */
    public InterceptDefinition intercept() {
        InterceptDefinition answer = new InterceptDefinition();
        answer.setRouteConfiguration(this);
        intercepts.add(answer);
        return answer;
    }

    /**
     * Adds a route for an interceptor that intercepts incoming messages on any inputs in this route
     *
     * @return the builder
     */
    public InterceptFromDefinition interceptFrom() {
        InterceptFromDefinition answer = new InterceptFromDefinition();
        answer.setRouteConfiguration(this);
        interceptFroms.add(answer);
        return answer;
    }

    /**
     * Adds a route for an interceptor that intercepts incoming messages on the given endpoint.
     *
     * @param  uri endpoint uri
     * @return     the builder
     */
    public InterceptFromDefinition interceptFrom(String uri) {
        InterceptFromDefinition answer = new InterceptFromDefinition(uri);
        answer.setRouteConfiguration(this);
        interceptFroms.add(answer);
        return answer;
    }

    /**
     * Applies a route for an interceptor if an exchange is send to the given endpoint
     *
     * @param  uri endpoint uri
     * @return     the builder
     */
    public InterceptSendToEndpointDefinition interceptSendToEndpoint(String uri) {
        InterceptSendToEndpointDefinition answer = new InterceptSendToEndpointDefinition(uri);
        answer.setRouteConfiguration(this);
        interceptSendTos.add(answer);
        return answer;
    }

    /**
     * Marks the routes as transacted, using the default transacted policy found in the registry. A route that has a
     * transacted of its own keeps it.
     *
     * @return the transacted definition to configure
     */
    public TransactedDefinition transacted() {
        TransactedDefinition answer = new TransactedDefinition();
        answer.setRouteConfiguration(this);
        setTransacted(answer);
        return answer;
    }

    /**
     * Marks the routes as transacted. A route that has a transacted of its own keeps it.
     *
     * @param  ref reference to lookup a transacted policy in the registry
     * @return     the transacted definition to configure
     */
    public TransactedDefinition transacted(String ref) {
        TransactedDefinition answer = transacted();
        answer.setRef(ref);
        return answer;
    }

    /**
     * Marks the routes as participating in a saga. A route that has a saga of its own keeps it.
     *
     * @return the saga definition to configure
     */
    public SagaDefinition saga() {
        SagaDefinition answer = new SagaDefinition();
        answer.setRouteConfiguration(this);
        setSaga(answer);
        return answer;
    }

}
