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
package org.apache.camel.component.github2;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.github2.consumer.CommitConsumer;
import org.apache.camel.component.github2.consumer.EventsConsumer;
import org.apache.camel.component.github2.consumer.PullRequestCommentConsumer;
import org.apache.camel.component.github2.consumer.PullRequestConsumer;
import org.apache.camel.component.github2.consumer.TagConsumer;
import org.apache.camel.component.github2.event.GitHub2EventFetchStrategy;
import org.apache.camel.component.github2.producer.ClosePullRequestProducer;
import org.apache.camel.component.github2.producer.CreateIssueProducer;
import org.apache.camel.component.github2.producer.GetCommitFileProducer;
import org.apache.camel.component.github2.producer.PullRequestCommentProducer;
import org.apache.camel.component.github2.producer.PullRequestFilesProducer;
import org.apache.camel.component.github2.producer.PullRequestStateProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Poll a GitHub repository for new commits, pull requests, comments, tags and events, and comment on and close pull
 * requests, set commit statuses, read files and create issues.
 *
 * This component uses the kohsuke github-api library for GitHub API interactions. Available endpoint URIs include:
 *
 * CONSUMERS github2://pullRequest (new pull requests) github2://pullRequestComment (new pull request comments)
 * github2://commit/[branch] (new commits) github2://tag (new tags) github2://event (GitHub events)
 *
 * PRODUCERS github2://pullRequestComment (create a new pull request comment) github2://closePullRequest (close a pull
 * request) github2://pullRequestState (set commit status) github2://pullRequestFiles (get PR files)
 * github2://getCommitFile (get commit file content) github2://createIssue (create an issue)
 *
 * The endpoints respond with org.kohsuke.github POJOs (GHPullRequest, GHCommit, GHIssue, etc.)
 *
 */
