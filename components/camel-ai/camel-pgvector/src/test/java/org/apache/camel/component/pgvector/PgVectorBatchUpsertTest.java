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
package org.apache.camel.component.pgvector;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * CAMEL-28229: UPSERT takes a batch, a List of vectors, and writes it as one JDBC batch in one transaction. A List of
 * numbers stays a single vector. The DataSource has no database: it records the statements and the transaction.
 */
class PgVectorBatchUpsertTest extends CamelTestSupport {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final float[] V1 = { 0.1f, 0.2f, 0.3f };
    private static final float[] V2 = { 0.4f, 0.5f, 0.6f };
    private static final float[] V3 = { 0.7f, 0.8f, 0.9f };

    @Test
    void aBatchIsOneJdbcBatchInOneTransaction() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of(List.of(0.1f, 0.2f, 0.3f), List.of(0.4f, 0.5f, 0.6f), List.of(0.7f, 0.8f, 0.9f)),
                Map.of(PgVectorHeaders.RECORD_IDS, Arrays.asList("a", null, "c"),
                        PgVectorHeaders.TEXT_CONTENTS, List.of("one", "two", "three"),
                        PgVectorHeaders.METADATAS, Arrays.asList("{\"n\":1}", null, "{\"n\":3}")));

        assertThat(result.getException()).isNull();
        List<?> ids = result.getMessage().getBody(List.class);
        assertThat(ids).hasSize(3);
        assertThat(ids.get(0)).isEqualTo("a");
        assertThat(ids.get(1)).isInstanceOf(String.class).asString().matches(UUID_PATTERN);
        assertThat(ids.get(2)).isEqualTo("c");

        assertThat(db.connections).hasValue(1);
        assertThat(db.sql).singleElement().asString().startsWith("INSERT INTO items (id, text_content, metadata, embedding)");
        assertThat(db.transaction()).containsExactly("setAutoCommit(false)", "addBatch", "addBatch", "addBatch",
                "executeBatch", "commit", "setAutoCommit(true)");

        assertThat(db.rows).hasSize(3);
        assertRow(db.rows.get(0), "a", "one", "{\"n\":1}", V1);
        assertRow(db.rows.get(1), ids.get(1), "two", null, V2);
        assertRow(db.rows.get(2), "c", "three", "{\"n\":3}", V3);
    }

    static Stream<Named<Object>> batchBodies() {
        return Stream.of(
                Named.of("List of List of Float", List.of(List.of(0.1f, 0.2f, 0.3f), List.of(0.4f, 0.5f, 0.6f))),
                Named.of("List of List of Double", List.of(List.of(0.1d, 0.2d, 0.3d), List.of(0.4d, 0.5d, 0.6d))),
                Named.of("List of List of BigDecimal",
                        List.of(List.of(new BigDecimal("0.1"), new BigDecimal("0.2"), new BigDecimal("0.3")),
                                List.of(new BigDecimal("0.4"), new BigDecimal("0.5"), new BigDecimal("0.6")))),
                Named.of("List of float[]", List.of(V1, V2)),
                Named.of("List of double[]", List.of(new double[] { 0.1d, 0.2d, 0.3d }, new double[] { 0.4d, 0.5d, 0.6d })),
                Named.of("List of Double[]", List.of(new Double[] { 0.1d, 0.2d, 0.3d }, new Double[] { 0.4d, 0.5d, 0.6d })));
    }

    @ParameterizedTest
    @MethodSource("batchBodies")
    void aBatchTakesTheVectorsOfTheEmbeddingComponents(Object body) {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, body, Map.of());

        assertThat(result.getException()).isNull();
        List<?> ids = result.getMessage().getBody(List.class);
        assertThat(ids).hasSize(2).allSatisfy(id -> assertThat(id).isInstanceOf(String.class).asString().matches(UUID_PATTERN));
        assertThat(ids.get(0)).isNotEqualTo(ids.get(1));
        assertThat(db.rows).hasSize(2);
        assertRow(db.rows.get(0), ids.get(0), null, null, V1);
        assertRow(db.rows.get(1), ids.get(1), null, null, V2);
    }

    @Test
    void aBatchOfOneVectorIsABatch() {
        // the shape decides: a List whose element is a vector is a batch, a List of numbers is one vector
        Exchange ofFloatArray = upsert(new RecordingDataSource(true, null, 1), List.of(V1),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("one")));
        assertThat(ofFloatArray.getException()).isNull();
        assertThat(ofFloatArray.getMessage().getBody()).isEqualTo(List.of("one"));

        Exchange ofList = upsert(new RecordingDataSource(true, null, 1), List.of(List.of(0.1f, 0.2f, 0.3f)),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("one")));
        assertThat(ofList.getException()).isNull();
        assertThat(ofList.getMessage().getBody()).isEqualTo(List.of("one"));

        RecordingDataSource single = new RecordingDataSource(true, null, 1);
        Exchange vector = upsert(single, List.of(0.1f, 0.2f, 0.3f), Map.of(PgVectorHeaders.RECORD_ID, "one"));
        assertThat(vector.getException()).isNull();
        assertThat(vector.getMessage().getBody()).isEqualTo("one");
        // a single vector is not a batch: no transaction is opened
        assertThat(single.transaction()).containsExactly("executeUpdate");
    }

    @ParameterizedTest
    @ValueSource(strings = { PgVectorHeaders.RECORD_IDS, PgVectorHeaders.TEXT_CONTENTS, PgVectorHeaders.METADATAS })
    void aSingleVectorWithTheHeaderOfABatchFails(String header) {
        // camel-openai returns one vector, not a List of one, for one text: the text must not be lost silently
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of(0.1f, 0.2f, 0.3f), Map.of(header, List.of("x")));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The body is a single vector, but the " + header + " header of a batch is set")
                .hasMessageContaining("a List of vectors");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void aBodyThatIsNotAVectorIsReportedBeforeTheHeadersOfABatch() {
        // putting the texts that were to be embedded in a List would not make them a vector
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of("chunk"), Map.of(PgVectorHeaders.RECORD_IDS, List.of("x")));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Vector element at index 0 is a java.lang.String");
        assertThat(db.connections).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = { PgVectorHeaders.RECORD_IDS, PgVectorHeaders.TEXT_CONTENTS, PgVectorHeaders.METADATAS })
    void theHeadersOfABatchHaveOneElementPerVector(String header) {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange shorter = upsert(db, List.of(V1, V2), Map.of(header, List.of("x")));
        assertThat(shorter.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The " + header + " header has 1 elements, but the batch has 2 vectors");

        Exchange longer = upsert(db, List.of(V1, V2), Map.of(header, List.of("x", "y", "z")));
        assertThat(longer.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The " + header + " header has 3 elements, but the batch has 2 vectors");

        Exchange notAList = upsert(db, List.of(V1, V2), Map.of(header, "x"));
        assertThat(notAList.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The " + header + " header is a java.lang.String, but it must be a List with one element per"
                            + " vector of the batch");

        assertThat(db.connections).hasValue(0);
    }

    @Test
    void theIdsOfABatchAreDistinct() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of(V1, V2, V3),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("secret-id", "other", "secret-id")));

        // the message names the indexes, not the id, which comes from the message
        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The ids at index 0 and 2 of the batch are the same")
                .hasMessageNotContaining("secret");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void anElementOfABatchThatIsNotAVectorFails() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange text = upsert(db, List.of(V1, "secret-0.1"), Map.of());
        assertThat(text.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The element at index 1 of the batch is a java.lang.String")
                .hasMessageNotContaining("secret");

        Exchange number = upsert(db, List.of(0.1f, V2), Map.of());
        assertThat(number.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The element at index 0 of the batch is a java.lang.Float");

        Exchange nullVector = upsert(db, Arrays.asList(V1, null), Map.of());
        assertThat(nullVector.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("The element at index 1 of the batch is null");

        Exchange textElement = upsert(db, List.of(List.of(0.1f, 0.2f), List.of(0.3f, "secret")), Map.of());
        assertThat(textElement.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Vector element at index 1 of the vector at index 1 of the batch is a java.lang.String")
                .hasMessageNotContaining("secret");

        assertThat(db.connections).hasValue(0);
    }

    @Test
    void aFailedBatchIsRolledBack() {
        RecordingDataSource db = new RecordingDataSource(true, new SQLException("No database"), 1);

        Exchange result = upsert(db, List.of(V1, V2), Map.of(PgVectorHeaders.RECORD_IDS, List.of("a", "b")));

        assertThat(result.getException()).isInstanceOf(SQLException.class).hasMessage("No database");
        assertThat(db.transaction()).containsExactly("setAutoCommit(false)", "addBatch", "addBatch", "executeBatch",
                "rollback", "setAutoCommit(true)");
        // the body is not replaced by the ids of rows that were not written
        assertThat(result.getMessage().getBody()).isEqualTo(List.of(V1, V2));
    }

    @Test
    void aStatementThatFailsToCloseRollsTheBatchBack() {
        // the commit comes after the statement is closed, so the exchange never fails for rows that are stored
        RecordingDataSource db = new RecordingDataSource(true, null, 1);
        db.statementCloseFailure = new SQLException("Cannot close the statement");

        Exchange result = upsert(db, List.of(V1, V2), Map.of());

        assertThat(result.getException()).isInstanceOf(SQLException.class).hasMessage("Cannot close the statement");
        assertThat(db.transaction()).containsExactly("setAutoCommit(false)", "addBatch", "addBatch", "executeBatch",
                "rollback", "setAutoCommit(true)");
    }

    @Test
    void aConnectionThatFailsToCloseAfterTheCommitDoesNotFailTheExchange() {
        // a redelivery would store the rows again, with new ids
        RecordingDataSource db = new RecordingDataSource(true, null, 1);
        db.connectionCloseFailure = new SQLException("Cannot close the connection");

        Exchange result = upsert(db, List.of(V1, V2), Map.of(PgVectorHeaders.RECORD_IDS, List.of("a", "b")));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(List.of("a", "b"));
        assertThat(db.transaction()).containsExactly("setAutoCommit(false)", "addBatch", "addBatch", "executeBatch",
                "commit", "setAutoCommit(true)");
    }

    @Test
    void aRollbackThatFailsLeavesAutoCommitOff() {
        // turning auto-commit on would commit the transaction, if it is still open
        RecordingDataSource db = new RecordingDataSource(true, new SQLException("No database"), 1);
        db.rollbackFailure = new SQLException("Cannot roll back");

        Exchange result = upsert(db, List.of(V1, V2), Map.of());

        assertThat(result.getException()).isInstanceOf(SQLException.class).hasMessage("No database");
        assertThat(result.getException().getSuppressed()).singleElement().satisfies(
                e -> assertThat(e).isInstanceOf(SQLException.class).hasMessage("Cannot roll back"));
        assertThat(db.transaction()).containsExactly("setAutoCommit(false)", "addBatch", "addBatch", "executeBatch",
                "rollback");
    }

    @Test
    void anInvalidTableNameFailsBeforeAConnectionIsTaken() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);
        context.getRegistry().bind("invalid", db.dataSource());

        for (Object body : List.of(List.of(0.1f, 0.2f, 0.3f), List.of(V1, V2))) {
            Exchange result = fluentTemplate.to("pgvector:items-1?action=UPSERT&dataSource=#invalid")
                    .withBody(body)
                    .request(Exchange.class);
            assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Invalid SQL identifier: items-1");
        }
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void aBatchJoinsTheTransactionOfTheConnection() {
        // a connection that is not in auto-commit mode is in a transaction that its owner commits, such as Spring's
        RecordingDataSource db = new RecordingDataSource(false, null, 1);

        Exchange result = upsert(db, List.of(V1, V2), Map.of());

        assertThat(result.getException()).isNull();
        assertThat(db.transaction()).containsExactly("addBatch", "addBatch", "executeBatch");
    }

    @Test
    void aConnectionThatFailsToCloseInTheTransactionOfTheCallerFailsTheExchange() {
        // the rows are not committed yet: the caller must know, to roll its transaction back
        RecordingDataSource db = new RecordingDataSource(false, null, 1);
        db.connectionCloseFailure = new SQLException("Cannot close the connection");

        Exchange result = upsert(db, List.of(V1, V2), Map.of());

        assertThat(result.getException()).isInstanceOf(SQLException.class).hasMessage("Cannot close the connection");
        assertThat(db.transaction()).containsExactly("addBatch", "addBatch", "executeBatch");
    }

    @Test
    void theMetadataHeaderIsTheMetadataOfEveryRowWithoutItsOwn() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange shared = upsert(db, List.of(V1, V2), Map.of(PgVectorHeaders.METADATA, "{\"source\":\"doc-1\"}"));
        assertThat(shared.getException()).isNull();
        assertThat(db.rows).extracting(row -> row.get(3)).containsExactly("{\"source\":\"doc-1\"}", "{\"source\":\"doc-1\"}");

        db.rows.clear();
        Exchange own = upsert(db, List.of(V1, V2), Map.of(PgVectorHeaders.METADATA, "{\"source\":\"doc-1\"}",
                PgVectorHeaders.METADATAS, Arrays.asList(null, "{\"own\":true}")));
        assertThat(own.getException()).isNull();
        assertThat(db.rows).extracting(row -> row.get(3)).containsExactly("{\"source\":\"doc-1\"}", "{\"own\":true}");
    }

    @ParameterizedTest
    @CsvSource({
            PgVectorHeaders.RECORD_ID + "," + PgVectorHeaders.RECORD_IDS,
            PgVectorHeaders.TEXT_CONTENT + "," + PgVectorHeaders.TEXT_CONTENTS })
    void aBatchWithTheHeaderOfASingleRecordFails(String header, String batchHeader) {
        // a stable id of a batch of one would otherwise be replaced by a new UUID, and each ingest would add a row
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of(V1), Map.of(header, "doc-1#0"));

        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The body is a batch, but the " + header + " header of a single record is set. A batch reads"
                            + " the " + batchHeader + " header, a List with one element per vector, also for a batch of"
                            + " one");
        assertThat(db.connections).hasValue(0);
    }

    @Test
    void aBatchWithTheHeadersOfItsRecordsStoresThem() {
        RecordingDataSource db = new RecordingDataSource(true, null, 1);

        Exchange result = upsert(db, List.of(V1),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("doc-1#0"), PgVectorHeaders.TEXT_CONTENTS, List.of("chunk")));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(List.of("doc-1#0"));
        assertThat(db.rows).extracting(row -> row.get(1), row -> row.get(2))
                .containsExactly(tuple("doc-1#0", "chunk"));
    }

    private Exchange upsert(RecordingDataSource db, Object body, Map<String, Object> headers) {
        String name = "ds" + System.identityHashCode(db);
        if (context.getRegistry().lookupByName(name) == null) {
            context.getRegistry().bind(name, db.dataSource());
        }
        Map<String, Object> all = new HashMap<>(headers);
        return fluentTemplate.to("pgvector:items?action=UPSERT&dataSource=#" + name)
                .withHeaders(all)
                .withBody(body)
                .request(Exchange.class);
    }

    private static void assertRow(Map<Integer, Object> row, Object id, String text, String metadata, float[] vector) {
        assertThat(row.get(1)).isEqualTo(id);
        assertThat(row.get(2)).isEqualTo(text);
        assertThat(row.get(3)).isEqualTo(metadata);
        assertThat((float[]) row.get(4)).containsExactly(vector);
    }
}
