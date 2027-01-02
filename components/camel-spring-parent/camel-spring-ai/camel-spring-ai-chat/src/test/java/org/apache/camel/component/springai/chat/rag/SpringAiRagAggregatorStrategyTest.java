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
package org.apache.camel.component.springai.chat.rag;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;

import static org.apache.camel.component.springai.chat.SpringAiChatConstants.AUGMENTED_DATA;
import static org.assertj.core.api.Assertions.assertThat;

class SpringAiRagAggregatorStrategyTest {

    private final SpringAiRagAggregatorStrategy strategy = new SpringAiRagAggregatorStrategy();
    private CamelContext context;
    private Exchange oldExchange;
    private Exchange newExchange;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        oldExchange = new DefaultExchange(context);
        oldExchange.getIn().setBody("How long is the warranty?");
        newExchange = new DefaultExchange(context);
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void oneText() {
        assertThat(aggregate("The warranty is 7 years")).containsExactly("The warranty is 7 years");
        assertThat(oldExchange.getIn().getBody()).isEqualTo("How long is the warranty?");
    }

    @Test
    void oneTextAsBytesOrStream() {
        byte[] bytes = "The warranty is 7 years".getBytes(StandardCharsets.UTF_8);
        assertThat(aggregate(bytes)).containsExactly("The warranty is 7 years");
        assertThat(aggregate(new ByteArrayInputStream(bytes))).containsExactly("The warranty is 7 years");
    }

    @Test
    void file(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("warranty.txt"), "The warranty is 7 years");
        assertThat(aggregate(file)).containsExactly("The warranty is 7 years");
    }

    @Test
    void rows() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("product", "Camel");
        row.put("years", 7);

        assertThat(aggregate(List.of(row, Map.of("years", 2)))).containsExactly("{product=Camel, years=7}", "{years=2}");
        // one row, such as with outputType=SelectOne, is one document
        assertThat(aggregate(row)).containsExactly("{product=Camel, years=7}");
    }

    @Test
    void otherCollections() {
        List<String> texts = List.of("data1", "data2");
        Iterable<String> iterable = texts::iterator;

        assertThat(aggregate(texts)).isEqualTo(texts);
        assertThat(aggregate(texts.toArray(new String[0]))).isEqualTo(texts);
        assertThat(aggregate(texts.iterator())).isEqualTo(texts);
        assertThat(aggregate(iterable)).isEqualTo(texts);
        assertThat(aggregate(new LinkedHashSet<>(texts))).isEqualTo(texts);
    }

    @Test
    void documentIsUsedAsItIs() {
        Document one = new Document("one", Map.of("file", "a.pdf"));
        Document two = new Document("two");

        aggregate(one);
        assertThat(documents()).singleElement().isSameAs(one);
        aggregate(List.of(one, two));
        assertThat(documents()).satisfiesExactly(d -> assertThat(d).isSameAs(one), d -> assertThat(d).isSameAs(two));
    }

    @Test
    void emptyDataIsIgnored() {
        assertThat(aggregate(null)).isNull();
        assertThat(aggregate(" ")).isNull();
        assertThat(aggregate(List.of())).isNull();
        assertThat(aggregate(Arrays.asList(null, "", "data1"))).containsExactly("data1");
    }

    @Test
    void listOfTheHeaderIsNotChanged() {
        List<Document> existing = List.of(new Document("old data"));
        oldExchange.getIn().setHeader(AUGMENTED_DATA, existing);
        newExchange.getIn().setBody("data1");
        strategy.aggregate(oldExchange, newExchange);
        newExchange.getIn().setBody(List.of("data2"));
        strategy.aggregate(oldExchange, newExchange);

        assertThat(documents()).extracting(Document::getText).containsExactly("old data", "data1", "data2");
        assertThat(existing).hasSize(1);
    }

    @Test
    void noExchange() {
        assertThat(strategy.aggregate(null, newExchange)).isSameAs(newExchange);
        assertThat(strategy.aggregate(oldExchange, null)).isSameAs(oldExchange);
        assertThat(documents()).isNull();
    }

    private List<String> aggregate(Object body) {
        oldExchange.getIn().removeHeader(AUGMENTED_DATA);
        newExchange.getIn().setBody(body);
        assertThat(strategy.aggregate(oldExchange, newExchange)).isSameAs(oldExchange);
        List<Document> documents = documents();
        return documents == null ? null : documents.stream().map(Document::getText).toList();
    }

    @SuppressWarnings("unchecked")
    private List<Document> documents() {
        return oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
    }
}
