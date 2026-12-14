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
import java.util.Date;
import java.util.concurrent.TimeUnit;

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCommandException;
import com.mongodb.ReadPreference;
import com.mongodb.ServerAddress;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.FindOneAndReplaceOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.ReturnDocument;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.Binary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class MongoDbKeyValueRepositoryTest {

    private static final int DUPLICATE_KEY = 11000;
    private static final int UNAUTHORIZED = 13;

    private final MongoClient client = mock(MongoClient.class);
    private final MongoDatabase database = mock(MongoDatabase.class);
    private final MongoCollection<Document> collection = mock(MongoCollection.class);
    private final FindIterable<Document> found = mock(FindIterable.class);

    private MongoDbKeyValueRepository repository;

    @BeforeEach
    void setUp() {
        when(client.getDatabase("test")).thenReturn(database);
        when(database.getCollection("camel_keyvalue")).thenReturn(collection);
        when(collection.withReadPreference(ReadPreference.primary())).thenReturn(collection);
        when(collection.find(any(Bson.class))).thenReturn(found);

        repository = new MongoDbKeyValueRepository(client, "test");
        repository.start();
    }

    @Test
    void theTtlIndexIsCreatedOnStart() {
        ArgumentCaptor<Bson> keys = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<IndexOptions> options = ArgumentCaptor.forClass(IndexOptions.class);
        verify(collection).createIndex(keys.capture(), options.capture());

        assertThat(json(keys.getValue())).isEqualTo("{\"expiresAt\": 1}");
        assertThat(options.getValue().getExpireAfter(TimeUnit.SECONDS)).isZero();
    }

    @Test
    void theTtlIndexIsNotCreatedWhenTurnedOff() {
        MongoCollection<Document> other = mock(MongoCollection.class);
        when(database.getCollection("other")).thenReturn(other);
        when(other.withReadPreference(any())).thenReturn(other);
        MongoDbKeyValueRepository withoutIndex = new MongoDbKeyValueRepository(client, "test", "other");
        withoutIndex.setCreateTtlIndex(false);

        withoutIndex.start();

        verify(other, never()).createIndex(any(Bson.class), any(IndexOptions.class));
    }

    @Test
    void theRequiredOptionsAreChecked() {
        assertThatIllegalArgumentException().isThrownBy(new MongoDbKeyValueRepository(null, "test")::start)
                .withMessageContaining("mongoClient");
        assertThatIllegalArgumentException().isThrownBy(new MongoDbKeyValueRepository(client, null)::start)
                .withMessageContaining("dbName");
        assertThatIllegalArgumentException().isThrownBy(new MongoDbKeyValueRepository(client, "test", null)::start)
                .withMessageContaining("collectionName");
    }

    @Test
    void theClientIsNotClosedOnStop() {
        repository.stop();

        verify(client, never()).close();
    }

    @Test
    void valuesAreStoredAsTheirBsonType() {
        assertThat(entryPut("text")).isEqualTo(new Document("_id", "key").append("value", "text"));
        assertThat(entryPut(new byte[] { 1, 2 }))
                .isEqualTo(new Document("_id", "key").append("value", new Binary(new byte[] { 1, 2 })));
        assertThat(entryPut(null)).isEqualTo(new Document("_id", "key").append("value", null));
    }

    @Test
    void onlyAPositiveTtlIsStored() {
        repository.put("key", "value", Duration.ZERO);
        repository.put("key", "value", Duration.ofSeconds(-1));
        repository.put("key", "value", Duration.ofHours(1));

        ArgumentCaptor<Document> entries = ArgumentCaptor.forClass(Document.class);
        verify(collection, times(3)).findOneAndReplace(any(Bson.class), entries.capture(), any());
        assertThat(entries.getAllValues().get(0)).doesNotContainKey("expiresAt");
        assertThat(entries.getAllValues().get(1)).doesNotContainKey("expiresAt");
        assertThat(entries.getAllValues().get(2).getDate("expiresAt")).isAfter(new Date());
    }

    @Test
    void aVeryLargeTtlDoesNotOverflow() {
        repository.put("key", "value", Duration.ofSeconds(Long.MAX_VALUE));

        ArgumentCaptor<Document> entry = ArgumentCaptor.forClass(Document.class);
        verify(collection).findOneAndReplace(any(Bson.class), entry.capture(), any());
        assertThat(entry.getValue().getDate("expiresAt")).isEqualTo(new Date(Long.MAX_VALUE));
    }

    @Test
    void theOptionsOfAPutReturnThePreviousEntry() {
        repository.put("key", "value", null);

        ArgumentCaptor<FindOneAndReplaceOptions> options = ArgumentCaptor.forClass(FindOneAndReplaceOptions.class);
        verify(collection).findOneAndReplace(any(Bson.class), any(), options.capture());
        assertThat(options.getValue().isUpsert()).isTrue();
        assertThat(options.getValue().getReturnDocument()).isEqualTo(ReturnDocument.BEFORE);
    }

    @Test
    void anExpiredEntryIsNotReturnedAsThePreviousValue() {
        // MongoDB removes the expired entries in the background, so they can still be there
        Document expired = new Document("_id", "key").append("value", "old").append("expiresAt", new Date(1));
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenReturn(expired);
        when(collection.findOneAndDelete(any(Bson.class))).thenReturn(expired);

        assertThat(repository.put("key", "new", null)).isNull();
        assertThat(repository.delete("key")).isNull();
    }

    @Test
    void aValueThatAnotherApplicationWroteIsRejected() {
        when(found.first()).thenReturn(new Document("_id", "key").append("value", 42));
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenThrow(error(DUPLICATE_KEY));

        assertThatThrownBy(() -> repository.get("key")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'key'").hasMessageContaining("Integer");
        assertThatThrownBy(() -> repository.putIfAbsent("key", "new", null)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'key'");
    }

    @Test
    void aValueThatAnotherApplicationWroteCanBeReplacedAndDeleted() {
        Document foreign = new Document("_id", "key").append("value", new Document("a", 1));
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenReturn(foreign);
        when(collection.findOneAndDelete(any(Bson.class))).thenReturn(foreign);

        assertThat(repository.put("key", "new", null)).isNull();
        assertThat(repository.delete("key")).isNull();
    }

    @Test
    void otherValueTypesAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> repository.put("key", 42, null))
                .withMessage("The value must be a String or byte[], but was Integer");
        assertThatIllegalArgumentException().isThrownBy(() -> repository.putIfAbsent("key", 42, null));
        assertThatIllegalArgumentException().isThrownBy(() -> repository.replace("key", "old", 42, null));

        verify(collection, never()).findOneAndReplace(any(Bson.class), any(), any());
        verify(collection, never()).replaceOne(any(Bson.class), any(Document.class));
    }

    @Test
    void anExpectedValueOfAnotherTypeNeverMatches() {
        assertThat(repository.replace("key", 42, "new", null)).isFalse();
        assertThat(repository.delete("key", 42)).isFalse();
    }

    @Test
    void putIsTriedAgainWhenAnotherClientInsertsTheKey() {
        when(collection.findOneAndReplace(any(Bson.class), any(), any()))
                .thenThrow(error(DUPLICATE_KEY))
                .thenReturn(new Document("_id", "key").append("value", "theirs"));

        assertThat(repository.put("key", "ours", null)).isEqualTo("theirs");
    }

    @Test
    void putIfAbsentReturnsTheExistingValueOnADuplicateKey() {
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenThrow(error(DUPLICATE_KEY));
        when(found.first()).thenReturn(new Document("_id", "key").append("value", "theirs"));

        assertThat(repository.putIfAbsent("key", "ours", null)).isEqualTo("theirs");
        verify(collection).findOneAndReplace(any(Bson.class), any(), any());
    }

    @Test
    void putIfAbsentIsTriedAgainWhenTheExistingEntryIsGone() {
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenThrow(error(DUPLICATE_KEY)).thenReturn(null);

        assertThat(repository.putIfAbsent("key", "ours", null)).isNull();
        verify(collection, times(2)).findOneAndReplace(any(Bson.class), any(), any());
    }

    @Test
    void aWriteGivesUpAfterTooManyAttempts() {
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenThrow(error(DUPLICATE_KEY));

        assertThatThrownBy(() -> repository.put("key", "ours", null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> repository.putIfAbsent("key", "ours", null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void otherErrorsAreNotTriedAgain() {
        MongoCommandException error = error(UNAUTHORIZED);
        when(collection.findOneAndReplace(any(Bson.class), any(), any())).thenThrow(error);

        assertThatThrownBy(() -> repository.put("key", "value", null)).isSameAs(error);
        assertThatThrownBy(() -> repository.putIfAbsent("key", "value", null)).isSameAs(error);
        verify(collection, times(2)).findOneAndReplace(any(Bson.class), any(), any());
        verifyNoInteractions(found);
    }

    private Document entryPut(Object value) {
        ArgumentCaptor<Document> entry = ArgumentCaptor.forClass(Document.class);
        repository.put("key", value, null);
        verify(collection, atLeastOnce()).findOneAndReplace(any(Bson.class), entry.capture(), any());
        return entry.getValue();
    }

    private static String json(Bson bson) {
        return bson.toBsonDocument(Document.class, MongoClientSettings.getDefaultCodecRegistry()).toJson();
    }

    private static MongoCommandException error(int code) {
        return new MongoCommandException(
                new BsonDocument("ok", new BsonInt32(0)).append("code", new BsonInt32(code)), new ServerAddress());
    }
}
