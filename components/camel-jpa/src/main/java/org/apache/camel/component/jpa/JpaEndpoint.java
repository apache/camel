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
package org.apache.camel.component.jpa;

import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.InvalidPayloadRuntimeException;
import org.apache.camel.PollingConsumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.springframework.orm.jpa.LocalEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

/**
 * Store and retrieve Java objects from databases using Java Persistence API (JPA).
 */
@UriEndpoint(firstVersion = "1.0.0", scheme = "jpa", title = "JPA", syntax = "jpa:entityType",
             category = { Category.DATABASE }, headersClass = JpaConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, dependsOn = { "query", "namedQuery", "nativeQuery" },
                                   javaTypeOption = "entityType",
                                   description = "One entity of the entityType class per message. A query that selects"
                                                 + " columns gives one row per message: an Object array, or the value of a"
                                                 + " single column; a nativeQuery gives an Object array unless resultClass"
                                                 + " is set"),
           producerIn = @BodyType(value = { Carrier.POJO, Carrier.LIST },
                                  dependsOn = { "query", "namedQuery", "nativeQuery" },
                                  byOption = @BodyType.When(option = "findEntity", value = "true",
                                                            carriers = { Carrier.VALUE, Carrier.TEXT }),
                                  description = "The entity to persist, merge or remove, converted to the entityType class;"
                                                + " a List or an array of entities needs entityType java.util.List (or"
                                                + " java.lang.Object). Text, bytes or a Map fail. With findEntity, the primary"
                                                + " key. With a query the body is not read: the parameters come from the"
                                                + " parameters option or the CamelJpaParameters header"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.LIST },
                                   dependsOn = { "query", "namedQuery", "nativeQuery", "outputTarget" },
                                   byOption = {
                                           @BodyType.When(option = "usePersist", value = "true",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "findEntity", value = "true",
                                                          carriers = { Carrier.POJO, Carrier.NULL },
                                                          javaTypeOption = "entityType") },
                                   description = "The managed entity that merge returns, or a List or array of them;"
                                                 + " usePersist leaves the body as sent. findEntity gives the entity, or"
                                                 + " null when there is none. A query gives the List of its results"
                                                 + " (entities, Object arrays or values), the one result with singleResult,"
                                                 + " or the count of an update or delete as an Integer; with outputTarget the"
                                                 + " result goes to that header (or property:name) and the body is unchanged"))
public class JpaEndpoint extends ScheduledPollEndpoint {

    @UriParam(description = "The EntityManagerFactory to use. If not set, the one of the component is used, and "
                            + "otherwise the endpoint creates one from the persistenceUnit.")
    private EntityManagerFactory entityManagerFactory;
    private TransactionStrategy transactionStrategy;
    private Expression producerExpression;

