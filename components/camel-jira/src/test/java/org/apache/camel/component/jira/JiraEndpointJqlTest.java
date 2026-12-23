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
package org.apache.camel.component.jira;

import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;
import static org.apache.camel.component.jira.JiraTestConstants.PASSWORD;
import static org.apache.camel.component.jira.JiraTestConstants.TEST_JIRA_URL;
import static org.apache.camel.component.jira.JiraTestConstants.USERNAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * The consumers need the jql option: without it they sent "null" or an empty query to Jira on every poll. The producers
 * do not use it.
 */
public class JiraEndpointJqlTest extends CamelTestSupport {

    private static final String CREDENTIALS = "?jiraUrl=" + TEST_JIRA_URL + "&username=" + USERNAME + "&password=" + PASSWORD;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind(JIRA_REST_CLIENT_FACTORY, mock(JiraRestClientFactory.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "newIssues", "newComments", "watchUpdates" })
    public void consumerWithoutJqlFails(String type) {
        Endpoint endpoint = context.getEndpoint("jira://" + type + CREDENTIALS);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> endpoint.createConsumer(exchange -> {
        }));
        assertEquals("The jql option is required for the " + type + " consumer, for example jql=project=CAMEL",
                e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "newIssues", "newComments", "watchUpdates" })
    public void consumerWithBlankJqlFails(String type) {
        Endpoint endpoint = context.getEndpoint("jira://" + type + CREDENTIALS + "&jql=RAW( )");
        assertThrows(IllegalArgumentException.class, () -> endpoint.createConsumer(exchange -> {
        }));
    }

    @ParameterizedTest
    @ValueSource(strings = { "newIssues", "newComments", "watchUpdates" })
    public void consumerWithJql(String type) throws Exception {
        Endpoint endpoint = context.getEndpoint("jira://" + type + CREDENTIALS + "&jql=project=CAMEL");
        assertNotNull(endpoint.createConsumer(exchange -> {
        }));
    }

    @ParameterizedTest
    @ValueSource(strings = { "fetchIssue", "addComment" })
    public void producerWithoutJql(String type) throws Exception {
        Endpoint endpoint = context.getEndpoint("jira://" + type + CREDENTIALS);
        assertNotNull(endpoint.createProducer());
    }
}
