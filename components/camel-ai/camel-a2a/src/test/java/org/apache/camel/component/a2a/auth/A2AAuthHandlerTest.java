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
package org.apache.camel.component.a2a.auth;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.a2a.A2AConfiguration;
import org.apache.camel.component.a2a.A2AConstants;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.model.SecurityRequirement;
import org.apache.camel.component.a2a.model.SecurityScheme;
import org.apache.camel.spi.OAuthTokenValidationConfig;
import org.apache.camel.spi.OAuthTokenValidationFactory;
import org.apache.camel.spi.OAuthTokenValidationResult;
import org.apache.camel.spi.OAuthTokenValidationResult.ErrorCode;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.apache.camel.component.a2a.StubOAuthClientAuthenticationFactory.FAILING_PROFILE;
import static org.apache.camel.component.a2a.StubOAuthClientAuthenticationFactory.FAILURE;
import static org.apache.camel.component.a2a.StubOAuthClientAuthenticationFactory.tokenFor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class A2AAuthHandlerTest extends CamelTestSupport {

    private Map<String, A2ASecuritySchemeHandler> defaultHandlers() {
        Map<String, A2ASecuritySchemeHandler> handlers = new LinkedHashMap<>();
        handlers.put("http", new HttpBearerSchemeHandler());
        handlers.put("apiKey", new ApiKeySchemeHandler());
        handlers.put("oauth2", new OAuth2SchemeHandler());
        handlers.put("openIdConnect", new OpenIdConnectSchemeHandler());
        return handlers;
    }

    private AgentCard cardWithScheme(String schemeName, String type) {
        SecurityScheme scheme;
        switch (type) {
            case "http":
                scheme = SecurityScheme.httpBearer();
                break;
            case "apiKey":
                scheme = SecurityScheme.apiKey(null, null);
                break;
            case "oauth2":
                scheme = SecurityScheme.oauth2(null);
                break;
            case "openIdConnect":
                scheme = SecurityScheme.openIdConnect(null);
                break;
            default:
                throw new IllegalArgumentException("Unknown scheme type: " + type);
        }
        return new AgentCard.Builder()
                .setName("test-agent")
                .setSecuritySchemes(Map.of(schemeName, scheme))
                .build();
    }

    // ---- Producer auth (backward compatibility) ----

    @Test
    void appliesBearerToken() {
        A2AConfiguration config = new A2AConfiguration();
        config.setBearerToken("test-token-123");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, cardWithScheme("bearer", "http"));

        assertThat(exchange.getIn().getHeader("Authorization")).isEqualTo("Bearer test-token-123");
    }

    @Test
    void appliesApiKeyWhenNoBearerToken() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("api-key-456");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, cardWithScheme("apikey", "apiKey"));

        assertThat(exchange.getIn().getHeader("Authorization")).isEqualTo("Bearer api-key-456");
    }

    @Test
    void configHintPrioritizesMatchingScheme() {
        A2AConfiguration config = new A2AConfiguration();
        config.setBearerToken("bearer-wins");

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("apikey", SecurityScheme.apiKey("header", "Authorization"));
        schemes.put("bearer", SecurityScheme.httpBearer());

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .build();

        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());
        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, card);

        assertThat(exchange.getIn().getHeader("Authorization")).isEqualTo("Bearer bearer-wins");
    }

    @Test
    void resolvesProducerAuthWithoutLeakingCardNamedApiKeyHeader() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("agent-secret");

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key")))
                .setSecurityRequirements(List.of(SecurityRequirement.of("agentKey", List.of())))
                .build();

        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "caller-token");

        A2AAuthHandler.ProducerAuth auth = handler.resolveProducerAuth(exchange, context, card);

        assertThat(auth.getHeaders()).containsEntry("X-Agent-Key", "agent-secret");
        assertThat(exchange.getMessage().getHeader("Authorization")).isEqualTo("caller-token");
        assertThat(exchange.getMessage().getHeader("X-Agent-Key")).isNull();
    }

    @Test
    void noAuthWhenNoCardSchemes() {
        A2AConfiguration config = new A2AConfiguration();
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, null);

        assertThat(exchange.getIn().getHeader("Authorization")).isNull();
    }

    @Test
    void apiKeyWithCustomHeader() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("my-api-key");
        config.setApiKeyHeader("X-API-Key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, cardWithScheme("apikey", "apiKey"));

        assertThat(exchange.getIn().getHeader("X-API-Key")).isEqualTo("my-api-key");
        assertThat(exchange.getIn().getHeader("Authorization")).isNull();
    }

    // ---- Producer auth with an oauthProfile: bearerToken does not replace the token of the profile ----

    @Test
    void producerSendsTheTokenOfTheOauthProfileWhenBearerTokenIsAlsoSet() {
        A2AConfiguration config = new A2AConfiguration();
        config.setOauthProfile("agent");
        config.setBearerToken("static-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        A2AAuthHandler.ProducerAuth auth
                = handler.resolveProducerAuth(new DefaultExchange(context), context, cardWithScheme("bearer", "http"));

        assertThat(auth.getHeaders()).containsExactly(Map.entry("Authorization", "Bearer " + tokenFor("agent")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "http", "oauth2", "openIdConnect" })
    void producerDoesNotSendTheBearerTokenWhenTheTokenOfTheOauthProfileCannotBeResolved(String schemeType) {
        A2AConfiguration config = new A2AConfiguration();
        config.setOauthProfile(FAILING_PROFILE);
        config.setBearerToken("static-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);

        assertThatThrownBy(() -> handler.applyProducerAuth(exchange, context, cardWithScheme("agent", schemeType)))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("profile '" + FAILING_PROFILE + "'")
                .hasMessageContaining(FAILURE)
                .hasRootCauseMessage(FAILURE);
        assertThat(exchange.getMessage().getHeader("Authorization")).isNull();
    }

    @Test
    void producerFailsWithTheErrorOfTheOauthProfileWhenNoBearerTokenIsSet() {
        A2AConfiguration config = new A2AConfiguration();
        config.setOauthProfile(FAILING_PROFILE);
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        assertThatThrownBy(
                () -> handler.resolveProducerAuth(new DefaultExchange(context), context, cardWithScheme("bearer", "http")))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining(FAILURE)
                .hasMessageNotContaining("configure oauthProfile");
    }

    @Test
    void producerNamesTheErrorOfTheOauthProfileWhenAnotherRequirementHasNoCredential() {
        A2AConfiguration config = new A2AConfiguration();
        config.setOauthProfile(FAILING_PROFILE);
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of(
                        "bearer", SecurityScheme.httpBearer(),
                        "agentKey", SecurityScheme.apiKey("header", "X-Agent-Key")))
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("bearer", List.of()),
                        SecurityRequirement.of("agentKey", List.of())))
                .build();

        assertThatThrownBy(() -> handler.resolveProducerAuth(new DefaultExchange(context), context, card))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining(FAILURE)
                .hasMessageContaining("agentKey")
                .satisfies(e -> assertThat(e.getSuppressed())
                        .singleElement()
                        .satisfies(s -> assertThat(s).hasMessageContaining(FAILURE)));
    }

    // ---- Producer auth uses only the credentials configured on the endpoint ----

    @Test
    void producerDoesNotSendAMessageHeaderNamedByTheApiKeyScheme() {
        A2AConfiguration config = new A2AConfiguration();
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("agentKey", SecurityScheme.apiKey("header", "X-Route-Header")))
                .build();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-Route-Header", "route-value");

        assertThatThrownBy(() -> handler.resolveProducerAuth(exchange, context, card))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("agentKey");
        assertThat(exchange.getMessage().getHeader("X-Route-Header")).isEqualTo("route-value");
    }

    @Test
    void producerDoesNotForwardTheMessageAuthorizationForABearerScheme() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("agent-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer caller-token");

        assertThatThrownBy(() -> handler.resolveProducerAuth(exchange, context, cardWithScheme("bearer", "http")))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("bearer");
        assertThat(exchange.getMessage().getHeader("Authorization")).isEqualTo("Bearer caller-token");
    }

    @Test
    void producerDoesNotForwardTheMessageCookieForACookieApiKeyScheme() {
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("session", SecurityScheme.apiKey("cookie", "session")))
                .build();

        A2AAuthHandler unconfigured = new A2AAuthHandler(new A2AConfiguration(), defaultHandlers());
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Cookie", "session=caller-session");

        assertThatThrownBy(() -> unconfigured.resolveProducerAuth(exchange, context, card))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("session");

        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("agent-key");
        A2AAuthHandler configured = new A2AAuthHandler(config, defaultHandlers());

        A2AAuthHandler.ProducerAuth auth = configured.resolveProducerAuth(exchange, context, card);

        assertThat(auth.getHeaders()).containsExactly(Map.entry("Cookie", "session=agent-key"));
        assertThat(exchange.getMessage().getHeader("Cookie")).isEqualTo("session=caller-session");
    }

    @Test
    void producerSendsEveryCookieOfARequirementWithSeveralCookieSchemes() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("agent-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("first", SecurityScheme.apiKey("cookie", "first"));
        schemes.put("second", SecurityScheme.apiKey("cookie", "second"));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(SecurityRequirement.fromScopeMap(
                        Map.of("first", List.of(), "second", List.of()))))
                .build();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Cookie", "theme=dark");

        A2AAuthHandler.ProducerAuth auth = handler.resolveProducerAuth(exchange, context, card);

        assertThat(auth.getHeaders().get("Cookie").split("; "))
                .containsExactlyInAnyOrder("first=agent-key", "second=agent-key");
        assertThat(exchange.getMessage().getHeader("Cookie")).isEqualTo("theme=dark");
    }

    @Test
    void applyProducerAuthLeavesEveryCookieOfARequirementOnTheMessage() {
        A2AConfiguration config = new A2AConfiguration();
        config.setApiKey("agent-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("first", SecurityScheme.apiKey("cookie", "first"));
        schemes.put("second", SecurityScheme.apiKey("cookie", "second"));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(SecurityRequirement.fromScopeMap(
                        Map.of("first", List.of(), "second", List.of()))))
                .build();

        Exchange exchange = new DefaultExchange(context);
        handler.applyProducerAuth(exchange, context, card);

        assertThat(exchange.getMessage().getHeader("Cookie", String.class).split("; "))
                .containsExactlyInAnyOrder("first=agent-key", "second=agent-key");
    }

    @Test
    void customSchemeHandlerCannotSubstituteForAMutualTlsCredential() {
        SecurityScheme mtls = new SecurityScheme();
        mtls.setMtlsSecurityScheme(new SecurityScheme.MutualTlsSecurityScheme());
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("tls", mtls))
                .build();
        Map<String, A2ASecuritySchemeHandler> handlers = defaultHandlers();
        handlers.put("mtls", new A2ASecuritySchemeHandler() {
            @Override
            public String schemeType() {
                return "mtls";
            }

            @Override
            public void applyCredentials(
                    Exchange exchange, SecurityScheme scheme, A2AConfiguration config, CamelContext context) {
                // mTLS is configured on the HTTP client, not in a header
            }

            @Override
            public A2AUserProfile validateCredentials(Exchange exchange, SecurityScheme scheme, A2AConfiguration config) {
                return null;
            }
        });
        A2AConfiguration config = new A2AConfiguration();
        config.setBearerToken("agent-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, handlers);

        assertThatThrownBy(() -> handler.resolveProducerAuth(new DefaultExchange(context), context, card))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("tls")
                .hasMessageContaining("sslContextParameters with a client key")
                .hasMessageNotContaining("bearerToken");
    }

    @Test
    void producerFailsWhenNoCredentialIsConfiguredForTheRequiredScheme() {
        A2AAuthHandler handler = new A2AAuthHandler(new A2AConfiguration(), defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer caller-token");

        assertThatThrownBy(() -> handler.resolveProducerAuth(exchange, context, cardWithScheme("bearer", "http")))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("No A2A security requirement could be satisfied")
                .hasMessageContaining("bearerToken");
    }

    @Test
    void producerFailsWhenTheConfiguredCredentialIsForAnotherSchemeType() {
        A2AConfiguration config = new A2AConfiguration();
        config.setBearerToken("agent-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key")))
                .setSecurityRequirements(List.of(SecurityRequirement.of("agentKey", List.of())))
                .build();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-Agent-Key", "route-value");

        assertThatThrownBy(() -> handler.resolveProducerAuth(exchange, context, card))
                .isInstanceOf(RuntimeCamelException.class)
                .hasMessageContaining("agentKey");
    }

    @Test
    void producerSendsOnlyTheCredentialHeaderSetByASchemeHandler() {
        Map<String, A2ASecuritySchemeHandler> handlers = defaultHandlers();
        handlers.put("http", new HttpBearerSchemeHandler() {
            @Override
            public void applyCredentials(
                    Exchange exchange, SecurityScheme scheme, A2AConfiguration config, CamelContext context) {
                exchange.getMessage().setHeader("Authorization", "Bearer custom-token");
                exchange.getMessage().setHeader("X-Other", "other-value");
            }
        });
        A2AAuthHandler handler = new A2AAuthHandler(new A2AConfiguration(), handlers);

        Exchange exchange = new DefaultExchange(context);
        A2AAuthHandler.ProducerAuth auth = handler.resolveProducerAuth(exchange, context, cardWithScheme("bearer", "http"));

        assertThat(auth.getHeaders()).containsExactly(Map.entry("Authorization", "Bearer custom-token"));
        assertThat(exchange.getMessage().getHeader("X-Other")).isNull();
    }

    @Test
    void producerSendsTheConfiguredCredentialWhenTheMessageHasTheSameValue() {
        A2AConfiguration config = new A2AConfiguration();
        config.setBearerToken("shared-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer shared-token");

        A2AAuthHandler.ProducerAuth auth = handler.resolveProducerAuth(exchange, context, cardWithScheme("bearer", "http"));

        assertThat(auth.getHeaders()).containsExactly(Map.entry("Authorization", "Bearer shared-token"));
        assertThat(exchange.getMessage().getHeader("Authorization")).isEqualTo("Bearer shared-token");
    }

    // ---- Consumer auth validation ----

    @Test
    void validateConsumerAuthSkipsWhenDisabled() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(false);
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        A2AUserProfile profile = handler.validateConsumerAuth(exchange, cardWithScheme("bearer", "http"));

        assertThat(profile).isNull();
    }

    @Test
    void validateConsumerAuthAcceptsValidBearerToken() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setBearerToken("valid-token-xyz");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("Authorization", "Bearer valid-token-xyz");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, cardWithScheme("bearer", "http"));

        assertThat(profile).isNotNull();
        assertThat(profile.getScheme()).isEqualTo("bearer");
        assertThat(profile.asMap()).containsEntry("scheme", "bearer");
    }

    @Test
    void validateConsumerAuthRejectsMissingToken() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);

        assertThatThrownBy(() -> handler.validateConsumerAuth(exchange, cardWithScheme("bearer", "http")))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void validateConsumerAuthAcceptsValidApiKey() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key-123");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("Authorization", "Bearer secret-key-123");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, cardWithScheme("apikey", "apiKey"));

        assertThat(profile).isNotNull();
        assertThat(profile.getScheme()).isEqualTo("apiKey");
    }

    @Test
    void validateConsumerAuthAcceptsValidOAuth2Token() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("Authorization", "Bearer valid-token");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, cardWithScheme("oauth", "oauth2"));

        assertOAuthProfile(profile, "oauth2");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT))
                .isInstanceOf(OAuthTokenValidationResult.class);
    }

    @Test
    void validateConsumerAuthAcceptsValidOpenIdConnectToken() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("Authorization", "Bearer valid-token");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, cardWithScheme("oidc", "openIdConnect"));

        assertOAuthProfile(profile, "openIdConnect");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT))
                .isInstanceOf(OAuthTokenValidationResult.class);
    }

    @Test
    void validateConsumerAuthUsesRequirementAlternativesAsOr() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("bearer", SecurityScheme.httpBearer());
        schemes.put("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key"));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("bearer", List.of()),
                        SecurityRequirement.of("agentKey", List.of())))
                .build();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-Agent-Key", "secret-key");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, card);

        assertThat(profile).isNotNull();
        assertThat(profile.getScheme()).isEqualTo("apiKey");
    }

    @Test
    void validateConsumerAuthRequiresAllSchemesInOneRequirement() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setBearerToken("bearer-token");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key"));
        schemes.put("bearer", SecurityScheme.httpBearer());
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(SecurityRequirement.fromScopeMap(
                        Map.of("agentKey", List.of(), "bearer", List.of()))))
                .build();

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-Agent-Key", "secret-key");
        exchange.getMessage().setHeader("Authorization", "Bearer bearer-token");

        assertThat(handler.validateConsumerAuth(exchange, card)).isNotNull();

        Exchange missingBearer = new DefaultExchange(context);
        missingBearer.getMessage().setHeader("X-Agent-Key", "secret-key");
        assertThatThrownBy(() -> handler.validateConsumerAuth(missingBearer, card))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Bearer");
    }

    @Test
    void validateConsumerAuthChecksOAuthScopes() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("oauth", SecurityScheme.oauth2(null)))
                .setSecurityRequirements(List.of(SecurityRequirement.of("oauth", List.of("message:send"))))
                .build();
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer valid-token");

        assertOAuthProfile(handler.validateConsumerAuth(exchange, card), "oauth2");

        AgentCard adminCard = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(Map.of("oauth", SecurityScheme.oauth2(null)))
                .setSecurityRequirements(List.of(SecurityRequirement.of("oauth", List.of("admin"))))
                .build();
        Exchange missingScope = new DefaultExchange(context);
        missingScope.getMessage().setHeader("Authorization", "Bearer valid-token");

        assertThatThrownBy(() -> handler.validateConsumerAuth(missingScope, adminCard))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("missing required scopes");
    }

    @Test
    void validateConsumerAuthKeepsTheTokenProfileWhateverTheOrderOfTheSchemes() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        for (List<String> order : List.of(List.of("agentKey", "oauth"), List.of("oauth", "agentKey"))) {
            Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
            schemes.put("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key"));
            schemes.put("oauth", SecurityScheme.oauth2(null));
            Map<String, List<String>> requirement = new LinkedHashMap<>();
            order.forEach(name -> requirement.put(name, List.of()));
            AgentCard card = new AgentCard.Builder()
                    .setName("test")
                    .setSecuritySchemes(schemes)
                    .setSecurityRequirements(List.of(SecurityRequirement.fromScopeMap(requirement)))
                    .build();

            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setHeader("X-Agent-Key", "secret-key");
            exchange.getMessage().setHeader("Authorization", "Bearer valid-token");

            assertOAuthProfile(handler.validateConsumerAuth(exchange, card), "oauth2");
        }
    }

    @Test
    void validateConsumerAuthDropsTheTokenOfARequirementThatIsNotSatisfied() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("oauth", SecurityScheme.oauth2(null));
        schemes.put("agentKey", SecurityScheme.apiKey("header", "X-Agent-Key"));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("oauth", List.of("admin")),
                        SecurityRequirement.of("agentKey", List.of())))
                .build();

        // the token is valid but lacks the admin scope, so the caller is authenticated with the API key
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer valid-token");
        exchange.getMessage().setHeader("X-Agent-Key", "secret-key");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, card);

        assertThat(profile.getScheme()).isEqualTo("apiKey");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT)).isNull();
    }

    @Test
    void validateConsumerAuthPrefersTheTokenAcrossRequirementAlternativesWhateverTheirOrder() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        // a request that satisfies both a shared API key alternative and a caller-identifying token alternative
        // is profiled by the token, whichever of the two the card lists first
        for (List<String> order : List.of(List.of("apikey", "oauth"), List.of("oauth", "apikey"))) {
            Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
            schemes.put("apikey", SecurityScheme.apiKey("header", "X-API-Key"));
            schemes.put("oauth", SecurityScheme.oauth2(null));
            List<SecurityRequirement> requirements = order.stream()
                    .map(name -> SecurityRequirement.of(name, List.of()))
                    .toList();
            AgentCard card = new AgentCard.Builder()
                    .setName("test")
                    .setSecuritySchemes(schemes)
                    .setSecurityRequirements(requirements)
                    .build();

            Exchange exchange = new DefaultExchange(context);
            exchange.getMessage().setHeader("X-API-Key", "secret-key");
            exchange.getMessage().setHeader("Authorization", "Bearer valid-token");

            assertOAuthProfile(handler.validateConsumerAuth(exchange, card), "oauth2");
            assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT))
                    .isInstanceOf(OAuthTokenValidationResult.class);
        }
    }

    @Test
    void validateConsumerAuthKeysDistinctCallersByTheirTokenAcrossRequirementAlternatives() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("apikey", SecurityScheme.apiKey("header", "X-API-Key"));
        schemes.put("oauth", SecurityScheme.oauth2(null));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("apikey", List.of()),
                        SecurityRequirement.of("oauth", List.of())))
                .build();

        // two callers send the same shared API key but their own tokens: each keeps its own owner key
        Exchange first = new DefaultExchange(context);
        first.getMessage().setHeader("X-API-Key", "secret-key");
        first.getMessage().setHeader("Authorization", "Bearer client-id-token");
        A2AUserProfile firstProfile = handler.validateConsumerAuth(first, card);

        Exchange second = new DefaultExchange(context);
        second.getMessage().setHeader("X-API-Key", "secret-key");
        second.getMessage().setHeader("Authorization", "Bearer azp-token");
        A2AUserProfile secondProfile = handler.validateConsumerAuth(second, card);

        assertThat(firstProfile.getScheme()).isEqualTo("oauth2");
        assertThat(secondProfile.getScheme()).isEqualTo("oauth2");
        assertThat(firstProfile.ownerKey())
                .isNotEqualTo(secondProfile.ownerKey())
                .isNotEqualTo(A2AUserProfile.forScheme("apiKey").ownerKey());
    }

    @Test
    void validateConsumerAuthKeepsTheSharedProfileWhenNoAlternativeIdentifiesTheCaller() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("apikey", SecurityScheme.apiKey("header", "X-API-Key"));
        schemes.put("oauth", SecurityScheme.oauth2(null));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("apikey", List.of()),
                        SecurityRequirement.of("oauth", List.of())))
                .build();

        // only the shared API key alternative is satisfied, so the caller is profiled by the shared scheme
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-API-Key", "secret-key");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, card);

        assertThat(profile.getScheme()).isEqualTo("apiKey");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT)).isNull();
    }

    @Test
    void validateConsumerAuthSelectsTheApiKeyWhenTheTokenAlternativeIsInvalid() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("apikey", SecurityScheme.apiKey("header", "X-API-Key"));
        schemes.put("oauth", SecurityScheme.oauth2(null));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("apikey", List.of()),
                        SecurityRequirement.of("oauth", List.of())))
                .build();

        // the token alternative is listed first but carries an invalid token, so only the API key alternative is
        // satisfied: the caller is profiled by the API key and no token validation result is left on the exchange
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("X-API-Key", "secret-key");
        exchange.getMessage().setHeader("Authorization", "Bearer invalid-token");

        A2AUserProfile profile = handler.validateConsumerAuth(exchange, card);

        assertThat(profile.getScheme()).isEqualTo("apiKey");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT)).isNull();
    }

    @Test
    void validateConsumerAuthRejectsNamingTheSchemeWhenTheOnlyValidatedRequirementHasNoCallerProfile() {
        Map<String, A2ASecuritySchemeHandler> handlers = defaultHandlers();
        handlers.put("mtls", new A2ASecuritySchemeHandler() {
            @Override
            public String schemeType() {
                return "mtls";
            }

            @Override
            public void applyCredentials(
                    Exchange exchange, SecurityScheme scheme, A2AConfiguration config, CamelContext context) {
                // mTLS is configured on the HTTP client, not in a header
            }

            @Override
            public A2AUserProfile validateCredentials(Exchange exchange, SecurityScheme scheme, A2AConfiguration config) {
                // the transport is authenticated, but the handler does not identify the caller
                return null;
            }
        });

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("secret-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, handlers);

        SecurityScheme mtls = new SecurityScheme();
        mtls.setMtlsSecurityScheme(new SecurityScheme.MutualTlsSecurityScheme());
        Map<String, SecurityScheme> schemes = new LinkedHashMap<>();
        schemes.put("tls", mtls);
        schemes.put("apikey", SecurityScheme.apiKey("header", "X-API-Key"));
        AgentCard card = new AgentCard.Builder()
                .setName("test")
                .setSecuritySchemes(schemes)
                .setSecurityRequirements(List.of(
                        SecurityRequirement.of("tls", List.of()),
                        SecurityRequirement.of("apikey", List.of())))
                .build();

        // the caller is authenticated by mTLS but sends no API key: the mTLS alternative validates without a caller
        // profile and no other alternative identifies the caller, so the request is rejected naming the mTLS scheme
        // rather than the unrelated missing API key of the other alternative
        Exchange exchange = new DefaultExchange(context);

        assertThatThrownBy(() -> handler.validateConsumerAuth(exchange, card))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("tls")
                .hasMessageContaining("no caller profile")
                .hasMessageNotContaining("Missing API key");
    }

    @Test
    void validateConsumerAuthKeysATokenWithoutSubjectByItsClient() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange clientIdExchange = new DefaultExchange(context);
        clientIdExchange.getMessage().setHeader("Authorization", "Bearer client-id-token");
        assertThat(handler.validateConsumerAuth(clientIdExchange, cardWithScheme("oauth", "oauth2")).ownerKey())
                .isEqualTo("client|https://issuer.example|svc-a");

        Exchange azpExchange = new DefaultExchange(context);
        azpExchange.getMessage().setHeader("Authorization", "Bearer azp-token");
        assertThat(handler.validateConsumerAuth(azpExchange, cardWithScheme("oauth", "oauth2")).ownerKey())
                .isEqualTo("client|https://issuer.example|svc-b");
    }

    @Test
    void validateConsumerAuthKeysAnIntrospectedTokenWithoutSubjectByItsUser() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        // an RFC 7662 introspection response without sub names the user and the client
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer username-token");
        assertThat(handler.validateConsumerAuth(exchange, cardWithScheme("oauth", "oauth2")).ownerKey())
                .isEqualTo("user|https://issuer.example|alice");
    }

    @Test
    void validateConsumerAuthRejectsATokenThatDoesNotIdentifyTheCaller() {
        bindOAuthValidationFactory();

        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setOauthProfile("myprofile");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader("Authorization", "Bearer anonymous-token");

        assertThatThrownBy(() -> handler.validateConsumerAuth(exchange, cardWithScheme("oauth", "oauth2")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("does not identify the caller");
        assertThat(exchange.getProperty(A2AConstants.OAUTH_TOKEN_VALIDATION_RESULT)).isNull();
    }

    @Test
    void userProfilePreservesOAuthFieldsAndMapView() {
        OAuthTokenValidationResult result = OAuthTokenValidationResult.valid(
                "user-1", "issuer-1", List.of("api"), List.of("read", "write"), Map.of("tenant", "t1"), 0);

        A2AUserProfile profile = A2AUserProfile.fromOAuthResult("oauth2", result);

        assertThat(profile.getScheme()).isEqualTo("oauth2");
        assertThat(profile.getSubject()).isEqualTo("user-1");
        assertThat(profile.getIssuer()).isEqualTo("issuer-1");
        assertThat(profile.getAudience()).containsExactly("api");
        assertThat(profile.getScopes()).containsExactly("read", "write");
        assertThat(profile.getClaims()).containsEntry("tenant", "t1");
        assertThat(profile.ownerKey()).isEqualTo("issuer-1|user-1");
        assertThat(profile.asMap())
                .containsEntry("scheme", "oauth2")
                .containsEntry("subject", "user-1")
                .containsEntry("issuer", "issuer-1")
                .containsEntry("audience", List.of("api"))
                .containsEntry("scopes", List.of("read", "write"))
                .containsEntry("claims", Map.of("tenant", "t1"));
    }

    @Test
    void validateConsumerAuthRejectsWrongApiKey() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        config.setApiKey("correct-key");
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader("Authorization", "Bearer wrong-key");

        assertThatThrownBy(() -> handler.validateConsumerAuth(exchange, cardWithScheme("apikey", "apiKey")))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Invalid API key");
    }

    @Test
    void validateConsumerAuthRejectsWhenNoSchemesInCard() {
        A2AConfiguration config = new A2AConfiguration();
        config.setValidateAuth(true);
        A2AAuthHandler handler = new A2AAuthHandler(config, defaultHandlers());

        Exchange exchange = new DefaultExchange(context);
        AgentCard cardNoSchemes = new AgentCard.Builder().setName("open-agent").build();

        assertThatThrownBy(() -> handler.validateConsumerAuth(exchange, cardNoSchemes))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("no security requirements");
    }

    private void bindOAuthValidationFactory() {
        context.getRegistry().bind(OAuthTokenValidationFactory.FACTORY, new StubOAuthTokenValidationFactory());
    }

    private static void assertOAuthProfile(A2AUserProfile profile, String scheme) {
        assertThat(profile).isNotNull();
        assertThat(profile.getScheme()).isEqualTo(scheme);
        assertThat(profile.getSubject()).isEqualTo("a2a-user");
        assertThat(profile.getIssuer()).isEqualTo("https://issuer.example");
        assertThat(profile.getAudience()).containsExactly("camel-a2a");
        assertThat(profile.getScopes()).containsExactly("message:send", "tasks:read");
        assertThat(profile.getClaims()).containsEntry("tenant", "acme");
        assertThat(profile.ownerKey()).isEqualTo("https://issuer.example|a2a-user");
    }

    private static final class StubOAuthTokenValidationFactory implements OAuthTokenValidationFactory {

        @Override
        public OAuthTokenValidationResult validateToken(OAuthTokenValidationConfig config, String token) {
            return validate(token);
        }

        @Override
        public OAuthTokenValidationResult validateToken(CamelContext context, String profileName, String token) {
            assertThat(profileName).isEqualTo("myprofile");
            return validate(token);
        }

        @Override
        public void validateConfiguration(OAuthTokenValidationConfig config) {
        }

        private static OAuthTokenValidationResult validate(String token) {
            if ("valid-token".equals(token)) {
                return OAuthTokenValidationResult.valid(
                        "a2a-user",
                        "https://issuer.example",
                        List.of("camel-a2a"),
                        List.of("message:send", "tasks:read"),
                        Map.of("tenant", "acme"),
                        1234567890L);
            }
            if ("client-id-token".equals(token)) {
                return OAuthTokenValidationResult.valid(
                        null, "https://issuer.example", List.of("camel-a2a"), List.of(), Map.of("client_id", "svc-a"),
                        1234567890L);
            }
            if ("username-token".equals(token)) {
                return OAuthTokenValidationResult.valid(
                        null, "https://issuer.example", List.of("camel-a2a"), List.of(),
                        Map.of("username", "alice", "client_id", "svc-a"), 1234567890L);
            }
            if ("azp-token".equals(token)) {
                return OAuthTokenValidationResult.valid(
                        null, "https://issuer.example", List.of("camel-a2a"), List.of(), Map.of("azp", "svc-b"),
                        1234567890L);
            }
            if ("anonymous-token".equals(token)) {
                return OAuthTokenValidationResult.valid(
                        null, "https://issuer.example", List.of("camel-a2a"), List.of(), Map.of(), 1234567890L);
            }
            return OAuthTokenValidationResult.invalid(ErrorCode.INVALID_TOKEN, "invalid token");
        }
    }
}
