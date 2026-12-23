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
import java.util.List;
import java.util.Map;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import com.atlassian.jira.rest.client.api.SearchRestClient;
import com.atlassian.jira.rest.client.api.UserRestClient;
import com.atlassian.jira.rest.client.api.domain.SearchResult;
import com.atlassian.jira.rest.client.api.domain.User;
import io.atlassian.util.concurrent.Promises;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jira.JiraComponent;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.joda.time.DateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.apache.camel.component.jira.JiraConstants.JIRA;
import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraTestConstants.PASSWORD;
import static org.apache.camel.component.jira.JiraTestConstants.PROJECT;
import static org.apache.camel.component.jira.JiraTestConstants.USERNAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A Jira under a context path: the newIssues consumer must look up the current user under that context path too.
 */
@ExtendWith(MockitoExtension.class)
public class NewIssuesConsumerContextPathTest extends CamelTestSupport {

    private static final String JIRA_URL = "https://jira.example.com/jira";

    @Mock
    private JiraRestClient jiraClient;

    @Mock
    private JiraRestClientFactory jiraRestClientFactory;

    @Mock
    private SearchRestClient searchRestClient;

    @Mock
    private UserRestClient userRestClient;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, jiraRestClientFactory);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        User user = new User(
                null, "admin", null, null, true, null,
                Map.of("48x48", URI.create("")), DateTime.now().getZone().getID());
        when(jiraClient.getSearchClient()).thenReturn(searchRestClient);
        when(jiraClient.getUserClient()).thenReturn(userRestClient);
        when(jiraRestClientFactory.createWithBasicHttpAuthentication(any(), any(), any())).thenReturn(jiraClient);
        when(searchRestClient.searchJql(any(), any(), any(), any()))
                .thenReturn(Promises.promise(new SearchResult(0, 50, 0, List.of())));
        when(userRestClient.getUser(any(URI.class))).thenReturn(Promises.promise(user));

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
                from("jira://newIssues?jiraUrl=" + JIRA_URL + "&username=" + USERNAME + "&password=" + PASSWORD
                     + "&jql=project=" + PROJECT + "&delay=500")
                        .to("mock:result");
            }
        };
    }

    @Test
    public void userIsLookedUpUnderTheContextPath() {
        verify(userRestClient).getUser(URI.create(JIRA_URL + "/rest/api/latest/myself"));
    }

    @Test
    public void myselfUri() {
        URI expected = URI.create(JIRA_URL + "/rest/api/latest/myself");
        assertEquals(expected, NewIssuesConsumer.myselfUri(JIRA_URL));
        assertEquals(expected, NewIssuesConsumer.myselfUri(JIRA_URL + "/"));
        assertEquals(URI.create("https://jira.example.com/rest/api/latest/myself"),
                NewIssuesConsumer.myselfUri("https://jira.example.com"));
        assertEquals(URI.create("https://jira.example.com/rest/api/latest/myself"),
                NewIssuesConsumer.myselfUri("https://jira.example.com/"));
    }
}
