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
package org.apache.camel.component.hibernate;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.PropertiesHelper;
import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.resource.transaction.spi.TransactionCoordinatorBuilder;

/**
 * Run HQL queries, look up, insert and upsert entities, and poll entities from a relational database with Hibernate
 * ORM.
 */
@UriEndpoint(firstVersion = "4.24.0", scheme = "hibernate", title = "Hibernate", syntax = "hibernate:entityClassName",
             category = { Category.DATABASE }, headersClass = HibernateConstants.class)
@BodyTypes(
           consumerOut = @BodyType(value = Carrier.POJO, javaTypeOption = "entityClassName",
                                   description = "The configured selection query emits one entity per message."),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = @BodyType.When(option = "statelessOperation", value = "*",
                                                            carriers = Carrier.POJO),
                                  description = "Stateless insert/upsert consumes the entity in the message body. For selection and mutation queries, the body is not used; named parameters come from the CamelHibernateParameters header. Natural-id values can be configured on the endpoint or supplied in that header."),
           producerOut = @BodyType(value = {
                   Carrier.POJO, Carrier.LIST, Carrier.VALUE, Carrier.NULL,
                   Carrier.UNCHANGED },
                                   byOption = @BodyType.When(option = "streaming", value = "true",
                                                             carriers = Carrier.ITERATOR),
                                   description = "The result depends on the operation: a selection query returns a list, or a java.util.stream.Stream when streaming=true; a mutation query returns the affected-row count; a natural-id lookup returns the entity or null; stateless operations leave the body unchanged."))
public class HibernateEndpoint extends ScheduledPollEndpoint {

    @UriPath(description = "The fully qualified class name of the Hibernate entity. It is the result type of the selection query"
                           + " and the entity type of the natural-id lookup. The mutation query and the stateless operations do"
                           + " not use it.")
    @Metadata(required = true)
    private String entityClassName;

    @UriParam(description = "The HQL selection query, for example from MyEntity where status = :status. The consumer runs it on"
                            + " each poll and routes one message per entity. The producer sets the result list as the body, and"
                            + " binds the named parameters from the CamelHibernateParameters header.")
    private String selectionQuery;

    @UriParam(description = "The HQL update, delete or insert statement that the producer executes. The named parameters are"
                            + " bound from the CamelHibernateParameters header, and the body is set to the number of affected"
                            + " rows.",
              label = "producer")
    private String mutationQuery;

    @UriParam(description = "The values of the natural-id attributes for a lookup by natural id, keyed by attribute name, for"
                            + " example naturalId.email=${header.email}. String values are evaluated as Simple expressions."
                            + " Entries of the CamelHibernateParameters header are added and replace values of the same name.",
              label = "producer", prefix = "naturalId.", multiValue = true)
    @Metadata(supportSimpleExpression = true)
    private Map<String, Object> naturalIdParameters;

    @UriParam(description = "Whether to run the selection query read-only, so that Hibernate does not track changes of the"
                            + " loaded entities. The session that the component opens is read-only by default too. Other"
                            + " operations are not affected.")
    private boolean readOnly;

    @UriParam(description = "The Hibernate filters to enable on the session, with their parameter values, for example"
                            + " filter.tenantFilter.tenantId=tenant-a. Values from the URI are strings; a #bean reference"
                            + " passes another type. The stateless operations do not use filters.",
              prefix = "filter.", multiValue = true)
    private Map<String, Map<String, Object>> filters;

    @UriParam(description = "The tenant identifier of the Hibernate sessions that the consumer and the producer open, for a"
                            + " multi-tenant SessionFactory. If not set, the session uses no tenant identifier.")
    private String tenantIdentifier;

    public enum StatelessOperation {
        INSERT,
        UPSERT
    }

    @UriParam(description = "Insert or upsert the entity of the message body with a Hibernate StatelessSession, in its own"
                            + " transaction. The body is left unchanged.",
              label = "producer")
    private StatelessOperation statelessOperation;

    @UriParam(description = "Whether the producer sets the result of the selection query as a java.util.stream.Stream instead"
                            + " of a List. A session that the producer opens stays open until the stream is closed or the"
                            + " exchange completes. The producer fails in a transacted exchange.",
              label = "producer")
    private boolean streaming;

    @UriParam(description = "Whether the consumer locks the selected rows with a pessimistic write lock and skips rows that"
                            + " another transaction has locked (SKIP LOCKED), so that several consumers can poll the same"
                            + " table. The database and its Hibernate dialect must support it.",
              label = "consumer")
    private boolean skipLocked;

    @UriParam(description = "The maximum number of entities that the consumer selects in one poll. The default 0 means no"
                            + " limit.",
              label = "consumer", defaultValue = "0")
    private int maximumResults;

