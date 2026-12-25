package org.apache.camel.component.debezium.postgres.configuration;

import javax.annotation.processing.Generated;
import io.debezium.config.Configuration;
import io.debezium.connector.postgresql.PostgresConnector;
import org.apache.camel.component.debezium.configuration.ConfigurationValidation;
import org.apache.camel.component.debezium.configuration.EmbeddedDebeziumConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Generated("org.apache.camel.maven.GenerateConnectorConfigMojo")
@UriParams
public class PostgresConnectorEmbeddedDebeziumConfiguration
        extends
            EmbeddedDebeziumConfiguration {

    private static final String LABEL_NAME = "consumer,postgres";
    @UriParam(label = LABEL_NAME, description = "Controls how the connector holds locks on tables while performing the schema snapshot. The 'shared' which means the connector will hold a table lock that prevents exclusive table access for just the initial portion of the snapshot while the database schemas and other metadata are being read. The remaining work in a snapshot involves selecting all rows from each table, and this is done using a flashback query that requires no locks. However, in some cases it may be desirable to avoid locks entirely which can be done by specifying 'none'. This mode is only safe to use if no schema changes are happening while the snapshot is taken.", defaultValue = "none")
    private String snapshotLockingMode = "none";
    @UriParam(label = LABEL_NAME, description = "A semicolon-separated list of expressions that match fully-qualified tables and column(s) to be used as message key. Each expression must match the pattern '{fully-qualified table name}:{key columns}', where the table names could be defined as (DB_NAME.TABLE_NAME) or (SCHEMA_NAME.TABLE_NAME), depending on the specific connector, and the key columns are a comma-separated list of columns representing the custom key. For any table without an explicit key configuration the table's primary key column(s) will be used as message key. Example: dbserver1.inventory.orderlines:orderId,orderLineId;dbserver1.inventory.orders:id")
    private String messageKeyColumns;
    @UriParam(label = LABEL_NAME, description = "Class to make transaction context & transaction struct/schemas", defaultValue = "io.debezium.pipeline.txmetadata.DefaultTransactionMetadataFactory")
    private String transactionMetadataFactory = "io.debezium.pipeline.txmetadata.DefaultTransactionMetadataFactory";
    @UriParam(label = LABEL_NAME, description = "When true, the SSRF guard permits notification URLs that resolve to loopback, site-local or link-local addresses (e.g. an in-cluster Service). Defaults to false so only public addresses are allowed.", defaultValue = "false")
    private boolean notificationHttpAllowPrivateNetworks = false;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of key-value pairs that are appended to the MBean object name. Keys must be valid JMX ObjectName property keys. For example: k1=v1,k2=v2")
    private String customMetricTags;
    @UriParam(label = LABEL_NAME, description = "The name of the Postgres 10+ publication used for streaming changes from a plugin. Defaults to 'dbz_publication'", defaultValue = "dbz_publication")
    private String publicationName = "dbz_publication";
    @UriParam(label = LABEL_NAME, description = "Connect and read timeout, in milliseconds, for HTTP notification delivery.", defaultValue = "5s", javaType = "java.time.Duration")
    private int notificationHttpTimeoutMs = 5000;
    @UriParam(label = LABEL_NAME, description = "List of channels names that are enabled. Source channel is enabled by default", defaultValue = "source")
    private String signalEnabledChannels = "source";
    @UriParam(label = LABEL_NAME, description = "Duration to sleep for after encountering an error emitting a window event, given in milliseconds. Defaults to 10 seconds.", defaultValue = "10s", javaType = "java.time.Duration")
    private long signalEmitFailureBackoffMs = 10000;
    @UriParam(label = LABEL_NAME, description = "Specify the conditions that trigger a refresh of the in-memory schema for a table. 'columns_diff' (the default) is the safest mode, ensuring the in-memory schema stays in-sync with the database table's schema at all times. 'columns_diff_exclude_unchanged_toast' instructs the connector to refresh the in-memory schema cache if there is a discrepancy between it and the schema derived from the incoming message, unless unchanged TOASTable data fully accounts for the discrepancy. This setting can improve connector performance significantly if there are frequently-updated tables that have TOASTed data that are rarely part of these updates. However, it is possible for the in-memory schema to become outdated if TOASTable columns are dropped from the table.", defaultValue = "columns_diff")
    private String schemaRefreshMode = "columns_diff";
    @UriParam(label = LABEL_NAME, description = "How many times to retry connecting to a replication slot when an attempt fails.", defaultValue = "6")
    private int slotMaxRetries = 6;
    @UriParam(label = LABEL_NAME, description = "Whether to use an encrypted connection to Postgres. Options include: 'disable' (the default) to use an unencrypted connection; 'allow' to try and use an unencrypted connection first and, failing that, a secure (encrypted) connection; 'prefer' (the default) to try and use a secure (encrypted) connection first and, failing that, an unencrypted connection; 'require' to use a secure (encrypted) connection, and fail if one cannot be established; 'verify-ca' like 'required' but additionally verify the server TLS certificate against the configured Certificate Authority (CA) certificates, or fail if no valid matching CA certificates are found; or 'verify-full' like 'verify-ca' but additionally verify that the server certificate matches the host to which the connection is attempted.", defaultValue = "prefer")
    private String databaseSslmode = "prefer";
    @UriParam(label = LABEL_NAME, description = "The name of the data collection that is used to send signals/commands to Debezium. For multi-partition mode connectors, multiple signal data collections can be specified as a comma-separated list. Signaling is disabled when not set.")
    private String signalDataCollection;
    @UriParam(label = LABEL_NAME, description = "A semicolon separated list of SQL statements to be executed when a JDBC connection to the database is established. Note that the connector may establish JDBC connections at its own discretion, so this should typically be used for configuration of session parameters only, but not for executing DML statements. Use doubled semicolon (';;') to use a semicolon as a character and not as a delimiter.")
    private String databaseInitialStatements;
    @UriParam(label = LABEL_NAME, description = "Optional list of custom converters that would be used instead of default ones. The converters are defined using '{converter.prefix}.type' config option and configured using options '{converter.prefix}.{option}'")
    private String converters;
    @UriParam(label = LABEL_NAME, description = "A name of class to that creates SSL Sockets. Use org.postgresql.ssl.NonValidatingFactory to disable SSL validation in development environments")
    private String databaseSslfactory;
    @UriParam(label = LABEL_NAME, description = "The maximum number of records that should be loaded into memory while performing a snapshot.")
    private int snapshotFetchSize;
    @UriParam(label = LABEL_NAME, description = "The factor used to scale the number of snapshot chunks per table. The default behavior is to take 'row_count/snapshot.max.threads' to compute the number of rows per chunks. This may not be ideal for larger tables, and using the multiplier, the formula is adjusted to increase the number of chunks by using 'row_count/(snapshot.max.threads * snapshot.max.threads.multiplier).", defaultValue = "1")
    private int snapshotMaxThreadsMultiplier = 1;
    @UriParam(label = LABEL_NAME, description = "The maximum number of millis to wait for table locks at the beginning of a snapshot. If locks cannot be acquired in this time frame, the snapshot will be aborted. Defaults to 10 seconds", defaultValue = "10s", javaType = "java.time.Duration")
    private long snapshotLockTimeoutMs = 10000;
    @UriParam(label = LABEL_NAME, description = "The job's tags emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2")
    private String openlineageIntegrationJobTags;
    @UriParam(label = LABEL_NAME, description = "The name of the database from which the connector should capture changes")
    private String databaseDbname;
    @UriParam(label = LABEL_NAME, description = "File containing the SSL private key for the client. See the Postgres SSL docs for further information")
    private String databaseSslkey;
    @UriParam(label = LABEL_NAME, description = "Controls the order in which tables are processed in the initial snapshot. A `descending` value will order the tables by row count descending. A `ascending` value will order the tables by row count ascending. A value of `disabled` (the default) will disable ordering by row count.", defaultValue = "disabled")
    private String snapshotTablesOrderByRowCount = "disabled";
    @UriParam(label = LABEL_NAME, description = " This property contains a comma-separated list of fully-qualified tables (DB_NAME.TABLE_NAME) or (SCHEMA_NAME.TABLE_NAME), depending on the specific connectors. Select statements for the individual tables are specified in further configuration properties, one for each table, identified by the id 'snapshot.select.statement.overrides.[DB_NAME].[TABLE_NAME]' or 'snapshot.select.statement.overrides.[SCHEMA_NAME].[TABLE_NAME]', respectively. The value of those properties is the select statement to use when retrieving data from the specific table during snapshotting. A possible use case for large append-only tables is setting a specific point where to start (resume) snapshotting, in case a previous snapshotting was interrupted.")
    private String snapshotSelectStatementOverrides;
    @UriParam(label = LABEL_NAME, description = "Detect schema change during an incremental snapshot and re-select a current chunk to avoid locking DDLs. Note that changes to a primary key are not supported and can cause incorrect results if performed during an incremental snapshot. Another limitation is that if a schema change affects only columns' default values, then the change won't be detected until the DDL is processed from the binlog stream. This doesn't affect the snapshot events' values, but the schema of snapshot events may have outdated defaults.", defaultValue = "false")
    private boolean incrementalSnapshotAllowSchemaChanges = false;
    @UriParam(label = LABEL_NAME, description = "Password to access the client private key from the file specified by 'database.sslkey'. See the Postgres SSL docs for further information", secret = true)
    private String databaseSslpassword;
    @UriParam(label = LABEL_NAME, description = "Enables validation of 'signal.data.collection': existence, accepted shape, and (where applicable) column count and sizing.", defaultValue = "false")
    private boolean signalDataCollectionValidationEnabled = false;
    @UriParam(label = LABEL_NAME, description = "Whether or not to create a failover slot. This is only supported when connecting to a primary server of a Postgres cluster, version 17 or newer. When not specified, or when not connecting to a Postgres 17+ primary, no failover slot will be created.", defaultValue = "false")
    private boolean slotFailover = false;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions that match the fully-qualified names of tables to be excluded from monitoring")
    private String tableExcludeList;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions that match database names to be excluded from monitoring")
    private String databaseExcludeList;
    @UriParam(label = LABEL_NAME, description = "The URL to which notifications are POSTed as JSON. Required when 'http' is in the list of enabled channels.")
    private String notificationHttpUrl;
    @UriParam(label = LABEL_NAME, description = "Specify how failures during converting of event should be handled, including: 'fail' throw an exception that the column of event conversion is failed with unmatched schema type, causing the connector to be stopped. it could need schema recovery to covert successfully; 'warn' (the default) the value of column of event that conversion failed will be null and be logged with warn level; 'skip' the value of column of event that conversion failed will be null and be logged with debug level.", defaultValue = "warn")
    private String eventConvertingFailureHandlingMode = "warn";
    @UriParam(label = LABEL_NAME, description = "File containing the root certificate(s) against which the server is validated. See the Postgres JDBC SSL docs for further information")
    private String databaseSslrootcert;
    @UriParam(label = LABEL_NAME, description = "Maximum size of each batch of source records. Defaults to 2048.", defaultValue = "2048")
    private int maxBatchSize = 2048;
    @UriParam(label = LABEL_NAME, description = "The name of the TopicNamingStrategy class that should be used to determine the topic name for data change, schema change, transaction, heartbeat event etc.", defaultValue = "io.debezium.schema.SchemaTopicNamingStrategy")
    private String topicNamingStrategy = "io.debezium.schema.SchemaTopicNamingStrategy";
    @UriParam(label = LABEL_NAME, description = "The criteria for running a snapshot upon startup of the connector. Select one of the following snapshot options: 'always': The connector runs a snapshot every time that it starts. After the snapshot completes, the connector begins to stream changes from the transaction log.; 'initial' (default): If the connector does not detect any offsets for the logical server name, it runs a snapshot that captures the current full state of the configured tables. After the snapshot completes, the connector begins to stream changes from the transaction log. 'initial_only': The connector performs a snapshot as it does for the 'initial' option, but after the connector completes the snapshot, it stops, and does not stream changes from the transaction log.; 'never': The connector does not run a snapshot. Upon first startup, the connector immediately begins reading from the beginning of the transaction log. 'exported': This option is deprecated; use 'initial' instead.; 'custom': The connector loads a custom class  to specify how the connector performs snapshots. For more information, see Custom snapshotter SPI in the PostgreSQL connector documentation.", defaultValue = "initial")
    private String snapshotMode = "initial";
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be snapshotted or not.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotData = false;
    @UriParam(label = LABEL_NAME, description = "The maximum size of chunk (number of documents/rows) for incremental snapshotting", defaultValue = "1024")
    private int incrementalSnapshotChunkSize = 1024;
    @UriParam(label = LABEL_NAME, description = "The name of the Postgres logical decoding slot created for streaming changes from a plugin. Defaults to 'debezium", defaultValue = "debezium")
    private String slotName = "debezium";
    @UriParam(label = LABEL_NAME, description = "The job's owners emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2")
    private String openlineageIntegrationJobOwners;
    @UriParam(label = LABEL_NAME, description = "Path to OpenLineage file configuration. See https://openlineage.io/docs/client/java/configuration", defaultValue = "./openlineage.yml")
    private String openlineageIntegrationConfigFilePath = "./openlineage.yml";
    @UriParam(label = LABEL_NAME, description = "Time to wait before restarting connector after retriable exception occurs. Defaults to 10000ms.", defaultValue = "10s", javaType = "java.time.Duration")
    private long retriableRestartConnectorWaitMs = 10000;
    @UriParam(label = LABEL_NAME, description = "A delay period before a snapshot will begin, given in milliseconds. Defaults to 0 ms.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long snapshotDelayMs = 0;
    @UriParam(label = LABEL_NAME, description = "The fully-qualified class name of the storage implementation for table metadata. The class must implement io.debezium.relational.TableMappingStorage of io.debezium.relational.Table. Defaults to io.debezium.relational.ConcurrentMapTableMappingStorage for in-memory storage.", defaultValue = "io.debezium.relational.ConcurrentMapTableMappingStorage")
    private String memoryManagementTablesClass = "io.debezium.relational.ConcurrentMapTableMappingStorage";
    @UriParam(label = LABEL_NAME, description = "The maximum time in milliseconds to wait for task executor to shut down.", defaultValue = "4s", javaType = "java.time.Duration")
    private long executorShutdownTimeoutMs = 4000;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be snapshotted or not in case of error.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotOnDataError = false;
    @UriParam(label = LABEL_NAME, description = "The path to the file that will be used to record the database schema history")
    private String schemaHistoryInternalFileFilename;
    @UriParam(label = LABEL_NAME, description = "Whether delete operations should be represented by a delete event and a subsequent tombstone event (true) or only by a delete event (false). Emitting the tombstone event (the default behavior) allows Kafka to completely delete all events pertaining to the given key once the source record got deleted.", defaultValue = "false")
    private boolean tombstonesOnDelete = false;
    @UriParam(label = LABEL_NAME, description = "Determines the LSN flushing strategy. Options include: 'connector' (default) for Debezium managed LSN flushing (replaces deprecated flush.lsn.source=true); 'manual' for externally managed LSN flushing (replaces deprecated flush.lsn.source=false); 'connector_and_driver' for Debezium managed LSN flushing with the pgjdbc driver flushing unmonitored LSNsusing server keepalive LSN, which prevents WAL growth on low-activity databases.")
    private String lsnFlushMode;
    @UriParam(label = LABEL_NAME, description = "Specify how binary (blob, binary, etc.) columns should be represented in change events, including: 'bytes' represents binary data as byte array (default); 'base64' represents binary data as base64-encoded string; 'base64-url-safe' represents binary data as base64-url-safe-encoded string; 'hex' represents binary data as hex-encoded (base16) string", defaultValue = "bytes")
    private String binaryHandlingMode = "bytes";
    @UriParam(label = LABEL_NAME, description = "Specify how DECIMAL and NUMERIC columns should be represented in change events, including: 'precise' (the default) uses java.math.BigDecimal to represent values, which are encoded in the change events using a binary representation and Kafka Connect's 'org.apache.kafka.connect.data.Decimal' type; 'string' uses string to represent values; 'double' represents values using Java's 'double', which may not offer the precision but will be far easier to use in consumers.", defaultValue = "precise")
    private String decimalHandlingMode = "precise";
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.query.mode' is set as custom, this setting must be set to specify a the name of the custom implementation provided in the 'name()' method. The implementations must implement the 'SnapshotterQuery' interface and is called to determine how to build queries during snapshot.")
    private String snapshotQueryModeCustomName;
    @UriParam(label = LABEL_NAME, description = "The Kafka bootstrap server address used as input/output namespace/")
    private String openlineageIntegrationDatasetKafkaBootstrapServers;
    @UriParam(label = LABEL_NAME, description = "Flag specifying whether built-in tables should be ignored.", defaultValue = "true")
    private boolean tableIgnoreBuiltin = true;
    @UriParam(label = LABEL_NAME, description = "The schemas for which events must not be captured")
    private String schemaExcludeList;
    @UriParam(label = LABEL_NAME, description = "The maximum number of excluded tables whose filter decision is cached. Beyond it the least recently used decisions are evicted and evaluated again when asked for. The default of 0 keeps every decision, which is fastest, but takes memory in proportion to the number of excluded tables on the server.", defaultValue = "0")
    private int tableFilterExcludedCacheSize = 0;
    @UriParam(label = LABEL_NAME, description = "This setting must be set to specify a list of tables/collections whose snapshot must be taken on creating or restarting the connector.")
    private String snapshotIncludeCollectionList;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the stream should start or not after snapshot.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedStartStream = false;
    @UriParam(label = LABEL_NAME, description = "Enable to collect various kind of statistics, like latencies in record processing, and derived data like quantiles. By default collecting statistics is enabled.", defaultValue = "true")
    private boolean statisticsMetricsEnabled = true;
    @UriParam(label = LABEL_NAME, description = "Whether or not to drop the logical replication slot when the connector finishes orderly. By default the replication is kept so that on restart progress can resume from the last recorded location", defaultValue = "false")
    private boolean slotDropOnStop = false;
    @UriParam(label = LABEL_NAME, description = "Interval for looking for new signals in registered channels, given in milliseconds. Defaults to 5 seconds.", defaultValue = "5s", javaType = "java.time.Duration")
    private long signalPollIntervalMs = 5000;
    @UriParam(label = LABEL_NAME, description = "List of notification channels names that are enabled.")
    private String notificationEnabledChannels;
    @UriParam(label = LABEL_NAME, description = "Controls which transaction isolation level is used. The default is 'serializable', which means that serializable isolation level is used. When 'repeatable_read' is specified, connector runs the initial snapshot in REPEATABLE READ isolation level. When 'read_committed' is specified, connector runs the initial snapshot in READ COMMITTED isolation level. In 'read_uncommitted' is specified, connector runs the initial snapshot in READ UNCOMMITTED isolation level.", defaultValue = "serializable")
    private String snapshotIsolationMode = "serializable";
    @UriParam(label = LABEL_NAME, description = "Specify how failures during processing of events (i.e. when encountering a corrupted event) should be handled, including: 'fail' (the default) an exception indicating the problematic event and its position is raised, causing the connector to be stopped; 'warn' the problematic event and its position will be logged and the event will be skipped; 'ignore' the problematic event will be skipped.", defaultValue = "fail")
    private String eventProcessingFailureHandlingMode = "fail";
    @UriParam(label = LABEL_NAME, description = "The maximum number of threads used to perform the snapshot. Defaults to 1.", defaultValue = "1")
    private int snapshotMaxThreads = 1;
    @UriParam(label = LABEL_NAME, description = "The name of the topic for the notifications. This is required in case 'sink' is in the list of enabled channels")
    private String notificationSinkTopicName;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as custom, this setting must be set to specify a the name of the custom implementation provided in the 'name()' method. The implementations must implement the 'Snapshotter' interface and is called on each app boot to determine whether to do a snapshot.")
    private String snapshotModeCustomName;
    @UriParam(label = LABEL_NAME, description = "Specify how schema names should be adjusted for compatibility with the message converter used by the connector, including: 'avro' replaces the characters that cannot be used in the Avro type name with underscore; 'avro_unicode' replaces the underscore or characters that cannot be used in the Avro type name with corresponding unicode like _uxxxx. Note: _ is an escape sequence like backslash in Java;'none' does not apply any adjustment (default)", defaultValue = "none")
    private String schemaNameAdjustmentMode = "none";
    @UriParam(label = LABEL_NAME, description = "The fully-qualified class name of the storage implementation for schema metadata. The class must implement io.debezium.relational.TableMappingStorage of io.debezium.relational.TableSchema. Defaults to io.debezium.relational.ConcurrentMapTableMappingStorage for in-memory storage.", defaultValue = "io.debezium.relational.ConcurrentMapTableMappingStorage")
    private String memoryManagementSchemasClass = "io.debezium.relational.ConcurrentMapTableMappingStorage";
    @UriParam(label = LABEL_NAME, description = "Enable to skip publishing messages when there is no change in included columns.This would essentially filter messages to be sent when there is no change in columns included as per column.include.list/column.exclude.list.For Postgres - this would require REPLICA IDENTITY of table to be FULL.", defaultValue = "false")
    private boolean skipMessagesWithoutChange = false;
    @UriParam(label = LABEL_NAME, description = "The tables for which changes are to be captured")
    private String tableIncludeList;
    @UriParam(label = LABEL_NAME, description = "The databases for which changes are to be captured")
    private String databaseIncludeList;
    @UriParam(label = LABEL_NAME, description = "Specify how field names should be adjusted for compatibility with the message converter used by the connector, including: 'avro' replaces the characters that cannot be used in the Avro type name with underscore; 'avro_unicode' replaces the underscore or characters that cannot be used in the Avro type name with corresponding unicode like _uxxxx. Note: _ is an escape sequence like backslash in Java;'none' does not apply any adjustment (default)", defaultValue = "none")
    private String fieldNameAdjustmentMode = "none";
    @UriParam(label = LABEL_NAME, description = "Any optional parameters used by logical decoding plugin. Semi-colon separated. E.g. 'add-tables=public.table,public.table2;include-lsn=true'")
    private String slotStreamParams;
    @UriParam(label = LABEL_NAME, description = "A delay period after the snapshot is completed and the streaming begins, given in milliseconds. Defaults to 0 ms.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long streamingDelayMs = 0;
    @UriParam(label = LABEL_NAME, description = "The job's namespace emitted by Debezium")
    private String openlineageIntegrationJobNamespace;
    @UriParam(label = LABEL_NAME, description = "Time to wait for a query to execute, given in milliseconds. Defaults to 600 seconds (600,000 ms); zero means there is no limit.", defaultValue = "10m", javaType = "java.time.Duration")
    private int databaseQueryTimeoutMs = 600000;
    @UriParam(label = LABEL_NAME, description = "The maximum number of records that should be loaded into memory while streaming. A value of '0' uses the default JDBC fetch size.", defaultValue = "0")
    private int queryFetchSize = 0;
    @UriParam(label = LABEL_NAME, description = "The schemas for which events should be captured")
    private String schemaIncludeList;
    @UriParam(label = LABEL_NAME, description = "Maximum time in milliseconds to wait for LSN flush operation to complete. If the flush operation does not complete within this timeout, the action specified by lsn.flush.timeout.action will be taken. Defaults to 30 seconds.", defaultValue = "30s", javaType = "java.time.Duration")
    private long lsnFlushTimeoutMs = 30000;
    @UriParam(label = LABEL_NAME, description = "When enabled, uses the legacy table-per-thread parallel snapshot algorithm. When set to false (the default), tables are split into chunks and processed across all snapshot threads, allowing for higher concurrency for snapshots.", defaultValue = "false")
    private boolean legacySnapshotMaxThreads = false;
    @UriParam(label = LABEL_NAME, description = "Specify the constant that will be provided by Debezium to indicate that the original value is a toasted value not provided by the database. If starts with 'hex:' prefix it is expected that the rest of the string represents hexadecimal encoded octets.", defaultValue = "__debezium_unavailable_value")
    private String unavailableValuePlaceholder = "__debezium_unavailable_value";
    @UriParam(label = LABEL_NAME, description = "The query executed with every heartbeat.")
    private String heartbeatActionQuery;
    @UriParam(label = LABEL_NAME, description = "File containing the SSL Certificate for the client. See the Postgres SSL docs for further information")
    private String databaseSslcert;
    @UriParam(label = LABEL_NAME, description = "Applies only when streaming changes using pgoutput.Determines the value for Replica Identity at table level. This option will overwrite the existing value in databaseA comma-separated list of regular expressions that match fully-qualified tables and Replica Identity value to be used in the table. Each expression must match the pattern '{fully-qualified table name}:{replica identity}', where the table names could be defined as (SCHEMA_NAME.TABLE_NAME), and the replica identity values are: DEFAULT - Records the old values of the columns of the primary key, if any. This is the default for non-system tables.INDEX index_name - Records the old values of the columns covered by the named index, that must be unique, not partial, not deferrable, and include only columns marked NOT NULL. If this index is dropped, the behavior is the same as NOTHING.FULL - Records the old values of all columns in the row.NOTHING - Records no information about the old row. This is the default for system tables.")
    private String replicaIdentityAutosetValues;
    @UriParam(label = LABEL_NAME, description = "Time to wait for new change events to appear after receiving no events, given in milliseconds. Defaults to 500 ms. Values will be capped at 5000 ms.", defaultValue = "500ms", javaType = "java.time.Duration")
    private long pollIntervalMs = 500;
    @UriParam(label = LABEL_NAME, description = "The maximum number of collections or tables that can be captured by the connector. When this limit is exceeded, the action specified by 'guardrail.collections.limit.action' will be taken. Set to 0 to disable this guardrail.", defaultValue = "0")
    private int guardrailCollectionsMax = 0;
    @UriParam(label = LABEL_NAME, description = "Specify how INTERVAL columns should be represented in change events, including: 'string' represents values as an exact ISO formatted string; 'numeric' (default) represents values using the inexact conversion into microseconds", defaultValue = "numeric")
    private String intervalHandlingMode = "numeric";
    @UriParam(label = LABEL_NAME, description = "The prefix that is used to name heartbeat topics.Defaults to __debezium-heartbeat.", defaultValue = "__debezium-heartbeat")
    private String heartbeatTopicsPrefix = "__debezium-heartbeat";
    @UriParam(label = LABEL_NAME, description = "The complete value of the Authorization header sent with every HTTP notification request, e.g. 'Bearer {token}' or 'Basic {base64}'. Omitted when unset.", secret = true)
    private String notificationHttpAuthorization;
    @UriParam(label = LABEL_NAME, description = "Maximum time in milliseconds that the connector keeps reading the replication stream after the database server terminates the connector's regular JDBC connection with SQLSTATE 57P01 (admin_shutdown), for example during a fast shutdown, so that delivered changes can be confirmed before the server stops. A value above the sum of the runtime's offset commit interval and status.update.interval.ms is a safe margin. Ignored when lsn.flush.mode is manual. The default value of 0 disables draining.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long databaseShutdownDrainTimeoutMs = 0;
    @UriParam(label = LABEL_NAME, description = "Frequency for sending replication connection status updates to the server, given in milliseconds. Defaults to 10 seconds (10,000 ms).", defaultValue = "10s", javaType = "java.time.Duration")
    private int statusUpdateIntervalMs = 10000;
    @UriParam(label = LABEL_NAME, description = "Name of the database user to be used when connecting to the database.")
    private String databaseUser;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions matching the database-specific data type names that adds the data type's original type and original length as parameters to the corresponding field schemas in the emitted change records.")
    private String datatypePropagateSourceType;
    @UriParam(label = LABEL_NAME, description = "Specify the strategy used for watermarking during an incremental snapshot: 'insert_insert' both open and close signal is written into signal data collection (default); 'insert_delete' only open signal is written on signal data collection, the close will delete the relative open signal;", defaultValue = "INSERT_INSERT")
    private String incrementalSnapshotWatermarkingStrategy = "INSERT_INSERT";
    @UriParam(label = LABEL_NAME, description = "Length of an interval in milli-seconds in in which the connector periodically sends heartbeat messages to a heartbeat topic. Use 0 to disable heartbeat messages. Disabled by default.", defaultValue = "0ms", javaType = "java.time.Duration")
    private int heartbeatIntervalMs = 0;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be snapshotted or not in case of error.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotOnSchemaError = false;
    @UriParam(label = LABEL_NAME, description = "Regular expressions matching columns to include in change events")
    private String columnIncludeList;
    @UriParam(label = LABEL_NAME, description = "The name of the Postgres logical decoding plugin installed on the server. Supported values are 'decoderbufs' and 'pgoutput'. Defaults to 'decoderbufs'.", defaultValue = "decoderbufs")
    private String pluginName = "decoderbufs";
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions matching fully-qualified names of columns that adds the columns original type and original length as parameters to the corresponding field schemas in the emitted change records.")
    private String columnPropagateSourceType;
    @UriParam(label = LABEL_NAME, description = "The maximum number of retries on connection errors before failing (-1 = no limit, 0 = disabled, > 0 = num of retries).", defaultValue = "-1")
    private int errorsMaxRetries = -1;
    @UriParam(label = LABEL_NAME, description = "Password of the database user to be used when connecting to the database.", secret = true)
    @Metadata(required = true)
    private String databasePassword;
    @UriParam(label = LABEL_NAME, description = "The comma-separated list of operations to skip during streaming, defined as: 'c' for inserts/create; 'u' for updates; 'd' for deletes, 't' for truncates, and 'none' to indicate nothing skipped. By default, only truncate operations will be skipped.", defaultValue = "t")
    private String skippedOperations = "t";
    @UriParam(label = LABEL_NAME, description = "The job's description emitted by Debezium", defaultValue = "Debezium change data capture job")
    private String openlineageIntegrationJobDescription = "Debezium change data capture job";
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions that match the logical decoding message prefixes to be monitored. All prefixes are monitored by default.")
    private String messagePrefixIncludeList;
    @UriParam(label = LABEL_NAME, description = "Enable/Disable Debezium context headers that provides essential metadata for tracking and identifying the source of CDC events in downstream processing systems.", defaultValue = "true")
    private boolean extendedHeadersEnabled = true;
    @UriParam(label = LABEL_NAME, description = "Maximum size of the queue for change events read from the database log but not yet recorded or forwarded. Defaults to 8192, and should always be larger than the maximum batch size.", defaultValue = "8192")
    private int maxQueueSize = 8192;
    @UriParam(label = LABEL_NAME, description = "Specify the action to take when a guardrail collections limit is exceeded: 'warn' (the default) logs a warning message and continues processing; 'fail' stops the connector with an error.", defaultValue = "warn")
    private String guardrailCollectionsLimitAction = "warn";
    @UriParam(label = LABEL_NAME, description = "Regular expression identifying configuration keys whose values should be masked. When set, this custom pattern replaces Debeziums default password masking pattern.", defaultValue = ".*secret$|.*password$|.*token$|.*sasl\\.jaas\\.config$|.*basic\\.auth\\.user\\.info|.*registry\\.auth\\.client-secret|.*credentials\\.json$|.*connectionstring$|.*connection\\.string$|.*authorization$")
    private String customSanitizePattern = ".*secret$|.*password$|.*token$|.*sasl\\.jaas\\.config$|.*basic\\.auth\\.user\\.info|.*registry\\.auth\\.client-secret|.*credentials\\.json$|.*connectionstring$|.*connection\\.string$|.*authorization$";
    @UriParam(label = LABEL_NAME, description = "Specify how HSTORE columns should be represented in change events, including: 'json' represents values as string-ified JSON (default); 'map' represents values as a key/value map", defaultValue = "json")
    private String hstoreHandlingMode = "json";
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.locking.mode' is set as custom, this setting must be set to specify a the name of the custom implementation provided in the 'name()' method. The implementations must implement the 'SnapshotterLocking' interface and is called to determine how to lock tables during schema snapshot.")
    private String snapshotLockingModeCustomName;
    @UriParam(label = LABEL_NAME, description = "Enables transaction metadata extraction together with event counting", defaultValue = "false")
    private boolean provideTransactionMetadata = false;
    @UriParam(label = LABEL_NAME, description = "Controls query used during the snapshot", defaultValue = "select_all")
    private String snapshotQueryMode = "select_all";
    @UriParam(label = LABEL_NAME, description = "Topic prefix that identifies and provides a namespace for the particular database server/cluster is capturing changes. The topic prefix should be unique across all other connectors, since it is used as a prefix for all Kafka topic names that receive events emitted by this connector. Only alphanumeric characters, hyphens, dots and underscores must be accepted.")
    @Metadata(required = true)
    private String topicPrefix;
    @UriParam(label = LABEL_NAME, description = "Time to wait between retry attempts when the connector fails to connect to a replication slot, given in milliseconds. Defaults to 10 seconds (10,000 ms).", defaultValue = "10s", javaType = "java.time.Duration")
    private long slotRetryDelayMs = 10000;
    @UriParam(label = LABEL_NAME, description = "Whether the connector parse table and column's comment to metadata object. Note: Enable this option will bring the implications on memory usage. The number and size of ColumnImpl objects is what largely impacts how much memory is consumed by the Debezium connectors, and adding a String to each of them can potentially be quite heavy. The default is 'false'.", defaultValue = "false")
    private boolean includeSchemaComments = false;
    @UriParam(label = LABEL_NAME, description = "The name of the SourceInfoStructMaker class that returns SourceInfo schema and struct.", defaultValue = "io.debezium.connector.postgresql.PostgresSourceInfoStructMaker")
    private String sourceinfoStructMaker = "io.debezium.connector.postgresql.PostgresSourceInfoStructMaker";
    @UriParam(label = LABEL_NAME, description = "Enable Debezium to emit data lineage metadata through OpenLineage API", defaultValue = "false")
    private boolean openlineageIntegrationEnabled = false;
    @UriParam(label = LABEL_NAME, description = "Enable or disable TCP keep-alive probe to avoid dropping TCP connection", defaultValue = "true")
    private boolean databaseTcpkeepalive = true;
    @UriParam(label = LABEL_NAME, description = "Applies only when streaming changes using pgoutput.Determine how creation of a publication should work, the default is all_tables.DISABLED - The connector will not attempt to create a publication at all. The expectation is that the user has created the publication up-front. If the publication isn't found to exist upon startup, the connector will throw an exception and stop.ALL_TABLES - If no publication exists, the connector will create a new publication for all tables. Note this requires that the configured user has access. If the publication already exists, it will be used. i.e CREATE PUBLICATION {publication_name} FOR ALL TABLES;FILTERED - If no publication exists, the connector will create a new publication for all those tables matchingthe current filter configuration (see table/database include/exclude list properties). If the publication already exists, it will be used. i.e CREATE PUBLICATION {publication_name} FOR TABLE {tbl1, tbl2, etc}", defaultValue = "all_tables")
    private String publicationAutocreateMode = "all_tables";
    @UriParam(label = LABEL_NAME, description = "A boolean that determines whether the connector should publish changes via the partition root. When true, changes are published through partition root. When false, changes are published directly.", defaultValue = "false")
    private boolean publishViaPartitionRoot = false;
    @UriParam(label = LABEL_NAME, description = "Maximum size of the queue in bytes for change events read from the database log but not yet recorded or forwarded. Defaults to 0. Mean the feature is not enabled", defaultValue = "0")
    private long maxQueueSizeInBytes = 0;
    @UriParam(label = LABEL_NAME, description = "The maximum number of retries after encountering an error emitting a window event (-1 = no limit, 0 = disabled, > 0 = num of retries). Defaults to 0.", defaultValue = "0")
    private int signalEmitFailureMaxRetries = 0;
    @UriParam(label = LABEL_NAME, description = "Time, date, and timestamps can be represented with different kinds of precisions, including: 'adaptive' (the default) bases the precision of time, date, and timestamp values on the database column's precision; 'adaptive_time_microseconds' like 'adaptive' mode, but TIME fields always use microseconds precision; 'connect' always represents time, date, and timestamp values using Kafka Connect's built-in representations for Time, Date, and Timestamp, which uses millisecond precision regardless of the database columns' precision; 'isostring' represents time, date, and timestamp values as ISO-8601 formatted strings at the UTC time zone; 'structured' represents time, date, timestamp, and datetime values as Kafka Connect structs with separate calendar and clock components; 'microseconds' always represents time, date, and timestamp values using microsecond precision; 'nanoseconds' always represents time, date, and timestamp values using nanosecond precision.", defaultValue = "adaptive")
    private String timePrecisionMode = "adaptive";
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions that match the logical decoding message prefixes to be excluded from monitoring.")
    private String messagePrefixExcludeList;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be snapshotted or not.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotSchema = false;
    @UriParam(label = LABEL_NAME, description = "Specify how often (in ms) the xmin will be fetched from the replication slot. This xmin value is exposed by the slot which gives a lower bound of where a new replication slot could start from. The lower the value, the more likely this value is to be the current 'true' value, but the bigger the performance cost. The bigger the value, the less likely this value is to be the current 'true' value, but the lower the performance penalty. The default is set to 0 ms, which disables tracking xmin.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long xminFetchIntervalMs = 0;
    @UriParam(label = LABEL_NAME, description = "Optional list of post processors. The processors are defined using '{post.processor.prefix}.type' config option and configured using options '{post.processor.prefix}.{option}'")
    private String postProcessors;
    @UriParam(label = LABEL_NAME, description = "Action to take when an LSN flush timeout occurs. Options include: 'fail' (default) to fail the connector; 'warn' to log a warning and continue processing; 'ignore' to continue processing and ignore the timeout.", defaultValue = "fail")
    private String lsnFlushTimeoutAction = "fail";
    @UriParam(label = LABEL_NAME, description = "Port of the database server.", defaultValue = "5432")
    private int databasePort = 5432;
    @UriParam(label = LABEL_NAME, description = "Regular expressions matching columns to exclude from change events")
    private String columnExcludeList;
    @UriParam(label = LABEL_NAME, description = "Number of retries after the first failed HTTP notification delivery attempt. Terminal notifications (COMPLETED/ABORTED/SKIPPED) are always retried at least 3 times.", defaultValue = "2")
    private int notificationHttpRetries = 2;
    @UriParam(label = LABEL_NAME, description = "Specify whether the fields of data type not supported by Debezium should be processed: 'false' (the default) omits the fields; 'true' converts the field into an implementation dependent binary representation.", defaultValue = "false")
    private boolean includeUnknownDatatypes = false;
    @UriParam(label = LABEL_NAME, description = "Resolvable hostname or IP address of the database server.")
    private String databaseHostname;
    @UriParam(label = LABEL_NAME, description = "The maximum time in milliseconds to wait for connection validation to complete. Defaults to 60 seconds.", defaultValue = "1m", javaType = "java.time.Duration")
    private long connectionValidationTimeoutMs = 60000;

    /**
     * Controls how the connector holds locks on tables while performing the schema snapshot. The 'shared' which means
     * the connector will hold a table lock that prevents exclusive table access for just the initial portion of the
     * snapshot while the database schemas and other metadata are being read. The remaining work in a snapshot involves
     * selecting all rows from each table, and this is done using a flashback query that requires no locks. However, in
     * some cases it may be desirable to avoid locks entirely which can be done by specifying 'none'. This mode is only
     * safe to use if no schema changes are happening while the snapshot is taken.
     */
    public void setSnapshotLockingMode(String snapshotLockingMode) {
        this.snapshotLockingMode = snapshotLockingMode;
    }

    public String getSnapshotLockingMode() {
        return snapshotLockingMode;
    }

    /**
     * A semicolon-separated list of expressions that match fully-qualified tables and column(s) to be used as message
     * key. Each expression must match the pattern '{fully-qualified table name}:{key columns}', where the table names
     * could be defined as (DB_NAME.TABLE_NAME) or (SCHEMA_NAME.TABLE_NAME), depending on the specific connector, and
     * the key columns are a comma-separated list of columns representing the custom key. For any table without an
     * explicit key configuration the table's primary key column(s) will be used as message key. Example:
     * dbserver1.inventory.orderlines:orderId,orderLineId;dbserver1.inventory.orders:id
     */
    public void setMessageKeyColumns(String messageKeyColumns) {
        this.messageKeyColumns = messageKeyColumns;
    }

    public String getMessageKeyColumns() {
        return messageKeyColumns;
    }

    /**
     * Class to make transaction context &amp; transaction struct/schemas
     */
    public void setTransactionMetadataFactory(String transactionMetadataFactory) {
        this.transactionMetadataFactory = transactionMetadataFactory;
    }

    public String getTransactionMetadataFactory() {
        return transactionMetadataFactory;
    }

    /**
     * When true, the SSRF guard permits notification URLs that resolve to loopback, site-local or link-local addresses
     * (e.g. an in-cluster Service). Defaults to false so only public addresses are allowed.
     */
    public void setNotificationHttpAllowPrivateNetworks(
            boolean notificationHttpAllowPrivateNetworks) {
        this.notificationHttpAllowPrivateNetworks = notificationHttpAllowPrivateNetworks;
    }

    public boolean isNotificationHttpAllowPrivateNetworks() {
        return notificationHttpAllowPrivateNetworks;
    }

    /**
     * A comma-separated list of key-value pairs that are appended to the MBean object name. Keys must be valid JMX
     * ObjectName property keys. For example: k1=v1,k2=v2
     */
    public void setCustomMetricTags(String customMetricTags) {
        this.customMetricTags = customMetricTags;
    }

    public String getCustomMetricTags() {
        return customMetricTags;
    }

    /**
     * The name of the Postgres 10+ publication used for streaming changes from a plugin. Defaults to 'dbz_publication'
     */
    public void setPublicationName(String publicationName) {
        this.publicationName = publicationName;
    }

    public String getPublicationName() {
        return publicationName;
    }

    /**
     * Connect and read timeout, in milliseconds, for HTTP notification delivery.
     */
    public void setNotificationHttpTimeoutMs(int notificationHttpTimeoutMs) {
        this.notificationHttpTimeoutMs = notificationHttpTimeoutMs;
    }

    public int getNotificationHttpTimeoutMs() {
        return notificationHttpTimeoutMs;
    }

    /**
     * List of channels names that are enabled. Source channel is enabled by default
     */
    public void setSignalEnabledChannels(String signalEnabledChannels) {
        this.signalEnabledChannels = signalEnabledChannels;
    }

    public String getSignalEnabledChannels() {
        return signalEnabledChannels;
    }

    /**
     * Duration to sleep for after encountering an error emitting a window event, given in milliseconds. Defaults to 10
     * seconds.
     */
    public void setSignalEmitFailureBackoffMs(long signalEmitFailureBackoffMs) {
        this.signalEmitFailureBackoffMs = signalEmitFailureBackoffMs;
    }

    public long getSignalEmitFailureBackoffMs() {
        return signalEmitFailureBackoffMs;
    }

    /**
     * Specify the conditions that trigger a refresh of the in-memory schema for a table. 'columns_diff' (the default)
     * is the safest mode, ensuring the in-memory schema stays in-sync with the database table's schema at all times.
     * 'columns_diff_exclude_unchanged_toast' instructs the connector to refresh the in-memory schema cache if there is
     * a discrepancy between it and the schema derived from the incoming message, unless unchanged TOASTable data fully
     * accounts for the discrepancy. This setting can improve connector performance significantly if there are
     * frequently-updated tables that have TOASTed data that are rarely part of these updates. However, it is possible
     * for the in-memory schema to become outdated if TOASTable columns are dropped from the table.
     */
    public void setSchemaRefreshMode(String schemaRefreshMode) {
        this.schemaRefreshMode = schemaRefreshMode;
    }

    public String getSchemaRefreshMode() {
        return schemaRefreshMode;
    }

    /**
     * How many times to retry connecting to a replication slot when an attempt fails.
     */
    public void setSlotMaxRetries(int slotMaxRetries) {
        this.slotMaxRetries = slotMaxRetries;
    }

    public int getSlotMaxRetries() {
        return slotMaxRetries;
    }

    /**
     * Whether to use an encrypted connection to Postgres. Options include: 'disable' (the default) to use an
     * unencrypted connection; 'allow' to try and use an unencrypted connection first and, failing that, a secure
     * (encrypted) connection; 'prefer' (the default) to try and use a secure (encrypted) connection first and, failing
     * that, an unencrypted connection; 'require' to use a secure (encrypted) connection, and fail if one cannot be
     * established; 'verify-ca' like 'required' but additionally verify the server TLS certificate against the
     * configured Certificate Authority (CA) certificates, or fail if no valid matching CA certificates are found; or
     * 'verify-full' like 'verify-ca' but additionally verify that the server certificate matches the host to which the
     * connection is attempted.
     */
    public void setDatabaseSslmode(String databaseSslmode) {
        this.databaseSslmode = databaseSslmode;
    }

    public String getDatabaseSslmode() {
        return databaseSslmode;
    }

    /**
     * The name of the data collection that is used to send signals/commands to Debezium. For multi-partition mode
     * connectors, multiple signal data collections can be specified as a comma-separated list. Signaling is disabled
     * when not set.
     */
    public void setSignalDataCollection(String signalDataCollection) {
        this.signalDataCollection = signalDataCollection;
    }

    public String getSignalDataCollection() {
        return signalDataCollection;
    }

    /**
     * A semicolon separated list of SQL statements to be executed when a JDBC connection to the database is
     * established. Note that the connector may establish JDBC connections at its own discretion, so this should
     * typically be used for configuration of session parameters only, but not for executing DML statements. Use doubled
     * semicolon (';;') to use a semicolon as a character and not as a delimiter.
     */
    public void setDatabaseInitialStatements(String databaseInitialStatements) {
        this.databaseInitialStatements = databaseInitialStatements;
    }

    public String getDatabaseInitialStatements() {
        return databaseInitialStatements;
    }

    /**
     * Optional list of custom converters that would be used instead of default ones. The converters are defined using
     * '{converter.prefix}.type' config option and configured using options '{converter.prefix}.{option}'
     */
    public void setConverters(String converters) {
        this.converters = converters;
    }

    public String getConverters() {
        return converters;
    }

    /**
     * A name of class to that creates SSL Sockets. Use org.postgresql.ssl.NonValidatingFactory to disable SSL
     * validation in development environments
     */
    public void setDatabaseSslfactory(String databaseSslfactory) {
        this.databaseSslfactory = databaseSslfactory;
    }

    public String getDatabaseSslfactory() {
        return databaseSslfactory;
    }

    /**
     * The maximum number of records that should be loaded into memory while performing a snapshot.
     */
    public void setSnapshotFetchSize(int snapshotFetchSize) {
        this.snapshotFetchSize = snapshotFetchSize;
    }

    public int getSnapshotFetchSize() {
        return snapshotFetchSize;
    }

    /**
     * The factor used to scale the number of snapshot chunks per table. The default behavior is to take
     * 'row_count/snapshot.max.threads' to compute the number of rows per chunks. This may not be ideal for larger
     * tables, and using the multiplier, the formula is adjusted to increase the number of chunks by using
     * 'row_count/(snapshot.max.threads * snapshot.max.threads.multiplier).
     */
    public void setSnapshotMaxThreadsMultiplier(int snapshotMaxThreadsMultiplier) {
        this.snapshotMaxThreadsMultiplier = snapshotMaxThreadsMultiplier;
    }

    public int getSnapshotMaxThreadsMultiplier() {
        return snapshotMaxThreadsMultiplier;
    }

    /**
     * The maximum number of millis to wait for table locks at the beginning of a snapshot. If locks cannot be acquired
     * in this time frame, the snapshot will be aborted. Defaults to 10 seconds
     */
    public void setSnapshotLockTimeoutMs(long snapshotLockTimeoutMs) {
        this.snapshotLockTimeoutMs = snapshotLockTimeoutMs;
    }

    public long getSnapshotLockTimeoutMs() {
        return snapshotLockTimeoutMs;
    }

    /**
     * The job's tags emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2
     */
    public void setOpenlineageIntegrationJobTags(
            String openlineageIntegrationJobTags) {
        this.openlineageIntegrationJobTags = openlineageIntegrationJobTags;
    }

    public String getOpenlineageIntegrationJobTags() {
        return openlineageIntegrationJobTags;
    }

    /**
     * The name of the database from which the connector should capture changes
     */
    public void setDatabaseDbname(String databaseDbname) {
        this.databaseDbname = databaseDbname;
    }

    public String getDatabaseDbname() {
        return databaseDbname;
    }

    /**
     * File containing the SSL private key for the client. See the Postgres SSL docs for further information
     */
    public void setDatabaseSslkey(String databaseSslkey) {
        this.databaseSslkey = databaseSslkey;
    }

    public String getDatabaseSslkey() {
        return databaseSslkey;
    }

    /**
     * Controls the order in which tables are processed in the initial snapshot. A {@code descending} value will order
     * the tables by row count descending. A {@code ascending} value will order the tables by row count ascending. A
     * value of {@code disabled} (the default) will disable ordering by row count.
     */
    public void setSnapshotTablesOrderByRowCount(
            String snapshotTablesOrderByRowCount) {
        this.snapshotTablesOrderByRowCount = snapshotTablesOrderByRowCount;
    }

    public String getSnapshotTablesOrderByRowCount() {
        return snapshotTablesOrderByRowCount;
    }

    /**
     * This property contains a comma-separated list of fully-qualified tables (DB_NAME.TABLE_NAME) or
     * (SCHEMA_NAME.TABLE_NAME), depending on the specific connectors. Select statements for the individual tables are
     * specified in further configuration properties, one for each table, identified by the id
     * 'snapshot.select.statement.overrides.[DB_NAME].[TABLE_NAME]' or
     * 'snapshot.select.statement.overrides.[SCHEMA_NAME].[TABLE_NAME]', respectively. The value of those properties is
     * the select statement to use when retrieving data from the specific table during snapshotting. A possible use case
     * for large append-only tables is setting a specific point where to start (resume) snapshotting, in case a previous
     * snapshotting was interrupted.
     */
    public void setSnapshotSelectStatementOverrides(
            String snapshotSelectStatementOverrides) {
        this.snapshotSelectStatementOverrides = snapshotSelectStatementOverrides;
    }

    public String getSnapshotSelectStatementOverrides() {
        return snapshotSelectStatementOverrides;
    }

    /**
     * Detect schema change during an incremental snapshot and re-select a current chunk to avoid locking DDLs. Note
     * that changes to a primary key are not supported and can cause incorrect results if performed during an
     * incremental snapshot. Another limitation is that if a schema change affects only columns' default values, then
     * the change won't be detected until the DDL is processed from the binlog stream. This doesn't affect the snapshot
     * events' values, but the schema of snapshot events may have outdated defaults.
     */
    public void setIncrementalSnapshotAllowSchemaChanges(
            boolean incrementalSnapshotAllowSchemaChanges) {
        this.incrementalSnapshotAllowSchemaChanges = incrementalSnapshotAllowSchemaChanges;
    }

    public boolean isIncrementalSnapshotAllowSchemaChanges() {
        return incrementalSnapshotAllowSchemaChanges;
    }

    /**
     * Password to access the client private key from the file specified by 'database.sslkey'. See the Postgres SSL docs
     * for further information
     */
    public void setDatabaseSslpassword(String databaseSslpassword) {
        this.databaseSslpassword = databaseSslpassword;
    }

    public String getDatabaseSslpassword() {
        return databaseSslpassword;
    }

    /**
     * Enables validation of 'signal.data.collection': existence, accepted shape, and (where applicable) column count
     * and sizing.
     */
    public void setSignalDataCollectionValidationEnabled(
            boolean signalDataCollectionValidationEnabled) {
        this.signalDataCollectionValidationEnabled = signalDataCollectionValidationEnabled;
    }

    public boolean isSignalDataCollectionValidationEnabled() {
        return signalDataCollectionValidationEnabled;
    }

    /**
     * Whether or not to create a failover slot. This is only supported when connecting to a primary server of a
     * Postgres cluster, version 17 or newer. When not specified, or when not connecting to a Postgres 17+ primary, no
     * failover slot will be created.
     */
    public void setSlotFailover(boolean slotFailover) {
        this.slotFailover = slotFailover;
    }

    public boolean isSlotFailover() {
        return slotFailover;
    }

    /**
     * A comma-separated list of regular expressions that match the fully-qualified names of tables to be excluded from
     * monitoring
     */
    public void setTableExcludeList(String tableExcludeList) {
        this.tableExcludeList = tableExcludeList;
    }

    public String getTableExcludeList() {
        return tableExcludeList;
    }

    /**
     * A comma-separated list of regular expressions that match database names to be excluded from monitoring
     */
    public void setDatabaseExcludeList(String databaseExcludeList) {
        this.databaseExcludeList = databaseExcludeList;
    }

    public String getDatabaseExcludeList() {
        return databaseExcludeList;
    }

    /**
     * The URL to which notifications are POSTed as JSON. Required when 'http' is in the list of enabled channels.
     */
    public void setNotificationHttpUrl(String notificationHttpUrl) {
        this.notificationHttpUrl = notificationHttpUrl;
    }

    public String getNotificationHttpUrl() {
        return notificationHttpUrl;
    }

    /**
     * Specify how failures during converting of event should be handled, including: 'fail' throw an exception that the
     * column of event conversion is failed with unmatched schema type, causing the connector to be stopped. it could
     * need schema recovery to covert successfully; 'warn' (the default) the value of column of event that conversion
     * failed will be null and be logged with warn level; 'skip' the value of column of event that conversion failed
     * will be null and be logged with debug level.
     */
    public void setEventConvertingFailureHandlingMode(
            String eventConvertingFailureHandlingMode) {
        this.eventConvertingFailureHandlingMode = eventConvertingFailureHandlingMode;
    }

    public String getEventConvertingFailureHandlingMode() {
        return eventConvertingFailureHandlingMode;
    }

    /**
     * File containing the root certificate(s) against which the server is validated. See the Postgres JDBC SSL docs for
     * further information
     */
    public void setDatabaseSslrootcert(String databaseSslrootcert) {
        this.databaseSslrootcert = databaseSslrootcert;
    }

    public String getDatabaseSslrootcert() {
        return databaseSslrootcert;
    }

    /**
     * Maximum size of each batch of source records. Defaults to 2048.
     */
    public void setMaxBatchSize(int maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
    }

    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    /**
     * The name of the TopicNamingStrategy class that should be used to determine the topic name for data change, schema
     * change, transaction, heartbeat event etc.
     */
    public void setTopicNamingStrategy(String topicNamingStrategy) {
        this.topicNamingStrategy = topicNamingStrategy;
    }

    public String getTopicNamingStrategy() {
        return topicNamingStrategy;
    }

    /**
     * The criteria for running a snapshot upon startup of the connector. Select one of the following snapshot options:
     * 'always': The connector runs a snapshot every time that it starts. After the snapshot completes, the connector
     * begins to stream changes from the transaction log.; 'initial' (default): If the connector does not detect any
     * offsets for the logical server name, it runs a snapshot that captures the current full state of the configured
     * tables. After the snapshot completes, the connector begins to stream changes from the transaction log.
     * 'initial_only': The connector performs a snapshot as it does for the 'initial' option, but after the connector
     * completes the snapshot, it stops, and does not stream changes from the transaction log.; 'never': The connector
     * does not run a snapshot. Upon first startup, the connector immediately begins reading from the beginning of the
     * transaction log. 'exported': This option is deprecated; use 'initial' instead.; 'custom': The connector loads a
     * custom class to specify how the connector performs snapshots. For more information, see Custom snapshotter SPI in
     * the PostgreSQL connector documentation.
     */
    public void setSnapshotMode(String snapshotMode) {
        this.snapshotMode = snapshotMode;
    }

    public String getSnapshotMode() {
        return snapshotMode;
    }

    /**
     * When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be
     * snapshotted or not.
     */
    public void setSnapshotModeConfigurationBasedSnapshotData(
            boolean snapshotModeConfigurationBasedSnapshotData) {
        this.snapshotModeConfigurationBasedSnapshotData = snapshotModeConfigurationBasedSnapshotData;
    }

    public boolean isSnapshotModeConfigurationBasedSnapshotData() {
        return snapshotModeConfigurationBasedSnapshotData;
    }

    /**
     * The maximum size of chunk (number of documents/rows) for incremental snapshotting
     */
    public void setIncrementalSnapshotChunkSize(int incrementalSnapshotChunkSize) {
        this.incrementalSnapshotChunkSize = incrementalSnapshotChunkSize;
    }

    public int getIncrementalSnapshotChunkSize() {
        return incrementalSnapshotChunkSize;
    }

    /**
     * The name of the Postgres logical decoding slot created for streaming changes from a plugin. Defaults to 'debezium
     */
    public void setSlotName(String slotName) {
        this.slotName = slotName;
    }

    public String getSlotName() {
        return slotName;
    }

    /**
     * The job's owners emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2
     */
    public void setOpenlineageIntegrationJobOwners(
            String openlineageIntegrationJobOwners) {
        this.openlineageIntegrationJobOwners = openlineageIntegrationJobOwners;
    }

    public String getOpenlineageIntegrationJobOwners() {
        return openlineageIntegrationJobOwners;
    }

    /**
     * Path to OpenLineage file configuration. See https://openlineage.io/docs/client/java/configuration
     */
    public void setOpenlineageIntegrationConfigFilePath(
            String openlineageIntegrationConfigFilePath) {
        this.openlineageIntegrationConfigFilePath = openlineageIntegrationConfigFilePath;
    }

    public String getOpenlineageIntegrationConfigFilePath() {
        return openlineageIntegrationConfigFilePath;
    }

    /**
     * Time to wait before restarting connector after retriable exception occurs. Defaults to 10000ms.
     */
    public void setRetriableRestartConnectorWaitMs(
            long retriableRestartConnectorWaitMs) {
        this.retriableRestartConnectorWaitMs = retriableRestartConnectorWaitMs;
    }

    public long getRetriableRestartConnectorWaitMs() {
        return retriableRestartConnectorWaitMs;
    }

    /**
     * A delay period before a snapshot will begin, given in milliseconds. Defaults to 0 ms.
     */
    public void setSnapshotDelayMs(long snapshotDelayMs) {
        this.snapshotDelayMs = snapshotDelayMs;
    }

    public long getSnapshotDelayMs() {
        return snapshotDelayMs;
    }

    /**
     * The fully-qualified class name of the storage implementation for table metadata. The class must implement
     * io.debezium.relational.TableMappingStorage of io.debezium.relational.Table. Defaults to
     * io.debezium.relational.ConcurrentMapTableMappingStorage for in-memory storage.
     */
    public void setMemoryManagementTablesClass(
            String memoryManagementTablesClass) {
        this.memoryManagementTablesClass = memoryManagementTablesClass;
    }

    public String getMemoryManagementTablesClass() {
        return memoryManagementTablesClass;
    }

    /**
     * The maximum time in milliseconds to wait for task executor to shut down.
     */
    public void setExecutorShutdownTimeoutMs(long executorShutdownTimeoutMs) {
        this.executorShutdownTimeoutMs = executorShutdownTimeoutMs;
    }

    public long getExecutorShutdownTimeoutMs() {
        return executorShutdownTimeoutMs;
    }

    /**
     * When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be
     * snapshotted or not in case of error.
     */
    public void setSnapshotModeConfigurationBasedSnapshotOnDataError(
            boolean snapshotModeConfigurationBasedSnapshotOnDataError) {
        this.snapshotModeConfigurationBasedSnapshotOnDataError = snapshotModeConfigurationBasedSnapshotOnDataError;
    }

    public boolean isSnapshotModeConfigurationBasedSnapshotOnDataError() {
        return snapshotModeConfigurationBasedSnapshotOnDataError;
    }

    /**
     * The path to the file that will be used to record the database schema history
     */
    public void setSchemaHistoryInternalFileFilename(
            String schemaHistoryInternalFileFilename) {
        this.schemaHistoryInternalFileFilename = schemaHistoryInternalFileFilename;
    }

    public String getSchemaHistoryInternalFileFilename() {
        return schemaHistoryInternalFileFilename;
    }

    /**
     * Whether delete operations should be represented by a delete event and a subsequent tombstone event (true) or only
     * by a delete event (false). Emitting the tombstone event (the default behavior) allows Kafka to completely delete
     * all events pertaining to the given key once the source record got deleted.
     */
    public void setTombstonesOnDelete(boolean tombstonesOnDelete) {
        this.tombstonesOnDelete = tombstonesOnDelete;
    }

    public boolean isTombstonesOnDelete() {
        return tombstonesOnDelete;
    }

    /**
     * Determines the LSN flushing strategy. Options include: 'connector' (default) for Debezium managed LSN flushing
     * (replaces deprecated flush.lsn.source=true); 'manual' for externally managed LSN flushing (replaces deprecated
     * flush.lsn.source=false); 'connector_and_driver' for Debezium managed LSN flushing with the pgjdbc driver flushing
     * unmonitored LSNsusing server keepalive LSN, which prevents WAL growth on low-activity databases.
     */
    public void setLsnFlushMode(String lsnFlushMode) {
        this.lsnFlushMode = lsnFlushMode;
    }

    public String getLsnFlushMode() {
        return lsnFlushMode;
    }

    /**
     * Specify how binary (blob, binary, etc.) columns should be represented in change events, including: 'bytes'
     * represents binary data as byte array (default); 'base64' represents binary data as base64-encoded string;
     * 'base64-url-safe' represents binary data as base64-url-safe-encoded string; 'hex' represents binary data as
     * hex-encoded (base16) string
     */
    public void setBinaryHandlingMode(String binaryHandlingMode) {
        this.binaryHandlingMode = binaryHandlingMode;
    }

    public String getBinaryHandlingMode() {
        return binaryHandlingMode;
    }

    /**
     * Specify how DECIMAL and NUMERIC columns should be represented in change events, including: 'precise' (the
     * default) uses java.math.BigDecimal to represent values, which are encoded in the change events using a binary
     * representation and Kafka Connect's 'org.apache.kafka.connect.data.Decimal' type; 'string' uses string to
     * represent values; 'double' represents values using Java's 'double', which may not offer the precision but will be
     * far easier to use in consumers.
     */
    public void setDecimalHandlingMode(String decimalHandlingMode) {
        this.decimalHandlingMode = decimalHandlingMode;
    }

    public String getDecimalHandlingMode() {
        return decimalHandlingMode;
    }

    /**
     * When 'snapshot.query.mode' is set as custom, this setting must be set to specify a the name of the custom
     * implementation provided in the 'name()' method. The implementations must implement the 'SnapshotterQuery'
     * interface and is called to determine how to build queries during snapshot.
     */
    public void setSnapshotQueryModeCustomName(
            String snapshotQueryModeCustomName) {
        this.snapshotQueryModeCustomName = snapshotQueryModeCustomName;
    }

    public String getSnapshotQueryModeCustomName() {
        return snapshotQueryModeCustomName;
    }

    /**
     * The Kafka bootstrap server address used as input/output namespace/
     */
    public void setOpenlineageIntegrationDatasetKafkaBootstrapServers(
            String openlineageIntegrationDatasetKafkaBootstrapServers) {
        this.openlineageIntegrationDatasetKafkaBootstrapServers = openlineageIntegrationDatasetKafkaBootstrapServers;
    }

    public String getOpenlineageIntegrationDatasetKafkaBootstrapServers() {
        return openlineageIntegrationDatasetKafkaBootstrapServers;
    }

    /**
     * Flag specifying whether built-in tables should be ignored.
     */
    public void setTableIgnoreBuiltin(boolean tableIgnoreBuiltin) {
        this.tableIgnoreBuiltin = tableIgnoreBuiltin;
    }

    public boolean isTableIgnoreBuiltin() {
        return tableIgnoreBuiltin;
    }

    /**
     * The schemas for which events must not be captured
     */
    public void setSchemaExcludeList(String schemaExcludeList) {
        this.schemaExcludeList = schemaExcludeList;
    }

    public String getSchemaExcludeList() {
        return schemaExcludeList;
    }

    /**
     * The maximum number of excluded tables whose filter decision is cached. Beyond it the least recently used
     * decisions are evicted and evaluated again when asked for. The default of 0 keeps every decision, which is
     * fastest, but takes memory in proportion to the number of excluded tables on the server.
     */
    public void setTableFilterExcludedCacheSize(int tableFilterExcludedCacheSize) {
        this.tableFilterExcludedCacheSize = tableFilterExcludedCacheSize;
    }

    public int getTableFilterExcludedCacheSize() {
        return tableFilterExcludedCacheSize;
    }

    /**
     * This setting must be set to specify a list of tables/collections whose snapshot must be taken on creating or
     * restarting the connector.
     */
    public void setSnapshotIncludeCollectionList(
            String snapshotIncludeCollectionList) {
        this.snapshotIncludeCollectionList = snapshotIncludeCollectionList;
    }

    public String getSnapshotIncludeCollectionList() {
        return snapshotIncludeCollectionList;
    }

    /**
     * When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the stream should
     * start or not after snapshot.
     */
    public void setSnapshotModeConfigurationBasedStartStream(
            boolean snapshotModeConfigurationBasedStartStream) {
        this.snapshotModeConfigurationBasedStartStream = snapshotModeConfigurationBasedStartStream;
    }

    public boolean isSnapshotModeConfigurationBasedStartStream() {
        return snapshotModeConfigurationBasedStartStream;
    }

    /**
     * Enable to collect various kind of statistics, like latencies in record processing, and derived data like
     * quantiles. By default collecting statistics is enabled.
     */
    public void setStatisticsMetricsEnabled(boolean statisticsMetricsEnabled) {
        this.statisticsMetricsEnabled = statisticsMetricsEnabled;
    }

    public boolean isStatisticsMetricsEnabled() {
        return statisticsMetricsEnabled;
    }

    /**
     * Whether or not to drop the logical replication slot when the connector finishes orderly. By default the
     * replication is kept so that on restart progress can resume from the last recorded location
     */
    public void setSlotDropOnStop(boolean slotDropOnStop) {
        this.slotDropOnStop = slotDropOnStop;
    }

    public boolean isSlotDropOnStop() {
        return slotDropOnStop;
    }

    /**
     * Interval for looking for new signals in registered channels, given in milliseconds. Defaults to 5 seconds.
     */
    public void setSignalPollIntervalMs(long signalPollIntervalMs) {
        this.signalPollIntervalMs = signalPollIntervalMs;
    }

    public long getSignalPollIntervalMs() {
        return signalPollIntervalMs;
    }

    /**
     * List of notification channels names that are enabled.
     */
    public void setNotificationEnabledChannels(
            String notificationEnabledChannels) {
        this.notificationEnabledChannels = notificationEnabledChannels;
    }

    public String getNotificationEnabledChannels() {
        return notificationEnabledChannels;
    }

    /**
     * Controls which transaction isolation level is used. The default is 'serializable', which means that serializable
     * isolation level is used. When 'repeatable_read' is specified, connector runs the initial snapshot in REPEATABLE
     * READ isolation level. When 'read_committed' is specified, connector runs the initial snapshot in READ COMMITTED
     * isolation level. In 'read_uncommitted' is specified, connector runs the initial snapshot in READ UNCOMMITTED
     * isolation level.
     */
    public void setSnapshotIsolationMode(String snapshotIsolationMode) {
        this.snapshotIsolationMode = snapshotIsolationMode;
    }

    public String getSnapshotIsolationMode() {
        return snapshotIsolationMode;
    }

    /**
     * Specify how failures during processing of events (i.e. when encountering a corrupted event) should be handled,
     * including: 'fail' (the default) an exception indicating the problematic event and its position is raised, causing
     * the connector to be stopped; 'warn' the problematic event and its position will be logged and the event will be
     * skipped; 'ignore' the problematic event will be skipped.
     */
    public void setEventProcessingFailureHandlingMode(
            String eventProcessingFailureHandlingMode) {
        this.eventProcessingFailureHandlingMode = eventProcessingFailureHandlingMode;
    }

    public String getEventProcessingFailureHandlingMode() {
        return eventProcessingFailureHandlingMode;
    }

    /**
     * The maximum number of threads used to perform the snapshot. Defaults to 1.
     */
    public void setSnapshotMaxThreads(int snapshotMaxThreads) {
        this.snapshotMaxThreads = snapshotMaxThreads;
    }

    public int getSnapshotMaxThreads() {
        return snapshotMaxThreads;
    }

    /**
     * The name of the topic for the notifications. This is required in case 'sink' is in the list of enabled channels
     */
    public void setNotificationSinkTopicName(String notificationSinkTopicName) {
        this.notificationSinkTopicName = notificationSinkTopicName;
    }

    public String getNotificationSinkTopicName() {
        return notificationSinkTopicName;
    }

    /**
     * When 'snapshot.mode' is set as custom, this setting must be set to specify a the name of the custom
     * implementation provided in the 'name()' method. The implementations must implement the 'Snapshotter' interface
     * and is called on each app boot to determine whether to do a snapshot.
     */
    public void setSnapshotModeCustomName(String snapshotModeCustomName) {
        this.snapshotModeCustomName = snapshotModeCustomName;
    }

    public String getSnapshotModeCustomName() {
        return snapshotModeCustomName;
    }

    /**
     * Specify how schema names should be adjusted for compatibility with the message converter used by the connector,
     * including: 'avro' replaces the characters that cannot be used in the Avro type name with underscore;
     * 'avro_unicode' replaces the underscore or characters that cannot be used in the Avro type name with corresponding
     * unicode like _uxxxx. Note: _ is an escape sequence like backslash in Java;'none' does not apply any adjustment
     * (default)
     */
    public void setSchemaNameAdjustmentMode(String schemaNameAdjustmentMode) {
        this.schemaNameAdjustmentMode = schemaNameAdjustmentMode;
    }

    public String getSchemaNameAdjustmentMode() {
        return schemaNameAdjustmentMode;
    }

    /**
     * The fully-qualified class name of the storage implementation for schema metadata. The class must implement
     * io.debezium.relational.TableMappingStorage of io.debezium.relational.TableSchema. Defaults to
     * io.debezium.relational.ConcurrentMapTableMappingStorage for in-memory storage.
     */
    public void setMemoryManagementSchemasClass(
            String memoryManagementSchemasClass) {
        this.memoryManagementSchemasClass = memoryManagementSchemasClass;
    }

    public String getMemoryManagementSchemasClass() {
        return memoryManagementSchemasClass;
    }

    /**
     * Enable to skip publishing messages when there is no change in included columns.This would essentially filter
     * messages to be sent when there is no change in columns included as per
     * column.include.list/column.exclude.list.For Postgres - this would require REPLICA IDENTITY of table to be FULL.
     */
    public void setSkipMessagesWithoutChange(boolean skipMessagesWithoutChange) {
        this.skipMessagesWithoutChange = skipMessagesWithoutChange;
    }

    public boolean isSkipMessagesWithoutChange() {
        return skipMessagesWithoutChange;
    }

    /**
     * The tables for which changes are to be captured
     */
    public void setTableIncludeList(String tableIncludeList) {
        this.tableIncludeList = tableIncludeList;
    }

    public String getTableIncludeList() {
        return tableIncludeList;
    }

    /**
     * The databases for which changes are to be captured
     */
    public void setDatabaseIncludeList(String databaseIncludeList) {
        this.databaseIncludeList = databaseIncludeList;
    }

    public String getDatabaseIncludeList() {
        return databaseIncludeList;
    }

    /**
     * Specify how field names should be adjusted for compatibility with the message converter used by the connector,
     * including: 'avro' replaces the characters that cannot be used in the Avro type name with underscore;
     * 'avro_unicode' replaces the underscore or characters that cannot be used in the Avro type name with corresponding
     * unicode like _uxxxx. Note: _ is an escape sequence like backslash in Java;'none' does not apply any adjustment
     * (default)
     */
    public void setFieldNameAdjustmentMode(String fieldNameAdjustmentMode) {
        this.fieldNameAdjustmentMode = fieldNameAdjustmentMode;
    }

    public String getFieldNameAdjustmentMode() {
        return fieldNameAdjustmentMode;
    }

    /**
     * Any optional parameters used by logical decoding plugin. Semi-colon separated. E.g.
     * 'add-tables=public.table,public.table2;include-lsn=true'
     */
    public void setSlotStreamParams(String slotStreamParams) {
        this.slotStreamParams = slotStreamParams;
    }

    public String getSlotStreamParams() {
        return slotStreamParams;
    }

    /**
     * A delay period after the snapshot is completed and the streaming begins, given in milliseconds. Defaults to 0 ms.
     */
    public void setStreamingDelayMs(long streamingDelayMs) {
        this.streamingDelayMs = streamingDelayMs;
    }

    public long getStreamingDelayMs() {
        return streamingDelayMs;
    }

    /**
     * The job's namespace emitted by Debezium
     */
    public void setOpenlineageIntegrationJobNamespace(
            String openlineageIntegrationJobNamespace) {
        this.openlineageIntegrationJobNamespace = openlineageIntegrationJobNamespace;
    }

    public String getOpenlineageIntegrationJobNamespace() {
        return openlineageIntegrationJobNamespace;
    }

    /**
     * Time to wait for a query to execute, given in milliseconds. Defaults to 600 seconds (600,000 ms); zero means
     * there is no limit.
     */
    public void setDatabaseQueryTimeoutMs(int databaseQueryTimeoutMs) {
        this.databaseQueryTimeoutMs = databaseQueryTimeoutMs;
    }

    public int getDatabaseQueryTimeoutMs() {
        return databaseQueryTimeoutMs;
    }

    /**
     * The maximum number of records that should be loaded into memory while streaming. A value of '0' uses the default
     * JDBC fetch size.
     */
    public void setQueryFetchSize(int queryFetchSize) {
        this.queryFetchSize = queryFetchSize;
    }

    public int getQueryFetchSize() {
        return queryFetchSize;
    }

    /**
     * The schemas for which events should be captured
     */
    public void setSchemaIncludeList(String schemaIncludeList) {
        this.schemaIncludeList = schemaIncludeList;
    }

    public String getSchemaIncludeList() {
        return schemaIncludeList;
    }

    /**
     * Maximum time in milliseconds to wait for LSN flush operation to complete. If the flush operation does not
     * complete within this timeout, the action specified by lsn.flush.timeout.action will be taken. Defaults to 30
     * seconds.
     */
    public void setLsnFlushTimeoutMs(long lsnFlushTimeoutMs) {
        this.lsnFlushTimeoutMs = lsnFlushTimeoutMs;
    }

    public long getLsnFlushTimeoutMs() {
        return lsnFlushTimeoutMs;
    }

    /**
     * When enabled, uses the legacy table-per-thread parallel snapshot algorithm. When set to false (the default),
     * tables are split into chunks and processed across all snapshot threads, allowing for higher concurrency for
     * snapshots.
     */
    public void setLegacySnapshotMaxThreads(boolean legacySnapshotMaxThreads) {
        this.legacySnapshotMaxThreads = legacySnapshotMaxThreads;
    }

    public boolean isLegacySnapshotMaxThreads() {
        return legacySnapshotMaxThreads;
    }

    /**
     * Specify the constant that will be provided by Debezium to indicate that the original value is a toasted value not
     * provided by the database. If starts with 'hex:' prefix it is expected that the rest of the string represents
     * hexadecimal encoded octets.
     */
    public void setUnavailableValuePlaceholder(
            String unavailableValuePlaceholder) {
        this.unavailableValuePlaceholder = unavailableValuePlaceholder;
    }

    public String getUnavailableValuePlaceholder() {
        return unavailableValuePlaceholder;
    }

    /**
     * The query executed with every heartbeat.
     */
    public void setHeartbeatActionQuery(String heartbeatActionQuery) {
        this.heartbeatActionQuery = heartbeatActionQuery;
    }

    public String getHeartbeatActionQuery() {
        return heartbeatActionQuery;
    }

    /**
     * File containing the SSL Certificate for the client. See the Postgres SSL docs for further information
     */
    public void setDatabaseSslcert(String databaseSslcert) {
        this.databaseSslcert = databaseSslcert;
    }

    public String getDatabaseSslcert() {
        return databaseSslcert;
    }

    /**
     * Applies only when streaming changes using pgoutput.Determines the value for Replica Identity at table level. This
     * option will overwrite the existing value in databaseA comma-separated list of regular expressions that match
     * fully-qualified tables and Replica Identity value to be used in the table. Each expression must match the pattern
     * '{fully-qualified table name}:{replica identity}', where the table names could be defined as
     * (SCHEMA_NAME.TABLE_NAME), and the replica identity values are: DEFAULT - Records the old values of the columns of
     * the primary key, if any. This is the default for non-system tables.INDEX index_name - Records the old values of
     * the columns covered by the named index, that must be unique, not partial, not deferrable, and include only
     * columns marked NOT NULL. If this index is dropped, the behavior is the same as NOTHING.FULL - Records the old
     * values of all columns in the row.NOTHING - Records no information about the old row. This is the default for
     * system tables.
     */
    public void setReplicaIdentityAutosetValues(
            String replicaIdentityAutosetValues) {
        this.replicaIdentityAutosetValues = replicaIdentityAutosetValues;
    }

    public String getReplicaIdentityAutosetValues() {
        return replicaIdentityAutosetValues;
    }

    /**
     * Time to wait for new change events to appear after receiving no events, given in milliseconds. Defaults to 500
     * ms. Values will be capped at 5000 ms.
     */
    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    /**
     * The maximum number of collections or tables that can be captured by the connector. When this limit is exceeded,
     * the action specified by 'guardrail.collections.limit.action' will be taken. Set to 0 to disable this guardrail.
     */
    public void setGuardrailCollectionsMax(int guardrailCollectionsMax) {
        this.guardrailCollectionsMax = guardrailCollectionsMax;
    }

    public int getGuardrailCollectionsMax() {
        return guardrailCollectionsMax;
    }

    /**
     * Specify how INTERVAL columns should be represented in change events, including: 'string' represents values as an
     * exact ISO formatted string; 'numeric' (default) represents values using the inexact conversion into microseconds
     */
    public void setIntervalHandlingMode(String intervalHandlingMode) {
        this.intervalHandlingMode = intervalHandlingMode;
    }

    public String getIntervalHandlingMode() {
        return intervalHandlingMode;
    }

    /**
     * The prefix that is used to name heartbeat topics.Defaults to __debezium-heartbeat.
     */
    public void setHeartbeatTopicsPrefix(String heartbeatTopicsPrefix) {
        this.heartbeatTopicsPrefix = heartbeatTopicsPrefix;
    }

    public String getHeartbeatTopicsPrefix() {
        return heartbeatTopicsPrefix;
    }

    /**
     * The complete value of the Authorization header sent with every HTTP notification request, e.g. 'Bearer {token}'
     * or 'Basic {base64}'. Omitted when unset.
     */
    public void setNotificationHttpAuthorization(
            String notificationHttpAuthorization) {
        this.notificationHttpAuthorization = notificationHttpAuthorization;
    }

    public String getNotificationHttpAuthorization() {
        return notificationHttpAuthorization;
    }

    /**
     * Maximum time in milliseconds that the connector keeps reading the replication stream after the database server
     * terminates the connector's regular JDBC connection with SQLSTATE 57P01 (admin_shutdown), for example during a
     * fast shutdown, so that delivered changes can be confirmed before the server stops. A value above the sum of the
     * runtime's offset commit interval and status.update.interval.ms is a safe margin. Ignored when lsn.flush.mode is
     * manual. The default value of 0 disables draining.
     */
    public void setDatabaseShutdownDrainTimeoutMs(
            long databaseShutdownDrainTimeoutMs) {
        this.databaseShutdownDrainTimeoutMs = databaseShutdownDrainTimeoutMs;
    }

    public long getDatabaseShutdownDrainTimeoutMs() {
        return databaseShutdownDrainTimeoutMs;
    }

    /**
     * Frequency for sending replication connection status updates to the server, given in milliseconds. Defaults to 10
     * seconds (10,000 ms).
     */
    public void setStatusUpdateIntervalMs(int statusUpdateIntervalMs) {
        this.statusUpdateIntervalMs = statusUpdateIntervalMs;
    }

    public int getStatusUpdateIntervalMs() {
        return statusUpdateIntervalMs;
    }

    /**
     * Name of the database user to be used when connecting to the database.
     */
    public void setDatabaseUser(String databaseUser) {
        this.databaseUser = databaseUser;
    }

    public String getDatabaseUser() {
        return databaseUser;
    }

    /**
     * A comma-separated list of regular expressions matching the database-specific data type names that adds the data
     * type's original type and original length as parameters to the corresponding field schemas in the emitted change
     * records.
     */
    public void setDatatypePropagateSourceType(
            String datatypePropagateSourceType) {
        this.datatypePropagateSourceType = datatypePropagateSourceType;
    }

    public String getDatatypePropagateSourceType() {
        return datatypePropagateSourceType;
    }

    /**
     * Specify the strategy used for watermarking during an incremental snapshot: 'insert_insert' both open and close
     * signal is written into signal data collection (default); 'insert_delete' only open signal is written on signal
     * data collection, the close will delete the relative open signal;
     */
    public void setIncrementalSnapshotWatermarkingStrategy(
            String incrementalSnapshotWatermarkingStrategy) {
        this.incrementalSnapshotWatermarkingStrategy = incrementalSnapshotWatermarkingStrategy;
    }

    public String getIncrementalSnapshotWatermarkingStrategy() {
        return incrementalSnapshotWatermarkingStrategy;
    }

    /**
     * Length of an interval in milli-seconds in in which the connector periodically sends heartbeat messages to a
     * heartbeat topic. Use 0 to disable heartbeat messages. Disabled by default.
     */
    public void setHeartbeatIntervalMs(int heartbeatIntervalMs) {
        this.heartbeatIntervalMs = heartbeatIntervalMs;
    }

    public int getHeartbeatIntervalMs() {
        return heartbeatIntervalMs;
    }

    /**
     * When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be
     * snapshotted or not in case of error.
     */
    public void setSnapshotModeConfigurationBasedSnapshotOnSchemaError(
            boolean snapshotModeConfigurationBasedSnapshotOnSchemaError) {
        this.snapshotModeConfigurationBasedSnapshotOnSchemaError = snapshotModeConfigurationBasedSnapshotOnSchemaError;
    }

    public boolean isSnapshotModeConfigurationBasedSnapshotOnSchemaError() {
        return snapshotModeConfigurationBasedSnapshotOnSchemaError;
    }

    /**
     * Regular expressions matching columns to include in change events
     */
    public void setColumnIncludeList(String columnIncludeList) {
        this.columnIncludeList = columnIncludeList;
    }

    public String getColumnIncludeList() {
        return columnIncludeList;
    }

    /**
     * The name of the Postgres logical decoding plugin installed on the server. Supported values are 'decoderbufs' and
     * 'pgoutput'. Defaults to 'decoderbufs'.
     */
    public void setPluginName(String pluginName) {
        this.pluginName = pluginName;
    }

    public String getPluginName() {
        return pluginName;
    }

    /**
     * A comma-separated list of regular expressions matching fully-qualified names of columns that adds the columns
     * original type and original length as parameters to the corresponding field schemas in the emitted change records.
     */
    public void setColumnPropagateSourceType(String columnPropagateSourceType) {
        this.columnPropagateSourceType = columnPropagateSourceType;
    }

    public String getColumnPropagateSourceType() {
        return columnPropagateSourceType;
    }

    /**
     * The maximum number of retries on connection errors before failing (-1 = no limit, 0 = disabled, &gt; 0 = num of
     * retries).
     */
    public void setErrorsMaxRetries(int errorsMaxRetries) {
        this.errorsMaxRetries = errorsMaxRetries;
    }

    public int getErrorsMaxRetries() {
        return errorsMaxRetries;
    }

    /**
     * Password of the database user to be used when connecting to the database.
     */
    public void setDatabasePassword(String databasePassword) {
        this.databasePassword = databasePassword;
    }

    public String getDatabasePassword() {
        return databasePassword;
    }

    /**
     * The comma-separated list of operations to skip during streaming, defined as: 'c' for inserts/create; 'u' for
     * updates; 'd' for deletes, 't' for truncates, and 'none' to indicate nothing skipped. By default, only truncate
     * operations will be skipped.
     */
    public void setSkippedOperations(String skippedOperations) {
        this.skippedOperations = skippedOperations;
    }

    public String getSkippedOperations() {
        return skippedOperations;
    }

    /**
     * The job's description emitted by Debezium
     */
    public void setOpenlineageIntegrationJobDescription(
            String openlineageIntegrationJobDescription) {
        this.openlineageIntegrationJobDescription = openlineageIntegrationJobDescription;
    }

    public String getOpenlineageIntegrationJobDescription() {
        return openlineageIntegrationJobDescription;
    }

    /**
     * A comma-separated list of regular expressions that match the logical decoding message prefixes to be monitored.
     * All prefixes are monitored by default.
     */
    public void setMessagePrefixIncludeList(String messagePrefixIncludeList) {
        this.messagePrefixIncludeList = messagePrefixIncludeList;
    }

    public String getMessagePrefixIncludeList() {
        return messagePrefixIncludeList;
    }

    /**
     * Enable/Disable Debezium context headers that provides essential metadata for tracking and identifying the source
     * of CDC events in downstream processing systems.
     */
    public void setExtendedHeadersEnabled(boolean extendedHeadersEnabled) {
        this.extendedHeadersEnabled = extendedHeadersEnabled;
    }

    public boolean isExtendedHeadersEnabled() {
        return extendedHeadersEnabled;
    }

    /**
     * Maximum size of the queue for change events read from the database log but not yet recorded or forwarded.
     * Defaults to 8192, and should always be larger than the maximum batch size.
     */
    public void setMaxQueueSize(int maxQueueSize) {
        this.maxQueueSize = maxQueueSize;
    }

    public int getMaxQueueSize() {
        return maxQueueSize;
    }

    /**
     * Specify the action to take when a guardrail collections limit is exceeded: 'warn' (the default) logs a warning
     * message and continues processing; 'fail' stops the connector with an error.
     */
    public void setGuardrailCollectionsLimitAction(
            String guardrailCollectionsLimitAction) {
        this.guardrailCollectionsLimitAction = guardrailCollectionsLimitAction;
    }

    public String getGuardrailCollectionsLimitAction() {
        return guardrailCollectionsLimitAction;
    }

    /**
     * Regular expression identifying configuration keys whose values should be masked. When set, this custom pattern
     * replaces Debeziums default password masking pattern.
     */
    public void setCustomSanitizePattern(String customSanitizePattern) {
        this.customSanitizePattern = customSanitizePattern;
    }

    public String getCustomSanitizePattern() {
        return customSanitizePattern;
    }

    /**
     * Specify how HSTORE columns should be represented in change events, including: 'json' represents values as
     * string-ified JSON (default); 'map' represents values as a key/value map
     */
    public void setHstoreHandlingMode(String hstoreHandlingMode) {
        this.hstoreHandlingMode = hstoreHandlingMode;
    }

    public String getHstoreHandlingMode() {
        return hstoreHandlingMode;
    }

    /**
     * When 'snapshot.locking.mode' is set as custom, this setting must be set to specify a the name of the custom
     * implementation provided in the 'name()' method. The implementations must implement the 'SnapshotterLocking'
     * interface and is called to determine how to lock tables during schema snapshot.
     */
    public void setSnapshotLockingModeCustomName(
            String snapshotLockingModeCustomName) {
        this.snapshotLockingModeCustomName = snapshotLockingModeCustomName;
    }

    public String getSnapshotLockingModeCustomName() {
        return snapshotLockingModeCustomName;
    }

    /**
     * Enables transaction metadata extraction together with event counting
     */
    public void setProvideTransactionMetadata(boolean provideTransactionMetadata) {
        this.provideTransactionMetadata = provideTransactionMetadata;
    }

    public boolean isProvideTransactionMetadata() {
        return provideTransactionMetadata;
    }

    /**
     * Controls query used during the snapshot
     */
    public void setSnapshotQueryMode(String snapshotQueryMode) {
        this.snapshotQueryMode = snapshotQueryMode;
    }

    public String getSnapshotQueryMode() {
        return snapshotQueryMode;
    }

    /**
     * Topic prefix that identifies and provides a namespace for the particular database server/cluster is capturing
     * changes. The topic prefix should be unique across all other connectors, since it is used as a prefix for all
     * Kafka topic names that receive events emitted by this connector. Only alphanumeric characters, hyphens, dots and
     * underscores must be accepted.
     */
    public void setTopicPrefix(String topicPrefix) {
        this.topicPrefix = topicPrefix;
    }

    public String getTopicPrefix() {
        return topicPrefix;
    }

    /**
     * Time to wait between retry attempts when the connector fails to connect to a replication slot, given in
     * milliseconds. Defaults to 10 seconds (10,000 ms).
     */
    public void setSlotRetryDelayMs(long slotRetryDelayMs) {
        this.slotRetryDelayMs = slotRetryDelayMs;
    }

    public long getSlotRetryDelayMs() {
        return slotRetryDelayMs;
    }

    /**
     * Whether the connector parse table and column's comment to metadata object. Note: Enable this option will bring
     * the implications on memory usage. The number and size of ColumnImpl objects is what largely impacts how much
     * memory is consumed by the Debezium connectors, and adding a String to each of them can potentially be quite
     * heavy. The default is 'false'.
     */
    public void setIncludeSchemaComments(boolean includeSchemaComments) {
        this.includeSchemaComments = includeSchemaComments;
    }

    public boolean isIncludeSchemaComments() {
        return includeSchemaComments;
    }

    /**
     * The name of the SourceInfoStructMaker class that returns SourceInfo schema and struct.
     */
    public void setSourceinfoStructMaker(String sourceinfoStructMaker) {
        this.sourceinfoStructMaker = sourceinfoStructMaker;
    }

    public String getSourceinfoStructMaker() {
        return sourceinfoStructMaker;
    }

    /**
     * Enable Debezium to emit data lineage metadata through OpenLineage API
     */
    public void setOpenlineageIntegrationEnabled(
            boolean openlineageIntegrationEnabled) {
        this.openlineageIntegrationEnabled = openlineageIntegrationEnabled;
    }

    public boolean isOpenlineageIntegrationEnabled() {
        return openlineageIntegrationEnabled;
    }

    /**
     * Enable or disable TCP keep-alive probe to avoid dropping TCP connection
     */
    public void setDatabaseTcpkeepalive(boolean databaseTcpkeepalive) {
        this.databaseTcpkeepalive = databaseTcpkeepalive;
    }

    public boolean isDatabaseTcpkeepalive() {
        return databaseTcpkeepalive;
    }

    /**
     * Applies only when streaming changes using pgoutput.Determine how creation of a publication should work, the
     * default is all_tables.DISABLED - The connector will not attempt to create a publication at all. The expectation
     * is that the user has created the publication up-front. If the publication isn't found to exist upon startup, the
     * connector will throw an exception and stop.ALL_TABLES - If no publication exists, the connector will create a new
     * publication for all tables. Note this requires that the configured user has access. If the publication already
     * exists, it will be used. i.e CREATE PUBLICATION {publication_name} FOR ALL TABLES;FILTERED - If no publication
     * exists, the connector will create a new publication for all those tables matchingthe current filter configuration
     * (see table/database include/exclude list properties). If the publication already exists, it will be used. i.e
     * CREATE PUBLICATION {publication_name} FOR TABLE {tbl1, tbl2, etc}
     */
    public void setPublicationAutocreateMode(String publicationAutocreateMode) {
        this.publicationAutocreateMode = publicationAutocreateMode;
    }

    public String getPublicationAutocreateMode() {
        return publicationAutocreateMode;
    }

    /**
     * A boolean that determines whether the connector should publish changes via the partition root. When true, changes
     * are published through partition root. When false, changes are published directly.
     */
    public void setPublishViaPartitionRoot(boolean publishViaPartitionRoot) {
        this.publishViaPartitionRoot = publishViaPartitionRoot;
    }

    public boolean isPublishViaPartitionRoot() {
        return publishViaPartitionRoot;
    }

    /**
     * Maximum size of the queue in bytes for change events read from the database log but not yet recorded or
     * forwarded. Defaults to 0. Mean the feature is not enabled
     */
    public void setMaxQueueSizeInBytes(long maxQueueSizeInBytes) {
        this.maxQueueSizeInBytes = maxQueueSizeInBytes;
    }

    public long getMaxQueueSizeInBytes() {
        return maxQueueSizeInBytes;
    }

    /**
     * The maximum number of retries after encountering an error emitting a window event (-1 = no limit, 0 = disabled,
     * &gt; 0 = num of retries). Defaults to 0.
     */
    public void setSignalEmitFailureMaxRetries(int signalEmitFailureMaxRetries) {
        this.signalEmitFailureMaxRetries = signalEmitFailureMaxRetries;
    }

    public int getSignalEmitFailureMaxRetries() {
        return signalEmitFailureMaxRetries;
    }

    /**
     * Time, date, and timestamps can be represented with different kinds of precisions, including: 'adaptive' (the
     * default) bases the precision of time, date, and timestamp values on the database column's precision;
     * 'adaptive_time_microseconds' like 'adaptive' mode, but TIME fields always use microseconds precision; 'connect'
     * always represents time, date, and timestamp values using Kafka Connect's built-in representations for Time, Date,
     * and Timestamp, which uses millisecond precision regardless of the database columns' precision; 'isostring'
     * represents time, date, and timestamp values as ISO-8601 formatted strings at the UTC time zone; 'structured'
     * represents time, date, timestamp, and datetime values as Kafka Connect structs with separate calendar and clock
     * components; 'microseconds' always represents time, date, and timestamp values using microsecond precision;
     * 'nanoseconds' always represents time, date, and timestamp values using nanosecond precision.
     */
    public void setTimePrecisionMode(String timePrecisionMode) {
        this.timePrecisionMode = timePrecisionMode;
    }

    public String getTimePrecisionMode() {
        return timePrecisionMode;
    }

    /**
     * A comma-separated list of regular expressions that match the logical decoding message prefixes to be excluded
     * from monitoring.
     */
    public void setMessagePrefixExcludeList(String messagePrefixExcludeList) {
        this.messagePrefixExcludeList = messagePrefixExcludeList;
    }

    public String getMessagePrefixExcludeList() {
        return messagePrefixExcludeList;
    }

    /**
     * When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be
     * snapshotted or not.
     */
    public void setSnapshotModeConfigurationBasedSnapshotSchema(
            boolean snapshotModeConfigurationBasedSnapshotSchema) {
        this.snapshotModeConfigurationBasedSnapshotSchema = snapshotModeConfigurationBasedSnapshotSchema;
    }

    public boolean isSnapshotModeConfigurationBasedSnapshotSchema() {
        return snapshotModeConfigurationBasedSnapshotSchema;
    }

    /**
     * Specify how often (in ms) the xmin will be fetched from the replication slot. This xmin value is exposed by the
     * slot which gives a lower bound of where a new replication slot could start from. The lower the value, the more
     * likely this value is to be the current 'true' value, but the bigger the performance cost. The bigger the value,
     * the less likely this value is to be the current 'true' value, but the lower the performance penalty. The default
     * is set to 0 ms, which disables tracking xmin.
     */
    public void setXminFetchIntervalMs(long xminFetchIntervalMs) {
        this.xminFetchIntervalMs = xminFetchIntervalMs;
    }

    public long getXminFetchIntervalMs() {
        return xminFetchIntervalMs;
    }

    /**
     * Optional list of post processors. The processors are defined using '{post.processor.prefix}.type' config option
     * and configured using options '{post.processor.prefix}.{option}'
     */
    public void setPostProcessors(String postProcessors) {
        this.postProcessors = postProcessors;
    }

    public String getPostProcessors() {
        return postProcessors;
    }

    /**
     * Action to take when an LSN flush timeout occurs. Options include: 'fail' (default) to fail the connector; 'warn'
     * to log a warning and continue processing; 'ignore' to continue processing and ignore the timeout.
     */
    public void setLsnFlushTimeoutAction(String lsnFlushTimeoutAction) {
        this.lsnFlushTimeoutAction = lsnFlushTimeoutAction;
    }

    public String getLsnFlushTimeoutAction() {
        return lsnFlushTimeoutAction;
    }

    /**
     * Port of the database server.
     */
    public void setDatabasePort(int databasePort) {
        this.databasePort = databasePort;
    }

    public int getDatabasePort() {
        return databasePort;
    }

    /**
     * Regular expressions matching columns to exclude from change events
     */
    public void setColumnExcludeList(String columnExcludeList) {
        this.columnExcludeList = columnExcludeList;
    }

    public String getColumnExcludeList() {
        return columnExcludeList;
    }

    /**
     * Number of retries after the first failed HTTP notification delivery attempt. Terminal notifications
     * (COMPLETED/ABORTED/SKIPPED) are always retried at least 3 times.
     */
    public void setNotificationHttpRetries(int notificationHttpRetries) {
        this.notificationHttpRetries = notificationHttpRetries;
    }

    public int getNotificationHttpRetries() {
        return notificationHttpRetries;
    }

    /**
     * Specify whether the fields of data type not supported by Debezium should be processed: 'false' (the default)
     * omits the fields; 'true' converts the field into an implementation dependent binary representation.
     */
    public void setIncludeUnknownDatatypes(boolean includeUnknownDatatypes) {
        this.includeUnknownDatatypes = includeUnknownDatatypes;
    }

    public boolean isIncludeUnknownDatatypes() {
        return includeUnknownDatatypes;
    }

    /**
     * Resolvable hostname or IP address of the database server.
     */
    public void setDatabaseHostname(String databaseHostname) {
        this.databaseHostname = databaseHostname;
    }

    public String getDatabaseHostname() {
        return databaseHostname;
    }

    /**
     * The maximum time in milliseconds to wait for connection validation to complete. Defaults to 60 seconds.
     */
    public void setConnectionValidationTimeoutMs(
            long connectionValidationTimeoutMs) {
        this.connectionValidationTimeoutMs = connectionValidationTimeoutMs;
    }

    public long getConnectionValidationTimeoutMs() {
        return connectionValidationTimeoutMs;
    }

    @Override
    protected Configuration createConnectorConfiguration() {
        final Configuration.Builder configBuilder = Configuration.create();
        
        addPropertyIfNotNull(configBuilder, "snapshot.locking.mode", snapshotLockingMode);
        addPropertyIfNotNull(configBuilder, "message.key.columns", messageKeyColumns);
        addPropertyIfNotNull(configBuilder, "transaction.metadata.factory", transactionMetadataFactory);
        addPropertyIfNotNull(configBuilder, "notification.http.allow.private.networks", notificationHttpAllowPrivateNetworks);
        addPropertyIfNotNull(configBuilder, "custom.metric.tags", customMetricTags);
        addPropertyIfNotNull(configBuilder, "publication.name", publicationName);
        addPropertyIfNotNull(configBuilder, "notification.http.timeout.ms", notificationHttpTimeoutMs);
        addPropertyIfNotNull(configBuilder, "signal.enabled.channels", signalEnabledChannels);
        addPropertyIfNotNull(configBuilder, "signal.emit.failure.backoff.ms", signalEmitFailureBackoffMs);
        addPropertyIfNotNull(configBuilder, "schema.refresh.mode", schemaRefreshMode);
        addPropertyIfNotNull(configBuilder, "slot.max.retries", slotMaxRetries);
        addPropertyIfNotNull(configBuilder, "database.sslmode", databaseSslmode);
        addPropertyIfNotNull(configBuilder, "signal.data.collection", signalDataCollection);
        addPropertyIfNotNull(configBuilder, "database.initial.statements", databaseInitialStatements);
        addPropertyIfNotNull(configBuilder, "converters", converters);
        addPropertyIfNotNull(configBuilder, "database.sslfactory", databaseSslfactory);
        addPropertyIfNotNull(configBuilder, "snapshot.fetch.size", snapshotFetchSize);
        addPropertyIfNotNull(configBuilder, "snapshot.max.threads.multiplier", snapshotMaxThreadsMultiplier);
        addPropertyIfNotNull(configBuilder, "snapshot.lock.timeout.ms", snapshotLockTimeoutMs);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.tags", openlineageIntegrationJobTags);
        addPropertyIfNotNull(configBuilder, "database.dbname", databaseDbname);
        addPropertyIfNotNull(configBuilder, "database.sslkey", databaseSslkey);
        addPropertyIfNotNull(configBuilder, "snapshot.tables.order.by.row.count", snapshotTablesOrderByRowCount);
        addPropertyIfNotNull(configBuilder, "snapshot.select.statement.overrides", snapshotSelectStatementOverrides);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.allow.schema.changes", incrementalSnapshotAllowSchemaChanges);
        addPropertyIfNotNull(configBuilder, "database.sslpassword", databaseSslpassword);
        addPropertyIfNotNull(configBuilder, "signal.data.collection.validation.enabled", signalDataCollectionValidationEnabled);
        addPropertyIfNotNull(configBuilder, "slot.failover", slotFailover);
        addPropertyIfNotNull(configBuilder, "table.exclude.list", tableExcludeList);
        addPropertyIfNotNull(configBuilder, "database.exclude.list", databaseExcludeList);
        addPropertyIfNotNull(configBuilder, "notification.http.url", notificationHttpUrl);
        addPropertyIfNotNull(configBuilder, "event.converting.failure.handling.mode", eventConvertingFailureHandlingMode);
        addPropertyIfNotNull(configBuilder, "database.sslrootcert", databaseSslrootcert);
        addPropertyIfNotNull(configBuilder, "max.batch.size", maxBatchSize);
        addPropertyIfNotNull(configBuilder, "topic.naming.strategy", topicNamingStrategy);
        addPropertyIfNotNull(configBuilder, "snapshot.mode", snapshotMode);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.data", snapshotModeConfigurationBasedSnapshotData);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.chunk.size", incrementalSnapshotChunkSize);
        addPropertyIfNotNull(configBuilder, "slot.name", slotName);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.owners", openlineageIntegrationJobOwners);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.config.file.path", openlineageIntegrationConfigFilePath);
        addPropertyIfNotNull(configBuilder, "retriable.restart.connector.wait.ms", retriableRestartConnectorWaitMs);
        addPropertyIfNotNull(configBuilder, "snapshot.delay.ms", snapshotDelayMs);
        addPropertyIfNotNull(configBuilder, "memory.management.tables.class", memoryManagementTablesClass);
        addPropertyIfNotNull(configBuilder, "executor.shutdown.timeout.ms", executorShutdownTimeoutMs);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.on.data.error", snapshotModeConfigurationBasedSnapshotOnDataError);
        addPropertyIfNotNull(configBuilder, "schema.history.internal.file.filename", schemaHistoryInternalFileFilename);
        addPropertyIfNotNull(configBuilder, "tombstones.on.delete", tombstonesOnDelete);
        addPropertyIfNotNull(configBuilder, "lsn.flush.mode", lsnFlushMode);
        addPropertyIfNotNull(configBuilder, "binary.handling.mode", binaryHandlingMode);
        addPropertyIfNotNull(configBuilder, "decimal.handling.mode", decimalHandlingMode);
        addPropertyIfNotNull(configBuilder, "snapshot.query.mode.custom.name", snapshotQueryModeCustomName);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.dataset.kafka.bootstrap.servers", openlineageIntegrationDatasetKafkaBootstrapServers);
        addPropertyIfNotNull(configBuilder, "table.ignore.builtin", tableIgnoreBuiltin);
        addPropertyIfNotNull(configBuilder, "schema.exclude.list", schemaExcludeList);
        addPropertyIfNotNull(configBuilder, "table.filter.excluded.cache.size", tableFilterExcludedCacheSize);
        addPropertyIfNotNull(configBuilder, "snapshot.include.collection.list", snapshotIncludeCollectionList);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.start.stream", snapshotModeConfigurationBasedStartStream);
        addPropertyIfNotNull(configBuilder, "statistics.metrics.enabled", statisticsMetricsEnabled);
        addPropertyIfNotNull(configBuilder, "slot.drop.on.stop", slotDropOnStop);
        addPropertyIfNotNull(configBuilder, "signal.poll.interval.ms", signalPollIntervalMs);
        addPropertyIfNotNull(configBuilder, "notification.enabled.channels", notificationEnabledChannels);
        addPropertyIfNotNull(configBuilder, "snapshot.isolation.mode", snapshotIsolationMode);
        addPropertyIfNotNull(configBuilder, "event.processing.failure.handling.mode", eventProcessingFailureHandlingMode);
        addPropertyIfNotNull(configBuilder, "snapshot.max.threads", snapshotMaxThreads);
        addPropertyIfNotNull(configBuilder, "notification.sink.topic.name", notificationSinkTopicName);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.custom.name", snapshotModeCustomName);
        addPropertyIfNotNull(configBuilder, "schema.name.adjustment.mode", schemaNameAdjustmentMode);
        addPropertyIfNotNull(configBuilder, "memory.management.schemas.class", memoryManagementSchemasClass);
        addPropertyIfNotNull(configBuilder, "skip.messages.without.change", skipMessagesWithoutChange);
        addPropertyIfNotNull(configBuilder, "table.include.list", tableIncludeList);
        addPropertyIfNotNull(configBuilder, "database.include.list", databaseIncludeList);
        addPropertyIfNotNull(configBuilder, "field.name.adjustment.mode", fieldNameAdjustmentMode);
        addPropertyIfNotNull(configBuilder, "slot.stream.params", slotStreamParams);
        addPropertyIfNotNull(configBuilder, "streaming.delay.ms", streamingDelayMs);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.namespace", openlineageIntegrationJobNamespace);
        addPropertyIfNotNull(configBuilder, "database.query.timeout.ms", databaseQueryTimeoutMs);
        addPropertyIfNotNull(configBuilder, "query.fetch.size", queryFetchSize);
        addPropertyIfNotNull(configBuilder, "schema.include.list", schemaIncludeList);
        addPropertyIfNotNull(configBuilder, "lsn.flush.timeout.ms", lsnFlushTimeoutMs);
        addPropertyIfNotNull(configBuilder, "legacy.snapshot.max.threads", legacySnapshotMaxThreads);
        addPropertyIfNotNull(configBuilder, "unavailable.value.placeholder", unavailableValuePlaceholder);
        addPropertyIfNotNull(configBuilder, "heartbeat.action.query", heartbeatActionQuery);
        addPropertyIfNotNull(configBuilder, "database.sslcert", databaseSslcert);
        addPropertyIfNotNull(configBuilder, "replica.identity.autoset.values", replicaIdentityAutosetValues);
        addPropertyIfNotNull(configBuilder, "poll.interval.ms", pollIntervalMs);
        addPropertyIfNotNull(configBuilder, "guardrail.collections.max", guardrailCollectionsMax);
        addPropertyIfNotNull(configBuilder, "interval.handling.mode", intervalHandlingMode);
        addPropertyIfNotNull(configBuilder, "heartbeat.topics.prefix", heartbeatTopicsPrefix);
        addPropertyIfNotNull(configBuilder, "notification.http.authorization", notificationHttpAuthorization);
        addPropertyIfNotNull(configBuilder, "database.shutdown.drain.timeout.ms", databaseShutdownDrainTimeoutMs);
        addPropertyIfNotNull(configBuilder, "status.update.interval.ms", statusUpdateIntervalMs);
        addPropertyIfNotNull(configBuilder, "database.user", databaseUser);
        addPropertyIfNotNull(configBuilder, "datatype.propagate.source.type", datatypePropagateSourceType);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.watermarking.strategy", incrementalSnapshotWatermarkingStrategy);
        addPropertyIfNotNull(configBuilder, "heartbeat.interval.ms", heartbeatIntervalMs);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.on.schema.error", snapshotModeConfigurationBasedSnapshotOnSchemaError);
        addPropertyIfNotNull(configBuilder, "column.include.list", columnIncludeList);
        addPropertyIfNotNull(configBuilder, "plugin.name", pluginName);
        addPropertyIfNotNull(configBuilder, "column.propagate.source.type", columnPropagateSourceType);
        addPropertyIfNotNull(configBuilder, "errors.max.retries", errorsMaxRetries);
        addPropertyIfNotNull(configBuilder, "database.password", databasePassword);
        addPropertyIfNotNull(configBuilder, "skipped.operations", skippedOperations);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.description", openlineageIntegrationJobDescription);
        addPropertyIfNotNull(configBuilder, "message.prefix.include.list", messagePrefixIncludeList);
        addPropertyIfNotNull(configBuilder, "extended.headers.enabled", extendedHeadersEnabled);
        addPropertyIfNotNull(configBuilder, "max.queue.size", maxQueueSize);
        addPropertyIfNotNull(configBuilder, "guardrail.collections.limit.action", guardrailCollectionsLimitAction);
        addPropertyIfNotNull(configBuilder, "custom.sanitize.pattern", customSanitizePattern);
        addPropertyIfNotNull(configBuilder, "hstore.handling.mode", hstoreHandlingMode);
        addPropertyIfNotNull(configBuilder, "snapshot.locking.mode.custom.name", snapshotLockingModeCustomName);
        addPropertyIfNotNull(configBuilder, "provide.transaction.metadata", provideTransactionMetadata);
        addPropertyIfNotNull(configBuilder, "snapshot.query.mode", snapshotQueryMode);
        addPropertyIfNotNull(configBuilder, "topic.prefix", topicPrefix);
        addPropertyIfNotNull(configBuilder, "slot.retry.delay.ms", slotRetryDelayMs);
        addPropertyIfNotNull(configBuilder, "include.schema.comments", includeSchemaComments);
        addPropertyIfNotNull(configBuilder, "sourceinfo.struct.maker", sourceinfoStructMaker);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.enabled", openlineageIntegrationEnabled);
        addPropertyIfNotNull(configBuilder, "database.tcpKeepAlive", databaseTcpkeepalive);
        addPropertyIfNotNull(configBuilder, "publication.autocreate.mode", publicationAutocreateMode);
        addPropertyIfNotNull(configBuilder, "publish.via.partition.root", publishViaPartitionRoot);
        addPropertyIfNotNull(configBuilder, "max.queue.size.in.bytes", maxQueueSizeInBytes);
        addPropertyIfNotNull(configBuilder, "signal.emit.failure.max.retries", signalEmitFailureMaxRetries);
        addPropertyIfNotNull(configBuilder, "time.precision.mode", timePrecisionMode);
        addPropertyIfNotNull(configBuilder, "message.prefix.exclude.list", messagePrefixExcludeList);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.schema", snapshotModeConfigurationBasedSnapshotSchema);
        addPropertyIfNotNull(configBuilder, "xmin.fetch.interval.ms", xminFetchIntervalMs);
        addPropertyIfNotNull(configBuilder, "post.processors", postProcessors);
        addPropertyIfNotNull(configBuilder, "lsn.flush.timeout.action", lsnFlushTimeoutAction);
        addPropertyIfNotNull(configBuilder, "database.port", databasePort);
        addPropertyIfNotNull(configBuilder, "column.exclude.list", columnExcludeList);
        addPropertyIfNotNull(configBuilder, "notification.http.retries", notificationHttpRetries);
        addPropertyIfNotNull(configBuilder, "include.unknown.datatypes", includeUnknownDatatypes);
        addPropertyIfNotNull(configBuilder, "database.hostname", databaseHostname);
        addPropertyIfNotNull(configBuilder, "connection.validation.timeout.ms", connectionValidationTimeoutMs);
        
        return configBuilder.build();
    }

    @Override
    protected Class configureConnectorClass() {
        return PostgresConnector.class;
    }

    @Override
    protected ConfigurationValidation validateConnectorConfiguration() {
        if (isFieldValueNotSet(databasePassword)) {
        	return ConfigurationValidation.notValid("Required field 'databasePassword' must be set.");
        }
        if (isFieldValueNotSet(topicPrefix)) {
        	return ConfigurationValidation.notValid("Required field 'topicPrefix' must be set.");
        }
        return ConfigurationValidation.valid();
    }

    @Override
    public String getConnectorDatabaseType() {
        return "postgres";
    }
}