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
package org.apache.camel.component.jdbc;

import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Category;
import org.apache.camel.Component;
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
import org.apache.camel.support.DefaultEndpoint;

/**
 * Execute the SQL statement of the message body on a database through a JDBC DataSource.
 */
@UriEndpoint(firstVersion = "1.2.0", scheme = "jdbc", title = "JDBC", syntax = "jdbc:dataSourceName", producerOnly = true,
             category = { Category.DATABASE }, headersClass = JdbcConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The SQL statement as text, or bytes, a stream or a file of it; a Map or a List"
                                                + " is not a statement: set the SQL as the body. With useHeadersAsParameters,"
                                                + " the values of its named parameters (:?name) come from the"
                                                + " CamelJdbcParameters header, or else from the headers, and the values of"
                                                + " plain ? placeholders, in order, only from the CamelJdbcParameters header"),
           producerOut = @BodyType(value = { Carrier.LIST, Carrier.UNCHANGED },
                                   byOption = {
                                           @BodyType.When(option = "outputType", value = "SelectOne",
                                                          carriers = {
                                                                  Carrier.MAP, Carrier.TEXT, Carrier.VALUE, Carrier.BYTES,
                                                                  Carrier.POJO, Carrier.NULL, Carrier.UNCHANGED },
                                                          javaTypeOption = "outputClass"),
                                           @BodyType.When(option = "outputType", value = "StreamList",
                                                          carriers = { Carrier.ITERATOR, Carrier.UNCHANGED }) },
                                   description = "The rows of a select: a List of Maps of the column names and their values"
                                                 + " (beans of outputClass when set). SelectOne gives the Map of the one row,"
                                                 + " the value of its column as the driver reads it when it has one, or null"
                                                 + " for no row; StreamList an Iterator of the rows, read once. A statement"
                                                 + " that is not a select leaves the body unchanged, with the count in the"
                                                 + " CamelJdbcUpdateCount header"))
public class JdbcEndpoint extends DefaultEndpoint {

    private DataSource dataSource;

