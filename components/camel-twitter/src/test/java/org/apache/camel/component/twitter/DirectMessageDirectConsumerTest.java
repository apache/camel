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
import org.apache.camel.component.twitter.directmessage.TwitterDirectMessageEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import twitter4j.Twitter;
import twitter4j.TwitterException;
import twitter4j.v1.DirectMessage;
import twitter4j.v1.DirectMessageList;
import twitter4j.v1.DirectMessagesResources;
import twitter4j.v1.TwitterV1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * A direct consumer of direct messages reads them when it starts, and its polls then skip what that first read routed.
 */
class DirectMessageDirectConsumerTest extends CamelTestSupport {

    private static final String URI = "twitter-directmessage:camelfriend?consumerKey=a&consumerSecret=b&accessToken=c"
                                      + "&accessTokenSecret=d&startScheduler=false&type=direct";

    // the ids of the direct messages, newest first as the API returns them
    private final List<Long> messages = new ArrayList<>();

    @Test
    void pollsSkipTheDirectMessagesOfTheFirstRead() throws Exception {
        messages.addAll(List.of(20L, 10L));
        List<Long> routed = new ArrayList<>();
        TwitterDirectMessageEndpoint endpoint = context.getEndpoint(URI, TwitterDirectMessageEndpoint.class);
        endpoint.getProperties().setTwitter(twitter());
        Consumer consumer = endpoint.createConsumer(
                exchange -> routed.add(exchange.getIn().getBody(DirectMessage.class).getId()));
        consumer.start();
        try {
            assertEquals(List.of(20L, 10L), routed, "The direct consumer must read the direct messages when it starts");

            poll(consumer);
            assertEquals(List.of(20L, 10L), routed, "The poll must not route the direct messages of the first read again");

            messages.add(0, 30L);
            poll(consumer);
            assertEquals(List.of(20L, 10L, 30L), routed);
        } finally {
            consumer.stop();
        }
    }

    /**
     * A Twitter client that returns all the direct messages on the first page, and an empty second page.
     */
    private Twitter twitter() throws TwitterException {
        DirectMessagesResources resources = mock(DirectMessagesResources.class);
        when(resources.getDirectMessages(anyInt())).thenAnswer(invocation -> page(new ArrayList<>(messagesOf()), "c1"));
        when(resources.getDirectMessages(anyInt(), eq("c1"))).thenAnswer(invocation -> page(new ArrayList<>(), "c2"));
        TwitterV1 v1 = mock(TwitterV1.class);
        when(v1.directMessages()).thenReturn(resources);
        Twitter twitter = mock(Twitter.class);
        when(twitter.v1()).thenReturn(v1);
        return twitter;
    }

    private List<DirectMessage> messagesOf() {
        List<DirectMessage> answer = new ArrayList<>();
        for (long id : messages) {
            DirectMessage message = mock(DirectMessage.class);
            when(message.getId()).thenReturn(id);
            answer.add(message);
        }
        return answer;
    }

    private static DirectMessageList page(List<DirectMessage> found, String nextCursor) {
        DirectMessageList page = mock(DirectMessageList.class, withSettings().defaultAnswer(delegatesTo(found)));
        doReturn(nextCursor).when(page).getNextCursor();
        return page;
    }

    /**
     * Runs one poll of the consumer, whose scheduler is not started.
     */
    private static void poll(Consumer consumer) {
        ((Runnable) consumer).run();
    }
}
