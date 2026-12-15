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
import org.apache.camel.util.UnsafeUriCharactersEncoder;

/**
 * Perform SQL queries using Spring JDBC.
 */
@UriEndpoint(firstVersion = "1.4.0", scheme = "sql", title = "SQL", syntax = "sql:query",
             category = { Category.DATABASE }, headersClass = SqlConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.MAP, javaType = "java.util.Map<String, Object>",
                                   dependsOn = { "outputHeader", "useIterator", "outputType" }, javaTypeOption = "outputClass",
                                   byOption = {
                                           @BodyType.When(option = "useIterator", value = "true", carriers = Carrier.MAP,
                                                          javaType = "java.util.Map<String, Object>",
                                                          javaTypeOption = "outputClass"),
                                           @BodyType.When(option = "useIterator", value = "false", carriers = Carrier.LIST),
                                           @BodyType.When(option = "outputType", value = "SelectList", carriers = Carrier.MAP,
                                                          javaType = "java.util.Map<String, Object>",
                                                          javaTypeOption = "outputClass"),
                                           @BodyType.When(option = "outputType", value = "SelectOne",
                                                          carriers = { Carrier.MAP, Carrier.VALUE },
                                                          javaTypeOption = "outputClass"),
                                           @BodyType.When(option = "outputType", value = "StreamList",
                                                          carriers = Carrier.ITERATOR) },
                                   description = "A row of the query: a Map of the column names and their values, or an"
                                                 + " object of outputClass; with useIterator=false the List of them"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The parameters of the query: a Map for the named ones, a List or an array"
                                                + " for the # ones; the query itself with useMessageBodyForSql. With batch,"
                                                + " a List or an Iterator of such parameters, one batch item each (a single"
                                                + " Map is one batch item)"),
           producerOut = @BodyType(value = { Carrier.LIST, Carrier.UNCHANGED }, dependsOn = { "outputHeader", "noop" },
                                   byOption = {
                                           @BodyType.When(option = "outputType", value = "SelectOne",
                                                          carriers = { Carrier.MAP, Carrier.VALUE, Carrier.NULL },
                                                          javaTypeOption = "outputClass"),
                                           @BodyType.When(option = "outputType", value = "StreamList",
                                                          carriers = Carrier.ITERATOR) },
                                   description = "The rows of a select: a List of Maps of the column names and their values"
                                                 + " (objects of outputClass when set)."
                                                 + " A query that is not a select leaves the body unchanged, with the count"
                                                 + " in the CamelSqlUpdateCount header"))
public class SqlEndpoint extends DefaultSqlEndpoint {

    @UriPath(description = "The SQL query to run. Use # for each positional parameter (it is replaced with the JDBC ?, as ?"
                           + " starts the options of the URI), :#name for a named parameter, :#${expression} for a Simple"
                           + " expression and :#in:name for the values of an IN list. Prefix it with file: or classpath: to"
                           + " load the query from a resource, where the lines that start with two dashes (--) are comments.")
    @Metadata(required = true, supportFileReference = true, largeInput = true, inputLanguage = "sql")
    private String query;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether a batch (batch=true) turns off auto-commit on the connection, runs the batch and commits"
                            + " it at the end (or rolls it back when it fails), then turns auto-commit on again. This can"
                            + " improve the performance of a batch a lot. Not done when the exchange is transacted, as the"
                            + " transaction commits.")
    private boolean batchAutoCommitDisabled = true;

    public SqlEndpoint() {
    }

    public SqlEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        SqlPrepareStatementStrategy prepareStrategy = getPrepareStatementStrategy() != null
                ? getPrepareStatementStrategy() : new DefaultSqlPrepareStatementStrategy(getSeparator());
        SqlProcessingStrategy proStrategy
                = getProcessingStrategy() != null ? getProcessingStrategy() : new DefaultSqlProcessingStrategy(prepareStrategy);
        SqlConsumer consumer = new SqlConsumer(this, processor, getJdbcTemplate(), query, prepareStrategy, proStrategy);
        consumer.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        consumer.setOnConsume(getOnConsume());
        consumer.setOnConsumeFailed(getOnConsumeFailed());
        consumer.setOnConsumeBatchComplete(getOnConsumeBatchComplete());
        consumer.setBreakBatchOnConsumeFail(isBreakBatchOnConsumeFail());
        consumer.setExpectedUpdateCount(getExpectedUpdateCount());
        consumer.setUseIterator(isUseIterator());
        consumer.setRouteEmptyResultSet(isRouteEmptyResultSet());
        consumer.setParametersCount(getParametersCount());
        consumer.setAlwaysPopulateStatement(isAlwaysPopulateStatement());
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        SqlPrepareStatementStrategy prepareStrategy = getPrepareStatementStrategy() != null
                ? getPrepareStatementStrategy() : new DefaultSqlPrepareStatementStrategy(getSeparator());
        SqlProducer result = new SqlProducer(
                this, query, getJdbcTemplate(), prepareStrategy, isBatch(),
                isAlwaysPopulateStatement(), isUseMessageBodyForSql());
        result.setParametersCount(getParametersCount());
        return result;
    }

    @Override
    protected String createEndpointUri() {
        // Make sure it's properly encoded
        return "sql:" + UnsafeUriCharactersEncoder.encode(query);
    }

    public String getQuery() {
        return query;
    }

    /**
     * The SQL query to run. Use # for each positional parameter (it is replaced with the JDBC ?, as ? starts the
     * options of the URI), :#name for a named parameter, :#${expression} for a Simple expression and :#in:name for the
     * values of an IN list. Prefix it with file: or classpath: to load the query from a resource, where the lines that
     * start with two dashes (--) are comments.
     */
    public void setQuery(String query) {
        this.query = query;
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
}
