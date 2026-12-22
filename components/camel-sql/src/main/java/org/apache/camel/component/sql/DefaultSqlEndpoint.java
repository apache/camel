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

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLDataException;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Component;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultPollingEndpoint;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.UnwrapHelper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.RowMapperResultSetExtractor;

/**
 * Base class for SQL endpoints.
 */
public abstract class DefaultSqlEndpoint extends DefaultPollingEndpoint implements EndpointServiceLocation {
    private JdbcTemplate jdbcTemplate;

    private boolean serviceLocationEnabled;
    private String serviceUrl;
    private Map<String, String> serviceMetadata;

    @Metadata(autowired = true)
    @UriParam(description = "The DataSource to use to connect to the database. It takes precedence over the DataSource of the"
                            + " component.")
    private DataSource dataSource;
    @UriParam(label = "consumer",
              description = "Whether a failed row ends the poll: when the exchange of a row fails, or is marked rollback only,"
                            + " the consumer does not run onConsumeFailed, does not route the remaining rows, and the poll"
                            + " fails with the exception, so onConsumeBatchComplete does not run either. Use it with a"
                            + " transacted route.")
    private boolean transacted;
    @UriParam(label = "producer",
              description = "Whether to run the query once for each item of the message body (or of the CamelSqlParameters"
                            + " header with useMessageBodyForSql), as one JDBC batch (PreparedStatement.addBatch and"
                            + " executeBatch). The body is a List, an Iterator or an array with the parameters of each item;"
                            + " a single Map is one item. The body is not changed, and the CamelSqlUpdateCount header holds"
                            + " the sum of the update counts.")
    private boolean batch;
    @UriParam(label = "consumer",
              description = "The maximum number of rows that a poll reads. When set, it is set as the maxRows of the"
                            + " JdbcTemplate (Statement.setMaxRows), so the database returns at most this many rows, and it"
                            + " replaces template.maxRows. 0 (the default) means no limit, other than template.maxRows.")
    private int maxMessagesPerPoll;
    @UriParam(label = "consumer,advanced",
              description = "A custom org.apache.camel.component.sql.SqlProcessingStrategy that runs the onConsume,"
                            + " onConsumeFailed and onConsumeBatchComplete queries after the consumer has processed a row or"
                            + " all the rows of a poll.")
    private SqlProcessingStrategy processingStrategy;
    @UriParam(label = "advanced",
              description = "The number of rows that the JDBC driver fetches from the database at a time when more rows are"
                            + " needed (Statement.setFetchSize). It is a hint that the driver may ignore: a higher value"
                            + " reads a large result faster at the cost of memory. 0 (the default) does not set it, so the"
                            + " driver default applies. A negative value is passed to the driver"
                            + " as well: the MySQL driver reads the rows one at a time with -2147483648 (Integer.MIN_VALUE). Most drivers"
                            + " reject any other negative value.")
    private int fetchSize;
    @UriParam(label = "advanced",
              description = "A custom org.apache.camel.component.sql.SqlPrepareStatementStrategy that prepares the query"
                            + " (its named parameters) and sets the parameter values on the PreparedStatement.")
    private SqlPrepareStatementStrategy prepareStatementStrategy;
    @UriParam(label = "consumer",
              description = "A query to run after the exchange of a row was processed successfully, for example to mark the"
                            + " row as processed. Its named parameters take their values from the columns of the row, then"
                            + " from the headers and variables of the exchange.")
    private String onConsume;
    @UriParam(label = "consumer",
              description = "A query to run after the exchange of a row failed or was marked rollback only, for example to"
                            + " mark the row as failed. Its named parameters take their values from the columns of the row,"
                            + " then from the headers and variables of the exchange.")
    private String onConsumeFailed;
    @UriParam(label = "consumer",
              description = "A query to run once after all the rows of a poll were processed, for example to update them in"
                            + " bulk. The query cannot have parameters. It does not run when the poll ended before all the"
                            + " rows were routed, or when the exchange of a row failed or was marked rollback only, as it"
                            + " cannot tell the rows apart: the next poll consumes the failed rows again.")
    private String onConsumeBatchComplete;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer routes each row as its own exchange (true), or all the rows of a poll as"
                            + " one exchange with a List body (false). Only applies to outputType=SelectList.")
    private boolean useIterator = true;
    @UriParam(label = "consumer",
              description = "Whether the consumer routes an exchange with an empty List body when a poll finds no rows. Only"
                            + " applies with useIterator=false and outputType=SelectList.")
    private boolean routeEmptyResultSet;
    @UriParam(label = "consumer", defaultValue = "-1",
              description = "The update count that the onConsume or onConsumeFailed query must return; another count fails"
                            + " the query with an SQLException, handled as breakBatchOnConsumeFail says. -1 (the default)"
                            + " does not check it.")
    private int expectedUpdateCount = -1;
    @UriParam(label = "consumer",
              description = "Whether a failure of the onConsume, onConsumeFailed or onConsumeBatchComplete query (or an"
                            + " unexpected update count) ends the poll: the remaining rows are not routed and the poll fails."
                            + " When false, the exception handler of the consumer handles the failure and the next row is"
                            + " processed.")
    private boolean breakBatchOnConsumeFail;
    @UriParam(defaultValue = "true",
              description = "Whether to support named parameters in the queries: :#name, :#${expression} and :#in:name."
                            + " When false, the query is used as it is, with positional parameters only.")
    private boolean allowNamedParameters = true;
    @UriParam(defaultValue = "false", label = "producer,security", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the endpoint-configured SQL query with the CamelSqlQuery header."
                            + " Disabled by default; enable it only when the header source is trusted, since it lets a"
                            + " message choose the executed SQL, and the expression parameters in it (:#${...}) are"
                            + " evaluated as Simple expressions.")
    private boolean allowQueryFromHeader;
    @UriParam(label = "advanced",
              description = "If enabled, then the populateStatement method from org.apache.camel.component.sql.SqlPrepareStatementStrategy is always invoked, "
                            + "also if there are no expected parameters to be prepared. When this is false, then the populateStatement is only invoked if there are one"
                            + " or more expected parameters to be set; for example, this avoids reading the message body/headers for SQL queries with no parameters.")
    private boolean alwaysPopulateStatement;
    @UriParam(defaultValue = ",",
              description = "The character that splits a String message body into the values of the positional parameters,"
                            + " when the query has more than one of them; quoted values are kept together. Named parameters"
                            + " do not use it, and the values of an IN list are always split on comma.")
    private char separator = ',';
    @UriParam(defaultValue = "SelectList",
              description = "How the rows of a select are returned. SelectList: a List of Maps of the column names and"
                            + " their values (or of outputClass objects). SelectOne: a single row, as the value of its column"
                            + " when the query has one column (for example a Long for select count(*)), as a Map of the"
                            + " column names and their values otherwise, or as an outputClass object; null when there is no"
                            + " row, and an SQLDataException when there is more than one. StreamList: an Iterator"
                            + " (ResultSetIterator) that reads the rows from the open ResultSet as it is iterated; it has no"
                            + " size and can only be read once, so use it with the Splitter EIP in streaming mode.")
    private SqlOutputType outputType = SqlOutputType.SelectList;
    @UriParam(description = "The fully qualified name of a class to map each row to instead of a Map, with any outputType. By"
                            + " default, Spring's BeanPropertyRowMapper creates it with its no-argument constructor and sets"
                            + " the properties that match the column names, ignoring case and underscores (first_name sets"
                            + " firstName).")
    private String outputClass;
    @UriParam(label = "advanced",
              description = "The number of parameters of the query, to use instead of asking the JDBC driver"
                            + " (ParameterMetaData.getParameterCount); set it when the driver does not return the right"
                            + " count. 0 (the default) asks the driver. Not used for the onConsume queries.")
    private int parametersCount;
    @UriParam(label = "producer",
              description = "Whether the producer leaves the message body unchanged instead of setting the result of the"
                            + " query in it. The headers, such as CamelSqlRowCount, are still set. Has no effect when"
                            + " outputHeader is set.")
    private boolean noop;
    @UriParam(description = "The name of a header to store the result in instead of the message body. The producer then"
                            + " does not change the body; the consumer puts each row (or the List of rows) in this header and"
                            + " leaves the body empty.")
    private String outputHeader;
    @UriParam(label = "producer,security", security = "insecure:dev", insecureValue = "true",
              description = "Whether the producer runs the SQL in the message body instead of the query of the endpoint. The"
                            + " placeholder is not replaced in it, so use ? for a parameter and :?name for a named one; the"
                            + " parameter values are taken from the CamelSqlParameters header instead of the body. The"
                            + " expression parameters in it (:?${...} and :?in:${...}) are evaluated as Simple expressions,"
                            + " so enable it only when the message body is trusted, since it lets a message choose the"
                            + " executed SQL.")
    private boolean useMessageBodyForSql;
    @UriParam(label = "advanced", defaultValue = "#",
              description = "The character that is replaced with ? in the SQL queries, as ? starts the options of the URI."
                            + " It is a regular expression for String.replaceAll, and the SQL is not parsed, so it is also"
                            + " replaced inside quoted strings.")
    private String placeholder = "#";
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to replace the placeholder with ? in the queries: the query of the endpoint (also"
                            + " when it is loaded from a resource, such as file: or classpath:), the onConsume,"
                            + " onConsumeFailed and onConsumeBatchComplete queries, and the CamelSqlQuery header.")
    private boolean usePlaceholder = true;
    @UriParam(label = "advanced", prefix = "template.", multiValue = true,
              description = "Properties of the Spring JdbcTemplate that runs the queries, such as template.maxRows,"
                            + " template.queryTimeout (in seconds) and template.fetchSize.")
    private Map<String, Object> templateOptions;
    @UriParam(label = "advanced",
              description = "A custom RowMapperFactory that creates the Spring RowMapper of the rows. By default, a"
                            + " ColumnMapRowMapper (a Map of the column names and their values), or a BeanPropertyRowMapper"
                            + " with outputClass.")
    private RowMapperFactory rowMapperFactory;

    protected DefaultSqlEndpoint() {
    }

    protected DefaultSqlEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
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

    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }

    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Whether a failed row ends the poll: when the exchange of a row fails, or is marked rollback only, the consumer
     * does not run onConsumeFailed, does not route the remaining rows, and the poll fails with the exception, so
     * onConsumeBatchComplete does not run either. Use it with a transacted route.
     */
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    public boolean isBatch() {
        return batch;
    }

    /**
     * Whether to run the query once for each item of the message body (or of the CamelSqlParameters header with
     * useMessageBodyForSql), as one JDBC batch (PreparedStatement.addBatch and executeBatch). The body is a List, an
     * Iterator or an array with the parameters of each item; a single Map is one item. The body is not changed, and the
     * CamelSqlUpdateCount header holds the sum of the update counts.
     */
    public void setBatch(boolean batch) {
        this.batch = batch;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of rows that a poll reads. When set, it is set as the maxRows of the JdbcTemplate
     * (Statement.setMaxRows), so the database returns at most this many rows, and it replaces template.maxRows. 0 (the
     * default) means no limit, other than template.maxRows.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public int getFetchSize() {
        return fetchSize;
    }

    /**
     * The number of rows that the JDBC driver fetches from the database at a time when more rows are needed
     * (Statement.setFetchSize). It is a hint that the driver may ignore: a higher value reads a large result faster at
     * the cost of memory. 0 (the default) does not set it, so the driver default applies. A negative value is passed to
     * the driver as well: the MySQL driver reads the rows one at a time with -2147483648 (Integer.MIN_VALUE). Most
     * drivers reject any other negative value.
     */
    public void setFetchSize(int fetchSize) {
        this.fetchSize = fetchSize;
    }

    public SqlProcessingStrategy getProcessingStrategy() {
        return processingStrategy;
    }

    /**
     * A custom org.apache.camel.component.sql.SqlProcessingStrategy that runs the onConsume, onConsumeFailed and
     * onConsumeBatchComplete queries after the consumer has processed a row or all the rows of a poll.
     */
    public void setProcessingStrategy(SqlProcessingStrategy processingStrategy) {
        this.processingStrategy = processingStrategy;
    }

    public SqlPrepareStatementStrategy getPrepareStatementStrategy() {
        return prepareStatementStrategy;
    }

    /**
     * A custom org.apache.camel.component.sql.SqlPrepareStatementStrategy that prepares the query (its named
     * parameters) and sets the parameter values on the PreparedStatement.
     */
    public void setPrepareStatementStrategy(SqlPrepareStatementStrategy prepareStatementStrategy) {
        this.prepareStatementStrategy = prepareStatementStrategy;
    }

    public String getOnConsume() {
        return onConsume;
    }

    /**
     * A query to run after the exchange of a row was processed successfully, for example to mark the row as processed.
     * Its named parameters take their values from the columns of the row, then from the headers and variables of the
     * exchange.
     */
    public void setOnConsume(String onConsume) {
        this.onConsume = onConsume;
    }

    public String getOnConsumeFailed() {
        return onConsumeFailed;
    }

    /**
     * A query to run after the exchange of a row failed or was marked rollback only, for example to mark the row as
     * failed. Its named parameters take their values from the columns of the row, then from the headers and variables
     * of the exchange.
     */
    public void setOnConsumeFailed(String onConsumeFailed) {
        this.onConsumeFailed = onConsumeFailed;
    }

    public String getOnConsumeBatchComplete() {
        return onConsumeBatchComplete;
    }

    /**
     * A query to run once after all the rows of a poll were processed, for example to update them in bulk. The query
     * cannot have parameters. It does not run when the poll ended before all the rows were routed, or when the exchange
     * of a row failed or was marked rollback only, as it cannot tell the rows apart: the next poll consumes the failed
     * rows again.
     */
    public void setOnConsumeBatchComplete(String onConsumeBatchComplete) {
        this.onConsumeBatchComplete = onConsumeBatchComplete;
    }

    public boolean isAllowNamedParameters() {
        return allowNamedParameters;
    }

    /**
     * Whether to support named parameters in the queries: :#name, :#${expression} and :#in:name. When false, the query
     * is used as it is, with positional parameters only.
     */
    public void setAllowNamedParameters(boolean allowNamedParameters) {
        this.allowNamedParameters = allowNamedParameters;
    }

    public boolean isAllowQueryFromHeader() {
        return allowQueryFromHeader;
    }

    /**
     * Whether to allow overriding the endpoint-configured SQL query with the CamelSqlQuery header. Disabled by default;
     * enable it only when the header source is trusted, since it lets a message choose the executed SQL, and the
     * expression parameters in it (:#${...}) are evaluated as Simple expressions.
     */
    public void setAllowQueryFromHeader(boolean allowQueryFromHeader) {
        this.allowQueryFromHeader = allowQueryFromHeader;
    }

    public boolean isAlwaysPopulateStatement() {
        return alwaysPopulateStatement;
    }

    /**
     * If enabled, then the populateStatement method from org.apache.camel.component.sql.SqlPrepareStatementStrategy is
     * always invoked, also if there are no expected parameters to be prepared. When this is false, then the
     * populateStatement is only invoked if there are one or more expected parameters to be set; for example, this
     * avoids reading the message body/headers for SQL queries with no parameters.
     */
    public void setAlwaysPopulateStatement(boolean alwaysPopulateStatement) {
        this.alwaysPopulateStatement = alwaysPopulateStatement;
    }

    public char getSeparator() {
        return separator;
    }

    /**
     * The character that splits a String message body into the values of the positional parameters, when the query has
     * more than one of them; quoted values are kept together. Named parameters do not use it, and the values of an IN
     * list are always split on comma.
     */
    public void setSeparator(char separator) {
        this.separator = separator;
    }

    public SqlOutputType getOutputType() {
        return outputType;
    }

    /**
     * How the rows of a select are returned. SelectList: a List of Maps of the column names and their values (or of
     * outputClass objects). SelectOne: a single row, as the value of its column when the query has one column (for
     * example a Long for select count(*)), as a Map of the column names and their values otherwise, or as an
     * outputClass object; null when there is no row, and an SQLDataException when there is more than one. StreamList:
     * an Iterator (ResultSetIterator) that reads the rows from the open ResultSet as it is iterated; it has no size and
     * can only be read once, so use it with the Splitter EIP in streaming mode.
     */
    public void setOutputType(SqlOutputType outputType) {
        this.outputType = outputType;
    }

    public String getOutputClass() {
        return outputClass;
    }

    /**
     * The fully qualified name of a class to map each row to instead of a Map, with any outputType. By default,
     * Spring's BeanPropertyRowMapper creates it with its no-argument constructor and sets the properties that match the
     * column names, ignoring case and underscores (first_name sets firstName).
     */
    public void setOutputClass(String outputClass) {
        this.outputClass = outputClass;
    }

    public int getParametersCount() {
        return parametersCount;
    }

    /**
     * The number of parameters of the query, to use instead of asking the JDBC driver
     * (ParameterMetaData.getParameterCount); set it when the driver does not return the right count. 0 (the default)
     * asks the driver. Not used for the onConsume queries.
     */
    public void setParametersCount(int parametersCount) {
        this.parametersCount = parametersCount;
    }

    public boolean isNoop() {
        return noop;
    }

    /**
     * Whether the producer leaves the message body unchanged instead of setting the result of the query in it. The
     * headers, such as CamelSqlRowCount, are still set. Has no effect when outputHeader is set.
     */
    public void setNoop(boolean noop) {
        this.noop = noop;
    }

    public String getOutputHeader() {
        return outputHeader;
    }

    /**
     * The name of a header to store the result in instead of the message body. The producer then does not change the
     * body; the consumer puts each row (or the List of rows) in this header and leaves the body empty.
     */
    public void setOutputHeader(String outputHeader) {
        this.outputHeader = outputHeader;
    }

    public boolean isUseMessageBodyForSql() {
        return useMessageBodyForSql;
    }

    /**
     * Whether the producer runs the SQL in the message body instead of the query of the endpoint. The placeholder is
     * not replaced in it, so use ? for a parameter and :?name for a named one; the parameter values are taken from the
     * CamelSqlParameters header instead of the body. The expression parameters in it (:?${...} and :?in:${...}) are
     * evaluated as Simple expressions, so enable it only when the message body is trusted, since it lets a message
     * choose the executed SQL.
     */
    public void setUseMessageBodyForSql(boolean useMessageBodyForSql) {
        this.useMessageBodyForSql = useMessageBodyForSql;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * The DataSource to use to connect to the database. It takes precedence over the DataSource of the component.
     */
    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean isUseIterator() {
        return useIterator;
    }

    /**
     * Whether the consumer routes each row as its own exchange (true), or all the rows of a poll as one exchange with a
     * List body (false). Only applies to outputType=SelectList.
     */
    public void setUseIterator(boolean useIterator) {
        this.useIterator = useIterator;
    }

    public boolean isRouteEmptyResultSet() {
        return routeEmptyResultSet;
    }

    /**
     * Whether the consumer routes an exchange with an empty List body when a poll finds no rows. Only applies with
     * useIterator=false and outputType=SelectList.
     */
    public void setRouteEmptyResultSet(boolean routeEmptyResultSet) {
        this.routeEmptyResultSet = routeEmptyResultSet;
    }

    public int getExpectedUpdateCount() {
        return expectedUpdateCount;
    }

    /**
     * The update count that the onConsume or onConsumeFailed query must return; another count fails the query with an
     * SQLException, handled as breakBatchOnConsumeFail says. -1 (the default) does not check it.
     */
    public void setExpectedUpdateCount(int expectedUpdateCount) {
        this.expectedUpdateCount = expectedUpdateCount;
    }

    public boolean isBreakBatchOnConsumeFail() {
        return breakBatchOnConsumeFail;
    }

    /**
     * Whether a failure of the onConsume, onConsumeFailed or onConsumeBatchComplete query (or an unexpected update
     * count) ends the poll: the remaining rows are not routed and the poll fails. When false, the exception handler of
     * the consumer handles the failure and the next row is processed.
     */
    public void setBreakBatchOnConsumeFail(boolean breakBatchOnConsumeFail) {
        this.breakBatchOnConsumeFail = breakBatchOnConsumeFail;
    }

    public String getPlaceholder() {
        return placeholder;
    }

    /**
     * The character that is replaced with ? in the SQL queries, as ? starts the options of the URI. It is a regular
     * expression for String.replaceAll, and the SQL is not parsed, so it is also replaced inside quoted strings.
     */
    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder;
    }

    public boolean isUsePlaceholder() {
        return usePlaceholder;
    }

    /**
     * Whether to replace the placeholder with ? in the queries: the query of the endpoint (also when it is loaded from
     * a resource, such as file: or classpath:), the onConsume, onConsumeFailed and onConsumeBatchComplete queries, and
     * the CamelSqlQuery header.
     */
    public void setUsePlaceholder(boolean usePlaceholder) {
        this.usePlaceholder = usePlaceholder;
    }

    public Map<String, Object> getTemplateOptions() {
        return templateOptions;
    }

    /**
     * Properties of the Spring JdbcTemplate that runs the queries, such as template.maxRows, template.queryTimeout (in
     * seconds) and template.fetchSize.
     */
    public void setTemplateOptions(Map<String, Object> templateOptions) {
        this.templateOptions = templateOptions;
    }

    public RowMapperFactory getRowMapperFactory() {
        return rowMapperFactory;
    }

    /**
     * A custom RowMapperFactory that creates the Spring RowMapper of the rows. By default, a ColumnMapRowMapper (a Map
     * of the column names and their values), or a BeanPropertyRowMapper with outputClass.
     */
    public void setRowMapperFactory(RowMapperFactory rowMapperFactory) {
        this.rowMapperFactory = rowMapperFactory;
    }

    @SuppressWarnings("unchecked")
    public List<?> queryForList(ResultSet rs, boolean allowMapToClass) throws SQLException {
        if (allowMapToClass && outputClass != null) {
            Class<?> outputClazz = getCamelContext().getClassResolver().resolveClass(outputClass);
            RowMapper<?> rowMapper = rowMapperFactory.newBeanRowMapper(outputClazz);
            RowMapperResultSetExtractor<?> mapper = new RowMapperResultSetExtractor<>(rowMapper);
            return mapper.extractData(rs);
        } else {
            RowMapper rowMapper = rowMapperFactory.newColumnRowMapper();
            RowMapperResultSetExtractor<Map<String, Object>> mapper = new RowMapperResultSetExtractor<>(rowMapper);
            return mapper.extractData(rs);
        }
    }

    public Object queryForObject(ResultSet rs) throws SQLException {
        Object result = null;
        if (outputClass == null) {
            RowMapper rowMapper = rowMapperFactory.newColumnRowMapper();
            RowMapperResultSetExtractor<Map<String, Object>> mapper
                    = new RowMapperResultSetExtractor<Map<String, Object>>(rowMapper);
            List<Map<String, Object>> data = mapper.extractData(rs);
            if (data.size() > 1) {
                throw new SQLDataException(
                        "Query result not unique for outputType=SelectOne. Got " + data.size() + " count instead.");
            } else if (data.size() == 1) {
                // Set content depend on number of column from query result
                Map<String, Object> row = data.get(0);
                if (row.size() == 1) {
                    result = row.values().iterator().next();
                } else {
                    result = row;
                }
            }
        } else {
            Class<?> outputClazz = getCamelContext().getClassResolver().resolveClass(outputClass);
            RowMapper<?> rowMapper = rowMapperFactory.newBeanRowMapper(outputClazz);
            RowMapperResultSetExtractor<?> mapper = new RowMapperResultSetExtractor<>(rowMapper);
            List<?> data = mapper.extractData(rs);
            if (data.size() > 1) {
                throw new SQLDataException(
                        "Query result not unique for outputType=SelectOne. Got " + data.size() + " count instead.");
            } else if (data.size() == 1) {
                result = data.get(0);
            }
        }

        // If data.size is zero, let result be null.
        return result;
    }

    public ResultSetIterator queryForStreamList(Connection connection, Statement statement, ResultSet rs) throws SQLException {
        return queryForStreamList(connection, null, statement, rs);
    }

    /**
     * @param dataSource the data source the connection was obtained from, so the iterator releases the connection
     *                   without closing the connection of a transaction
     */
    public ResultSetIterator queryForStreamList(Connection connection, DataSource dataSource, Statement statement, ResultSet rs)
            throws SQLException {
        if (outputClass == null) {
            RowMapper<?> rowMapper = rowMapperFactory.newColumnRowMapper();
            return new ResultSetIterator(connection, dataSource, statement, rs, rowMapper);
        } else {
            Class<?> outputClazz = getCamelContext().getClassResolver().resolveClass(outputClass);
            RowMapper<?> rowMapper = rowMapperFactory.newBeanRowMapper(outputClazz);
            return new ResultSetIterator(connection, dataSource, statement, rs, rowMapper);
        }
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (rowMapperFactory == null) {
            rowMapperFactory = new DefaultRowMapperFactory();
        }
    }

    @Override
    protected void doStart() throws Exception {
        if (isServiceLocationEnabled()) {
            // we need to use reflection to find the URL to the database, so do this once on startup
            BeanIntrospection bi = PluginHelper.getBeanIntrospection(getCamelContext());
            DataSource ds = getDataSource();
            // unwrap if ds is from a synthetic ClientProxy bean
            if (ds != null && ds.getClass().getName().endsWith("ClientProxy")) {
                DataSource actual = UnwrapHelper.unwrapClientProxy(ds);
                if (actual != null) {
                    ds = actual;
                }
            }
            serviceUrl = SqlServiceLocationHelper.getJDBCURLFromDataSource(bi, ds);

            serviceMetadata = new HashMap<>();
            String user = SqlServiceLocationHelper.getUsernameFromConnectionFactory(bi, ds);
            if (user != null) {
                serviceMetadata.put("username", user);
            }
        }
    }

    @Override
    public String getServiceUrl() {
        return serviceUrl;
    }

    @Override
    public String getServiceProtocol() {
        return "jdbc";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (serviceMetadata != null && !serviceMetadata.isEmpty()) {
            return serviceMetadata;
        }
        return null;
    }

}
