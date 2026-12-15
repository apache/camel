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
package org.apache.camel.component.docling;

import java.net.URI;

import ai.docling.serve.api.task.response.FailureCategory;
import ai.docling.serve.api.task.response.FailurePhase;
import ai.docling.serve.api.task.response.TaskFailureInfo;
import ai.docling.serve.api.task.response.TaskStatusPollResponse;
import ai.docling.serve.client.DoclingServeClientBuilderFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the bearer-token client reads the responses of docling-serve as the client of the builder does.
 */
class BearerTokenDoclingServeClientTest {

    private static final String TASK_STATUS_WITH_FAILURE = """
            {
              "task_id": "1",
              "task_status": "failure",
              "error_message": "Internal processing error.",
              "failure": {
                "category": "%s",
                "message": "Source document could not be reached.",
                "retryable": true,
                "phase": "%s"
              }
            }
            """;

    private final BearerTokenDoclingServeClient client = new BearerTokenDoclingServeClient(
            DoclingServeClientBuilderFactory.newBuilder().baseUrl(URI.create("http://localhost")), () -> "token");

    @Test
    void theFailureOfATaskIsRead() {
        TaskFailureInfo failure = readFailure("source_unavailable", "source_enumeration");

        assertThat(failure.getCategory()).isEqualTo(FailureCategory.SOURCE_UNAVAILABLE);
        assertThat(failure.getPhase()).isEqualTo(FailurePhase.SOURCE_ENUMERATION);
        assertThat(failure.getMessage()).isEqualTo("Source document could not be reached.");
    }

    @Test
    void aCategoryOrAPhaseOfANewerServerIsReadAsUnknown() {
        TaskFailureInfo failure = readFailure("a_future_category", "a_future_phase");

        assertThat(failure.getCategory()).isEqualTo(FailureCategory.UNKNOWN);
        assertThat(failure.getPhase()).isEqualTo(FailurePhase.UNKNOWN);
    }

    private TaskFailureInfo readFailure(String category, String phase) {
        TaskFailureInfo failure = client.readValue(TASK_STATUS_WITH_FAILURE.formatted(category, phase),
                TaskStatusPollResponse.class).getFailure();
        assertThat(failure).isNotNull();
        return failure;
    }
}
