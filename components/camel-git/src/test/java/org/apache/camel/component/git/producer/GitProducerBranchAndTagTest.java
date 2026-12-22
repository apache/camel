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
package org.apache.camel.component.git.producer;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.git.GitConstants;
import org.apache.camel.component.git.GitTestSupport;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The producer operations use the branch, and not a tag with the same name, and merge without a targetBranchName reads
 * init.defaultBranch of its own git config.
 */
public class GitProducerBranchAndTagTest extends GitTestSupport {

    private static final String SAME_NAME = "release";
    private static final String FEATURE = "feature";
    private static final String CONFIG_TARGET = "fromClasspath";

    @Test
    public void commitOnBranchWithTagOfSameName() throws Exception {
        try (Git git = getGitTestRepository()) {
            RevCommit first = git.commit().setMessage(commitMessage).call();
            git.branchCreate().setName(SAME_NAME).call();
            git.tag().setName(SAME_NAME).call();

            template.send("direct:commit-same-name",
                    exchange -> exchange.getIn().setHeader(GitConstants.GIT_COMMIT_MESSAGE, commitMessageBranch));

            Repository repo = git.getRepository();
            // the commit is on the branch, and HEAD is the branch and not the detached tag
            assertEquals("refs/heads/" + SAME_NAME, repo.getFullBranch());
            assertEquals(commitMessageBranch, repo.parseCommit(repo.resolve("refs/heads/" + SAME_NAME)).getShortMessage());
            assertEquals(first, repo.parseCommit(repo.resolve("refs/tags/" + SAME_NAME)));
        }
    }

    @Test
    public void mergeIntoTargetBranchWithTagOfSameName() throws Exception {
        try (Git git = getGitTestRepository()) {
            git.commit().setMessage(commitMessage).call();
            git.branchCreate().setName(SAME_NAME).call();
            git.tag().setName(SAME_NAME).call();
            git.checkout().setCreateBranch(true).setName(FEATURE).call();
            RevCommit feature = git.commit().setMessage(commitMessageBranch).call();
            git.checkout().setName("master").call();

            MergeResult result = template.requestBody("direct:merge-same-name", "", MergeResult.class);

            assertEquals(MergeResult.MergeStatus.FAST_FORWARD, result.getMergeStatus());
            Repository repo = git.getRepository();
            assertEquals("refs/heads/" + SAME_NAME, repo.getFullBranch());
            assertEquals(feature, repo.parseCommit(repo.resolve("refs/heads/" + SAME_NAME)));
        }
    }

    @Test
    public void mergeTargetFromOwnGitConfigFile() throws Exception {
        try (Git git = getGitTestRepository()) {
            git.commit().setMessage(commitMessage).call();
            git.branchCreate().setName(CONFIG_TARGET).call();
            git.checkout().setCreateBranch(true).setName(FEATURE).call();
            RevCommit feature = git.commit().setMessage(commitMessageBranch).call();
            git.checkout().setName("master").call();

            // the endpoint without gitConfigFile started after this one, which must still use its own config
            MergeResult result = template.requestBody("direct:merge-config-file", "", MergeResult.class);

            assertEquals(MergeResult.MergeStatus.FAST_FORWARD, result.getMergeStatus());
            Repository repo = git.getRepository();
            assertEquals("refs/heads/" + CONFIG_TARGET, repo.getFullBranch());
            assertEquals(feature, repo.parseCommit(repo.resolve("refs/heads/" + CONFIG_TARGET)));
        }
    }

    @Test
    public void noOperation() throws Exception {
        getTestRepository();

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:no-operation", ""));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertEquals("The operation option or the CamelGitOperation header must be set", cause.getMessage());
    }

    @Override
    protected RouteBuilder createRouteBuilder() throws Exception {
        // force create git repo before routes
        getTestRepository();
        final String dir = getGitDir().getPath();
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:commit-same-name").to("git://" + dir + "?operation=commit&branchName=" + SAME_NAME);
                from("direct:merge-same-name")
                        .to("git://" + dir + "?operation=merge&branchName=" + FEATURE + "&targetBranchName=" + SAME_NAME);
                from("direct:merge-config-file")
                        .to("git://" + dir + "?operation=merge&branchName=" + FEATURE
                            + "&gitConfigFile=classpath:git.config");
                // started after the route above, it sets the JGit SystemReader of the JVM back to the default
                from("direct:log").to("git://" + dir + "?operation=log");
                from("direct:no-operation").to("git://" + dir);
            }
        };
    }

}
