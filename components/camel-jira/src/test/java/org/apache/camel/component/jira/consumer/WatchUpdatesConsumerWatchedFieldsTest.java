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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import com.atlassian.jira.rest.client.api.SearchRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.Priority;
import com.atlassian.jira.rest.client.api.domain.SearchResult;
import io.atlassian.util.concurrent.Promises;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jira.JiraComponent;
import org.apache.camel.component.jira.JiraConstants;
import org.apache.camel.component.jira.JiraEndpoint;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.apache.camel.component.jira.JiraConstants.JIRA;
import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraTestConstants.JIRA_CREDENTIALS;
import static org.apache.camel.component.jira.JiraTestConstants.PROJECT;
import static org.apache.camel.component.jira.Utils.createIssue;
import static org.apache.camel.component.jira.Utils.setPriority;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * The names of the watchedFields option are trimmed, and a name that is not a field of the issue fails when the
 * consumer is created, not in every poll.
 */
@ExtendWith(MockitoExtension.class)
public class WatchUpdatesConsumerWatchedFieldsTest extends CamelTestSupport {

    private final List<Issue> issues = new ArrayList<>();

    @Mock
    private JiraRestClient jiraClient;

    @Mock
    private JiraRestClientFactory jiraRestClientFactory;

    @Mock
    private SearchRestClient searchRestClient;

    @EndpointInject("mock:result")
    private MockEndpoint mockResult;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, jiraRestClientFactory);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        issues.add(createIssue(1L));
        issues.add(createIssue(2L));
        Issue changed = setPriority(issues.get(0), new Priority(null, 4L, "High", null, null, null));
        AtomicInteger searchCount = new AtomicInteger();
        when(jiraClient.getSearchClient()).thenReturn(searchRestClient);
        when(jiraRestClientFactory.createWithBasicHttpAuthentication(any(), any(), any())).thenReturn(jiraClient);
        when(searchRestClient.searchJql(any(), any(), any(), any())).then(invocation -> {
            if (searchCount.incrementAndGet() == 2) {
                issues.set(0, changed);
            }
            return Promises.promise(new SearchResult(0, 50, issues.size(), issues));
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
                from("jira://watchUpdates?jiraUrl=" + JIRA_CREDENTIALS + "&jql=project=" + PROJECT
                     + "&delay=500&watchedFields=RAW(Status, Priority ,)")
                        .to(mockResult);
            }
        };
    }

    @Test
    public void namesWithSpacesAreWatched() throws Exception {
        mockResult.expectedMessageCount(1);
        mockResult.expectedHeaderReceived(JiraConstants.ISSUE_CHANGED, "Priority");
        mockResult.expectedHeaderReceived(JiraConstants.ISSUE_KEY, "TST-1");
        mockResult.assertIsSatisfied();
    }

    @Test
    public void unknownFieldFailsWhenTheConsumerIsCreated() {
        JiraEndpoint endpoint = context.getEndpoint(
                "jira://watchUpdates?jiraUrl=" + JIRA_CREDENTIALS + "&jql=project=" + PROJECT
                                                    + "&watchedFields=Status,priority",
                JiraEndpoint.class);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> endpoint.createConsumer(exchange -> {
                }));
        assertTrue(e.getMessage().contains("priority"), e.getMessage());
    }

    @Test
    public void watchedFieldsAreTrimmed() {
        assertEquals(List.of("Status", "Priority"),
                List.copyOf(WatchUpdatesConsumer.resolveWatchedFields(" Status , Priority,, ").keySet()));
    }
}
