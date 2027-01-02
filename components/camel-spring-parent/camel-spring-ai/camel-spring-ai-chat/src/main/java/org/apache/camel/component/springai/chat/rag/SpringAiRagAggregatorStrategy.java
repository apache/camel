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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;
import org.springframework.ai.document.Document;

import static org.apache.camel.component.springai.chat.SpringAiChatConstants.AUGMENTED_DATA;

/**
 * Aggregation strategy for Retrieval Augmented Generation (RAG) with Spring AI.
 * <p>
 * This strategy can be used with Camel's Content Enricher EIP to augment prompts with relevant context from external
 * data sources.
 * </p>
 * <p>
 * The elements of a collection, an array or an iterator are one document each, and any other body is one document. A
 * {@link Document} is used as it is, and everything else is converted to a String. What is null or blank adds nothing.
 * </p>
 * <p>
 * Usage example:
 *
 * <pre>
 * SpringAiRagAggregatorStrategy aggregatorStrategy = new SpringAiRagAggregatorStrategy();
 *
 * from("direct:chat")
 *         .enrich("direct:rag", aggregatorStrategy)
 *         .to("spring-ai-chat:test?chatOperation=CHAT_SINGLE_MESSAGE");
 *
 * from("direct:rag")
 *         .process(exchange -> {
 *             // Retrieve relevant documents
 *             List&lt;String&gt; documents = retrieveDocuments(exchange.getIn().getBody(String.class));
 *             exchange.getIn().setBody(documents);
 *         });
 * </pre>
 * </p>
 */
public class SpringAiRagAggregatorStrategy implements AggregationStrategy {

    @Override
    public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
        if (oldExchange == null) {
            return newExchange;
        }
        // pollEnrich gives no exchange when there was nothing to poll
        if (newExchange == null) {
            return oldExchange;
        }

        List<Document> newDocuments = new ArrayList<>();
        for (Object value : retrievedValues(newExchange)) {
            Document document = toDocument(newExchange, value);
            if (document != null) {
                newDocuments.add(document);
            }
        }
        if (newDocuments.isEmpty()) {
            return oldExchange;
        }

        // copy, as the list of the header can be immutable, or shared with another exchange
        List<Document> augmentedData = new ArrayList<>();
        List<Document> existing = oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
        if (existing != null) {
            augmentedData.addAll(existing);
        }
        augmentedData.addAll(newDocuments);

        oldExchange.getIn().setHeader(AUGMENTED_DATA, augmentedData);
        return oldExchange;
    }

    private static Collection<?> retrievedValues(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        if (body == null) {
            return List.of();
        }
        if (body instanceof Collection<?> collection) {
            return collection;
        }
        // a Path is an Iterable of its names, but it is one value: the file
        if (body instanceof Object[] || body instanceof Iterator || body instanceof Iterable && !(body instanceof Path)) {
            return exchange.getMessage().getBody(List.class);
        }
        return List.of(body);
    }

    private static Document toDocument(Exchange exchange, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Document document) {
            return document;
        }
        try {
            String text = exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, value);
            return text.isBlank() ? null : new Document(text);
        } catch (NoTypeConversionAvailableException e) {
            throw new RuntimeCamelException("Cannot use the retrieved data as text for the prompt", e);
        }
    }
}
