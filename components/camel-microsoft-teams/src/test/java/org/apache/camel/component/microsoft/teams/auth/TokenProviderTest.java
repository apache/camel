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
package org.apache.camel.component.microsoft.teams.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.component.microsoft.teams.MicrosoftTeamsConfiguration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class TokenProviderTest {

    @Test
    public void staticProviderReturnsToken() {
        assertThat(new StaticTokenProvider("tok").getToken()).isEqualTo("tok");
    }

    @Test
    public void factoryPicksStaticWhenAccessTokenSet() {
        MicrosoftTeamsConfiguration cfg = new MicrosoftTeamsConfiguration();
        cfg.setAccessToken("tok");
        assertThat(TokenProviders.from(cfg)).isInstanceOf(StaticTokenProvider.class);
    }

    @Test
    public void factoryReturnsNullWithoutCredentials() {
        assertThat(TokenProviders.from(new MicrosoftTeamsConfiguration())).isNull();
    }

    @Test
    public void factoryPicksMsalWhenClientSecretSet() {
        MicrosoftTeamsConfiguration cfg = new MicrosoftTeamsConfiguration();
        cfg.setTenantId("ten");
        cfg.setClientId("cli");
        cfg.setClientSecret("s3cr3t");
        assertThat(TokenProviders.from(cfg)).isInstanceOf(MsalTokenProvider.class);
    }

    @Test
    public void factoryPicksMsalWhenRefreshTokenSet() {
        MicrosoftTeamsConfiguration cfg = new MicrosoftTeamsConfiguration();
        cfg.setTenantId("ten");
        cfg.setClientId("cli");
        cfg.setRefreshToken("r3fresh");
        assertThat(TokenProviders.from(cfg)).isInstanceOf(MsalTokenProvider.class);
    }

    @Test
    public void toStringHidesSecrets() {
        MicrosoftTeamsConfiguration cfg = new MicrosoftTeamsConfiguration();
        cfg.setTenantId("ten");
        cfg.setClientId("cli");
        cfg.setClientSecret("s3cr3t");
        cfg.setRefreshToken("r3fresh");
        assertThat(new MsalTokenProvider(cfg).toString()).doesNotContain("s3cr3t");
        assertThat(new MsalTokenProvider(cfg).toString()).doesNotContain("r3fresh");
        assertThat(new StaticTokenProvider("t0ken").toString()).doesNotContain("t0ken");
    }

    @Test
    public void cachesTokenUntilNearExpiry() {
        AtomicInteger calls = new AtomicInteger();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        MutableClock clock = new MutableClock(now);
        MsalTokenProvider provider = new MsalTokenProvider(
                () -> new MsalTokenProvider.Token("t" + calls.incrementAndGet(), clock.instant().plus(Duration.ofHours(1))),
                clock);
        assertThat(provider.getToken()).isEqualTo("t1");
        clock.advance(Duration.ofMinutes(58));
        assertThat(provider.getToken()).isEqualTo("t1");
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    public void refreshesWhenWithinSixtySecondsOfExpiry() {
        AtomicInteger calls = new AtomicInteger();
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        MsalTokenProvider provider = new MsalTokenProvider(
                () -> new MsalTokenProvider.Token("t" + calls.incrementAndGet(), clock.instant().plus(Duration.ofHours(1))),
                clock);
        assertThat(provider.getToken()).isEqualTo("t1");
        clock.advance(Duration.ofMinutes(59).plusSeconds(1));
        assertThat(provider.getToken()).isEqualTo("t2");
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    public void refreshTokenFlowRotatesWithTheCachedAccountAfterTheFirstCall() {
        List<String> calls = new ArrayList<>();
        RefreshTokenFlow flow = new RefreshTokenFlow(
                () -> {
                    calls.add("configured");
                    return new RefreshTokenFlow.Acquired(new MsalTokenProvider.Token("t1", Instant.EPOCH), "account");
                },
                account -> {
                    calls.add("silent:" + account);
                    return new RefreshTokenFlow.Acquired(new MsalTokenProvider.Token("t2", Instant.EPOCH), account);
                });

        assertThat(flow.get().value()).isEqualTo("t1");
        assertThat(flow.get().value()).isEqualTo("t2");
        assertThat(flow.get().value()).isEqualTo("t2");
        assertThat(calls).containsExactly("configured", "silent:account", "silent:account");
    }

    @Test
    public void refreshTokenFlowFallsBackToTheConfiguredTokenWhenSilentFails() {
        AtomicInteger configured = new AtomicInteger();
        RefreshTokenFlow flow = new RefreshTokenFlow(
                () -> {
                    configured.incrementAndGet();
                    return new RefreshTokenFlow.Acquired(new MsalTokenProvider.Token("t1", Instant.EPOCH), "account");
                },
                account -> {
                    throw new IllegalStateException("no cached refresh token");
                });

        flow.get();
        assertThat(flow.get().value()).isEqualTo("t1");
        assertThat(configured).hasValue(2);
    }
}
