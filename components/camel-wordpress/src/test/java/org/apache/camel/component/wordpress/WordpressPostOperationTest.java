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
package org.apache.camel.component.wordpress;

import java.util.Map;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.wordpress.api.WordpressConstants;
import org.apache.camel.component.wordpress.api.model.Content;
import org.apache.camel.component.wordpress.api.model.Post;
import org.apache.camel.component.wordpress.api.model.PublishableStatus;
import org.apache.camel.component.wordpress.api.test.WordpressServerHttpRequestHandler;
import org.junit.jupiter.api.Test;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class WordpressPostOperationTest extends WordpressComponentTestSupport {

    @Test
    public void testPostSingleRequest() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultSingle");
        mock.expectedMinimumMessageCount(1);
        mock.allMessages().body().isInstanceOf(Post.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testPostListRequest() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultList");
        mock.expectedMinimumMessageCount(1);
        mock.allMessages().body().isInstanceOf(Post.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertPost() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.message(0).body().isInstanceOf(Post.class);
        mock.expectedMessageCount(1);

        final Post request = new Post();
        request.setAuthor(2);
        request.setTitle(new Content("hello from postman 2"));

        final Post response = (Post) template.requestBody("direct:insertPost", request);
        assertThat(response.getId(), is(9));
        assertThat(response.getStatus(), is(PublishableStatus.draft));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdatePost() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultUpdate");
        mock.message(0).body().isInstanceOf(Post.class);
        mock.expectedMessageCount(1);

        final Post request = new Post();
        request.setAuthor(2);
        request.setTitle(new Content("hello from postman 2 - update"));

        final Post response = (Post) template.requestBody("direct:updatePost", request);
        assertThat(response.getId(), is(9));
        assertThat(response.getStatus(), is(PublishableStatus.draft));
        assertThat(response.getTitle().getRaw(), is("hello from postman 2 - update"));
        assertThat(response.getTitle().getRendered(), is("hello from postman 2 &#8211; update"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertPostFromJsonText() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.expectedMessageCount(1);

        final Post response = (Post) template.requestBody("direct:insertPost",
                "{\"author\": 2, \"title\": {\"raw\": \"hello from json text\"}}");
        assertThat(response.getId(), is(9));
        assertThat(WordpressServerHttpRequestHandler.getLastRequestBody(), containsString("\"hello from json text\""));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertPostFromJsonBytes() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.expectedMessageCount(1);

        final Post response = (Post) template.requestBody("direct:insertPost",
                "{\"author\": 2, \"title\": {\"raw\": \"hello from json bytes\"}}".getBytes());
        assertThat(response.getId(), is(9));
        assertThat(WordpressServerHttpRequestHandler.getLastRequestBody(), containsString("\"hello from json bytes\""));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdatePostFromMap() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultUpdate");
        mock.expectedMessageCount(1);

        final Post response = (Post) template.requestBody("direct:updatePost",
                Map.of("author", 2, "title", Map.of("raw", "hello from map")));
        assertThat(response.getId(), is(9));
        assertThat(WordpressServerHttpRequestHandler.getLastRequestBody(), containsString("\"hello from map\""));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertPostWithInvalidBody() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:insertPost", 123));
        assertThat(e.getCause(), instanceOf(InvalidPayloadException.class));

        e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:insertPost", "not json"));
        assertThat(e.getCause(), instanceOf(InvalidPayloadException.class));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testDeletePost() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultDelete");
        mock.message(0).body().isInstanceOf(Post.class);
        mock.expectedMessageCount(1);

        final Post response = (Post) template.requestBody("direct:deletePost", "");
        assertThat(response.getId(), is(9));
        assertThat(response.getStatus(), is(PublishableStatus.trash));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                final WordpressConfiguration configuration = new WordpressConfiguration();
                final WordpressComponent component = new WordpressComponent();
                configuration.setApiVersion(WordpressConstants.API_VERSION);
                configuration.setUrl(getServerBaseUrl());
                component.setConfiguration(configuration);
                getContext().addComponent("wordpress", component);

                from("wordpress:post?criteria.perPage=10&criteria.orderBy=author&criteria.categories=camel,dozer,json")
                        .to("mock:resultList");

                from("wordpress:post?id=114913").to("mock:resultSingle");

                from("direct:deletePost").to("wordpress:post:delete?id=9&user=ben&password=password123")
                        .to("mock:resultDelete");
                from("direct:insertPost").to("wordpress:post?user=ben&password=password123").to("mock:resultInsert");
                from("direct:updatePost").to("wordpress:post?id=9&user=ben&password=password123").to("mock:resultUpdate");
            }
        };
    }

}
