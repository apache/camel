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
package org.apache.camel.component.atom;

import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.component.feed.FeedComponent;
import org.apache.camel.component.feed.FeedEndpoint;
import org.apache.camel.component.feed.FeedPollingConsumer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;

/**
 * Poll an Atom feed and receive its entries.
 */
@UriEndpoint(firstVersion = "1.2.0", scheme = "atom", title = "Atom", syntax = "atom:feedUri", consumerOnly = true,
             category = { Category.DOCUMENT }, lenientProperties = true, headersClass = AtomConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "com.apptasticsoftware.rssreader.Item",
                                   byOption = @BodyType.When(option = "splitEntries", value = "false",
                                                             carriers = Carrier.LIST, javaType = "java.util.List"),
                                   description = "One entry of the feed, a com.apptasticsoftware.rssreader.Item with its"
                                                 + " title, link, author, dates and content; with splitEntries=false the"
                                                 + " List of all the entries, empty for a feed without entries. The"
                                                 + " CamelAtomFeed header carries the List of the entries unless"
                                                 + " feedHeader=false"))
public class AtomEndpoint extends FeedEndpoint implements EndpointServiceLocation {

    @UriParam(label = "consumer,filter", defaultValue = "true",
              description = "Whether to skip the entries that were routed already, when splitEntries=true. The"
                            + " idempotentStrategy option sets how such an entry is recognized; the default strategy compares"
                            + " the updated date (the published date when there is none) with that of the last routed entry,"
                            + " kept in memory.")
    protected boolean idempotent = true;
    @UriParam(label = "consumer,filter,advanced", defaultValue = "default", enums = "default,repository",
              description = "How an entry that was routed already is recognized, when idempotent=true. default skips an"
                            + " entry whose updated date (the published date when it has none) is older than that of the"
                            + " last routed entry, or is the same and the entry with this id (the atom:id, else its link)"
                            + " was routed already; an entry without a date is always routed. repository skips an entry"
                            + " whose id (the atom:id) is in the idempotentRepository; an entry without an id is always"
                            + " routed. A custom org.apache.camel.component.atom.AtomIdempotentStrategy can be referred to"
                            + " with the # notation.")
    protected AtomIdempotentStrategy idempotentStrategy = new ItemUpdatedIdempotentStrategy();

    @UriParam(label = "consumer,filter",
              description = "The IdempotentRepository that stores the ids (the atom:id) of the routed entries, for"
                            + " idempotentStrategy=repository. Without it, an in-memory repository of 1000 ids is used. The"
                            + " default strategy does not use it.")
    protected IdempotentRepository idempotentRepository;

    public AtomEndpoint() {
    }

    public AtomEndpoint(String endpointUri, FeedComponent component, String feedUri) {
        super(endpointUri, component, feedUri);
    }

    @Override
    protected void doStart() throws Exception {
        // the repository may be used by others, so add it as a service, so it is stopped when CamelContext stops
        if (idempotent && idempotentRepository != null && idempotentStrategy instanceof RepositoryGuidIdempotentStrategy) {
            getCamelContext().addService(idempotentRepository, true);
        }
        super.doStart();
    }

    @Override
    public String getServiceUrl() {
        return feedUri;
    }

    @Override
    public String getServiceProtocol() {
        return "atom";
    }

    @Override
    public Exchange createExchange(Object feed) {
        Exchange exchange = createExchangeWithFeedHeader(feed, AtomConstants.ATOM_FEED);
        exchange.getIn().setBody(feed);
        return exchange;
    }

    @Override
    public Exchange createExchange(Object feed, Object entry) {
        Exchange exchange = createExchangeWithFeedHeader(feed, AtomConstants.ATOM_FEED);
        exchange.getIn().setBody(entry);
        return exchange;
    }

    @Override
    protected FeedPollingConsumer createEntryPollingConsumer(
            FeedEndpoint feedEndpoint, Processor processor, boolean throttleEntries)
            throws Exception {
        AtomEntryPollingConsumer answer = new AtomEntryPollingConsumer(this, processor, throttleEntries);
        configureConsumer(answer);
        return answer;
    }

    @Override
    protected FeedPollingConsumer createPollingConsumer(FeedEndpoint feedEndpoint, Processor processor) throws Exception {
        AtomPollingConsumer answer = new AtomPollingConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    public boolean isIdempotent() {
        return idempotent;
    }

    /**
     * Whether to skip the entries that were routed already, when splitEntries=true. The idempotentStrategy option sets
     * how such an entry is recognized; the default strategy compares the updated date (the published date when there is
     * none) with that of the last routed entry, kept in memory.
     */
    public FeedEndpoint setIdempotent(Boolean idempotent) {
        this.idempotent = idempotent;
        return this;
    }

    public AtomIdempotentStrategy getIdempotentStrategy() {
        return idempotentStrategy;
    }

    /**
     * How an entry that was routed already is recognized, when idempotent=true. default skips an entry whose updated
     * date (the published date when it has none) is older than that of the last routed entry, or is the same and the
     * entry with this id (the atom:id, else its link) was routed already; an entry without a date is always routed.
     * repository skips an entry whose id (the atom:id) is in the idempotentRepository; an entry without an id is always
     * routed. A custom org.apache.camel.component.atom.AtomIdempotentStrategy can be referred to with the # notation.
     */
    public FeedEndpoint setIdempotentStrategy(AtomIdempotentStrategy idempotentStrategy) {
        this.idempotentStrategy = idempotentStrategy;
        return this;
    }

    public IdempotentRepository getIdempotentRepository() {
        return idempotentRepository;
    }

    /**
     * The IdempotentRepository that stores the ids (the atom:id) of the routed entries, for
     * idempotentStrategy=repository. Without it, an in-memory repository of 1000 ids is used. The default strategy does
     * not use it.
     */
    public void setIdempotentRepository(IdempotentRepository idempotentRepository) {
        this.idempotentRepository = idempotentRepository;
    }
}
