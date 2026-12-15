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
package org.apache.camel.processor.aggregate.cassandra;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import com.datastax.oss.driver.api.querybuilder.delete.Delete;
import com.datastax.oss.driver.api.querybuilder.insert.Insert;
import com.datastax.oss.driver.api.querybuilder.select.Select;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.spi.AggregationRepository;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.utils.cassandra.CassandraSessionHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.utils.cassandra.CassandraUtils.append;
import static org.apache.camel.utils.cassandra.CassandraUtils.applyConsistencyLevel;
import static org.apache.camel.utils.cassandra.CassandraUtils.concat;
import static org.apache.camel.utils.cassandra.CassandraUtils.generateDelete;
import static org.apache.camel.utils.cassandra.CassandraUtils.generateInsert;
import static org.apache.camel.utils.cassandra.CassandraUtils.generateSelect;

/**
 * Implementation of {@link AggregationRepository} using Cassandra table to store exchanges. Advice: use
 * LeveledCompaction for this table and tune read/write consistency levels. Warning: Cassandra is not the best tool for
 * queuing use cases See: http://www.datastax.com/dev/blog/cassandra-anti-patterns-queues-and-queue-like-datasets
 */
@Metadata(label = "bean",
          description = "Aggregation repository that uses Cassandra table to store exchanges."
                        + " Advice: use LeveledCompaction for this table and tune read/write consistency levels.",
          annotations = { "interfaceName=org.apache.camel.spi.AggregationRepository" })
