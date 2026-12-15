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
package org.apache.camel.component.jcr;

import java.net.URI;
import java.net.URISyntaxException;

import javax.jcr.Credentials;
import javax.jcr.Repository;
import javax.jcr.SimpleCredentials;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultHeaderFilterStrategy;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Store and read nodes in a JCR (Java Content Repository) and receive its observation events.
 */
@UriEndpoint(firstVersion = "1.3.0", scheme = "jcr", title = "JCR", syntax = "jcr:host/base",
             alternativeSyntax = "jcr:username:password@host/base",
             category = { Category.DATABASE, Category.CMS }, headersClass = JcrConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List",
                                   description = "The JCR events received in one callback: a List of javax.jcr.observation.Event"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Insert (the default) ignores the body and stores the headers as node"
                                                + " properties; getById (CamelJcrOperation header) reads the node identifier"
                                                + " from the body as a String"),
           producerOut = @BodyType(value = { Carrier.TEXT, Carrier.UNCHANGED },
                                   description = "Insert sets the identifier of the node, a String; getById leaves the body"
                                                 + " and sets the node properties as headers"))
public class JcrEndpoint extends DefaultEndpoint implements HeaderFilterStrategyAware {

    private Credentials credentials;
    private Repository repository;

    @UriPath(description = "The name of the javax.jcr.Repository to look up in the Camel registry.")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "The path of the base node, relative to the root node of the workspace. The insert operation"
                           + " of the producer stores the nodes below it, and creates the nodes of this path that do not"
                           + " exist. The consumer listens for the events at this path. When not set, the root node is"
                           + " used.")
    private String base;
    @UriParam(description = "The user name of the javax.jcr.SimpleCredentials to log in with. The credentials are only"
                            + " used when a password is also set; otherwise the producer and the consumer log in with"
                            + " no credentials, and the repository authenticates by its own means.")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "The password of the javax.jcr.SimpleCredentials to log in with, together with the username.")
    private String password;
    @UriParam(description = "The types of the observation events the consumer receives, as a bit mask: the sum of the"
                            + " javax.jcr.observation.Event constants NODE_ADDED (1), NODE_REMOVED (2), PROPERTY_ADDED"
                            + " (4), PROPERTY_REMOVED (8), PROPERTY_CHANGED (16), NODE_MOVED (32) and PERSIST (64). For"
                            + " example 3 receives the added and removed nodes. The default 0 matches no event type, so"
                            + " the consumer receives no events until this is set.")
    private int eventTypes;
    @UriParam(description = "Whether the consumer also receives the events of the whole subgraph below the base path."
                            + " When false, it only receives the events whose associated parent node is the base node:"
                            + " the parent of an added, removed or moved node, or the node of a changed property.")
    private boolean deep;
    @UriParam(description = "A comma separated list of node identifiers (UUIDs). When set, the consumer only receives"
                            + " the events whose associated parent node has one of these identifiers. Whitespace around"
                            + " entries is ignored. Empty entries are ignored; if no entries remain, this filter is"
                            + " unrestricted.")
    private String uuids;
    @UriParam(description = "A comma separated list of node type names, such as nt:folder. When set, the consumer only"
                            + " receives the events whose associated parent node has one of these node types, or a"
                            + " subtype of one. Whitespace around entries is ignored. Empty entries are ignored; if no"
                            + " entries remain, this filter is unrestricted.")
    private String nodeTypeNames;
    @UriParam(description = "Whether to ignore the events of the changes made through the session that the consumer"
                            + " registered its event listener with. The consumer makes no changes through that session,"
                            + " and the producer logs in with a new session for each message, so this does not filter"
                            + " out the changes of the producer or of other sessions.")
    private boolean noLocal;
    @UriParam(defaultValue = "3000", javaType = "java.time.Duration",
              description = "The delay after the consumer starts before its first session check, which logs in and"
                            + " registers the event listener. The consumer receives no events before this check. In"
                            + " milliseconds, or a duration such as 3s; must be positive.")
    private long sessionLiveCheckIntervalOnStart = 3000L;
    @UriParam(defaultValue = "60000", javaType = "java.time.Duration",
              description = "The delay between the session checks of the consumer. If the session is not live or listener"
                            + " registration failed, the consumer logs in again and registers a new event listener. In"
                            + " milliseconds, or a duration such as 1m; must be positive.")
    private long sessionLiveCheckInterval = 60000L;
    @UriParam(description = "The name of the workspace that the producer and the consumer log in to. When not set, the"
                            + " repository chooses the default workspace.")
    private String workspaceName;
    @UriParam(label = "producer,filter",
              description = "To use a custom HeaderFilterStrategy to choose which headers the insert operation stores as"
                            + " node properties, and which node properties the getById operation sets as headers. The"
                            + " default skips the names that start with Camel or camel.")
    private HeaderFilterStrategy headerFilterStrategy = new DefaultHeaderFilterStrategy();

    protected JcrEndpoint(String endpointUri, JcrComponent component) {
        super(endpointUri, component);
        try {
            URI uri = new URI(endpointUri);
            if (uri.getUserInfo() != null) {
                String[] creds = uri.getUserInfo().split(":");
                this.username = creds[0];
                this.password = creds.length > 1 ? creds[1] : "";
            }
            this.host = uri.getHost();
            this.base = uri.getPath().replaceAll("^/", "");
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid URI: " + endpointUri, e);
        }
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        JcrConsumer answer = new JcrConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new JcrProducer(this);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        StringHelper.notEmpty(host, "host", this);

        this.repository = getCamelContext().getRegistry().lookupByNameAndType(host, Repository.class);
        if (repository == null) {
            throw new RuntimeCamelException("No JCR repository defined under '" + host + "'");
        }
        if (username != null && password != null) {
            this.credentials = new SimpleCredentials(username, password.toCharArray());
        }
    }

    public String getHost() {
        return host;
    }

    /**
     * The name of the javax.jcr.Repository to look up in the Camel registry.
     */
    public void setHost(String host) {
        this.host = host;
    }

    /**
     * Get the {@link Repository}
     *
     * @return the repository
     */
    protected Repository getRepository() {
        return repository;
    }

    /**
     * Get the {@link Credentials} for establishing the JCR repository connection
     *
     * @return the credentials
     */
    protected Credentials getCredentials() {
        return credentials;
    }

    protected String getBase() {
        return base;
    }

    /**
     * The path of the base node, relative to the root node of the workspace. The insert operation of the producer
     * stores the nodes below it, and creates the nodes of this path that do not exist. The consumer listens for the
     * events at this path. When not set, the root node is used.
     */
    public void setBase(String base) {
        this.base = base;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name of the javax.jcr.SimpleCredentials to log in with. The credentials are only used when a password is
     * also set; otherwise the producer and the consumer log in with no credentials, and the repository authenticates by
     * its own means.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the javax.jcr.SimpleCredentials to log in with, together with the username.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public int getEventTypes() {
        return eventTypes;
    }

    /**
     * The types of the observation events the consumer receives, as a bit mask: the sum of the
     * javax.jcr.observation.Event constants NODE_ADDED (1), NODE_REMOVED (2), PROPERTY_ADDED (4), PROPERTY_REMOVED (8),
     * PROPERTY_CHANGED (16), NODE_MOVED (32) and PERSIST (64). For example 3 receives the added and removed nodes. The
     * default 0 matches no event type, so the consumer receives no events until this is set.
     */
    public void setEventTypes(int eventTypes) {
        this.eventTypes = eventTypes;
    }

    public boolean isDeep() {
        return deep;
    }

    /**
     * Whether the consumer also receives the events of the whole subgraph below the base path. When false, it only
     * receives the events whose associated parent node is the base node: the parent of an added, removed or moved node,
     * or the node of a changed property.
     */
    public void setDeep(boolean deep) {
        this.deep = deep;
    }

    public String getUuids() {
        return uuids;
    }

    /**
     * A comma separated list of node identifiers (UUIDs). When set, the consumer only receives the events whose
     * associated parent node has one of these identifiers. Whitespace around entries is ignored. Empty entries are
     * ignored; if no entries remain, this filter is unrestricted.
     */
    public void setUuids(String uuids) {
        this.uuids = uuids;
    }

    public String getNodeTypeNames() {
        return nodeTypeNames;
    }

    /**
     * A comma separated list of node type names, such as nt:folder. When set, the consumer only receives the events
     * whose associated parent node has one of these node types, or a subtype of one. Whitespace around entries is
     * ignored. Empty entries are ignored; if no entries remain, this filter is unrestricted.
     */
    public void setNodeTypeNames(String nodeTypeNames) {
        this.nodeTypeNames = nodeTypeNames;
    }

    public boolean isNoLocal() {
        return noLocal;
    }

    /**
     * Whether to ignore the events of the changes made through the session that the consumer registered its event
     * listener with. The consumer makes no changes through that session, and the producer logs in with a new session
     * for each message, so this does not filter out the changes of the producer or of other sessions.
     */
    public void setNoLocal(boolean noLocal) {
        this.noLocal = noLocal;
    }

    public long getSessionLiveCheckIntervalOnStart() {
        return sessionLiveCheckIntervalOnStart;
    }

    /**
     * The delay after the consumer starts before its first session check, which logs in and registers the event
     * listener. The consumer receives no events before this check. In milliseconds, or a duration such as 3s; must be
     * positive.
     */
    public void setSessionLiveCheckIntervalOnStart(long sessionLiveCheckIntervalOnStart) {
        if (sessionLiveCheckIntervalOnStart <= 0) {
            throw new IllegalArgumentException("sessionLiveCheckIntervalOnStart must be positive value");
        }

        this.sessionLiveCheckIntervalOnStart = sessionLiveCheckIntervalOnStart;
    }

    public long getSessionLiveCheckInterval() {
        return sessionLiveCheckInterval;
    }

    /**
     * The delay between the session checks of the consumer. If the session is not live or listener registration failed,
     * the consumer logs in again and registers a new event listener. In milliseconds, or a duration such as 1m; must be
     * positive.
     */
    public void setSessionLiveCheckInterval(long sessionLiveCheckInterval) {
        if (sessionLiveCheckInterval <= 0) {
            throw new IllegalArgumentException("sessionLiveCheckInterval must be positive value");
        }

        this.sessionLiveCheckInterval = sessionLiveCheckInterval;
    }

    public String getWorkspaceName() {
        return workspaceName;
    }

    /**
     * The name of the workspace that the producer and the consumer log in to. When not set, the repository chooses the
     * default workspace.
     */
    public void setWorkspaceName(String workspaceName) {
        this.workspaceName = workspaceName;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * To use a custom HeaderFilterStrategy to choose which headers the insert operation stores as node properties, and
     * which node properties the getById operation sets as headers. The default skips the names that start with Camel or
     * camel.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    /**
     * Gets the destination name which was configured from the endpoint uri.
     *
     * @return the destination name resolved from the endpoint uri
     */
    public String getEndpointConfiguredDestinationName() {
        String remainder = StringHelper.after(getEndpointKey(), "//");

        if (remainder != null && remainder.contains("@")) {
            remainder = remainder.substring(remainder.indexOf('@'));
        }

        if (remainder != null && remainder.contains("?")) {
            // remove parameters
            remainder = StringHelper.before(remainder, "?");
        }

        if (ObjectHelper.isEmpty(remainder)) {
            return remainder;
        }

        return remainder;
    }
}
