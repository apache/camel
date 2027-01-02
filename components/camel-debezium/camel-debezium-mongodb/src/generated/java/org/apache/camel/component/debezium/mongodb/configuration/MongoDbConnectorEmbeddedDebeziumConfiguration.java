package org.apache.camel.component.debezium.mongodb.configuration;

import javax.annotation.processing.Generated;
import io.debezium.config.Configuration;
import io.debezium.connector.mongodb.MongoDbConnector;
import org.apache.camel.component.debezium.configuration.ConfigurationValidation;
import org.apache.camel.component.debezium.configuration.EmbeddedDebeziumConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@Generated("org.apache.camel.maven.GenerateConnectorConfigMojo")
@UriParams
public class MongoDbConnectorEmbeddedDebeziumConfiguration
        extends
            EmbeddedDebeziumConfiguration {

    private static final String LABEL_NAME = "consumer,mongodb";
    @UriParam(label = LABEL_NAME, description = "Class to make transaction context & transaction struct/schemas", defaultValue = "io.debezium.pipeline.txmetadata.DefaultTransactionMetadataFactory")
    private String transactionMetadataFactory = "io.debezium.pipeline.txmetadata.DefaultTransactionMetadataFactory";
    @UriParam(label = LABEL_NAME, description = "The maximum approximate size in bytes of the change stream events that the connector prefetches from MongoDB and holds in memory before they are placed into the change event queue. The size of each event is estimated from its decoded documents. This limit applies in addition to 'cursor.buffer.max.events'. Defaults to 0, which means the feature is not enabled.", defaultValue = "0")
    private long cursorBufferMaxBytes = 0;
    @UriParam(label = LABEL_NAME, description = "When true, the SSRF guard permits notification URLs that resolve to loopback, site-local or link-local addresses (e.g. an in-cluster Service). Defaults to false so only public addresses are allowed.", defaultValue = "false")
    private boolean notificationHttpAllowPrivateNetworks = false;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of key-value pairs that are appended to the MBean object name. Keys must be valid JMX ObjectName property keys. For example: k1=v1,k2=v2")
    private String customMetricTags;
    @UriParam(label = LABEL_NAME, description = "Database connection string.")
    @Metadata(required = true)
    private String mongodbConnectionString;
    @UriParam(label = LABEL_NAME, description = "Password to be used when connecting to MongoDB, if necessary.", secret = true)
    private String mongodbPassword;
    @UriParam(label = LABEL_NAME, description = "This class must implement the 'MongoDbAuthProvider' interface and is called on each app boot to provide the MongoDB credentials from the provided config.", defaultValue = "io.debezium.connector.mongodb.connection.DefaultMongoDbAuthProvider")
    private String mongodbAuthenticationClass = "io.debezium.connector.mongodb.connection.DefaultMongoDbAuthProvider";
    @UriParam(label = LABEL_NAME, description = "The mode used by the aggregation pipeline to match events based on included/excluded database and collection namesOptions include: 'regex' (the default) Database and collection includes/excludes are evaluated as regular expressions; 'literal' Database and collection includes/excludes are evaluated as comma-separated list of string literals; ", defaultValue = "regex")
    private String filtersMatchMode = "regex";
    @UriParam(label = LABEL_NAME, description = "Connect and read timeout, in milliseconds, for HTTP notification delivery.", defaultValue = "5s", javaType = "java.time.Duration")
    private int notificationHttpTimeoutMs = 5000;
    @UriParam(label = LABEL_NAME, description = "List of channels names that are enabled. Source channel is enabled by default", defaultValue = "source")
    private String signalEnabledChannels = "source";
    @UriParam(label = LABEL_NAME, description = "Duration to sleep for after encountering an error emitting a window event, given in milliseconds. Defaults to 10 seconds.", defaultValue = "10s", javaType = "java.time.Duration")
    private long signalEmitFailureBackoffMs = 10000;
    @UriParam(label = LABEL_NAME, description = "The maximum processing time in milliseconds to wait for the oplog cursor to process a single poll request", javaType = "java.time.Duration")
    private int cursorMaxAwaitTimeMs;
    @UriParam(label = LABEL_NAME, description = "The type of trust store file. This is optional and only needed if 'mongodb.ssl.truststore' is configured.", defaultValue = "PKCS12")
    private String mongodbSslTruststoreType = "PKCS12";
    @UriParam(label = LABEL_NAME, description = "The server selection timeout, given in milliseconds. Defaults to 10 seconds (10,000 ms).", defaultValue = "30s", javaType = "java.time.Duration")
    private int mongodbServerSelectionTimeoutMs = 30000;
    @UriParam(label = LABEL_NAME, description = "The scope of captured changes. Options include: 'deployment' (the default) to capture changes from the entire MongoDB deployment; 'database' to capture changes from a specific MongoDB database'collection' to capture changes from a specific MongoDB collection", defaultValue = "deployment")
    private String captureScope = "deployment";
    @UriParam(label = LABEL_NAME, description = "The name of the data collection that is used to send signals/commands to Debezium. For multi-partition mode connectors, multiple signal data collections can be specified as a comma-separated list. Signaling is disabled when not set.")
    private String signalDataCollection;
    @UriParam(label = LABEL_NAME, description = "Optional list of custom converters that would be used instead of default ones. The converters are defined using '{converter.prefix}.type' config option and configured using options '{converter.prefix}.{option}'")
    private String converters;
    @UriParam(label = LABEL_NAME, description = "The maximum number of records that should be loaded into memory while performing a snapshot.")
    private int snapshotFetchSize;
    @UriParam(label = LABEL_NAME, description = "The factor used to scale the number of snapshot chunks per table. The default behavior is to take 'row_count/snapshot.max.threads' to compute the number of rows per chunks. This may not be ideal for larger tables, and using the multiplier, the formula is adjusted to increase the number of chunks by using 'row_count/(snapshot.max.threads * snapshot.max.threads.multiplier).", defaultValue = "1")
    private int snapshotMaxThreadsMultiplier = 1;
    @UriParam(label = LABEL_NAME, description = "The job's tags emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2")
    private String openlineageIntegrationJobTags;
    @UriParam(label = LABEL_NAME, description = "Interval for looking for new, removed, or changed replica sets, given in milliseconds. Defaults to 30 seconds (30,000 ms).", defaultValue = "30s", javaType = "java.time.Duration")
    private long mongodbPollIntervalMs = 30000;
    @UriParam(label = LABEL_NAME, description = "The type of key store file. This is optional and only needed if 'mongodb.ssl.keystore' is configured.", defaultValue = "PKCS12")
    private String mongodbSslKeystoreType = "PKCS12";
    @UriParam(label = LABEL_NAME, description = "The order used to construct the effective MongoDB aggregation stream pipeline Options include: 'internal_first' (the default) Internal stages defined by the connector are applied first; 'user_first' Stages defined by the 'cursor.pipeline' property are applied first; 'user_only' Stages defined by the 'cursor.pipeline' property will replace internal stages defined by the connector; ", defaultValue = "internal_first")
    private String cursorPipelineOrder = "internal_first";
    @UriParam(label = LABEL_NAME, description = "Detect schema change during an incremental snapshot and re-select a current chunk to avoid locking DDLs. Note that changes to a primary key are not supported and can cause incorrect results if performed during an incremental snapshot. Another limitation is that if a schema change affects only columns' default values, then the change won't be detected until the DDL is processed from the binlog stream. This doesn't affect the snapshot events' values, but the schema of snapshot events may have outdated defaults.", defaultValue = "false")
    private boolean incrementalSnapshotAllowSchemaChanges = false;
    @UriParam(label = LABEL_NAME, description = "Enables validation of 'signal.data.collection': existence, accepted shape, and (where applicable) column count and sizing.", defaultValue = "false")
    private boolean signalDataCollectionValidationEnabled = false;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of the fully-qualified names of fields that should be excluded from change event message values")
    private String fieldExcludeList;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions or literals that match the database names for which changes are to be excluded")
    private String databaseExcludeList;
    @UriParam(label = LABEL_NAME, description = "The URL to which notifications are POSTed as JSON. Required when 'http' is in the list of enabled channels.")
    private String notificationHttpUrl;
    @UriParam(label = LABEL_NAME, description = "Specify how failures during converting of event should be handled, including: 'fail' throw an exception that the column of event conversion is failed with unmatched schema type, causing the connector to be stopped. it could need schema recovery to covert successfully; 'warn' (the default) the value of column of event that conversion failed will be null and be logged with warn level; 'skip' the value of column of event that conversion failed will be null and be logged with debug level.", defaultValue = "warn")
    private String eventConvertingFailureHandlingMode = "warn";
    @UriParam(label = LABEL_NAME, description = "Maximum size of each batch of source records. Defaults to 2048.", defaultValue = "2048")
    private int maxBatchSize = 2048;
    @UriParam(label = LABEL_NAME, description = "The name of the TopicNamingStrategy class that should be used to determine the topic name for data change, schema change, transaction, heartbeat event etc.", defaultValue = "io.debezium.schema.DefaultTopicNamingStrategy")
    private String topicNamingStrategy = "io.debezium.schema.DefaultTopicNamingStrategy";
    @UriParam(label = LABEL_NAME, description = "The criteria for running a snapshot upon startup of the connector. Select one of the following snapshot options: 'initial' (default):  If the connector does not detect any offsets for the logical server name, it runs a snapshot that captures the current full state of the configured tables. After the snapshot completes, the connector begins to stream changes from the oplog. 'never': The connector does not run a snapshot. Upon first startup, the connector immediately begins reading from the beginning of the oplog.", defaultValue = "initial")
    private String snapshotMode = "initial";
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be snapshotted or not.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotData = false;
    @UriParam(label = LABEL_NAME, description = "The maximum size of chunk (number of documents/rows) for incremental snapshotting", defaultValue = "1024")
    private int incrementalSnapshotChunkSize = 1024;
    @UriParam(label = LABEL_NAME, description = "The job's owners emitted by Debezium. A comma-separated list of key-value pairs.For example: k1=v1,k2=v2")
    private String openlineageIntegrationJobOwners;
    @UriParam(label = LABEL_NAME, description = "Path to OpenLineage file configuration. See https://openlineage.io/docs/client/java/configuration", defaultValue = "./openlineage.yml")
    private String openlineageIntegrationConfigFilePath = "./openlineage.yml";
    @UriParam(label = LABEL_NAME, description = "Time to wait before restarting connector after retriable exception occurs. Defaults to 10000ms.", defaultValue = "10s", javaType = "java.time.Duration")
    private long retriableRestartConnectorWaitMs = 10000;
    @UriParam(label = LABEL_NAME, description = "A delay period before a snapshot will begin, given in milliseconds. Defaults to 0 ms.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long snapshotDelayMs = 0;
    @UriParam(label = LABEL_NAME, description = "The maximum allowed size of the stored document for which change events are processed. This includes both, the size before and after database operation, more specifically this limits the size of fullDocument and fullDocumentBeforeChange filed of MongoDB change events.", defaultValue = "0")
    private int cursorOversizeSkipThreshold = 0;
    @UriParam(label = LABEL_NAME, description = "The maximum time in milliseconds to wait for task executor to shut down.", defaultValue = "4s", javaType = "java.time.Duration")
    private long executorShutdownTimeoutMs = 4000;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the data should be snapshotted or not in case of error.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotOnDataError = false;
    @UriParam(label = LABEL_NAME, description = "The path to the file that will be used to record the database schema history")
    private String schemaHistoryInternalFileFilename;
    @UriParam(label = LABEL_NAME, description = "Whether delete operations should be represented by a delete event and a subsequent tombstone event (true) or only by a delete event (false). Emitting the tombstone event (the default behavior) allows Kafka to completely delete all events pertaining to the given key once the source record got deleted.", defaultValue = "false")
    private boolean tombstonesOnDelete = false;
    @UriParam(label = LABEL_NAME, description = "Specify how binary (blob, binary, etc.) columns should be represented in change events, including: 'bytes' represents binary data as byte array (default); 'base64' represents binary data as base64-encoded string; 'base64-url-safe' represents binary data as base64-url-safe-encoded string; 'hex' represents binary data as hex-encoded (base16) string", defaultValue = "bytes")
    private String binaryHandlingMode = "bytes";
    @UriParam(label = LABEL_NAME, description = "The Kafka bootstrap server address used as input/output namespace/")
    private String openlineageIntegrationDatasetKafkaBootstrapServers;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions or literals that match the collection names for which changes are to be excluded")
    private String collectionExcludeList;
    @UriParam(label = LABEL_NAME, description = "This setting must be set to specify a list of tables/collections whose snapshot must be taken on creating or restarting the connector.")
    private String snapshotIncludeCollectionList;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the stream should start or not after snapshot.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedStartStream = false;
    @UriParam(label = LABEL_NAME, description = "Applies processing to change events as part of the the standard MongoDB aggregation stream pipeline. A pipeline is a MongoDB aggregation pipeline composed of instructions to the database to filter or transform data. This can be used customize the data that the connector consumes. Note that this comes after the internal pipelines used to support the connector (e.g. filtering database and collection names).")
    private String cursorPipeline;
    @UriParam(label = LABEL_NAME, description = "Enable to collect various kind of statistics, like latencies in record processing, and derived data like quantiles. By default collecting statistics is enabled.", defaultValue = "true")
    private boolean statisticsMetricsEnabled = true;
    @UriParam(label = LABEL_NAME, description = "Interval for looking for new signals in registered channels, given in milliseconds. Defaults to 5 seconds.", defaultValue = "5s", javaType = "java.time.Duration")
    private long signalPollIntervalMs = 5000;
    @UriParam(label = LABEL_NAME, description = "List of notification channels names that are enabled.")
    private String notificationEnabledChannels;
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
    @UriParam(label = LABEL_NAME, description = "The strategy used to handle change events for documents exceeding specified BSON size. Options include: 'fail' (the default) the connector fails if the total size of change event exceed the maximum BSON size'skip' any change events for documents exceeding the maximum size will be ignored'split' change events exceeding the maximum BSON size will be split using the $changeStreamSplitLargeEvent aggregation", defaultValue = "fail")
    private String cursorOversizeHandlingMode = "fail";
    @UriParam(label = LABEL_NAME, description = "Enable to skip publishing messages when there is no change in included columns.This would essentially filter messages to be sent when there is no change in columns included as per column.include.list/column.exclude.list.For Postgres - this would require REPLICA IDENTITY of table to be FULL.", defaultValue = "false")
    private boolean skipMessagesWithoutChange = false;
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions or literals that match the database names for which changes are to be captured")
    private String databaseIncludeList;
    @UriParam(label = LABEL_NAME, description = "Specify how field names should be adjusted for compatibility with the message converter used by the connector, including: 'avro' replaces the characters that cannot be used in the Avro type name with underscore; 'avro_unicode' replaces the underscore or characters that cannot be used in the Avro type name with corresponding unicode like _uxxxx. Note: _ is an escape sequence like backslash in Java;'none' does not apply any adjustment (default)", defaultValue = "none")
    private String fieldNameAdjustmentMode = "none";
    @UriParam(label = LABEL_NAME, description = "The location of the key store file. This is optional and can be used for two-way authentication between the client and the MongoDB Server.")
    private String mongodbSslKeystore;
    @UriParam(label = LABEL_NAME, description = "A delay period after the snapshot is completed and the streaming begins, given in milliseconds. Defaults to 0 ms.", defaultValue = "0ms", javaType = "java.time.Duration")
    private long streamingDelayMs = 0;
    @UriParam(label = LABEL_NAME, description = "The job's namespace emitted by Debezium")
    private String openlineageIntegrationJobNamespace;
    @UriParam(label = LABEL_NAME, description = "The maximum number of change stream documents returned in each batch from MongoDB. A value of '0' uses the server default batch size.", defaultValue = "0")
    private int queryFetchSize = 0;
    @UriParam(label = LABEL_NAME, description = "If no existing offset is detected, Debezium will start streaming from the given packed BSON timestamp. Cannot be used with capture.start.timestamp unless set to -1 (disabled).", defaultValue = "-1")
    private long captureStartOpTime = -1;
    @UriParam(label = LABEL_NAME, description = "When enabled, uses the legacy table-per-thread parallel snapshot algorithm. When set to false (the default), tables are split into chunks and processed across all snapshot threads, allowing for higher concurrency for snapshots.", defaultValue = "false")
    private boolean legacySnapshotMaxThreads = false;
    @UriParam(label = LABEL_NAME, description = "Should connector use SSL to connect to MongoDB instances", defaultValue = "false")
    private boolean mongodbSslEnabled = false;
    @UriParam(label = LABEL_NAME, description = "Controls the Extended JSON serialization mode used for MongoDB event payload fields. Options include: 'legacy' (the default) uses MongoDB Extended JSON v1 strict mode for full document fields and MongoDB Extended JSON v2 relaxed mode for update fields. 'strict' uses MongoDB Extended JSON v1 strict mode. 'extended' uses MongoDB Extended JSON v2 canonical mode. 'relaxed' uses MongoDB Extended JSON v2 relaxed mode.", defaultValue = "legacy")
    private String jsonSerializationMode = "legacy";
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of the fully-qualified replacements of fields that should be used to rename fields in change event message values. Fully-qualified replacements for fields are of the form databaseName.collectionName.fieldName.nestedFieldName:newNestedFieldName, where databaseName and collectionName may contain the wildcard (*) which matches any characters, the colon character (:) is used to determine rename mapping of field.")
    private String fieldRenames;
    @UriParam(label = LABEL_NAME, description = "Time to wait for new change events to appear after receiving no events, given in milliseconds. Defaults to 500 ms. Values will be capped at 5000 ms.", defaultValue = "500ms", javaType = "java.time.Duration")
    private long pollIntervalMs = 500;
    @UriParam(label = LABEL_NAME, description = "The maximum number of collections or tables that can be captured by the connector. When this limit is exceeded, the action specified by 'guardrail.collections.limit.action' will be taken. Set to 0 to disable this guardrail.", defaultValue = "0")
    private int guardrailCollectionsMax = 0;
    @UriParam(label = LABEL_NAME, description = "The prefix that is used to name heartbeat topics.Defaults to __debezium-heartbeat.", defaultValue = "__debezium-heartbeat")
    private String heartbeatTopicsPrefix = "__debezium-heartbeat";
    @UriParam(label = LABEL_NAME, description = "The complete value of the Authorization header sent with every HTTP notification request, e.g. 'Bearer {token}' or 'Basic {base64}'. Omitted when unset.", secret = true)
    private String notificationHttpAuthorization;
    @UriParam(label = LABEL_NAME, description = "The connection timeout, given in milliseconds. Defaults to 10 seconds (10,000 ms).", defaultValue = "10s", javaType = "java.time.Duration")
    private int mongodbConnectTimeoutMs = 10000;
    @UriParam(label = LABEL_NAME, description = "The password for the trust store file. Used to check the integrity of the truststore, and unlock the truststore.", secret = true)
    private String mongodbSslTruststorePassword;
    @UriParam(label = LABEL_NAME, description = "Specify the strategy used for watermarking during an incremental snapshot: 'insert_insert' both open and close signal is written into signal data collection (default); 'insert_delete' only open signal is written on signal data collection, the close will delete the relative open signal;", defaultValue = "INSERT_INSERT")
    private String incrementalSnapshotWatermarkingStrategy = "INSERT_INSERT";
    @UriParam(label = LABEL_NAME, description = "The password for the key store file. This is optional and only needed if 'mongodb.ssl.keystore' is configured.", secret = true)
    private String mongodbSslKeystorePassword;
    @UriParam(label = LABEL_NAME, description = "Database user for connecting to MongoDB, if necessary.")
    private String mongodbUser;
    @UriParam(label = LABEL_NAME, description = "Length of an interval in milli-seconds in in which the connector periodically sends heartbeat messages to a heartbeat topic. Use 0 to disable heartbeat messages. Disabled by default.", defaultValue = "0ms", javaType = "java.time.Duration")
    private int heartbeatIntervalMs = 0;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be snapshotted or not in case of error.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotOnSchemaError = false;
    @UriParam(label = LABEL_NAME, description = "This property contains a comma-separated list of {dbName}.{collectionName}, for which  the initial snapshot may be a subset of data present in the data source. The subset would be defined by mongodb filter query specified as value for property snapshot.collection.filter.override.{dbname}.{collectionName}")
    private String snapshotCollectionFilterOverrides;
    @UriParam(label = LABEL_NAME, description = "The maximum number of retries on connection errors before failing (-1 = no limit, 0 = disabled, > 0 = num of retries).", defaultValue = "-1")
    private int errorsMaxRetries = -1;
    @UriParam(label = LABEL_NAME, description = "The target to capture changes from. For 'database' scope, this is the database name. For 'collection' scope, this is the collection name as {databaseName}.{collectionName}.")
    private String captureTarget;
    @UriParam(label = LABEL_NAME, description = "The comma-separated list of operations to skip during streaming, defined as: 'c' for inserts/create; 'u' for updates; 'd' for deletes, 't' for truncates, and 'none' to indicate nothing skipped. By default, only truncate operations will be skipped.", defaultValue = "t")
    private String skippedOperations = "t";
    @UriParam(label = LABEL_NAME, description = "The job's description emitted by Debezium", defaultValue = "Debezium change data capture job")
    private String openlineageIntegrationJobDescription = "Debezium change data capture job";
    @UriParam(label = LABEL_NAME, description = "Enable/Disable Debezium context headers that provides essential metadata for tracking and identifying the source of CDC events in downstream processing systems.", defaultValue = "true")
    private boolean extendedHeadersEnabled = true;
    @UriParam(label = LABEL_NAME, description = "Maximum size of the queue for change events read from the database log but not yet recorded or forwarded. Defaults to 8192, and should always be larger than the maximum batch size.", defaultValue = "8192")
    private int maxQueueSize = 8192;
    @UriParam(label = LABEL_NAME, description = "Specify the action to take when a guardrail collections limit is exceeded: 'warn' (the default) logs a warning message and continues processing; 'fail' stops the connector with an error.", defaultValue = "warn")
    private String guardrailCollectionsLimitAction = "warn";
    @UriParam(label = LABEL_NAME, description = "Regular expression identifying configuration keys whose values should be masked. When set, this custom pattern replaces Debeziums default password masking pattern.", defaultValue = ".*secret$|.*password$|.*token$|.*sasl\\.jaas\\.config$|.*basic\\.auth\\.user\\.info|.*registry\\.auth\\.client-secret|.*credentials\\.json$|.*connectionstring$|.*connection\\.string$|.*authorization$")
    private String customSanitizePattern = ".*secret$|.*password$|.*token$|.*sasl\\.jaas\\.config$|.*basic\\.auth\\.user\\.info|.*registry\\.auth\\.client-secret|.*credentials\\.json$|.*connectionstring$|.*connection\\.string$|.*authorization$";
    @UriParam(label = LABEL_NAME, description = "A comma-separated list of regular expressions or literals that match the collection names for which changes are to be captured")
    private String collectionIncludeList;
    @UriParam(label = LABEL_NAME, description = "Enables transaction metadata extraction together with event counting", defaultValue = "false")
    private boolean provideTransactionMetadata = false;
    @UriParam(label = LABEL_NAME, description = "Controls how to retrieve the full document after an update. 'off' does not request the updated document; 'lookup' (the default) uses a separate lookup; 'post_image' requests MongoDB post-images when available; 'post_image_required' fails if a post-image is unavailable. Post-images require MongoDB 6.0 or newer and must be enabled on the collection. With regex filters and deployment or database capture scope, required images can be needed for events from excluded collections. When explicitly set, this property takes precedence over capture.mode and capture.mode.full.update.type.", defaultValue = "lookup")
    private String captureModePostImage = "lookup";
    @UriParam(label = LABEL_NAME, description = "Topic prefix that identifies and provides a namespace for the particular database server/cluster is capturing changes. The topic prefix should be unique across all other connectors, since it is used as a prefix for all Kafka topic names that receive events emitted by this connector. Only alphanumeric characters, hyphens, dots and underscores must be accepted.")
    @Metadata(required = true)
    private String topicPrefix;
    @UriParam(label = LABEL_NAME, description = "The name of the SourceInfoStructMaker class that returns SourceInfo schema and struct.", defaultValue = "io.debezium.connector.mongodb.MongoDbSourceInfoStructMaker")
    private String sourceinfoStructMaker = "io.debezium.connector.mongodb.MongoDbSourceInfoStructMaker";
    @UriParam(label = LABEL_NAME, description = "Database containing user credentials.", defaultValue = "admin")
    private String mongodbAuthsource = "admin";
    @UriParam(label = LABEL_NAME, description = "Enable Debezium to emit data lineage metadata through OpenLineage API", defaultValue = "false")
    private boolean openlineageIntegrationEnabled = false;
    @UriParam(label = LABEL_NAME, description = "Controls how to retrieve the document before a change. 'off' (the default) does not request pre-images; 'when_available' requests MongoDB pre-images when available; 'required' fails if a pre-image is unavailable. Pre-images require MongoDB 6.0 or newer and must be enabled on the collection. With regex filters and deployment or database capture scope, required images can be needed for events from excluded collections. When explicitly set, this property takes precedence over capture.mode.", defaultValue = "off")
    private String captureModePreImage = "off";
    @UriParam(label = LABEL_NAME, description = "Maximum size of the queue in bytes for change events read from the database log but not yet recorded or forwarded. Defaults to 0. Mean the feature is not enabled", defaultValue = "0")
    private long maxQueueSizeInBytes = 0;
    @UriParam(label = LABEL_NAME, description = "The maximum number of retries after encountering an error emitting a window event (-1 = no limit, 0 = disabled, > 0 = num of retries). Defaults to 0.", defaultValue = "0")
    private int signalEmitFailureMaxRetries = 0;
    @UriParam(label = LABEL_NAME, description = "When 'snapshot.mode' is set as configuration_based, this setting permits to specify whenever the schema should be snapshotted or not.", defaultValue = "false")
    private boolean snapshotModeConfigurationBasedSnapshotSchema = false;
    @UriParam(label = LABEL_NAME, description = "Optional list of post processors. The processors are defined using '{post.processor.prefix}.type' config option and configured using options '{post.processor.prefix}.{option}'")
    private String postProcessors;
    @UriParam(label = LABEL_NAME, description = "The socket timeout, given in milliseconds. Defaults to 0 ms.", defaultValue = "0ms", javaType = "java.time.Duration")
    private int mongodbSocketTimeoutMs = 0;
    @UriParam(label = LABEL_NAME, description = "The maximum number of change stream events that the connector prefetches from MongoDB and holds in memory before they are placed into the change event queue. Buffered events are fully decoded documents and are not counted by 'max.queue.size.in.bytes', so lowering this value limits memory usage when capturing large documents. If not set or set to '0', the value of 'max.batch.size' is used.")
    private int cursorBufferMaxEvents;
    @UriParam(label = LABEL_NAME, description = "The location of the trust store file for the server certificate verification.")
    private String mongodbSslTruststore;
    @UriParam(label = LABEL_NAME, description = "Number of retries after the first failed HTTP notification delivery attempt. Terminal notifications (COMPLETED/ABORTED/SKIPPED) are always retried at least 3 times.", defaultValue = "2")
    private int notificationHttpRetries = 2;
    @UriParam(label = LABEL_NAME, description = "Whether invalid host names are allowed when using SSL. If true the connection will not prevent man-in-the-middle attacks", defaultValue = "false", security = "insecure:ssl")
    private boolean mongodbSslInvalidHostnameAllowed = false;
    @UriParam(label = LABEL_NAME, description = "If no existing offset is detected, Debezium will start streaming from this timestamp. Accepts integer Unix seconds, ISO-8601 with a UTC offset and whole-second precision, or a BSON timestamp in Extended JSON format. Cannot be used with capture.start.op.time unless that property is set to -1 (disabled).")
    private String captureStartTimestamp;
    @UriParam(label = LABEL_NAME, description = "The frequency that the cluster monitor attempts to reach each server. Defaults to 10 seconds (10,000 ms).", defaultValue = "10s", javaType = "java.time.Duration")
    private int mongodbHeartbeatFrequencyMs = 10000;
    @UriParam(label = LABEL_NAME, description = "The maximum time in milliseconds to wait for connection validation to complete. Defaults to 60 seconds.", defaultValue = "1m", javaType = "java.time.Duration")
    private long connectionValidationTimeoutMs = 60000;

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
     * The maximum approximate size in bytes of the change stream events that the connector prefetches from MongoDB and
     * holds in memory before they are placed into the change event queue. The size of each event is estimated from its
     * decoded documents. This limit applies in addition to 'cursor.buffer.max.events'. Defaults to 0, which means the
     * feature is not enabled.
     */
    public void setCursorBufferMaxBytes(long cursorBufferMaxBytes) {
        this.cursorBufferMaxBytes = cursorBufferMaxBytes;
    }

    public long getCursorBufferMaxBytes() {
        return cursorBufferMaxBytes;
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
     * Database connection string.
     */
    public void setMongodbConnectionString(String mongodbConnectionString) {
        this.mongodbConnectionString = mongodbConnectionString;
    }

    public String getMongodbConnectionString() {
        return mongodbConnectionString;
    }

    /**
     * Password to be used when connecting to MongoDB, if necessary.
     */
    public void setMongodbPassword(String mongodbPassword) {
        this.mongodbPassword = mongodbPassword;
    }

    public String getMongodbPassword() {
        return mongodbPassword;
    }

    /**
     * This class must implement the 'MongoDbAuthProvider' interface and is called on each app boot to provide the
     * MongoDB credentials from the provided config.
     */
    public void setMongodbAuthenticationClass(String mongodbAuthenticationClass) {
        this.mongodbAuthenticationClass = mongodbAuthenticationClass;
    }

    public String getMongodbAuthenticationClass() {
        return mongodbAuthenticationClass;
    }

    /**
     * The mode used by the aggregation pipeline to match events based on included/excluded database and collection
     * namesOptions include: 'regex' (the default) Database and collection includes/excludes are evaluated as regular
     * expressions; 'literal' Database and collection includes/excludes are evaluated as comma-separated list of string
     * literals;
     */
    public void setFiltersMatchMode(String filtersMatchMode) {
        this.filtersMatchMode = filtersMatchMode;
    }

    public String getFiltersMatchMode() {
        return filtersMatchMode;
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
     * The maximum processing time in milliseconds to wait for the oplog cursor to process a single poll request
     */
    public void setCursorMaxAwaitTimeMs(int cursorMaxAwaitTimeMs) {
        this.cursorMaxAwaitTimeMs = cursorMaxAwaitTimeMs;
    }

    public int getCursorMaxAwaitTimeMs() {
        return cursorMaxAwaitTimeMs;
    }

    /**
     * The type of trust store file. This is optional and only needed if 'mongodb.ssl.truststore' is configured.
     */
    public void setMongodbSslTruststoreType(String mongodbSslTruststoreType) {
        this.mongodbSslTruststoreType = mongodbSslTruststoreType;
    }

    public String getMongodbSslTruststoreType() {
        return mongodbSslTruststoreType;
    }

    /**
     * The server selection timeout, given in milliseconds. Defaults to 10 seconds (10,000 ms).
     */
    public void setMongodbServerSelectionTimeoutMs(
            int mongodbServerSelectionTimeoutMs) {
        this.mongodbServerSelectionTimeoutMs = mongodbServerSelectionTimeoutMs;
    }

    public int getMongodbServerSelectionTimeoutMs() {
        return mongodbServerSelectionTimeoutMs;
    }

    /**
     * The scope of captured changes. Options include: 'deployment' (the default) to capture changes from the entire
     * MongoDB deployment; 'database' to capture changes from a specific MongoDB database'collection' to capture changes
     * from a specific MongoDB collection
     */
    public void setCaptureScope(String captureScope) {
        this.captureScope = captureScope;
    }

    public String getCaptureScope() {
        return captureScope;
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
     * Interval for looking for new, removed, or changed replica sets, given in milliseconds. Defaults to 30 seconds
     * (30,000 ms).
     */
    public void setMongodbPollIntervalMs(long mongodbPollIntervalMs) {
        this.mongodbPollIntervalMs = mongodbPollIntervalMs;
    }

    public long getMongodbPollIntervalMs() {
        return mongodbPollIntervalMs;
    }

    /**
     * The type of key store file. This is optional and only needed if 'mongodb.ssl.keystore' is configured.
     */
    public void setMongodbSslKeystoreType(String mongodbSslKeystoreType) {
        this.mongodbSslKeystoreType = mongodbSslKeystoreType;
    }

    public String getMongodbSslKeystoreType() {
        return mongodbSslKeystoreType;
    }

    /**
     * The order used to construct the effective MongoDB aggregation stream pipeline Options include: 'internal_first'
     * (the default) Internal stages defined by the connector are applied first; 'user_first' Stages defined by the
     * 'cursor.pipeline' property are applied first; 'user_only' Stages defined by the 'cursor.pipeline' property will
     * replace internal stages defined by the connector;
     */
    public void setCursorPipelineOrder(String cursorPipelineOrder) {
        this.cursorPipelineOrder = cursorPipelineOrder;
    }

    public String getCursorPipelineOrder() {
        return cursorPipelineOrder;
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
     * A comma-separated list of the fully-qualified names of fields that should be excluded from change event message
     * values
     */
    public void setFieldExcludeList(String fieldExcludeList) {
        this.fieldExcludeList = fieldExcludeList;
    }

    public String getFieldExcludeList() {
        return fieldExcludeList;
    }

    /**
     * A comma-separated list of regular expressions or literals that match the database names for which changes are to
     * be excluded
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
     * 'initial' (default): If the connector does not detect any offsets for the logical server name, it runs a snapshot
     * that captures the current full state of the configured tables. After the snapshot completes, the connector begins
     * to stream changes from the oplog. 'never': The connector does not run a snapshot. Upon first startup, the
     * connector immediately begins reading from the beginning of the oplog.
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
     * The maximum allowed size of the stored document for which change events are processed. This includes both, the
     * size before and after database operation, more specifically this limits the size of fullDocument and
     * fullDocumentBeforeChange filed of MongoDB change events.
     */
    public void setCursorOversizeSkipThreshold(int cursorOversizeSkipThreshold) {
        this.cursorOversizeSkipThreshold = cursorOversizeSkipThreshold;
    }

    public int getCursorOversizeSkipThreshold() {
        return cursorOversizeSkipThreshold;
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
     * A comma-separated list of regular expressions or literals that match the collection names for which changes are
     * to be excluded
     */
    public void setCollectionExcludeList(String collectionExcludeList) {
        this.collectionExcludeList = collectionExcludeList;
    }

    public String getCollectionExcludeList() {
        return collectionExcludeList;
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
     * Applies processing to change events as part of the the standard MongoDB aggregation stream pipeline. A pipeline
     * is a MongoDB aggregation pipeline composed of instructions to the database to filter or transform data. This can
     * be used customize the data that the connector consumes. Note that this comes after the internal pipelines used to
     * support the connector (e.g. filtering database and collection names).
     */
    public void setCursorPipeline(String cursorPipeline) {
        this.cursorPipeline = cursorPipeline;
    }

    public String getCursorPipeline() {
        return cursorPipeline;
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
     * The strategy used to handle change events for documents exceeding specified BSON size. Options include: 'fail'
     * (the default) the connector fails if the total size of change event exceed the maximum BSON size'skip' any change
     * events for documents exceeding the maximum size will be ignored'split' change events exceeding the maximum BSON
     * size will be split using the $changeStreamSplitLargeEvent aggregation
     */
    public void setCursorOversizeHandlingMode(String cursorOversizeHandlingMode) {
        this.cursorOversizeHandlingMode = cursorOversizeHandlingMode;
    }

    public String getCursorOversizeHandlingMode() {
        return cursorOversizeHandlingMode;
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
     * A comma-separated list of regular expressions or literals that match the database names for which changes are to
     * be captured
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
     * The location of the key store file. This is optional and can be used for two-way authentication between the
     * client and the MongoDB Server.
     */
    public void setMongodbSslKeystore(String mongodbSslKeystore) {
        this.mongodbSslKeystore = mongodbSslKeystore;
    }

    public String getMongodbSslKeystore() {
        return mongodbSslKeystore;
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
     * The maximum number of change stream documents returned in each batch from MongoDB. A value of '0' uses the server
     * default batch size.
     */
    public void setQueryFetchSize(int queryFetchSize) {
        this.queryFetchSize = queryFetchSize;
    }

    public int getQueryFetchSize() {
        return queryFetchSize;
    }

    /**
     * If no existing offset is detected, Debezium will start streaming from the given packed BSON timestamp. Cannot be
     * used with capture.start.timestamp unless set to -1 (disabled).
     */
    public void setCaptureStartOpTime(long captureStartOpTime) {
        this.captureStartOpTime = captureStartOpTime;
    }

    public long getCaptureStartOpTime() {
        return captureStartOpTime;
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
     * Should connector use SSL to connect to MongoDB instances
     */
    public void setMongodbSslEnabled(boolean mongodbSslEnabled) {
        this.mongodbSslEnabled = mongodbSslEnabled;
    }

    public boolean isMongodbSslEnabled() {
        return mongodbSslEnabled;
    }

    /**
     * Controls the Extended JSON serialization mode used for MongoDB event payload fields. Options include: 'legacy'
     * (the default) uses MongoDB Extended JSON v1 strict mode for full document fields and MongoDB Extended JSON v2
     * relaxed mode for update fields. 'strict' uses MongoDB Extended JSON v1 strict mode. 'extended' uses MongoDB
     * Extended JSON v2 canonical mode. 'relaxed' uses MongoDB Extended JSON v2 relaxed mode.
     */
    public void setJsonSerializationMode(String jsonSerializationMode) {
        this.jsonSerializationMode = jsonSerializationMode;
    }

    public String getJsonSerializationMode() {
        return jsonSerializationMode;
    }

    /**
     * A comma-separated list of the fully-qualified replacements of fields that should be used to rename fields in
     * change event message values. Fully-qualified replacements for fields are of the form
     * databaseName.collectionName.fieldName.nestedFieldName:newNestedFieldName, where databaseName and collectionName
     * may contain the wildcard (*) which matches any characters, the colon character (:) is used to determine rename
     * mapping of field.
     */
    public void setFieldRenames(String fieldRenames) {
        this.fieldRenames = fieldRenames;
    }

    public String getFieldRenames() {
        return fieldRenames;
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
     * The connection timeout, given in milliseconds. Defaults to 10 seconds (10,000 ms).
     */
    public void setMongodbConnectTimeoutMs(int mongodbConnectTimeoutMs) {
        this.mongodbConnectTimeoutMs = mongodbConnectTimeoutMs;
    }

    public int getMongodbConnectTimeoutMs() {
        return mongodbConnectTimeoutMs;
    }

    /**
     * The password for the trust store file. Used to check the integrity of the truststore, and unlock the truststore.
     */
    public void setMongodbSslTruststorePassword(
            String mongodbSslTruststorePassword) {
        this.mongodbSslTruststorePassword = mongodbSslTruststorePassword;
    }

    public String getMongodbSslTruststorePassword() {
        return mongodbSslTruststorePassword;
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
     * The password for the key store file. This is optional and only needed if 'mongodb.ssl.keystore' is configured.
     */
    public void setMongodbSslKeystorePassword(String mongodbSslKeystorePassword) {
        this.mongodbSslKeystorePassword = mongodbSslKeystorePassword;
    }

    public String getMongodbSslKeystorePassword() {
        return mongodbSslKeystorePassword;
    }

    /**
     * Database user for connecting to MongoDB, if necessary.
     */
    public void setMongodbUser(String mongodbUser) {
        this.mongodbUser = mongodbUser;
    }

    public String getMongodbUser() {
        return mongodbUser;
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
     * This property contains a comma-separated list of {dbName}.{collectionName}, for which the initial snapshot may be
     * a subset of data present in the data source. The subset would be defined by mongodb filter query specified as
     * value for property snapshot.collection.filter.override.{dbname}.{collectionName}
     */
    public void setSnapshotCollectionFilterOverrides(
            String snapshotCollectionFilterOverrides) {
        this.snapshotCollectionFilterOverrides = snapshotCollectionFilterOverrides;
    }

    public String getSnapshotCollectionFilterOverrides() {
        return snapshotCollectionFilterOverrides;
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
     * The target to capture changes from. For 'database' scope, this is the database name. For 'collection' scope, this
     * is the collection name as {databaseName}.{collectionName}.
     */
    public void setCaptureTarget(String captureTarget) {
        this.captureTarget = captureTarget;
    }

    public String getCaptureTarget() {
        return captureTarget;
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
     * A comma-separated list of regular expressions or literals that match the collection names for which changes are
     * to be captured
     */
    public void setCollectionIncludeList(String collectionIncludeList) {
        this.collectionIncludeList = collectionIncludeList;
    }

    public String getCollectionIncludeList() {
        return collectionIncludeList;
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
     * Controls how to retrieve the full document after an update. 'off' does not request the updated document; 'lookup'
     * (the default) uses a separate lookup; 'post_image' requests MongoDB post-images when available;
     * 'post_image_required' fails if a post-image is unavailable. Post-images require MongoDB 6.0 or newer and must be
     * enabled on the collection. With regex filters and deployment or database capture scope, required images can be
     * needed for events from excluded collections. When explicitly set, this property takes precedence over
     * capture.mode and capture.mode.full.update.type.
     */
    public void setCaptureModePostImage(String captureModePostImage) {
        this.captureModePostImage = captureModePostImage;
    }

    public String getCaptureModePostImage() {
        return captureModePostImage;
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
     * The name of the SourceInfoStructMaker class that returns SourceInfo schema and struct.
     */
    public void setSourceinfoStructMaker(String sourceinfoStructMaker) {
        this.sourceinfoStructMaker = sourceinfoStructMaker;
    }

    public String getSourceinfoStructMaker() {
        return sourceinfoStructMaker;
    }

    /**
     * Database containing user credentials.
     */
    public void setMongodbAuthsource(String mongodbAuthsource) {
        this.mongodbAuthsource = mongodbAuthsource;
    }

    public String getMongodbAuthsource() {
        return mongodbAuthsource;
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
     * Controls how to retrieve the document before a change. 'off' (the default) does not request pre-images;
     * 'when_available' requests MongoDB pre-images when available; 'required' fails if a pre-image is unavailable.
     * Pre-images require MongoDB 6.0 or newer and must be enabled on the collection. With regex filters and deployment
     * or database capture scope, required images can be needed for events from excluded collections. When explicitly
     * set, this property takes precedence over capture.mode.
     */
    public void setCaptureModePreImage(String captureModePreImage) {
        this.captureModePreImage = captureModePreImage;
    }

    public String getCaptureModePreImage() {
        return captureModePreImage;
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
     * The socket timeout, given in milliseconds. Defaults to 0 ms.
     */
    public void setMongodbSocketTimeoutMs(int mongodbSocketTimeoutMs) {
        this.mongodbSocketTimeoutMs = mongodbSocketTimeoutMs;
    }

    public int getMongodbSocketTimeoutMs() {
        return mongodbSocketTimeoutMs;
    }

    /**
     * The maximum number of change stream events that the connector prefetches from MongoDB and holds in memory before
     * they are placed into the change event queue. Buffered events are fully decoded documents and are not counted by
     * 'max.queue.size.in.bytes', so lowering this value limits memory usage when capturing large documents. If not set
     * or set to '0', the value of 'max.batch.size' is used.
     */
    public void setCursorBufferMaxEvents(int cursorBufferMaxEvents) {
        this.cursorBufferMaxEvents = cursorBufferMaxEvents;
    }

    public int getCursorBufferMaxEvents() {
        return cursorBufferMaxEvents;
    }

    /**
     * The location of the trust store file for the server certificate verification.
     */
    public void setMongodbSslTruststore(String mongodbSslTruststore) {
        this.mongodbSslTruststore = mongodbSslTruststore;
    }

    public String getMongodbSslTruststore() {
        return mongodbSslTruststore;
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
     * Whether invalid host names are allowed when using SSL. If true the connection will not prevent man-in-the-middle
     * attacks
     */
    public void setMongodbSslInvalidHostnameAllowed(
            boolean mongodbSslInvalidHostnameAllowed) {
        this.mongodbSslInvalidHostnameAllowed = mongodbSslInvalidHostnameAllowed;
    }

    public boolean isMongodbSslInvalidHostnameAllowed() {
        return mongodbSslInvalidHostnameAllowed;
    }

    /**
     * If no existing offset is detected, Debezium will start streaming from this timestamp. Accepts integer Unix
     * seconds, ISO-8601 with a UTC offset and whole-second precision, or a BSON timestamp in Extended JSON format.
     * Cannot be used with capture.start.op.time unless that property is set to -1 (disabled).
     */
    public void setCaptureStartTimestamp(String captureStartTimestamp) {
        this.captureStartTimestamp = captureStartTimestamp;
    }

    public String getCaptureStartTimestamp() {
        return captureStartTimestamp;
    }

    /**
     * The frequency that the cluster monitor attempts to reach each server. Defaults to 10 seconds (10,000 ms).
     */
    public void setMongodbHeartbeatFrequencyMs(int mongodbHeartbeatFrequencyMs) {
        this.mongodbHeartbeatFrequencyMs = mongodbHeartbeatFrequencyMs;
    }

    public int getMongodbHeartbeatFrequencyMs() {
        return mongodbHeartbeatFrequencyMs;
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
        
        addPropertyIfNotNull(configBuilder, "transaction.metadata.factory", transactionMetadataFactory);
        addPropertyIfNotNull(configBuilder, "cursor.buffer.max.bytes", cursorBufferMaxBytes);
        addPropertyIfNotNull(configBuilder, "notification.http.allow.private.networks", notificationHttpAllowPrivateNetworks);
        addPropertyIfNotNull(configBuilder, "custom.metric.tags", customMetricTags);
        addPropertyIfNotNull(configBuilder, "mongodb.connection.string", mongodbConnectionString);
        addPropertyIfNotNull(configBuilder, "mongodb.password", mongodbPassword);
        addPropertyIfNotNull(configBuilder, "mongodb.authentication.class", mongodbAuthenticationClass);
        addPropertyIfNotNull(configBuilder, "filters.match.mode", filtersMatchMode);
        addPropertyIfNotNull(configBuilder, "notification.http.timeout.ms", notificationHttpTimeoutMs);
        addPropertyIfNotNull(configBuilder, "signal.enabled.channels", signalEnabledChannels);
        addPropertyIfNotNull(configBuilder, "signal.emit.failure.backoff.ms", signalEmitFailureBackoffMs);
        addPropertyIfNotNull(configBuilder, "cursor.max.await.time.ms", cursorMaxAwaitTimeMs);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.truststore.type", mongodbSslTruststoreType);
        addPropertyIfNotNull(configBuilder, "mongodb.server.selection.timeout.ms", mongodbServerSelectionTimeoutMs);
        addPropertyIfNotNull(configBuilder, "capture.scope", captureScope);
        addPropertyIfNotNull(configBuilder, "signal.data.collection", signalDataCollection);
        addPropertyIfNotNull(configBuilder, "converters", converters);
        addPropertyIfNotNull(configBuilder, "snapshot.fetch.size", snapshotFetchSize);
        addPropertyIfNotNull(configBuilder, "snapshot.max.threads.multiplier", snapshotMaxThreadsMultiplier);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.tags", openlineageIntegrationJobTags);
        addPropertyIfNotNull(configBuilder, "mongodb.poll.interval.ms", mongodbPollIntervalMs);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.keystore.type", mongodbSslKeystoreType);
        addPropertyIfNotNull(configBuilder, "cursor.pipeline.order", cursorPipelineOrder);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.allow.schema.changes", incrementalSnapshotAllowSchemaChanges);
        addPropertyIfNotNull(configBuilder, "signal.data.collection.validation.enabled", signalDataCollectionValidationEnabled);
        addPropertyIfNotNull(configBuilder, "field.exclude.list", fieldExcludeList);
        addPropertyIfNotNull(configBuilder, "database.exclude.list", databaseExcludeList);
        addPropertyIfNotNull(configBuilder, "notification.http.url", notificationHttpUrl);
        addPropertyIfNotNull(configBuilder, "event.converting.failure.handling.mode", eventConvertingFailureHandlingMode);
        addPropertyIfNotNull(configBuilder, "max.batch.size", maxBatchSize);
        addPropertyIfNotNull(configBuilder, "topic.naming.strategy", topicNamingStrategy);
        addPropertyIfNotNull(configBuilder, "snapshot.mode", snapshotMode);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.data", snapshotModeConfigurationBasedSnapshotData);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.chunk.size", incrementalSnapshotChunkSize);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.owners", openlineageIntegrationJobOwners);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.config.file.path", openlineageIntegrationConfigFilePath);
        addPropertyIfNotNull(configBuilder, "retriable.restart.connector.wait.ms", retriableRestartConnectorWaitMs);
        addPropertyIfNotNull(configBuilder, "snapshot.delay.ms", snapshotDelayMs);
        addPropertyIfNotNull(configBuilder, "cursor.oversize.skip.threshold", cursorOversizeSkipThreshold);
        addPropertyIfNotNull(configBuilder, "executor.shutdown.timeout.ms", executorShutdownTimeoutMs);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.on.data.error", snapshotModeConfigurationBasedSnapshotOnDataError);
        addPropertyIfNotNull(configBuilder, "schema.history.internal.file.filename", schemaHistoryInternalFileFilename);
        addPropertyIfNotNull(configBuilder, "tombstones.on.delete", tombstonesOnDelete);
        addPropertyIfNotNull(configBuilder, "binary.handling.mode", binaryHandlingMode);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.dataset.kafka.bootstrap.servers", openlineageIntegrationDatasetKafkaBootstrapServers);
        addPropertyIfNotNull(configBuilder, "collection.exclude.list", collectionExcludeList);
        addPropertyIfNotNull(configBuilder, "snapshot.include.collection.list", snapshotIncludeCollectionList);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.start.stream", snapshotModeConfigurationBasedStartStream);
        addPropertyIfNotNull(configBuilder, "cursor.pipeline", cursorPipeline);
        addPropertyIfNotNull(configBuilder, "statistics.metrics.enabled", statisticsMetricsEnabled);
        addPropertyIfNotNull(configBuilder, "signal.poll.interval.ms", signalPollIntervalMs);
        addPropertyIfNotNull(configBuilder, "notification.enabled.channels", notificationEnabledChannels);
        addPropertyIfNotNull(configBuilder, "event.processing.failure.handling.mode", eventProcessingFailureHandlingMode);
        addPropertyIfNotNull(configBuilder, "snapshot.max.threads", snapshotMaxThreads);
        addPropertyIfNotNull(configBuilder, "notification.sink.topic.name", notificationSinkTopicName);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.custom.name", snapshotModeCustomName);
        addPropertyIfNotNull(configBuilder, "schema.name.adjustment.mode", schemaNameAdjustmentMode);
        addPropertyIfNotNull(configBuilder, "cursor.oversize.handling.mode", cursorOversizeHandlingMode);
        addPropertyIfNotNull(configBuilder, "skip.messages.without.change", skipMessagesWithoutChange);
        addPropertyIfNotNull(configBuilder, "database.include.list", databaseIncludeList);
        addPropertyIfNotNull(configBuilder, "field.name.adjustment.mode", fieldNameAdjustmentMode);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.keystore", mongodbSslKeystore);
        addPropertyIfNotNull(configBuilder, "streaming.delay.ms", streamingDelayMs);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.namespace", openlineageIntegrationJobNamespace);
        addPropertyIfNotNull(configBuilder, "query.fetch.size", queryFetchSize);
        addPropertyIfNotNull(configBuilder, "capture.start.op.time", captureStartOpTime);
        addPropertyIfNotNull(configBuilder, "legacy.snapshot.max.threads", legacySnapshotMaxThreads);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.enabled", mongodbSslEnabled);
        addPropertyIfNotNull(configBuilder, "json.serialization.mode", jsonSerializationMode);
        addPropertyIfNotNull(configBuilder, "field.renames", fieldRenames);
        addPropertyIfNotNull(configBuilder, "poll.interval.ms", pollIntervalMs);
        addPropertyIfNotNull(configBuilder, "guardrail.collections.max", guardrailCollectionsMax);
        addPropertyIfNotNull(configBuilder, "heartbeat.topics.prefix", heartbeatTopicsPrefix);
        addPropertyIfNotNull(configBuilder, "notification.http.authorization", notificationHttpAuthorization);
        addPropertyIfNotNull(configBuilder, "mongodb.connect.timeout.ms", mongodbConnectTimeoutMs);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.truststore.password", mongodbSslTruststorePassword);
        addPropertyIfNotNull(configBuilder, "incremental.snapshot.watermarking.strategy", incrementalSnapshotWatermarkingStrategy);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.keystore.password", mongodbSslKeystorePassword);
        addPropertyIfNotNull(configBuilder, "mongodb.user", mongodbUser);
        addPropertyIfNotNull(configBuilder, "heartbeat.interval.ms", heartbeatIntervalMs);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.on.schema.error", snapshotModeConfigurationBasedSnapshotOnSchemaError);
        addPropertyIfNotNull(configBuilder, "snapshot.collection.filter.overrides", snapshotCollectionFilterOverrides);
        addPropertyIfNotNull(configBuilder, "errors.max.retries", errorsMaxRetries);
        addPropertyIfNotNull(configBuilder, "capture.target", captureTarget);
        addPropertyIfNotNull(configBuilder, "skipped.operations", skippedOperations);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.job.description", openlineageIntegrationJobDescription);
        addPropertyIfNotNull(configBuilder, "extended.headers.enabled", extendedHeadersEnabled);
        addPropertyIfNotNull(configBuilder, "max.queue.size", maxQueueSize);
        addPropertyIfNotNull(configBuilder, "guardrail.collections.limit.action", guardrailCollectionsLimitAction);
        addPropertyIfNotNull(configBuilder, "custom.sanitize.pattern", customSanitizePattern);
        addPropertyIfNotNull(configBuilder, "collection.include.list", collectionIncludeList);
        addPropertyIfNotNull(configBuilder, "provide.transaction.metadata", provideTransactionMetadata);
        addPropertyIfNotNull(configBuilder, "capture.mode.post.image", captureModePostImage);
        addPropertyIfNotNull(configBuilder, "topic.prefix", topicPrefix);
        addPropertyIfNotNull(configBuilder, "sourceinfo.struct.maker", sourceinfoStructMaker);
        addPropertyIfNotNull(configBuilder, "mongodb.authsource", mongodbAuthsource);
        addPropertyIfNotNull(configBuilder, "openlineage.integration.enabled", openlineageIntegrationEnabled);
        addPropertyIfNotNull(configBuilder, "capture.mode.pre.image", captureModePreImage);
        addPropertyIfNotNull(configBuilder, "max.queue.size.in.bytes", maxQueueSizeInBytes);
        addPropertyIfNotNull(configBuilder, "signal.emit.failure.max.retries", signalEmitFailureMaxRetries);
        addPropertyIfNotNull(configBuilder, "snapshot.mode.configuration.based.snapshot.schema", snapshotModeConfigurationBasedSnapshotSchema);
        addPropertyIfNotNull(configBuilder, "post.processors", postProcessors);
        addPropertyIfNotNull(configBuilder, "mongodb.socket.timeout.ms", mongodbSocketTimeoutMs);
        addPropertyIfNotNull(configBuilder, "cursor.buffer.max.events", cursorBufferMaxEvents);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.truststore", mongodbSslTruststore);
        addPropertyIfNotNull(configBuilder, "notification.http.retries", notificationHttpRetries);
        addPropertyIfNotNull(configBuilder, "mongodb.ssl.invalid.hostname.allowed", mongodbSslInvalidHostnameAllowed);
        addPropertyIfNotNull(configBuilder, "capture.start.timestamp", captureStartTimestamp);
        addPropertyIfNotNull(configBuilder, "mongodb.heartbeat.frequency.ms", mongodbHeartbeatFrequencyMs);
        addPropertyIfNotNull(configBuilder, "connection.validation.timeout.ms", connectionValidationTimeoutMs);
        
        return configBuilder.build();
    }

    @Override
    protected Class configureConnectorClass() {
        return MongoDbConnector.class;
    }

    @Override
    protected ConfigurationValidation validateConnectorConfiguration() {
        if (isFieldValueNotSet(mongodbConnectionString)) {
        	return ConfigurationValidation.notValid("Required field 'mongodbConnectionString' must be set.");
        }
        if (isFieldValueNotSet(topicPrefix)) {
        	return ConfigurationValidation.notValid("Required field 'topicPrefix' must be set.");
        }
        return ConfigurationValidation.valid();
    }

    @Override
    public String getConnectorDatabaseType() {
        return "mongodb";
    }
}