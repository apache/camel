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
package org.apache.camel.component.langchain4j.chat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.DefaultContent;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import org.apache.camel.Exchange;
import org.apache.camel.component.langchain4j.chat.rag.LangChain4jRagAggregatorStrategy;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.camel.component.langchain4j.chat.LangChain4jChatHeaders.AUGMENTED_DATA;

public class LangChain4jRagAggregatorTest {

    private LangChain4jRagAggregatorStrategy aggregator;
    private Exchange oldExchange;
    private Exchange newExchange;

    @BeforeEach
    void setUp() {
        aggregator = new LangChain4jRagAggregatorStrategy();
        oldExchange = new DefaultExchange(new DefaultCamelContext());
        newExchange = new DefaultExchange(new DefaultCamelContext());
    }

    @Test
    void testAggregateWithNoNewData() {
        Exchange result = aggregator.aggregate(oldExchange, newExchange);
        Assertions.assertEquals(oldExchange, result);
    }

    @Test
    void testAggregateWithNewData() {

        // setting a prompt in the old Exchange
        oldExchange.getIn().setBody("Prompt Test");

        // setting augmented data in the new Exchange
        List<String> newData = List.of("data1", "data2");
        newExchange.getIn().setBody(newData);

        Exchange result = aggregator.aggregate(oldExchange, newExchange);

        List<Content> contents = result.getIn().getHeader(AUGMENTED_DATA, List.class);
        String prompt = result.getIn().getBody(String.class);

        Assertions.assertNotNull(prompt, "The body should contain the old body");
        Assertions.assertEquals("Prompt Test", prompt);

        Assertions.assertNotNull(contents, "The old exchange should contain now the enriched data in type of List of Content");
        Assertions.assertEquals(2, contents.size());

        Assertions.assertTrue(newData.contains(contents.get(0).textSegment().text()),
                "The first content item should match one of the new data entries.");
        Assertions.assertTrue(newData.contains(contents.get(1).textSegment().text()),
                "The second content item should match one of the new data entries.");
    }

    @Test
    void testAggregateWithExistingAndNewData() {

        // setting a prompt in the old Exchange
        oldExchange.getIn().setBody("Prompt Test");

        // setting a content in the old exchange
        Content oldContent = new DefaultContent("Old data");
        List<Content> contents = new ArrayList<>();
        contents.add(oldContent);
        oldExchange.getIn().setHeader(AUGMENTED_DATA, contents);

        // setting augmented data in the new Exchange
        List<String> newData = List.of("data1", "data2");
        newExchange.getIn().setBody(newData);

        Exchange result = aggregator.aggregate(oldExchange, newExchange);

        contents = result.getIn().getHeader(AUGMENTED_DATA, List.class);
        String prompt = result.getIn().getBody(String.class);

        Assertions.assertNotNull(prompt, "The body should contain the old body");
        Assertions.assertEquals("Prompt Test", prompt);

        Assertions.assertNotNull(contents, "The old exchange should contain now the enriched data in type of List of Content");
        Assertions.assertEquals(3, contents.size());

        Assertions.assertEquals("Old data", contents.get(0).textSegment().text(),
                "The first content item should match the old content");
        Assertions.assertTrue(newData.contains(contents.get(1).textSegment().text()),
                "The second content item should match one of the new data entries.");
        Assertions.assertTrue(newData.contains(contents.get(2).textSegment().text()),
                "The third content item should match one of the new data entries.");
    }

    @Test
    void testOldExchangeIsNull() {
        newExchange.getMessage().setHeader(AUGMENTED_DATA, "Additional data");
        Exchange result = aggregator.aggregate(null, newExchange);
        Assertions.assertEquals(newExchange, result);
    }

    @Test
    void testAggregateWithOneText() {
        Assertions.assertEquals(List.of("The warranty is 7 years"), aggregateTexts("The warranty is 7 years"));
    }

    @Test
    void testAggregateWithOneTextAsBytesOrStream() {
        byte[] bytes = "The warranty is 7 years".getBytes(StandardCharsets.UTF_8);
        Assertions.assertEquals(List.of("The warranty is 7 years"), aggregateTexts(bytes));
        Assertions.assertEquals(List.of("The warranty is 7 years"), aggregateTexts(new ByteArrayInputStream(bytes)));
    }

