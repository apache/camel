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
package org.apache.camel.component.microsoft.teams;

import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The consumer is polled by hand (the scheduler is parked with a huge initialDelay), so the tests are deterministic.
 */
public class MicrosoftTeamsConsumerTest {

    private static final String DELTA_PATH = "/v1.0/teams/team1/channels/chan1/messages/delta";

    private record Received(String body, Map<String, Object> headers) {
    }

    private MockGraphServer server;
    private CamelContext context;
    private final Map<String, MockGraphServer.Response> pages = new ConcurrentHashMap<>();
    private final List<Received> received = new ArrayList<>();
    private final AtomicLong nanos = new AtomicLong();

    @BeforeEach
    public void start() throws Exception {
        server = new MockGraphServer();
        server.respondWith(request -> pages.getOrDefault(request.uri(), new MockGraphServer.Response(404, "{}")));
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    public void stop() throws Exception {
        context.stop();
        server.close();
    }

    private static String message(String id, String created, String text, String extra) {
        return "{\"id\":\"" + id + "\",\"createdDateTime\":\"" + created + "\",\"from\":{\"user\":{\"displayName\":\"Ann\"}},"
               + "\"body\":{\"contentType\":\"text\",\"content\":\"" + text + "\"}" + extra + "}";
    }

    private static String message(String id, String created) {
        return message(id, created, "text " + id, "");
    }

    private String page(String nextLink, String deltaLink, String... messages) {
        StringBuilder json = new StringBuilder("{\"value\":[").append(String.join(",", messages)).append("]");
        if (nextLink != null) {
            json.append(",\"@odata.nextLink\":\"").append(server.origin()).append(nextLink).append("\"");
        }
        if (deltaLink != null) {
            json.append(",\"@odata.deltaLink\":\"").append(server.origin()).append(deltaLink).append("\"");
        }
        return json.append("}").toString();
    }

    private void serve(String uri, String json) {
        pages.put(uri, new MockGraphServer.Response(200, json));
    }

    private MicrosoftTeamsConsumer consumer(String options) throws Exception {
        String uri = "microsoft-teams:team1/chan1?accessToken=tok&initialDelay=3600000&graphBaseUrl="
                     + server.graphBaseUrl() + options;
        MicrosoftTeamsEndpoint endpoint = context.getEndpoint(uri, MicrosoftTeamsEndpoint.class);
        MicrosoftTeamsConsumer consumer = (MicrosoftTeamsConsumer) endpoint.createConsumer(exchange -> received
                .add(new Received(exchange.getIn().getBody(String.class), new HashMap<>(exchange.getIn().getHeaders()))));
        consumer.setNanoTimeSupplier(nanos::get);
        consumer.start();
        return consumer;
    }

    private List<Object> ids() {
        return received.stream().map(r -> r.headers().get(MicrosoftTeamsConstants.MESSAGE_ID)).toList();
    }

    /** Serves a first poll that only establishes the delta link D1. */
    private void primedWithHistory() {
        serve(DELTA_PATH, page("/v1.0/page2", null, message("old1", "2026-01-01T09:00:00.000Z")));
        serve("/v1.0/page2", page(null, "/v1.0/delta?token=D1", message("old2", "2026-01-01T09:00:01.000Z")));
    }

    @Test
    public void firstPollReturnsNothingButStoresLink() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");

        assertThat(consumer.poll()).isZero();

        assertThat(received).isEmpty();
        assertThat(server.requests()).extracting(MockGraphServer.Request::uri)
                .containsExactly(DELTA_PATH, "/v1.0/page2");
    }

