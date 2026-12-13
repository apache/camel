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

/**
 * Builds the URIs of the REST resources of an issue from the jiraUrl of the endpoint, on the same /rest/api/latest base
 * that the Jira client uses for the requests it builds itself, so that every producer sends its requests to the Jira
 * server of the endpoint.
 */
final class JiraIssueUris {

    private static final String ISSUE_PATH = "/rest/api/latest/issue/";

    private JiraIssueUris() {
    }

    /**
     * Returns the URI of the issue, such as https://jira.example.com/jira/rest/api/latest/issue/CAMEL-123.
     *
     * @param  jiraUrl  the URL of the Jira server, with or without a context path and a trailing slash
     * @param  issueKey the issue key or numeric issue id, checked with {@link JiraIssueKeys}
     * @return          the URI of the issue
     */
    static URI issueUri(String jiraUrl, String issueKey) {
        return URI.create(withoutTrailingSlash(jiraUrl) + ISSUE_PATH + issueKey);
    }

    static URI commentsUri(String jiraUrl, String issueKey) {
        return resourceUri(jiraUrl, issueKey, "comment");
    }

    static URI worklogUri(String jiraUrl, String issueKey) {
        return resourceUri(jiraUrl, issueKey, "worklog");
    }

    static URI attachmentsUri(String jiraUrl, String issueKey) {
        return resourceUri(jiraUrl, issueKey, "attachments");
    }

    static URI transitionsUri(String jiraUrl, String issueKey) {
        return resourceUri(jiraUrl, issueKey, "transitions");
    }

    static URI watchersUri(String jiraUrl, String issueKey) {
        return resourceUri(jiraUrl, issueKey, "watchers");
    }

    private static URI resourceUri(String jiraUrl, String issueKey, String resource) {
        return URI.create(withoutTrailingSlash(jiraUrl) + ISSUE_PATH + issueKey + "/" + resource);
    }

    private static String withoutTrailingSlash(String jiraUrl) {
        int end = jiraUrl.length();
        while (end > 0 && jiraUrl.charAt(end - 1) == '/') {
            end--;
        }
        return jiraUrl.substring(0, end);
    }
}
