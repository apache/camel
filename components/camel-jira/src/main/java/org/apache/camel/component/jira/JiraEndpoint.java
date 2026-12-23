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

import java.net.URI;
import java.util.Map;

import com.atlassian.jira.rest.client.api.JiraRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClientFactory;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.jira.consumer.AbstractJiraConsumer;
import org.apache.camel.component.jira.consumer.NewCommentsConsumer;
import org.apache.camel.component.jira.consumer.NewIssuesConsumer;
import org.apache.camel.component.jira.consumer.WatchUpdatesConsumer;
import org.apache.camel.component.jira.oauth.JiraOAuthAuthenticationHandler;
import org.apache.camel.component.jira.oauth.OAuthAsynchronousJiraRestClientFactory;
import org.apache.camel.component.jira.producer.AddCommentProducer;
import org.apache.camel.component.jira.producer.AddIssueLinkProducer;
import org.apache.camel.component.jira.producer.AddIssueProducer;
import org.apache.camel.component.jira.producer.AddWorkLogProducer;
import org.apache.camel.component.jira.producer.AttachFileProducer;
import org.apache.camel.component.jira.producer.DeleteIssueProducer;
import org.apache.camel.component.jira.producer.FetchCommentsProducer;
import org.apache.camel.component.jira.producer.FetchIssueProducer;
import org.apache.camel.component.jira.producer.TransitionIssueProducer;
import org.apache.camel.component.jira.producer.UpdateIssueProducer;
import org.apache.camel.component.jira.producer.WatcherProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.jira.JiraConstants.JIRA_REST_CLIENT_FACTORY;

/**
 * Create, update and query issues in Atlassian Jira, and poll Jira for new issues, new comments and changed fields.
 */
@UriEndpoint(firstVersion = "3.0", scheme = "jira", title = "Jira", syntax = "jira:type",
             category = { Category.DOCUMENT }, headersClass = JiraConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.POJO, Carrier.NULL }, dependsOn = "watchedFields",
                                   byOption = {
                                           @BodyType.When(option = "sendOnlyUpdatedField", value = "false",
                                                          carriers = Carrier.POJO,
                                                          javaType = "com.atlassian.jira.rest.client.api.domain.Issue"),
                                           @BodyType.When(option = "type", value = "NEWISSUES", carriers = Carrier.POJO,
                                                          javaType = "com.atlassian.jira.rest.client.api.domain.Issue"),
                                           @BodyType.When(option = "type", value = "NEWCOMMENTS", carriers = Carrier.POJO,
                                                          javaType = "com.atlassian.jira.rest.client.api.domain.Comment") },
                                   description = "One message per new Issue (newIssues) or new Comment (newComments)."
                                                 + " watchUpdates sends one per watched field that changed, with its new value,"
                                                 + " such as the Status or the BasicPriority (null when cleared), or the Issue"
                                                 + " with sendOnlyUpdatedField=false"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "type", value = "ADDISSUE",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "UPDATEISSUE",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "TRANSITIONISSUE",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "ADDISSUELINK",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "ADDCOMMENT",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "ADDWORKLOG",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "ATTACH",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }) },
                                  description = "Read as text: the description for addIssue and updateIssue, the comment for"
                                                + " addComment and addWorkLog, which fail without a body, and an optional"
                                                + " comment for transitionIssue and addIssueLink; a Map or a POJO is sent as"
                                                + " its toString(), so marshal it first. attach uploads a file, or text, bytes"
                                                + " or a stream named by the CamelFileName header. The other types read only"
                                                + " headers"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "type", value = "ADDISSUE", carriers = Carrier.POJO,
                                                          javaType = "com.atlassian.jira.rest.client.api.domain.Issue"),
                                           @BodyType.When(option = "type", value = "FETCHISSUE", carriers = Carrier.POJO,
                                                          javaType = "com.atlassian.jira.rest.client.api.domain.Issue"),
                                           @BodyType.When(option = "type", value = "FETCHCOMMENTS", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<com.atlassian.jira.rest.client.api.domain.Comment>") },
                                   description = "The Issue created for addIssue, the Issue for fetchIssue and the List of its"
                                                 + " Comments for fetchComments. The other types leave the body unchanged"))
