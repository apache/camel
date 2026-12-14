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

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import org.apache.camel.component.microsoft.teams.MicrosoftTeamsException;
import org.apache.camel.component.microsoft.teams.auth.TokenProvider;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * A thin client for the parts of Microsoft Graph that the component uses. It never sends the token to another origin
 * than the one of the base URL, and no message it throws carries a token.
 */
public final class GraphClient {

    public static final int DEFAULT_RETRY_AFTER_SECONDS = 30;
    public static final int MAX_RETRY_AFTER_SECONDS = 3600;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http;
    private final String baseUrl;
    private final URI baseUri;
    private final TokenProvider tokens;

    public GraphClient(HttpClient http, String baseUrl, TokenProvider tokens) {
        this.http = http;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.baseUri = URI.create(this.baseUrl);
        this.tokens = tokens;
    }

    /**
     * @param  urlOrPath an absolute URL of the Graph origin, such as an @odata.nextLink, or a path below the base URL
     * @return           the JSON object of the answer, empty when the answer has no body
     */
    public JsonObject get(String urlOrPath) {
        HttpRequest.Builder request = authorized(urlOrPath).GET();
        return parse(send(request.build(), "Microsoft Graph"));
    }

    public JsonObject post(String urlOrPath, String jsonBody) {
        HttpRequest.Builder request = authorized(urlOrPath)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        return parse(send(request.build(), "Microsoft Graph"));
    }

    /**
     * Posts to a webhook URL, without any authorization header.
     */
    public void postWebhook(String url, String jsonBody) {
        HttpRequest request = HttpRequest.newBuilder(parseWebhookUrl(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        send(request, "The Teams webhook");
    }

    /**
     * Parses the webhook URL. The error never contains the URL, because it carries a secret (the signature).
     */
    public static URI parseWebhookUrl(String url) {
        try {
            URI uri = new URI(url);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null) {
                return uri;
            }
        } catch (URISyntaxException e) {
            // fall through: the message of this exception holds the URL
        }
        throw new MicrosoftTeamsException(0, null, "The webhookUrl is not a valid http or https URL");
    }

    private HttpRequest.Builder authorized(String urlOrPath) {
        return HttpRequest.newBuilder(resolve(urlOrPath))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + tokens.getToken());
    }

    private URI resolve(String urlOrPath) {
        if (urlOrPath.startsWith("http://") || urlOrPath.startsWith("https://")) {
            URI uri = URI.create(urlOrPath);
            if (!sameOrigin(uri, baseUri)) {
                throw new MicrosoftTeamsException(
                        0, null, "Refusing to send the Graph token to an origin other than the one of graphBaseUrl");
            }
            return uri;
        }
        return URI.create(baseUrl + (urlOrPath.startsWith("/") ? "" : "/") + urlOrPath);
    }

    private static boolean sameOrigin(URI a, URI b) {
        return a.getScheme() != null && a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private HttpResponse<String> send(HttpRequest request, String target) {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MicrosoftTeamsException(0, null, "Interrupted while calling " + target, e);
        } catch (IOException e) {
            throw new MicrosoftTeamsException(
                    0, null, "The call to " + target + " failed (" + e.getClass().getSimpleName() + ")", e);
        }
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return response;
        }
        throw error(response, target);
    }

    private static MicrosoftTeamsException error(HttpResponse<String> response, String target) {
        int status = response.statusCode();
        String code = null;
        String detail = null;
        JsonObject body = Jsoner.deserialize(response.body() == null ? "" : response.body(), new JsonObject());
        if (body.get("error") instanceof Map<?, ?> error) {
            code = error.get("code") instanceof String s ? s : null;
            detail = error.get("message") instanceof String s ? s : null;
        }
        String message = target + " returned HTTP " + status + (code != null ? " (" + code + ")" : "")
                         + (detail != null ? ": " + detail : "");
        if (status == 429) {
            return new MicrosoftTeamsException(status, code, message, retryAfter(response));
        }
        return new MicrosoftTeamsException(status, code, message);
    }

    private static int retryAfter(HttpResponse<String> response) {
        int seconds = DEFAULT_RETRY_AFTER_SECONDS;
        String header = response.headers().firstValue("Retry-After").orElse(null);
        if (header != null) {
            try {
                int parsed = Integer.parseInt(header.trim());
                if (parsed > 0) {
                    seconds = parsed;
                }
            } catch (NumberFormatException e) {
                // a date, or garbage: keep the default
            }
        }
        return Math.min(seconds, MAX_RETRY_AFTER_SECONDS);
    }

    private static JsonObject parse(HttpResponse<String> response) {
        String body = response.body();
        if (body == null || body.isBlank()) {
            return new JsonObject();
        }
        try {
            if (Jsoner.deserialize(body) instanceof JsonObject object) {
                return object;
            }
        } catch (DeserializationException e) {
            throw new MicrosoftTeamsException(
                    response.statusCode(), null, "Microsoft Graph returned a body that is not JSON", e);
        }
        throw new MicrosoftTeamsException(response.statusCode(), null, "Microsoft Graph returned a body that is not an object");
    }
}
