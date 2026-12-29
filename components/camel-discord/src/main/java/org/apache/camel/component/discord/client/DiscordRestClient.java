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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.JsonObject;

/**
 * A thin, non-blocking client for the parts of the Discord REST API that the component uses. The returned futures fail
 * with a {@link DiscordException}, and no exception in them carries the bot token.
 */
public final class DiscordRestClient {

    /** The longest time that one post spends waiting, for the posts before it and between its attempts. */
    public static final Duration MAX_TOTAL_WAIT = Duration.ofSeconds(60);

    /** How long an answer can take, its body included. */
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_NONCE_LENGTH = 25;

    private final HttpClient http;
    private final String baseUrl;
    private final String token;
    private final String userAgent;
    private final Duration requestTimeout;
    private final PostQueue posts;

    public DiscordRestClient(HttpClient http, String baseUrl, String token, String camelVersion, int maxRetries) {
        this(http, baseUrl, token, camelVersion, maxRetries, REQUEST_TIMEOUT);
    }

    public DiscordRestClient(
                             HttpClient http, String baseUrl, String token, String camelVersion, int maxRetries,
                             Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
        this.http = http;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token;
        this.userAgent = "DiscordBot (https://camel.apache.org, " + camelVersion + ")";
        this.posts = new PostQueue(this::send, maxRetries, RestClock.SYSTEM);
    }

    /**
     * Asks where the gateway is. It is asked once: the gateway has its own retries. After a rate limit it fails with a
     * {@link RateLimitedException}.
     */
    public CompletableFuture<JsonObject> getGatewayBot() {
        CompletableFuture<JsonObject> result = new CompletableFuture<>();
        try {
            send(request("/gateway/bot", null)).whenComplete((response, failure) -> {
                DiscordAnswer answer = DiscordAnswer.of(response, failure, 0);
                if (answer.error() != null && answer.error().getStatus() == DiscordAnswer.TOO_MANY_REQUESTS) {
                    result.completeExceptionally(new RateLimitedException(answer.error(), answer.retryAfter()));
                } else if (answer.error() != null) {
                    result.completeExceptionally(answer.error());
                } else {
                    result.complete(answer.value());
                }
            });
        } catch (DiscordException e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    /**
     * Posts a message. Unless the payload has one already, a nonce is added, which Discord is asked to enforce, so that
     * sending the request again cannot post the message twice. The posts to one channel are sent one at a time, in the
     * order of the calls, and wait for the rate limits of Discord.
     *
     * @param  channelId                the channel to post to
     * @param  payload                  the message, which is not modified
     * @return                          the created message
     * @throws IllegalArgumentException if the channel ID is not a numeric ID
     */
    public CompletableFuture<JsonObject> createMessage(String channelId, JsonObject payload) {
        DiscordIds.requireId(channelId, "channelId");
        JsonObject message = new JsonObject(payload);
        message.putIfAbsent("nonce", UUID.randomUUID().toString().replace("-", "").substring(0, MAX_NONCE_LENGTH));
        message.put("enforce_nonce", true);
        try {
            return posts.post(channelId, request("/channels/" + channelId + "/messages", message.toJson()));
        } catch (DiscordException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Ends the client: the posts that wait fail, and so do later ones. A post that Discord is already asked for can
     * still finish, as long as the HTTP client lives.
     */
    public void close() {
        posts.close();
    }

    /**
     * @param path the path below the base URL
     * @param body the JSON to post, or null to get
     */
    private HttpRequest request(String path, String body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(requestTimeout)
                    .header("Authorization", "Bot " + token)
                    .header("User-Agent", userAgent);
            if (body != null) {
                request.header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            }
            return request.build();
        } catch (IllegalArgumentException e) {
            // without the cause: its message can hold the value of the Authorization header
            throw new DiscordException(
                    0, 0, "The request to Discord could not be built: check the token and restBaseUrl");
        }
    }

    // never throws; cancelling the returned future ends the request
    private CompletableFuture<HttpResponse<String>> send(HttpRequest request) {
        try {
            CompletableFuture<HttpResponse<String>> exchange
                    = http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // the timeout of the request ends with the headers of the answer, this one also covers its body
            CompletableFuture<HttpResponse<String>> limited
                    = exchange.copy().orTimeout(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
            limited.whenComplete((response, failure) -> {
                if (failure != null) {
                    // releases the connection after a timeout, no effect on a finished exchange
                    exchange.cancel(true);
                }
            });
            return limited;
        } catch (RuntimeException | Error e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
