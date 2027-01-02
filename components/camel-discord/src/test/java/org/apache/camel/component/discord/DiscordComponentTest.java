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
package org.apache.camel.component.discord;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class DiscordComponentTest extends CamelTestSupport {

    @Test
    void readsTheOptions() {
        DiscordConfiguration c = context.getEndpoint(
                "discord:123?token=abc&ignoreBots=false&messageContent=false&suppressMentions=false&maxRetries=1",
                DiscordEndpoint.class).getConfiguration();
        assertThat(c.getChannelId()).isEqualTo("123");
        assertThat(c.getToken()).isEqualTo("abc");
        assertThat(c.isIgnoreBots()).isFalse();
        assertThat(c.isMessageContent()).isFalse();
        assertThat(c.isSuppressMentions()).isFalse();
        assertThat(c.getMaxRetries()).isEqualTo(1);
    }

    @Test
    void hasTheDocumentedDefaults() {
        DiscordConfiguration c = context.getEndpoint("discord:123", DiscordEndpoint.class).getConfiguration();
        assertThat(c.isIgnoreBots()).isTrue();
        assertThat(c.isMessageContent()).isTrue();
        assertThat(c.isSuppressMentions()).isTrue();
        assertThat(c.getMaxRetries()).isEqualTo(3);
        assertThat(c.getRestBaseUrl()).isEqualTo("https://discord.com/api/v10");
        assertThat(c.getGatewayUrl()).isNull();
    }

    @Test
    void endpointInheritsTheComponentToken() {
        DiscordComponent component = context.getComponent("discord", DiscordComponent.class);
        component.setToken("shared");

        DiscordEndpoint inherits = context.getEndpoint("discord:1", DiscordEndpoint.class);
        DiscordEndpoint overrides = context.getEndpoint("discord:2?token=own", DiscordEndpoint.class);

        assertThat(inherits.getConfiguration().getToken()).isEqualTo("shared");
        assertThat(inherits.getComponent()).isSameAs(component);
        assertThat(overrides.getConfiguration().getToken()).isEqualTo("own");
        assertThat(component.getToken()).isEqualTo("shared");
        assertThat(component.getConfiguration().getToken()).isEqualTo("shared");
    }

    @ParameterizedTest
    @ValueSource(strings = { "discord:general?token=abc", "discord:1/2?token=abc" })
    void rejectsAChannelIdThatIsNotNumeric(String uri) {
        assertThatThrownBy(() -> context.getEndpoint(uri))
                .isInstanceOf(ResolveEndpointFailedException.class)
                .hasMessageContaining("channelId");
    }

    @Test
    void theEndpointFailureDoesNotShowTheToken() {
        assertThatThrownBy(() -> context.getEndpoint("discord:general?token=s3cret"))
                .isInstanceOf(ResolveEndpointFailedException.class)
                .satisfies(e -> assertThat(e).hasStackTraceContaining("channelId"))
                .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain("s3cret"));
    }

    @Test
    void stripsWhitespaceAroundTheToken() {
        DiscordConfiguration c = new DiscordConfiguration();
        c.setToken("  abc\n");
        assertThat(c.requireToken()).isEqualTo("abc");
    }

    @ParameterizedTest
    @ValueSource(strings = { "Bot s3cret", "s3c\nret", "s3crét" })
    void rejectsAMalformedTokenWithoutShowingIt(String token) {
        DiscordConfiguration c = new DiscordConfiguration();
        c.setToken(token);
        assertThatThrownBy(c::requireToken)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("token")
                .satisfies(e -> assertThat(stackTraceOf(e)).doesNotContain("s3c"));
    }

    @Test
    void theBotPrefixGetsAHint() {
        DiscordConfiguration c = new DiscordConfiguration();
        c.setToken("Bot abc");
        assertThatThrownBy(c::requireToken).hasMessageContaining("without the 'Bot ' prefix");
    }

    @Test
    void missingTokenIsReported() {
        DiscordConfiguration c = new DiscordConfiguration();
        assertThatThrownBy(c::requireToken)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The option token is required");
        c.setToken("  ");
        assertThatThrownBy(c::requireToken).hasMessage("The option token is required");
    }

    @Test
    void theTokenIsNotInTheSanitizedUri() {
        DiscordEndpoint endpoint = context.getEndpoint("discord:123?token=s3cret", DiscordEndpoint.class);
        assertThat(endpoint.toString()).contains("123").doesNotContain("s3cret");
    }

    private static String stackTraceOf(Throwable e) {
        StringWriter out = new StringWriter();
        e.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
