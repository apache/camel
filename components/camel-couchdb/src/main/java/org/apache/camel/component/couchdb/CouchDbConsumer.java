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
package org.apache.camel.component.couchdb;

import java.util.Queue;
import java.util.concurrent.ExecutorService;

import com.google.gson.JsonParser;
import com.ibm.cloud.cloudant.v1.model.ChangesResult;
import com.ibm.cloud.cloudant.v1.model.ChangesResultItem;
import com.ibm.cloud.cloudant.v1.model.PostChangesOptions;
import com.ibm.cloud.sdk.core.http.Response;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Processor;
import org.apache.camel.resume.ResumeAware;
import org.apache.camel.resume.ResumeStrategy;
import org.apache.camel.support.ScheduledBatchPollingConsumer;
import org.apache.camel.support.resume.ResumeStrategyHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.couchdb.CouchDbConstants.COUCHDB_RESUME_ACTION;

public class CouchDbConsumer extends ScheduledBatchPollingConsumer implements ResumeAware<ResumeStrategy> {
    private static final Logger LOG = LoggerFactory.getLogger(CouchDbConsumer.class);

    private final CouchDbClientWrapper couchClient;
    private final CouchDbEndpoint endpoint;
    private ExecutorService executor;
    private ResumeStrategy resumeStrategy;
    private String since;
    private String lastSequence = null;

    public CouchDbConsumer(CouchDbEndpoint endpoint, CouchDbClientWrapper couchClient, Processor processor) {
        super(endpoint, processor);
        this.couchClient = couchClient;
        this.endpoint = endpoint;
    }

    /**
     * The sequence of the _changes feed after which the next poll reads, or null before the consumer is started.
     */
    public String getSince() {
        return since;
    }

    @Override
    public void setResumeStrategy(ResumeStrategy resumeStrategy) {
        this.resumeStrategy = resumeStrategy;
    }

    @Override
    public ResumeStrategy getResumeStrategy() {
        return resumeStrategy;
    }

    public Exchange createExchange(String seq, String id, ChangesResultItem changesResultItem, boolean deleted) {
        Exchange exchange = createExchange(false);
        exchange.getIn().setHeader(CouchDbConstants.HEADER_DATABASE, endpoint.getDatabase());
        exchange.getIn().setHeader(CouchDbConstants.HEADER_SEQ, seq);
        exchange.getIn().setHeader(CouchDbConstants.HEADER_DOC_ID, id);
        exchange.getIn().setHeader(CouchDbConstants.HEADER_METHOD, deleted ? "DELETE" : "UPDATE");
        exchange.getIn().setBody(JsonParser.parseString(changesResultItem.toString()));
        return exchange;
    }

    @Override
    protected int poll() throws Exception {
        Response<ChangesResult> changesResultResponse
                = couchClient.pollChanges(endpoint.getStyle(), since, getMaxMessagesPerPoll());

        // the skipped changes are not part of the batch
        int total = 0;
        for (ChangesResultItem changesResultItem : changesResultResponse.getResult().getResults()) {
            if (!isSkipped(changesResultItem)) {
                total++;
            }
        }

        int index = 0;
        for (ChangesResultItem changesResultItem : changesResultResponse.getResult().getResults()) {
            if (isSkipped(changesResultItem)) {
                // move past the skipped change, or a page of skipped changes is polled again forever
                since = changesResultItem.getSeq();
                continue;
            }

            lastSequence = changesResultItem.getSeq();

            Exchange exchange = this.createExchange(lastSequence, changesResultItem.getId(), changesResultItem,
                    isDeleted(changesResultItem));
            // add current index and total as properties
            exchange.setProperty(ExchangePropertyKey.BATCH_INDEX, index);
            exchange.setProperty(ExchangePropertyKey.BATCH_SIZE, total);
            exchange.setProperty(ExchangePropertyKey.BATCH_COMPLETE, index == total - 1);
            index++;

            if (LOG.isTraceEnabled()) {
                LOG.trace("Created exchange [exchange={}, _id={}, seq={}", exchange, changesResultItem.getId(), lastSequence);
            }

            try {
                this.getProcessor().process(exchange);
            } catch (Exception e) {
                this.getExceptionHandler().handleException("Error processing exchange.", exchange, e);
            } finally {
                // Update since with latest seq, the messages are ordered
                since = changesResultItem.getSeq();
                this.releaseExchange(exchange, false);
            }
        }

        return changesResultResponse.getResult().getResults().size();
    }

    private boolean isSkipped(ChangesResultItem changesResultItem) {
        return isDeleted(changesResultItem) ? !endpoint.isDeletes() : !endpoint.isUpdates();
    }

    private static boolean isDeleted(ChangesResultItem changesResultItem) {
        // CouchDB sets deleted only on the changes of deleted documents
        return Boolean.TRUE.equals(changesResultItem.isDeleted());
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        String style = endpoint.getStyle();
        if (!PostChangesOptions.Style.MAIN_ONLY.equals(style) && !PostChangesOptions.Style.ALL_DOCS.equals(style)) {
            throw new IllegalArgumentException(
                    "Invalid style: " + style + ". The style of the _changes feed must be main_only or all_docs.");
        }
    }

    @Override
    protected void doStart() throws Exception {
        ResumeStrategyHelper.resume(getEndpoint().getCamelContext(), this, resumeStrategy, COUCHDB_RESUME_ACTION);

        if (since == null) {
            // read the start point when the consumer starts, not when it is created, so the changes in between are
            // not skipped; on a restart, go on after the last change read
            String configured = endpoint.getSince();
            if (configured == null || configured.isBlank() || "now".equals(configured)) {
                // since=now would be sent again on each poll that reads no change, and never move on
                since = couchClient.getLatestUpdateSequence();
            } else {
                since = configured;
            }
            LOG.debug("Reading the changes of database {} after sequence {}", endpoint.getDatabase(), since);
        }

        super.doStart();
    }

    @Override
    public int processBatch(Queue<Object> exchanges) throws Exception {
        return 0;
    }
}
