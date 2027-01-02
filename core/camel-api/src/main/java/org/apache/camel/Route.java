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
package org.apache.camel;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.resume.ConsumerListener;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.spi.InterceptStrategy;
import org.apache.camel.spi.ManagementInterceptStrategy;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.RouteController;
import org.apache.camel.spi.RouteError;
import org.apache.camel.spi.RoutePolicy;
import org.jspecify.annotations.Nullable;

/**
 * A <a href="https://camel.apache.org/manual/routes.html">Route</a> defines the processing applied to an inbound
 * {@link Exchange} arriving at a specific {@link Endpoint} within a {@link CamelContext}.
 * <p>
 * Each route has a unique id, an input {@link Endpoint}, and a chain of {@link Processor}s that transform or route the
 * exchange. Routes are built using a DSL ({@link RoutesBuilder}, {@code RouteBuilder} in Java DSL, YAML DSL, XML DSL)
 * and are registered in the {@link CamelContext} at startup.
 * <p>
 * The lifecycle of a route (start, stop, suspend, resume) is managed through the
 * {@link org.apache.camel.spi.RouteController}. A route can also carry optional
 * {@link org.apache.camel.spi.RoutePolicy} objects that apply governance rules such as throttling or scheduling.
 *
 * @see RoutesBuilder
 * @see CamelContext
 * @see org.apache.camel.spi.RouteController
 * @see org.apache.camel.spi.RoutePolicy
 */
public interface Route extends RuntimeConfiguration {

    String ID_PROPERTY = "id";
    String CUSTOM_ID_PROPERTY = "customId";
    String PARENT_PROPERTY = "parent";
    String GROUP_PROPERTY = "group";
    String NODE_PREFIX_ID_PROPERTY = "nodePrefixId";
    String REST_PROPERTY = "rest";
    String TEMPLATE_PROPERTY = "template";
    String KAMELET_PROPERTY = "kamelet";
    String DESCRIPTION_PROPERTY = "description";
    String NOTE_PROPERTY = "note";
    String CONFIGURATION_ID_PROPERTY = "configurationId";
    String SUPERVISED = "supervised";

    /**
     * Gets the route id
     *
     * @return the route id
     */
    String getId();

    /**
     * Gets the node prefix id
     */
    @Nullable
    String getNodePrefixId();

    /**
     * Whether the route id is custom assigned or auto assigned
     *
     * @return true if custom id, false if auto assigned id
     */
    boolean isCustomId();

    /**
     * Whether this route is a Rest DSL route.
     */
    boolean isCreatedByRestDsl();

    /**
     * Whether this route was created from a route template (or a Kamelet).
     */
    boolean isCreatedByRouteTemplate();

    /**
     * Whether this route was created from a Kamelet.
     */
    boolean isCreatedByKamelet();

    /**
     * Gets the route group
     *
     * @return the route group
     */
    @Nullable
    String getGroup();

    /**
     * Gets the uptime in a human-readable format
     *
     * @return the uptime in days/hours/minutes
     */
    String getUptime();

    /**
     * Gets the uptime in milliseconds
     *
     * @return the uptime in milliseconds
     */
    long getUptimeMillis();

    /**
     * Gets the inbound {@link Consumer}
     *
     * @return the inbound consumer
     */
    Consumer getConsumer();

    /**
     * Gets the {@link Processor}
     *
     * @return the processor
     */
    Processor getProcessor();

    /**
     * Sets the {@link Processor}
     */
    void setProcessor(Processor processor);

    /**
     * Whether or not the route supports suspension (suspend and resume)
     *
     * @return <code>true</code> if this route supports suspension
     */
    boolean supportsSuspension();

    /**
     * This property map is used to associate information about the route.
     *
     * @return properties
     */
    Map<String, Object> getProperties();

    /**
     * Gets the route description (if any has been configured).
     * <p>
     * The description is configured using the {@link #DESCRIPTION_PROPERTY} as key in the {@link #getProperties()}.
     *
     * @return the description, or <code>null</code> if no description has been configured.
     */
    @Nullable
    String getDescription();

    /**
     * Gets the route note (if any has been configured).
     * <p>
     * The note is configured using the {@link #NOTE_PROPERTY} as key in the {@link #getProperties()}.
     *
     * @return the note, or <code>null</code> if no note has been configured.
     */
    @Nullable
    String getNote();

    /**
     * Gets the route configuration id(s) the route has been applied with. Multiple ids are separated by comma.
     * <p>
     * The configuration ids are configured using the {@link #CONFIGURATION_ID_PROPERTY} as key in the
     * {@link #getProperties()}.
     *
     * @return the configuration, or <code>null</code> if no configuration has been configured.
     */
    @Nullable
    String getConfigurationId();

