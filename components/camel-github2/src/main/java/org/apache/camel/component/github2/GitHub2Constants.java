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

import org.apache.camel.spi.Metadata;

public interface GitHub2Constants {

    String GITHUB_CLIENT = "github2Client";

    /**
     * The number of the pull request. Set by the pullRequest and pullRequestComment consumers, and required by the
     * pullRequestComment, closePullRequest and pullRequestFiles producers.
     */
    @Metadata(description = "The number of the pull request. Set by the pullRequest and pullRequestComment consumers,"
                            + " and required by the pullRequestComment, closePullRequest and pullRequestFiles producers.",
              javaType = "org.kohsuke.github.GHPullRequest or Integer")
    String GITHUB_PULLREQUEST = "CamelGitHubPullRequest";
    /**
     * The id of a review comment (a comment on the code) of the pull request to reply to. When it is set, the
     * pullRequestComment producer replies to that review comment; otherwise it adds a comment to the conversation of
     * the pull request.
     */
    @Metadata(label = "producer",
              description = "The id of a review comment (a comment on the code) of the pull request to reply to. When"
                            + " it is set, the pullRequestComment producer replies to that review comment; otherwise it"
                            + " adds a comment to the conversation of the pull request.",
              javaType = "Long")
    String GITHUB_INRESPONSETO = "CamelGitHubInResponseTo";
    /**
     * The SHA of the head commit of the pull request. Set by the pullRequest consumer, and required by the
     * pullRequestState producer, which creates the commit status on this commit.
     */
    @Metadata(description = "The SHA of the head commit of the pull request. Set by the pullRequest consumer, and required"
                            + " by the pullRequestState producer, which creates the commit status on this commit.",
              javaType = "String")
    String GITHUB_PULLREQUEST_HEAD_COMMIT_SHA = "CamelGitHubPullRequestHeadCommitSha";
    /**
     * The title of the issue that the createIssue producer creates (required).
     */
    @Metadata(label = "producer", description = "The title of the issue that the createIssue producer creates (required).",
              javaType = "String")
    String GITHUB_ISSUE_TITLE = "CamelGitHubIssueTitle";

    /**
     * The name in the GitHub profile of the author of the commit, or the author name that git recorded when the user
     * cannot be looked up. Not set when the author has no GitHub account.
     */
    @Metadata(label = "consumer",
              description = "The name in the GitHub profile of the author of the commit, or the author name that git"
                            + " recorded when the user cannot be looked up. Not set when the author has no GitHub account.",
              javaType = "String")
    String GITHUB_COMMIT_AUTHOR = "CamelGitHubCommitAuthor";
    /**
     * The name in the GitHub profile of the committer of the commit, or the committer name that git recorded when the
     * user cannot be looked up. Not set when the committer has no GitHub account.
     */
    @Metadata(label = "consumer",
              description = "The name in the GitHub profile of the committer of the commit, or the committer name that"
                            + " git recorded when the user cannot be looked up. Not set when the committer has no GitHub"
                            + " account.",
              javaType = "String")
    String GITHUB_COMMIT_COMMITTER = "CamelGitHubCommitCommitter";
    /**
     * The SHA of the commit. Set by the commit consumer, and required by the getCommitFile producer, which reads the
     * file at this commit: a full SHA of 40 hexadecimal characters, not a branch or tag name.
     */
    @Metadata(description = "The SHA of the commit. Set by the commit consumer, and required by the getCommitFile producer,"
                            + " which reads the file at this commit: a full SHA of 40 hexadecimal characters, not a branch"
                            + " or tag name.",
              javaType = "String")
    String GITHUB_COMMIT_SHA = "CamelGitHubCommitSha";
    /**
     * The path of the file in the repository for the getCommitFile producer. If not set, the body is the path.
     */
    @Metadata(label = "producer",
              description = "The path of the file in the repository for the getCommitFile producer. If not set, the body"
                            + " is the path.",
              javaType = "String")
    String GITHUB_FILE_PATH = "CamelGitHubFilePath";
    /**
     * The URL of the web page of the commit on GitHub.
     */
    @Metadata(label = "consumer", description = "The URL of the web page of the commit on GitHub.", javaType = "String")
    String GITHUB_COMMIT_URL = "CamelGitHubCommitUrl";
    /**
     * The org.kohsuke.github.GHEventInfo of the event, with its actor, repository and creation time; getPayload(Class)
     * gives the payload of the event.
     */
    @Metadata(label = "consumer",
              description = "The org.kohsuke.github.GHEventInfo of the event, with its actor, repository and creation"
                            + " time; getPayload(Class) gives the payload of the event.",
              javaType = "org.kohsuke.github.GHEventInfo")
    String GITHUB_EVENT_PAYLOAD = "CamelGitHubEventPayload";
}
