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
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.function.LongSupplier;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.microsoft.teams.auth.TokenProvider;
import org.apache.camel.component.microsoft.teams.auth.TokenProviders;
import org.apache.camel.component.microsoft.teams.client.GraphClient;
import org.apache.camel.component.microsoft.teams.client.GraphPaths;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Emits the new messages of a channel, read with the delta query of Microsoft Graph. The first poll only records where
 * the channel stands, so the history is not emitted. The delta link is kept in memory: after a restart the consumer
 * starts again from the end of the channel.
 */
public class MicrosoftTeamsConsumer extends ScheduledBatchPollingConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(MicrosoftTeamsConsumer.class);
    private static final String ODATA_NEXT_LINK = "@odata.nextLink";
    private static final String ODATA_DELTA_LINK = "@odata.deltaLink";
    /** How far the clock of this host may be ahead of the clock of Microsoft Graph. */
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    private final MicrosoftTeamsEndpoint endpoint;
    private GraphClient client;
    private HttpClient httpClient;
    private String deltaLink;
    private Instant startedAt;
    /** Whether the channel had no messages yet, so the first delta link could not be read. */
    private boolean emptyChannel;
    /** Messages that were read but not routed yet, oldest first. */
    private final Deque<JsonObject> pending = new ArrayDeque<>();
    /** The message of each exchange of the batch in progress. */
    private final Map<Exchange, JsonObject> batch = new IdentityHashMap<>();
    private boolean throttled;
    private long throttledUntilNanos;
    private LongSupplier nanoTime = System::nanoTime;

    public MicrosoftTeamsConsumer(MicrosoftTeamsEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        MicrosoftTeamsConfiguration configuration = endpoint.getConfiguration();
        TokenProvider tokens = TokenProviders.from(configuration);
        if (tokens == null) {
            throw new IllegalArgumentException(
                    "The consumer needs credentials for Microsoft Graph (accessToken, or clientId, tenantId and"
                                               + " clientSecret or refreshToken): a webhookUrl cannot read messages");
        }
        httpClient = configuration.getHttpClient() != null ? configuration.getHttpClient() : HttpClient.newHttpClient();
        client = new GraphClient(httpClient, configuration.getGraphBaseUrl(), tokens);
        startedAt = Instant.now();
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (httpClient != null && httpClient != endpoint.getConfiguration().getHttpClient()) {
            httpClient.close();
        }
        httpClient = null;
    }

    HttpClient getHttpClient() {
        return httpClient;
    }

    void setNanoTimeSupplier(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    @Override
    protected int poll() throws Exception {
        if (throttled && nanoTime.getAsLong() - throttledUntilNanos < 0) {
            LOG.debug("Microsoft Graph throttled the channel {}: not polling yet", endpoint.getConfiguration().getChannelId());
        } else {
            throttled = false;
            try {
                readNewMessages();
            } catch (MicrosoftTeamsException e) {
                if (e.getStatus() == 429) {
                    throttle(e);
                } else {
                    forgetRejectedDeltaLink(e);
                    throw e;
                }
            }
        }
        forceConsumerAsReady();

        Queue<Exchange> exchanges = new LinkedList<>();
        int max = endpoint.getConfiguration().getMaxMessagesPerPoll();
        while (!pending.isEmpty() && (max <= 0 || exchanges.size() < max)) {
            JsonObject message = pending.poll();
            Exchange exchange = createExchange(message);
            batch.put(exchange, message);
            exchanges.add(exchange);
        }
        if (exchanges.isEmpty()) {
            return 0;
        }
        return processBatch(CastUtils.cast(exchanges));
    }

    private void throttle(MicrosoftTeamsException e) {
        throttled = true;
        throttledUntilNanos = nanoTime.getAsLong() + e.getRetryAfterSeconds() * 1_000_000_000L;
        LOG.warn("Microsoft Graph throttled the poll of the channel {}: waiting {} seconds",
                endpoint.getConfiguration().getChannelId(), e.getRetryAfterSeconds());
    }

    /**
     * Graph answers 410, or a 400 about the delta state, when it no longer accepts the stored delta link. Retrying the
     * same link would fail for ever, so the next poll starts again from the end of the channel. Any other error keeps
     * the link, so that no message is skipped.
     */
    private void forgetRejectedDeltaLink(MicrosoftTeamsException e) {
        if (deltaLink != null && (e.getStatus() == 410 || e.getStatus() == 400 && isAboutDeltaState(e))) {
            LOG.warn("Microsoft Graph rejected the delta link of the channel {} (HTTP {}): starting again from the end of"
                     + " the channel, messages posted in the meantime are not sent",
                    endpoint.getConfiguration().getChannelId(), e.getStatus());
            deltaLink = null;
        }
    }

    private static boolean isAboutDeltaState(MicrosoftTeamsException e) {
        String code = String.valueOf(e.getGraphCode()).toLowerCase(Locale.ROOT);
        // the code is often only BadRequest, and then nothing but the text of the message names the delta token
        return code.startsWith("syncstate") || code.startsWith("resync")
                || String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("deltatoken");
    }

    /**
     * Follows the pages of the delta query to the delta link. Nothing is kept until the last page was read, so a failed
     * page makes the next poll start again from the same place, without loss or duplicates.
     */
    private void readNewMessages() {
        MicrosoftTeamsConfiguration configuration = endpoint.getConfiguration();
        boolean initial = deltaLink == null;
        String url = initial
                ? GraphPaths.channelMessagesDelta(configuration.getTeamId(), configuration.getChannelId()) : deltaLink;
        List<JsonObject> fresh = new ArrayList<>();
        String newDeltaLink = null;
        JsonObject previous = null;
        int pages = 0;
        while (url != null) {
            if (!isPollAllowed()) {
                return;
            }
            JsonObject page;
            try {
                page = client.get(url);
            } catch (MicrosoftTeamsException e) {
                if (initial && pages == 1 && isEmptyChannel(previous, e)) {
                    LOG.debug("The channel {} has no messages yet", configuration.getChannelId());
                    emptyChannel = true;
                    return;
                }
                throw e;
            }
            previous = page;
            pages++;
            if (!initial) {
                collect(page, fresh);
            } else if (emptyChannel) {
                collectSinceStart(page, fresh);
            }
            if (text(page, ODATA_DELTA_LINK) != null) {
                newDeltaLink = text(page, ODATA_DELTA_LINK);
            }
            url = text(page, ODATA_NEXT_LINK);
        }
        if (newDeltaLink == null) {
            LOG.warn("Microsoft Graph returned no delta link for the channel {}: reading it again at the next poll",
                    configuration.getChannelId());
            return;
        }
        deltaLink = newDeltaLink;
        emptyChannel = false;
        fresh.sort(Comparator.comparing(MicrosoftTeamsConsumer::createdAt));
        pending.addAll(fresh);
    }

    private static void collect(JsonObject page, List<JsonObject> into) {
        if (page.get("value") instanceof JsonArray values) {
            for (Object value : values) {
                if (value instanceof JsonObject message && !isRemoved(message)) {
                    into.add(message);
                }
            }
        }
    }

    /**
     * For a channel without messages, Graph answers with an empty first page and then rejects the next link of that
     * page. Its error code is only BadRequest, so this has to match the text of the message. That is fragile: if
     * Microsoft rewords it, the poll of an empty channel fails until this text is updated.
     */
    private static boolean isEmptyChannel(JsonObject firstPage, MicrosoftTeamsException e) {
        return e.getStatus() == 400 && String.valueOf(e.getMessage()).contains("'DeltaToken' not supported")
                && firstPage.get("value") instanceof JsonArray values && values.isEmpty();
    }

    /** Collects the messages of a channel that was empty: they are new, unless they are older than this consumer. */
    private void collectSinceStart(JsonObject page, List<JsonObject> into) {
        List<JsonObject> messages = new ArrayList<>();
        collect(page, messages);
        Instant oldest = startedAt.minus(CLOCK_SKEW);
        messages.stream().filter(message -> createdAt(message).isAfter(oldest)).forEach(into::add);
    }

    private static boolean isRemoved(JsonObject message) {
        return message.containsKey("@removed") || message.get("deletedDateTime") != null;
    }

    private static Instant createdAt(JsonObject message) {
        try {
            return Instant.parse(String.valueOf(message.get("createdDateTime")));
        } catch (DateTimeException e) {
            return Instant.EPOCH;
        }
    }

    private Exchange createExchange(JsonObject message) {
        MicrosoftTeamsConfiguration configuration = endpoint.getConfiguration();
        Exchange exchange = createExchange(true);
        Message in = exchange.getIn();
        in.setBody(Jsoner.serialize(message));
        in.setHeader(MicrosoftTeamsConstants.MESSAGE_ID, text(message, "id"));
        in.setHeader(MicrosoftTeamsConstants.TEAM_ID, configuration.getTeamId());
        in.setHeader(MicrosoftTeamsConstants.CHANNEL_ID, configuration.getChannelId());
        in.setHeader(MicrosoftTeamsConstants.CREATED_DATE_TIME, text(message, "createdDateTime"));
        in.setHeader(MicrosoftTeamsConstants.LAST_MODIFIED_DATE_TIME, text(message, "lastModifiedDateTime"));
        in.setHeader(MicrosoftTeamsConstants.MESSAGE_TEXT, text(message, "body", "content"));
        String author = authorKind(message);
        in.setHeader(MicrosoftTeamsConstants.FROM, text(message, "from", author, "displayName"));
        in.setHeader(MicrosoftTeamsConstants.FROM_ID, text(message, "from", author, "id"));
        return exchange;
    }

    /** The kind of identity that wrote the message: Graph fills only one of them. */
    private static String authorKind(JsonObject message) {
        for (String kind : new String[] { "user", "application" }) {
            if (text(message, "from", kind, "id") != null || text(message, "from", kind, "displayName") != null) {
                return kind;
            }
        }
        return "device";
    }

    private static String text(JsonObject root, String... path) {
        Object current = root;
        for (String key : path) {
            if (!(current instanceof JsonObject object)) {
                return null;
            }
            current = object.get(key);
        }
        return current instanceof String s ? s : null;
    }

    /**
     * A suspended consumer routes no more messages of the batch: they are kept for the next poll, after the resume.
     */
    @Override
    public boolean isBatchAllowed() {
        return super.isBatchAllowed() && !isSuspended();
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        int total = exchanges.size();
        int answer = 0;

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            final Exchange exchange = ObjectHelper.cast(Exchange.class, exchanges.poll());
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            pendingExchanges = total - index - 1;

            AsyncCallback cb = defaultConsumerCallback(exchange, true);
            getAsyncProcessor().process(exchange, cb);
            answer++;
        }

        keepNotRouted(exchanges);
        batch.clear();
        pendingExchanges = 0;
        return answer;
    }

    /** Puts the messages of a batch that ended early back in front of the pending ones, in their order. */
    private void keepNotRouted(Queue<Object> exchanges) {
        List<JsonObject> notRouted = new ArrayList<>();
        Exchange exchange;
        while ((exchange = (Exchange) exchanges.poll()) != null) {
            notRouted.add(batch.get(exchange));
            releaseExchange(exchange, true);
        }
        for (int i = notRouted.size() - 1; i >= 0; i--) {
            pending.addFirst(notRouted.get(i));
        }
        if (!notRouted.isEmpty()) {
            LOG.debug("The batch of the channel {} ended early, {} messages are kept for the next poll",
                    endpoint.getConfiguration().getChannelId(), notRouted.size());
        }
    }
}
