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
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.github2.GitHub2Constants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kohsuke.github.GHIssueComment;
import org.kohsuke.github.GHPullRequestReviewComment;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.GitHubBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pullRequestComment producer adds a comment to the conversation of the pull request, or replies to the review
 * comment that the CamelGitHubInResponseTo header names. A local server stands in for the GitHub API (the review
 * comments of the library cannot be mocked: their getId has generated bridge methods).
 */
class PullRequestCommentProducerTest extends CamelTestSupport {

    // the requests that the server received: method, path and body
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String baseUrl;

    @BindToRegistry(GitHub2Constants.GITHUB_CLIENT)
    private final GitHub github = createGitHub();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("github2:pullRequestComment?repoOwner=acme&repoName=demo&oauthToken=not-used");
            }
        };
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void commentIsAddedToTheConversation() {
        Object body = template.requestBodyAndHeader("direct:start", "Looks good", GitHub2Constants.GITHUB_PULLREQUEST, 7);

        GHIssueComment comment = assertInstanceOf(GHIssueComment.class, body);
        assertEquals(500L, comment.getId());
        assertTrue(requests.contains("POST /repos/acme/demo/issues/7/comments {\"body\":\"Looks good\"}"),
                requests.toString());
        assertTrue(requests.stream().noneMatch(r -> r.contains("/pulls/7/comments")), requests.toString());
    }

    @Test
    void replyToReviewComment() {
        Object body = template.requestBodyAndHeaders("direct:start", "Fixed",
                Map.of(GitHub2Constants.GITHUB_PULLREQUEST, 7, GitHub2Constants.GITHUB_INRESPONSETO, 42L));

        GHPullRequestReviewComment reply = assertInstanceOf(GHPullRequestReviewComment.class, body);
        assertEquals(600L, reply.getId());
        assertEquals(42L, reply.getInReplyToId());
        assertTrue(requests.contains("POST /repos/acme/demo/pulls/7/comments/42/replies {\"body\":\"Fixed\"}"),
                requests.toString());
        assertTrue(requests.stream().noneMatch(r -> r.contains("/issues/7/comments")), requests.toString());
    }

    @Test
    void replyToUnknownReviewCommentFails() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBodyAndHeaders("direct:start", "Fixed",
                        Map.of(GitHub2Constants.GITHUB_PULLREQUEST, 7, GitHub2Constants.GITHUB_INRESPONSETO, "99")));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertEquals("No review comment with id 99 on pull request 7 to reply to", cause.getMessage());
        assertTrue(requests.stream().noneMatch(r -> r.startsWith("POST")), requests.toString());
    }

    @Test
    void pullRequestHeaderIsRequired() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:start", "Looks good"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertEquals("Pull request number must be specified", cause.getMessage());
        assertTrue(requests.stream().noneMatch(r -> r.contains("/pulls/")), requests.toString());
    }

    private GitHub createGitHub() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", this::handle);
            server.start();
            baseUrl = "http://localhost:" + server.getAddress().getPort();
            return new GitHubBuilder().withEndpoint(baseUrl).build();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String uriPath = exchange.getRequestURI().getPath();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(method + " " + uriPath + (body.isEmpty() ? "" : " " + body));

        String repo = baseUrl + "/repos/acme/demo";
        String json = null;
        if ("GET".equals(method) && "/repos/acme/demo".equals(uriPath)) {
            json = "{\"id\":1,\"name\":\"demo\",\"full_name\":\"acme/demo\",\"owner\":{\"login\":\"acme\",\"id\":2},"
                   + "\"url\":\"" + repo + "\"}";
        } else if ("GET".equals(method) && "/repos/acme/demo/pulls/7".equals(uriPath)) {
            json = "{\"id\":100,\"number\":7,\"url\":\"" + repo + "/pulls/7\",\"issue_url\":\"" + repo + "/issues/7\"}";
        } else if ("GET".equals(method) && "/repos/acme/demo/pulls/7/comments".equals(uriPath)) {
            json = "[{\"id\":41,\"body\":\"Typo\"},{\"id\":42,\"body\":\"Missing test\"}]";
        } else if ("POST".equals(method) && "/repos/acme/demo/pulls/7/comments/42/replies".equals(uriPath)) {
            json = "{\"id\":600,\"body\":\"Fixed\",\"in_reply_to_id\":42}";
        } else if ("POST".equals(method) && "/repos/acme/demo/issues/7/comments".equals(uriPath)) {
            json = "{\"id\":500,\"body\":\"Looks good\"}";
        }

        byte[] response = (json != null ? json : "{\"message\":\"Not Found\"}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(json != null ? ("POST".equals(method) ? 201 : 200) : 404, response.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response);
        }
    }
}