    /**
     * Gets the source resource that this route is located from. For a route created from a route template (or a
     * Kamelet) this is the resource with the route template.
     *
     * @return the source, or null if this route is not loaded from a resource
     */
    @Nullable
    Resource getSourceResource();

    /**
     * Gets the id of the route template (or Kamelet) this route was created from.
     *
     * @return the route template id, or null if this route was not created from a route template
     * @since  4.24
     */
    @Nullable
    default String getRouteTemplateId() {
        return null;
    }

    /**
     * Gets the resource that declares the templated route this route was created from. The source resource of the route
     * is the resource with the route template (where its source location is).
     * <p>
     * Tools that load routes again from their resources, such as route reloading in development mode, need both.
     *
     * @return the resource, or null if this route was not created from a templated route loaded from a resource
     * @since  4.24
     */
    @Nullable
    default Resource getTemplatedRouteResource() {
        return null;
    }

    /**
     * Gets the checksum of the route as written: its steps, options and expressions, with property placeholders as
     * written, without the ids Camel generates and where the route is in its source, and with the secrets in endpoint
     * URIs masked. The same route gives the same checksum in every run, so tools can tell which routes changed between
     * two runs.
     *
     * @return the checksum, or null when it is not known (camel-xml-io is not on the classpath)
     * @see    org.apache.camel.spi.ModelChecksumGenerator
     * @since  4.24
     */
    @Nullable
    default String getChecksum() {
        return null;
    }

    /**
     * Gets the revision of the route in this run: 1 when the route is added, one more each time it is added again with
     * another checksum, such as when a reload changed it. A reload that brings the route back as it was keeps the
     * revision. The revision follows the route id, and starts over when the application restarts (tools compare
     * checksums across runs). Camel keeps the revisions of the 10000 route ids used last.
     *
     * @return the revision, or 0 when it is not known (the checksum is not known)
     * @since  4.24
     */
    default int getRevision() {
        return 0;
    }

    /**
     * The source:line-number where the route input is located in the source code
     */
    @Nullable
    String getSourceLocation();

    /**
     * The source:line-number in short format that can be used for logging or summary purposes.
     */
    @Nullable
    String getSourceLocationShort();

    /**
     * Gets the camel context
     *
     * @return the camel context
     */
    CamelContext getCamelContext();

    /**
     * Gets the input endpoint for this route.
     *
     * @return the endpoint
     */
    Endpoint getEndpoint();

    /**
     * A strategy callback allowing special initialization when services are initializing.
     *
     * @throws Exception is thrown in case of error
     */
    void initializeServices() throws Exception;

    /**
     * Returns the services for this particular route
     *
     * @return the services
     */
    List<Service> getServices();

    /**
     * Adds a service to this route
     *
     * @param service the service
     */
    void addService(Service service);

    /**
     * Adds a service to this route
     *
     * @param service   the service
     * @param forceStop whether to force stopping the service when the route stops
     */
    void addService(Service service, boolean forceStop);

    /**
     * Returns a navigator to navigate this route by navigating all the {@link Processor}s.
     *
     * @return a navigator for {@link Processor}.
     */
    @Nullable
    Navigate<Processor> navigate();

    /**
     * Returns a list of all the {@link Processor}s from this route that have ids matching the pattern
     *
     * @param  pattern the pattern to match by ids
     * @return         a list of {@link Processor}, is never <code>null</code>.
     */
    List<Processor> filter(String pattern);

    /**
     * Callback preparing the route to be started, by warming up the route.
     */
    void warmUp();

    /**
     * Gets the last error that happened during changing the route lifecycle, i.e. such as when an exception was thrown
     * during starting the route.
     * <p>
     * This is only errors for route lifecycle changes, it is not exceptions thrown during routing exchanges by the
     * Camel routing engine.
     *
     * @return the error or <code>null</code> if no error
     */
    @Nullable
    RouteError getLastError();

    /**
     * Sets the last error that happened during changing the route lifecycle, i.e. such as when an exception was thrown
     * during starting the route.
     * <p>
     * This is only errors for route lifecycle changes, it is not exceptions thrown during routing exchanges by the
     * Camel routing engine.
     *
     * @param error the error
     */
    void setLastError(@Nullable RouteError error);

    /**
     * Gets the route startup order
     */
    @Nullable
    Integer getStartupOrder();

    /**
     * Sets the route startup order
     */
    void setStartupOrder(@Nullable Integer startupOrder);

    /**
     * Gets the {@link RouteController} for this route.
     *
     * @return the route controller,
     */
    RouteController getRouteController();