@Configurer(metadataOnly = true)
public class CassandraAggregationRepository extends ServiceSupport implements RecoverableAggregationRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(CassandraAggregationRepository.class);

    /**
     * Prefix of the aggregation key under which a completed exchange is kept, by its exchange id, until it is confirmed
     */
    private static final String RECOVERY_KEY_PREFIX = "camel-recovery:";

    private final CassandraCamelCodec exchangeCodec = new CassandraCamelCodec();

    @Metadata(description = "The Cassandra session (CqlSession) used to access the table.", required = true)
    private CassandraSessionHolder session;
    @Metadata(description = "Name of the Cassandra table that holds the exchanges. Camel does not create the table.",
              defaultValue = "CAMEL_AGGREGATION")
    private String table = "CAMEL_AGGREGATION";
    @Metadata(description = "Name of the column that holds the exchange id.", defaultValue = "EXCHANGE_ID")
    private String exchangeIdColumn = "EXCHANGE_ID";
    @Metadata(description = "Name of the blob column that holds the serialized exchange.", defaultValue = "EXCHANGE")
    private String exchangeColumn = "EXCHANGE";
    @Metadata(description = "Fixed values of the leading primary key columns (all the pkColumns except the last), separated by"
                            + " comma, for example to keep several repositories in one table.",
              displayName = "Prefix Primary Key Values", javaType = "java.lang.String")
    private Object[] prefixPKValues = new Object[0];
    @Metadata(description = "Names of the primary key columns, separated by comma. The last column holds the correlation key of"
                            + " the aggregation; the columns before it take the prefixPKValues.",
              displayName = "Primary Key Columns",
              javaType = "java.lang.String", defaultValue = "KEY")
    private String[] pkColumns = { "KEY" };
    @Metadata(description = "Time to live in seconds used for inserts", displayName = "Time to Live")
    private Integer ttl;
    @Metadata(description = "Consistency level of the statements that write to the table. When not set, the consistency level of"
                            + " the driver configuration is used (LOCAL_ONE by default).",
              enums = "ANY,ONE,TWO,THREE,QUORUM,ALL,LOCAL_ONE,LOCAL_QUORUM,EACH_QUORUM,SERIAL,LOCAL_SERIAL")
    private ConsistencyLevel writeConsistencyLevel;
    @Metadata(description = "Consistency level of the statements that read from the table. When not set, the consistency level of"
                            + " the driver configuration is used (LOCAL_ONE by default).",
              enums = "ANY,ONE,TWO,THREE,QUORUM,ALL,LOCAL_ONE,LOCAL_QUORUM,EACH_QUORUM,SERIAL,LOCAL_SERIAL")
    private ConsistencyLevel readConsistencyLevel;

    private PreparedStatement insertStatement;
    private PreparedStatement selectStatement;
    private PreparedStatement deleteStatement;
    /**
     * Prepared statement used to get exchangeIds and exchange ids
     */
    private PreparedStatement selectKeyIdStatement;

    @Metadata(description = "Interval in milliseconds between the background scans for completed exchanges to recover. Must be a"
                            + " positive number when useRecovery is enabled.",
              defaultValue = "5000")
    private long recoveryInterval = 5000;
    @Metadata(description = "Whether the aggregator recovers the completed exchanges whose processing failed or was never"
                            + " confirmed: they are kept in the repository until confirmed, and a background task sends them again.",
              defaultValue = "true")
    private boolean useRecovery = true;
    @Metadata(description = "Endpoint URI that a recovered exchange is sent to once it has failed maximumRedeliveries recovery"
                            + " attempts; it is then confirmed and not recovered again.")
    private String deadLetterUri;
    @Metadata(description = "Maximum number of recovery attempts of a completed exchange, after which it is sent to the"
                            + " deadLetterUri. Must be a positive number when deadLetterUri is set; 0 means no limit.")
    private int maximumRedeliveries;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to also store the headers whose values are other Serializable Java objects. By default only"
                            + " header values of simple types such as String, numbers, Boolean and Date are stored, and the others"
                            + " are left out.")
    private boolean allowSerializedHeaders;

    /**
     * Default deserialization filter. Denies {@code java.net.**} and otherwise allows {@code java.**} and
     * {@code org.apache.camel.**}; applies JEP-290 graph-shape limits ({@code maxdepth}, {@code maxrefs},
     * {@code maxbytes}) as defense-in-depth against resource-exhaustion payloads.
     */
    static final String DEFAULT_DESERIALIZATION_FILTER
            = "!java.net.**;java.**;org.apache.camel.**;maxdepth=20;maxrefs=10000;maxbytes=10485760;!*";

    @Metadata(label = "security", defaultValue = DEFAULT_DESERIALIZATION_FILTER,
              description = "Sets a deserialization filter while reading Object from Aggregation Repository. By default the filter denies"
                            + " java.net.** (to avoid classes whose hash/equals methods perform network I/O) and otherwise allows all java"
                            + " packages and subpackages and all org.apache.camel packages and subpackages, while the remaining will be"
                            + " blacklisted and not deserialized. It also applies JEP-290 graph-shape limits (maxdepth, maxrefs, maxbytes)"
                            + " as defense-in-depth against resource-exhaustion payloads. This parameter should be customized if you're"
                            + " using classes you trust to be deserialized.")
    private String deserializationFilter = DEFAULT_DESERIALIZATION_FILTER;

    public CassandraAggregationRepository() {
    }

    public CassandraAggregationRepository(CqlSession session) {
        this.session = new CassandraSessionHolder(session);
    }

    /**
     * Generate primary key values from aggregation key.
     */
    protected Object[] getPKValues(String key) {
        return append(prefixPKValues, key);
    }

    /**
     * Get aggregation key column name.
     */
    private String getKeyColumn() {
        return pkColumns[pkColumns.length - 1];
    }

    private String[] getAllColumns() {
        return append(pkColumns, exchangeIdColumn, exchangeColumn);
    }
    // --------------------------------------------------------------------------
    // Service support

    @Override
    protected void doStart() throws Exception {
        session.start();
        initInsertStatement();
        initSelectStatement();
        initDeleteStatement();
        initSelectKeyIdStatement();
    }

    @Override
    protected void doStop() throws Exception {
        session.stop();
    }

    // -------------------------------------------------------------------------
    // Add exchange to repository

    private void initInsertStatement() {
        Insert insert = generateInsert(table, getAllColumns(), false, ttl);
        SimpleStatement statement = applyConsistencyLevel(insert.build(), writeConsistencyLevel);
        LOGGER.debug("Generated Insert {}", statement);
        insertStatement = getSession().prepare(statement);
    }

    /**
     * Insert or update exchange in aggregation table.
     */
    @Override
    public Exchange add(CamelContext camelContext, String key, Exchange exchange) {
        insert(key, exchange);
        return exchange;
    }

    private void insert(String key, Exchange exchange) {
        final Object[] idValues = getPKValues(key);
        LOGGER.debug("Inserting key {} exchange {}", idValues, exchange);
        try {
            ByteBuffer marshalledExchange = exchangeCodec.marshallExchange(exchange, allowSerializedHeaders);
            Object[] cqlParams = concat(idValues, new Object[] { exchange.getExchangeId(), marshalledExchange });
            getSession().execute(insertStatement.bind(cqlParams));
        } catch (IOException iOException) {
            throw new CassandraAggregationException("Failed to write exchange", exchange, iOException);
        }
    }

    // -------------------------------------------------------------------------
    // Get exchange from repository

    protected void initSelectStatement() {
        Select select = generateSelect(table, getAllColumns(), pkColumns);
        SimpleStatement statement = applyConsistencyLevel(select.build(), readConsistencyLevel);
        LOGGER.debug("Generated Select {}", statement);
        selectStatement = getSession().prepare(statement);
    }

    /**
     * Get exchange from aggregation table by aggregation key.
     */
    @Override
    public Exchange get(CamelContext camelContext, String key) {
        Object[] pkValues = getPKValues(key);
        LOGGER.debug("Selecting key {}", pkValues);
        Row row = getSession().execute(selectStatement.bind(pkValues)).one();
        Exchange exchange = null;
        if (row != null) {
            try {
                exchange = exchangeCodec.unmarshallExchange(camelContext, row.getByteBuffer(exchangeColumn),
                        deserializationFilter);
            } catch (IOException iOException) {
                throw new CassandraAggregationException("Failed to read exchange", exchange, iOException);
            } catch (ClassNotFoundException classNotFoundException) {
                throw new CassandraAggregationException("Failed to read exchange", exchange, classNotFoundException);
            }
        }
        return exchange;
    }

    // -------------------------------------------------------------------------
    // Confirm exchange in repository

    /**
     * Remove the completed exchange kept for recovery.
     */
    @Override
    public void confirm(CamelContext camelContext, String exchangeId) {
        if (useRecovery) {
            Object[] idValues = getPKValues(recoveryKey(exchangeId));
            LOGGER.debug("Deleting key {}", (Object) idValues);
            getSession().execute(deleteStatement.bind(idValues));
        }
    }

    // -------------------------------------------------------------------------
    // Remove exchange from repository

    private void initDeleteStatement() {
        Delete delete = generateDelete(table, pkColumns, false);
        SimpleStatement statement = applyConsistencyLevel(delete.build(), writeConsistencyLevel);
        LOGGER.debug("Generated Delete {}", statement);
        deleteStatement = getSession().prepare(statement);
    }

    /**
     * Remove exchange by aggregation key from aggregation table.
     */
    @Override
    public void remove(CamelContext camelContext, String key, Exchange exchange) {
        if (useRecovery) {
            // the aggregation is complete but the exchange has not been processed yet, so keep it under its exchange
            // id until it is confirmed, so the recover task can pick it up. This is the given exchange, as the stored
            // one does not contain the exchange that completed the aggregation. It is written before the aggregation
            // is deleted, so a failure in between does not lose it.
            insert(recoveryKey(exchange.getExchangeId()), exchange);
        }
        Object[] idValues = getPKValues(key);
        LOGGER.debug("Deleting key {}", (Object) idValues);
        getSession().execute(deleteStatement.bind(idValues));
    }

    // -------------------------------------------------------------------------
    private void initSelectKeyIdStatement() {
        Select select = generateSelect(table, new String[] { getKeyColumn(), exchangeIdColumn }, // Key
                // +
                // Exchange
                // Id
                // columns
                pkColumns, pkColumns.length - 1); // Where
        // fixed
        // PK
        // columns
        SimpleStatement statement = applyConsistencyLevel(select.build(), readConsistencyLevel);
        LOGGER.debug("Generated Select keys {}", statement);
        selectKeyIdStatement = getSession().prepare(statement);
    }

    protected List<Row> selectKeyIds() {
        LOGGER.debug("Selecting keys {}", getPrefixPKValues());
        return getSession().execute(selectKeyIdStatement.bind(getPrefixPKValues())).all();
    }

    /**
     * Get the aggregation keys of the aggregations in progress from aggregation table.
     */
    @Override
    public Set<String> getKeys() {
        List<Row> rows = selectKeyIds();
        Set<String> keys = new HashSet<>(rows.size());
        String keyColumnName = getKeyColumn();
        for (Row row : rows) {
            String key = row.getString(keyColumnName);
            if (!isRecoveryKey(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * Get exchange IDs to be recovered
     *
     * @return Exchange IDs
     */
    @Override
    public Set<String> scan(CamelContext camelContext) {
        if (!useRecovery) {
            return Collections.emptySet();
        }
        List<Row> rows = selectKeyIds();
        Set<String> exchangeIds = new HashSet<>();
        String keyColumnName = getKeyColumn();
        for (Row row : rows) {
            String key = row.getString(keyColumnName);
            if (isRecoveryKey(key)) {
                exchangeIds.add(key.substring(RECOVERY_KEY_PREFIX.length()));
            }
        }
        return exchangeIds;
    }

    /**
     * Get the completed exchange kept for recovery by exchange ID.
     */
    @Override
    public Exchange recover(CamelContext camelContext, String exchangeId) {
        return useRecovery ? get(camelContext, recoveryKey(exchangeId)) : null;
    }

    private static String recoveryKey(String exchangeId) {
        return RECOVERY_KEY_PREFIX + exchangeId;
    }

    private static boolean isRecoveryKey(String key) {
        return key != null && key.startsWith(RECOVERY_KEY_PREFIX);
    }

    // -------------------------------------------------------------------------
    // Getters and Setters

    public CqlSession getSession() {
        return session.getSession();
    }

    public void setSession(CqlSession session) {
        this.session = new CassandraSessionHolder(session);
    }

    public String getTable() {
        return table;
    }

    public void setTable(String table) {
        this.table = table;
    }

    public Object[] getPrefixPKValues() {
        return prefixPKValues;
    }

    public void setPrefixPKValues(Object... prefixPKValues) {
        this.prefixPKValues = prefixPKValues;
    }

    public String[] getPKColumns() {
        return pkColumns;
    }

    public void setPKColumns(String... pkColumns) {
        this.pkColumns = pkColumns;
    }

    public String getExchangeIdColumn() {
        return exchangeIdColumn;
    }

    public void setExchangeIdColumn(String exchangeIdColumn) {
        this.exchangeIdColumn = exchangeIdColumn;
    }

    public ConsistencyLevel getWriteConsistencyLevel() {
        return writeConsistencyLevel;
    }

    public void setWriteConsistencyLevel(ConsistencyLevel writeConsistencyLevel) {
        this.writeConsistencyLevel = writeConsistencyLevel;
    }

    public ConsistencyLevel getReadConsistencyLevel() {
        return readConsistencyLevel;
    }

    public void setReadConsistencyLevel(ConsistencyLevel readConsistencyLevel) {
        this.readConsistencyLevel = readConsistencyLevel;
    }

    public String getExchangeColumn() {
        return exchangeColumn;
    }

    public void setExchangeColumn(String exchangeColumnName) {
        this.exchangeColumn = exchangeColumnName;
    }

    public Integer getTtl() {
        return ttl;
    }

    public void setTtl(Integer ttl) {
        this.ttl = ttl;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    @Override
    public void setRecoveryInterval(long interval, TimeUnit timeUnit) {
        this.recoveryInterval = timeUnit.toMillis(interval);
    }

    @Override
    public void setRecoveryInterval(long recoveryInterval) {
        this.recoveryInterval = recoveryInterval;
    }

    @Override
    public boolean isUseRecovery() {
        return useRecovery;
    }

    @Override
    public void setUseRecovery(boolean useRecovery) {
        this.useRecovery = useRecovery;
    }

    @Override
    public String getDeadLetterUri() {
        return deadLetterUri;
    }

    @Override
    public void setDeadLetterUri(String deadLetterUri) {
        this.deadLetterUri = deadLetterUri;
    }

    @Override
    public int getMaximumRedeliveries() {
        return maximumRedeliveries;
    }

    @Override
    public void setMaximumRedeliveries(int maximumRedeliveries) {
        this.maximumRedeliveries = maximumRedeliveries;
    }

    public boolean isAllowSerializedHeaders() {
        return allowSerializedHeaders;
    }

    public void setAllowSerializedHeaders(boolean allowSerializedHeaders) {
        this.allowSerializedHeaders = allowSerializedHeaders;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }
}
