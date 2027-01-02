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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Endpoint;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ObjectHelper;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("hibernate")
public class HibernateComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(HibernateComponent.class);

    @Metadata(description = "The Hibernate SessionFactory for all endpoints. If not set, the single SessionFactory in the"
                            + " registry is used, otherwise the component bootstraps one. The component does not close a"
                            + " SessionFactory that it did not create.")
    private SessionFactory sessionFactory;

    @Metadata(description = "The DataSource, or the name of a DataSource bean in the registry, that the component uses when it"
                            + " bootstraps the SessionFactory. If not set, the single DataSource in the registry is used. It is"
                            + " ignored if hibernateProperties set jakarta.persistence.jtaDataSource or"
                            + " jakarta.persistence.nonJtaDataSource.")
    private Object dataSource;

    @Metadata(description = "The entity classes that the component registers when it bootstraps the SessionFactory: the"
                            + " class names separated by commas, or an array of classes.")
    private Object entityClasses;

    @Metadata(description = "The schema management action (hibernate.hbm2ddl.auto) when the component bootstraps the"
                            + " SessionFactory. The default none leaves the schema as it is.",
              defaultValue = "none",
              enums = "none,validate,update,create,create-drop,create-only,drop")
    private String schemaAction = "none";

    @Metadata(description = "Hibernate configuration properties, such as hibernate.show_sql, that the component passes to"
                            + " Hibernate when it bootstraps the SessionFactory.")
    private Map<String, Object> hibernateProperties = new HashMap<>();

    private boolean sessionFactoryOwned;
    // true when doStart() took the SessionFactory from the registry or bootstrapped it, so doStop() clears it again
    private boolean sessionFactoryResolved;
    private StandardServiceRegistry serviceRegistry;

    public HibernateComponent() {
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // 1. Explicitly configured SessionFactory takes precedence (External, unowned)
        if (sessionFactory != null) {
            sessionFactoryOwned = false;
            LOG.info("Using explicitly configured Hibernate SessionFactory (external, unowned).");
            return;
        }

        // 2. Try to resolve SessionFactory from Camel registry (External, unowned)
        sessionFactory = getCamelContext().getRegistry().findSingleByType(SessionFactory.class);
        if (sessionFactory != null) {
            sessionFactoryOwned = false;
            sessionFactoryResolved = true;
            LOG.info("Reusing existing Hibernate SessionFactory found in Camel registry (external, unowned).");
            return;
        }

        // 3. Bootstrap SessionFactory natively (Component-created, owned)
        validateSchemaAction(schemaAction);
        sessionFactory = createAndBootstrapSessionFactory();
        sessionFactoryOwned = true;
        sessionFactoryResolved = true;
        LOG.info("Successfully bootstrapped native Hibernate SessionFactory (component-created, owned).");
    }

    @Override
    protected void doStop() throws Exception {
        if (sessionFactoryOwned && sessionFactory != null && !sessionFactory.isClosed()) {
            LOG.info("Closing component-owned Hibernate SessionFactory.");
            sessionFactory.close();
        }
        if (serviceRegistry != null) {
            StandardServiceRegistryBuilder.destroy(serviceRegistry);
            serviceRegistry = null;
        }
        // keep a SessionFactory that was configured with setSessionFactory(), so it is used again on the next start
        if (sessionFactoryResolved) {
            sessionFactory = null;
        }
        sessionFactoryOwned = false;
        sessionFactoryResolved = false;
        super.doStop();
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        HibernateEndpoint endpoint = new HibernateEndpoint(uri, this);

        if (remaining != null && !remaining.isEmpty()) {
            endpoint.setEntityClassName(remaining);
        }

        setProperties(endpoint, parameters);
        // no SessionFactory is set on the endpoint here: it takes the one of the component each time it starts

        return endpoint;
    }

    private void validateSchemaAction(String action) {
        if (action == null) {
            return;
        }

        switch (action.toLowerCase()) {
            case "none":
            case "validate":
            case "update":
            case "create":
            case "create-drop":
            case "create-only":
            case "drop":
                break;
            default:
                throw new IllegalArgumentException(
                        "Invalid schemaAction: '" + action
                                                   + "'. Supported values are: none, validate, update, create, create-drop, create-only, drop.");
        }
    }

    private SessionFactory createAndBootstrapSessionFactory() {
        StandardServiceRegistryBuilder registryBuilder = new StandardServiceRegistryBuilder();

        Map<String, Object> settings = new HashMap<>();
        if (hibernateProperties != null) {
            settings.putAll(hibernateProperties);
        }

        // Resolve DataSource
        DataSource resolvedDataSource = resolveDataSource();
        if (resolvedDataSource != null
                && !settings.containsKey(AvailableSettings.JAKARTA_JTA_DATASOURCE)
                && !settings.containsKey(AvailableSettings.JAKARTA_NON_JTA_DATASOURCE)) {
            settings.put(AvailableSettings.JAKARTA_NON_JTA_DATASOURCE, resolvedDataSource);
        }

        // Map schema action explicitly; "none" means do not request schema generation/update
        if (schemaAction != null && !schemaAction.equalsIgnoreCase("none")) {
            settings.put(AvailableSettings.HBM2DDL_AUTO, schemaAction.toLowerCase());
        }

        registryBuilder.applySettings(settings);
        serviceRegistry = registryBuilder.build();

        try {
            MetadataSources metadataSources = new MetadataSources(serviceRegistry);

            // Register explicit entity classes
            Class<?>[] classes = getEntityClasses();
            if (classes != null) {
                for (Class<?> clazz : classes) {
                    metadataSources.addAnnotatedClass(clazz);
                }
            }

            return metadataSources.buildMetadata().buildSessionFactory();
        } catch (Exception e) {
            // Cleanup service registry to prevent resource leaks on bootstrap failure
            if (serviceRegistry != null) {
                StandardServiceRegistryBuilder.destroy(serviceRegistry);
                serviceRegistry = null;
            }
            sessionFactory = null;
            sessionFactoryOwned = false;
            throw new RuntimeCamelException("Failed to bootstrap Hibernate SessionFactory", e);
        }
    }

    private DataSource resolveDataSource() {
        if (dataSource == null) {
            return getCamelContext().getRegistry().findSingleByType(DataSource.class);
        }
        if (dataSource instanceof DataSource ds) {
            return ds;
        }
        if (dataSource instanceof String dsName) {
            DataSource ds = getCamelContext().getRegistry().lookupByNameAndType(dsName, DataSource.class);
            if (ds == null) {
                throw new IllegalArgumentException(
                        "DataSource bean with name '" + dsName + "' could not be found in Camel registry.");
            }
            return ds;
        }
        throw new IllegalArgumentException(
                "Configured dataSource is neither a DataSource instance nor a valid registry name string.");
    }

    public SessionFactory getSessionFactory() {
        return sessionFactory;
    }

    /**
     * The Hibernate SessionFactory for all endpoints. If not set, the single SessionFactory in the registry is used,
     * otherwise the component bootstraps one. The component does not close a SessionFactory that it did not create.
     */
    public void setSessionFactory(SessionFactory sessionFactory) {
        this.sessionFactory = sessionFactory;
        this.sessionFactoryOwned = false;
        this.sessionFactoryResolved = false;
    }

    public Object getDataSource() {
        return dataSource;
    }

    /**
     * The DataSource, or the name of a DataSource bean in the registry, that the component uses when it bootstraps the
     * SessionFactory. If not set, the single DataSource in the registry is used. It is ignored if hibernateProperties
     * set jakarta.persistence.jtaDataSource or jakarta.persistence.nonJtaDataSource.
     */
    public void setDataSource(Object dataSource) {
        this.dataSource = dataSource;
    }

    public Class<?>[] getEntityClasses() {
        if (entityClasses == null || entityClasses instanceof Class<?>[]) {
            return (Class<?>[]) entityClasses;
        }
        List<Class<?>> answer = new ArrayList<>();
        // the names are separated by commas, or are the elements of an array or a collection
        for (Object element : ObjectHelper.createIterable(entityClasses)) {
            if (element instanceof Class<?> clazz) {
                answer.add(clazz);
            } else if (element != null && !element.toString().isBlank()) {
                try {
                    answer.add(getCamelContext().getClassResolver().resolveMandatoryClass(element.toString().trim()));
                } catch (ClassNotFoundException e) {
                    throw new IllegalArgumentException(
                            "Entity class '" + element.toString().trim() + "' in entityClasses could not be found.", e);
                }
            }
        }
        return answer.toArray(new Class<?>[0]);
    }

    /**
     * The entity classes that the component registers when it bootstraps the SessionFactory: the class names separated
     * by commas, or an array of classes.
     */
    public void setEntityClasses(Class<?>[] entityClasses) {
        this.entityClasses = entityClasses;
    }

    /**
     * The entity classes that the component registers when it bootstraps the SessionFactory: the class names separated
     * by commas, or an array of classes.
     */
    public void setEntityClasses(Object entityClasses) {
        this.entityClasses = entityClasses;
    }

    public String getSchemaAction() {
        return schemaAction;
    }

    /**
     * The schema management action (hibernate.hbm2ddl.auto) when the component bootstraps the SessionFactory. The
     * default none leaves the schema as it is.
     */
    public void setSchemaAction(String schemaAction) {
        this.schemaAction = schemaAction;
    }

    public Map<String, Object> getHibernateProperties() {
        return hibernateProperties;
    }

    /**
     * Hibernate configuration properties, such as hibernate.show_sql, that the component passes to Hibernate when it
     * bootstraps the SessionFactory.
     */
    public void setHibernateProperties(Map<String, Object> hibernateProperties) {
        this.hibernateProperties = hibernateProperties;
    }
}