    @Test
    void testAggregateWithRows() {
        Map<String, Object> row1 = new LinkedHashMap<>();
        row1.put("product", "Camel");
        row1.put("years", 7);

        Assertions.assertEquals(List.of("{product=Camel, years=7}", "{years=2}"),
                aggregateTexts(List.of(row1, Map.of("years", 2))));
        // one row, such as with outputType=SelectOne, is one content
        Assertions.assertEquals(List.of("{product=Camel, years=7}"), aggregateTexts(row1));
    }

    @Test
    void testAggregateWithOtherCollections() {
        Assertions.assertEquals(List.of("data1", "data2"), aggregateTexts(new String[] { "data1", "data2" }));
        Assertions.assertEquals(List.of("data1", "data2"), aggregateTexts(List.of("data1", "data2").iterator()));
        Assertions.assertEquals(List.of("data1", "data2"),
                aggregateTexts(new LinkedHashSet<>(List.of("data1", "data2"))));
        Iterable<String> texts = () -> List.of("data1", "data2").iterator();
        Assertions.assertEquals(List.of("data1", "data2"), aggregateTexts(texts));
    }

    @Test
    void testAggregateWithFile(@TempDir Path dir) throws IOException {
        // a Path is an Iterable, but it is one value: the content of the file
        Path file = Files.writeString(dir.resolve("warranty.txt"), "The warranty is 7 years");
        Assertions.assertEquals(List.of("The warranty is 7 years"), aggregateTexts(file));
    }

    @Test
    void testAggregateKeepsContentAndTextSegment() {
        Content content = new DefaultContent("content");
        TextSegment segment = TextSegment.from("segment", Metadata.from("file", "a.pdf"));
        TextSegment found = TextSegment.from("found", Metadata.from("file", "b.pdf"));
        newExchange.getIn().setBody(
                List.of(content, segment, new EmbeddingMatch<>(0.9, "1", Embedding.from(new float[] { 1f }), found)));

        aggregator.aggregate(oldExchange, newExchange);

        List<Content> contents = oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
        Assertions.assertEquals(3, contents.size());
        Assertions.assertSame(content, contents.get(0));
        Assertions.assertSame(segment, contents.get(1).textSegment());
        Assertions.assertSame(found, contents.get(2).textSegment());
    }

    @Test
    void testAggregateIgnoresEmptyData() {
        Assertions.assertNull(aggregateTexts(" "));
        Assertions.assertNull(aggregateTexts(List.of()));
        Assertions.assertEquals(List.of("data1"), aggregateTexts(Arrays.asList(null, "", "data1")));
    }

    @Test
    void testAggregateDoesNotChangeTheListOfTheHeader() {
        List<Content> existing = List.of(new DefaultContent("Old data"));
        oldExchange.getIn().setHeader(AUGMENTED_DATA, existing);
        newExchange.getIn().setBody("data1");
        aggregator.aggregate(oldExchange, newExchange);
        newExchange.getIn().setBody(List.of("data2"));
        aggregator.aggregate(oldExchange, newExchange);

        List<Content> contents = oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
        Assertions.assertEquals(List.of("Old data", "data1", "data2"),
                contents.stream().map(c -> c.textSegment().text()).toList());
        Assertions.assertEquals(1, existing.size());
    }

    @Test
    void testNewExchangeIsNull() {
        Assertions.assertSame(oldExchange, aggregator.aggregate(oldExchange, null));
        Assertions.assertNull(oldExchange.getIn().getHeader(AUGMENTED_DATA));
    }

    private List<String> aggregateTexts(Object body) {
        oldExchange.getIn().removeHeader(AUGMENTED_DATA);
        newExchange.getIn().setBody(body);
        aggregator.aggregate(oldExchange, newExchange);
        List<Content> contents = oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
        return contents == null ? null : contents.stream().map(c -> c.textSegment().text()).toList();
    }
}
