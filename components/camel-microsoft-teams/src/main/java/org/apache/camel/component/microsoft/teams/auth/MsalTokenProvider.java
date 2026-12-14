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

import java.net.MalformedURLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

import com.microsoft.aad.msal4j.AbstractClientApplicationBase;
import com.microsoft.aad.msal4j.ClientCredentialFactory;
import com.microsoft.aad.msal4j.ClientCredentialParameters;
import com.microsoft.aad.msal4j.ConfidentialClientApplication;
import com.microsoft.aad.msal4j.IAccount;
import com.microsoft.aad.msal4j.IAuthenticationResult;
import com.microsoft.aad.msal4j.PublicClientApplication;
import com.microsoft.aad.msal4j.RefreshTokenParameters;
import com.microsoft.aad.msal4j.SilentParameters;
import org.apache.camel.component.microsoft.teams.MicrosoftTeamsConfiguration;
import org.apache.camel.component.microsoft.teams.MicrosoftTeamsException;
import org.apache.camel.util.ObjectHelper;

/**
 * Gets tokens from the Microsoft identity platform with msal4j: the refresh token flow when a refresh token is set,
 * otherwise the client credentials flow. A token is reused until 60 seconds before it expires.
 */
public final class MsalTokenProvider implements TokenProvider {

    static final Duration EXPIRY_MARGIN = Duration.ofSeconds(60);
    private static final Set<String> SCOPES = Set.of("https://graph.microsoft.com/.default");

    private final Supplier<Token> acquirer;
    private final Clock clock;
    private final String description;
    private Token cached;

    public MsalTokenProvider(MicrosoftTeamsConfiguration configuration) {
        this(new MsalAcquirer(configuration), Clock.systemUTC(), configuration);
    }

    MsalTokenProvider(Supplier<Token> acquirer, Clock clock) {
        this(acquirer, clock, null);
    }

    private MsalTokenProvider(Supplier<Token> acquirer, Clock clock, MicrosoftTeamsConfiguration configuration) {
        this.acquirer = acquirer;
        this.clock = clock;
        this.description = configuration == null
                ? "MsalTokenProvider[]"
                : "MsalTokenProvider[tenantId=" + configuration.getTenantId() + ", clientId=" + configuration.getClientId()
                  + "]";
    }

    @Override
    public synchronized String getToken() {
        if (cached == null || !clock.instant().isBefore(cached.expiresAt().minus(EXPIRY_MARGIN))) {
            cached = acquirer.get();
        }
        return cached.value();
    }

    @Override
    public String toString() {
        return description;
    }

    public record Token(String value, Instant expiresAt) {
    }

    @FunctionalInterface
    private interface MsalCall {
        CompletableFuture<IAuthenticationResult> start() throws MalformedURLException;
    }

    private static final class MsalAcquirer implements Supplier<Token> {

        private final MicrosoftTeamsConfiguration configuration;
        private AbstractClientApplicationBase application;
        private RefreshTokenFlow flow;

        MsalAcquirer(MicrosoftTeamsConfiguration configuration) {
            this.configuration = configuration;
        }

        @Override
        public Token get() {
            try {
                AbstractClientApplicationBase app = application();
                if (ObjectHelper.isNotEmpty(configuration.getRefreshToken())) {
                    return refreshTokenFlow(app).get();
                }
                IAuthenticationResult result = ((ConfidentialClientApplication) app)
                        .acquireToken(ClientCredentialParameters.builder(SCOPES).build()).get();
                return new Token(result.accessToken(), result.expiresOnDate().toInstant());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MicrosoftTeamsException(0, null, "Interrupted while getting a Microsoft Graph token", e);
            } catch (ExecutionException | MalformedURLException e) {
                throw new MicrosoftTeamsException(
                        0, null, "Failed to get a Microsoft Graph token (" + e.getClass().getSimpleName() + ")", e);
            }
        }

        private RefreshTokenFlow refreshTokenFlow(AbstractClientApplicationBase app) {
            if (flow == null) {
                flow = new RefreshTokenFlow(
                        () -> acquired(() -> app.acquireToken(
                                RefreshTokenParameters.builder(SCOPES, configuration.getRefreshToken()).build())),
                        account -> acquired(() -> app.acquireTokenSilently(
                                SilentParameters.builder(SCOPES, (IAccount) account).build())));
            }
            return flow;
        }

        private static RefreshTokenFlow.Acquired acquired(MsalCall call) {
            try {
                IAuthenticationResult result = call.start().get();
                return new RefreshTokenFlow.Acquired(
                        new Token(result.accessToken(), result.expiresOnDate().toInstant()), result.account());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MicrosoftTeamsException(0, null, "Interrupted while getting a Microsoft Graph token", e);
            } catch (ExecutionException | MalformedURLException e) {
                throw new MicrosoftTeamsException(
                        0, null, "Failed to get a Microsoft Graph token (" + e.getClass().getSimpleName() + ")", e);
            }
        }

        private AbstractClientApplicationBase application() throws MalformedURLException {
            if (application == null) {
                if (ObjectHelper.isEmpty(configuration.getTenantId()) || ObjectHelper.isEmpty(configuration.getClientId())) {
                    throw new MicrosoftTeamsException(0, null, "tenantId and clientId are required to get a token");
                }
                String authority = configuration.getAuthority() + "/" + configuration.getTenantId();
                if (ObjectHelper.isNotEmpty(configuration.getClientSecret())) {
                    application = ConfidentialClientApplication.builder(
                            configuration.getClientId(),
                            ClientCredentialFactory.createFromSecret(configuration.getClientSecret()))
                            .authority(authority).build();
                } else {
                    application = PublicClientApplication.builder(configuration.getClientId())
                            .authority(authority).build();
                }
            }
            return application;
        }
    }
}
