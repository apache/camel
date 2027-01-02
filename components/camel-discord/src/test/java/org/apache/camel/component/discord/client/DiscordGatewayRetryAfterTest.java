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
package org.apache.camel.component.discord.client;

import java.net.http.HttpClient;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.discord.MockDiscordServer;
import org.apache.camel.component.discord.MockDiscordServer.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The gateway waits as long as Discord says when asking for its URL is rate limited. */
class DiscordGatewayRetryAfterTest extends DiscordGatewayFixture {

    @Test
    void waitsAsLongAsDiscordSays() throws Exception {
        rateLimited("300");
        start();
        assertThat(gatewayBotCalls).isEqualTo(1);

        scheduler.advance(299_999);
        assertThat(gatewayBotCalls).isEqualTo(1);

        scheduler.advance(1);
        assertThat(gatewayBotCalls).isEqualTo(2);
    }

    @Test
    void aShortWaitDoesNotReplaceTheBackoff() throws Exception {
        random = 1.0;
        rateLimited("0");
        start();

        scheduler.advance(999);
        assertThat(gatewayBotCalls).isEqualTo(1);

        scheduler.advance(1);
        assertThat(gatewayBotCalls).isEqualTo(2);
    }

    // lets the REST client read the answer of a server
    private void rateLimited(String retryAfter) throws Exception {
        try (MockDiscordServer server = new MockDiscordServer(); HttpClient http = HttpClient.newHttpClient()) {
            server.respondWith(request -> new Response(429, "{\"retry_after\":" + retryAfter + "}"));
            gatewayBot = new DiscordRestClient(http, server.baseUrl(), TOKEN, "4.25.0", 0).getGatewayBot();
            assertThat(gatewayBot.handle((answer, failure) -> failure).get(10, TimeUnit.SECONDS)).isNotNull();
        }
    }
}
