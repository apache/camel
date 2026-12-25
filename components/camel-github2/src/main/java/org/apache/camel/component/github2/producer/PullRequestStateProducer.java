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

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

import org.apache.camel.Exchange;
import org.apache.camel.component.github2.GitHub2Constants;
import org.apache.camel.component.github2.GitHub2Endpoint;
import org.apache.camel.util.ObjectHelper;
import org.kohsuke.github.GHCommitState;
import org.kohsuke.github.GHCommitStatus;

/**
 * Producer endpoint that sets the commit status.
 *
 * The endpoint requires the "CamelGitHubPullRequestHeadCommitSha" header, identifying the commit SHA on which the state
 * will be recorded. The state option of the endpoint is required.
 */
public class PullRequestStateProducer extends AbstractGitHub2Producer {

    private final String state;
    private final String targetUrl;
    private GHCommitState ghState;

    public PullRequestStateProducer(GitHub2Endpoint endpoint) {
        super(endpoint);
        this.state = endpoint.getState();
        this.targetUrl = endpoint.getTargetUrl();
    }

    @Override
    protected void doInit() throws Exception {
        // GitHub requires the state of a commit status
        ghState = parseState(state);
        super.doInit();
    }

    private static GHCommitState parseState(String state) {
        String allowed = Arrays.stream(GHCommitState.values()).map(s -> s.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
        if (ObjectHelper.isEmpty(state)) {
            throw new IllegalArgumentException(
                    "The state option must be set for the pullRequestState producer, one of: " + allowed);
        }
        try {
            return GHCommitState.valueOf(state.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown state " + state + " for the pullRequestState producer, one of: " + allowed, e);
        }
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        String sha = exchange.getIn().getHeader(GitHub2Constants.GITHUB_PULLREQUEST_HEAD_COMMIT_SHA, String.class);
        if (ObjectHelper.isEmpty(sha)) {
            throw new IllegalArgumentException(
                    "The " + GitHub2Constants.GITHUB_PULLREQUEST_HEAD_COMMIT_SHA + " header must be specified");
        }
        String description = exchange.getIn().getBody(String.class);

        GHCommitStatus status = getRepository().createCommitStatus(
                sha,
                ghState,
                targetUrl,
                description,
                null // context
        );

        // copy the header of in message to the out message
        exchange.getMessage().copyFrom(exchange.getIn());
        exchange.getMessage().setBody(status);
    }
}
