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
package org.apache.camel.processor.keyvalue.jdbc;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.sql.DataSource;

import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A JDBC-based implementation of {@link KeyValueRepository} that stores entries in a database table.
 * <p/>
 * Values are serialized using Java object serialization and stored as BLOB. Each entry may optionally have a
 * time-to-live (TTL); expired entries are lazily evicted on access and during {@link #keys()} scans.
 * <p/>
 * The table is created automatically on startup if it does not already exist (controlled by
 * {@link #setCreateTableIfNotExists(boolean)}).
 *
 * @since 4.23
 */
@Metadata(label = "bean",
          description = "Key-value repository that stores the entries in a database table, with an optional time to live per"
                        + " entry.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "JDBC based key-value repository")
public class JdbcKeyValueRepository extends ServiceSupport implements KeyValueRepository {

    protected static final String DEFAULT_TABLENAME = "CAMEL_KEYVALUE";
    protected static final String DEFAULT_TABLE_EXISTS_STRING = "SELECT 1 FROM CAMEL_KEYVALUE WHERE 1 = 0";
    protected static final String DEFAULT_CREATE_STRING
            = "CREATE TABLE CAMEL_KEYVALUE (ITEM_KEY VARCHAR(512) NOT NULL, ITEM_VALUE BLOB NOT NULL, "
              + "EXPIRES_AT BIGINT NOT NULL DEFAULT 0, PRIMARY KEY (ITEM_KEY))";
    protected static final String DEFAULT_SELECT_STRING
            = "SELECT ITEM_VALUE, EXPIRES_AT FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ?";
    protected static final String DEFAULT_INSERT_STRING
            = "INSERT INTO CAMEL_KEYVALUE (ITEM_KEY, ITEM_VALUE, EXPIRES_AT) VALUES (?, ?, ?)";
    protected static final String DEFAULT_DELETE_STRING = "DELETE FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ?";
    protected static final String DEFAULT_CLEAR_STRING = "DELETE FROM CAMEL_KEYVALUE";
    protected static final String DEFAULT_SELECT_KEYS_STRING
            = "SELECT ITEM_KEY FROM CAMEL_KEYVALUE WHERE EXPIRES_AT = 0 OR EXPIRES_AT > ?";
    protected static final String DEFAULT_DELETE_EXPIRED_STRING
            = "DELETE FROM CAMEL_KEYVALUE WHERE EXPIRES_AT > 0 AND EXPIRES_AT <= ?";
    protected static final String DEFAULT_UPDATE_IF_VALUE_STRING
            = "UPDATE CAMEL_KEYVALUE SET ITEM_VALUE = ?, EXPIRES_AT = ? WHERE ITEM_KEY = ? AND ITEM_VALUE = ?"
              + " AND (EXPIRES_AT = 0 OR EXPIRES_AT > ?)";
    protected static final String DEFAULT_DELETE_IF_VALUE_STRING
            = "DELETE FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ? AND ITEM_VALUE = ? AND (EXPIRES_AT = 0 OR EXPIRES_AT > ?)";
    protected static final String DEFAULT_DELETE_IF_EXPIRED_STRING
            = "DELETE FROM CAMEL_KEYVALUE WHERE ITEM_KEY = ? AND EXPIRES_AT > 0 AND EXPIRES_AT <= ?";

    // how many transactions putIfAbsent may use when concurrent inserts of the same key keep failing
    private static final int PUT_IF_ABSENT_ATTEMPTS = 3;

    private static final Logger LOG = LoggerFactory.getLogger(JdbcKeyValueRepository.class);

    @Metadata(description = "The Spring JdbcTemplate that runs the SQL statements against the database.", required = true)
    private JdbcTemplate jdbcTemplate;
    @Metadata(description = "The Spring TransactionTemplate that runs each operation of the repository in a transaction.",
              required = true)
    private TransactionTemplate transactionTemplate;
    private DataSource dataSource;

    @Metadata(description = "Name of the database table that holds the entries. When set, the SQL statements are the default ones"
                            + " with this table name, in place of any custom statement.",
              defaultValue = "CAMEL_KEYVALUE")
    private String tableName;
    @Metadata(description = "Whether to create the table in the database if none exists on startup", defaultValue = "true")
    private boolean createTableIfNotExists = true;

    @Metadata(label = "advanced",
              description = "SQL statement run on startup to check that the table exists; the table counts as missing when the"
                            + " statement fails.")
    private String tableExistsString = DEFAULT_TABLE_EXISTS_STRING;
    @Metadata(label = "advanced",
              description = "SQL statement that creates the table, run on startup when createTableIfNotExists is enabled and the"
                            + " table does not exist.")
    private String createString = DEFAULT_CREATE_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for selecting a value by key")
    private String selectString = DEFAULT_SELECT_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for inserting a new entry")
    private String insertString = DEFAULT_INSERT_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for deleting an entry by key")
    private String deleteString = DEFAULT_DELETE_STRING;
    @Metadata(label = "advanced", description = "SQL query to delete all entries from the table")
    private String clearString = DEFAULT_CLEAR_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for selecting all non-expired keys")
    private String selectKeysString = DEFAULT_SELECT_KEYS_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for deleting expired entries")
    private String deleteExpiredString = DEFAULT_DELETE_EXPIRED_STRING;
    @Metadata(label = "advanced",
              description = "SQL query to use for conditional update (CAS replace) of an entry that has not expired")
    private String updateIfValueString = DEFAULT_UPDATE_IF_VALUE_STRING;
    @Metadata(label = "advanced",
              description = "SQL query to use for conditional delete (CAS delete) of an entry that has not expired")
    private String deleteIfValueString = DEFAULT_DELETE_IF_VALUE_STRING;
    @Metadata(label = "advanced", description = "SQL query to use for deleting an entry by key only if it has expired")
    private String deleteIfExpiredString = DEFAULT_DELETE_IF_EXPIRED_STRING;
    @Metadata(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied when deserializing"
                            + " values read back from the repository. When not set, the JVM-wide jdk.serialFilter is"
                            + " used if present; otherwise a conservative default filter denying java.net.* and"
                            + " otherwise allowing java.*, javax.* and org.apache.camel.* packages is applied. Widen"
                            + " this pattern when storing instances of your own classes in the repository.")
    private String deserializationFilter;

    /**
     * Creates a new JDBC key-value repository. A {@link DataSource} or {@link JdbcTemplate} must be set before
     * initialization.
     */
    public JdbcKeyValueRepository() {
    }

    /**
     * Creates a new JDBC key-value repository using the given data source. A {@link JdbcTemplate} and
     * {@link TransactionTemplate} will be created automatically during initialization.
     *
     * @param dataSource the data source to use
     */
    public JdbcKeyValueRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Creates a new JDBC key-value repository using the given JDBC template and transaction template.
     *
     * @param jdbcTemplate        the JDBC template for database access
     * @param transactionTemplate the transaction template for transactional operations
     */
    public JdbcKeyValueRepository(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Creates a {@link TransactionTemplate} from the given data source with {@code PROPAGATION_REQUIRED}.
     *
     * @param  dataSource the data source to create the transaction template from
     * @return            a configured transaction template
     */
    protected static TransactionTemplate createTransactionTemplate(DataSource dataSource) {
        TransactionTemplate transactionTemplate = new TransactionTemplate();
        transactionTemplate.setTransactionManager(new DataSourceTransactionManager(dataSource));
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return transactionTemplate;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (dataSource != null && jdbcTemplate == null) {
            jdbcTemplate = new JdbcTemplate(dataSource);
            jdbcTemplate.afterPropertiesSet();
        }
        if (dataSource != null && transactionTemplate == null) {
            transactionTemplate = createTransactionTemplate(dataSource);
        }

        if (tableName != null) {
            // update query strings from default table name to the custom table name
            tableExistsString = DEFAULT_TABLE_EXISTS_STRING.replace(DEFAULT_TABLENAME, tableName);
            createString = DEFAULT_CREATE_STRING.replace(DEFAULT_TABLENAME, tableName);
            selectString = DEFAULT_SELECT_STRING.replace(DEFAULT_TABLENAME, tableName);
            insertString = DEFAULT_INSERT_STRING.replace(DEFAULT_TABLENAME, tableName);
            deleteString = DEFAULT_DELETE_STRING.replace(DEFAULT_TABLENAME, tableName);
            clearString = DEFAULT_CLEAR_STRING.replace(DEFAULT_TABLENAME, tableName);
            selectKeysString = DEFAULT_SELECT_KEYS_STRING.replace(DEFAULT_TABLENAME, tableName);
            deleteExpiredString = DEFAULT_DELETE_EXPIRED_STRING.replace(DEFAULT_TABLENAME, tableName);
            updateIfValueString = DEFAULT_UPDATE_IF_VALUE_STRING.replace(DEFAULT_TABLENAME, tableName);
            deleteIfValueString = DEFAULT_DELETE_IF_VALUE_STRING.replace(DEFAULT_TABLENAME, tableName);
            deleteIfExpiredString = DEFAULT_DELETE_IF_EXPIRED_STRING.replace(DEFAULT_TABLENAME, tableName);
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        boolean tableExists = transactionTemplate.execute(status -> {
            try {
                // we will receive an exception if the table doesn't exist or we cannot access it
                jdbcTemplate.execute(getTableExistsString());
                LOG.debug("Expected table for JdbcKeyValueRepository exists");
                return true;
            } catch (DataAccessException e) {
                LOG.debug("Expected table for JdbcKeyValueRepository does not exist");
                return false;
            }
        });

        if (!tableExists && createTableIfNotExists) {
            transactionTemplate.executeWithoutResult(status -> {
                try {
                    LOG.debug("Creating table for JdbcKeyValueRepository because it doesn't exist...");
                    jdbcTemplate.execute(getCreateString());
                    LOG.info("Table created with query '{}'", getCreateString());
                } catch (DataAccessException dae) {
                    LOG.error(
                            "Can't create table for JdbcKeyValueRepository with query '{}' because of: {}. "
                              + "This may be a permissions problem. Please create this table and try again.",
                            getCreateString(), dae.getMessage());
                    throw dae;
                }
            });
        }
    }

    @Override
    protected void doStop() throws Exception {
        // noop
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public Object get(String key) {
        return transactionTemplate.execute(status -> doGet(key));
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public Object put(String key, Object value, Duration ttl) {
        return transactionTemplate.execute(status -> {
            Object oldValue = doGet(key);
            // delete any existing row (whether expired or not)
            jdbcTemplate.update(getDeleteString(), key);
            // insert the new row
            long expiresAt = toExpiresAt(ttl);
            jdbcTemplate.update(getInsertString(), key, KeyValueRepositoryHelper.serialize(value), expiresAt);
            return oldValue;
        });
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        return transactionTemplate.execute(status -> {
            Object oldValue = doGet(key);
            jdbcTemplate.update(getDeleteString(), key);
            return oldValue;
        });
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        Boolean result = transactionTemplate.execute(status -> doGet(key) != null);
        return result != null && result;
    }

    @Override
    public Set<String> keys() {
        return transactionTemplate.execute(status -> {
            // first delete expired entries
            long now = System.currentTimeMillis();
            jdbcTemplate.update(getDeleteExpiredString(), now);
            // then select all non-expired keys
            List<String> keyList = jdbcTemplate.queryForList(getSelectKeysString(), String.class, now);
            return Collections.unmodifiableSet(new LinkedHashSet<>(keyList));
        });
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(getClearString()));
    }

    /**
     * Stores the value only if no non-expired entry exists for the key. The primary key of the table decides between
     * concurrent callers: when the INSERT fails with a duplicate key, the transaction is rolled back and the key is
     * read again in a new transaction, which returns the value stored by the other caller, or inserts again if that
     * entry has been deleted meanwhile.
     *
     * @throws DuplicateKeyException if the INSERT failed in all attempts, or at once in a transaction of the caller
     */
    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        byte[] bytes = KeyValueRepositoryHelper.serialize(value);
        boolean[] joined = { false };
        for (int attempt = 1;; attempt++) {
            try {
                return transactionTemplate.execute(status -> {
                    joined[0] = status.hasTransaction() && !status.isNewTransaction();
                    // check if a non-expired entry already exists
                    Object existing = doGet(key);
                    if (existing != null) {
                        return existing;
                    }
                    // attempt to insert
                    long expiresAt = toExpiresAt(ttl);
                    jdbcTemplate.update(getInsertString(), key, bytes, expiresAt);
                    return null;
                });
            } catch (DuplicateKeyException e) {
                // another thread/node inserted the key: read it again in a new transaction, as the failed one may
                // not see that entry (REPEATABLE READ) or the entry may be deleted meanwhile
                if (joined[0] || attempt >= PUT_IF_ABSENT_ATTEMPTS) {
                    throw e;
                }
                LOG.debug("Concurrent insert race for key '{}' -- reading it again in a new transaction", key);
            }
        }
    }

    /**
     * Atomically replaces the value for {@code key} only if the current stored value equals {@code expectedOldValue}.
     * An entry that has expired is not replaced, as {@link #get(String)} does not return it either.
     * <p/>
     * The comparison is performed on the serialized (byte[]) representation of the values. This works correctly for
     * well-behaved {@link java.io.Serializable} types whose serialized form is deterministic (i.e. two independently
     * serialized instances of the same logical value produce identical bytes). Classes that override
     * {@code writeObject} with non-deterministic output (e.g. including timestamps or random salts) will not compare
     * correctly and should not be used as expected values.
     *
     * @param  key              the key whose value should be conditionally replaced
     * @param  expectedOldValue the value that must currently be stored (compared by serialized bytes)
     * @param  newValue         the new value to store if the condition is met
     * @param  ttl              the time-to-live for the new entry, or {@code null} / zero for no expiry
     * @return                  {@code true} if the value was replaced, {@code false} if the current value did not match
     *                          or has expired
     */
    @Override
    public boolean replace(String key, Object expectedOldValue, Object newValue, Duration ttl) {
        Boolean result = transactionTemplate.execute(status -> {
            long expiresAt = toExpiresAt(ttl);
            byte[] newBytes = KeyValueRepositoryHelper.serialize(newValue);
            byte[] expectedBytes = KeyValueRepositoryHelper.serialize(expectedOldValue);
            int updated = jdbcTemplate.update(getUpdateIfValueString(), newBytes, expiresAt, key, expectedBytes,
                    System.currentTimeMillis());
            return updated > 0;
        });
        return result != null && result;
    }

    /**
     * Atomically deletes the entry for {@code key} only if the current stored value equals {@code expectedValue}. An
     * entry that has expired is not deleted by this method, as {@link #get(String)} does not return it either.
     * <p/>
     * The comparison is performed on the serialized (byte[]) representation of the value. See the note on
     * {@link #replace(String, Object, Object, Duration)} for caveats about non-deterministic serialization.
     *
     * @param  key           the key to conditionally delete
     * @param  expectedValue the value that must currently be stored (compared by serialized bytes)
     * @return               {@code true} if the entry was deleted, {@code false} if the current value did not match or
     *                       has expired
     */
    @Override
    public boolean delete(String key, Object expectedValue) {
        Boolean result = transactionTemplate.execute(status -> {
            byte[] expectedBytes = KeyValueRepositoryHelper.serialize(expectedValue);
            int deleted = jdbcTemplate.update(getDeleteIfValueString(), key, expectedBytes, System.currentTimeMillis());
            return deleted > 0;
        });
        return result != null && result;
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        return keys().size();
    }

    /**
     * Internal get that reads the value for the given key within the current transaction. If the entry has expired, it
     * is deleted, unless it has been stored again meanwhile, and {@code null} is returned.
     *
     * @param  key the key to look up
     * @return     the deserialized value, or {@code null} if not found or expired
     */
    private Object doGet(String key) {
        try {
            // Use a single-element array as the expired flag.
            // The DELETE for expired rows is performed after queryForObject returns so that we
            // do not execute a statement while the ResultSet for the SELECT is still open (some
            // JDBC drivers dislike that).
            final boolean[] expired = { false };
            final long now = System.currentTimeMillis();
            Object value = jdbcTemplate.queryForObject(getSelectString(), (rs, rowNum) -> {
                byte[] bytes = rs.getBytes(1);
                long expiresAt = rs.getLong(2);
                if (expiresAt > 0 && now >= expiresAt) {
                    expired[0] = true;
                    return null;
                }
                return KeyValueRepositoryHelper.deserialize(bytes, deserializationFilter);
            }, key);
            if (expired[0]) {
                // delete the row only if it is still expired: another transaction may have stored the key again
                // since it was read, and that entry must be kept
                jdbcTemplate.update(getDeleteIfExpiredString(), key, now);
                return null;
            }
            return value;
        } catch (EmptyResultDataAccessException e) {
            return null;
        }
    }

    private static long toExpiresAt(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return 0;
        }
        return KeyValueRepositoryHelper.expiresAt(ttl);
    }

    // ---- Getters and Setters ----

    @ManagedAttribute(description = "The name of the database table")
    public String getTableName() {
        return tableName;
    }

    /**
     * To use a custom table name instead of the default name: CAMEL_KEYVALUE
     */
    public void setTableName(String tableName) {
        this.tableName = tableName;
    }

    @ManagedAttribute(description = "Whether to create the table if it does not exist on startup")
    public boolean isCreateTableIfNotExists() {
        return createTableIfNotExists;
    }

    public void setCreateTableIfNotExists(boolean createTableIfNotExists) {
        this.createTableIfNotExists = createTableIfNotExists;
    }

    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }

    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public TransactionTemplate getTransactionTemplate() {
        return transactionTemplate;
    }

    public void setTransactionTemplate(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public String getTableExistsString() {
        return tableExistsString;
    }

    public void setTableExistsString(String tableExistsString) {
        this.tableExistsString = tableExistsString;
    }

    public String getCreateString() {
        return createString;
    }

    public void setCreateString(String createString) {
        this.createString = createString;
    }

    public String getSelectString() {
        return selectString;
    }

    public void setSelectString(String selectString) {
        this.selectString = selectString;
    }

    public String getInsertString() {
        return insertString;
    }

    public void setInsertString(String insertString) {
        this.insertString = insertString;
    }

    public String getDeleteString() {
        return deleteString;
    }

    public void setDeleteString(String deleteString) {
        this.deleteString = deleteString;
    }

    public String getClearString() {
        return clearString;
    }

    public void setClearString(String clearString) {
        this.clearString = clearString;
    }

    public String getSelectKeysString() {
        return selectKeysString;
    }

    public void setSelectKeysString(String selectKeysString) {
        this.selectKeysString = selectKeysString;
    }

    public String getDeleteExpiredString() {
        return deleteExpiredString;
    }

    public void setDeleteExpiredString(String deleteExpiredString) {
        this.deleteExpiredString = deleteExpiredString;
    }

    public String getUpdateIfValueString() {
        return updateIfValueString;
    }

    public void setUpdateIfValueString(String updateIfValueString) {
        this.updateIfValueString = updateIfValueString;
    }

    public String getDeleteIfValueString() {
        return deleteIfValueString;
    }

    public void setDeleteIfValueString(String deleteIfValueString) {
        this.deleteIfValueString = deleteIfValueString;
    }

    public String getDeleteIfExpiredString() {
        return deleteIfExpiredString;
    }

    public void setDeleteIfExpiredString(String deleteIfExpiredString) {
        this.deleteIfExpiredString = deleteIfExpiredString;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an {@link java.io.ObjectInputFilter} pattern (same syntax as {@code jdk.serialFilter}) applied when
     * deserializing values read back from the repository. When not set, the JVM-wide {@code jdk.serialFilter} is used
     * if present, otherwise a conservative default filter is applied. Widen this pattern when storing instances of your
     * own classes in the repository.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }
}
