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
package org.apache.camel.component.sql;

import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DataSourceHelper;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The <a href="http://camel.apache.org/sql-component.html">SQL Component</a> is for working with databases using JDBC
 * queries.
 */
@Component("sql")
public class SqlComponent extends HealthCheckComponent implements SecretRotationAware {

    @Metadata(autowired = true,
              description = "The DataSource to use to connect to the database, for the endpoints that do not set their own.")
    private DataSource dataSource;
    @Metadata(label = "advanced", defaultValue = "true",
              description = "Whether to replace the placeholder of the endpoints (the placeholder option, # by default) with ?"
                            + " in their queries: the query and the onConsume, onConsumeFailed and onConsumeBatchComplete"
                            + " queries. This is the default for all sql endpoints and can be overridden per endpoint.")
    private boolean usePlaceholder = true;
    @Metadata(label = "advanced", autowired = true,
              description = "A custom RowMapperFactory that creates the Spring RowMapper of the rows, for the endpoints that"
                            + " do not set their own. By default, a ColumnMapRowMapper (a Map of the column names and their"
                            + " values), or a BeanPropertyRowMapper with outputClass.")
    private RowMapperFactory rowMapperFactory;
    @Metadata(label = "advanced",
              description = "Whether to detect the network address location of the database on startup."
                            + " This information is gathered via reflection on the DataSource, and is vendor specific."
                            + " This option can be used to turn this off.",
              defaultValue = "true")
    private boolean serviceLocationEnabled = true;
    @Metadata(label = "producer", defaultValue = "true",
              description = "Whether a batch (batch=true) turns off auto-commit on the connection, runs the batch and commits"
                            + " it at the end (or rolls it back when it fails), then turns auto-commit on again. This can"
                            + " improve the performance of a batch a lot. Not done when the exchange is transacted, as the"
                            + " transaction commits.")
    private boolean batchAutoCommitDisabled = true;
    @Metadata(label = "advanced",
              description = "The number of rows that the JDBC driver fetches from the database at a time when more rows are"
                            + " needed (Statement.setFetchSize), for the endpoints that do not set their own. It is a hint that the driver may"
                            + " ignore: a higher value reads a large result faster at the cost of memory. 0 (the default)"
                            + " does not set it, so the driver default applies. A negative value is passed to the driver"
                            + " as well: the MySQL driver reads the rows one at a time with -2147483648 (Integer.MIN_VALUE). Most drivers"
                            + " reject any other negative value.")
    private int fetchSize;
    @Metadata(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the endpoint-configured SQL query with the CamelSqlQuery header."
                            + " Disabled by default; enable it only when the header source is trusted, since it lets a"
                            + " message choose the executed SQL. This is the default for all sql endpoints and can be"
                            + " overridden per endpoint.")
    private boolean allowQueryFromHeader;

    public SqlComponent() {
    }

    public SqlComponent(Class<? extends Endpoint> endpointClass) {
    }

    public SqlComponent(CamelContext context) {
        super(context);
    }

    public SqlComponent(CamelContext context, Class<? extends Endpoint> endpointClass) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String query = getAndRemoveParameter(parameters, "query", String.class);
        if (query == null) {
            query = remaining;
        }
        if (ObjectHelper.isEmpty(query)) {
            throw new IllegalArgumentException("Query parameter is required");
        }
        String parameterPlaceholderSubstitute = getAndRemoveParameter(parameters, "placeholder", String.class, "#");
        String onConsume = getAndRemoveParameter(parameters, "consumer.onConsume", String.class);
        if (onConsume == null) {
            onConsume = getAndRemoveParameter(parameters, "onConsume", String.class);
        }
        String onConsumeFailed = getAndRemoveParameter(parameters, "consumer.onConsumeFailed", String.class);
        if (onConsumeFailed == null) {
            onConsumeFailed = getAndRemoveParameter(parameters, "onConsumeFailed", String.class);
        }
        String onConsumeBatchComplete = getAndRemoveParameter(parameters, "consumer.onConsumeBatchComplete", String.class);
        if (onConsumeBatchComplete == null) {
            onConsumeBatchComplete = getAndRemoveParameter(parameters, "onConsumeBatchComplete", String.class);
        }
        RowMapperFactory factory
                = getAndRemoveOrResolveReferenceParameter(parameters, "rowMapperFactory", RowMapperFactory.class);
        if (factory == null) {
            factory = rowMapperFactory;
        }

        // create endpoint
        SqlEndpoint endpoint = new SqlEndpoint(uri, this);
        endpoint.setBatchAutoCommitDisabled(isBatchAutoCommitDisabled());
        endpoint.setFetchSize(getFetchSize());
        endpoint.setServiceLocationEnabled(serviceLocationEnabled);
        endpoint.setAllowQueryFromHeader(isAllowQueryFromHeader());
        endpoint.setQuery(query);
        endpoint.setPlaceholder(parameterPlaceholderSubstitute);
        endpoint.setUsePlaceholder(isUsePlaceholder());
        endpoint.setOnConsume(onConsume);
        endpoint.setOnConsumeFailed(onConsumeFailed);
        endpoint.setOnConsumeBatchComplete(onConsumeBatchComplete);
        endpoint.setRowMapperFactory(factory);
        setProperties(endpoint, parameters);

