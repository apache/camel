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

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import org.apache.camel.component.discord.DiscordException;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * What the outcome of a REST call means: its result, or its error with the time to wait before another attempt, and the
 * rate limits that Discord announces. All times are in milliseconds.
 *
 * @param value       the JSON object that Discord returned, or null after an error
 * @param error       the error, or null
 * @param retryAfter  how long to wait before the request can be sent again, or {@link #NO_RETRY}
 * @param channelWait how long the channel must wait before its next request, or 0
 * @param globalWait  how long all channels must wait before their next request, or 0
 */
record DiscordAnswer(JsonObject value, DiscordException error, long retryAfter, long channelWait, long globalWait) {

    static final long NO_RETRY = -1;

    private static final long DEFAULT_RETRY_AFTER = 1_000;
    /** Longer waits are cut, which makes no difference to posts, as they give up much earlier. */
    private static final double MAX_WAIT_SECONDS = 24 * 60 * 60;
    private static final int TOO_MANY_REQUESTS = 429;
    private static final Set<Integer> RETRIED_SERVER_ERRORS = Set.of(500, 502, 503, 504);

    /**
     * Never throws, so that an odd answer cannot hold up the requests behind it.
     *
     * @param response the answer, or null when there is none
     * @param failure  why there is no answer
     * @param attempt  how many times the request was sent before
     */
    static DiscordAnswer of(HttpResponse<String> response, Throwable failure, int attempt) {
        if (failure != null) {
            return new DiscordAnswer(null, callFailed(failure), NO_RETRY, 0, 0);
        }
        try {
            int status = response.statusCode();
            long channelWait = waitUntilReset(response);
            if (status >= 200 && status < 300) {
                return result(response, channelWait);
            }
            JsonObject body = errorBody(response);
            DiscordException error = error(status, body);
            if (status == TOO_MANY_REQUESTS) {
                long wait = retryAfter(response, body);
                return isGlobal(response, body)
                        ? new DiscordAnswer(null, error, wait, channelWait, wait)
                        : new DiscordAnswer(null, error, wait, Math.max(channelWait, wait), 0);
            }
            // 1 s, 2 s, 4 s ...: the limit of the total wait ends this long before the shift can overflow
            long wait = RETRIED_SERVER_ERRORS.contains(status) ? 1_000L << attempt : NO_RETRY;
            return new DiscordAnswer(null, error, wait, channelWait, 0);
        } catch (RuntimeException | Error e) {
            return new DiscordAnswer(null, callFailed(e), NO_RETRY, 0, 0);
        }
    }

    static Throwable unwrap(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }

    private static DiscordAnswer result(HttpResponse<String> response, long channelWait) {
        int status = response.statusCode();
        DiscordException error;
        try {
            if (Jsoner.deserialize(response.body()) instanceof JsonObject object) {
                return new DiscordAnswer(object, null, NO_RETRY, channelWait, 0);
            }
            error = new DiscordException(status, 0, "Discord returned a body that is not a JSON object");
        } catch (DeserializationException e) {
            error = new DiscordException(status, 0, "Discord returned a body that is not JSON", e);
        }
        return new DiscordAnswer(null, error, NO_RETRY, channelWait, 0);
    }

    private static DiscordException callFailed(Throwable failure) {
        Throwable cause = unwrap(failure);
        String kind = cause instanceof IOException || cause instanceof TimeoutException ? "" : "unexpectedly ";
        return new DiscordException(
                0, 0, "The call to Discord " + kind + "failed (" + cause.getClass().getSimpleName() + ")", cause);
    }

    private static JsonObject errorBody(HttpResponse<String> response) {
        JsonObject body = GatewayFrames.parse(response.body());
        return body != null ? body : new JsonObject();
    }

    private static DiscordException error(int status, JsonObject body) {
        int code = body.get("code") instanceof Number number ? number.intValue() : 0;
        String message = "Discord returned HTTP " + status + (code != 0 ? " (code " + code + ")" : "")
                         + (body.get("message") instanceof String detail ? ": " + detail : "");
        return new DiscordException(status, code, message);
    }

    private static long retryAfter(HttpResponse<String> response, JsonObject body) {
        long wait = millis(body.get("retry_after"));
        if (wait < 0) {
            wait = millis(header(response, "Retry-After"));
        }
        return wait >= 0 ? wait : DEFAULT_RETRY_AFTER;
    }

    private static boolean isGlobal(HttpResponse<String> response, JsonObject body) {
        return Boolean.TRUE.equals(body.get("global")) || "true".equalsIgnoreCase(header(response, "X-RateLimit-Global"))
                || "global".equalsIgnoreCase(header(response, "X-RateLimit-Scope"));
    }

    // 0 unless this answer has used up the limit of the channel
    private static long waitUntilReset(HttpResponse<String> response) {
        boolean usedUp = millis(header(response, "X-RateLimit-Remaining")) == 0;
        return usedUp ? Math.max(0, millis(header(response, "X-RateLimit-Reset-After"))) : 0;
    }

    private static String header(HttpResponse<String> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    // from decimal seconds, as a JSON number or in a header; -1 when there is no usable value
    private static long millis(Object value) {
        if (value == null) {
            return -1;
        }
        try {
            double seconds = Double.parseDouble(value.toString());
            return seconds >= 0 && seconds < Double.POSITIVE_INFINITY
                    ? (long) Math.ceil(Math.min(seconds, MAX_WAIT_SECONDS) * 1000) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
