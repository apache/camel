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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.NoResultException;
import jakarta.persistence.Query;

import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Message;
import org.apache.camel.spi.Language;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.ExchangeHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.jpa.JpaHelper.getTargetEntityManager;

public class JpaProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(JpaProducer.class);

    /* prefix for marking property in outputTarget */
    private static final String PROPERTY_PREFIX = "property:";

    private Language simple;

    private final EntityManagerFactory entityManagerFactory;
    private final TransactionStrategy transactionStrategy;
    private final Expression expression;
    private String query;
    private String namedQuery;
    private String nativeQuery;
    private boolean findEntity;
    private Map<String, Object> parameters;
    private Class<?> resultClass;
    private QueryFactory queryFactory;
    private Boolean useExecuteUpdate;

    public JpaProducer(JpaEndpoint endpoint, Expression expression) {
        super(endpoint);
        this.expression = expression;
        this.entityManagerFactory = endpoint.getEntityManagerFactory();
        this.transactionStrategy = endpoint.getTransactionStrategy();
    }

    @Override
    public JpaEndpoint getEndpoint() {
        return (JpaEndpoint) super.getEndpoint();
    }

    public QueryFactory getQueryFactory() {
        if (queryFactory == null) {
            if (query != null) {
                queryFactory = QueryBuilder.query(query);
            } else if (namedQuery != null) {
                queryFactory = QueryBuilder.namedQuery(namedQuery);
            } else if (nativeQuery != null) {
                if (resultClass != null) {
                    queryFactory = QueryBuilder.nativeQuery(nativeQuery, resultClass);
                } else {
                    queryFactory = QueryBuilder.nativeQuery(nativeQuery);
                }
            }
        }
        return queryFactory;
    }

    public void setQueryFactory(QueryFactory queryFactory) {
        this.queryFactory = queryFactory;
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

    public boolean isFindEntity() {
        return findEntity;
    }

    public void setFindEntity(boolean findEntity) {
        this.findEntity = findEntity;
    }

    public Class<?> getResultClass() {
        return resultClass;
    }

    public void setResultClass(Class<?> resultClass) {
        this.resultClass = resultClass;
    }

    public void setUseExecuteUpdate(Boolean executeUpdate) {
        this.useExecuteUpdate = executeUpdate;
    }

    public boolean isUseExecuteUpdate() {
        if (useExecuteUpdate == null) {
            if (query != null) {
                useExecuteUpdate = isUpdateQuery(query);
            } else if (nativeQuery != null) {
                useExecuteUpdate = isUpdateQuery(nativeQuery);
            } else {
                useExecuteUpdate = false;
            }
        }
        return useExecuteUpdate;
    }

    private static boolean isUpdateQuery(String queryText) {
        String trimmed = queryText.stripLeading();
        return trimmed.regionMatches(true, 0, "insert", 0, 6)
                || trimmed.regionMatches(true, 0, "update", 0, 6)
                || trimmed.regionMatches(true, 0, "delete", 0, 6);
    }

    @Override
    public void process(final Exchange exchange) {
        // resolve the entity manager before evaluating the expression
        final EntityManager entityManager = getTargetEntityManager(exchange, entityManagerFactory,
                getEndpoint().isUsePassedInEntityManager(), getEndpoint().isSharedEntityManager(), true);

        try {
            if (findEntity) {
                processFind(exchange, entityManager);
            } else if (getQueryFactory() != null) {
                processQuery(exchange, entityManager);
            } else {
                processEntity(exchange, entityManager);
            }
        } catch (RuntimeException e) {
            closeEntityManagerOnFailure(exchange, entityManager);
            throw e;
        }
    }

    /**
     * After a failure, the EntityManager may hold a broken JDBC connection (Hibernate keeps it when the rollback
     * fails), and its persistence context is undefined after the rollback (Jakarta Persistence, Transaction Rollback).
     * Closes it, as JpaConsumer does, so that a redelivery of the exchange gets a new one from
     * {@link JpaHelper#getTargetEntityManager}. Only the EntityManager that camel-jpa created for the exchange is
     * closed: not one passed in the {@link JpaConstants#ENTITY_MANAGER} header, nor Spring's shared EntityManager. One
     * that joined an outer transaction (transacted route) is closed when that transaction completes.
     */
    private static void closeEntityManagerOnFailure(Exchange exchange, EntityManager entityManager) {
        Map<?, ?> entityManagers = exchange.getProperty(JpaConstants.ENTITY_MANAGER, Map.class);
        if (entityManagers != null && entityManagers.containsValue(entityManager)) {
            LOG.debug("Closing EntityManager {} after a failure, so that a redelivery uses a new one", entityManager);
            try {
                entityManager.close();
            } catch (RuntimeException e) {
                LOG.debug("Error closing EntityManager {} after a failure. This exception is ignored.", entityManager, e);
            }
        }
    }

    protected void processQuery(Exchange exchange, EntityManager entityManager) {
        // read what depends only on the message before the transaction, so that a failure does not mark an outer
        // transaction (transacted route) as rollback only. A failure to create or configure the query does, as the
        // query must be created in the transaction.
        final Map<String, ?> queryParameters = resolveParameters(exchange);
        final int maxResults = exchange.getIn().getHeader(
                JpaConstants.JPA_MAXIMUM_RESULTS,
                getEndpoint().getMaximumResults(),
                Integer.class);
        final int firstResult = exchange.getIn().getHeader(
                JpaConstants.JPA_FIRST_RESULT,
                getEndpoint().getFirstResult(),
                Integer.class);

        JpaHelper.executeInTransaction(getEndpoint(), transactionStrategy,
                new QueryProcessor(entityManager, queryParameters, maxResults, firstResult, exchange));
    }

    @SuppressWarnings("unchecked")
    private Map<String, ?> resolveParameters(Exchange exchange) {
        if (parameters == null) {
            return exchange.getIn().getHeader(JpaConstants.JPA_PARAMETERS_HEADER, Map.class);
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        parameters.forEach((key, value) -> {
            Object resolvedValue = value;
            if (value instanceof String str) {
                resolvedValue = simple.createExpression(str).evaluate(exchange, Object.class);
            }
            answer.put(key, resolvedValue);
        });
        return answer;
    }

    protected void processFind(Exchange exchange, EntityManager entityManager) {
        final Object key = exchange.getMessage().getBody();

        if (key != null) {
            JpaHelper.executeInTransaction(getEndpoint(), transactionStrategy, new FindProcessor(entityManager, key, exchange));
        }
    }

    protected void processEntity(Exchange exchange, EntityManager entityManager) {
        final Object values = expression.evaluate(exchange, Object.class);

        if (values != null) {
            JpaHelper.executeInTransaction(getEndpoint(), transactionStrategy,
                    new EntityProcessor(entityManager, values, exchange));
        }
    }

    private static void putAnswer(final Exchange exchange, final Object answer, final String outputTarget) {
        if (outputTarget == null || outputTarget.isBlank()) {
            getTargetMessage(exchange).setBody(answer);
        } else if (outputTarget.startsWith(PROPERTY_PREFIX)) {
            exchange.setProperty(outputTarget.substring(PROPERTY_PREFIX.length()), answer);
        } else {
            getTargetMessage(exchange).setHeader(outputTarget, answer);
        }
    }

    private static Message getTargetMessage(Exchange exchange) {
        final Message target;
        if (ExchangeHelper.isOutCapable(exchange)) {
            target = exchange.getMessage();
            // preserve headers
            target.getHeaders().putAll(exchange.getIn().getHeaders());
        } else {
            target = exchange.getIn();
        }
        return target;
    }

    @Override
    protected void doBuild() throws Exception {
        simple = getEndpoint().getCamelContext().resolveLanguage("simple");
    }

    private class EntityProcessor implements Runnable {
        private final EntityManager entityManager;
        private final Object values;
        private final Exchange exchange;

        public EntityProcessor(EntityManager entityManager, Object values, Exchange exchange) {
            this.entityManager = entityManager;
            this.values = values;
            this.exchange = exchange;
        }

        @Override
        public void run() {
            if (getEndpoint().isJoinTransaction()) {
                entityManager.joinTransaction();
            }

            if (values.getClass().isArray()) {
                processArray();
            } else if (values instanceof Collection) {
                processCollection();
            } else {
                processOther();
            }

            if (getEndpoint().isFlushOnSend()) {
                entityManager.flush();
            }
        }

        private void processOther() {
            Object managedEntity;
            if (!getEndpoint().isRemove()) {
                managedEntity = save(values);
            } else {
                managedEntity = remove(values);
            }
            if (!getEndpoint().isUsePersist()) {
                exchange.getIn().setBody(managedEntity);
            }
        }

        private void processCollection() {
            Collection<?> collection = (Collection<?>) values;
            // need to create a list to store returned values as they can be updated
            // by JPA such as setting auto assigned ids
            Collection<Object> managedCollection = new ArrayList<>(collection.size());
            Object managedEntity;
            for (Object entity : collection) {
                if (!getEndpoint().isRemove()) {
                    managedEntity = save(entity);
                } else {
                    managedEntity = remove(entity);
                }
                managedCollection.add(managedEntity);
            }
            if (!getEndpoint().isUsePersist()) {
                exchange.getIn().setBody(managedCollection);
            }
        }

        private void processArray() {
            Object[] array = (Object[]) values;
            // need to create an array to store returned values as they can be updated
            // by JPA such as setting auto assigned ids
            Object[] managedArray = new Object[array.length];
            Object managedEntity;
            for (int i = 0; i < array.length; i++) {
                Object element = array[i];
                if (!getEndpoint().isRemove()) {
                    managedEntity = save(element);
                } else {
                    managedEntity = remove(element);
                }
                managedArray[i] = managedEntity;
            }
            if (!getEndpoint().isUsePersist()) {
                // and copy back to original array
                System.arraycopy(managedArray, 0, array, 0, array.length);
                exchange.getIn().setBody(array);
            }
        }

        /**
         * Save the given entity and return the managed entity
         *
         * @return the managed entity
         */
        private Object save(final Object entity) {
            LOG.debug("save: {}", entity);
            if (getEndpoint().isUsePersist()) {
                entityManager.persist(entity);
                return entity;
            } else {
                return entityManager.merge(entity);
            }
        }

        /**
         * Remove the given entity and return the managed entity
         *
         * @return the managed entity
         */
        private Object remove(final Object entity) {
            LOG.debug("remove: {}", entity);

            Object managedEntity;

            // First check if entity is attached to the persistence context
            if (entityManager.contains(entity)) {
                managedEntity = entity;
            } else {
                // If not, merge entity state into context before removing it
                managedEntity = entityManager.merge(entity);
            }

            entityManager.remove(managedEntity);
            return managedEntity;
        }
    }

    private class QueryProcessor implements Runnable {
        private final EntityManager entityManager;
        private final Map<String, ?> queryParameters;
        private final int maxResults;
        private final int firstResult;
        private final Exchange exchange;

        public QueryProcessor(EntityManager entityManager, Map<String, ?> queryParameters, int maxResults, int firstResult,
                              Exchange exchange) {
            this.entityManager = entityManager;
            this.queryParameters = queryParameters;
            this.maxResults = maxResults;
            this.firstResult = firstResult;
            this.exchange = exchange;
        }

        @Override
        public void run() {
            if (JpaProducer.this.getEndpoint().isJoinTransaction()) {
                entityManager.joinTransaction();
            }

            // create the query in the transaction: a query of Spring's shared EntityManager stays bound to the
            // EntityManager that was current when the query was created, which has no transaction if none was active then
            final Query innerQuery = getQueryFactory().createQuery(entityManager);
            if (maxResults > 0) {
                innerQuery.setMaxResults(maxResults);
            }
            if (firstResult > 0) {
                innerQuery.setFirstResult(firstResult);
            }
            if (queryParameters != null) {
                queryParameters.forEach(innerQuery::setParameter);
            }

            final Object answer;
            if (JpaProducer.this.isUseExecuteUpdate()) {
                answer = innerQuery.executeUpdate();
            } else if (JpaProducer.this.getEndpoint().isSingleResult()) {
                answer = innerQuery.getSingleResult();
            } else {
                answer = innerQuery.getResultList();
            }

            putAnswer(exchange, answer, JpaProducer.this.getEndpoint().getOutputTarget());

            if (JpaProducer.this.getEndpoint().isFlushOnSend()) {
                entityManager.flush();
            }
        }
    }

    private class FindProcessor implements Runnable {
        private final EntityManager entityManager;
        private final Object key;
        private final Exchange exchange;

        public FindProcessor(EntityManager entityManager, Object key, Exchange exchange) {
            this.entityManager = entityManager;
            this.key = key;
            this.exchange = exchange;
        }

        @Override
        public void run() {
            if (JpaProducer.this.getEndpoint().isJoinTransaction()) {
                entityManager.joinTransaction();
            }

            Object answer = entityManager.find(JpaProducer.this.getEndpoint().getEntityType(), key);
            LOG.debug("Find: {} -> {}", key, answer);

            if (JpaProducer.this.getEndpoint().isSingleResult() && answer == null) {
                throw new NoResultException(
                        String.format(
                                "No results for key %s and singleResult requested",
                                key));
            }

            putAnswer(exchange, answer, JpaProducer.this.getEndpoint().getOutputTarget());

            if (JpaProducer.this.getEndpoint().isFlushOnSend()) {
                entityManager.flush();
            }
        }
    }
}