    @Test
    public void secondPollEmitsOnlyNewMessagesAndMovesTheLink() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("m1", "2026-01-01T10:00:00.000Z"), message("m2", "2026-01-01T10:00:01.000Z")));
        serve("/v1.0/delta?token=D2", page(null, "/v1.0/delta?token=D3"));
        MicrosoftTeamsConsumer consumer = consumer("");

        consumer.poll();
        assertThat(consumer.poll()).isEqualTo(2);
        assertThat(consumer.poll()).isZero();

        assertThat(ids()).containsExactly("m1", "m2");
        assertThat(server.requests()).extracting(MockGraphServer.Request::uri)
                .endsWith("/v1.0/delta?token=D1", "/v1.0/delta?token=D2");
    }

    @Test
    public void messagesAreEmittedOldestFirst() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("newer", "2026-01-01T10:00:05.000Z"), message("older", "2026-01-01T10:00:01.5Z")));
        MicrosoftTeamsConsumer consumer = consumer("");

        consumer.poll();
        consumer.poll();

        assertThat(ids()).containsExactly("older", "newer");
    }

    @Test
    public void deletedMessagesAreSkipped() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("gone", "2026-01-01T10:00:00.000Z", "x", ",\"deletedDateTime\":\"2026-01-01T10:05:00Z\""),
                "{\"id\":\"removed\",\"@removed\":{\"reason\":\"deleted\"}}",
                message("kept", "2026-01-01T10:00:02.000Z")));
        MicrosoftTeamsConsumer consumer = consumer("");

        consumer.poll();
        consumer.poll();

        assertThat(ids()).containsExactly("kept");
    }

    @Test
    public void headersAndBodyArePopulated() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("m1", "2026-01-01T10:00:00.000Z", "hello", "")));
        MicrosoftTeamsConsumer consumer = consumer("");

        consumer.poll();
        consumer.poll();

        Received first = received.get(0);
        assertThat(first.headers()).containsEntry(MicrosoftTeamsConstants.MESSAGE_ID, "m1")
                .containsEntry(MicrosoftTeamsConstants.TEAM_ID, "team1")
                .containsEntry(MicrosoftTeamsConstants.CHANNEL_ID, "chan1")
                .containsEntry(MicrosoftTeamsConstants.FROM, "Ann")
                .containsEntry(MicrosoftTeamsConstants.CREATED_DATE_TIME, "2026-01-01T10:00:00.000Z")
                .containsEntry(MicrosoftTeamsConstants.MESSAGE_TEXT, "hello");
        assertThat(first.body()).contains("\"id\":\"m1\"").contains("hello");
    }

    @Test
    public void maxMessagesPerPollKeepsTheRestForTheNextPoll() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("m1", "2026-01-01T10:00:00.000Z"), message("m2", "2026-01-01T10:00:01.000Z"),
                message("m3", "2026-01-01T10:00:02.000Z")));
        serve("/v1.0/delta?token=D2", page(null, "/v1.0/delta?token=D3"));
        MicrosoftTeamsConsumer consumer = consumer("&maxMessagesPerPoll=2");

        consumer.poll();
        assertThat(consumer.poll()).isEqualTo(2);
        assertThat(ids()).containsExactly("m1", "m2");
        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(ids()).containsExactly("m1", "m2", "m3");
    }

    @Test
    public void throttleSkipsPollsUntilRetryAfter() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1", new MockGraphServer.Response(429, "{}", "2"));
        int before = server.requests().size();

        assertThat(consumer.poll()).isZero();
        assertThat(server.requests()).hasSize(before + 1);
        nanos.addAndGet(1_000_000_000L);
        assertThat(consumer.poll()).isZero();
        assertThat(server.requests()).hasSize(before + 1);

        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2", message("m1", "2026-01-01T10:00:00.000Z")));
        nanos.addAndGet(1_500_000_000L);
        assertThat(consumer.poll()).isEqualTo(1);
    }

    @Test
    public void throttleWithoutRetryAfterWaitsThirtySeconds() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1", new MockGraphServer.Response(429, "{}"));
        consumer.poll();
        int before = server.requests().size();

        nanos.addAndGet(29_000_000_000L);
        consumer.poll();
        assertThat(server.requests()).hasSize(before);
        nanos.addAndGet(2_000_000_000L);
        consumer.poll();
        assertThat(server.requests()).hasSize(before + 1);
    }

    @Test
    public void otherErrorsAreThrownAndTheLinkIsKept() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1", new MockGraphServer.Response(500, "oops"));

        assertThatThrownBy(consumer::poll).isInstanceOfSatisfying(MicrosoftTeamsException.class,
                e -> assertThat(e.getStatus()).isEqualTo(500));
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2", message("m1", "2026-01-01T10:00:00.000Z")));

        assertThat(consumer.poll()).isEqualTo(1);
    }

    @Test
    public void failedPageDoesNotLoseOrDuplicateMessages() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        serve("/v1.0/delta?token=D1", page("/v1.0/pageB", null, message("m1", "2026-01-01T10:00:00.000Z")));
        pages.put("/v1.0/pageB", new MockGraphServer.Response(503, "down"));

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
        assertThat(received).isEmpty();
        serve("/v1.0/pageB", page(null, "/v1.0/delta?token=D2", message("m2", "2026-01-01T10:00:01.000Z")));

        consumer.poll();
        assertThat(ids()).containsExactly("m1", "m2");
    }

    @Test
    public void messagesNotRoutedBecauseOfASuspendAreKeptForTheNextPoll() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("m1", "2026-01-01T10:00:00.000Z"), message("m2", "2026-01-01T10:00:01.000Z")));
        serve("/v1.0/delta?token=D2", page(null, "/v1.0/delta?token=D3"));
        String uri = "microsoft-teams:team1/chan1?accessToken=tok&initialDelay=3600000&graphBaseUrl="
                     + server.graphBaseUrl();
        MicrosoftTeamsConsumer[] holder = new MicrosoftTeamsConsumer[1];
        MicrosoftTeamsConsumer consumer = (MicrosoftTeamsConsumer) context.getEndpoint(uri, MicrosoftTeamsEndpoint.class)
                .createConsumer(exchange -> {
                    received.add(
                            new Received(exchange.getIn().getBody(String.class), new HashMap<>(exchange.getIn().getHeaders())));
                    holder[0].suspend();
                });
        holder[0] = consumer;
        consumer.start();

        consumer.poll();
        consumer.poll();
        assertThat(ids()).containsExactly("m1");
        consumer.resume();
        consumer.poll();

        assertThat(ids()).containsExactly("m1", "m2");
    }

    @Test
    public void consumerNeedsGraphCredentials() throws Exception {
        MicrosoftTeamsEndpoint endpoint = context.getEndpoint("microsoft-teams:team1/chan1?webhookUrl=RAW(http://x/y)",
                MicrosoftTeamsEndpoint.class);

        assertThatThrownBy(() -> endpoint.createConsumer(exchange -> {
        }).start()).hasMessageContaining("Microsoft Graph");
    }

    @Test
    public void stopClosesTheHttpClientThatTheConsumerCreated() throws Exception {
        MicrosoftTeamsConsumer consumer = consumer("");
        HttpClient first = consumer.getHttpClient();

        consumer.stop();
        assertThat(first.isTerminated()).isTrue();
        consumer.start();

        assertThat(consumer.getHttpClient()).isNotSameAs(first);
        assertThat(consumer.getHttpClient().isTerminated()).isFalse();
    }

    @Test
    public void stopLeavesTheHttpClientOfTheUserOpen() throws Exception {
        try (HttpClient own = HttpClient.newHttpClient()) {
            context.getRegistry().bind("own", own);
            MicrosoftTeamsConsumer consumer = consumer("&httpClient=#own");
            assertThat(consumer.getHttpClient()).isSameAs(own);

            consumer.stop();

            assertThat(own.isTerminated()).isFalse();
        }
    }

    @Test
    public void defaultDelayIsSixtySeconds() throws Exception {
        MicrosoftTeamsConsumer consumer = consumer("");

        assertThat(consumer.getDelay()).isEqualTo(60_000L);
    }

    @Test
    public void delayOptionReachesTheScheduler() throws Exception {
        MicrosoftTeamsConsumer consumer = consumer("&delay=5000");

        assertThat(consumer.getDelay()).isEqualTo(5000L);
    }

    @Test
    public void goneDeltaLinkMakesTheNextPollStartAgainFromTheEnd() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1", new MockGraphServer.Response(410, "{\"error\":{\"code\":\"syncStateNotFound\"}}"));

        assertThatThrownBy(consumer::poll).isInstanceOfSatisfying(MicrosoftTeamsException.class,
                e -> assertThat(e.getStatus()).isEqualTo(410));
        serve(DELTA_PATH, page(null, "/v1.0/delta?token=D9", message("old3", "2026-01-01T09:30:00.000Z")));
        serve("/v1.0/delta?token=D9", page(null, "/v1.0/delta?token=D10", message("m1", "2026-01-01T10:00:00.000Z")));

        assertThat(consumer.poll()).isZero();
        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(ids()).containsExactly("m1");
    }

    @Test
    public void rejectedDeltaLinkWithBadRequestAlsoStartsAgain() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1",
                new MockGraphServer.Response(400, "{\"error\":{\"code\":\"syncStateNotFound\"}}"));

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
        serve(DELTA_PATH, page(null, "/v1.0/delta?token=D9"));
        serve("/v1.0/delta?token=D9", page(null, "/v1.0/delta?token=D10", message("m1", "2026-01-01T10:00:00.000Z")));

        consumer.poll();
        assertThat(consumer.poll()).isEqualTo(1);
    }

    @Test
    public void badRequestThatNamesTheDeltaTokenAlsoStartsAgain() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1", new MockGraphServer.Response(400, UNSUPPORTED_DELTA_TOKEN));

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
        serve(DELTA_PATH, page(null, "/v1.0/delta?token=D9"));
        serve("/v1.0/delta?token=D9", page(null, "/v1.0/delta?token=D10", message("m1", "2026-01-01T10:00:00.000Z")));

        consumer.poll();
        assertThat(consumer.poll()).isEqualTo(1);
    }

    @Test
    public void unrelatedBadRequestKeepsTheDeltaLink() throws Exception {
        primedWithHistory();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();
        pages.put("/v1.0/delta?token=D1",
                new MockGraphServer.Response(400, "{\"error\":{\"code\":\"BadRequest\",\"message\":\"nope\"}}"));

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2", message("m1", "2026-01-01T10:00:00.000Z")));

        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(ids()).containsExactly("m1");
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    public void maxMessagesPerPollOfZeroOrLessMeansNoLimit(int max) throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                message("m1", "2026-01-01T10:00:00.000Z"), message("m2", "2026-01-01T10:00:01.000Z")));
        MicrosoftTeamsConsumer consumer = consumer("&maxMessagesPerPoll=" + max);

        consumer.poll();

        assertThat(consumer.poll()).isEqualTo(2);
    }

    @Test
    public void authorIdAndLastModifiedTimeAreHeaders() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                "{\"id\":\"m1\",\"createdDateTime\":\"2026-01-01T10:00:00.000Z\","
                                                                         + "\"lastModifiedDateTime\":\"2026-01-01T10:02:00.000Z\","
                                                                         + "\"from\":{\"user\":null,\"application\":{\"id\":\"app-7\","
                                                                         + "\"displayName\":\"Bot\"}}}"));
        MicrosoftTeamsConsumer consumer = consumer("");

        consumer.poll();
        consumer.poll();

        assertThat(received.get(0).headers()).containsEntry("CamelMicrosoftTeamsFrom", "Bot")
                .containsEntry("CamelMicrosoftTeamsFromId", "app-7")
                .containsEntry("CamelMicrosoftTeamsLastModifiedDateTime", "2026-01-01T10:02:00.000Z");
    }

    @Test
    public void fieldsOfTheWrongTypeDoNotBreakThePoll() throws Exception {
        primedWithHistory();
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2",
                "{\"id\":{\"x\":1},\"createdDateTime\":5,\"body\":\"flat\"}",
                message("m2", "2026-01-01T10:00:01.000Z")));
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();

        assertThat(consumer.poll()).isEqualTo(2);
        assertThat(ids()).containsExactly(null, "m2");
    }

    private static final String UNSUPPORTED_DELTA_TOKEN
            = "{\"error\":{\"code\":\"BadRequest\",\"message\":\"Parameter 'DeltaToken' not supported for this request.\"}}";

    /** What Microsoft Graph answers for a channel without messages: an empty page whose next link it rejects. */
    private void emptyChannel() {
        serve(DELTA_PATH, page("/v1.0/empty-next", null));
        pages.put("/v1.0/empty-next", new MockGraphServer.Response(400, UNSUPPORTED_DELTA_TOKEN));
    }

    @Test
    public void emptyChannelDoesNotFailAndItsFirstMessagesAreEmitted() throws Exception {
        emptyChannel();
        MicrosoftTeamsConsumer consumer = consumer("");
        assertThat(consumer.poll()).isZero();
        assertThat(consumer.poll()).isZero();

        serve(DELTA_PATH, page("/v1.0/next", null, message("first", Instant.now().toString())));
        serve("/v1.0/next", page(null, "/v1.0/delta?token=D1"));
        serve("/v1.0/delta?token=D1", page(null, "/v1.0/delta?token=D2"));

        assertThat(consumer.poll()).isEqualTo(1);
        assertThat(consumer.poll()).isZero();
        assertThat(ids()).containsExactly("first");
    }

    @Test
    public void messagesOlderThanTheConsumerAreNotEmittedAfterAnEmptyPage() throws Exception {
        emptyChannel();
        MicrosoftTeamsConsumer consumer = consumer("");
        consumer.poll();

        primedWithHistory();

        assertThat(consumer.poll()).isZero();
        assertThat(received).isEmpty();
    }

    @Test
    public void rejectedNextLinkAfterMessagesIsStillAnError() throws Exception {
        serve(DELTA_PATH, page("/v1.0/empty-next", null, message("old1", "2026-01-01T09:00:00.000Z")));
        pages.put("/v1.0/empty-next", new MockGraphServer.Response(400, UNSUPPORTED_DELTA_TOKEN));
        MicrosoftTeamsConsumer consumer = consumer("");

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
    }

    @Test
    public void otherBadRequestAfterAnEmptyPageIsStillAnError() throws Exception {
        serve(DELTA_PATH, page("/v1.0/empty-next", null));
        pages.put("/v1.0/empty-next", new MockGraphServer.Response(400, "{\"error\":{\"message\":\"nope\"}}"));
        MicrosoftTeamsConsumer consumer = consumer("");

        assertThatThrownBy(consumer::poll).isInstanceOf(MicrosoftTeamsException.class);
    }
}
