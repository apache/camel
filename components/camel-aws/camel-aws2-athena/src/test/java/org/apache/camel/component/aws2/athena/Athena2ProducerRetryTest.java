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
package org.apache.camel.component.aws2.athena;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.camel.EndpointInject;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.athena.AthenaClient;
import software.amazon.awssdk.services.athena.model.GetQueryExecutionRequest;
import software.amazon.awssdk.services.athena.model.GetQueryExecutionResponse;
import software.amazon.awssdk.services.athena.model.QueryExecution;
import software.amazon.awssdk.services.athena.model.QueryExecutionState;
import software.amazon.awssdk.services.athena.model.QueryExecutionStatus;
import software.amazon.awssdk.services.athena.model.StartQueryExecutionRequest;
import software.amazon.awssdk.services.athena.model.StartQueryExecutionResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Test for CAMEL-27945: clientRequestToken should be unique per retry attempt
 */
public class Athena2ProducerRetryTest extends CamelTestSupport {

    @EndpointInject("mock:result")
    private MockEndpoint mockResult;

    private final List<String> capturedClientRequestTokens = new ArrayList<>();
    private final List<StartQueryExecutionRequest> capturedStartRequests = new ArrayList<>();
    private int queryExecutionCallCount = 0;

    @Test
    public void testClientRequestTokenIsUniquePerRetryAttempt() throws Exception {
        mockResult.expectedMessageCount(1);

        template.sendBodyAndHeader(
                "direct:start-with-retry",
                "SELECT * FROM table",
                Athena2Constants.CLIENT_REQUEST_TOKEN,
                "my-token");

        mockResult.assertIsSatisfied();

        // Verify that we captured multiple tokens (original + retries)
        // First attempt sends the token unchanged; retries use a UUID derived from token + attempt number
        assertThat(capturedClientRequestTokens).hasSize(3);
        assertThat(capturedClientRequestTokens.get(0)).isEqualTo("my-token");
        assertThat(capturedClientRequestTokens.get(1))
                .isEqualTo(UUID.nameUUIDFromBytes("my-token#1".getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(capturedClientRequestTokens.get(2))
                .isEqualTo(UUID.nameUUIDFromBytes("my-token#2".getBytes(StandardCharsets.UTF_8)).toString());
    }

    @Test
    public void testNoClientRequestTokenWhenNotProvided() throws Exception {
        mockResult.expectedMessageCount(1);

        template.sendBody("direct:start-no-token", "SELECT * FROM table");

        mockResult.assertIsSatisfied();

        // No tokens should be captured since none was provided
        assertThat(capturedClientRequestTokens).isEmpty();
    }

    @Test
    public void testOutputLocationIsOptional() throws Exception {
        mockResult.expectedMessageCount(1);

        // Send query without output location - should not fail
        template.sendBody("direct:start-no-output-location", "SELECT * FROM table");

        mockResult.assertIsSatisfied();

        // No output location means no resultConfiguration should be set on the request
        assertThat(capturedStartRequests).hasSize(1);
        assertThat(capturedStartRequests.get(0).resultConfiguration()).isNull();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                AthenaClient athenaClient = createMockAthenaClient();

                from("direct:start-with-retry")
                        .to("aws2-athena://test?amazonAthenaClient=#athenaClient"
                            + "&maxAttempts=3"
                            + "&retry=always"
                            + "&waitTimeout=10000"
                            + "&delay=1"
                            + "&initialDelay=1"
                            + "&outputLocation=s3://bucket/path"
                            + "&useMessageBodyForSql=true")
                        .to("mock:result");

                from("direct:start-no-token")
                        .to("aws2-athena://test?amazonAthenaClient=#athenaClient"
                            + "&maxAttempts=3"
                            + "&retry=always"
                            + "&waitTimeout=10000"
                            + "&delay=1"
                            + "&initialDelay=1"
                            + "&outputLocation=s3://bucket/path"
                            + "&useMessageBodyForSql=true")
                        .to("mock:result");

                from("direct:start-no-output-location")
                        .to("aws2-athena://test?amazonAthenaClient=#athenaClient"
                            + "&maxAttempts=1"
                            + "&waitTimeout=10000"
                            + "&delay=1"
                            + "&initialDelay=1"
                            + "&useMessageBodyForSql=true")
                        .to("mock:result");

                getContext().getRegistry().bind("athenaClient", athenaClient);
            }
        };
    }

    private AthenaClient createMockAthenaClient() {
        AthenaClient athenaClient = mock(AthenaClient.class);

        // Mock startQueryExecution to capture the clientRequestToken and request
        when(athenaClient.startQueryExecution(any(StartQueryExecutionRequest.class)))
                .thenAnswer(invocation -> {
                    StartQueryExecutionRequest request = invocation.getArgument(0);
                    capturedStartRequests.add(request);
                    if (request.clientRequestToken() != null) {
                        capturedClientRequestTokens.add(request.clientRequestToken());
                    }

                    return StartQueryExecutionResponse.builder()
                            .queryExecutionId("query-execution-id-" + capturedClientRequestTokens.size())
                            .build();
                });

        // Mock getQueryExecution to simulate retryable failures followed by success
        when(athenaClient.getQueryExecution(any(GetQueryExecutionRequest.class)))
                .thenAnswer(invocation -> {
                    queryExecutionCallCount++;
                    QueryExecutionState state;

                    // First two queries fail, third succeeds
                    if (queryExecutionCallCount < 3) {
                        state = QueryExecutionState.FAILED;
                    } else {
                        state = QueryExecutionState.SUCCEEDED;
                    }

                    return GetQueryExecutionResponse.builder()
                            .queryExecution(QueryExecution.builder()
                                    .status(QueryExecutionStatus.builder()
                                            .state(state)
                                            .stateChangeReason("GENERIC_INTERNAL_ERROR")
                                            .build())
                                    .build())
                            .build();
                });

        return athenaClient;
    }

    @Override
    protected void setupResources() throws Exception {
        capturedClientRequestTokens.clear();
        capturedStartRequests.clear();
        queryExecutionCallCount = 0;
    }
}
