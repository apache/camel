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
package org.apache.camel.component.github2.consumer;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.camel.BindToRegistry;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.github2.GitHub2Constants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.kohsuke.github.GHEvent;
import org.kohsuke.github.GHEventInfo;
import org.kohsuke.github.GHIssueComment;
import org.kohsuke.github.GHIssueState;
import org.kohsuke.github.GHObject;
import org.kohsuke.github.GHPullRequest;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GHTag;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.PagedIterable;
import org.kohsuke.github.PagedIterator;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The event, pullRequest, pullRequestComment and tag consumers route only the items that arrive after they started,
 * unless startFromBeginning=true, which routes the items that already exist on the first poll.
 */
class GitHub2ConsumerStartTest extends CamelTestSupport {

    private static final String OPTIONS = "repoOwner=acme&repoName=demo&oauthToken=not-used&initialDelay=0&delay=10";

    // what the (mocked) repository returns; replaced as a whole, so that a poll sees all the new items at once
    private volatile List<GHEventInfo> events = List.of();
    private volatile boolean eventsFail;
    private volatile List<GHPullRequest> pullRequests = List.of();
    private volatile List<GHTag> tags = List.of();
    private final AtomicInteger polls = new AtomicInteger();

    @BindToRegistry(GitHub2Constants.GITHUB_CLIENT)
    private final GitHub github = createGitHub();