    @UriPath(description = "The entity class: its fully qualified class name, or an alias from the aliases component "
                           + "option. The consumer polls the entities of this class when no query is set, the producer "
                           + "converts the message body to it, and findEntity finds an entity of this class.")
    private Class<?> entityType;
    @UriParam(defaultValue = "camel", description = "The name of the persistence unit from which the endpoint creates its own "
                                                    + "EntityManagerFactory when neither the endpoint nor the component has one.")
    private String persistenceUnit = "camel";
    @UriParam(defaultValue = "true",
              description = "Whether the EntityManager joins the current transaction (EntityManager.joinTransaction()) "
                            + "before each operation. Turn it off only together with sharedEntityManager=true, for example "
                            + "for a RESOURCE_LOCAL EntityManagerFactory that was not built by Spring: otherwise the "
                            + "EntityManager has no transaction. The component option sets the default of its endpoints.")
    private boolean joinTransaction = true;
    @UriParam(label = "advanced",
              description = "Whether to use a Spring shared EntityManager (SharedEntityManagerCreator), which uses the "
                            + "EntityManager of the current Spring-managed transaction, instead of creating an "
                            + "EntityManager. In most cases set joinTransaction to false with it, as it is not an "
                            + "EXTENDED EntityManager.")
    private boolean sharedEntityManager;
    @UriParam(defaultValue = "-1",
              description = "The maximum number of results that a query retrieves (Query.setMaxResults()), for the "
                            + "consumer and the producer. The default -1 (or 0) sets no limit. In the producer the "
                            + "CamelJpaMaximumResults header overrides it.")
    private int maximumResults = -1;
    @UriParam(label = "producer", defaultValue = "-1",
              description = "The position of the first result that a query of the producer retrieves "
                            + "(Query.setFirstResult()), counting from 0. The default -1 (or 0) starts at the first "
                            + "result. The CamelJpaFirstResult header overrides it.")
    private int firstResult = -1;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer deletes each entity (EntityManager.remove()) after it has routed it "
                            + "successfully. Not used when the entity class has a method annotated with @Consumed, or "
                            + "when a deleteHandler is set.")
    private boolean consumeDelete = true;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer locks each entity (EntityManager.lock() with the lockModeType) before "
                            + "it routes it, and holds the lock until the poll commits.")
    private boolean consumeLockEntity = true;
    @UriParam(label = "consumer",
              description = "The maximum number of entities that the consumer routes per poll; the query still reads "
                            + "all its results (maximumResults limits the query). The default 0 (or a negative value) "
                            + "sets no limit.")
    private int maxMessagesPerPoll;

    @UriParam(description = "The JPQL query to run. The consumer polls with it, and the producer runs it instead of "
                            + "storing the message body. It takes precedence over namedQuery and nativeQuery.")
    private String query;
    @UriParam(description = "The name of a named query to run instead of query, such as one defined with @NamedQuery on "
                            + "an entity class. It takes precedence over nativeQuery. The producer runs an UPDATE or "
                            + "DELETE named query only with useExecuteUpdate=true.")
    private String namedQuery;
    @UriParam(description = "The native SQL query to run instead of query or namedQuery. Each result is an Object array "
                            + "(or the value, with one column), unless resultClass is set.")
    private String nativeQuery;
    @UriParam(label = "consumer", defaultValue = "PESSIMISTIC_WRITE",
              description = "The lock mode with which the consumer locks the entities (see consumeLockEntity).")
    private LockModeType lockModeType = LockModeType.PESSIMISTIC_WRITE;
    @UriParam(label = "advanced", multiValue = true, prefix = "parameters.",
              description = "The parameters of the query: a Map of the names of the named parameters of the query to "
                            + "their values. The producer evaluates a String value as a Simple expression, so a value can "
                            + "come from the message body or headers; the consumer uses the values as they are. With a "
                            + "dynamic poll or pollEnrich, the uri is computed from the message first, so the consumer gets the "
                            + "computed value.")
    @Metadata(supportSimpleExpression = true, simpleExpressionProducerOnly = true)
    private Map<String, Object> parameters;
    @UriParam(description = "The class of the results of a nativeQuery (EntityManager.createNativeQuery(nativeQuery, "
                            + "resultClass)), usually an entity class. Without it, each result is an Object array (or the "
                            + "value, with one column). Only used with nativeQuery, by the consumer and the producer.")
    private Class<?> resultClass;
    @UriParam(label = "consumer",
              description = "Whether the consumer rolls back the whole poll when a message fails or is marked rollback "
                            + "only, so that none of the entities of the poll is consumed. When false (the default), the "
                            + "entities routed successfully are consumed, and the failed entity is not, so a later poll "
                            + "routes it again.")
    private boolean transacted;
    @UriParam(label = "consumer",
              description = "To configure whether to skip an entity that another transaction has locked, instead of "
                            + "waiting for its lock, so that several consumers can share a table. With Hibernate and "
                            + "a pessimistic lockModeType, the consumer locks the entity with SKIP LOCKED, where the "
                            + "database supports it: an entity that another transaction holds, or that is no longer "
                            + "in the database, is skipped, and the poll goes on, also on PostgreSQL. Otherwise the "
                            + "consumer gives the lock the timeout 0 (NOWAIT, if the JPA provider applies it), and a "
                            + "lock that fails is handled as one that times out with lockTimeout.")
    private boolean skipLockedEntity;
    @UriParam(label = "consumer", defaultValue = "0", javaType = "java.time.Duration",
              description = "How long the consumer waits for the lock of an entity (see consumeLockEntity) that "
                            + "another transaction holds. It is given to the JPA provider as the "
                            + "jakarta.persistence.lock.timeout hint, which the provider applies if the database "
                            + "supports it: for example Hibernate on PostgreSQL sets lock_timeout for the lock. The "
                            + "default 0 sets no timeout: the lock waits as long as the database lets it, which on "
                            + "PostgreSQL is until the other transaction ends. On PostgreSQL a lock that times out "
                            + "rolls back the poll: the entities that the poll routed before the locked one are "
                            + "routed again by each poll, for as long as the other transaction holds the lock, so the "
                            + "route must be idempotent. Not used with skipLockedEntity. The value is in millis, and "
                            + "must not be negative.")
    private long lockTimeout;
    @UriParam(label = "consumer",
              description = "A custom DeleteHandler that the consumer calls for each entity it has routed successfully, "
                            + "instead of deleting it (consumeDelete) or calling its @Consumed method.")
    private DeleteHandler<Object> deleteHandler;
    @UriParam(label = "consumer",
              description = "A custom DeleteHandler that the consumer calls for each entity after locking it and before "
                            + "routing it, instead of calling its @PreConsumed method.")
    private DeleteHandler<Object> preDeleteHandler;

    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether the producer flushes the EntityManager (EntityManager.flush()) after each "
                            + "operation: storing or removing entities, running a query or finding an entity.")
    private boolean flushOnSend = true;
    @UriParam(label = "producer",
              description = "Whether the producer stores the entity with EntityManager.persist() instead of "
                            + "EntityManager.merge(). persist() only inserts a new entity, and fails for a detached "
                            + "entity (one that needs an UPDATE). With persist() the body is left as sent; with merge() "
                            + "it is replaced by the managed entity that merge() returns.")
    private boolean usePersist;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer uses the EntityManager in the CamelEntityManager header, such as the "
                            + "one a JPA consumer sets, instead of getting one from the EntityManagerFactory.")
    private boolean usePassedInEntityManager;
    @UriParam(label = "producer",
              description = "Whether the producer removes the entities in the message body (EntityManager.remove()) "
                            + "instead of storing them. An entity that is not managed is merged first.")
    private boolean remove;
    @UriParam(label = "producer",
              description = "Whether the producer runs the query with Query.executeUpdate(), for an UPDATE, DELETE or "
                            + "INSERT statement; the result is the number of updated or deleted entities, as an Integer. "
                            + "When not set, it is used for a query or nativeQuery that starts with INSERT, UPDATE or "
                            + "DELETE; a namedQuery needs it set to true.")
    private Boolean useExecuteUpdate;
    @UriParam(label = "producer",
              description = "Whether the producer finds one entity with EntityManager.find(), using the message body as "
                            + "the primary key and entityType as the entity class, instead of running a query. The result "
                            + "is the entity, or null when there is none.")
    private boolean findEntity;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether a query or findEntity must give exactly one result. A query then gives that result "
                            + "instead of a List (Query.getSingleResult()), and fails with NoResultException when there "
                            + "is none, or NonUniqueResultException when there are several. findEntity fails with "
                            + "NoResultException when no entity is found. Not used with useExecuteUpdate.")
    private boolean singleResult;
    @UriParam(label = "producer",
              description = "The name of the header to put the result of a query or a find in, instead of the body. "
                            + "With the prefix property:, the result goes into the exchange property of that name.")
    private String outputTarget;

    @UriParam(label = "advanced", prefix = "emf.", multiValue = true,
              description = "Properties given to the JPA provider when the endpoint creates its own "
                            + "EntityManagerFactory from the persistenceUnit (Persistence.createEntityManagerFactory()). "
                            + "When not set, the JVM system properties are given.")
    private Map<String, Object> entityManagerProperties;

    public JpaEndpoint() {
    }

    public JpaEndpoint(String uri, JpaComponent component) {
        super(uri, component);
    }

    @Override
    public JpaComponent getComponent() {
        return (JpaComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        validate();
        JpaProducer producer = new JpaProducer(this, getProducerExpression());
        producer.setQuery(getQuery());
        producer.setNamedQuery(getNamedQuery());
        producer.setNativeQuery(getNativeQuery());
        producer.setParameters(getParameters());
        producer.setResultClass(getResultClass());
        producer.setFindEntity(isFindEntity());
        producer.setUseExecuteUpdate(getUseExecuteUpdate());
        return producer;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        validate();
        JpaConsumer consumer = new JpaConsumer(this, processor);
        consumer.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        consumer.setQuery(getQuery());
        consumer.setNamedQuery(getNamedQuery());
        consumer.setNativeQuery(getNativeQuery());
        consumer.setLockModeType(getLockModeType());
        consumer.setParameters(getParameters());
        consumer.setResultClass(getResultClass());
        consumer.setTransacted(isTransacted());
        consumer.setSkipLockedEntity(isSkipLockedEntity());
        consumer.setLockTimeout(getLockTimeout());
        consumer.setDeleteHandler(getDeleteHandler());
        consumer.setPreDeleteHandler(getPreDeleteHandler());
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public PollingConsumer createPollingConsumer() throws Exception {
        JpaPollingConsumer consumer = new JpaPollingConsumer(this);
        consumer.setQuery(getQuery());
        consumer.setNamedQuery(getNamedQuery());
        consumer.setNativeQuery(getNativeQuery());
        consumer.setLockModeType(getLockModeType());
        consumer.setParameters(getParameters());
        consumer.setResultClass(getResultClass());
        return consumer;
    }

    @Override
    public void configureProperties(Map<String, Object> options) {
        Map<String, Object> emProperties = PropertiesHelper.extractProperties(options, "emf.");
        if (!emProperties.isEmpty()) {
            setEntityManagerProperties(emProperties);
        }
        super.configureProperties(options);
    }

    @Override
    protected String createEndpointUri() {
        return "jpa" + (entityType != null ? "://" + entityType.getName() : "");
    }

    // Properties
    // -------------------------------------------------------------------------
    public Expression getProducerExpression() {
        if (producerExpression == null) {
            producerExpression = createProducerExpression();
        }
        return producerExpression;
    }

    public void setProducerExpression(Expression producerExpression) {
        this.producerExpression = producerExpression;
    }

    public int getMaximumResults() {
        return maximumResults;
    }

    /**
     * The maximum number of results that a query retrieves (Query.setMaxResults()), for the consumer and the producer.
     * The default -1 (or 0) sets no limit. In the producer the CamelJpaMaximumResults header overrides it.
     */
    public void setMaximumResults(int maximumResults) {
        this.maximumResults = maximumResults;
    }

    public int getFirstResult() {
        return firstResult;
    }

    /**
     * The position of the first result that a query of the producer retrieves (Query.setFirstResult()), counting from
     * 0. The default -1 (or 0) starts at the first result. The CamelJpaFirstResult header overrides it.
     */
    public void setFirstResult(int firstResult) {
        this.firstResult = firstResult;
    }

    public Class<?> getEntityType() {
        return entityType;
    }

    /**
     * The entity class: its fully qualified class name, or an alias from the aliases component option. The consumer
     * polls the entities of this class when no query is set, the producer converts the message body to it, and
     * findEntity finds an entity of this class.
     */
    public void setEntityType(Class<?> entityType) {
        this.entityType = entityType;
    }

    public EntityManagerFactory getEntityManagerFactory() {
        if (entityManagerFactory == null) {
            entityManagerFactory = createEntityManagerFactory();
        }
        return entityManagerFactory;
    }

    /**
     * The EntityManagerFactory to use. If not set, the one of the component is used, and otherwise the endpoint creates
     * one from the persistenceUnit.
     */
    public void setEntityManagerFactory(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    public TransactionStrategy getTransactionStrategy() {
        if (transactionStrategy == null) {
            transactionStrategy = createTransactionStrategy();
        }
        return transactionStrategy;
    }

    public void setTransactionStrategy(TransactionStrategy transactionStrategy) {
        this.transactionStrategy = transactionStrategy;
    }

    public Map<String, Object> getEntityManagerProperties() {
        if (entityManagerProperties == null) {
            entityManagerProperties = CastUtils.cast(System.getProperties());
        }
        return entityManagerProperties;
    }

    /**
     * Properties given to the JPA provider when the endpoint creates its own EntityManagerFactory from the
     * persistenceUnit (Persistence.createEntityManagerFactory()). When not set, the JVM system properties are given.
     */
    public void setEntityManagerProperties(Map<String, Object> entityManagerProperties) {
        this.entityManagerProperties = entityManagerProperties;
    }

    public String getPersistenceUnit() {
        return persistenceUnit;
    }

    /**
     * The name of the persistence unit from which the endpoint creates its own EntityManagerFactory when neither the
     * endpoint nor the component has one.
     */
    public void setPersistenceUnit(String persistenceUnit) {
        this.persistenceUnit = persistenceUnit;
    }

    public boolean isConsumeDelete() {
        return consumeDelete;
    }

    /**
     * Whether the consumer deletes each entity (EntityManager.remove()) after it has routed it successfully. Not used
     * when the entity class has a method annotated with &#64;Consumed, or when a deleteHandler is set.
     */
    public void setConsumeDelete(boolean consumeDelete) {
        this.consumeDelete = consumeDelete;
    }

    public boolean isConsumeLockEntity() {
        return consumeLockEntity;
    }

    /**
     * Whether the consumer locks each entity (EntityManager.lock() with the lockModeType) before it routes it, and
     * holds the lock until the poll commits.
     */
    public void setConsumeLockEntity(boolean consumeLockEntity) {
        this.consumeLockEntity = consumeLockEntity;
    }

    public boolean isFlushOnSend() {
        return flushOnSend;
    }

    /**
     * Whether the producer flushes the EntityManager (EntityManager.flush()) after each operation: storing or removing
     * entities, running a query or finding an entity.
     */
    public void setFlushOnSend(boolean flushOnSend) {
        this.flushOnSend = flushOnSend;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of entities that the consumer routes per poll; the query still reads all its results
     * (maximumResults limits the query). The default 0 (or a negative value) sets no limit.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isUsePersist() {
        return usePersist;
    }

    /**
     * Whether the producer stores the entity with EntityManager.persist() instead of EntityManager.merge(). persist()
     * only inserts a new entity, and fails for a detached entity (one that needs an UPDATE). With persist() the body is
     * left as sent; with merge() it is replaced by the managed entity that merge() returns.
     */
    public void setUsePersist(boolean usePersist) {
        this.usePersist = usePersist;
    }

    public boolean isRemove() {
        return remove;
    }

    /**
     * Whether the producer removes the entities in the message body (EntityManager.remove()) instead of storing them.
     * An entity that is not managed is merged first.
     */
    public void setRemove(boolean isRemove) {
        this.remove = isRemove;
    }

    public boolean isJoinTransaction() {
        return joinTransaction;
    }

    /**
     * Whether the EntityManager joins the current transaction (EntityManager.joinTransaction()) before each operation.
     * Turn it off only together with sharedEntityManager=true, for example for a RESOURCE_LOCAL EntityManagerFactory
     * that was not built by Spring: otherwise the EntityManager has no transaction. The component option sets the
     * default of its endpoints.
     */
    public void setJoinTransaction(boolean joinTransaction) {
        this.joinTransaction = joinTransaction;
    }

    public boolean isUsePassedInEntityManager() {
        return this.usePassedInEntityManager;
    }

    /**
     * Whether the producer uses the EntityManager in the CamelEntityManager header, such as the one a JPA consumer
     * sets, instead of getting one from the EntityManagerFactory.
     */
    public void setUsePassedInEntityManager(boolean usePassedIn) {
        this.usePassedInEntityManager = usePassedIn;
    }

    public boolean isSharedEntityManager() {
        return sharedEntityManager;
    }

    /**
     * Whether to use a Spring shared EntityManager (SharedEntityManagerCreator), which uses the EntityManager of the
     * current Spring-managed transaction, instead of creating an EntityManager. In most cases set joinTransaction to
     * false with it, as it is not an EXTENDED EntityManager.
     */
    public void setSharedEntityManager(boolean sharedEntityManager) {
        this.sharedEntityManager = sharedEntityManager;
    }

    public String getQuery() {
        return query;
    }

    /**
     * The JPQL query to run. The consumer polls with it, and the producer runs it instead of storing the message body.
     * It takes precedence over namedQuery and nativeQuery.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public String getNamedQuery() {
        return namedQuery;
    }

    /**
     * The name of a named query to run instead of query, such as one defined with &#64;NamedQuery on an entity class.
     * It takes precedence over nativeQuery. The producer runs an UPDATE or DELETE named query only with
     * useExecuteUpdate=true.
     */
    public void setNamedQuery(String namedQuery) {
        this.namedQuery = namedQuery;
    }

    public String getNativeQuery() {
        return nativeQuery;
    }

    /**
     * The native SQL query to run instead of query or namedQuery. Each result is an Object array (or the value, with
     * one column), unless resultClass is set.
     */
    public void setNativeQuery(String nativeQuery) {
        this.nativeQuery = nativeQuery;
    }

    public LockModeType getLockModeType() {
        return lockModeType;
    }

    /**
     * The lock mode with which the consumer locks the entities (see consumeLockEntity).
     */
    public void setLockModeType(LockModeType lockModeType) {
        this.lockModeType = lockModeType;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * The parameters of the query: a Map of the names of the named parameters of the query to their values. The
     * producer evaluates a String value as a Simple expression, so a value can come from the message body or headers;
     * the consumer uses the values as they are. With a dynamic poll or pollEnrich, the uri is computed from the message
     * first, so the consumer gets the computed value.
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public Class<?> getResultClass() {
        return resultClass;
    }

    /**
     * The class of the results of a nativeQuery (EntityManager.createNativeQuery(nativeQuery, resultClass)), usually an
     * entity class. Without it, each result is an Object array (or the value, with one column). Only used with
     * nativeQuery, by the consumer and the producer.
     */
    public void setResultClass(Class<?> resultClass) {
        this.resultClass = resultClass;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Whether the consumer rolls back the whole poll when a message fails or is marked rollback only, so that none of
     * the entities of the poll is consumed. When false (the default), the entities routed successfully are consumed,
     * and the failed entity is not, so a later poll routes it again.
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    public boolean isSkipLockedEntity() {
        return skipLockedEntity;
    }

    /**
     * To configure whether to skip an entity that another transaction has locked, instead of waiting for its lock, so
     * that several consumers can share a table. With Hibernate and a pessimistic lockModeType, the consumer locks the
     * entity with SKIP LOCKED, where the database supports it: an entity that another transaction holds, or that is no
     * longer in the database, is skipped, and the poll goes on, also on PostgreSQL. Otherwise the consumer gives the
     * lock the timeout 0 (NOWAIT, if the JPA provider applies it), and a lock that fails is handled as one that times
     * out with lockTimeout.
     */
    public void setSkipLockedEntity(boolean skipLockedEntity) {
        this.skipLockedEntity = skipLockedEntity;
    }

    public long getLockTimeout() {
        return lockTimeout;
    }

    /**
     * How long the consumer waits for the lock of an entity (see consumeLockEntity) that another transaction holds. It
     * is given to the JPA provider as the jakarta.persistence.lock.timeout hint, which the provider applies if the
     * database supports it: for example Hibernate on PostgreSQL sets lock_timeout for the lock. The default 0 sets no
     * timeout: the lock waits as long as the database lets it, which on PostgreSQL is until the other transaction ends.
     * On PostgreSQL a lock that times out rolls back the poll: the entities that the poll routed before the locked one
     * are routed again by each poll, for as long as the other transaction holds the lock, so the route must be
     * idempotent. Not used with skipLockedEntity. The value is in millis, and must not be negative.
     */
    public void setLockTimeout(long lockTimeout) {
        this.lockTimeout = lockTimeout;
    }

    public DeleteHandler<Object> getDeleteHandler() {
        return deleteHandler;
    }

    /**
     * A custom DeleteHandler that the consumer calls for each entity it has routed successfully, instead of deleting it
     * (consumeDelete) or calling its &#64;Consumed method.
     */
    public void setDeleteHandler(DeleteHandler<Object> deleteHandler) {
        this.deleteHandler = deleteHandler;
    }

    public DeleteHandler<Object> getPreDeleteHandler() {
        return preDeleteHandler;
    }

    /**
     * A custom DeleteHandler that the consumer calls for each entity after locking it and before routing it, instead of
     * calling its &#64;PreConsumed method.
     */
    public void setPreDeleteHandler(DeleteHandler<Object> preDeleteHandler) {
        this.preDeleteHandler = preDeleteHandler;
    }

    public Boolean getUseExecuteUpdate() {
        return useExecuteUpdate;
    }

    /**
     * Whether the producer runs the query with Query.executeUpdate(), for an UPDATE, DELETE or INSERT statement; the
     * result is the number of updated or deleted entities, as an Integer. When not set, it is used for a query or
     * nativeQuery that starts with INSERT, UPDATE or DELETE; a namedQuery needs it set to true.
     */
    public void setUseExecuteUpdate(Boolean useExecuteUpdate) {
        this.useExecuteUpdate = useExecuteUpdate;
    }

    public boolean isFindEntity() {
        return findEntity;
    }

    /**
     * Whether the producer finds one entity with EntityManager.find(), using the message body as the primary key and
     * entityType as the entity class, instead of running a query. The result is the entity, or null when there is none.
     */
    public void setFindEntity(boolean findEntity) {
        this.findEntity = findEntity;
    }

    public boolean isSingleResult() {
        return singleResult;
    }

    /**
     * Whether a query or findEntity must give exactly one result. A query then gives that result instead of a List
     * (Query.getSingleResult()), and fails with NoResultException when there is none, or NonUniqueResultException when
     * there are several. findEntity fails with NoResultException when no entity is found. Not used with
     * useExecuteUpdate.
     */
    public void setSingleResult(boolean singleResult) {
        this.singleResult = singleResult;
    }

    public String getOutputTarget() {
        return outputTarget;
    }

    /**
     * The name of the header to put the result of a query or a find in, instead of the body. With the prefix property:,
     * the result goes into the exchange property of that name.
     */
    public void setOutputTarget(String outputTarget) {
        this.outputTarget = outputTarget;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    protected void validate() {
        ObjectHelper.notNull(getEntityManagerFactory(), "entityManagerFactory");
    }

    protected EntityManagerFactory createEntityManagerFactory() {
        LocalEntityManagerFactoryBean emfBean = new LocalEntityManagerFactoryBean();
        emfBean.setPersistenceUnitName(persistenceUnit);
        emfBean.setJpaPropertyMap(getEntityManagerProperties());
        emfBean.afterPropertiesSet();
        return emfBean.getObject();
    }

    /**
     * @deprecated use {@link #getEntityManagerFactory()} to get hold of factory and create an entity manager using the
     *             factory.
     */
    @Deprecated
    protected EntityManager createEntityManager() {
        if (sharedEntityManager) {
            return SharedEntityManagerCreator.createSharedEntityManager(getEntityManagerFactory());
        } else {
            return getEntityManagerFactory().createEntityManager();
        }
    }

    protected TransactionStrategy createTransactionStrategy() {
        // the registry is only looked up when autowiring is enabled, as for the autowired endpoint options
        boolean autowired = isAutowiredEnabled() && getComponent() != null && getComponent().isAutowiredEnabled();
        return JpaHelper.resolveTransactionStrategy(getCamelContext(), getEntityManagerFactory(), autowired);
    }

    protected Expression createProducerExpression() {
        return new ExpressionAdapter() {
            @Override
            public Object evaluate(Exchange exchange) {
                Object answer;

                // must have a body
                try {
                    if (getEntityType() == null) {
                        answer = exchange.getIn().getMandatoryBody();
                    } else {
                        answer = exchange.getIn().getMandatoryBody(getEntityType());
                    }
                } catch (InvalidPayloadException e) {
                    throw new InvalidPayloadRuntimeException(exchange, getEntityType(), e.getCause());
                }
                // is never null
                return answer;
            }
        };
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (entityManagerFactory == null && getComponent() != null) {
            entityManagerFactory = getComponent().getEntityManagerFactory();
        }
        if (transactionStrategy == null && getComponent() != null) {
            transactionStrategy = getComponent().getTransactionStrategy();
        }
    }
}
