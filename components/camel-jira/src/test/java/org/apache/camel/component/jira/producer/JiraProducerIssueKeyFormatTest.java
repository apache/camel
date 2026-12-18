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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import com.atlassian.jira.rest.client.api.IssueRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import com.atlassian.jira.rest.client.api.domain.Issue;
import io.atlassian.util.concurrent.Promises;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jira.JiraComponent;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.apache.camel.component.jira.JiraConstants.ISSUE_KEY;
import static org.apache.camel.component.jira.JiraConstants.ISSUE_TRANSITION_ID;
import static org.apache.camel.component.jira.JiraConstants.ISSUE_WATCHERS_ADD;
import static org.apache.camel.component.jira.JiraConstants.JIRA;
import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraConstants.MINUTES_SPENT;
import static org.apache.camel.component.jira.JiraTestConstants.JIRA_CREDENTIALS;
import static org.apache.camel.component.jira.Utils.createIssue;
import static org.apache.camel.test.junit6.TestSupport.assertStringContains;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * The producers send the issue key to Jira only when it is an issue key (PROJ-123) or a numeric issue id.
 */
@ExtendWith(MockitoExtension.class)
class JiraProducerIssueKeyFormatTest extends CamelTestSupport {

    private static final String[] TYPES = {
            "addComment", "addWorkLog", "attach", "deleteIssue", "fetchComments", "fetchIssue", "transitionIssue",
            "updateIssue", "watchers" };

    private Issue issue;

    @Mock
    private JiraRestClient jiraClient;
    @Mock
    private JiraRestClientFactory jiraRestClientFactory;
    @Mock
    private IssueRestClient issueRestClient;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, jiraRestClientFactory);
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        issue = createIssue(10001L);
        lenient().when(jiraRestClientFactory.createWithBasicHttpAuthentication(any(), any(), any())).thenReturn(jiraClient);
        lenient().when(jiraClient.getIssueClient()).thenReturn(issueRestClient);
        lenient().when(issueRestClient.getIssue(anyString())).thenReturn(Promises.promise(issue));

        CamelContext camelContext = super.createCamelContext();
        camelContext.disableJMX();
        camelContext.addComponent(JIRA, new JiraComponent(camelContext));
        return camelContext;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "addComment", "addWorkLog", "attach", "deleteIssue", "fetchComments", "fetchIssue", "transitionIssue",
            "updateIssue", "watchers" })
    void eachProducerFailsForAValueThatIsNotAnIssueKey(String type) {
        assertNotSent(type, "A-1/x");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "A/B", "..", "A-1 x", "A-1;x", "A-1?x", "%41-1", "A-1\\x" })
    void failsForEachValueThatIsNotAnIssueKey(String issueKey) {
        assertNotSent("fetchIssue", issueKey);
    }

    @Test
    void acceptsANumericIssueId() {
        Exchange exchange = send("fetchIssue", "10001");

        assertNull(exchange.getException());
        assertSame(issue, exchange.getMessage().getBody());
        verify(issueRestClient).getIssue("10001");
    }

    private void assertNotSent(String type, String issueKey) {
        Exchange exchange = send(type, issueKey);

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, exchange.getException());
        assertStringContains(cause.getMessage(), ISSUE_KEY);
        verifyNoInteractions(issueRestClient);
    }

    private Exchange send(String type, String issueKey) {
        // the other headers and the body that each type needs, so that only the issue key can fail the exchange
        Map<String, Object> headers = new HashMap<>();
        headers.put(ISSUE_KEY, issueKey);
        headers.put(MINUTES_SPENT, 10);
        headers.put(ISSUE_TRANSITION_ID, 3);
        headers.put(ISSUE_WATCHERS_ADD, "someone");
        headers.put(Exchange.FILE_NAME, "attachment.txt");
        Object body = "attach".equals(type)
                ? new ByteArrayInputStream("content".getBytes(StandardCharsets.UTF_8)) : "A comment";

        return template.request("direct:" + type, e -> {
            e.getIn().setBody(body);
            e.getIn().setHeaders(headers);
        });
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                for (String type : TYPES) {
                    from("direct:" + type).to("jira://" + type + "?jiraUrl=" + JIRA_CREDENTIALS);
                }
            }
        };
    }
}
