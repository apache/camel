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

import java.lang.reflect.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.pgvector.PGvector;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.support.ExchangeHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PgVectorProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(PgVectorProducer.class);

    private static final String VECTOR_TYPES = "a List of numbers, such as Float or Double, a float[] or a double[]";
    private static final List<String> BATCH_HEADERS
            = List.of(PgVectorHeaders.RECORD_IDS, PgVectorHeaders.TEXT_CONTENTS, PgVectorHeaders.METADATAS);

    public PgVectorProducer(PgVectorEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public PgVectorEndpoint getEndpoint() {
        return (PgVectorEndpoint) super.getEndpoint();
    }

    @Override
    public void process(Exchange exchange) {
        final Message in = exchange.getMessage();
        // the header wins over the action option
        final PgVectorAction action = in.getHeader(PgVectorHeaders.ACTION, getEndpoint().getConfiguration().getAction(),
                PgVectorAction.class);

        try {
            if (action == null) {
                throw new NoSuchHeaderException(
                        "The action is required: set the action option or the header", exchange,
                        PgVectorHeaders.ACTION);
            }

            switch (action) {
                case CREATE_TABLE:
                    createTable(exchange);
                    break;
                case CREATE_INDEX:
                    createIndex(exchange);
                    break;
                case DROP_TABLE:
                    dropTable(exchange);
                    break;
                case UPSERT:
                    upsert(exchange);
                    break;
                case DELETE:
                    delete(exchange);
                    break;
                case DELETE_BY_FILTER:
                    deleteByFilter(exchange);
                    break;
                case SIMILARITY_SEARCH:
                    similaritySearch(exchange);
                    break;
                default:
                    throw new UnsupportedOperationException("Unsupported action: " + action.name());
            }
        } catch (Exception e) {
            exchange.setException(e);
        }
    }

    // ***************************************
    //
    // Actions
    //
    // ***************************************

    private void createTable(Exchange exchange) throws SQLException {
        String tableName = getEndpoint().getCollection();
        int dimension = getEndpoint().getConfiguration().getDimension();

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("CREATE EXTENSION IF NOT EXISTS vector");
            }

            String sql = String.format(
                    "CREATE TABLE IF NOT EXISTS %s ("
                                       + "id VARCHAR(36) PRIMARY KEY, "
                                       + "text_content TEXT, "
                                       + "metadata TEXT, "
                                       + "embedding vector(%d))",
                    sanitizeIdentifier(tableName), dimension);
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(sql); // NOSONAR S2077 - table name validated by sanitizeIdentifier()
            }

            exchange.getMessage().setBody(true);
        }
    }

    private void createIndex(Exchange exchange) throws SQLException {
        String tableName = getEndpoint().getCollection();
        PgVectorDistanceType distanceType = getEndpoint().getConfiguration().getDistanceType();

        String sql = String.format(
                "CREATE INDEX IF NOT EXISTS %s_embedding_idx ON %s USING hnsw (embedding %s)",
                sanitizeIdentifier(tableName), sanitizeIdentifier(tableName), distanceType.getIndexOpsClass());

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(sql); // NOSONAR S2077 - table name validated by sanitizeIdentifier()
            }

            exchange.getMessage().setBody(true);
        }
    }

    private void dropTable(Exchange exchange) throws SQLException {
        String tableName = getEndpoint().getCollection();

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            String sql = String.format("DROP TABLE IF EXISTS %s", sanitizeIdentifier(tableName));
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate(sql); // NOSONAR S2077 - table name validated by sanitizeIdentifier()
            }

            exchange.getMessage().setBody(true);
        }
    }

    private void upsert(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        List<?> batch = batchOf(in);
        if (batch != null) {
            upsertBatch(exchange, batch);
            return;
        }
        // an invalid body is reported as such first: putting it in a List would not make it a vector
        float[] vectorArray = toVector(exchange);
        rejectBatchHeaders(in);

        String id = in.getHeader(PgVectorHeaders.RECORD_ID, () -> UUID.randomUUID().toString(), String.class);

        String textContent = in.getHeader(PgVectorHeaders.TEXT_CONTENT, String.class);
        String metadata = in.getHeader(PgVectorHeaders.METADATA, String.class);
        String sql = upsertSql();

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            PGvector.addVectorType(conn);
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) { // NOSONAR S2077 - table name validated by sanitizeIdentifier()
                pstmt.setString(1, id);
                pstmt.setString(2, textContent);
                pstmt.setString(3, metadata);
                pstmt.setObject(4, new PGvector(vectorArray));
                pstmt.executeUpdate();
            }
        }

        exchange.getMessage().setBody(id);
    }

    /**
     * UPSERT of a batch: the vector of each row is an element of the body, and its id, text and metadata are at the
     * same index of the CamelPgVectorRecordIds, CamelPgVectorTextContents and CamelPgVectorMetadatas headers. The rows
     * are written as one JDBC batch in one transaction, so either all are stored or none, and then the body is the List
     * of their ids, in the order of the vectors. Everything that comes from the message is checked before a connection
     * is taken.
     */
    private void upsertBatch(Exchange exchange, List<?> body) throws Exception {
        final Message in = exchange.getMessage();
        final int size = body.size();
        String sql = upsertSql();

        List<float[]> vectors = new ArrayList<>(size);
        for (Object element : body) {
            vectors.add(toBatchVector(exchange, element, vectors.size()));
        }
        rejectSingleRecordHeaders(in);
        List<String> ids = strings(exchange, batchHeader(in, PgVectorHeaders.RECORD_IDS, size), size);
        List<String> texts = strings(exchange, batchHeader(in, PgVectorHeaders.TEXT_CONTENTS, size), size);
        List<String> metadatas = strings(exchange, batchHeader(in, PgVectorHeaders.METADATAS, size), size);
        String metadata = in.getHeader(PgVectorHeaders.METADATA, String.class);

        Map<String, Integer> indexes = new HashMap<>();
        for (int i = 0; i < size; i++) {
            if (ids.get(i) == null) {
                ids.set(i, UUID.randomUUID().toString());
            }
            Integer previous = indexes.putIfAbsent(ids.get(i), i);
            if (previous != null) {
                // the indexes only, not the id, which comes from the message
                throw new IllegalArgumentException(
                        "The ids at index " + previous + " and " + i + " of the batch are the same");
            }
            if (metadatas.get(i) == null) {
                metadatas.set(i, metadata);
            }
        }

        boolean committed = false;
        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            PGvector.addVectorType(conn);
            // a connection that is not in auto-commit mode is in a transaction that its owner commits, such as a JTA
            // or Spring transaction, which the batch joins, as the other actions do
            boolean ownTransaction = conn.getAutoCommit();
            if (ownTransaction) {
                conn.setAutoCommit(false);
            }
            try {
                try (PreparedStatement pstmt = conn.prepareStatement(sql)) { // NOSONAR S2077 - table name validated by sanitizeIdentifier()
                    for (int i = 0; i < size; i++) {
                        pstmt.setString(1, ids.get(i));
                        pstmt.setString(2, texts.get(i));
                        pstmt.setString(3, metadatas.get(i));
                        pstmt.setObject(4, new PGvector(vectors.get(i)));
                        pstmt.addBatch();
                    }
                    pstmt.executeBatch();
                }
                // after the statement is closed, so that a failure to close it rolls the batch back
                if (ownTransaction) {
                    conn.commit();
                    committed = true;
                }
            } catch (SQLException | RuntimeException e) {
                if (ownTransaction) {
                    rollback(conn, e);
                }
                throw e;
            }
            if (ownTransaction) {
                restoreAutoCommit(conn);
            }
        } catch (SQLException e) {
            // in the transaction of the caller, the failure is for the caller to handle, before it commits
            if (!committed) {
                throw e;
            }
            // the rows are committed: failing the exchange would make a redelivery store them again, with new ids
            LOG.warn("The rows of a batch UPSERT are stored, but closing the connection failed: {}", e.getMessage(), e);
        }

        in.setBody(ids);
    }

    private void delete(Exchange exchange) throws Exception {
        String tableName = getEndpoint().getCollection();
        String id = ExchangeHelper.getMandatoryHeader(exchange, PgVectorHeaders.RECORD_ID, String.class);

        String sql = String.format("DELETE FROM %s WHERE id = ?", sanitizeIdentifier(tableName));

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) { // NOSONAR S2077 - table name validated by sanitizeIdentifier()
                pstmt.setString(1, id);
                int deleted = pstmt.executeUpdate();
                exchange.getMessage().setBody(deleted > 0);
            }
        }
    }

    /**
     * Deletes the rows that the SQL predicate of the deleteFilter endpoint option matches, with the values of the
     * CamelPgVectorFilterParams header bound to its placeholders, and sets the number of deleted rows as the body. The
     * predicate is route configuration: the CamelPgVectorFilter header, which the route could fill with data of the
     * message, fails rather than being ignored, and a missing or blank predicate fails rather than deleting every row.
     */
    private void deleteByFilter(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        // the key, also with a null value: the route set the header, as if it were the predicate
        if (in.getHeaders().containsKey(PgVectorHeaders.FILTER)) {
            throw new IllegalArgumentException(
                    "DELETE_BY_FILTER does not read the " + PgVectorHeaders.FILTER + " header: its SQL predicate is the"
                                               + " deleteFilter option of the endpoint, which no header can set. Remove the"
                                               + " header, and pass the values of the predicate in the "
                                               + PgVectorHeaders.FILTER_PARAMS + " header");
        }
        String filter = getEndpoint().getDeleteFilter();
        if (filter == null || filter.isBlank()) {
            throw new IllegalArgumentException(
                    "DELETE_BY_FILTER requires the SQL predicate of the rows to delete in the deleteFilter option of the"
                                               + " endpoint: without one, it would delete every row of the table");
        }
        List<?> filterParams = filterParams(in);

        String sql = String.format("DELETE FROM %s WHERE %s", sanitizeIdentifier(getEndpoint().getCollection()), filter);

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            // the table name is validated by sanitizeIdentifier(), and the predicate is an endpoint option, with the
            // values of the message bound to its placeholders
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) { // NOSONAR S2077
                int paramIdx = 1;
                for (Object param : filterParams) {
                    pstmt.setObject(paramIdx++, param);
                }
                int deleted = pstmt.executeUpdate();
                exchange.getMessage().setBody(deleted);
            }
        }
    }

    private void similaritySearch(Exchange exchange) throws Exception {
        final Message in = exchange.getMessage();
        String tableName = getEndpoint().getCollection();
        int topK = in.getHeader(PgVectorHeaders.QUERY_TOP_K, 3, Integer.class);
        PgVectorDistanceType distanceType = getEndpoint().getConfiguration().getDistanceType();
        String filter = in.getHeader(PgVectorHeaders.FILTER, String.class);
        List<?> filterParams = in.getHeader(PgVectorHeaders.FILTER_PARAMS, List.class);

        float[] vectorArray = toVector(exchange);

        String distanceOp = distanceType.getOperator();
        StringBuilder sqlBuilder = new StringBuilder();
        sqlBuilder.append(String.format(
                "SELECT id, text_content, metadata, embedding %s ? AS distance FROM %s",
                distanceOp, sanitizeIdentifier(tableName)));

        if (filter != null && !filter.isBlank()) {
            sqlBuilder.append(" WHERE ").append(filter);
        }

        sqlBuilder.append(String.format(" ORDER BY embedding %s ? LIMIT ?", distanceOp));

        try (Connection conn = getEndpoint().getDataSource().getConnection()) {
            PGvector.addVectorType(conn);
            try (PreparedStatement pstmt = conn.prepareStatement(sqlBuilder.toString())) {
                int paramIdx = 1;
                PGvector pgVector = new PGvector(vectorArray);
                pstmt.setObject(paramIdx++, pgVector);

                // Bind filter parameters if provided
                if (filter != null && !filter.isBlank() && filterParams != null) {
                    for (Object param : filterParams) {
                        pstmt.setObject(paramIdx++, param);
                    }
                }

                pstmt.setObject(paramIdx++, pgVector);
                pstmt.setInt(paramIdx, topK);

                try (ResultSet rs = pstmt.executeQuery()) {
                    List<Map<String, Object>> results = new ArrayList<>();
                    while (rs.next()) {
                        Map<String, Object> row = new HashMap<>();
                        row.put("id", rs.getString("id"));
                        row.put("text_content", rs.getString("text_content"));
                        row.put("metadata", rs.getString("metadata"));
                        row.put("distance", rs.getDouble("distance"));
                        results.add(row);
                    }
                    exchange.getMessage().setBody(results);
                }
            }
        }
    }

    // ***************************************
    //
    // Helpers
    //
    // ***************************************

    /**
     * The vector in the body of UPSERT and SIMILARITY_SEARCH: a float[], or a List of numbers, such as the List of
     * Double a JSON array unmarshals to, or another body Camel converts to a List, such as a double[] or a Float[].
     */
    private static float[] toVector(Exchange exchange) throws InvalidPayloadException {
        final Message in = exchange.getMessage();
        if (in.getBody() instanceof float[] vector) {
            return vector;
        }
        List<?> elements = in.getBody(List.class);
        if (elements == null) {
            throw new InvalidPayloadException(exchange, List.class, in, "the vector must be " + VECTOR_TYPES);
        }
        return toFloatArray(elements);
    }

    /**
     * The elements of the body of a batch UPSERT, or null when the body is a single vector. A batch is a List of
     * vectors, such as the List of List of Float of camel-openai or the List of float[] of camel-spring-ai-embeddings:
     * a List with an element that is a List or an array. A List of numbers is a single vector whatever its size, and so
     * is an empty List, while a List that holds one vector is a batch of one: the shape of the body decides, never a
     * header.
     */
    private static List<?> batchOf(Message in) {
        if (in.getBody() instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof List || element != null && element.getClass().isArray()) {
                    return list;
                }
            }
        }
        return null;
    }

    /**
     * A single vector with a header of a batch fails, rather than storing the row without the id, text or metadata of
     * that header, such as when a batch of one text comes back from camel-openai as a single vector.
     */
    private static void rejectBatchHeaders(Message in) {
        for (String header : BATCH_HEADERS) {
            if (in.getHeader(header) != null) {
                throw new IllegalArgumentException(
                        "The body is a single vector, but the " + header + " header of a batch is set. A batch is a List"
                                                   + " of vectors, such as a List of List of Float or a List of float[],"
                                                   + " also for one vector: put the vector in a List to store it as a"
                                                   + " batch of one");
            }
        }
    }

    /**
     * A batch with the id or the text of a single record fails, rather than ignoring it: a batch of one with a stable
     * CamelPgVectorRecordId would get a new UUID, and each ingest would add a row. CamelPgVectorMetadata is not one of
     * them: it is the metadata of every row of a batch that has none of its own.
     */
    private static void rejectSingleRecordHeaders(Message in) {
        rejectSingleRecordHeader(in, PgVectorHeaders.RECORD_ID, PgVectorHeaders.RECORD_IDS);
        rejectSingleRecordHeader(in, PgVectorHeaders.TEXT_CONTENT, PgVectorHeaders.TEXT_CONTENTS);
    }

    private static void rejectSingleRecordHeader(Message in, String header, String batchHeader) {
        if (in.getHeader(header) != null) {
            throw new IllegalArgumentException(
                    "The body is a batch, but the " + header + " header of a single record is set. A batch reads the "
                                               + batchHeader + " header, a List with one element per vector, also for a"
                                               + " batch of one");
        }
    }

    private static float[] toBatchVector(Exchange exchange, Object element, int index) {
        if (element instanceof float[] vector) {
            return vector;
        }
        List<?> elements = null;
        if (element instanceof List<?> list) {
            elements = list;
        } else if (element != null && element.getClass().isArray()) {
            // a double[] or a Double[], as for the body of a single vector
            elements = exchange.getContext().getTypeConverter().tryConvertTo(List.class, exchange, element);
        }
        if (elements == null) {
            throw new IllegalArgumentException(
                    "The element at index " + index + " of the batch is " + typeOf(element)
                                               + ": each element of a batch must be a vector, " + VECTOR_TYPES);
        }
        return toFloatArray(elements, " of the vector at index " + index + " of the batch");
    }

    /**
     * A header of a batch: null when it is not set, otherwise a List with one element per vector.
     */
    private static List<?> batchHeader(Message in, String name, int size) {
        Object value = in.getHeader(name);
        if (value == null) {
            return null;
        }
        List<?> list;
        if (value instanceof List<?> l) {
            list = l;
        } else if (value instanceof Object[] array) {
            list = Arrays.asList(array);
        } else {
            throw new IllegalArgumentException(
                    "The " + name + " header is a " + value.getClass().getName()
                                               + ", but it must be a List with one element per vector of the batch");
        }
        if (list.size() != size) {
            throw new IllegalArgumentException(
                    "The " + name + " header has " + list.size() + " elements, but the batch has " + size + " vectors");
        }
        return list;
    }

    /**
     * The elements of a header of a batch as text, as UPSERT of a single vector reads its headers, with null for a null
     * element and for every element when the header is not set.
     */
    private static List<String> strings(Exchange exchange, List<?> values, int size)
            throws NoTypeConversionAvailableException {
        List<String> answer = new ArrayList<>(size);
        if (values == null) {
            answer.addAll(Collections.nCopies(size, null));
            return answer;
        }
        for (Object value : values) {
            answer.add(value == null
                    ? null : exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, value));
        }
        return answer;
    }

    /**
     * The values of the placeholders of the predicate of DELETE_BY_FILTER: none when the header is not set, otherwise a
     * List or an array, in order. Another value fails, rather than deleting with the placeholders unbound or the values
     * ignored.
     */
    private static List<?> filterParams(Message in) {
        Object value = in.getHeader(PgVectorHeaders.FILTER_PARAMS);
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            return list;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> values = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                values.add(Array.get(value, i));
            }
            return values;
        }
        throw new IllegalArgumentException(
                "The " + PgVectorHeaders.FILTER_PARAMS + " header is a " + value.getClass().getName()
                                           + ", but it must be a List or an array of the values of the ? placeholders"
                                           + " of the deleteFilter option, in order");
    }

    private static void rollback(Connection conn, Exception failure) {
        try {
            conn.rollback();
        } catch (SQLException e) {
            // the state of the transaction is not known: turning auto-commit on would commit it, if it is still open
            failure.addSuppressed(e);
            return;
        }
        try {
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            failure.addSuppressed(e);
        }
    }

    /**
     * Turns auto-commit on again once the batch is committed. The rows are stored then, so a failure is only logged:
     * the pool resets the connection, or closes it.
     */
    private static void restoreAutoCommit(Connection conn) {
        try {
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            LOG.warn("Cannot turn auto-commit on again on the connection of a committed batch UPSERT: {}", e.getMessage(),
                    e);
        }
    }

    private static float[] toFloatArray(List<?> elements) {
        return toFloatArray(elements, "");
    }

    /**
     * @param of where the vector is, such as of the vector at an index of a batch, for the message of a failure
     */
    private static float[] toFloatArray(List<?> elements, String of) {
        float[] result = new float[elements.size()];
        int i = 0;
        for (Object element : elements) {
            if (!(element instanceof Number number)) {
                // the type only, not the value, which comes from the message
                throw new IllegalArgumentException(
                        "Vector element at index " + i + of + " is " + typeOf(element) + ": the vector must be "
                                                   + VECTOR_TYPES);
            }
            result[i++] = number.floatValue();
        }
        return result;
    }

    private static String typeOf(Object value) {
        return value == null ? "null" : "a " + value.getClass().getName();
    }

    private String upsertSql() {
        return String.format(
                "INSERT INTO %s (id, text_content, metadata, embedding) VALUES (?, ?, ?, ?) "
                             + "ON CONFLICT (id) DO UPDATE SET text_content = EXCLUDED.text_content, "
                             + "metadata = EXCLUDED.metadata, embedding = EXCLUDED.embedding",
                sanitizeIdentifier(getEndpoint().getCollection()));
    }

    private static String sanitizeIdentifier(String identifier) {
        if (!identifier.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalArgumentException("Invalid SQL identifier: " + identifier);
        }
        return identifier;
    }
}
