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
package org.apache.camel.component.aws2.bedrock.runtime;

import java.util.concurrent.CompletableFuture;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.SimpleRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelWithResponseStreamRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelWithResponseStreamResponseHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * invokeTextModel and invokeTextModelStreaming find the model family behind any prefix of an inference profile, and
 * send the id to AWS as it is (CAMEL-29136).
 */
@ExtendWith(MockitoExtension.class)
public class BedrockInferenceProfileTest {

    @Mock
    private BedrockRuntimeClient client;

    @Mock
    private BedrockRuntimeAsyncClient asyncClient;

    private CamelContext camelContext;
    private ProducerTemplate template;

    @BeforeEach
    public void setup() {
        SimpleRegistry registry = new SimpleRegistry();
        registry.bind("bedrockClient", client);
        registry.bind("bedrockAsyncClient", asyncClient);
        camelContext = new DefaultCamelContext(registry);
        camelContext.start();
        template = camelContext.createProducerTemplate();
    }

    @AfterEach
    public void teardown() {
        template.stop();
        camelContext.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "us.", "global.", "jp.", "mars." })
    public void invokeTextModel(String prefix) {
        String modelId = prefix + "meta.llama9-1b-instruct-v1:0";
        mockAnswer();

        Exchange exchange = send("invokeTextModel", modelId);

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody()).isEqualTo("hello");
        ArgumentCaptor<InvokeModelRequest> request = ArgumentCaptor.forClass(InvokeModelRequest.class);
        verify(client).invokeModel(request.capture());
        assertThat(request.getValue().modelId()).isEqualTo(modelId);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "us.", "global.", "jp.", "mars." })
    public void invokeTextModelStreaming(String prefix) {
        String modelId = prefix + "anthropic.claude-sonnet-9";
        when(asyncClient.invokeModelWithResponseStream(any(InvokeModelWithResponseStreamRequest.class),
                any(InvokeModelWithResponseStreamResponseHandler.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        Exchange exchange = send("invokeTextModelStreaming", modelId);

        assertThat(exchange.getException()).isNull();
        ArgumentCaptor<InvokeModelWithResponseStreamRequest> request
                = ArgumentCaptor.forClass(InvokeModelWithResponseStreamRequest.class);
        verify(asyncClient).invokeModelWithResponseStream(request.capture(),
                any(InvokeModelWithResponseStreamResponseHandler.class));
        assertThat(request.getValue().modelId()).isEqualTo(modelId);
    }

    @Test
    public void unknownVendorFails() {
        mockAnswer();

        assertThat(send("invokeTextModel", "acme.model-v1:0").getException())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unexpected model: acme.model-v1:0");
    }

    @Test
    public void unknownVendorFailsStreaming() {
        assertThat(send("invokeTextModelStreaming", "acme.model-v1:0").getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unsupported model for streaming: acme.model-v1:0");
        verifyNoInteractions(asyncClient);
    }

    private void mockAnswer() {
        when(client.invokeModel(any(InvokeModelRequest.class)))
                .thenReturn(InvokeModelResponse.builder()
                        .body(SdkBytes.fromUtf8String("{\"generation\":\"hello\"}")).build());
    }

    private Exchange send(String operation, String modelId) {
        return template.send(
                "aws-bedrock://label?bedrockRuntimeClient=#bedrockClient&bedrockRuntimeAsyncClient=#bedrockAsyncClient"
                             + "&operation=" + operation + "&modelId=" + modelId
                             + "&region=us-east-1&accessKey=unused&secretKey=unused",
                ex -> {
                    ex.getMessage().setHeader(BedrockConstants.MODEL_CONTENT_TYPE, "application/json");
                    ex.getMessage().setHeader(BedrockConstants.MODEL_ACCEPT_CONTENT_TYPE, "application/json");
                    ex.getMessage().setBody("{}");
                });
    }
}
