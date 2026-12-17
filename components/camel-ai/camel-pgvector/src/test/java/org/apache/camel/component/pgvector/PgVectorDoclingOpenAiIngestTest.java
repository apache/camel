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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.docling.serve.api.chunk.response.Chunk;
import ai.docling.serve.api.chunk.response.ChunkDocumentResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.docling.DoclingHeaders;
import org.apache.camel.spi.DataType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28416: the chunks of a document, from camel-docling, are embedded by camel-openai in requests of at most two
 * texts and stored in one batch UPSERT, with the metadata of each chunk. A stub OpenAI server answers, which lists the
 * vectors of a response in the reverse order of its texts, and the DataSource has no database: it records the rows.
 */
class PgVectorDoclingOpenAiIngestTest extends CamelTestSupport {

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final List<List<String>> REQUESTS = new CopyOnWriteArrayList<>();
    private static HttpServer server;

    private final RecordingDataSource db = new RecordingDataSource(true, null, 1);

    @BeforeAll
    static void startStubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/embeddings", PgVectorDoclingOpenAiIngestTest::embed);
        server.start();
    }

    @AfterAll
    static void stopStubServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void clearRequests() {
        REQUESTS.clear();
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("recording", db.dataSource());
        return context;
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the route of the documentation, from the chunks of docling:CHUNK_HYBRID with contentInBody=true
                from("direct:ingest")
                        .transformDataType(new DataType("docling:chunk-texts"))
                        .filter(simple("${size()} > 0"))
                            .to("openai:embeddings?embeddingModel=granite-embedding&apiKey=dummy&maxRetries=0"
                                + "&encodingFormat=float&maxEmbeddingInputsPerRequest=2&baseUrl=http://"
                                + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/v1")
                            .transformDataType(new DataType("pgvector:batch-embeddings"))
                            .setHeader(PgVectorHeaders.METADATAS, header(DoclingHeaders.CHUNK_METADATAS))
                            .process(PgVectorDoclingOpenAiIngestTest::stableRecordIds)
                            .setHeader(PgVectorHeaders.ACTION, constant(PgVectorAction.UPSERT))
                            .to("pgvector:chunks?dataSource=#recording")
                        .end();
            }
        };
    }

    @Test
    void eachRowHasTheTextTheVectorAndTheMetadataOfItsChunk() throws Exception {
        List<Chunk> chunks = List.of(
                Chunk.builder().filename("report \"Q1\".pdf").chunkIndex(0).text("Report\nIntroduction")
                        .heading("Report").heading("Intro \"one\"").pageNumber(1).build(),
                Chunk.builder().filename("report \"Q1\".pdf").chunkIndex(1).text("Revenue grew 12%")
                        .heading("Report").pageNumber(1).pageNumber(2).build(),
                Chunk.builder().filename("report \"Q1\".pdf").chunkIndex(2).text("Outlook").build());

        Exchange result = template.request("direct:ingest", e -> e.getIn().setBody(chunks));

        assertThat(result.getException()).isNull();
        // two requests of at most two texts
        assertThat(REQUESTS).containsExactly(
                List.of("Report\nIntroduction", "Revenue grew 12%"), List.of("Outlook"));
        assertThat(db.rows).hasSize(3);
        for (int i = 0; i < chunks.size(); i++) {
            assertRowOf(db.rows.get(i), chunks.get(i));
        }
        assertThat(result.getMessage().getBody(List.class)).containsExactly(
                recordId("report \"Q1\".pdf", 0), recordId("report \"Q1\".pdf", 1), recordId("report \"Q1\".pdf", 2));
        // the keys and types of the metadata of the LangChain4j path: the headings are a JSON array written as text
        JsonNode first = JSON.readTree((String) db.rows.get(0).get(3));
        assertThat(first.get("chunk_index").isInt()).isTrue();
        assertThat(JSON.readTree(first.get("headings").asString()).get(1).asString()).isEqualTo("Intro \"one\"");
    }

    @Test
    void aDocumentOfOneChunkIsABatchOfOne() throws Exception {
        Chunk chunk = Chunk.builder().filename("memo.pdf").chunkIndex(0).text("A memo").pageNumber(1).build();

        Exchange result = template.request("direct:ingest",
                e -> e.getIn().setBody(ChunkDocumentResponse.builder().chunk(chunk).build()));

        assertThat(result.getException()).isNull();
        assertThat(REQUESTS).containsExactly(List.of("A memo"));
        assertThat(db.rows).singleElement().satisfies(row -> assertRowOf(row, chunk));
        assertThat(result.getMessage().getBody()).isEqualTo(List.of(recordId("memo.pdf", 0)));
    }

    @Test
    void aDocumentWithoutChunksIsNotEmbedded() {
        // docling-serve gives no chunks for a document that it converted only in part
        Exchange result = template.request("direct:ingest",
                e -> e.getIn().setBody(ChunkDocumentResponse.builder().build()));

        assertThat(result.getException()).isNull();
        assertThat(REQUESTS).isEmpty();
        assertThat(db.connections).hasValue(0);
    }

    private static void assertRowOf(Map<Integer, Object> row, Chunk chunk) {
        assertThat(row.get(1)).isEqualTo(recordId(chunk.getFilename(), chunk.getChunkIndex()));
        assertThat(row.get(2)).isEqualTo(chunk.getText());
        assertThat((float[]) row.get(4)).containsExactly(vectorOf(chunk.getText()));

        JsonNode metadata = JSON.readTree((String) row.get(3));
        assertThat(metadata.get("filename").asString()).isEqualTo(chunk.getFilename());
        assertThat(metadata.get("chunk_index").asInt()).isEqualTo(chunk.getChunkIndex());
        if (chunk.getPageNumbers().isEmpty()) {
            assertThat(metadata.has("page_numbers")).isFalse();
        } else {
            assertThat(JSON.readValue(metadata.get("page_numbers").asString(), List.class))
                    .isEqualTo(chunk.getPageNumbers());
        }
        if (chunk.getHeadings().isEmpty()) {
            assertThat(metadata.has("headings")).isFalse();
        } else {
            assertThat(JSON.readValue(metadata.get("headings").asString(), List.class)).isEqualTo(chunk.getHeadings());
        }
    }

    /**
     * IDs that a new ingestion of the same document computes again, of at most 36 characters: a UUID of the file name
     * and the index of the chunk, which are in the metadata of each chunk.
     */
    private static void stableRecordIds(Exchange exchange) {
        List<String> ids = new ArrayList<>();
        for (Object metadata : exchange.getMessage().getHeader(PgVectorHeaders.METADATAS, List.class)) {
            JsonNode json = JSON.readTree((String) metadata);
            ids.add(recordId(json.get("filename").asString(), json.get("chunk_index").asInt()));
        }
        exchange.getMessage().setHeader(PgVectorHeaders.RECORD_IDS, ids);
    }

    private static String recordId(String filename, int chunkIndex) {
        return UUID.nameUUIDFromBytes((filename + "#" + chunkIndex).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /**
     * The vector of a text, which tells the texts apart: its length, a number from its characters, and 7.
     */
    private static float[] vectorOf(String text) {
        return new float[] { text.length(), text.hashCode() & 0x3ff, 7f };
    }

    /**
     * The stub of the embeddings API: the vector of each text, with its index, in the reverse order of the texts.
     */
    private static void embed(HttpExchange exchange) throws IOException {
        JsonNode request = JSON.readTree(exchange.getRequestBody().readAllBytes());
        List<String> texts = new ArrayList<>();
        JsonNode input = request.get("input");
        if (input.isArray()) {
            input.forEach(text -> texts.add(text.asString()));
        } else {
            texts.add(input.asString());
        }
        REQUESTS.add(texts);

        List<Map<String, Object>> data = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            float[] vector = vectorOf(texts.get(i));
            Map<String, Object> embedding = new LinkedHashMap<>();
            embedding.put("object", "embedding");
            embedding.put("index", i);
            embedding.put("embedding", List.of(vector[0], vector[1], vector[2]));
            data.add(embedding);
        }
        Collections.reverse(data);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("object", "list");
        response.put("data", data);
        response.put("model", "granite-embedding");
        response.put("usage", Map.of("prompt_tokens", texts.size(), "total_tokens", texts.size()));

        byte[] bytes = JSON.writeValueAsBytes(response);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
