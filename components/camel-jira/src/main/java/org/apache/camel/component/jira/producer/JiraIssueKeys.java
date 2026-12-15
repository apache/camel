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

import java.util.regex.Pattern;

import org.apache.camel.Exchange;

import static org.apache.camel.component.jira.JiraConstants.ISSUE_KEY;

/**
 * Reads the issue key that the producers send to Jira.
 */
final class JiraIssueKeys {

    /**
     * An issue key such as CAMEL-123 (a project key that starts with a letter and has letters, digits or underscores, a
     * dash and a number), or a numeric issue id such as 10001.
     */
    private static final Pattern ISSUE_KEY_OR_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_]*-[0-9]+|[0-9]+");

    private JiraIssueKeys() {
    }

    /**
     * Returns the value of the CamelJiraIssueKey header.
     *
     * @param  exchange                 the exchange
     * @param  missingMessage           the message of the exception when the header is missing
     * @return                          the issue key or id
     * @throws IllegalArgumentException if the header is missing, or is not an issue key or a numeric issue id
     */
    static String requireIssueKey(Exchange exchange, String missingMessage) {
        String issueKey = exchange.getIn().getHeader(ISSUE_KEY, String.class);
        if (issueKey == null) {
            throw new IllegalArgumentException(missingMessage);
        }
        if (!isIssueKeyOrId(issueKey)) {
            throw new IllegalArgumentException(
                    "The exchange input header named '" + ISSUE_KEY
                                               + "' must be an issue key, such as PROJ-123, or a numeric issue id");
        }
        return issueKey;
    }

    static boolean isIssueKeyOrId(String value) {
        return ISSUE_KEY_OR_ID.matcher(value).matches();
    }
}