    @UriPath(description = "The name of the javax.sql.DataSource to look up in the registry. With the name dataSource or"
                           + " default, when the registry has no bean of that name, the only DataSource of the registry"
                           + " is used (creating the endpoint fails when there is none or more than one). Not used when"
                           + " the dataSource option of the component is set.")
    @Metadata(required = true)
    private String dataSourceName;
    @UriParam(description = "The maximum number of rows to read from the java.sql.ResultSet into the List body with"
                            + " outputType=SelectList; the rows after that are not read. 0 means no limit. It is not used"
                            + " with SelectOne or StreamList, nor for the generated keys, and it is not passed to the"
                            + " java.sql.Statement: use statement.maxRows to have the database return fewer rows.")
    private int readSize;
    @UriParam(description = "Has no effect. To take part in a Spring transaction, use the spring-jdbc component.")
    @Metadata(deprecationNote = "Not used: the producer does not read this option")
    @Deprecated
    private boolean transacted;
    @UriParam(defaultValue = "true",
              description = "Whether the producer runs each statement in a transaction of its own on the"
                            + " java.sql.Connection. When true, it turns off the auto-commit mode of the connection"
                            + " (Connection.setAutoCommit(false)) if it is on, commits after the statement, or rolls back"
                            + " when it fails, and then restores the auto-commit mode; it also commits when the"
                            + " connection was not in auto-commit mode. With outputType=StreamList the commit, or the"
                            + " rollback when the exchange fails, happens when the exchange is done. When false, the"
                            + " producer neither changes the auto-commit mode nor commits or rolls back: the auto-commit"
                            + " mode of the connection, or a transaction manager (XA or Spring), ends the transaction."
                            + " A connection that takes part in a transaction of the connectionStrategy (such as a Spring"
                            + " transaction with the spring-jdbc component) is always left to its transaction manager."
                            + " Set it to false also for a driver that does not support changing the auto-commit mode.")
    private boolean resetAutoCommit = true;
    @UriParam(prefix = "statement.", multiValue = true,
              description = "Properties to set on each java.sql.Statement (or PreparedStatement) before it runs, by the"
                            + " name of its setter, for example statement.maxRows (Statement.setMaxRows, the most rows"
                            + " the database returns, 0 = no limit), statement.fetchSize (Statement.setFetchSize, the"
                            + " number of rows the driver fetches at a time, a hint, 0 = the driver decides) or"
                            + " statement.queryTimeout (Statement.setQueryTimeout, in seconds, 0 = no limit). A name"
                            + " that is not a property of the statement is ignored.")
    private Map<String, Object> parameters;
    @UriParam(defaultValue = "true",
              description = "How to get the column names, which are the keys of the row Maps and the values of the"
                            + " CamelJdbcColumnNames header. When true, with ResultSetMetaData.getColumnLabel (JDBC 4.0:"
                            + " the alias of the AS clause, or else the column name). When false, also with"
                            + " getColumnLabel, but falling back to ResultSetMetaData.getColumnName when the driver"
                            + " throws an SQLException from getColumnLabel.")
    private boolean useJDBC4ColumnNameAndLabelSemantics = true;
    @UriParam(description = "Whether to read the BLOB columns with ResultSet.getBytes, as a byte[], instead of with"
                            + " ResultSet.getBlob, as a java.sql.Blob, which can be read only while the connection is"
                            + " open: the producer closes it before the route continues (with outputType=StreamList when"
                            + " the exchange is done). Some databases, such as Oracle, need it. CLOB columns are always"
                            + " read as a java.sql.Clob.")
    private boolean useGetBytesForBlob;
    @UriParam(label = "advanced",
              description = "A custom JdbcPrepareStatementStrategy, used with useHeadersAsParameters=true, that turns"
                            + " the query into the SQL to prepare (the default replaces the named parameters :?name with"
                            + " ? placeholders) and sets the values of its parameters on the PreparedStatement (the"
                            + " default with PreparedStatement.setObject).")
    private JdbcPrepareStatementStrategy prepareStatementStrategy = new DefaultJdbcPrepareStatementStrategy();
    @UriParam(defaultValue = "true",
              description = "Whether to replace the named parameters (:?name) of the query with ? placeholders before"
                            + " the PreparedStatement is created. When false, the query reaches the driver unchanged."
                            + " Only used with useHeadersAsParameters=true.")
    private boolean allowNamedParameters = true;
    @UriParam(description = "Whether to run the query as a java.sql.PreparedStatement and set the values of its"
                            + " parameters from the message: the named parameters (:?name) from the Map in the"
                            + " CamelJdbcParameters header, or else from the message headers of the same names, and"
                            + " plain ? placeholders, in order, only from the CamelJdbcParameters header (a List). When"
                            + " false, the query runs as a plain java.sql.Statement, without parameters.")
    private boolean useHeadersAsParameters;
    @UriParam(defaultValue = "SelectList",
              description = "The body the producer returns for the ResultSet of a select. SelectList: a List with a"
                            + " Map of the column names and values (or an outputClass bean) per row. SelectOne: the one"
                            + " row (a Map, an outputClass bean, or the value of its only column), null when there is"
                            + " no row, and an SQLDataException when there is more than one. StreamList: an Iterator"
                            + " that reads the rows from the open ResultSet, which is closed, with its Statement and"
                            + " Connection, when the exchange is done.")
    private JdbcOutputType outputType = JdbcOutputType.SelectList;
    @UriParam(description = "The fully qualified name of a class to create for each row instead of a Map, with any"
                            + " outputType. The class is created with its no-argument constructor, and each column sets"
                            + " the property whose name beanRowMapper maps the column name to; a column without such a"
                            + " property fails the exchange.")
    private String outputClass;
    @UriParam(label = "advanced",
              description = "A custom BeanRowMapper that maps a column name to the name of the outputClass property to"
                            + " set. The default lower-cases the name, drops underscores and dashes, and upper-cases the"
                            + " letter after them: CUST_ID becomes custId.")
    private BeanRowMapper beanRowMapper = new DefaultBeanRowMapper();
    @UriParam(label = "advanced",
              description = "A custom ConnectionStrategy that gets the java.sql.Connection from the DataSource (the"
                            + " default calls DataSource.getConnection()) and tells whether the connection takes part in"
                            + " a transaction: the producer does not commit or roll back such a connection, and gives"
                            + " it back with ConnectionStrategy.releaseConnection (the default closes it). Do not set it"
                            + " with the spring-jdbc component, whose strategy takes part in Spring transactions.")
    private ConnectionStrategy connectionStrategy = new DefaultConnectionStrategy();

