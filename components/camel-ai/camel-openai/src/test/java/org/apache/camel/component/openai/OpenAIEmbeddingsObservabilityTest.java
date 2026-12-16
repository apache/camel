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

import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.observability.GenAiAttributes;
import org.apache.camel.component.ai.observability.GenAiObservabilityProperties;
import org.apache.camel.test.infra.openai.mock.OpenAIMock;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAIEmbeddingsObservabilityTest extends CamelTestSupport {

    private static final String INPUT = "What is Apache Camel?";
    private static final String SECOND = "An integration framework";
    private static final String THIRD = "Routes and components";
    // a vector of another size than the others
    private static final String SMALLER = "A text with a smaller vector";
    // no expectation of the mock: a request with this text fails with HTTP 500
    private static final String UNKNOWN = "A text the mock does not know";

    @RegisterExtension
    static OpenAIMock openAIMock = new OpenAIMock().builder()
            .whenEmbedding(INPUT)
            .replyWithEmbedding(new float[] { 0.1f, 0.2f, 0.3f, 0.4f })
            .end()
            .whenEmbedding(SECOND)
            .replyWithEmbedding(4)
            .end()
            .whenEmbedding(THIRD)
            .replyWithEmbedding(4)
            .end()
            .whenEmbedding(SMALLER)
            .replyWithEmbedding(3)
            .end()
            .build();

    @Override
    protected CamelContext createCamelContext() throws Exception {
        return OpenAIObservabilityTestSupport.registerRecordingTracer(super.createCamelContext());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:embedding")
                        .to("openai:embeddings?embeddingModel=text-embedding-ada-002&apiKey=dummy&baseUrl="
                            + openAIMock.getBaseUrl() + "/v1");

                from("direct:embedding-split")
                        .to("openai:embeddings?embeddingModel=text-embedding-ada-002&apiKey=dummy&maxRetries=0"
                            + "&maxEmbeddingInputsPerRequest=2&baseUrl=" + openAIMock.getBaseUrl() + "/v1");
            }
        };
    }

    @Test
    void shouldEmitGenAiSpanFromEmbeddingsProducer() {
        Exchange result = template.request("direct:embedding", e -> e.getIn().setBody(INPUT));

        @SuppressWarnings("unchecked")
        List<Float> embedding = result.getMessage().getBody(List.class);
        assertThat(embedding).hasSize(4);

        OpenAIObservabilityTestSupport.RecordingTracer tracer
                = OpenAIObservabilityTestSupport.tracer(context);
        assertThat(tracer.genAiSpans()).hasSize(1);
        Map<String, String> tags = tracer.genAiSpans().get(0).tags();
        assertThat(tags.get(GenAiAttributes.OPERATION_NAME)).isEqualTo("embeddings");
        assertThat(tags.get(GenAiAttributes.SYSTEM)).isEqualTo("openai");
        assertThat(tags.get(GenAiAttributes.REQUEST_MODEL)).isEqualTo("text-embedding-ada-002");
        assertThat(tags.get(GenAiAttributes.CAMEL_COMPONENT)).isEqualTo("openai");
        assertThat(tags.get(GenAiAttributes.INPUT_TOKENS)).isEqualTo(Integer.toString(INPUT.length()));
    }

    @Test
    void shouldEmitOneGenAiSpanPerRequestWithItsTokens() {
        // CAMEL-28416: maxEmbeddingInputsPerRequest=2 sends the 3 texts in 2 requests
        Exchange result = template.request("direct:embedding-split", e -> e.getIn().setBody(List.of(INPUT, SECOND, THIRD)));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(List.class)).hasSize(3);
        List<OpenAIObservabilityTestSupport.RecordingSpan> spans = OpenAIObservabilityTestSupport.tracer(context).genAiSpans();
        assertThat(spans).hasSize(2);
        // the mock counts one token per character
        assertThat(spans).extracting(span -> span.tags().get(GenAiAttributes.INPUT_TOKENS)).containsExactly(
                Integer.toString(INPUT.length() + SECOND.length()), Integer.toString(THIRD.length()));
        assertThat(spans).allSatisfy(span -> {
            assertThat(span.tags().get(GenAiAttributes.OPERATION_NAME)).isEqualTo("embeddings");
            assertThat(span.tags().get(GenAiAttributes.REQUEST_MODEL)).isEqualTo("text-embedding-ada-002");
            assertThat(span.tags()).doesNotContainKey(GenAiAttributes.ERROR_TYPE);
        });
        // the token headers are the totals of the two requests
        assertThat(result.getMessage().getHeader(OpenAIConstants.PROMPT_TOKENS))
                .isEqualTo((long) (INPUT.length() + SECOND.length() + THIRD.length()));
    }

    @Test
    void shouldRecordTheErrorOnTheSpanOfTheFailedRequest() {
        Exchange result = template.request("direct:embedding-split",
                e -> e.getIn().setBody(List.of(INPUT, SECOND, UNKNOWN)));

        assertThat(result.getException()).isNotNull();
        List<OpenAIObservabilityTestSupport.RecordingSpan> spans = OpenAIObservabilityTestSupport.tracer(context).genAiSpans();
        assertThat(spans).hasSize(2);
        assertThat(spans.get(0).tags()).doesNotContainKey(GenAiAttributes.ERROR_TYPE)
                .containsEntry(GenAiAttributes.INPUT_TOKENS, Integer.toString(INPUT.length() + SECOND.length()));
        assertThat(spans.get(1).tags()).containsEntry(GenAiAttributes.ERROR_TYPE, "InternalServerException")
                .doesNotContainKey(GenAiAttributes.INPUT_TOKENS);
    }

    @Test
    void shouldRecordTheTokensAndTheErrorOfAResponseThatIsRefused() {
        // the response of the second request is billed, but its vector has another size than those of the first
        Exchange result = template.request("direct:embedding-split",
                e -> e.getIn().setBody(List.of(INPUT, SECOND, SMALLER)));

        assertThat(result.getException()).isInstanceOf(IllegalStateException.class);
        List<OpenAIObservabilityTestSupport.RecordingSpan> spans = OpenAIObservabilityTestSupport.tracer(context).genAiSpans();
        assertThat(spans).hasSize(2);
        assertThat(spans.get(1).tags()).containsEntry(GenAiAttributes.ERROR_TYPE, "IllegalStateException")
                .containsEntry(GenAiAttributes.INPUT_TOKENS, Integer.toString(SMALLER.length()));
    }

    @Test
    void shouldNotEmitSpansForSeveralRequestsWhenObservabilityDisabled() {
        Properties properties = new Properties();
        properties.setProperty(GenAiObservabilityProperties.ENABLED, "false");
        context.getPropertiesComponent().setOverrideProperties(properties);

        Exchange result = template.request("direct:embedding-split", e -> e.getIn().setBody(List.of(INPUT, SECOND, THIRD)));

        assertThat(result.getException()).isNull();
        assertThat(OpenAIObservabilityTestSupport.tracer(context).genAiSpans()).isEmpty();
    }

    @Test
    void shouldNotEmitSpanWhenObservabilityDisabled() throws Exception {
        Properties properties = new Properties();
        properties.setProperty(GenAiObservabilityProperties.ENABLED, "false");
        context.getPropertiesComponent().setOverrideProperties(properties);

        template.sendBody("direct:embedding", INPUT);

        assertThat(OpenAIObservabilityTestSupport.tracer(context).genAiSpans()).isEmpty();
    }
}
