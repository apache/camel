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

import java.io.IOException;
import java.util.Locale;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.github2.GitHub2Constants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.kohsuke.github.GHCommitState;
import org.kohsuke.github.GHCommitStatus;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GitHub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The pullRequestState producer creates a commit status with the state of the endpoint, which GitHub requires.
 */
class PullRequestStateProducerTest extends CamelTestSupport {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String OPTIONS = "repoOwner=acme&repoName=demo&oauthToken=not-used";

    private final GHRepository repository = mock(GHRepository.class);

    @BindToRegistry(GitHub2Constants.GITHUB_CLIENT)
    private final GitHub github = createGitHub();

    @Test
    void createsStatusWithTheState() throws Exception {
        GHCommitStatus created = new GHCommitStatus();
        when(repository.createCommitStatus(SHA, GHCommitState.SUCCESS, "https://ci.example.com/42", "Build passed", null))
                .thenReturn(created);
        addRoute("github2:pullRequestState?state=success&targetUrl=https://ci.example.com/42&" + OPTIONS);

        Object body = template.requestBodyAndHeader("direct:start", "Build passed",
                GitHub2Constants.GITHUB_PULLREQUEST_HEAD_COMMIT_SHA, SHA);

        assertSame(created, body);
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void stateIsReadIndependentOfTheDefaultLocale() throws Exception {
        Locale defaultLocale = Locale.getDefault();
        try {
            // in Turkish the upper case of "i" is a dotted capital I, so "pending" would not match PENDING
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            addRoute("github2:pullRequestState?state=pending&" + OPTIONS);

            template.requestBodyAndHeader("direct:start", "Build started",
                    GitHub2Constants.GITHUB_PULLREQUEST_HEAD_COMMIT_SHA, SHA);
        } finally {
            Locale.setDefault(defaultLocale);
        }

        verify(repository).createCommitStatus(SHA, GHCommitState.PENDING, null, "Build started", null);
    }

    @Test
    void missingStateFailsAtStartup() {
        Exception e = assertThrows(Exception.class, () -> addRoute("github2:pullRequestState?" + OPTIONS));

        IllegalArgumentException cause = findCause(e);
        assertEquals("The state option must be set for the pullRequestState producer, one of: pending, success, error,"
                     + " failure",
                cause.getMessage());
    }

    @Test
    void unknownStateFailsAtStartup() {
        Exception e = assertThrows(Exception.class, () -> addRoute("github2:pullRequestState?state=done&" + OPTIONS));

        IllegalArgumentException cause = findCause(e);
        assertTrue(cause.getMessage().startsWith("Unknown state done for the pullRequestState producer"),
                cause.getMessage());
    }

    @Test
    void shaHeaderIsRequired() throws Exception {
        addRoute("github2:pullRequestState?state=failure&" + OPTIONS);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:start", "Build failed"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains(GitHub2Constants.GITHUB_PULLREQUEST_HEAD_COMMIT_SHA), cause.getMessage());
        verify(repository, never()).createCommitStatus(anyString(), any(), any(), any(), any());
    }

    private void addRoute(String uri) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(uri);
            }
        });
    }

    private static IllegalArgumentException findCause(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof IllegalArgumentException iae && iae.getMessage() != null
                    && iae.getMessage().contains("pullRequestState producer")) {
                return iae;
            }
            t = t.getCause();
        }
        throw new AssertionError("No IllegalArgumentException about the state in the causes of " + e, e);
    }

    private GitHub createGitHub() {
        GitHub client = mock(GitHub.class);
        try {
            when(client.getRepository("acme/demo")).thenReturn(repository);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return client;
    }
}