@UriEndpoint(firstVersion = "4.18.0", scheme = "github2", title = "GitHub2", syntax = "github2:type/branchName",
             category = { Category.FILE, Category.CLOUD, Category.API }, headersClass = GitHub2Constants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.NULL },
                                   byOption = {
                                           @BodyType.When(option = "commitMessageAsBody", value = "false",
                                                          carriers = Carrier.POJO, javaType = "org.kohsuke.github.GHCommit"),
                                           @BodyType.When(option = "type", value = "PULLREQUEST", carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHPullRequest"),
                                           @BodyType.When(option = "type", value = "PULLREQUESTCOMMENT",
                                                          carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHIssueComment"),
                                           @BodyType.When(option = "type", value = "TAG", carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHTag"),
                                           @BodyType.When(option = "type", value = "EVENT", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String") },
                                   description = "One message per new item, oldest first. commit gives the commit message (null"
                                                 + " when the data of the commit cannot be loaded), or the GHCommit with"
                                                 + " commitMessageAsBody=false, and event the type of the event, such as PUSH,"
                                                 + " with the GHEventInfo in the CamelGitHubEventPayload header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "type", value = "PULLREQUESTCOMMENT",
                                                         carriers = {
                                                                 Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "CREATEISSUE",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }),
                                          @BodyType.When(option = "type", value = "PULLREQUESTSTATE",
                                                         carriers = {
                                                                 Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                 Carrier.FILE }) },
                                  description = "Read as text: the comment for pullRequestComment, which needs a body, and the"
                                                + " description of the issue for createIssue and of the commit status for"
                                                + " pullRequestState; a Map or a POJO is sent as its toString(), so marshal it"
                                                + " first. getCommitFile reads the path of the file from the body when the"
                                                + " CamelGitHubFilePath header is not set, and the other types read only"
                                                + " headers"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "type", value = "CLOSEPULLREQUEST", carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHPullRequest"),
                                           @BodyType.When(option = "type", value = "PULLREQUESTCOMMENT",
                                                          carriers = { Carrier.POJO, Carrier.UNCHANGED }),
                                           @BodyType.When(option = "type", value = "PULLREQUESTSTATE", carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHCommitStatus"),
                                           @BodyType.When(option = "type", value = "PULLREQUESTFILES", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<org.kohsuke.github.GHPullRequestFileDetail>"),
                                           @BodyType.When(option = "type", value = "GETCOMMITFILE", carriers = Carrier.TEXT,
                                                          javaType = "java.lang.String"),
                                           @BodyType.When(option = "type", value = "CREATEISSUE", carriers = Carrier.POJO,
                                                          javaType = "org.kohsuke.github.GHIssue") },
                                   description = "The GHPullRequest as read before the close for closePullRequest, the"
                                                 + " GHIssueComment for pullRequestComment when the exchange expects a reply"
                                                 + " (InOut), otherwise the body is unchanged, the GHCommitStatus for"
                                                 + " pullRequestState, a List of GHPullRequestFileDetail for pullRequestFiles,"
                                                 + " the content of the file as text for getCommitFile, and the GHIssue for"
                                                 + " createIssue"))
public class GitHub2Endpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    @UriPath(description = "What the consumer polls (commit, pullRequest, pullRequestComment, tag or event) or what the"
                           + " producer does (pullRequestComment, closePullRequest, pullRequestState, pullRequestFiles,"
                           + " getCommitFile or createIssue).")
    @Metadata(required = true)
    private GitHub2Type type;
    @UriPath(label = "consumer",
             description = "The branch whose commits the commit consumer polls, such as main. Required for the commit"
                           + " consumer, and not used by the other types.")
    private String branchName;
    @UriParam(label = "consumer", defaultValue = "last",
              description = "Where the commit consumer starts: last routes only the commits that are pushed after the"
                            + " consumer started, beginning routes up to the 100 newest commits of the branch on the first poll,"
                            + " and a commit SHA routes the commits that come after that commit on the branch. Applies"
                            + " again each time the consumer starts.")
    private String startingSha = "last";
    @UriParam(label = "consumer",
              description = "Whether the consumer routes the items that already exist when it starts (true), or only the"
                            + " ones that arrive after it started (false). Used by the event, pullRequest,"
                            + " pullRequestComment and tag consumers (the commit consumer uses startingSha). Applies again"
                            + " each time the consumer starts.")
    private boolean startFromBeginning;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the commit consumer sets the commit message as the body (true), or the"
                            + " org.kohsuke.github.GHCommit (false).")
    private boolean commitMessageAsBody = true;
    @UriParam(label = "security", security = "secret",
              description = "The GitHub token that authenticates the API requests, sent in the Authorization header: a personal access"
                            + " token (classic or fine-grained), an OAuth app token or a GitHub App installation token. Required, on"
                            + " the component or on the endpoint.")
    private String oauthToken;
    @UriParam(description = "The owner of the repository: the login of a user or of an organization.")
    @Metadata(required = true)
    private String repoOwner;
    @UriParam(description = "The name of the repository, without the owner.")
    @Metadata(required = true)
    private String repoName;
    @UriParam(label = "producer", enums = "error,failure,pending,success",
              description = "The state of the commit status that the pullRequestState producer creates. Required by"
                            + " the pullRequestState producer: it fails to start when the state is not set or unknown.")
    private String state;
    @UriParam(label = "producer",
              description = "The URL that the commit status of the pullRequestState producer links to, such as the page"
                            + " of a build.")
    private String targetUrl;
    @UriParam(label = "producer",
              description = "The charset of the content of the file for the getCommitFile producer (the default charset"
                            + " of the JVM if not set).")
    private String encoding;
    @UriParam(label = "consumer,advanced",
              description = "A custom strategy that fetches the events for the event consumer. By default the consumer"
                            + " lists the events of the repository (GET /repos/{owner}/{repo}/events).")
    private GitHub2EventFetchStrategy eventFetchStrategy;
    @UriParam(label = "advanced",
              description = "The URL of the GitHub REST API. Set it for GitHub Enterprise Server, such as"
                            + " https://github.example.com/api/v3. If not set, https://api.github.com is used.")
    private String apiUrl;

    public GitHub2Endpoint(String uri, GitHub2Component component) {
        super(uri, component);
    }

    @Override
    public String getServiceUrl() {
        return apiUrl != null ? apiUrl : "https://api.github.com";
    }

    @Override
    public String getServiceProtocol() {
        return "rest";
    }

    @Override
    public Producer createProducer() throws Exception {
        if (type == GitHub2Type.CLOSEPULLREQUEST) {
            return new ClosePullRequestProducer(this);
        } else if (type == GitHub2Type.PULLREQUESTCOMMENT) {
            return new PullRequestCommentProducer(this);
        } else if (type == GitHub2Type.PULLREQUESTSTATE) {
            return new PullRequestStateProducer(this);
        } else if (type == GitHub2Type.PULLREQUESTFILES) {
            return new PullRequestFilesProducer(this);
        } else if (type == GitHub2Type.GETCOMMITFILE) {
            return new GetCommitFileProducer(this);
        } else if (type == GitHub2Type.CREATEISSUE) {
            return new CreateIssueProducer(this);
        }
        throw new IllegalArgumentException("Cannot create producer with type " + type);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer = null;
        if (type == GitHub2Type.COMMIT) {
            StringHelper.notEmpty(branchName, "branchName", this);
            consumer = new CommitConsumer(this, processor, branchName, startingSha);
        } else if (type == GitHub2Type.PULLREQUEST) {
            consumer = new PullRequestConsumer(this, processor);
        } else if (type == GitHub2Type.PULLREQUESTCOMMENT) {
            consumer = new PullRequestCommentConsumer(this, processor);
        } else if (type == GitHub2Type.TAG) {
            consumer = new TagConsumer(this, processor);
        } else if (type == GitHub2Type.EVENT) {
            consumer = new EventsConsumer(this, processor);
        }

        if (consumer == null) {
            throw new IllegalArgumentException("Cannot create consumer with type " + type);
        }

        configureConsumer(consumer);
        return consumer;
    }

    public GitHub2Type getType() {
        return type;
    }

    /**
     * What the consumer polls (commit, pullRequest, pullRequestComment, tag or event) or what the producer does
     * (pullRequestComment, closePullRequest, pullRequestState, pullRequestFiles, getCommitFile or createIssue).
     */
    public void setType(GitHub2Type type) {
        this.type = type;
    }

    public String getBranchName() {
        return branchName;
    }

    /**
     * The branch whose commits the commit consumer polls, such as main. Required for the commit consumer, and not used
     * by the other types.
     */
    public void setBranchName(String branchName) {
        this.branchName = branchName;
    }

    public boolean isCommitMessageAsBody() {
        return commitMessageAsBody;
    }

    /**
     * Whether the commit consumer sets the commit message as the body (true), or the org.kohsuke.github.GHCommit
     * (false).
     */
    public void setCommitMessageAsBody(boolean commitMessageAsBody) {
        this.commitMessageAsBody = commitMessageAsBody;
    }

    public String getStartingSha() {
        return startingSha;
    }

    /**
     * Where the commit consumer starts: last routes only the commits that are pushed after the consumer started,
     * beginning routes up to the 100 newest commits of the branch on the first poll, and a commit SHA routes the
     * commits that come after that commit on the branch. Applies again each time the consumer starts.
     */
    public void setStartingSha(String startingSha) {
        this.startingSha = startingSha;
    }

    public boolean isStartFromBeginning() {
        return startFromBeginning;
    }

    /**
     * Whether the consumer routes the items that already exist when it starts (true), or only the ones that arrive
     * after it started (false). Used by the event, pullRequest, pullRequestComment and tag consumers (the commit
     * consumer uses startingSha). Applies again each time the consumer starts.
     */
    public void setStartFromBeginning(boolean startFromBeginning) {
        this.startFromBeginning = startFromBeginning;
    }

    public String getOauthToken() {
        return oauthToken;
    }

    /**
     * The GitHub token that authenticates the API requests, sent in the Authorization header: a personal access token
     * (classic or fine-grained), an OAuth app token or a GitHub App installation token. Required, on the component or
     * on the endpoint.
     */
    public void setOauthToken(String oauthToken) {
        this.oauthToken = oauthToken;
    }

    public String getRepoOwner() {
        return repoOwner;
    }

    /**
     * The owner of the repository: the login of a user or of an organization.
     */
    public void setRepoOwner(String repoOwner) {
        this.repoOwner = repoOwner;
    }

    public String getRepoName() {
        return repoName;
    }

    /**
     * The name of the repository, without the owner.
     */
    public void setRepoName(String repoName) {
        this.repoName = repoName;
    }

    public String getState() {
        return state;
    }

    /**
     * The state of the commit status that the pullRequestState producer creates. Required by the pullRequestState
     * producer: it fails to start when the state is not set or unknown.
     */
    public void setState(String state) {
        this.state = state;
    }

    public String getTargetUrl() {
        return targetUrl;
    }

    /**
     * The URL that the commit status of the pullRequestState producer links to, such as the page of a build.
     */
    public void setTargetUrl(String targetUrl) {
        this.targetUrl = targetUrl;
    }

    public String getEncoding() {
        return encoding;
    }

    /**
     * The charset of the content of the file for the getCommitFile producer (the default charset of the JVM if not
     * set).
     */
    public void setEncoding(String encoding) {
        this.encoding = encoding;
    }

    public GitHub2EventFetchStrategy getEventFetchStrategy() {
        return eventFetchStrategy;
    }

    /**
     * A custom strategy that fetches the events for the event consumer. By default the consumer lists the events of the
     * repository (GET /repos/{owner}/{repo}/events).
     */
    public void setEventFetchStrategy(GitHub2EventFetchStrategy eventFetchStrategy) {
        this.eventFetchStrategy = eventFetchStrategy;
    }

    public String getApiUrl() {
        return apiUrl;
    }

    /**
     * The URL of the GitHub REST API. Set it for GitHub Enterprise Server, such as https://github.example.com/api/v3.
     * If not set, https://api.github.com is used.
     */
    public void setApiUrl(String apiUrl) {
        this.apiUrl = apiUrl;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        ObjectHelper.notNull(oauthToken, "oauthToken");
    }
}
