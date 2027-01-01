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

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.PessimisticLockException;
import jakarta.persistence.Query;
import jakarta.persistence.TransactionRequiredException;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.CriteriaSelect;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.EntityType;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.RollbackExchangeException;
import org.apache.camel.support.ObjectHelper;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.AnnotationHelper;
import org.apache.camel.util.CastUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

public class JpaConsumer extends ScheduledBatchPollingConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(JpaConsumer.class);

    private static final String LOCK_TIMEOUT = "jakarta.persistence.lock.timeout";
    // the lock timeout that Hibernate takes as SKIP LOCKED (org.hibernate.Timeouts.SKIP_LOCKED_MILLI): the JPA
    // specification has no such value, OpenJPA rejects it, and EclipseLink takes it as a wait time
    private static final int SKIP_LOCKED = -2;
    private static final String HIBERNATE_SESSION = "org.hibernate.Session";
    private static final Map<String, Object> NOWAIT;
    private final EntityManagerFactory entityManagerFactory;
    private final TransactionStrategy transactionStrategy;
    private EntityManager entityManager;
    private QueryFactory queryFactory;
    private DeleteHandler<Object> deleteHandler;
    private DeleteHandler<Object> preDeleteHandler;
    private String query;
    private String namedQuery;
    private String nativeQuery;
    private LockModeType lockModeType = LockModeType.PESSIMISTIC_WRITE;
    private Map<String, Object> parameters;
    private Class<?> resultClass;
    private boolean transacted;
    private boolean skipLockedEntity;
    private long lockTimeout;
    private Boolean skipLockedSupported;
    private Boolean openJpa;
    private Exception routeException;
    private final AtomicBoolean notEntityWarned = new AtomicBoolean();
    private final Map<Class<?>, EntityValues> entityValues = new HashMap<>();
    // the entities that were skipped as their row has other values, by the type and the id of the entity
    private final Map<Object, Object> changedEntities = new LinkedHashMap<>();
    // the values of the rows of these entities before the next query, by the type and the id of the entity
    private final Map<Object, Object[]> checkedRows = new HashMap<>();

    static {
        NOWAIT = new HashMap<>();
        // an int of millis, like the hint given with lockTimeout
        NOWAIT.put(LOCK_TIMEOUT, 0);
    }

    private static final class DataHolder {
        private Exchange exchange;
        private Object result;
        private EntityManager manager;
        // the values of the entity when the query read it, or null if they are not checked after the lock
        private Object[] values;

        private DataHolder() {
        }
    }

    public JpaConsumer(JpaEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.entityManagerFactory = endpoint.getEntityManagerFactory();
        this.transactionStrategy = endpoint.getTransactionStrategy();
    }

    private void recreateEntityManagerIfNeeded() {
        // Recreate EntityManager in case it is disposed due to transaction rollback
        if (entityManager == null) {
            if (getEndpoint().isSharedEntityManager()) {
                this.entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
            } else {
                this.entityManager = entityManagerFactory.createEntityManager();
            }
            LOG.trace("Recreated EntityManager {} on {}", entityManager, this);
        }
    }

    @Override
    protected int poll() throws Exception {
        // must reset for each poll
        shutdownRunningTask = null;
        pendingExchanges = 0;

        int answer = pollEntities(false);
        if (!changedEntities.isEmpty() && isRunAllowed()) {
            // try once more, as an entity that still matches the query should not wait for the next poll, which may be
            // on another day
            answer += pollEntities(true);
        }
        return answer;
    }

    /**
     * Runs the query and routes the entities in a transaction.
     *
     * @param onlySkipped whether to route only the entities that were skipped as their row had other values
     */
    private int pollEntities(boolean onlySkipped) throws Exception {
        recreateEntityManagerIfNeeded();

        final int[] messagePolled = { 0 };
        try {
            transactionStrategy.executeInTransaction(() -> {
                if (getEndpoint().isJoinTransaction()) {
                    entityManager.joinTransaction();
                }

                readChangedRows();

                Queue<DataHolder> answer = new LinkedList<>();

                Query toExecute = getQueryFactory().createQuery(entityManager);
                configureParameters(toExecute);
                LOG.trace("Created query {}", toExecute);

                List<?> results = toExecute.getResultList();
                LOG.trace("Got result list from query {}", results);
                if (onlySkipped) {
                    results = results.stream().filter(this::isRowRead).toList();
                }

                // okay we have some response from jpa so lets mark the consumer as ready
                forceConsumerAsReady();

                for (Object result : results) {
                    DataHolder holder = new DataHolder();
                    holder.manager = entityManager;
                    holder.result = result;
                    holder.exchange = createExchange(result, entityManager);
                    holder.values = readValues(result, entityManager);
                    answer.add(holder);
                }

                PersistenceException cause = null;
                try {
                    messagePolled[0] = processBatch(CastUtils.cast(answer));
                } catch (PersistenceException e) {
                    cause = e;
                } catch (Exception e) {
                    cause = new PersistenceException(e);
                }

                if (cause != null) {
                    if (!isTransacted()) {
                        LOG.warn(
                                "Error processing last message due: {}. Will commit all previous successful processed message, and ignore this last failure.",
                                cause.getMessage(), cause);
                    } else {
                        // rollback all by throwing exception
                        throw cause;
                    }
                }

                // commit
                LOG.debug("Flushing EntityManager");
                entityManager.flush();
                // must clear after flush
                entityManager.clear();
            });
        } catch (Exception e) {
            // Potentially EntityManager could be in an inconsistent state after transaction rollback,
            // so disposing it to have it recreated in next poll. cf. Java Persistence API 3.3.2 Transaction Rollback
            LOG.debug("Disposing EntityManager {} on {} due to coming transaction rollback", entityManager, this);
            entityManager.close();
            entityManager = null;
            if (e instanceof TransactionRequiredException required && e != routeException) {
                // not for an exception of the route, which says nothing about the EntityManager of this consumer
                throw new PersistenceException(
                        JpaHelper.explainTransactionRequired(getEndpoint(), transactionStrategy, required));
            }
            throw new PersistenceException(e);
        } finally {
            // do not keep the exception, and what it references, until the next poll
            routeException = null;
        }

        return getEndpoint().getCamelContext().getTypeConverter().convertTo(int.class, messagePolled[0]);
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();

        // limit if needed
        if (maxMessagesPerPoll > 0 && total > maxMessagesPerPoll) {
            LOG.debug("Limiting to maximum messages to poll {} as there were {} messages in this poll.",
                    maxMessagesPerPoll, total);
            total = maxMessagesPerPoll;
        }

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            // only loop if we are started (allowed to run)
            DataHolder holder = org.apache.camel.util.ObjectHelper.cast(DataHolder.class, exchanges.poll());
            EntityManager batchEntityManager = holder.manager;
            Exchange exchange = holder.exchange;
            Object result = holder.result;

            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // update pending number of exchanges
            pendingExchanges = total - index - 1;
            // the route may have changed this entity when it processed another one of the batch
            Object[] current = holder.values != null ? readValues(result, batchEntityManager) : null;
            boolean locked = lockEntity(result, batchEntityManager);
            if (locked && current != null) {
                locked = checkLockedEntity(result, holder.values, current, batchEntityManager);
            }
            if (locked) {
                // Run the @PreConsumed callback
                getPreDeleteHandler().deleteObject(batchEntityManager, result, exchange);

                // process the current exchange
                LOG.debug("Processing exchange: {}", exchange);
                try {
                    getProcessor().process(exchange);
                } catch (Exception e) {
                    exchange.setException(e);
                }

                try {
                    if (exchange.getException() != null) {
                        // if we failed then throw exception
                        routeException = exchange.getException();
                        throw routeException;
                    } else if (exchange.isRollbackOnly() || exchange.isRollbackOnlyLast()) {
                        // the route marked the exchange rollback only (there is no exception): the entity is not
                        // consumed, so the next poll consumes it again
                        if (isTransacted()) {
                            // throw to roll back the whole batch
                            // (the exception must be created before the exchange is released)
                            throw new RollbackExchangeException(
                                    "Rollback transaction due to exchange being marked for rollback only", exchange);
                        }
                        // not transacted: a deliberate rollback is not an error, so skip this entity and continue
                        // with the next one in the batch
                        LOG.debug("Exchange marked for rollback only so the entity is not consumed: {}", exchange);
                    } else {
                        // Run the @Consumed callback
                        getDeleteHandler().deleteObject(batchEntityManager, result, exchange);
                    }
                } finally {
                    releaseExchange(exchange, false);
                }
            }
        }

        return total;
    }

    // Properties
    // -------------------------------------------------------------------------
    @Override
    public JpaEndpoint getEndpoint() {
        return (JpaEndpoint) super.getEndpoint();
    }

    public QueryFactory getQueryFactory() {
        if (queryFactory == null) {
            queryFactory = createQueryFactory();
            if (queryFactory == null) {
                throw new IllegalArgumentException(
                        "No queryType property configured on this consumer, nor an entityType configured on the endpoint so cannot consume");
            }
        }
        return queryFactory;
    }

    public void setQueryFactory(QueryFactory queryFactory) {
        this.queryFactory = queryFactory;
    }

    public DeleteHandler<Object> getDeleteHandler() {
        if (deleteHandler == null) {
            deleteHandler = createDeleteHandler();
        }
        return deleteHandler;
    }

    public void setDeleteHandler(DeleteHandler<Object> deleteHandler) {
        this.deleteHandler = deleteHandler;
    }

    public DeleteHandler<Object> getPreDeleteHandler() {
        if (preDeleteHandler == null) {
            preDeleteHandler = createPreDeleteHandler();
        }
        return preDeleteHandler;
    }

    public void setPreDeleteHandler(DeleteHandler<Object> preDeleteHandler) {
        this.preDeleteHandler = preDeleteHandler;
    }

    public void setParameters(Map<String, Object> params) {
        this.parameters = params;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    public String getNamedQuery() {
        return namedQuery;
    }

    public void setNamedQuery(String namedQuery) {
        this.namedQuery = namedQuery;
    }

    public LockModeType getLockModeType() {
        return lockModeType;
    }

    public void setLockModeType(LockModeType lockModeType) {
        this.lockModeType = lockModeType;
    }

    public String getNativeQuery() {
        return nativeQuery;
    }

    public void setNativeQuery(String nativeQuery) {
        this.nativeQuery = nativeQuery;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public Class<?> getResultClass() {
        return resultClass;
    }

    public void setResultClass(Class<?> resultClass) {
        this.resultClass = resultClass;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Sets whether to run in transacted mode or not.
     * <p/>
     * This option is default <tt>false</tt>. When <tt>false</tt> then all the good messages will commit, and the first
     * failed message will rollback. However when <tt>true</tt>, then all messages will rollback, if just one message
     * failed.
     * <p/>
     * A message whose exchange was marked rollback only (for example with <tt>markRollbackOnly()</tt>) is not consumed:
     * when <tt>false</tt> the other messages of the batch are still committed, when <tt>true</tt> all messages will
     * rollback.
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    /**
     * Sets whether to skip an entity that another transaction has locked, instead of waiting for its lock. This allows
     * different instances to process entities at the same time but not processing the same entity.
     * <p/>
     * With Hibernate and a pessimistic lock mode, the entity is locked with <tt>SKIP LOCKED</tt> (where the database
     * supports it): an entity that another transaction holds, or that is no longer in the database, is skipped and the
     * transaction goes on, also on PostgreSQL, where a failed lock aborts the transaction. Otherwise the lock is given
     * the <tt>jakarta.persistence.lock.timeout</tt> hint 0 (NOWAIT, if the JPA provider applies it), and the entity is
     * skipped if the lock fails and the transaction can go on.
     */
    public void setSkipLockedEntity(boolean skipLockedEntity) {
        this.skipLockedEntity = skipLockedEntity;
    }

    public boolean isSkipLockedEntity() {
        return skipLockedEntity;
    }

    /**
     * Sets how long, in millis, to wait for the lock of an entity that another transaction holds. It is given to the
     * JPA provider as the <tt>jakarta.persistence.lock.timeout</tt> hint. The default <tt>0</tt> sets no timeout. Not
     * used with skipLockedEntity. Must not be negative.
     */
    public void setLockTimeout(long lockTimeout) {
        this.lockTimeout = lockTimeout;
    }

    public long getLockTimeout() {
        return lockTimeout;
    }

    // Implementation methods
    // -------------------------------------------------------------------------

    /**
     * A strategy method to lock an object with an exclusive lock so that it can be processed
     *
     * @param  entity        the entity to be locked
     * @param  entityManager entity manager
     * @return               true if the result can be processed: it was locked, or it is not an entity and there is
     *                       nothing to lock
     */
    protected boolean lockEntity(Object entity, EntityManager entityManager) {
        if (!getEndpoint().isConsumeLockEntity()) {
            return true;
        }
        if (!isEntity(entity, entityManager)) {
            // a value that is not an entity (a selected column, or the Object array of a native query) has no lock;
            // a failed lock marks the transaction rollback only on some providers (Hibernate)
            return true;
        }
        try {
            LOG.debug("Acquiring exclusive lock on entity: {}", entity);
            if (isSkipLockedEntity()) {
                if (!lockSkipLocked(entity, entityManager)) {
                    LOG.debug("Skipping entity locked by another transaction, or no longer in the database: {}", entity);
                    return false;
                }
                // after SKIP LOCKED this transaction holds the row lock, and this applies the lock mode, such as
                // PESSIMISTIC_FORCE_INCREMENT; otherwise NOWAIT fails the lock of an entity that another transaction
                // holds
                entityManager.lock(entity, lockModeType, NOWAIT);
            } else if (lockTimeout > 0) {
                // the JPA hint is an int of millis
                int millis = (int) Math.min(lockTimeout, Integer.MAX_VALUE);
                entityManager.lock(entity, lockModeType, Map.of(LOCK_TIMEOUT, millis));
            } else {
                entityManager.lock(entity, lockModeType);
            }
            return true;
        } catch (Exception e) {
            LOG.debug("Failed to achieve lock on entity: {}. Reason: {}", entity, e.getMessage(), e);

            if (e instanceof PessimisticLockException || e instanceof OptimisticLockException) {
                //transaction marked as rollback can't continue gracefully
                throw (PersistenceException) e;
            }
            return false;
        }
    }

    /**
     * Whether the query result is an entity, and not a value such as a selected column or an Object array.
     */
    protected boolean isEntity(Object result, EntityManager entityManager) {
        return findEntityType(result, entityManager) != null;
    }

    /**
     * The entity type of the query result, the one of its class if there is one (and not of a super class), or null if
     * the result is not an entity.
     */
    private static EntityType<?> findEntityType(Object result, EntityManager entityManager) {
        if (result == null) {
            return null;
        }
        EntityType<?> answer = null;
        for (EntityType<?> type : entityManager.getMetamodel().getEntities()) {
            Class<?> javaType = type.getJavaType();
            if (javaType == result.getClass()) {
                return type;
            } else if (answer == null && javaType != null && javaType.isInstance(result)) {
                answer = type;
            }
        }
        return answer;
    }

    /**
     * Locks the entity with SKIP LOCKED, if the JPA provider supports it and the lock mode locks the row: a select of
     * the entity that skips its row if another transaction holds its lock. Unlike a failed lock, a skipped row is no
     * error, so the transaction goes on, also on a database where a failed lock aborts the transaction (PostgreSQL).
     *
     * @return false if the entity is to be skipped: another transaction holds its lock, or it is no longer in the
     *         database. True if it is now locked, or if SKIP LOCKED is not used.
     */
    private boolean lockSkipLocked(Object entity, EntityManager entityManager) {
        LockModeType rowLock = getRowLock();
        if (rowLock == null) {
            return true;
        }
        EntityType<?> type = findEntityType(entity, entityManager);
        if (type == null || !isSkipLockedSupported(entityManager)) {
            return true;
        }
        return !selectSkipLocked(type, entity, entityManager, rowLock).isEmpty();
    }

    /**
     * The lock mode for a query that locks rows, or null if the lock mode locks no row (an optimistic one).
     */
    private LockModeType getRowLock() {
        if (lockModeType == LockModeType.PESSIMISTIC_READ) {
            return LockModeType.PESSIMISTIC_READ;
        } else if (lockModeType == LockModeType.PESSIMISTIC_WRITE
                || lockModeType == LockModeType.PESSIMISTIC_FORCE_INCREMENT) {
            // Hibernate always locks the rows of a query with PESSIMISTIC_FORCE_INCREMENT with NOWAIT
            return LockModeType.PESSIMISTIC_WRITE;
        }
        return null;
    }

    /**
     * The values of the entity to check after it is locked, or null if there is nothing to check.
     */
    private Object[] readValues(Object entity, EntityManager entityManager) {
        if (!getEndpoint().isConsumeLockEntity() || getRowLock() == null) {
            return null;
        }
        if (lockModeType == LockModeType.PESSIMISTIC_FORCE_INCREMENT) {
            // it checks the version, and it updates the row: the database may then set another column each time, such as
            // the time of the last update
            return null;
        }
        EntityType<?> type = findEntityType(entity, entityManager);
        if (type == null) {
            return null;
        }
        if (isOpenJpa(entityManager)) {
            // when another entity of the batch has changes, OpenJPA runs the query that reads the row in memory: it reads
            // and locks the whole table, and does not see the change
            return null;
        }
        EntityValues values = entityValues.computeIfAbsent(type.getJavaType(), key -> new EntityValues(type));
        return values.isEmpty() ? null : values.read(entity, entityManagerFactory.getPersistenceUnitUtil());
    }

    private boolean isOpenJpa(EntityManager entityManager) {
        if (openJpa == null) {
            Object delegate = entityManager.getDelegate();
            if (delegate == null) {
                // not known, so check again the next time
                return false;
            }
            openJpa = delegate.getClass().getName().startsWith("org.apache.openjpa.");
        }
        return openJpa;
    }

    /**
     * Checks that no other transaction has changed the row of the entity after the query read it, and before this
     * transaction locked it. Such an entity may not match the query any more, such as one that another consumer has
     * marked as processed. It is not routed, and the next poll reads it again if it still matches. An entity that
     * always has another value than its row is also skipped the first time, see {@link #readChangedRows()}.
     *
     * @param  queried the values of the entity when the query read it
     * @param  current the values of the entity before it was locked, with the changes of the route
     * @return         true to route the entity, or false if its row has other values
     */
    private boolean checkLockedEntity(Object entity, Object[] queried, Object[] current, EntityManager entityManager) {
        EntityType<?> type = findEntityType(entity, entityManager);
        EntityValues values = entityValues.get(type.getJavaType());
        List<Tuple> rows = selectValues(type, values, entity, entityManager, getRowLock());
        if (rows.isEmpty()) {
            // the row is there, as it is locked, but a query of the entity type does not find it: such as a row that a
            // native query has read, and that a restriction of the entity leaves out
            return true;
        }
        Object[] row = rows.get(0).toArray();
        if (values.isSame(queried, row) || values.isSame(current, row)) {
            return true;
        }

        Object[] checked = checkedRows.get(rowKey(type, entity));
        if (checked != null && values.isSame(checked, row)) {
            // nobody has changed the row since before the query: the entity always has other values than its row, such as
            // one that a @PostLoad method changes, or that a native query reads with a computed column
            return true;
        }

        LOG.debug("Skipping entity that another transaction has changed after the query: {}", entity);
        // with its id from now, as a JPA provider may not know the id of an entity that is detached
        changedEntities.put(rowKey(type, entity), entity);
        if (!values.hasAssociations() && values.isSame(queried, current)) {
            // do not write the old values when the transaction commits, such as when a @PostLoad method has changed the
            // entity. An entity with associations is not detached, as this may also detach entities that are already
            // routed, and lose their changes
            entityManager.detach(entity);
        }
        return false;
    }

    /**
     * Reads the rows of the skipped entities before the query runs again. When such a row is still the same after the
     * lock, then it has not changed, also when the entity has other values.
     */
    private void readChangedRows() {
        checkedRows.clear();
        Map<Object, Object> entities = new LinkedHashMap<>(changedEntities);
        // first, as an error would otherwise come back in each poll
        changedEntities.clear();
        for (Entry<Object, Object> changed : entities.entrySet()) {
            Object entity = changed.getValue();
            EntityType<?> type = findEntityType(entity, entityManager);
            EntityValues values = entityValues.get(type.getJavaType());
            List<Tuple> rows = selectValues(type, values, entity, entityManager, LockModeType.NONE);
            if (!rows.isEmpty()) {
                checkedRows.put(changed.getKey(), rows.get(0).toArray());
            }
        }
    }

    private boolean isRowRead(Object result) {
        EntityType<?> type = findEntityType(result, entityManager);
        return type != null && checkedRows.containsKey(rowKey(type, result));
    }

    private Object rowKey(EntityType<?> type, Object entity) {
        return List.of(type.getJavaType(), entityManagerFactory.getPersistenceUnitUtil().getIdentifier(entity));
    }

    private static <T> List<Tuple> selectValues(
            EntityType<T> type, EntityValues values, Object entity, EntityManager entityManager, LockModeType rowLock) {
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = builder.createTupleQuery();
        Root<T> root = query.from(type);
        query.select(builder.tuple(values.selections(root))).where(builder.equal(root, entity));
        // a query without a lock reads the old values on a database with repeatable reads (MySQL)
        return createQuery(query, entityManager)
                .setLockMode(rowLock)
                .setFlushMode(FlushModeType.COMMIT)
                .getResultList();
    }

    private static <T> TypedQuery<T> createQuery(CriteriaQuery<T> query, EntityManager entityManager) {
        try {
            return entityManager.createQuery((CriteriaSelect<T>) query);
        } catch (AbstractMethodError e) {
            // a provider of Jakarta Persistence 3.1 only has the overload with CriteriaQuery, such as OpenJPA
            return entityManager.createQuery(query);
        }
    }

    private static <T> List<T> selectSkipLocked(
            EntityType<T> type, Object entity, EntityManager entityManager, LockModeType rowLock) {
        CriteriaBuilder builder = entityManager.getCriteriaBuilder();
        CriteriaQuery<T> query = builder.createQuery(type.getJavaType());
        Root<T> root = query.from(type);
        query.select(root).where(builder.equal(root, entity));
        // the CriteriaSelect overload exists in Jakarta Persistence 3.2 and 4.0, the CriteriaQuery one only in 3.2
        return entityManager.createQuery((CriteriaSelect<T>) query)
                .setLockMode(rowLock)
                .setHint(LOCK_TIMEOUT, SKIP_LOCKED)
                // a lock has no side effect: do not flush the changes of the entities routed before
                .setFlushMode(FlushModeType.COMMIT)
                .getResultList();
    }

    /**
     * Whether the JPA provider locks with SKIP LOCKED: Hibernate does, when given the lock timeout -2.
     */
    private boolean isSkipLockedSupported(EntityManager entityManager) {
        Boolean answer = skipLockedSupported;
        if (answer == null) {
            Object delegate;
            try {
                delegate = entityManager.getDelegate();
            } catch (IllegalStateException | PersistenceException e) {
                LOG.debug("Cannot tell whether the JPA provider is Hibernate, locking with NOWAIT: {}", e.getMessage(), e);
                delegate = null;
            }
            if (delegate == null) {
                // not known, such as with a closed EntityManager: lock with NOWAIT this time, and check again the next
                // time, instead of keeping NOWAIT for the life of the consumer
                return false;
            }
            answer = isHibernate(delegate);
            skipLockedSupported = answer;
            LOG.debug("skipLockedEntity locks with {}", answer ? "SKIP LOCKED" : "NOWAIT");
        }
        return answer;
    }

    private static boolean isHibernate(Object delegate) {
        ClassLoader classLoader = delegate.getClass().getClassLoader();
        if (classLoader == null) {
            return false;
        }
        try {
            Class<?> session = Class.forName(HIBERNATE_SESSION, false, classLoader);
            return session.isInstance(delegate);
        } catch (ClassNotFoundException | LinkageError e) {
            // no Hibernate: lock with NOWAIT
            return false;
        }
    }

    protected QueryFactory createQueryFactory() {
        if (query != null) {
            return QueryBuilder.query(query);
        } else if (namedQuery != null) {
            return QueryBuilder.namedQuery(namedQuery);
        } else if (nativeQuery != null) {
            if (resultClass != null) {
                return QueryBuilder.nativeQuery(nativeQuery, resultClass);
            } else {
                return QueryBuilder.nativeQuery(nativeQuery);
            }
        } else {
            Class<?> entityType = getEndpoint().getEntityType();

            if (entityType == null) {
                return null;
            } else {
                // Check if we have a property name on the @Entity annotation
                String name = getEntityName(entityType);
                if (name != null) {
                    return QueryBuilder.query("select x from " + name + " x");
                } else {
                    // Remove package name of the entity to be conform with JPA 1.0 spec
                    return QueryBuilder.query("select x from " + entityType.getSimpleName() + " x");
                }
            }
        }
    }

    protected String getEntityName(Class<?> clazz) {
        Entity entity = clazz.getAnnotation(Entity.class);

        // Check if the property name has been defined for Entity annotation
        if (entity != null && !entity.name().isEmpty()) {
            return entity.name();
        } else {
            return null;
        }
    }

    protected DeleteHandler<Object> createPreDeleteHandler() {
        // Look for @PreConsumed to allow custom callback before the Entity has been consumed
        final Class<?> entityType = getEndpoint().getEntityType();
        if (entityType != null) {
            // Inspect the method(s) annotated with @PreConsumed
            List<Method> methods = AnnotationHelper.findMethodsWithAnnotation(entityType, PreConsumed.class);
            if (methods.size() > 1) {
                throw new IllegalStateException(
                        "Only one method can be annotated with the @PreConsumed annotation but found: " + methods);
            } else if (methods.size() == 1) {
                // Inspect the parameters of the @PreConsumed method
                final Method method = methods.get(0);
                final boolean useExchangeParameter = checkParameters(method);
                return (EntityManager em, Object entityBean, Exchange exchange) -> {
                    // The entityBean could be an Object array
                    if (entityType.isInstance(entityBean)) {
                        if (useExchangeParameter) {
                            ObjectHelper.invokeMethod(method, entityBean, exchange);
                        } else {
                            ObjectHelper.invokeMethod(method, entityBean);
                        }
                    }
                };
            }
        }

        // else do nothing
        return (EntityManager em, Object entityBean, Exchange exchange) -> {
        };
    }

    protected DeleteHandler<Object> createDeleteHandler() {
        // look for @Consumed to allow custom callback when the Entity has been consumed
        final Class<?> entityType = getEndpoint().getEntityType();
        if (entityType != null) {
            List<Method> methods = AnnotationHelper.findMethodsWithAnnotation(entityType, Consumed.class);
            if (methods.size() > 1) {
                throw new IllegalArgumentException(
                        "Only one method can be annotated with the @Consumed annotation but found: " + methods);
            } else if (methods.size() == 1) {
                final Method method = methods.get(0);
                final boolean useExchangeParameter = checkParameters(method);
                return (EntityManager em, Object entityBean, Exchange exchange) -> {
                    if (entityType.isInstance(entityBean)) {
                        if (useExchangeParameter) {
                            ObjectHelper.invokeMethod(method, entityBean, exchange);
                        } else {
                            ObjectHelper.invokeMethod(method, entityBean);
                        }
                    }
                };
            }
        }
        if (getEndpoint().isConsumeDelete()) {
            return (EntityManager em, Object entityBean, Exchange exchange) -> {
                if (entityBean != null && isEntity(entityBean, em)) {
                    em.remove(entityBean);
                } else if (notEntityWarned.compareAndSet(false, true)) {
                    // once per consumer, as each poll delivers the same results again
                    LOG.warn("Cannot auto-delete a query result of type {} that is not an entity (e.g. a selected column,"
                             + " or a native query result without resultClass), so each poll delivers it again. Select the"
                             + " entity (or set resultClass of a nativeQuery), or set consumeDelete=false and make the query"
                             + " exclude the rows already handled.",
                            entityBean != null ? entityBean.getClass().getName() : "null");
                } else {
                    LOG.debug("Cannot auto-delete a query result of type {} that is not an entity",
                            entityBean != null ? entityBean.getClass().getName() : "null");
                }
            };
        }

        return (EntityManager em, Object entityBean, Exchange exchange) -> {
        };

    }

    protected boolean checkParameters(Method method) {
        boolean result = false;
        Class<?>[] receivedParameters = method.getParameterTypes();
        if (receivedParameters.length == 1 && receivedParameters[0].isAssignableFrom(Exchange.class)) {
            result = true;
        }
        if (receivedParameters.length > 0 && !result) {
            throw new IllegalStateException("@PreConsumed annotated method cannot have parameter other than Exchange");
        }
        return result;
    }

    protected void configureParameters(Query query) {
        int maxResults = getEndpoint().getMaximumResults();
        if (maxResults > 0) {
            query.setMaxResults(maxResults);
        }
        // setup the parameter
        if (parameters != null) {
            for (Entry<String, Object> entry : parameters.entrySet()) {
                query.setParameter(entry.getKey(), entry.getValue());
            }
        }
    }

    protected Exchange createExchange(Object result, EntityManager entityManager) {
        Exchange exchange = createExchange(false);
        exchange.getIn().setBody(result);
        exchange.getIn().setHeader(JpaConstants.ENTITY_MANAGER, entityManager);
        return exchange;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (lockTimeout < 0) {
            // there is no hint for a negative value, so the lock would wait for ever
            throw new IllegalArgumentException("lockTimeout must be >= 0, was: " + lockTimeout);
        }

        // need to setup entity manager first
        if (getEndpoint().isSharedEntityManager()) {
            this.entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        } else {
            this.entityManager = entityManagerFactory.createEntityManager();
        }
        LOG.trace("Created EntityManager {} on {}", entityManager, this);
    }

    @Override
    protected void doStop() throws Exception {
        // noop
    }

    @Override
    protected void doShutdown() throws Exception {
        if (entityManager != null) {
            this.entityManager.close();
            LOG.trace("Closed EntityManager {} on {}", entityManager, this);
        }

        super.doShutdown();
    }
}
