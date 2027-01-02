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
package org.apache.camel.component.langchain4j.chat.rag;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.DefaultContent;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.RuntimeCamelException;

import static org.apache.camel.component.langchain4j.chat.LangChain4jChatHeaders.AUGMENTED_DATA;

/**
 * Adds what the enrich EIP retrieves to the contents that langchain4j-chat appends to the prompt (RAG).
 * <p>
 * The elements of a collection, an array or an iterator are one content each, and any other body is one content. A
 * {@link Content}, a {@link TextSegment} and the text of an {@link EmbeddingMatch} are used as they are, and everything
 * else is converted to a String. What is null or blank adds nothing.
 */
public class LangChain4jRagAggregatorStrategy implements AggregationStrategy {
    @Override
    public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
        // In theory old exchange shouldn't be null
        if (oldExchange == null) {
            return newExchange;
        }
        // pollEnrich gives no exchange when there was nothing to poll
        if (newExchange == null) {
            return oldExchange;
        }

        List<Content> newContents = new ArrayList<>();
        for (Object value : retrievedValues(newExchange)) {
            Content content = toContent(newExchange, value);
            if (content != null) {
                newContents.add(content);
            }
        }
        if (newContents.isEmpty()) {
            return oldExchange;
        }

        // copy, as the list of the header can be immutable, or shared with another exchange
        List<Content> augmentedData = new ArrayList<>();
        List<Content> existing = oldExchange.getIn().getHeader(AUGMENTED_DATA, List.class);
        if (existing != null) {
            augmentedData.addAll(existing);
        }
        augmentedData.addAll(newContents);

        // add the retrieved data in the header, langchain4j-chat will know it has to add inside the body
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
        if (body instanceof Object[] || body instanceof Iterator) {
            return exchange.getMessage().getBody(List.class);
        }
        if (body instanceof Iterable<?> iterable) {
            // many objects that are one value are iterable too, such as the tree of a JSON object
            List<Object> values = new ArrayList<>();
            iterable.forEach(values::add);
            if (values.stream().allMatch(String.class::isInstance)) {
                return values;
            }
        }
        return List.of(body);
    }

    private static Content toContent(Exchange exchange, Object value) {
        if (value instanceof EmbeddingMatch<?> match) {
            value = match.embedded();
        }
        if (value == null) {
            return null;
        }
        if (value instanceof Content content) {
            return content;
        }
        if (value instanceof TextSegment segment) {
            return new DefaultContent(segment);
        }
        try {
            String text = exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, value);
            return text.isBlank() ? null : new DefaultContent(text);
        } catch (NoTypeConversionAvailableException e) {
            throw new RuntimeCamelException("Cannot use the retrieved data as text for the prompt", e);
        }
    }
}