    public JdbcEndpoint() {
    }

    public JdbcEndpoint(String endpointUri, Component component, DataSource dataSource) {
        super(endpointUri, component);
        this.dataSource = dataSource;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Not supported");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new JdbcProducer(this, dataSource, connectionStrategy, readSize, parameters);
    }

    public String getDataSourceName() {
        return dataSourceName;
    }

    /**
     * The name of the javax.sql.DataSource to look up in the registry. With the name dataSource or default, when the
     * registry has no bean of that name, the only DataSource of the registry is used (creating the endpoint fails when
     * there is none or more than one). Not used when the dataSource option of the component is set.
     */
    public void setDataSourceName(String dataSourceName) {
        this.dataSourceName = dataSourceName;
    }

    public int getReadSize() {
        return readSize;
    }

    /**
     * The maximum number of rows to read from the java.sql.ResultSet into the List body with outputType=SelectList; the
     * rows after that are not read. 0 means no limit. It is not used with SelectOne or StreamList, nor for the
     * generated keys, and it is not passed to the java.sql.Statement: use statement.maxRows to have the database return
     * fewer rows.
     */
    public void setReadSize(int readSize) {
        this.readSize = readSize;
    }

    @Deprecated
    public boolean isTransacted() {
        return transacted;
    }

    /**
     * Has no effect. To take part in a Spring transaction, use the spring-jdbc component.
     *
     * @deprecated not used: the producer does not read this option. The producer takes part in a Spring transaction
     *             through the connection of the data source with the Spring JDBC component.
     */
    @Deprecated
    public void setTransacted(boolean transacted) {
        this.transacted = transacted;
    }

    public boolean isResetAutoCommit() {
        return resetAutoCommit;
    }

