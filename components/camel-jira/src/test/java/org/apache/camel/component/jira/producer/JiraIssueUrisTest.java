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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JiraIssueUrisTest {

    @ParameterizedTest
    @CsvSource({
            "https://jira.example.com, https://jira.example.com/rest/api/latest/issue/CAMEL-123",
            "https://jira.example.com/, https://jira.example.com/rest/api/latest/issue/CAMEL-123",
            "https://jira.example.com/jira, https://jira.example.com/jira/rest/api/latest/issue/CAMEL-123",
            "https://jira.example.com/jira/, https://jira.example.com/jira/rest/api/latest/issue/CAMEL-123" })
    void buildsTheUrisOnTheJiraUrlWithItsContextPath(String jiraUrl, String issueUri) {
        assertEquals(URI.create(issueUri), JiraIssueUris.issueUri(jiraUrl, "CAMEL-123"));
        assertEquals(URI.create(issueUri + "/comment"), JiraIssueUris.commentsUri(jiraUrl, "CAMEL-123"));
        assertEquals(URI.create(issueUri + "/worklog"), JiraIssueUris.worklogUri(jiraUrl, "CAMEL-123"));
        assertEquals(URI.create(issueUri + "/attachments"), JiraIssueUris.attachmentsUri(jiraUrl, "CAMEL-123"));
        assertEquals(URI.create(issueUri + "/transitions"), JiraIssueUris.transitionsUri(jiraUrl, "CAMEL-123"));
        assertEquals(URI.create(issueUri + "/watchers"), JiraIssueUris.watchersUri(jiraUrl, "CAMEL-123"));
    }

    @Test
    void keepsThePortAndAcceptsANumericIssueId() {
        assertEquals(URI.create("http://localhost:8080/rest/api/latest/issue/10001/comment"),
                JiraIssueUris.commentsUri("http://localhost:8080", "10001"));
    }
}
