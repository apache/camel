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
package org.apache.camel.component.jira.producer;

import java.net.URI;

import com.atlassian.jira.rest.client.api.IssueRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import com.atlassian.jira.rest.client.api.domain.Comment;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.Resolution;
import com.atlassian.jira.rest.client.api.domain.Status;
import com.atlassian.jira.rest.client.api.domain.input.TransitionInput;
import io.atlassian.util.concurrent.Promises;
import org.apache.camel.CamelContext;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jira.JiraComponent;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.apache.camel.component.jira.JiraConstants.ISSUE_KEY;
import static org.apache.camel.component.jira.JiraConstants.ISSUE_TRANSITION_ID;
import static org.apache.camel.component.jira.JiraConstants.JIRA;
import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraTestConstants.JIRA_CREDENTIALS;
import static org.apache.camel.component.jira.JiraTestConstants.JIRA_LINKS_BASE_URL;
import static org.apache.camel.component.jira.JiraTestConstants.KEY;
import static org.apache.camel.component.jira.JiraTestConstants.TEST_JIRA_URL;
import static org.apache.camel.component.jira.Utils.createIssue;
import static org.apache.camel.component.jira.Utils.createIssueWithLinksBaseUrl;
import static org.apache.camel.component.jira.Utils.transitionIssueDone;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class TransitionIssueProducerTest extends CamelTestSupport {

    @Mock
    private JiraRestClient jiraClient;

    @Mock
    private JiraRestClientFactory jiraRestClientFactory;

    @Mock
    private IssueRestClient issueRestClient;

    @Produce("direct:start")
    private ProducerTemplate template;

    @EndpointInject("mock:result")
    private MockEndpoint mockResult;

    private Issue issue;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, jiraRestClientFactory);
    }

    public void setMocks() {
        when(jiraRestClientFactory.createWithBasicHttpAuthentication(any(), any(), any())).thenReturn(jiraClient);
        when(jiraClient.getIssueClient()).thenReturn(issueRestClient);

        issue = createIssue(1);
        when(issueRestClient.getIssue(any())).then(inv -> Promises.promise(issue));
        when(issueRestClient.transition(any(URI.class), any(TransitionInput.class))).then(inv -> {
            URI doneStatusUri = URI.create(TEST_JIRA_URL + "/rest/api/2/status/1");
            URI doneResolutionUri = URI.create(TEST_JIRA_URL + "/rest/api/2/resolution/31");
            Status status = new Status(doneStatusUri, 1L, "Done", "Done", null, null);
            Resolution resolution = new Resolution(doneResolutionUri, 31L, "Resolution", "Resolution");
            issue = transitionIssueDone(issue, status, resolution);
            return Promises.promise(null);
        });
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        setMocks();
        CamelContext camelContext = super.createCamelContext();
        camelContext.disableJMX();
        JiraComponent component = new JiraComponent(camelContext);
        camelContext.addComponent(JIRA, component);
        return camelContext;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .setHeader(ISSUE_KEY, () -> KEY + "-1")
                        .setHeader(ISSUE_TRANSITION_ID, () -> 3)
                        .to("jira://transitionIssue?jiraUrl=" + JIRA_CREDENTIALS)
                        .to(mockResult);
            }
        };
    }

    @Test
    public void verifyTransition() throws InterruptedException {
        template.sendBody(null);
        Issue retrievedIssue = issueRestClient.getIssue(issue.getKey()).claim();
        assertEquals(issue, retrievedIssue);
        assertEquals(issue.getStatus(), retrievedIssue.getStatus());
        assertEquals(issue.getResolution(), retrievedIssue.getResolution());
        mockResult.expectedMessageCount(1);
        mockResult.assertIsSatisfied();
    }

    @Test
    public void transitionAndCommentUseConfiguredJiraUrl() throws InterruptedException {
        // the links in the issue that Jira returns use another base URL than the jiraUrl of the endpoint
        issue = createIssueWithLinksBaseUrl(1, JIRA_LINKS_BASE_URL);
        when(issueRestClient.addComment(any(URI.class), any(Comment.class))).thenReturn(Promises.promise(null));
        mockResult.expectedMessageCount(1);

        Exchange exchange = template.send(e -> e.getIn().setBody("A comment on the transition"));

        String issueUri = TEST_JIRA_URL + "/rest/api/latest/issue/" + KEY + "-1";
        ArgumentCaptor<URI> transitionsUri = ArgumentCaptor.forClass(URI.class);
        verify(issueRestClient).transition(transitionsUri.capture(), any(TransitionInput.class));
        assertEquals(URI.create(issueUri + "/transitions"), transitionsUri.getValue());
        ArgumentCaptor<URI> commentsUri = ArgumentCaptor.forClass(URI.class);
        verify(issueRestClient).addComment(commentsUri.capture(), any(Comment.class));
        assertEquals(URI.create(issueUri + "/comment"), commentsUri.getValue());
        assertNull(exchange.getException());
        mockResult.assertIsSatisfied();
    }
}
