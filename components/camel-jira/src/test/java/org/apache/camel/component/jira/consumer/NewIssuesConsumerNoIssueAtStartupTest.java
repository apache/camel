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
package org.apache.camel.component.jira.consumer;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import com.atlassian.jira.rest.client.api.SearchRestClient;
import com.atlassian.jira.rest.client.api.UserRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;
import com.atlassian.jira.rest.client.api.domain.User;
import io.atlassian.util.concurrent.Promises;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jira.JiraComponent;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.joda.time.DateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.apache.camel.component.jira.JiraConstants.JIRA;
import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraTestConstants.JIRA_CREDENTIALS;
import static org.apache.camel.component.jira.JiraTestConstants.PROJECT;
import static org.apache.camel.component.jira.Utils.createIssueWithCreationDate;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * No issue matches the JQL when the consumer starts, then more issues than maxResults are created before the first
 * poll: every one of them must be consumed, and the poll must ask for them newest first.
 */
@ExtendWith(MockitoExtension.class)
public class NewIssuesConsumerNoIssueAtStartupTest extends CamelTestSupport {

    private static final int NEW_ISSUES = 60;
    private static final String JQL = "project=" + PROJECT;

    private final DateTime start = DateTime.now().minusHours(2);
    // newest first, as the JQL of the consumer orders them
    private final List<Issue> newIssues = new ArrayList<>();
    private final AtomicBoolean served = new AtomicBoolean();
    private final List<String> pollQueries = new CopyOnWriteArrayList<>();

    @Mock
    private JiraRestClient jiraClient;

    @Mock
    private JiraRestClientFactory jiraRestClientFactory;

    @Mock
    private SearchRestClient searchRestClient;

    @Mock
    private UserRestClient userRestClient;

    @EndpointInject("mock:result")
    private MockEndpoint mockResult;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, jiraRestClientFactory);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        for (int i = NEW_ISSUES; i >= 1; i--) {
            newIssues.add(createIssueWithCreationDate(1000 + i, start.plusMinutes(i)));
        }
        User user = new User(
                null, "admin", null, null, true, null,
                Map.of("48x48", URI.create("")), DateTime.now().getZone().getID());
        when(jiraClient.getSearchClient()).thenReturn(searchRestClient);
        when(jiraClient.getUserClient()).thenReturn(userRestClient);
        when(jiraRestClientFactory.createWithBasicHttpAuthentication(any(), any(), any())).thenReturn(jiraClient);
        when(userRestClient.getUser(any(URI.class))).thenReturn(Promises.promise(user));
        when(searchRestClient.searchJql(any(), any(), any(), any())).then(invocation -> {
            String jql = invocation.getArgument(0);
            int maxPerQuery = invocation.getArgument(1);
            int startAt = invocation.getArgument(2);
            if (maxPerQuery == 1 || jql.startsWith("created >") || served.get()) {
                // the lookup at startup finds no issue, and no issue is created after the newest one
                return Promises.promise(new SearchResult(startAt, maxPerQuery, 0, List.of()));
            }
            pollQueries.add(jql);
            List<Issue> page = new ArrayList<>();
            for (int i = startAt; i < Math.min(startAt + maxPerQuery, NEW_ISSUES); i++) {
                page.add(newIssues.get(i));
            }
            if (startAt + maxPerQuery >= NEW_ISSUES) {
                served.set(true);
            }
            return Promises.promise(new SearchResult(startAt, maxPerQuery, NEW_ISSUES, page));
        });

        CamelContext camelContext = super.createCamelContext();
        camelContext.disableJMX();
        camelContext.addComponent(JIRA, new JiraComponent(camelContext));
        return camelContext;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("jira://newIssues?jiraUrl=" + JIRA_CREDENTIALS + "&jql=" + JQL + "&delay=500")
                        .to(mockResult);
            }
        };
    }

    @Test
    public void everyNewIssueIsConsumed() throws Exception {
        mockResult.expectedMessageCount(NEW_ISSUES);
        // the search returns the newest issue first, the consumer sends the oldest first
        List<Issue> oldestFirst = new ArrayList<>(newIssues);
        Collections.reverse(oldestFirst);
        mockResult.expectedBodiesReceived(oldestFirst.toArray());
        mockResult.assertIsSatisfied();

        assertTrue(pollQueries.stream().allMatch((JQL + " ORDER BY created DESC")::equals),
                "The poll must ask for the issues newest first: " + pollQueries);
    }
}
