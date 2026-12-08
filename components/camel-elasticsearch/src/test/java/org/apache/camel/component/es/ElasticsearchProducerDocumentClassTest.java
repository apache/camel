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
package org.apache.camel.component.es;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The class to which the producer deserializes the documents it gets back: the documentClass option, or the document
 * class header when allowDocumentClassFromHeader is enabled.
 */
class ElasticsearchProducerDocumentClassTest {

    private static final String FOUND
            = "{\"_index\":\"idx\",\"_id\":\"1\",\"_version\":1,\"_seq_no\":0,\"_primary_term\":1,\"found\":true,"
              + "\"_source\":{\"name\":\"camel\"}}";
    private static final String HITS = "{\"took\":1,\"timed_out\":false,"
                                       + "\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0},"
                                       + "\"hits\":{\"total\":{\"value\":1,\"relation\":\"eq\"},\"hits\":[{\"_index\":\"idx\","
                                       + "\"_id\":\"1\",\"_score\":1.0,\"_source\":{\"name\":\"camel\"}}]}}";

    private HttpServer server;
    private CamelContext context;
    private ProducerTemplate template;
    private String uri;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        uri = "elasticsearch:test-cluster?indexName=idx&hostAddresses=127.0.0.1:" + server.getAddress().getPort();
        context = new DefaultCamelContext();
        context.start();
        template = context.createProducerTemplate();
    }

    @AfterEach
    void stop() {
        context.stop();
        server.stop(0);
    }

    @Test
    void documentClassHeaderIsIgnoredByDefault() {
        GetResponse<?> response = getById(uri, Document.class);

        assertInstanceOf(ObjectNode.class, response.source());
    }

    @Test
    void documentClassHeaderIsUsedWhenAllowed() {
        GetResponse<?> response = getById(uri + "&allowDocumentClassFromHeader=true", Document.class);

        assertEquals("camel", assertInstanceOf(Document.class, response.source()).getName());
    }

    @Test
    void documentClassHeaderWithAClassNameIsUsedWhenAllowed() {
        GetResponse<?> response = getById(uri + "&allowDocumentClassFromHeader=true", Document.class.getName());

        assertInstanceOf(Document.class, response.source());
    }

    @Test
    void documentClassOptionIsUsedWithoutHeader() {
        GetResponse<?> response = getById(uri + "&documentClass=" + Document.class.getName(), null);

        assertInstanceOf(Document.class, response.source());
    }

    @Test
    void documentClassOptionIsKeptWhenTheHeaderIsNotAllowed() {
        GetResponse<?> response = getById(uri + "&documentClass=" + Document.class.getName(), ObjectNode.class);

        assertInstanceOf(Document.class, response.source());
    }

    @Test
    void searchIgnoresTheDocumentClassHeaderByDefault() {
        HitsMetadata<?> hits = search(uri);

        assertInstanceOf(ObjectNode.class, hits.hits().get(0).source());
    }

    @Test
    void searchUsesTheDocumentClassHeaderWhenAllowed() {
        HitsMetadata<?> hits = search(uri + "&allowDocumentClassFromHeader=true");

        assertInstanceOf(Document.class, hits.hits().get(0).source());
    }

    private GetResponse<?> getById(String endpoint, Object documentClass) {
        return template.requestBodyAndHeader(endpoint + "&operation=GetById", "1",
                ElasticsearchConstants.PARAM_DOCUMENT_CLASS, documentClass, GetResponse.class);
    }

    private HitsMetadata<?> search(String endpoint) {
        SearchRequest.Builder request = new SearchRequest.Builder().index("idx").query(q -> q.matchAll(m -> m));
        return template.requestBodyAndHeader(endpoint + "&operation=Search", request,
                ElasticsearchConstants.PARAM_DOCUMENT_CLASS,
                Document.class, HitsMetadata.class);
    }

    private void answer(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        String path = exchange.getRequestURI().getPath();
        byte[] response = (path.endsWith("/_search") ? HITS : FOUND).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response);
        }
    }

    public static class Document {

        private String name;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
    }
}