    /**
     * Whether the producer runs each statement in a transaction of its own on the java.sql.Connection. When true, it
     * turns off the auto-commit mode of the connection (Connection.setAutoCommit(false)) if it is on, commits after the
     * statement, or rolls back when it fails, and then restores the auto-commit mode; it also commits when the
     * connection was not in auto-commit mode. With outputType=StreamList the commit, or the rollback when the exchange
     * fails, happens when the exchange is done. When false, the producer neither changes the auto-commit mode nor
     * commits or rolls back: the auto-commit mode of the connection, or a transaction manager (XA or Spring), ends the
     * transaction. A connection that takes part in a transaction of the connectionStrategy (such as a Spring
     * transaction with the spring-jdbc component) is always left to its transaction manager. Set it to false also for a
     * driver that does not support changing the auto-commit mode.
     */
    public void setResetAutoCommit(boolean resetAutoCommit) {
        this.resetAutoCommit = resetAutoCommit;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * The data source to use
     */
    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * Properties to set on each java.sql.Statement (or PreparedStatement) before it runs, by the name of its setter,
     * for example statement.maxRows (Statement.setMaxRows, the most rows the database returns, 0 = no limit),
     * statement.fetchSize (Statement.setFetchSize, the number of rows the driver fetches at a time, a hint, 0 = the
     * driver decides) or statement.queryTimeout (Statement.setQueryTimeout, in seconds, 0 = no limit). A name that is
     * not a property of the statement is ignored.
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public boolean isUseJDBC4ColumnNameAndLabelSemantics() {
        return useJDBC4ColumnNameAndLabelSemantics;
    }

    /**
     * How to get the column names, which are the keys of the row Maps and the values of the CamelJdbcColumnNames
     * header. When true, with ResultSetMetaData.getColumnLabel (JDBC 4.0: the alias of the AS clause, or else the
     * column name). When false, also with getColumnLabel, but falling back to ResultSetMetaData.getColumnName when the
     * driver throws an SQLException from getColumnLabel.
     */
    public void setUseJDBC4ColumnNameAndLabelSemantics(boolean useJDBC4ColumnNameAndLabelSemantics) {
        this.useJDBC4ColumnNameAndLabelSemantics = useJDBC4ColumnNameAndLabelSemantics;
    }

    public JdbcPrepareStatementStrategy getPrepareStatementStrategy() {
        return prepareStatementStrategy;
    }

    /**
     * A custom JdbcPrepareStatementStrategy, used with useHeadersAsParameters=true, that turns the query into the SQL
     * to prepare (the default replaces the named parameters :?name with ? placeholders) and sets the values of its
     * parameters on the PreparedStatement (the default with PreparedStatement.setObject).
     */
    public void setPrepareStatementStrategy(JdbcPrepareStatementStrategy prepareStatementStrategy) {
        this.prepareStatementStrategy = prepareStatementStrategy;
    }

    public boolean isAllowNamedParameters() {
        return allowNamedParameters;
    }

    /**
     * Whether to replace the named parameters (:?name) of the query with ? placeholders before the PreparedStatement is
     * created. When false, the query reaches the driver unchanged. Only used with useHeadersAsParameters=true.
     */
    public void setAllowNamedParameters(boolean allowNamedParameters) {
        this.allowNamedParameters = allowNamedParameters;
    }

    public boolean isUseHeadersAsParameters() {
        return useHeadersAsParameters;
    }

    /**
     * Whether to run the query as a java.sql.PreparedStatement and set the values of its parameters from the message:
     * the named parameters (:?name) from the Map in the CamelJdbcParameters header, or else from the message headers of
     * the same names, and plain ? placeholders, in order, only from the CamelJdbcParameters header (a List). When
     * false, the query runs as a plain java.sql.Statement, without parameters.
     */
    public void setUseHeadersAsParameters(boolean useHeadersAsParameters) {
        this.useHeadersAsParameters = useHeadersAsParameters;
    }

    public JdbcOutputType getOutputType() {
        return outputType;
    }

    /**
     * The body the producer returns for the ResultSet of a select. SelectList: a List with a Map of the column names
     * and values (or an outputClass bean) per row. SelectOne: the one row (a Map, an outputClass bean, or the value of
     * its only column), null when there is no row, and an SQLDataException when there is more than one. StreamList: an
     * Iterator that reads the rows from the open ResultSet, which is closed, with its Statement and Connection, when
     * the exchange is done.
     */
    public void setOutputType(JdbcOutputType outputType) {
        this.outputType = outputType;
    }

    public String getOutputClass() {
        return outputClass;
    }

    /**
     * The fully qualified name of a class to create for each row instead of a Map, with any outputType. The class is
     * created with its no-argument constructor, and each column sets the property whose name beanRowMapper maps the
     * column name to; a column without such a property fails the exchange.
     */
    public void setOutputClass(String outputClass) {
        this.outputClass = outputClass;
    }

    public BeanRowMapper getBeanRowMapper() {
        return beanRowMapper;
    }

    /**
     * A custom BeanRowMapper that maps a column name to the name of the outputClass property to set. The default
     * lower-cases the name, drops underscores and dashes, and upper-cases the letter after them: CUST_ID becomes
     * custId.
     */
    public void setBeanRowMapper(BeanRowMapper beanRowMapper) {
        this.beanRowMapper = beanRowMapper;
    }

    public boolean isUseGetBytesForBlob() {
        return this.useGetBytesForBlob;
    }

    /**
     * Whether to read the BLOB columns with ResultSet.getBytes, as a byte[], instead of with ResultSet.getBlob, as a
     * java.sql.Blob, which can be read only while the connection is open: the producer closes it before the route
     * continues (with outputType=StreamList when the exchange is done). Some databases, such as Oracle, need it. CLOB
     * columns are always read as a java.sql.Clob.
     */
    public void setUseGetBytesForBlob(boolean useGetBytesForBlob) {
        this.useGetBytesForBlob = useGetBytesForBlob;
    }

    public ConnectionStrategy getConnectionStrategy() {
        return connectionStrategy;
    }

    /**
     * A custom ConnectionStrategy that gets the java.sql.Connection from the DataSource (the default calls
     * DataSource.getConnection()) and tells whether the connection takes part in a transaction: the producer does not
     * commit or roll back such a connection, and gives it back with ConnectionStrategy.releaseConnection (the default
     * closes it). Do not set it with the spring-jdbc component, whose strategy takes part in Spring transactions.
     */
    public void setConnectionStrategy(ConnectionStrategy connectionStrategy) {
        this.connectionStrategy = connectionStrategy;
    }

    @Override
    protected String createEndpointUri() {
        return dataSourceName != null ? "jdbc:" + dataSourceName : "jdbc";
    }
}
