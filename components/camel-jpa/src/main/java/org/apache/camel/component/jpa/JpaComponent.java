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

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import jakarta.persistence.EntityManagerFactory;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A JPA Component
 */
@Component("jpa")
public class JpaComponent extends HealthCheckComponent {

    private static final Logger LOG = LoggerFactory.getLogger(JpaComponent.class);

    private ExecutorService pollingConsumerExecutorService;

    @Metadata(autowired = true,
              description = "The EntityManagerFactory that the endpoints use. If not set, each endpoint creates its own "
                            + "EntityManagerFactory from its persistenceUnit, so configuring one is strongly recommended.")
    private EntityManagerFactory entityManagerFactory;
    @Metadata(autowired = true,
              description = "The TransactionStrategy that runs the operations in a transaction. If not set, the single "
                            + "TransactionStrategy in the registry is used (when autowiring is enabled), otherwise a "
                            + "Spring based DefaultTransactionStrategy.")
    private TransactionStrategy transactionStrategy;
    @Metadata(defaultValue = "true",
              description = "Whether the EntityManager joins the current transaction (EntityManager.joinTransaction()) "
                            + "before each operation. Turn it off only together with sharedEntityManager=true, for example "
                            + "for a RESOURCE_LOCAL EntityManagerFactory that was not built by Spring: otherwise the "
                            + "EntityManager has no transaction. This sets the default of all endpoints.")
    private boolean joinTransaction = true;
    @Metadata(description = "Whether to use a Spring shared EntityManager (SharedEntityManagerCreator), which uses the "
                            + "EntityManager of the current Spring-managed transaction, instead of creating an "
                            + "EntityManager. In most cases set joinTransaction to false with it, as it is not an "
                            + "EXTENDED EntityManager.")
    private boolean sharedEntityManager;
    @Metadata(description = "Maps an alias to a JPA entity class. The alias can then be used in the endpoint URI "
                            + "(instead of the fully qualified class name).")
    private Map<String, Class<?>> aliases = new HashMap<>();

    public JpaComponent() {
        // default constructor
    }

    // Properties
    //-------------------------------------------------------------------------
    public EntityManagerFactory getEntityManagerFactory() {
        return entityManagerFactory;
    }

    /**
     * The EntityManagerFactory that the endpoints use. If not set, each endpoint creates its own EntityManagerFactory
     * from its persistenceUnit, so configuring one is strongly recommended.
     */
    public void setEntityManagerFactory(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    public TransactionStrategy getTransactionStrategy() {
        return transactionStrategy;
    }

    /**
     * The TransactionStrategy that runs the operations in a transaction. If not set, the single TransactionStrategy in
     * the registry is used (when autowiring is enabled), otherwise a Spring based DefaultTransactionStrategy.
     */
    public void setTransactionStrategy(TransactionStrategy transactionStrategy) {
        this.transactionStrategy = transactionStrategy;
    }

    public boolean isJoinTransaction() {
        return joinTransaction;
    }

    /**
     * Whether the EntityManager joins the current transaction (EntityManager.joinTransaction()) before each operation.
     * Turn it off only together with sharedEntityManager=true, for example for a RESOURCE_LOCAL EntityManagerFactory
     * that was not built by Spring: otherwise the EntityManager has no transaction. This sets the default of all
     * endpoints.
     */
    public void setJoinTransaction(boolean joinTransaction) {
        this.joinTransaction = joinTransaction;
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

    public void addAlias(String alias, Class<?> clazz) {
        this.aliases.put(alias, clazz);
    }

    /**
     * Maps an alias to a JPA entity class. The alias can then be used in the endpoint URI (instead of the fully
     * qualified class name).
     */
    public void setAliases(Map<String, Class<?>> aliases) {
        this.aliases = aliases;
    }

    public Map<String, Class<?>> getAliases() {
        return aliases;
    }

    ExecutorService getOrCreatePollingConsumerExecutorService() {
        lock.lock();
        try {
            if (pollingConsumerExecutorService == null) {
                LOG.debug("Creating thread pool for JpaPollingConsumer to support polling using timeout");
                pollingConsumerExecutorService
                        = getCamelContext().getExecutorServiceManager().newDefaultThreadPool(this, "JpaPollingConsumer");
            }
            return pollingConsumerExecutorService;
        } finally {
            lock.unlock();
        }
    }

    // Implementation methods
    //-------------------------------------------------------------------------

    @Override
    protected Endpoint createEndpoint(String uri, String path, Map<String, Object> options) throws Exception {
        JpaEndpoint endpoint = new JpaEndpoint(uri, this);
        endpoint.setJoinTransaction(isJoinTransaction());
        endpoint.setSharedEntityManager(isSharedEntityManager());

        Map<String, Object> params = PropertiesHelper.extractProperties(options, "parameters.", true);
        if (!params.isEmpty()) {
            endpoint.setParameters(params);
        }

        // lets interpret the next string as an alias or class
        if (ObjectHelper.isNotEmpty(path)) {
            Class<?> type = aliases.get(path);
            if (type == null) {
                // provide the class loader of this component to work in OSGi environments as camel-jpa must be able
                // to resolve the entity classes
                type = getCamelContext().getClassResolver().resolveMandatoryClass(path,
                        JpaComponent.class.getClassLoader());
            }
            endpoint.setEntityType(type);
        }
        setProperties(endpoint, options);
        return endpoint;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (transactionStrategy != null) {
            LOG.info("Using TransactionStrategy configured: {}", transactionStrategy);
        } else {
            createTransactionStrategy();
        }
    }

    private void createTransactionStrategy() {
        if (transactionStrategy == null && getEntityManagerFactory() != null) {
            // a component added with CamelContext.addComponent is initialized before it is autowired,
            // so look up the registry here too, unless autowiring is turned off
            boolean autowired = getCamelContext().isAutowiredEnabled() && isAutowiredEnabled();
            transactionStrategy
                    = JpaHelper.resolveTransactionStrategy(getCamelContext(), getEntityManagerFactory(), autowired);
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // warn about missing configuration, which is not known in doInit, as the component is autowired after that
        if (entityManagerFactory == null) {
            LOG.warn(
                    "No EntityManagerFactory has been configured on this JpaComponent. Each JpaEndpoint will auto create their own EntityManagerFactory.");
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (pollingConsumerExecutorService != null) {
            getCamelContext().getExecutorServiceManager().shutdown(pollingConsumerExecutorService);
            pollingConsumerExecutorService = null;
        }
    }
}
