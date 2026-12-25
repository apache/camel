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
package org.apache.camel.component.github2.producer;

import org.apache.camel.Exchange;
import org.apache.camel.component.github2.GitHub2Constants;
import org.apache.camel.component.github2.GitHub2Endpoint;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.util.ObjectHelper;
import org.kohsuke.github.GHPullRequest;
import org.kohsuke.github.GHPullRequestReviewComment;

/**
 * Producer endpoint that adds a comment on a GitHub pull request.
 *
 * The endpoint requires the "CamelGitHubPullRequest" header, identifying the pull request number (integer). If the
 * "CamelGitHubInResponseTo" header is provided (the id of a review comment of the pull request), the comment is a reply
 * to that review comment; otherwise it is added to the conversation of the pull request.
 */
public class PullRequestCommentProducer extends AbstractGitHub2Producer {

    public PullRequestCommentProducer(GitHub2Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Integer pullRequestNumber = exchange.getIn().getHeader(GitHub2Constants.GITHUB_PULLREQUEST, Integer.class);
        if (ObjectHelper.isEmpty(pullRequestNumber)) {
            throw new IllegalArgumentException("Pull request number must be specified");
        }
        Long inResponseTo = exchange.getIn().getHeader(GitHub2Constants.GITHUB_INRESPONSETO, Long.class);
        String text = exchange.getIn().getBody(String.class);

        GHPullRequest pullRequest = getRepository().getPullRequest(pullRequestNumber);

        Object response;
        if (inResponseTo != null && inResponseTo > 0) {
            // reply to a review comment (a comment on the code of the pull request)
            response = findReviewComment(pullRequest, pullRequestNumber, inResponseTo).reply(text);
        } else {
            // add a comment to the conversation of the pull request
            response = pullRequest.comment(text);
        }

        // support InOut
        ExchangeHelper.setOutBodyPatternAware(exchange, response);
    }

    private static GHPullRequestReviewComment findReviewComment(
            GHPullRequest pullRequest, int pullRequestNumber, long commentId)
            throws Exception {
        for (GHPullRequestReviewComment comment : pullRequest.listReviewComments()) {
            if (comment.getId() == commentId) {
                return comment;
            }
        }
        throw new IllegalArgumentException(
                "No review comment with id " + commentId + " on pull request " + pullRequestNumber + " to reply to");
    }
}
