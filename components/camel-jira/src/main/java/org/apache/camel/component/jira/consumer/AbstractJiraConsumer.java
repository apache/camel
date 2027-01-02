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

import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.Queue;
import java.util.Set;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.RestClientException;
import com.atlassian.jira.rest.client.api.SearchRestClient;
import com.atlassian.jira.rest.client.api.domain.Issue;
import com.atlassian.jira.rest.client.api.domain.SearchResult;
import com.atlassian.jira.rest.client.internal.async.AsynchronousCloudSearchRestClient;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.component.jira.JiraEndpoint;
import org.apache.camel.support.EmptyAsyncCallback;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class AbstractJiraConsumer extends ScheduledBatchPollingConsumer {

    protected static final int SEARCH_START_AT = 0;
    protected static final int SEARCH_MAX_PER_QUERY = 50;

    private static final Logger LOG = LoggerFactory.getLogger(AbstractJiraConsumer.class);

    private final JiraEndpoint endpoint;

    protected AbstractJiraConsumer(JiraEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        this.endpoint = endpoint;
        this.endpoint.setDelay(endpoint.getDelay());
    }

    @Override
    public JiraEndpoint getEndpoint() {
        return (JiraEndpoint) super.getEndpoint();
    }

    protected abstract int doPoll() throws Exception;

    @Override
    public int poll() throws Exception {
        try {
            return doPoll();
        } catch (Exception e) {
            RestClientException rcr = ObjectHelper.getException(RestClientException.class, e);
            if (rcr != null) {
                if (rcr.getStatusCode().isPresent()) {
                    int code = rcr.getStatusCode().get();
                    // if auth or server error then cause a re-connect
                    if (code >= 400) {
                        LOG.warn("RestClientException error code: {} caused by {}. Will re-connect on next poll.", code,
                                rcr.getMessage());
                        getEndpoint().disconnect();
                    }
                }
            }
            throw e;
        }
    }

    @Override
    public int processBatch(Queue<Object> objects) throws Exception {
        int total = objects.size();

        for (int index = 0; index < total && isBatchAllowed(); index++) {
            // only loop if we are started (allowed to run)
            Object body = objects.poll();
            final Exchange exchange = createExchange(true);
            populateExchange(exchange, body);
            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);

            // update pending number of exchanges
            pendingExchanges = total - index - 1;

            getAsyncProcessor().process(exchange, EmptyAsyncCallback.get());
        }
        return total;
    }

    /**
     * Sets what was read from Jira on the message, by default as the body.
     */
    protected void populateExchange(Exchange exchange, Object item) {
        exchange.getIn().setBody(item);
    }

    protected Queue<Issue> getIssues() {
        return getIssues(endpoint.getJql());
    }

    protected Queue<Issue> getIssues(String jql) {
        return getIssues(jql, endpoint.getMaxResults());
    }

    protected Queue<Issue> getIssues(String jql, int maxResults) {
        return getIssues(jql, SEARCH_START_AT, SEARCH_MAX_PER_QUERY, maxResults);
    }

    /**
     * Runs the search of every Jira consumer (newIssues, newComments, watchUpdates): on Jira Cloud the pages are read
     * with the next page token (see getCloudIssues), on Jira Server / Data Center by start index.
     */
    // Ignore maxResults if it's <= 0.
    protected Queue<Issue> getIssues(String jql, int start, int maxPerQuery, int maxResults) {
        LOG.debug("Start indexing current JIRA issues...");

        // a page of maxResults issues if that is fewer: not when maxResults is ignored, a page of 0 issues would never
        // move the search forward
        if (maxResults > 0 && maxResults < maxPerQuery) {
            maxPerQuery = maxResults;
        }

        if (endpoint.getClient().getSearchClient() instanceof AsynchronousCloudSearchRestClient cloudSearchRestClient) {
            return getCloudIssues(cloudSearchRestClient, jql, maxPerQuery, maxResults);
        }

        // Avoid duplicates
        Set<Issue> issues = new LinkedHashSet<>();
        int previousTotal = -1;
        while (true) {
            SearchRestClient searchRestClient = endpoint.getClient().getSearchClient();
            // *navigable should be the default value, but it does not seem to be true with 6.0.2 client
            SearchResult searchResult = searchRestClient.searchJql(jql, maxPerQuery, start, Set.of("*navigable")).claim();

            for (Issue issue : searchResult.getIssues()) {
                issues.add(issue);
            }

            // Note: the total # the query would return *without* pagination, effectively telling us
            // we've reached the end. Also exit early if we're limiting the # of results or
            // if total # of returned issues is lower than the actual page size.
            int total = searchResult.getTotal();
            if (previousTotal >= 0 && total < previousTotal && start < previousTotal) {
                // issues left the result set while paging (deleted, moved, or edited out of the JQL), so the later
                // ones moved back and the first ones of this page may have been on the previous page: read again from
                // that many issues before, the set drops the repeats. Not needed when the previous page was the last
                // one. An issue created at the same time as one leaves keeps the total and is not seen here.
                start = Math.max(0, start - (previousTotal - total));
                previousTotal = total;
                continue;
            }
            previousTotal = total;
            if (maxPerQuery >= total || start >= total || maxResults > 0 && issues.size() >= maxResults) {
                break;
            }

            start += maxPerQuery;
        }
        LOG.debug("End indexing current JIRA issues. {} issues indexed.", issues.size());
        return new LinkedList<>(issues);
    }

    /**
     * Jira Cloud cannot page by startAt: its search client throws UnsupportedOperationException for a startAt other
     * than 0. The pages are read with the next page token of the previous page instead, from the first issue, until the
     * last page (no next page token) or maxResults (ignored if it's <= 0).
     */
    private Queue<Issue> getCloudIssues(
            AsynchronousCloudSearchRestClient searchRestClient, String jql, int maxPerQuery, int maxResults) {
        Set<Issue> issues = new LinkedHashSet<>();
        String nextPageToken = null;
        do {
            SearchResult searchResult
                    = searchRestClient.enhancedSearchJql(jql, maxPerQuery, nextPageToken, Set.of("*navigable"), null).claim();
            for (Issue issue : searchResult.getIssues()) {
                issues.add(issue);
            }
            nextPageToken = searchResult.getNextPageToken();
        } while (nextPageToken != null && !(maxResults > 0 && issues.size() >= maxResults));
        LOG.debug("End indexing current JIRA issues. {} issues indexed.", issues.size());
        return new LinkedList<>(issues);
    }

    protected JiraRestClient client() {
        return endpoint.getClient();
    }

}
