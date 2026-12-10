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
package org.apache.camel.component.openai;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.TypeConversionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.TypeConverterSupport;
import org.apache.camel.test.infra.openai.mock.OpenAIMock;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the embeddings operation sends for a body, or an element of a List body, that is not a String (CAMEL-28226).
 */
class OpenAIEmbeddingsBodyTest extends CamelTestSupport {

    private static final UUID ID = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    @RegisterExtension
    public OpenAIMock openAIMock = new OpenAIMock().builder()
            .whenEmbedding("Hello world").replyWithEmbedding(4).end()
            .whenEmbedding("Goodbye world").replyWithEmbedding(4).end()
            .whenEmbedding("Revenue grew 12%").replyWithEmbedding(4).end()
            .whenEmbedding("Costs fell").replyWithEmbedding(4).end()
            .whenEmbedding("Camel 4.25 released").replyWithEmbedding(4).end()
            .whenEmbedding("chars").replyWithEmbedding(4).end()
            .whenEmbedding("42").replyWithEmbedding(4).end()
            .whenEmbedding(ID.toString()).replyWithEmbedding(4).end()
            .whenEmbedding("{text=Revenue grew 12%}").replyWithEmbedding(4)
            .build();

    @TempDir
    Path dir;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getTypeConverterRegistry().addTypeConverter(String.class, Headline.class, new TypeConverterSupport() {
            @Override
            public <T> T convertTo(Class<T> type, Exchange exchange, Object value) throws TypeConversionException {
                return type.cast(((Headline) value).text());
            }
        });
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String uri = "openai:embeddings?embeddingModel=text-embedding-3-small&apiKey=dummy&baseUrl="
                             + openAIMock.getBaseUrl() + "/v1";
                from("direct:embedding").to(uri);
                from("direct:convert").convertBodyTo(String.class).to(uri);
            }
        };
    }

    @Test
    void listOfMapsFails() {
        Exchange exchange = template.send("direct:embedding", e -> e.getIn().setBody(
                List.of(Map.of("text", "Revenue grew 12%"), Map.of("text", "Costs fell"))));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("the element at index 0 of the List body is java.util.")
                .hasMessageContaining("Camel reads this value only as its toString()")
                .hasMessageContaining("make the List body a List of the texts to embed");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void listOfPojosFails() {
        Exchange exchange = template.send("direct:embedding", e -> e.getIn().setBody(
                List.of(new Chunk("Revenue grew 12%"), new Chunk("Costs fell"))));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("the element at index 0 of the List body is " + Chunk.class.getName())
                .hasMessageContaining("Camel reads this value only as its toString()");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void listWithMapAfterTextFailsAtItsIndex() {
        Exchange exchange = template.send("direct:embedding", e -> e.getIn().setBody(
                List.of("Hello world", Map.of("text", "Costs fell"))));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("the element at index 1 of the List body is java.util.");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void mapBodyFails() {
        Exchange exchange = template.send("direct:embedding",
                e -> e.getIn().setBody(Map.of("text", "Revenue grew 12%")));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("Camel reads this value only as its toString()")
                .hasMessageContaining("marshal it first")
                .hasMessageContaining("convertBodyTo(String.class)");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void pojoBodyFails() {
        Exchange exchange = template.send("direct:embedding",
                e -> e.getIn().setBody(new Chunk("Revenue grew 12%")));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("Camel reads this value only as its toString()");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void setBodyIsNotABatchAndFails() {
        Exchange exchange = template.send("direct:embedding",
                e -> e.getIn().setBody(new LinkedHashSet<>(List.of("Hello world", "Goodbye world"))));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("Camel reads this value only as its toString()");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void arrayOfTextsIsNotABatchAndFails() {
        Exchange exchange = template.send("direct:embedding",
                e -> e.getIn().setBody(new String[] { "Hello world", "Goodbye world" }));

        assertThat(exchange.getException())
                .isInstanceOf(InvalidPayloadException.class)
                .hasMessageContaining("Camel reads this value only as its toString()");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void nullElementFailsWithItsIndex() {
        Exchange exchange = template.send("direct:embedding",
                e -> e.getIn().setBody(Arrays.asList("Hello world", null)));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Element 1 of the List body must be text, but was: null");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void elementsThatCamelConvertsToTextAreSentAsTheirText() throws IOException {
        File file = Files.writeString(dir.resolve("costs.txt"), "Costs fell", StandardCharsets.UTF_8).toFile();
        List<Object> body = List.of(
                "Hello world",
                "Goodbye world".getBytes(StandardCharsets.UTF_8),
                new ByteArrayInputStream("Revenue grew 12%".getBytes(StandardCharsets.UTF_8)),
                file,
                "chars".toCharArray());

        Exchange exchange = template.request("direct:embedding", e -> e.getIn().setBody(body));

        assertThat(exchange.getException()).isNull();
        List<String> texts = List.of("Hello world", "Goodbye world", "Revenue grew 12%", "Costs fell", "chars");
        assertThat(sentInputs()).isEqualTo(texts);
        assertThat(exchange.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo(texts);
        assertThat(exchange.getMessage().getHeader(OpenAIConstants.EMBEDDING_COUNT)).isEqualTo(5);
    }

    @Test
    void valuesWhoseTextIsTheirToStringAreSentAsText() {
        Exchange exchange = template.request("direct:embedding", e -> e.getIn().setBody(List.of(42, ID)));

        assertThat(exchange.getException()).isNull();
        assertThat(sentInputs()).containsExactly("42", ID.toString());
    }

    @Test
    void typeWithItsOwnConverterToStringIsSentAsThatText() {
        Exchange single = template.request("direct:embedding",
                e -> e.getIn().setBody(new Headline("Camel 4.25 released")));

        assertThat(single.getException()).isNull();
        assertThat(sentInputs()).containsExactly("Camel 4.25 released");
        assertThat(single.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo("Camel 4.25 released");

        Exchange batch = template.request("direct:embedding",
                e -> e.getIn().setBody(List.of(new Headline("Camel 4.25 released"), "Hello world")));

        assertThat(batch.getException()).isNull();
        assertThat(sentInputs()).containsExactly("Camel 4.25 released", "Hello world");
    }

    @Test
    void fileBodyIsSentAsItsContent() throws IOException {
        File file = Files.writeString(dir.resolve("revenue.txt"), "Revenue grew 12%", StandardCharsets.UTF_8).toFile();

        Exchange exchange = template.request("direct:embedding", e -> e.getIn().setBody(file));

        assertThat(exchange.getException()).isNull();
        assertThat(sentInputs()).containsExactly("Revenue grew 12%");
        assertThat(exchange.getMessage().getHeader(OpenAIConstants.ORIGINAL_TEXT)).isEqualTo("Revenue grew 12%");
    }

    @Test
    void convertBodyToStringSendsTheToStringOfAMap() {
        // the way out that the message of a Map body names, when its toString() is the text to embed
        Exchange exchange = template.request("direct:convert",
                e -> e.getIn().setBody(Map.of("text", "Revenue grew 12%")));

        assertThat(exchange.getException()).isNull();
        assertThat(sentInputs()).containsExactly("{text=Revenue grew 12%}");
    }

    /**
     * The input of the last request to the mock: a single text, or the texts of an array.
     */
    private List<String> sentInputs() {
        JsonNode input = openAIMock.getLastRequest().bodyAsJson().path("input");
        List<String> texts = new ArrayList<>();
        if (input.isArray()) {
            input.forEach(node -> texts.add(node.asString()));
        } else {
            texts.add(input.asString());
        }
        return texts;
    }

    /** A POJO without a text form: its toString() is the one of Object. */
    public static final class Chunk {
        private final String text;

        public Chunk(String text) {
            this.text = text;
        }

        public String getText() {
            return text;
        }
    }

    /** A type with its own type converter to String. */
    public record Headline(String text) {
    }
}