        // replace the placeholder after setProperties, so the usePlaceholder option of the endpoint applies
        if (endpoint.isUsePlaceholder()) {
            String placeholder = endpoint.getPlaceholder();
            endpoint.setQuery(endpoint.getQuery().replaceAll(placeholder, "?"));
            if (endpoint.getOnConsume() != null) {
                endpoint.setOnConsume(endpoint.getOnConsume().replaceAll(placeholder, "?"));
            }
            if (endpoint.getOnConsumeFailed() != null) {
                endpoint.setOnConsumeFailed(endpoint.getOnConsumeFailed().replaceAll(placeholder, "?"));
            }
            if (endpoint.getOnConsumeBatchComplete() != null) {
                endpoint.setOnConsumeBatchComplete(endpoint.getOnConsumeBatchComplete().replaceAll(placeholder, "?"));
            }
        }

        // endpoint configured data source takes precedence
        DataSource ds = dataSource;
        if (endpoint.getDataSource() != null) {
            ds = endpoint.getDataSource();
        }

        // create template
        JdbcTemplate jdbcTemplate = new JdbcTemplate(ds);
        Map<String, Object> templateOptions = PropertiesHelper.extractProperties(parameters, "template.");
        PropertyBindingSupport.bindProperties(getCamelContext(), jdbcTemplate, templateOptions);

        // set template on endpoint
        endpoint.setJdbcTemplate(jdbcTemplate);
        endpoint.setDataSource(ds);
        endpoint.setTemplateOptions(templateOptions);

        return endpoint;
    }

    @Override
    public void onSecretRotation(Object source) throws Exception {
        DataSourceHelper.evictComponentDataSources(
                this.dataSource,
                getCamelContext().getEndpoints(),
                this,
                ep -> ep instanceof DefaultSqlEndpoint ? ((DefaultSqlEndpoint) ep).getDataSource() : null,
                source);
    }

    /**
     * The DataSource to use to connect to the database, for the endpoints that do not set their own.
     */
    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * Whether to replace the placeholder of the endpoints (the placeholder option, # by default) with ? in their
     * queries: the query and the onConsume, onConsumeFailed and onConsumeBatchComplete queries. This is the default for
     * all sql endpoints and can be overridden per endpoint.
     */
    public void setUsePlaceholder(boolean usePlaceholder) {
        this.usePlaceholder = usePlaceholder;
    }

    public boolean isUsePlaceholder() {
        return usePlaceholder;
    }

    public RowMapperFactory getRowMapperFactory() {
        return rowMapperFactory;
    }

    /**
     * A custom RowMapperFactory that creates the Spring RowMapper of the rows, for the endpoints that do not set their
     * own. By default, a ColumnMapRowMapper (a Map of the column names and their values), or a BeanPropertyRowMapper
     * with outputClass.
     */
    public void setRowMapperFactory(RowMapperFactory rowMapperFactory) {
        this.rowMapperFactory = rowMapperFactory;
    }

    public boolean isServiceLocationEnabled() {
        return serviceLocationEnabled;
    }

    /**
     * Whether to detect the network address location of the database on startup. This information is gathered via
     * reflection on the DataSource, and is vendor specific. This option can be used to turn this off.
     */
    public void setServiceLocationEnabled(boolean serviceLocationEnabled) {
        this.serviceLocationEnabled = serviceLocationEnabled;
    }

    public boolean isBatchAutoCommitDisabled() {
        return batchAutoCommitDisabled;
    }

    /**
     * Whether a batch (batch=true) turns off auto-commit on the connection, runs the batch and commits it at the end
     * (or rolls it back when it fails), then turns auto-commit on again. This can improve the performance of a batch a
     * lot. Not done when the exchange is transacted, as the transaction commits.
     */
    public void setBatchAutoCommitDisabled(boolean batchAutoCommitDisabled) {
        this.batchAutoCommitDisabled = batchAutoCommitDisabled;
    }

    public int getFetchSize() {
        return fetchSize;
    }

    public boolean isAllowQueryFromHeader() {
        return allowQueryFromHeader;
    }

    /**
     * Whether to allow overriding the endpoint-configured SQL query with the CamelSqlQuery header. Disabled by default;
     * enable it only when the header source is trusted, since it lets a message choose the executed SQL. This is the
     * default for all sql endpoints and can be overridden per endpoint.
     */
    public void setAllowQueryFromHeader(boolean allowQueryFromHeader) {
        this.allowQueryFromHeader = allowQueryFromHeader;
    }

    /**
     * The number of rows that the JDBC driver fetches from the database at a time when more rows are needed
     * (Statement.setFetchSize), for the endpoints that do not set their own. It is a hint that the driver may ignore: a
     * higher value reads a large result faster at the cost of memory. 0 (the default) does not set it, so the driver
     * default applies. A negative value is passed to the driver as well: the MySQL driver reads the rows one at a time
     * with -2147483648 (Integer.MIN_VALUE). Most drivers reject any other negative value.
     */
    public void setFetchSize(int fetchSize) {
        this.fetchSize = fetchSize;
    }
}
