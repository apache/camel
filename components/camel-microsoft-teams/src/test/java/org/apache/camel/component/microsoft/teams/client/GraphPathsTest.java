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
package org.apache.camel.component.microsoft.teams.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class GraphPathsTest {

    @Test
    public void channelMessagesPath() {
        assertThat(GraphPaths.channelMessages("t1", "c1")).isEqualTo("/teams/t1/channels/c1/messages");
    }

    @Test
    public void deltaPath() {
        assertThat(GraphPaths.channelMessagesDelta("t1", "c1")).isEqualTo("/teams/t1/channels/c1/messages/delta");
    }

    @Test
    public void realChannelIdIsEncodedAsOneSegment() {
        assertThat(GraphPaths.channelMessages("t1", "19:abc@thread.tacv2"))
                .isEqualTo("/teams/t1/channels/19%3Aabc%40thread.tacv2/messages");
    }

    @Test
    public void slashAndSpaceCannotEscapeTheSegment() {
        assertThat(GraphPaths.channelMessages("a/b", "c d")).isEqualTo("/teams/a%2Fb/channels/c%20d/messages");
    }
}