    private final List<String> routed = new CopyOnWriteArrayList<>();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                for (String start : List.of("false", "true")) {
                    String suffix = "true".equals(start) ? "-fromBeginning" : "";
                    String options = OPTIONS + "&startFromBeginning=" + start;
                    from("github2:event?" + options).routeId("event" + suffix).autoStartup(false)
                            .process(e -> routed.add(String.valueOf(
                                    e.getMessage().getHeader(GitHub2Constants.GITHUB_EVENT_PAYLOAD, GHEventInfo.class)
                                            .getId())));
                    from("github2:pullRequest?" + options).routeId("pullRequest" + suffix).autoStartup(false)
                            .process(e -> routed.add(
                                    String.valueOf(e.getMessage().getHeader(GitHub2Constants.GITHUB_PULLREQUEST))));
                    from("github2:pullRequestComment?" + options).routeId("pullRequestComment" + suffix)
                            .autoStartup(false)
                            .process(e -> routed.add(
                                    String.valueOf(e.getMessage().getBody(GHIssueComment.class).getId())));
                    from("github2:tag?" + options).routeId("tag" + suffix).autoStartup(false)
                            .process(e -> routed.add(e.getMessage().getBody(GHTag.class).getName()));
                }
            }
        };
    }

    @Test
    void eventsThatExistAtStartAreNotRouted() throws Exception {
        // the API returns the most recent event first
        events = List.of(event(2), event(1));
        context.getRouteController().startRoute("event");
        assertNothingElseIsRouted(List.of());

        events = List.of(event(4), event(3), event(2), event(1));
        awaitRouted(List.of("3", "4"));
        assertNothingElseIsRouted(List.of("3", "4"));
    }

    @Test
    void eventsAfterAStartWithNoEventsAreRouted() throws Exception {
        context.getRouteController().startRoute("event");
        assertNothingElseIsRouted(List.of());

        events = List.of(event(2), event(1));
        awaitRouted(List.of("1", "2"));
        assertNothingElseIsRouted(List.of("1", "2"));
    }

    @Test
    void eventsThatExistAtStartAreRoutedWithStartFromBeginning() throws Exception {
        events = List.of(event(2), event(1));
        context.getRouteController().startRoute("event-fromBeginning");
        awaitRouted(List.of("1", "2"));

        events = List.of(event(3), event(2), event(1));
        awaitRouted(List.of("1", "2", "3"));
        assertNothingElseIsRouted(List.of("1", "2", "3"));
    }

    @Test
    void eventsConsumerFailsToStartWhenTheEventsCannotBeRead() {
        eventsFail = true;

        assertThrows(Exception.class, () -> context.getRouteController().startRoute("event"));
        assertNotEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("event"));
    }

    @Test
    void pullRequestsThatExistAtStartAreNotRouted() throws Exception {
        pullRequests = List.of(pullRequest(2), pullRequest(1));
        context.getRouteController().startRoute("pullRequest");
        assertNothingElseIsRouted(List.of());

        pullRequests = List.of(pullRequest(3), pullRequest(2), pullRequest(1));
        awaitRouted(List.of("3"));
        assertNothingElseIsRouted(List.of("3"));
    }

    @Test
    void pullRequestsThatExistAtStartAreRoutedWithStartFromBeginning() throws Exception {
        pullRequests = List.of(pullRequest(2), pullRequest(1));
        context.getRouteController().startRoute("pullRequest-fromBeginning");
        awaitRouted(List.of("1", "2"));
        assertNothingElseIsRouted(List.of("1", "2"));
    }

    @Test
    void commentsThatExistAtStartAreNotRouted() throws Exception {
        pullRequests = List.of(pullRequest(1, 11, 12));
        context.getRouteController().startRoute("pullRequestComment");
        assertNothingElseIsRouted(List.of());

        pullRequests = List.of(pullRequest(1, 11, 12, 13));
        awaitRouted(List.of("13"));
        assertNothingElseIsRouted(List.of("13"));
    }

    @Test
    void commentsThatExistAtStartAreRoutedWithStartFromBeginning() throws Exception {
        pullRequests = List.of(pullRequest(1, 11, 12));
        context.getRouteController().startRoute("pullRequestComment-fromBeginning");
        awaitRouted(List.of("11", "12"));
        assertNothingElseIsRouted(List.of("11", "12"));
    }

    @Test
    void tagsThatExistAtStartAreNotRouted() throws Exception {
        tags = List.of(tag("v2"), tag("v1"));
        context.getRouteController().startRoute("tag");
        assertNothingElseIsRouted(List.of());

        tags = List.of(tag("v3"), tag("v2"), tag("v1"));
        awaitRouted(List.of("v3"));
        assertNothingElseIsRouted(List.of("v3"));
    }

    @Test
    void tagsThatExistAtStartAreRoutedWithStartFromBeginning() throws Exception {
        tags = List.of(tag("v2"), tag("v1"));
        context.getRouteController().startRoute("tag-fromBeginning");
        awaitRouted(List.of("v1", "v2"));
        assertNothingElseIsRouted(List.of("v1", "v2"));
    }

    private void awaitRouted(List<String> expected) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(expected, routed));
    }

    private void assertNothingElseIsRouted(List<String> expected) {
        // a few more polls: nothing else is routed
        int before = polls.get();
        await().atMost(10, TimeUnit.SECONDS).until(() -> polls.get() >= before + 3);
        assertEquals(expected, routed);
    }

    private GitHub createGitHub() {
        try {
            GHRepository repository = mock(GHRepository.class);
            when(repository.listEvents()).thenAnswer(invocation -> {
                if (eventsFail) {
                    throw new IOException("Simulated: 502 Bad Gateway");
                }
                return paged(() -> events);
            });
            when(repository.getPullRequests(GHIssueState.OPEN)).thenAnswer(invocation -> {
                polls.incrementAndGet();
                return new ArrayList<>(pullRequests);
            });
            when(repository.listTags()).thenAnswer(invocation -> paged(() -> tags));

            GitHub client = mock(GitHub.class);
            when(client.getRepository("acme/demo")).thenReturn(repository);
            return client;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A page iterable over the current content of a list. Every iteration counts as a poll.
     */
    @SuppressWarnings("unchecked")
    private <T> PagedIterable<T> paged(Supplier<List<T>> items) {
        return new PagedIterable<>() {
            @Override
            public PagedIterator<T> _iterator(int pageSize) {
                polls.incrementAndGet();
                Iterator<T> delegate = items.get().iterator();
                PagedIterator<T> iterator = mock(PagedIterator.class);
                when(iterator.hasNext()).thenAnswer(invocation -> delegate.hasNext());
                when(iterator.next()).thenAnswer(invocation -> delegate.next());
                return iterator;
            }
        };
    }

    private static GHEventInfo event(long id) {
        GHEventInfo event = mock(GHEventInfo.class);
        when(event.getId()).thenReturn(id);
        when(event.getType()).thenReturn(GHEvent.PUSH);
        return event;
    }

    private static GHPullRequest pullRequest(int number, long... commentIds) throws IOException {
        GHPullRequest pullRequest = mock(GHPullRequest.class);
        when(pullRequest.getNumber()).thenReturn(number);
        List<GHIssueComment> comments = new ArrayList<>();
        for (long id : commentIds) {
            // a real comment: getId has generated bridge methods, which a mock does not stub reliably
            GHIssueComment comment = new GHIssueComment();
            setField(GHObject.class, comment, "id", id);
            setField(GHIssueComment.class, comment, "owner", pullRequest);
            comments.add(comment);
        }
        when(pullRequest.getComments()).thenReturn(comments);
        return pullRequest;
    }

    private static void setField(Class<?> type, Object target, String name, Object value) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GHTag tag(String name) {
        GHTag tag = mock(GHTag.class);
        when(tag.getName()).thenReturn(name);
        return tag;
    }
}