    /**
     * Sets the {@link RouteController} for this route.
     *
     * @param controller the RouteController
     */
    void setRouteController(RouteController controller);

    /**
     * Sets whether the route should automatically start when Camel starts.
     * <p>
     * Default is <code>true</code> to always start up.
     *
     * @param autoStartup whether to start up automatically.
     */
    void setAutoStartup(Boolean autoStartup);

    /**
     * Gets whether the route should automatically start when Camel starts.
     * <p>
     * Default is <code>true</code> to always start up.
     *
     * @return <code>true</code> if route should automatically start
     */
    Boolean isAutoStartup();

    /**
     * Gets the route id
     */
    String getRouteId();

    /**
     * Gets the route description
     */
    @Nullable
    String getRouteDescription();

    /**
     * Gets the route note
     */
    @Nullable
    String getRouteNote();

    /**
     * Gets the route model (such as the route definition) this route was created from.
     *
     * @return the route model, or null if this route was not created from a model
     */
    @Nullable
    NamedNode getRoute();

    /**
     * Previously cleared the route model after the route was created. This method is now a no-op.
     *
     * @deprecated since 4.24.0 - the route model is retained at runtime; this method is a no-op and will be removed in
     *             a later release.
     */
    @Deprecated(since = "4.24.0", forRemoval = true)
    default void clearRouteModel() {
        // no-op: the route model is now retained at runtime
    }

    //
    // CREATION TIME
    //

    /**
     * This method retrieves the event driven Processors on this route context.
     */
    List<Processor> getEventDrivenProcessors();

    /**
     * This method retrieves the InterceptStrategy instances this route context.
     *
     * @return the strategy
     */
    List<InterceptStrategy> getInterceptStrategies();

    /**
     * Sets a special intercept strategy for management.
     * <p>
     * Is by default used to correlate managed performance counters with processors when the runtime route is being
     * constructed
     *
     * @param interceptStrategy the managed intercept strategy
     */
    void setManagementInterceptStrategy(ManagementInterceptStrategy interceptStrategy);

    /**
     * Gets the special managed intercept strategy if any
     *
     * @return the managed intercept strategy, or <code>null</code> if not managed
     */
    @Nullable
    ManagementInterceptStrategy getManagementInterceptStrategy();

    /**
     * Gets the route policy List
     *
     * @return the route policy list if any
     */
    List<RoutePolicy> getRoutePolicyList();

    /** Sets the error handler factory for this route. */
    void setErrorHandlerFactory(ErrorHandlerFactory errorHandlerFactory);

    /** Gets the error handler factory for this route. */
    ErrorHandlerFactory getErrorHandlerFactory();

    /** Gets the on completion processors. */
    Collection<Processor> getOnCompletions();

    /** Sets an on completion processor. */
    void setOnCompletion(String onCompletionId, Processor processor);

    /** Gets the on exception processors. */
    Collection<Processor> getOnExceptions();

    /** Gets the on exception processor for the given id. */
    @Nullable
    Processor getOnException(String onExceptionId);

    /** Sets an on exception processor. */
    void setOnException(String onExceptionId, Processor processor);

    /**
     * Gets the dead letter processor, which the error handlers of the steps of this route share
     *
     * @param  deadLetterUri the dead letter endpoint uri
     * @return               the processor, or {@code null} if none has been set for the uri
     * @since                4.25
     */
    @Nullable
    default Processor getDeadLetterProcessor(String deadLetterUri) {
        return null;
    }

    /**
     * Sets the dead letter processor, which the error handlers of the steps of this route share
     *
     * @param deadLetterUri the dead letter endpoint uri
     * @param processor     the processor that sends to the dead letter endpoint
     * @since               4.25
     */
    default void setDeadLetterProcessor(String deadLetterUri, Processor processor) {
        // noop
    }

    /**
     * Adds error handler for the given exception type
     *
     * @param factory   the error handler factory
     * @param exception the exception to handle
     */
    void addErrorHandler(ErrorHandlerFactory factory, NamedNode exception);

    /**
     * Gets the error handlers
     *
     * @param factory the error handler factory
     */
    Set<NamedNode> getErrorHandlers(ErrorHandlerFactory factory);

    /**
     * Link the error handlers from a factory to another
     *
     * @param source the source factory
     * @param target the target factory
     */
    void addErrorHandlerFactoryReference(ErrorHandlerFactory source, ErrorHandlerFactory target);

    /**
     * Sets the resume strategy for the route
     */
    void setResumeStrategy(ResumeStrategy resumeStrategy);

    /**
     * Sets the consumer listener for the route
     */
    void setConsumerListener(ConsumerListener<?, ?> consumerListener);

}
