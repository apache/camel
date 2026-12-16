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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import ai.docling.serve.api.chunk.response.Chunk;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.ai.CamelLangchain4jAttributes;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.docling.DoclingHeaders;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.infra.postgres.services.PostgresService;
import org.apache.camel.test.infra.postgres.services.PostgresVectorServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.postgresql.ds.PGSimpleDataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28229: a batch UPSERT writes all its rows in one transaction, or none, and DELETE_BY_FILTER deletes the old
 * chunks of a document before it is ingested again. CAMEL-28342: the pgvector:batch-embeddings transformer turns the
 * output of openai embeddings into a batch. Each test has a table of its own, with vectors of 3 dimensions.
 */
class PgVectorBatchIT extends CamelTestSupport {

    @RegisterExtension
    static PostgresService POSTGRES = PostgresVectorServiceFactory.createSingletonService();

    // the predicate of the documentation, in an endpoint uri
    private static final String BY_SOURCE = "deleteFilter=RAW(metadata::jsonb->>'source' = ?)";

    private static final float[] V1 = { 0.1f, 0.2f, 0.3f };
    private static final float[] V2 = { 0.4f, 0.5f, 0.6f };
    private static final float[] V3 = { 0.7f, 0.8f, 0.9f };

    // a database of its own, so that CREATE_TABLE creates the vector extension in a new database, as in the other test
    // classes, which run concurrently: two sessions that create it in the same database at the same time can fail
    private static final String DATABASE = "pgvector_batch_" + UUID.randomUUID().toString().replace("-", "");

    private final String table = "batch_" + UUID.randomUUID().toString().replace("-", "");
    private PGSimpleDataSource dataSource;

    @BeforeAll
    static void createDatabase() throws SQLException {
        try (Connection conn = dataSource(POSTGRES.database()).getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("CREATE DATABASE " + DATABASE);
        }
    }

    @AfterAll
    static void dropDatabase() throws SQLException {
        try (Connection conn = dataSource(POSTGRES.database()).getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
        }
    }

