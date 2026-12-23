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

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.atlassian.jira.rest.client.api.domain.Issue;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.component.jira.JiraConstants;
import org.apache.camel.component.jira.JiraEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WatchUpdatesConsumer extends AbstractJiraConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(WatchUpdatesConsumer.class);
    final HashMap<Long, Issue> watchedIssues = new HashMap<>();
    // the getter of Issue of each watched field, by the name of the field
    final Map<String, Method> watchedFields;
    String watchedIssuesKeys;

    public WatchUpdatesConsumer(JiraEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.watchedFields = resolveWatchedFields(endpoint.getWatchedFields());
    }

    /**
     * Finds the getter of Issue of each field of the comma-separated list, so that a name that is not a field fails
     * when the consumer is created, and not in every poll.
     */
    static Map<String, Method> resolveWatchedFields(String watchedFields) {
        Map<String, Method> answer = new LinkedHashMap<>();
        if (watchedFields == null) {
            return answer;
        }
        for (String name : watchedFields.split(",")) {
            String field = name.trim();
            if (field.isEmpty()) {
                continue;
            }
            Method getter;
            try {
                getter = Issue.class.getDeclaredMethod("get" + field);
            } catch (NoSuchMethodException e) {
                getter = null;
            }
            if (getter == null || !Modifier.isPublic(getter.getModifiers())) {
                throw new IllegalArgumentException(
                        "Cannot watch the field " + field + " of the watchedFields option: " + Issue.class.getName()
                                                   + " has no getter get" + field
                                                   + " (the names are case-sensitive, for example Status or Priority)");
            }
            answer.put(field, getter);
        }
        return answer;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        Collection<Issue> issues = getIssues(getEndpoint().getJql());
        initIssues(issues);
    }

    private void initIssues(Collection<Issue> issues) {
        watchedIssues.clear();
        issues.forEach(i -> watchedIssues.put(i.getId(), i));
        watchedIssuesKeys = issues.stream()
                .map(Issue::getKey)
                .collect(Collectors.joining(","));
    }

    @Override
    protected int doPoll() throws Exception {
        Collection<Issue> issues = getIssues();
        for (Issue issue : issues) {
            checkIfIssueChanged(issue);
        }
        if (watchedIssues.values().size() != issues.size()) {
            // Rebuild the map of issues being watched
            initIssues(issues);
        }
        return 0;
    }

    private void checkIfIssueChanged(Issue issue) throws Exception {
        Issue original = watchedIssues.get(issue.getId());
        if (original != null) {
            boolean issueChanged = false;
            for (Map.Entry<String, Method> field : this.watchedFields.entrySet()) {
                issueChanged |= hasFieldChanged(issue, original, field.getKey(), field.getValue());
            }
            if (issueChanged) {
                watchedIssues.put(issue.getId(), issue);
            }
        }
    }

    private boolean hasFieldChanged(Issue changed, Issue original, String fieldName, Method get) throws Exception {
        Object originalField = get.invoke(original);
        Object changedField = get.invoke(changed);

        if (!Objects.equals(originalField, changedField)) {
            if (!getEndpoint().isSendOnlyUpdatedField()) {
                processExchange(changed, changed.getKey(), fieldName);
            } else {
                processExchange(changedField, changed.getKey(), fieldName);
            }
            return true;
        }
        return false;
    }

    private void processExchange(Object body, String issueKey, String changed) throws Exception {
        Exchange e = createExchange(true);
        e.getIn().setBody(body);
        e.getIn().setHeader(JiraConstants.ISSUE_KEY, issueKey);
        e.getIn().setHeader(JiraConstants.ISSUE_CHANGED, changed);
        e.getIn().setHeader(JiraConstants.ISSUE_WATCHED_ISSUES, watchedIssuesKeys);
        LOG.debug(" {}: {} changed to {}", issueKey, changed, body);
        getProcessor().process(e);
    }
}