public class JiraEndpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(JiraEndpoint.class);

    @UriPath(description = "The operation of the endpoint, case-insensitive. The consumer types are newIssues, newComments"
                           + " and watchUpdates. The producer types are addIssue, addComment, addIssueLink, addWorkLog, attach,"
                           + " deleteIssue, fetchComments, fetchIssue, transitionIssue, updateIssue and watchers.")
    @Metadata(required = true)
    private JiraType type;
    @UriParam(label = "consumer",
              description = "The JQL query that selects the issues that the consumer reads, for example project=CAMEL AND"
                            + " status=Open. The newIssues consumer adds a condition on the creation date and ORDER BY created"
                            + " DESC to it, so the query must not have an ORDER BY clause. Wrap the query in RAW() so that"
                            + " Camel does not decode it, for example RAW(project in (MYP, COM) AND resolution = Unresolved)."
                            + " The consumers require it.")
    private String jql;
    @UriParam(label = "consumer", defaultValue = "Status,Priority",
              description = "The comma-separated list of the issue fields that the watchUpdates consumer watches for"
                            + " changes. Each name is the name of a getter of"
                            + " com.atlassian.jira.rest.client.api.domain.Issue without the get prefix, case-sensitive, for"
                            + " example Status, Priority, Summary or Assignee. The consumer fails to start if a name is not"
                            + " such a getter.")
    private String watchedFields = "Status,Priority";
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the watchUpdates consumer sends only the new value of the changed field as the body,"
                            + " for example a Status, or null when the field was cleared. If false, the body is the whole"
                            + " updated Issue. Either way, the consumer sends one message per watched field that changed.")
    private boolean sendOnlyUpdatedField = true;
    @UriParam(label = "consumer", defaultValue = "50",
              description = "The maximum number of issues that the consumer reads from the JQL search in one poll, or no"
                            + " limit if 0 or less: newComments reads the comments of these issues, and watchUpdates watches"
                            + " them. The newIssues consumer reads every issue created since its previous poll and uses this"
                            + " value as the page size of the search, at most 50.")
    private Integer maxResults = 50;
    @UriParam
    private JiraConfiguration configuration;

    private transient JiraRestClient client;

    public JiraEndpoint(String uri, JiraComponent component, JiraConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getJiraUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "rest";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration.getUsername() != null) {
            return Map.of("username", configuration.getUsername());
        }
        return null;
    }

    public JiraConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();
        connect();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        disconnect();
    }

    public void connect() {
        lock.lock();
        try {
            if (client == null) {
                Registry registry = getCamelContext().getRegistry();
                JiraRestClientFactory factory
                        = registry.lookupByNameAndType(JIRA_REST_CLIENT_FACTORY, JiraRestClientFactory.class);
                if (factory == null) {
                    factory = new OAuthAsynchronousJiraRestClientFactory();
                }
                final URI jiraServerUri = URI.create(configuration.getJiraUrl());
                if (configuration.getUsername() != null) {
                    LOG.debug("Connecting to JIRA with Basic authentication with username/password");
                    client = factory.createWithBasicHttpAuthentication(jiraServerUri, configuration.getUsername(),
                            configuration.getPassword());
                } else if (configuration.getAccessToken() != null
                        && configuration.getVerificationCode() == null
                        && configuration.getPrivateKey() == null
                        && configuration.getConsumerKey() == null) {
                    client = factory.create(jiraServerUri, builder -> {
                        builder.setHeader("Authorization", "Bearer " + configuration.getAccessToken());
                    });
                } else {
                    if (configuration.getPrivateKey() == null) {
                        // the OAuth signer needs the private key: say which options are missing, instead of failing
                        // in the signer
                        if (configuration.getAccessToken() == null && configuration.getConsumerKey() == null
                                && configuration.getVerificationCode() == null) {
                            throw new IllegalArgumentException(
                                    "No credentials for Jira: set the username and password options for basic"
                                                               + " authentication, the accessToken option for a personal"
                                                               + " access token, or the consumerKey, privateKey,"
                                                               + " verificationCode and accessToken options for OAuth");
                        }
                        throw new IllegalArgumentException(
                                "The privateKey option is required for OAuth authentication with the consumerKey,"
                                                           + " verificationCode and accessToken options");
                    }
                    LOG.debug("Connecting to JIRA with OAuth authentication");
                    JiraOAuthAuthenticationHandler oAuthHandler = new JiraOAuthAuthenticationHandler(
                            configuration.getConsumerKey(),
                            configuration.getVerificationCode(), configuration.getPrivateKey(),
                            configuration.getAccessToken(),
                            configuration.getJiraUrl());
                    client = factory.create(jiraServerUri, oAuthHandler);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    public void disconnect() throws Exception {
        lock.lock();
        try {
            if (client != null) {
                LOG.debug("Disconnecting from JIRA");
                client.close();
                client = null;
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Producer createProducer() {
        return switch (type) {
            case ADDISSUE -> new AddIssueProducer(this);
            case ATTACH -> new AttachFileProducer(this);
            case ADDCOMMENT -> new AddCommentProducer(this);
            case WATCHERS -> new WatcherProducer(this);
            case DELETEISSUE -> new DeleteIssueProducer(this);
            case UPDATEISSUE -> new UpdateIssueProducer(this);
            case TRANSITIONISSUE -> new TransitionIssueProducer(this);
            case ADDISSUELINK -> new AddIssueLinkProducer(this);
            case ADDWORKLOG -> new AddWorkLogProducer(this);
            case FETCHISSUE -> new FetchIssueProducer(this);
            case FETCHCOMMENTS -> new FetchCommentsProducer(this);
            default -> throw new IllegalArgumentException("Producer does not support type: " + type);
        };
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        String name = switch (type) {
            case NEWCOMMENTS -> "newComments";
            case NEWISSUES -> "newIssues";
            case WATCHUPDATES -> "watchUpdates";
            default -> throw new IllegalArgumentException("Consumer does not support type: " + type);
        };
        if (jql == null || jql.isBlank()) {
            // without a query the consumer would send "null" or an empty query to Jira on every poll
            throw new IllegalArgumentException(
                    "The jql option is required for the " + name
                                               + " consumer, for example jql=project=CAMEL");
        }
        AbstractJiraConsumer consumer = switch (type) {
            case NEWCOMMENTS -> new NewCommentsConsumer(this, processor);
            case NEWISSUES -> new NewIssuesConsumer(this, processor);
            default -> new WatchUpdatesConsumer(this, processor);
        };
        consumer.setMaxMessagesPerPoll(getMaxResults());
        configureConsumer(consumer);
        return consumer;
    }

    public JiraType getType() {
        return type;
    }

    /**
     * The operation of the endpoint, case-insensitive. The consumer types are newIssues, newComments and watchUpdates.
     * The producer types are addIssue, addComment, addIssueLink, addWorkLog, attach, deleteIssue, fetchComments,
     * fetchIssue, transitionIssue, updateIssue and watchers.
     */
    public void setType(JiraType type) {
        this.type = type;
    }

    public String getJql() {
        return jql;
    }

    /**
     * The JQL query that selects the issues that the consumer reads, for example project=CAMEL AND status=Open. The
     * newIssues consumer adds a condition on the creation date and ORDER BY created DESC to it, so the query must not
     * have an ORDER BY clause. Wrap the query in RAW() so that Camel does not decode it, for example RAW(project in
     * (MYP, COM) AND resolution = Unresolved). The consumers require it.
     */
    public void setJql(String jql) {
        this.jql = jql;
    }

    @Override
    public long getDelay() {
        return configuration.getDelay();
    }

    public JiraRestClient getClient() {
        // ensure connected
        connect();
        return client;
    }

    public void setClient(JiraRestClient client) {
        this.client = client;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of issues that the consumer reads from the JQL search in one poll, or no limit if 0 or less:
     * newComments reads the comments of these issues, and watchUpdates watches them. The newIssues consumer reads every
     * issue created since its previous poll and uses this value as the page size of the search, at most 50.
     */
    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public String getWatchedFields() {
        return watchedFields;
    }

    /**
     * The comma-separated list of the issue fields that the watchUpdates consumer watches for changes. Each name is the
     * name of a getter of com.atlassian.jira.rest.client.api.domain.Issue without the get prefix, case-sensitive, for
     * example Status, Priority, Summary or Assignee. The consumer fails to start if a name is not such a getter.
     */
    public void setWatchedFields(String watchChange) {
        this.watchedFields = watchChange;
    }

    public boolean isSendOnlyUpdatedField() {
        return sendOnlyUpdatedField;
    }

    /**
     * Whether the watchUpdates consumer sends only the new value of the changed field as the body, for example a
     * Status, or null when the field was cleared. If false, the body is the whole updated Issue. Either way, the
     * consumer sends one message per watched field that changed.
     */
    public void setSendOnlyUpdatedField(boolean sendOnlyUpdatedField) {
        this.sendOnlyUpdatedField = sendOnlyUpdatedField;
    }

}
