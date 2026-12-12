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
package org.apache.camel.component.mongodb.processor.keyvalue;

import java.time.Duration;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoServerException;
import com.mongodb.ReadPreference;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndReplaceOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ReturnDocument;
import org.apache.camel.api.management.ManagedAttribute;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.KeyValueRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.KeyValueRepositoryHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.Binary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.mongodb.client.model.Filters.and;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.lte;
import static com.mongodb.client.model.Filters.not;
import static com.mongodb.client.model.Projections.include;
import static org.apache.camel.component.mongodb.MongoDbConstants.MONGO_ID;

/**
 * A {@link KeyValueRepository} implementation that stores the entries in a MongoDB collection.
 * <p/>
 * Each entry is a document: {@code _id} is the key and {@code value} the value, as a BSON string for a {@code String},
 * BSON binary data for a {@code byte[]} and BSON null for {@code null}, so that it is read back with the type it was
 * stored with. An entry with a time-to-live also has {@code expiresAt}, the date at which it expires.
 * <p/>
 * An expired entry is never returned. By default, the repository also creates a TTL index on {@code expiresAt} when it
 * starts, so that MongoDB removes the expired entries in the background.
 * <p/>
 * Each write is a single command on one document, which MongoDB runs atomically: {@link #putIfAbsent}, {@link #replace}
 * and {@link #delete(String, Object)} are safe to use from several nodes. The repository always reads from the primary.
 * The expiry is computed and checked with the clock of the JVM, so the clocks of the nodes should be synchronized.
 *
 * @since 4.25
 */
@Metadata(label = "bean",
          description = "Key-value repository that stores the entries in a MongoDB collection, one document per entry with the"
                        + " key in the _id field, with an optional time to live per entry.",
          annotations = { "interfaceName=org.apache.camel.spi.KeyValueRepository" })
