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
package org.apache.camel.component.a2a.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class A2AModelValidationTest {

    @Test
    void appendHistoryKeepsTheNewestMessagesInTurnOrder() {
        Message first = Message.builder().messageId("first").build();
        Message second = Message.builder().messageId("second").build();
        Message third = Message.builder().messageId("third").build();
        Message fourth = Message.builder().messageId("fourth").build();
        Task original = Task.builder().history(List.of(first, second)).build();
        List<Message> incoming = List.of(third, fourth);

        assertThat(Task.builder(original).appendHistory(incoming, 3).build().history()).containsExactly(second, third, fourth);
        assertThat(Task.builder(original).appendHistory(incoming, 1).build().history()).containsExactly(fourth);
        assertThat(Task.builder(original).appendHistory(incoming, 0).build().history()).isEmpty();
        assertThat(Task.builder(original).appendHistory(List.of(), 1).build().history()).containsExactly(second);
        assertThat(Task.builder().appendHistory(incoming, 3).build().history()).containsExactly(third, fourth);
        assertThat(original.history()).containsExactly(first, second);
    }

    @Test
    void copyingATaskPreservesItsCollectionSnapshots() {
        Artifact artifact = Artifact.builder().artifactId("file").build();
        Message message = Message.builder().messageId("question").build();
        List<Message> history = new ArrayList<>(List.of(message));
        Task original = Task.builder().artifacts(List.of(artifact)).history(history).metadata(Map.of("turn", 1)).build();
        Task.Builder builder = Task.builder(original);
        history.clear();
        assertThat(builder.build().history()).containsExactly(message);
        assertThatThrownBy(() -> original.history().clear()).isInstanceOf(UnsupportedOperationException.class);
        Task copy = builder.artifacts(List.of()).history(List.of()).metadata(Map.of()).build();

        assertThat(copy.artifacts()).isEmpty();
        assertThat(copy.history()).isEmpty();
        assertThat(copy.metadata()).isEmpty();
        assertThat(original.artifacts()).containsExactly(artifact);
        assertThat(original.history()).containsExactly(message);
        assertThat(original.metadata()).containsExactlyEntriesOf(Map.of("turn", 1));
    }

    @Test
    void securitySchemeRequiresExactlyOneScheme() {
        assertThatThrownBy(() -> new SecurityScheme().validate())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");

        SecurityScheme scheme = SecurityScheme.apiKey("header", "X-API-Key");
        assertThatThrownBy(() -> scheme.setHttpAuthSecurityScheme(
                new SecurityScheme.HttpAuthSecurityScheme("bearer", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");
    }

    @Test
    void sendMessageResponseRequiresExactlyOneResult() {
        SendMessageResponse response = new SendMessageResponse();
        assertThatThrownBy(response::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");

        response.setMessage(Message.builder()
                .messageId("msg-1")
                .role(Message.Role.ROLE_AGENT)
                .parts(List.of(new TextPart("hello")))
                .build());

        assertThatThrownBy(() -> response.setTask(Task.builder()
                .id("task-1")
                .status(new TaskStatus(TaskState.COMPLETED))
                .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");
    }

    @Test
    void streamResponseRequiresExactlyOneResult() {
        StreamResponse response = new StreamResponse();
        assertThatThrownBy(response::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");

        response.setMessage(Message.builder()
                .messageId("msg-1")
                .role(Message.Role.ROLE_AGENT)
                .parts(List.of(new TextPart("hello")))
                .build());

        assertThatThrownBy(() -> response.setTask(Task.builder()
                .id("task-1")
                .status(new TaskStatus(TaskState.COMPLETED))
                .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly one");
    }
}
