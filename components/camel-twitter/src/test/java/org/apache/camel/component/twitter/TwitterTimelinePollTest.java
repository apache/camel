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
package org.apache.camel.component.twitter;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.Consumer;
import org.apache.camel.component.twitter.timeline.TwitterTimelineEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import twitter4j.Twitter;
import twitter4j.TwitterException;
import twitter4j.v1.ListsResources;
import twitter4j.v1.Paging;
import twitter4j.v1.ResponseList;
import twitter4j.v1.Status;
import twitter4j.v1.TimelinesResources;
import twitter4j.v1.TwitterV1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A poll of a timeline must send one request, and take the id of the last tweet from the tweets it routes.
 */
class TwitterTimelinePollTest extends CamelTestSupport {

    private static final String URI = "twitter-timeline:home?consumerKey=a&consumerSecret=b&accessToken=c&accessTokenSecret=d"
                                      + "&startScheduler=false";
    private static final String LIST_URI
            = "twitter-timeline:list?user=camel&list=riders&consumerKey=a&consumerSecret=b&accessToken=c"
              + "&accessTokenSecret=d&startScheduler=false";

    // the ids of the tweets of the timeline
    private final List<Long> timeline = new ArrayList<>();
    // the paging of the requests that were sent
    private final List<Paging> requests = new ArrayList<>();
    // run after a request has been answered, to post a tweet while the consumer is polling
    private Runnable afterRequest = () -> {
    };

    @Test
    void pollSendsOneRequest() throws Exception {
        timeline.add(10L);
        List<Long> routed = new ArrayList<>();
        Consumer consumer = consumer(routed);
        consumer.start();
        try {
            poll(consumer);

            assertEquals(List.of(10L), routed);
            assertEquals(1, requests.size(), "A poll must send one request to the timeline");
        } finally {
            consumer.stop();
        }
    }

    @Test
    void tweetPostedDuringAPollIsRoutedByTheNextPoll() throws Exception {
        timeline.add(10L);
        // tweet 11 is posted right after the first request has been answered
        afterRequest = () -> {
            if (requests.size() == 1) {
                timeline.add(11L);
            }
        };
        List<Long> routed = new ArrayList<>();
        Consumer consumer = consumer(routed);
        consumer.start();
        try {
            poll(consumer);
            assertEquals(List.of(10L), routed);

            poll(consumer);
            assertEquals(List.of(10L, 11L), routed, "The tweet posted during the first poll must not be skipped");
        } finally {
            consumer.stop();
        }
    }

    @Test
    void pollSendsTheCountWithoutNumberOfPages() throws Exception {
        timeline.add(10L);
        List<Long> routed = new ArrayList<>();
        TwitterTimelineEndpoint endpoint = endpoint(URI + "&count=3");
        endpoint.getProperties().setNumberOfPages(null);
        Consumer consumer = consumer(endpoint, routed);
        consumer.start();
        try {
            poll(consumer);
        } finally {
            consumer.stop();
        }

        assertEquals(List.of(10L), routed);
        assertEquals(1, requests.size());
        assertEquals(3, requests.get(0).count, "The count must be sent also without numberOfPages");
        assertEquals(1, requests.get(0).page);
    }

    @Test
    void directConsumerReadsAtStartupAndThenPollsTheNewerTweets() throws Exception {
        timeline.addAll(List.of(10L, 11L));
        List<Long> routed = new ArrayList<>();
        Consumer consumer = consumer(endpoint(URI + "&type=direct"), routed);
        consumer.start();
        try {
            assertEquals(List.of(10L, 11L), routed, "The direct consumer must read the timeline when it starts");

            timeline.add(12L);
            poll(consumer);

            assertEquals(1, requests.size(), "The poll of a direct consumer must send its request");
            assertEquals(11L, requests.get(0).sinceId, "The poll must read only what is newer than the first read");
            assertEquals(List.of(10L, 11L, 12L), routed);
        } finally {
            consumer.stop();
        }
    }

    @Test
    void directListConsumerReadsTheListAtStartup() throws Exception {
        timeline.addAll(List.of(10L, 11L));
        List<Long> routed = new ArrayList<>();
        Consumer consumer = consumer(endpoint(LIST_URI + "&type=direct"), routed);
        consumer.start();
        try {
            assertEquals(List.of(10L, 11L), routed, "The direct consumer must read the list when it starts");
            assertEquals(-1L, requests.get(0).sinceId, "The first read of a direct consumer has no since id");

            timeline.add(12L);
            poll(consumer);

            assertEquals(11L, requests.get(1).sinceId);
            assertEquals(List.of(10L, 11L, 12L), routed);
        } finally {
            consumer.stop();
        }
    }

    private Consumer consumer(List<Long> routed) throws Exception {
        return consumer(endpoint(URI), routed);
    }

    private TwitterTimelineEndpoint endpoint(String uri) throws TwitterException {
        TwitterTimelineEndpoint endpoint = context.getEndpoint(uri, TwitterTimelineEndpoint.class);
        endpoint.getProperties().setTwitter(twitter());
        return endpoint;
    }

    private static Consumer consumer(TwitterTimelineEndpoint endpoint, List<Long> routed) throws Exception {
        return endpoint.createConsumer(exchange -> routed.add(exchange.getIn().getBody(Status.class).getId()));
    }

    /**
     * Runs one poll of the consumer, whose scheduler is not started.
     */
    private static void poll(Consumer consumer) {
        ((Runnable) consumer).run();
    }

    /**
     * A Twitter client whose home timeline and list record the request and return the tweets with an id above since_id,
     * as the API does.
     */
    private Twitter twitter() throws TwitterException {
        TimelinesResources timelines = mock(TimelinesResources.class);
        when(timelines.getHomeTimeline(any(Paging.class)))
                .thenAnswer(invocation -> request(invocation.getArgument(0)));
        // the home timeline without paging, as read by a direct consumer
        when(timelines.getHomeTimeline()).thenAnswer(invocation -> tweets(-1));
        ListsResources lists = mock(ListsResources.class);
        when(lists.getUserListStatuses(any(String.class), any(String.class), any(Paging.class)))
                .thenAnswer(invocation -> request(invocation.getArgument(2)));
        TwitterV1 v1 = mock(TwitterV1.class);
        when(v1.timelines()).thenReturn(timelines);
        when(v1.list()).thenReturn(lists);
        Twitter twitter = mock(Twitter.class);
        when(twitter.v1()).thenReturn(v1);
        return twitter;
    }

    private ResponseList<Status> request(Paging paging) {
        requests.add(paging);
        ResponseList<Status> found = tweets(paging.sinceId);
        afterRequest.run();
        return found;
    }

    @SuppressWarnings("unchecked")
    private ResponseList<Status> tweets(long sinceId) {
        List<Status> found = new ArrayList<>();
        for (long id : timeline) {
            if (id > sinceId) {
                found.add(tweet(id));
            }
        }
        // a response of the API is a list of the tweets
        return mock(ResponseList.class, delegatesTo(found));
    }

    private static Status tweet(long id) {
        Status status = mock(Status.class);
        when(status.getId()).thenReturn(id);
        return status;
    }
}