@Configurer(metadataOnly = true)
@ManagedResource(description = "MongoDB based key-value repository")
public class MongoDbKeyValueRepository extends ServiceSupport implements KeyValueRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MongoDbKeyValueRepository.class);

    static final String VALUE = "value";
    static final String EXPIRES_AT = "expiresAt";

    /**
     * Maximum number of attempts of a write that only has to be tried again when another client wins a race
     */
    static final int MAX_ATTEMPTS = 50;

    @Metadata(description = "The MongoClient to use for connecting to the MongoDB server", required = true)
    private MongoClient mongoClient;
    @Metadata(description = "Name of the MongoDB database that holds the collection.", required = true)
    private String dbName;
    @Metadata(description = "Name of the MongoDB collection that holds the entries. Do not use the collection for anything"
                            + " else: clear removes all its documents.",
              defaultValue = "camel_keyvalue")
    private String collectionName = "camel_keyvalue";
    @Metadata(label = "advanced",
              description = "Whether to create the TTL index on the expiresAt field when the repository starts, if it does not"
                            + " exist. MongoDB uses the index to remove the expired entries. Without it, they are ignored but"
                            + " stay in the collection. Turn it off when the user of the MongoClient may not create an index,"
                            + " and create the index yourself, or when the collection already has an index on expiresAt with"
                            + " other options, as the repository then fails to start.",
              defaultValue = "true")
    private boolean createTtlIndex = true;

    private MongoCollection<Document> collection;

    public MongoDbKeyValueRepository() {
    }

    public MongoDbKeyValueRepository(MongoClient mongoClient, String dbName) {
        this.mongoClient = mongoClient;
        this.dbName = dbName;
    }

    public MongoDbKeyValueRepository(MongoClient mongoClient, String dbName, String collectionName) {
        this(mongoClient, dbName);
        this.collectionName = collectionName;
    }

    @Override
    @ManagedOperation(description = "Get value by key")
    public Object get(String key) {
        return valueOf(findLive(key), key);
    }

    @Override
    @ManagedOperation(description = "Put a key-value pair with optional TTL")
    public Object put(String key, Object value, Duration ttl) {
        Document entry = newEntry(key, value, ttl);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                Document previous = collection.findOneAndReplace(eq(MONGO_ID, key), entry, upsert());
                return previousValueOf(previous, key);
            } catch (MongoServerException e) {
                // another client inserted the key at the same time: try again, which replaces its entry
                rethrowUnlessDuplicateKey(e);
            }
        }
        throw tooManyAttempts(key);
    }

    @Override
    @ManagedOperation(description = "Delete a key")
    public Object delete(String key) {
        Document previous = collection.findOneAndDelete(eq(MONGO_ID, key));
        return previousValueOf(previous, key);
    }

    @Override
    @ManagedOperation(description = "Check if key exists")
    public boolean contains(String key) {
        return findLive(key) != null;
    }

    @Override
    public Set<String> keys() {
        Set<String> keys = new LinkedHashSet<>();
        collection.find(live()).projection(include(MONGO_ID)).forEach(entry -> keys.add(entry.getString(MONGO_ID)));
        return Collections.unmodifiableSet(keys);
    }

    @Override
    @ManagedOperation(description = "Clear all entries")
    public void clear() {
        collection.deleteMany(new Document());
    }

    /**
     * Atomically stores the value if there is no entry for the key, or if the entry has expired.
     */
    @Override
    public Object putIfAbsent(String key, Object value, Duration ttl) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            Date now = new Date();
            Document entry = newEntry(key, value, ttl);
            try {
                // replaces an expired entry, or inserts a new one. When the key has an entry that has not expired, the
                // filter does not match it, so MongoDB tries to insert the key again and fails on the unique _id
                collection.findOneAndReplace(and(eq(MONGO_ID, key), lte(EXPIRES_AT, now)), entry, upsert());
                return null;
            } catch (MongoServerException e) {
                rethrowUnlessDuplicateKey(e);
            }
            Document existing = findLive(key);
            if (existing != null) {
                return valueOf(existing, key);
            }
            // the entry expired or was removed in between: try again
        }
        throw tooManyAttempts(key);
    }

    /**
     * Atomically replaces the value and the time-to-live of the entry if its value is the expected one. A
     * {@code byte[]} is compared by its content, and a {@code String} never equals a {@code byte[]}.
     */
    @Override
    public boolean replace(
            String key, Object expectedOldValue, Object newValue, Duration ttl) {
        Document entry = newEntry(key, newValue, ttl);
        return KeyValueRepositoryHelper.isStorable(expectedOldValue)
                && collection.replaceOne(liveWithValue(key, expectedOldValue), entry).getMatchedCount() > 0;
    }

    /**
     * Atomically removes the entry if its value is the expected one, compared as
     * {@link #replace(String, Object, Object, Duration)} does.
     */
    @Override
    public boolean delete(String key, Object expectedValue) {
        return KeyValueRepositoryHelper.isStorable(expectedValue)
                && collection.deleteOne(liveWithValue(key, expectedValue)).getDeletedCount() > 0;
    }

    @Override
    @ManagedOperation(description = "The number of entries in the repository")
    public int size() {
        return Math.toIntExact(collection.countDocuments(live()));
    }

    // ---- Lifecycle ----

    @Override
    protected void doStart() throws Exception {
        ObjectHelper.notNull(mongoClient, "mongoClient");
        StringHelper.notEmpty(dbName, "dbName");
        StringHelper.notEmpty(collectionName, "collectionName");

        // a secondary may not have the last write yet
        collection = mongoClient.getDatabase(dbName).getCollection(collectionName)
                .withReadPreference(ReadPreference.primary());
        if (createTtlIndex) {
            // 0: an entry expires at the date in the field
            collection.createIndex(Indexes.ascending(EXPIRES_AT), new IndexOptions().expireAfter(0L, TimeUnit.SECONDS));
        }
    }

    @Override
    protected void doStop() throws Exception {
        // noop: the MongoClient is not ours to close
    }

    // ---- Configuration accessors ----

    public MongoClient getMongoClient() {
        return mongoClient;
    }

    public void setMongoClient(MongoClient mongoClient) {
        this.mongoClient = mongoClient;
    }

    @ManagedAttribute(description = "Name of the MongoDB database")
    public String getDbName() {
        return dbName;
    }

    public void setDbName(String dbName) {
        this.dbName = dbName;
    }

    @ManagedAttribute(description = "Name of the MongoDB collection")
    public String getCollectionName() {
        return collectionName;
    }

    public void setCollectionName(String collectionName) {
        this.collectionName = collectionName;
    }

    public boolean isCreateTtlIndex() {
        return createTtlIndex;
    }

    public void setCreateTtlIndex(boolean createTtlIndex) {
        this.createTtlIndex = createTtlIndex;
    }

    // ---- Internal ----

    private Document findLive(String key) {
        return collection.find(and(eq(MONGO_ID, key), live())).first();
    }

    // also matches the entries without expiresAt, which do not expire
    private static Bson live() {
        return not(lte(EXPIRES_AT, new Date()));
    }

    private static Bson liveWithValue(String key, Object value) {
        return and(eq(MONGO_ID, key), eq(VALUE, value instanceof byte[] bytes ? new Binary(bytes) : value), live());
    }

    private static Document newEntry(String key, Object value, Duration ttl) {
        // rejects a value of another type
        KeyValueRepositoryHelper.valueType(value);
        Document entry = new Document(MONGO_ID, key).append(VALUE, value instanceof byte[] bytes ? new Binary(bytes) : value);
        if (ttl != null && !ttl.isZero() && !ttl.isNegative()) {
            entry.append(EXPIRES_AT, new Date(KeyValueRepositoryHelper.expiresAt(ttl)));
        }
        return entry;
    }

    private static boolean isExpired(Document entry) {
        Date expiresAt = entry != null ? entry.getDate(EXPIRES_AT) : null;
        return expiresAt != null && !expiresAt.after(new Date());
    }

    private static Object valueOf(Document entry, String key) {
        if (entry == null) {
            return null;
        }
        Object value = entry.get(VALUE);
        if (value instanceof Binary binary) {
            return binary.getData();
        }
        if (value instanceof String || value == null) {
            return value;
        }
        throw new IllegalStateException(
                "The entry '" + key + "' has a value that is not a string, binary data or null ("
                                        + value.getClass().getSimpleName() + "): it was not written by this repository");
    }

    // the value that a put or delete overwrote or removed: an entry that cannot be read does not make the write fail
    private static Object previousValueOf(Document entry, String key) {
        if (isExpired(entry)) {
            return null;
        }
        try {
            return valueOf(entry, key);
        } catch (IllegalStateException e) {
            LOG.warn("Overwrote or deleted an entry that cannot be read: {}", e.getMessage());
            return null;
        }
    }

    private static FindOneAndReplaceOptions upsert() {
        return new FindOneAndReplaceOptions().upsert(true).returnDocument(ReturnDocument.BEFORE);
    }

    private static void rethrowUnlessDuplicateKey(MongoServerException e) {
        if (ErrorCategory.fromErrorCode(e.getCode()) != ErrorCategory.DUPLICATE_KEY) {
            throw e;
        }
    }

    private static IllegalStateException tooManyAttempts(String key) {
        return new IllegalStateException("Unable to put the key " + key + " after " + MAX_ATTEMPTS + " attempts");
    }
}