    private static PGSimpleDataSource dataSource(String database) {
        PGSimpleDataSource answer = new PGSimpleDataSource();
        answer.setUrl(String.format("jdbc:postgresql://%s:%d/%s", POSTGRES.host(), POSTGRES.port(), database));
        answer.setUser(POSTGRES.userName());
        answer.setPassword(POSTGRES.password());
        return answer;
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        dataSource = dataSource(DATABASE);

        PgVectorComponent component = context.getComponent(PgVector.SCHEME, PgVectorComponent.class);
        component.getConfiguration().setDataSource(dataSource);
        component.getConfiguration().setDimension(3);
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:langchain4j")
                        .transformDataType(new DataType("pgvector:batch-embeddings"))
                        .to("pgvector:" + table + "?action=UPSERT");

                // the route of the documentation that ingests the chunks of a document
                from("direct:ingest")
                        .setVariable("chunks", body())
                        .setHeader(PgVectorHeaders.ACTION).constant(PgVectorAction.DELETE_BY_FILTER)
                        .setHeader(PgVectorHeaders.FILTER_PARAMS).simple("${list(${header.CamelFileName})}")
                        .to("pgvector:" + table + "?" + BY_SOURCE)
                        .setBody().variable("chunks")
                        .process(PgVectorBatchIT::embed)
                        .transformDataType(new DataType("pgvector:batch-embeddings"))
                        .setHeader(PgVectorHeaders.ACTION).constant(PgVectorAction.UPSERT)
                        .setHeader(PgVectorHeaders.METADATA)
                        .simple("{\"source\":\"${escape(json,${header.CamelFileName})}\"}")
                        .to("pgvector:" + table);

                // CAMEL-28416: the chunks of camel-docling with their metadata, after the openai transformer
                from("direct:docling")
                        .transformDataType(new DataType("docling:chunk-texts"))
                        .process(PgVectorBatchIT::embed)
                        .transformDataType(new DataType("pgvector:batch-embeddings"))
                        .setHeader(PgVectorHeaders.METADATAS, header(DoclingHeaders.CHUNK_METADATAS))
                        .setHeader(PgVectorHeaders.ACTION).constant(PgVectorAction.UPSERT)
                        .to("pgvector:" + table);
            }
        };
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP TABLE IF EXISTS " + table);
        }
    }

    @Test
    void aBatchReturnsTheIdsInTheOrderOfTheVectors() throws SQLException {
        createTable();

        Exchange result = send(PgVectorAction.UPSERT,
                List.of(List.of(0.1f, 0.2f, 0.3f), List.of(0.4f, 0.5f, 0.6f), List.of(0.7f, 0.8f, 0.9f)),
                Map.of(PgVectorHeaders.RECORD_IDS, Arrays.asList("doc-1#0", null, "doc-1#2"),
                        PgVectorHeaders.TEXT_CONTENTS, List.of("zero", "one", "two"),
                        PgVectorHeaders.METADATAS, List.of("{\"chunk\":0}", "{\"chunk\":1}", "{\"chunk\":2}")));

        assertThat(result.getException()).isNull();
        List<?> ids = result.getMessage().getBody(List.class);
        assertThat(ids).hasSize(3);
        assertThat(ids.get(0)).isEqualTo("doc-1#0");
        assertThat(ids.get(2)).isEqualTo("doc-1#2");
        assertThat(rows("TRUE")).containsExactlyInAnyOrder(
                "doc-1#0|zero|{\"chunk\":0}", ids.get(1) + "|one|{\"chunk\":1}", "doc-1#2|two|{\"chunk\":2}");

        // the vector of each row is the vector at its index
        Exchange search = send(PgVectorAction.SIMILARITY_SEARCH, List.of(0.7f, 0.8f, 0.9f),
                Map.of(PgVectorHeaders.QUERY_TOP_K, 1));
        assertThat(search.getException()).isNull();
        assertThat(search.getMessage().getBody(List.class)).singleElement()
                .satisfies(row -> assertThat(((Map<?, ?>) row).get("id")).isEqualTo("doc-1#2"));

        // an UPSERT of the same ids replaces the rows
        Exchange again = send(PgVectorAction.UPSERT, List.of(V3, V1),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("doc-1#0", "doc-1#2"),
                        PgVectorHeaders.TEXT_CONTENTS, List.of("zero again", "two again")));
        assertThat(again.getException()).isNull();
        assertThat(again.getMessage().getBody()).isEqualTo(List.of("doc-1#0", "doc-1#2"));
        assertThat(rows("id LIKE 'doc-1#%'")).containsExactlyInAnyOrder("doc-1#0|zero again|null", "doc-1#2|two again|null");
    }

    @Test
    void aBatchOfFloatArraysGetsAGeneratedIdPerVector() throws SQLException {
        createTable();

        Exchange result = send(PgVectorAction.UPSERT, List.of(V1, V2), Map.of());

        assertThat(result.getException()).isNull();
        List<?> ids = result.getMessage().getBody(List.class);
        assertThat(ids).hasSize(2).doesNotHaveDuplicates();
        assertThat(count("TRUE")).isEqualTo(2);
    }

    @Test
    void aBatchThatFailsWritesNoRow() throws SQLException {
        createTable();

        // the last id is longer than the 36 characters of the id column. In auto-commit mode the driver commits the
        // rows it has sent each time it syncs with the server, every 256 rows or so, so only the transaction of the
        // batch keeps the first rows out
        int size = 300;
        List<float[]> vectors = new ArrayList<>(size);
        List<String> ids = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            vectors.add(V1);
            ids.add(i < size - 1 ? "row-" + i : "x".repeat(37));
        }
        Exchange tooLong = send(PgVectorAction.UPSERT, vectors, Map.of(PgVectorHeaders.RECORD_IDS, ids));
        assertThat(tooLong.getException()).isInstanceOf(SQLException.class);
        assertThat(count("TRUE")).isZero();

        // the second vector has another dimension than the column
        Exchange otherDimension = send(PgVectorAction.UPSERT, List.of(V1, new float[] { 0.1f, 0.2f }),
                Map.of(PgVectorHeaders.RECORD_IDS, List.of("second", "third")));
        assertThat(otherDimension.getException()).isInstanceOf(SQLException.class);

        assertThat(count("TRUE")).isZero();
    }

    @Test
    void anEmptyListIsTheVectorOfNoDimensionNotAnEmptyBatch() throws SQLException {
        createTable();

        Exchange result = send(PgVectorAction.UPSERT, List.of(), Map.of());

        assertThat(result.getException()).isInstanceOf(SQLException.class);
        assertThat(count("TRUE")).isZero();
    }

    @Test
    void theOldChunksOfADocumentAreDeletedBeforeItIsIngestedAgain() throws SQLException {
        createTable();
        String doc1 = "{\"source\":\"doc-1.pdf\"}";

        // the metadata header is the metadata of every row of the batch
        assertThat(send(PgVectorAction.UPSERT, List.of(V1, V2, V3),
                Map.of(PgVectorHeaders.TEXT_CONTENTS, List.of("a", "b", "c"), PgVectorHeaders.METADATA, doc1))
                .getException()).isNull();
        assertThat(send(PgVectorAction.UPSERT, List.of(V1),
                Map.of(PgVectorHeaders.TEXT_CONTENTS, List.of("other"), PgVectorHeaders.METADATA,
                        "{\"source\":\"doc-2.pdf\"}"))
                .getException()).isNull();

        // an endpoint without a predicate, or a predicate in a header, deletes nothing
        Exchange noPredicate = send(PgVectorAction.DELETE_BY_FILTER, null, Map.of());
        assertThat(noPredicate.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("deleteFilter option");
        Exchange header = deleteBySource(Map.of(PgVectorHeaders.FILTER, "TRUE"));
        assertThat(header.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not read the CamelPgVectorFilter header");
        assertThat(count("TRUE")).isEqualTo(4);

        Exchange deleted = deleteBySource(Map.of(PgVectorHeaders.FILTER_PARAMS, List.of("doc-1.pdf")));
        assertThat(deleted.getException()).isNull();
        assertThat(deleted.getMessage().getBody()).isEqualTo(3);

        assertThat(send(PgVectorAction.UPSERT, List.of(V2, V3),
                Map.of(PgVectorHeaders.TEXT_CONTENTS, List.of("a2", "b2"), PgVectorHeaders.METADATA, doc1))
                .getException()).isNull();

        assertThat(count("metadata::jsonb->>'source' = 'doc-1.pdf'")).isEqualTo(2);
        assertThat(rows("metadata::jsonb->>'source' = 'doc-2.pdf'")).singleElement().asString().contains("|other|");

        // nothing matches any more: no row is deleted, which is not an error
        Exchange none = deleteBySource(Map.of(PgVectorHeaders.FILTER_PARAMS, List.of("doc-3.pdf")));
        assertThat(none.getException()).isNull();
        assertThat(none.getMessage().getBody()).isEqualTo(0);
    }

    @Test
    void theLangChain4jBatchTransformerFeedsABatchUpsert() throws SQLException {
        createTable();

        Exchange result = fluentTemplate.to("direct:langchain4j")
                .withHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_EMBEDDINGS,
                        List.of(new Embedding(V1), new Embedding(V2)))
                .withHeader(CamelLangchain4jAttributes.CAMEL_LANGCHAIN4J_TEXT_SEGMENTS,
                        List.of(TextSegment.from("first", Metadata.from("source", "doc-1.pdf").put("page", 1)),
                                TextSegment.from("second")))
                .withHeader(PgVectorHeaders.RECORD_IDS, List.of("doc-1#0", "doc-1#1"))
                .withBody(List.of("first", "second"))
                .request(Exchange.class);

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody()).isEqualTo(List.of("doc-1#0", "doc-1#1"));
        assertThat(count("metadata::jsonb->>'source' = 'doc-1.pdf' AND (metadata::jsonb->>'page')::int = 1"
                         + " AND text_content = 'first'"))
                .isEqualTo(1);
        assertThat(rows("id = 'doc-1#1'")).containsExactly("doc-1#1|second|null");
    }

    @Test
    void theRouteOfTheDocumentationIngestsADocumentAgain() throws SQLException {
        createTable();
        String name = "report \"Q1\".pdf";

        assertThat(ingest(name, List.of("one", "two", "three")).getException()).isNull();
        assertThat(ingest("other.pdf", List.of("other")).getException()).isNull();
        // the texts come from the CamelOpenAIOriginalText header, and the metadata of every chunk is the source
        assertThat(rows("metadata::jsonb->>'source' = 'report \"Q1\".pdf'")).extracting(row -> row.split("\\|")[1])
                .containsExactlyInAnyOrder("one", "two", "three");

        // a shorter version of one chunk, which the stub returns as a single vector, as OpenAI does, from a caller that
        // left an action header and the metadata of an earlier batch: the route sets the action of each step, and the
        // transformer removes the metadata of the earlier batch, so the source is the metadata of the chunk
        Exchange again = ingest(name, List.of("only"), Map.of(PgVectorHeaders.ACTION, PgVectorAction.SIMILARITY_SEARCH,
                PgVectorHeaders.METADATAS, List.of("{\"source\":\"earlier.pdf\"}")));
        assertThat(again.getException()).isNull();
        assertThat(again.getMessage().getBody(List.class)).hasSize(1);
        assertThat(rows("metadata::jsonb->>'source' = 'report \"Q1\".pdf'")).singleElement().asString()
                .endsWith("|only|{\"source\":\"report \\\"Q1\\\".pdf\"}");
        assertThat(rows("metadata::jsonb->>'source' = 'other.pdf'")).singleElement().asString().contains("|other|");
    }

    @Test
    void theMetadataOfDoclingChunksIsJsonb() throws SQLException {
        createTable();
        String filename = "report \"Q1\" \\ é 中\t.pdf";
        List<Chunk> chunks = List.of(
                Chunk.builder().filename(filename).chunkIndex(0).text("first")
                        .heading("A \"quoted\" \\ heading\nwith a line break\u0001").heading("nul\u0000inside")
                        .pageNumber(1).pageNumber(2).build(),
                Chunk.builder().chunkIndex(1).text("second").build());

        Exchange result = fluentTemplate.to("direct:docling").withBody(chunks).request(Exchange.class);

        assertThat(result.getException()).isNull();
        // every row is read as jsonb, which fails on metadata that PostgreSQL does not accept
        List<String> rows = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT text_content, metadata::jsonb->>'filename',"
                                              + " (metadata::jsonb->>'chunk_index')::int, metadata::jsonb->>'page_numbers',"
                                              + " metadata::jsonb->>'headings' FROM " + table + " ORDER BY 3")) {
            while (rs.next()) {
                rows.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getInt(3) + "|" + rs.getString(4) + "|"
                         + rs.getString(5));
            }
        }
        assertThat(rows).containsExactly(
                "first|" + filename + "|0|[1,2]|[\"A \\\"quoted\\\" \\\\ heading\\nwith a line break\\u0001\","
                                         + "\"nul\\u0000inside\"]",
                "second|null|1|null|null");
        assertThat(count("(metadata::jsonb->>'page_numbers')::jsonb @> '[2]'")).isEqualTo(1);
    }

    private Exchange ingest(String fileName, List<String> chunks) {
        return ingest(fileName, chunks, Map.of());
    }

    private Exchange ingest(String fileName, List<String> chunks, Map<String, Object> headers) {
        return fluentTemplate.to("direct:ingest")
                .withHeaders(headers)
                .withHeader(Exchange.FILE_NAME, fileName)
                .withBody(chunks)
                .request(Exchange.class);
    }

    /**
     * In place of openai:embeddings: a vector of 3 dimensions per text, and, as OpenAI returns, the texts in the
     * CamelOpenAIOriginalText header, and a single vector, not a List of one, with the text, not a List of one, for a
     * single text.
     */
    private static void embed(Exchange exchange) {
        List<String> texts = new ArrayList<>();
        for (Object text : exchange.getMessage().getBody(List.class)) {
            texts.add(text.toString());
        }
        List<List<Float>> vectors = new ArrayList<>();
        for (String text : texts) {
            vectors.add(List.of((float) text.length(), 1f, 0.5f));
        }
        exchange.getMessage().setBody(vectors.size() == 1 ? vectors.get(0) : vectors);
        exchange.getMessage().setHeader("CamelOpenAIOriginalText", texts.size() == 1 ? texts.get(0) : texts);
    }

    private void createTable() {
        assertThat(send(PgVectorAction.CREATE_TABLE, null, Map.of()).getException()).isNull();
    }

    private Exchange deleteBySource(Map<String, Object> headers) {
        return fluentTemplate.to("pgvector:" + table + "?action=DELETE_BY_FILTER&" + BY_SOURCE)
                .withHeaders(headers)
                .request(Exchange.class);
    }

    private Exchange send(PgVectorAction action, Object body, Map<String, Object> headers) {
        return fluentTemplate.to("pgvector:" + table)
                .withHeader(PgVectorHeaders.ACTION, action)
                .withHeaders(headers)
                .withBody(body)
                .request(Exchange.class);
    }

    private int count(String where) throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private List<String> rows(String where) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt
                     = conn.prepareStatement("SELECT id, text_content, metadata FROM " + table + " WHERE " + where);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                rows.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
            }
        }
        return rows;
    }
}