    @UriParam(description = "Whether the consumer deletes each entity after it is processed successfully. The deletes are"
                            + " committed with the poll transaction. If false, the selection query must exclude processed"
                            + " entities, otherwise they are consumed again in the next poll.",
              label = "consumer", defaultValue = "true")
    private boolean consumeDelete = true;

    private Class<?> entityType;
    private SessionFactory sessionFactory;
    // true when doStart() took the SessionFactory from the component, so doStop() clears it again
    private boolean sessionFactoryFromComponent;
    private boolean jta;

    public HibernateEndpoint() {
    }

    public HibernateEndpoint(String uri, HibernateComponent component) {
        super(uri, component);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new HibernateProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        HibernateConsumer consumer = new HibernateConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public void configureProperties(Map<String, Object> options) {
        Map<String, Object> naturalId = PropertiesHelper.extractProperties(options, "naturalId.");
        if (!naturalId.isEmpty()) {
            setNaturalIdParameters(naturalId);
        }
        Map<String, Object> extractedFilters = PropertiesHelper.extractProperties(options, "filter.");
        if (!extractedFilters.isEmpty()) {
            setFilters(adaptFilters(extractedFilters));
        }
        super.configureProperties(options);
    }

    @Override
    protected void doStart() throws Exception {
        if (sessionFactory == null) {
            sessionFactory = ((HibernateComponent) getComponent()).getSessionFactory();
            sessionFactoryFromComponent = sessionFactory != null;
        }
        if (sessionFactory == null) {
            throw new IllegalArgumentException("SessionFactory must be configured or available on HibernateComponent");
        }

        jta = sessionFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry()
                .requireService(TransactionCoordinatorBuilder.class)
                .isJta();

        boolean hasSelectionQuery = selectionQuery != null && !selectionQuery.isBlank();
        boolean hasMutationQuery = mutationQuery != null && !mutationQuery.isBlank();
        boolean hasNaturalIdParameters = naturalIdParameters != null && !naturalIdParameters.isEmpty();
        boolean hasStatelessOperation = statelessOperation != null;

        int configuredOperations = 0;
        if (hasSelectionQuery) {
            configuredOperations++;
        }
        if (hasMutationQuery) {
            configuredOperations++;
        }
        if (hasNaturalIdParameters) {
            configuredOperations++;
        }

        if (hasStatelessOperation) {
            configuredOperations++;
        }

        if (configuredOperations != 1) {
            throw new IllegalArgumentException(
                    "Exactly one of selectionQuery, mutationQuery, naturalIdParameters or statelessOperation must be configured");
        }

        if (streaming && !hasSelectionQuery) {
            throw new IllegalArgumentException("streaming requires selectionQuery");
        }

        if (maximumResults < 0) {
            throw new IllegalArgumentException("maximumResults cannot be negative");
        }

        resolveEntityType();
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        // take the SessionFactory from the component again on the next start, as the component may have closed it
        if (sessionFactoryFromComponent) {
            sessionFactory = null;
            sessionFactoryFromComponent = false;
        }
    }

    protected void resolveEntityType() throws ClassNotFoundException {
        if (entityType == null && entityClassName != null && !entityClassName.isEmpty()) {
            this.entityType = getCamelContext().getClassResolver().resolveMandatoryClass(entityClassName);
        }
    }

    public String getEntityClassName() {
        return entityClassName;
    }

    /**
     * The fully qualified class name of the Hibernate entity. It is the result type of the selection query and the
     * entity type of the natural-id lookup. The mutation query and the stateless operations do not use it.
     */
    public void setEntityClassName(String entityClassName) {
        this.entityClassName = entityClassName;
    }

    public Class<?> getEntityType() {
        return entityType;
    }

    public void setEntityType(Class<?> entityType) {
        this.entityType = entityType;
        if (entityType != null) {
            this.entityClassName = entityType.getName();
        }
    }

    public SessionFactory getSessionFactory() {
        return sessionFactory;
    }

    public boolean isJta() {
        return jta;
    }

    public void setSessionFactory(SessionFactory sessionFactory) {
        this.sessionFactory = sessionFactory;
        this.sessionFactoryFromComponent = false;
    }

    public String getSelectionQuery() {
        return selectionQuery;
    }

    /**
     * The HQL selection query, for example from MyEntity where status = :status. The consumer runs it on each poll and
     * routes one message per entity. The producer sets the result list as the body, and binds the named parameters from
     * the CamelHibernateParameters header.
     */
    public void setSelectionQuery(String selectionQuery) {
        this.selectionQuery = selectionQuery;
    }

    public String getMutationQuery() {
        return mutationQuery;
    }

    /**
     * The HQL update, delete or insert statement that the producer executes. The named parameters are bound from the
     * CamelHibernateParameters header, and the body is set to the number of affected rows.
     */
    public void setMutationQuery(String mutationQuery) {
        this.mutationQuery = mutationQuery;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    /**
     * Whether to run the selection query read-only, so that Hibernate does not track changes of the loaded entities.
     * The session that the component opens is read-only by default too. Other operations are not affected.
     */
    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public Map<String, Object> getNaturalIdParameters() {
        return naturalIdParameters;
    }

    /**
     * The values of the natural-id attributes for a lookup by natural id, keyed by attribute name, for example
     * naturalId.email=${header.email}. String values are evaluated as Simple expressions. Entries of the
     * CamelHibernateParameters header are added and replace values of the same name.
     */
    public void setNaturalIdParameters(Map<String, Object> naturalIdParameters) {
        this.naturalIdParameters = naturalIdParameters;
    }

    public Map<String, Map<String, Object>> getFilters() {
        return filters;
    }

    /**
     * The Hibernate filters to enable on the session, with their parameter values, for example
     * filter.tenantFilter.tenantId=tenant-a. Values from the URI are strings; a #bean reference passes another type.
     * The stateless operations do not use filters.
     */
    public void setFilters(Map<String, Map<String, Object>> filters) {
        this.filters = filters;
    }

    public String getTenantIdentifier() {
        return tenantIdentifier;
    }

    /**
     * The tenant identifier of the Hibernate sessions that the consumer and the producer open, for a multi-tenant
     * SessionFactory. If not set, the session uses no tenant identifier.
     */
    public void setTenantIdentifier(String tenantIdentifier) {
        this.tenantIdentifier = tenantIdentifier;
    }

    public StatelessOperation getStatelessOperation() {
        return statelessOperation;
    }

    /**
     * Insert or upsert the entity of the message body with a Hibernate StatelessSession, in its own transaction. The
     * body is left unchanged.
     */
    public void setStatelessOperation(StatelessOperation statelessOperation) {
        this.statelessOperation = statelessOperation;
    }

    public boolean isStreaming() {
        return streaming;
    }

    /**
     * Whether the producer sets the result of the selection query as a java.util.stream.Stream instead of a List. A
     * session that the producer opens stays open until the stream is closed or the exchange completes. The producer
     * fails in a transacted exchange.
     */
    public void setStreaming(boolean streaming) {
        this.streaming = streaming;
    }

    public boolean isSkipLocked() {
        return skipLocked;
    }

    /**
     * Whether the consumer locks the selected rows with a pessimistic write lock and skips rows that another
     * transaction has locked (SKIP LOCKED), so that several consumers can poll the same table. The database and its
     * Hibernate dialect must support it.
     */
    public void setSkipLocked(boolean skipLocked) {
        this.skipLocked = skipLocked;
    }

    public int getMaximumResults() {
        return maximumResults;
    }

    /**
     * The maximum number of entities that the consumer selects in one poll. The default 0 means no limit.
     */
    public void setMaximumResults(int maximumResults) {
        this.maximumResults = maximumResults;
    }

    public boolean isConsumeDelete() {
        return consumeDelete;
    }

    /**
     * Whether the consumer deletes each entity after it is processed successfully. The deletes are committed with the
     * poll transaction. If false, the selection query must exclude processed entities, otherwise they are consumed
     * again in the next poll.
     */
    public void setConsumeDelete(boolean consumeDelete) {
        this.consumeDelete = consumeDelete;
    }

    private Map<String, Map<String, Object>> adaptFilters(Map<String, Object> extracted) {
        Map<String, Map<String, Object>> adapted = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : extracted.entrySet()) {
            Object value = resolveFilterValue(entry.getValue());
            if (value instanceof Map<?, ?> nested) {
                Map<String, Object> parameters = new LinkedHashMap<>();
                nested.forEach((key, nestedValue) -> parameters.put(String.valueOf(key), nestedValue));
                adapted.put(entry.getKey(), parameters);
            } else {
                String key = entry.getKey();
                int dot = key.indexOf('.');
                if (dot < 0) {
                    adapted.computeIfAbsent(key, ignored -> new LinkedHashMap<>());
                } else {
                    adapted.computeIfAbsent(key.substring(0, dot), ignored -> new LinkedHashMap<>())
                            .put(key.substring(dot + 1), value);
                }
            }
        }
        return adapted;
    }

    private Object resolveFilterValue(Object value) {
        if (value instanceof String str && EndpointHelper.isReferenceParameter(str) && getCamelContext() != null) {
            return EndpointHelper.resolveReferenceParameter(getCamelContext(), str, Object.class, false);
        }
        return value;
    }
}
