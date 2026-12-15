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
package org.apache.camel.component.feed;

import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultPollingEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * A base class for feed (atom, RSS) endpoints.
 */
public abstract class FeedEndpoint extends DefaultPollingEndpoint {

    @UriPath(description = "The URI of the feed to poll. The Atom component reads an http or https URL with the feed"
                           + " reader, and any other URI as a Camel resource such as file: or classpath: (classpath when"
                           + " there is no prefix). The RSS component opens the URI as a java.net.URL (such as http, https"
                           + " or file), so it needs a scheme. Query parameters that are not options of this endpoint are"
                           + " kept in the feed URI.")
    @Metadata(required = true)
    protected String feedUri;
    @UriParam(defaultValue = "true",
              description = "Whether to route each entry of the feed as its own message. The body is then the entry: an"
                            + " Item of RSS Reader (com.apptasticsoftware.rssreader.Item) for Atom, a copy of the ROME"
                            + " SyndFeed that holds only this entry for RSS. When false, each poll routes one message with the"
                            + " whole feed as body (the List of all the Items for Atom, the SyndFeed for RSS), and"
                            + " throttleEntries and the idempotent options of Atom do not apply. RSS has no idempotent check:"
                            + " each read of the feed routes all its entries, also those routed before.")
    protected boolean splitEntries = true;

    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to set the whole feed in a header of each message: the List of all the entries in"
                            + " the CamelAtomFeed header for Atom, the ROME SyndFeed in the CamelRssFeed header for RSS.")
    private boolean feedHeader = true;
    @UriParam(description = "Whether to sort the entries of the feed so the oldest comes first. With splitEntries=true the"
                            + " entries are then routed from the oldest to the newest updated date (the published date for an"
                            + " entry without an updated date). Without sorting, Atom routes them from the oldest to the newest"
                            + " published date (Atom with idempotent=true and the default idempotentStrategy always sorts),"
                            + " and RSS routes them from the last entry of the feed document to the first. With"
                            + " splitEntries=false, Atom sorts the List in the body from the oldest to the newest published"
                            + " date instead of the newest first, and RSS does not sort.")
    private boolean sortEntries;
    @UriParam(defaultValue = "true",
              description = "Whether each poll routes at most one entry, when splitEntries=true. The next poll routes the"
                            + " next entry of the same read of the feed, and the feed is read again only after all its entries"
                            + " were routed; entries that the idempotent check of Atom skips do not count. When false, each"
                            + " poll reads the feed and routes all its entries (for Atom, those that pass the idempotent"
                            + " check).")
    private boolean throttleEntries = true;

    protected FeedEndpoint() {
    }

    protected FeedEndpoint(String endpointUri, FeedComponent component, String feedUri) {
        super(endpointUri, component);
        this.feedUri = feedUri;
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("FeedProducer is not implemented");
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        ObjectHelper.notNull(feedUri, "feedUri");

        FeedPollingConsumer answer;
        if (isSplitEntries()) {
            answer = createEntryPollingConsumer(this, processor, throttleEntries);
        } else {
            answer = createPollingConsumer(this, processor);
        }

        // ScheduledPollConsumer default delay is 500 millis and that is too often for polling a feed,
        // so we override with a new default value. End user can override this value by providing a consumer.delay parameter
        answer.setDelay(FeedPollingConsumer.DEFAULT_CONSUMER_DELAY);
        configureConsumer(answer);
        return answer;
    }

    protected abstract FeedPollingConsumer createPollingConsumer(FeedEndpoint feedEndpoint, Processor processor)
            throws Exception;

    protected abstract FeedPollingConsumer createEntryPollingConsumer(
            FeedEndpoint feedEndpoint, Processor processor, boolean throttleEntries)
            throws Exception;

    protected Exchange createExchangeWithFeedHeader(Object feed, String header) {
        Exchange exchange = createExchange();
        if (isFeedHeader()) {
            exchange.getIn().setHeader(header, feed);
        }
        return exchange;
    }

    /**
     * Creates an Exchange with the entries as the in body.
     *
     * @param  feed the atom feed
     * @return      the created exchange
     */
    public abstract Exchange createExchange(Object feed);

    /**
     * Creates an Exchange with the given entry as the in body.
     *
     * @param  feed  the feed
     * @param  entry the entry as the in body
     * @return       the created exchange
     */
    public abstract Exchange createExchange(Object feed, Object entry);

    @Override
    protected String createEndpointUri() {
        return "atom:" + feedUri;
    }

    @Override
    public String getEndpointKey() {
        // use the full endpoint uri because the lenient properties matters as they should be unique based on the feed uri
        return getEndpointUri();
    }

    // Properties
    //-------------------------------------------------------------------------

    public String getFeedUri() {
        return feedUri;
    }

    /**
     * The URI of the feed to poll. The Atom component reads an http or https URL with the feed reader, and any other
     * URI as a Camel resource such as file: or classpath: (classpath when there is no prefix). The RSS component opens
     * the URI as a java.net.URL (such as http, https or file), so it needs a scheme. Query parameters that are not
     * options of this endpoint are kept in the feed URI.
     */
    public void setFeedUri(String feedUri) {
        this.feedUri = feedUri;
    }

    public boolean isSplitEntries() {
        return splitEntries;
    }

    /**
     * Whether to route each entry of the feed as its own message. The body is then the entry: an Item of RSS Reader
     * (com.apptasticsoftware.rssreader.Item) for Atom, a copy of the ROME SyndFeed that holds only this entry for RSS.
     * When false, each poll routes one message with the whole feed as body (the List of all the Items for Atom, the
     * SyndFeed for RSS), and throttleEntries and the idempotent options of Atom do not apply. RSS has no idempotent
     * check: each read of the feed routes all its entries, also those routed before.
     */
    public void setSplitEntries(boolean splitEntries) {
        this.splitEntries = splitEntries;
    }

    /**
     * Whether to set the whole feed in a header of each message: the List of all the entries in the CamelAtomFeed
     * header for Atom, the ROME SyndFeed in the CamelRssFeed header for RSS.
     */
    public void setFeedHeader(boolean feedHeader) {
        this.feedHeader = feedHeader;
    }

    public boolean isFeedHeader() {
        return feedHeader;
    }

    /**
     * Whether to sort the entries of the feed so the oldest comes first. With splitEntries=true the entries are then
     * routed from the oldest to the newest updated date (the published date for an entry without an updated date).
     * Without sorting, Atom routes them from the oldest to the newest published date (Atom with idempotent=true and the
     * default idempotentStrategy always sorts), and RSS routes them from the last entry of the feed document to the
     * first. With splitEntries=false, Atom sorts the List in the body from the oldest to the newest published date
     * instead of the newest first, and RSS does not sort.
     */
    public void setSortEntries(boolean sortEntries) {
        this.sortEntries = sortEntries;
    }

    public boolean isSortEntries() {
        return sortEntries;
    }

    @Override
    public boolean isLenientProperties() {
        // true to allow dynamic URI options to be configured and passed to external system for eg. the HttpProducer
        return true;
    }

    /**
     * Whether each poll routes at most one entry, when splitEntries=true. The next poll routes the next entry of the
     * same read of the feed, and the feed is read again only after all its entries were routed; entries that the
     * idempotent check of Atom skips do not count. When false, each poll reads the feed and routes all its entries (for
     * Atom, those that pass the idempotent check).
     */
    public void setThrottleEntries(boolean throttleEntries) {
        this.throttleEntries = throttleEntries;
    }

    public boolean isThrottleEntries() {
        return this.throttleEntries;
    }

}
