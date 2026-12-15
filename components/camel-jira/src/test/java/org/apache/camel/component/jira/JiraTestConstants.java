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

public interface JiraTestConstants {

    String KEY = "TST";
    String TEST_JIRA_URL = "https://somerepo.atlassian.net";
    // the base URL in the links of the issues that Jira returns, when the base URL setting of Jira differs from the
    // jiraUrl of the endpoint (another scheme, host, port and context path)
    String JIRA_LINKS_BASE_URL = "http://jira.example.org:8080/jira";
    String PROJECT = "TST";
    String USERNAME = "someguy";
    String PASSWORD = "my_password";
    String JIRA_CREDENTIALS = TEST_JIRA_URL + "&username=" + USERNAME + "&password=" + PASSWORD;
    String WATCHED_COMPONENTS = "Priority,Status,Resolution";
}
