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
import org.apache.camel.component.wordpress.api.model.User;
import org.apache.camel.component.wordpress.api.test.WordpressServerHttpRequestHandler;
import org.junit.jupiter.api.Test;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class WordpressUserOperationTest extends WordpressComponentTestSupport {

    @Test
    public void testUserSingleRequest() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultSingle");
        mock.expectedMinimumMessageCount(1);
        mock.allMessages().body().isInstanceOf(User.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUserListRequest() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:resultList");
        mock.expectedMinimumMessageCount(1);
        mock.allMessages().body().isInstanceOf(User.class);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertUser() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.message(0).body().isInstanceOf(User.class);
        mock.expectedMessageCount(1);

        final User request = new User();
        request.setEmail("bill.denbrough@derry.com");
        request.setUsername("bdenbrough");
        request.setFirstName("Bill");
        request.setLastName("Denbrough");
        request.setNickname("Big Bill");

        final User response = (User) template.requestBody("direct:insertUser", request);
        assertThat(response.getId(), is(3));
        assertThat(response.getSlug(), is("bdenbrough"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdateUser() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultUpdate");
        mock.message(0).body().isInstanceOf(User.class);
        mock.expectedMessageCount(1);

        final User request = new User();
        request.setEmail("admin@email.com");

        final User response = (User) template.requestBody("direct:updateUser", request);
        assertThat(response.getId(), is(1));
        assertThat(response.getEmail(), is("admin@email.com"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testDeleteUser() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultDelete");
        mock.message(0).body().isInstanceOf(User.class);
        mock.expectedMessageCount(1);

        final User response = (User) template.requestBody("direct:deleteUser", "");
        assertThat(response.getId(), is(4));
        assertThat(response.getUsername(), is("bmarsh"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testInsertUserFromJsonText() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultInsert");
        mock.expectedMessageCount(1);

        final User response = (User) template.requestBody("direct:insertUser",
                "{\"username\": \"bdenbrough\", \"email\": \"bill.denbrough@derry.com\", \"first_name\": \"Bill\"}");
        assertThat(response.getId(), is(3));
        assertThat(WordpressServerHttpRequestHandler.getLastRequestBody(), containsString("\"first_name\":\"Bill\""));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdateUserFromMap() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultUpdate");
        mock.expectedMessageCount(1);

        final User response = (User) template.requestBody("direct:updateUser",
                Map.of("email", "admin@email.com", "last_name", "Denbrough"));
        assertThat(response.getId(), is(1));
        assertThat(WordpressServerHttpRequestHandler.getLastRequestBody(), containsString("\"last_name\":\"Denbrough\""));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void testUpdateUserWithInvalidBody() throws InterruptedException {
        MockEndpoint mock = getMockEndpoint("mock:resultUpdate");
        mock.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:updateUser", 123));
        assertThat(e.getCause(), instanceOf(InvalidPayloadException.class));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                final WordpressConfiguration configuration = new WordpressConfiguration();
                final WordpressComponent component = new WordpressComponent();
                configuration.setUrl(getServerBaseUrl());
                component.setConfiguration(configuration);
                getContext().addComponent("wordpress", component);

                from("wordpress:user?criteria.perPage=10&criteria.orderBy=name&criteria.roles=admin,editor")
                        .to("mock:resultList");

                from("wordpress:user?id=114913").to("mock:resultSingle");

                from("direct:deleteUser").to("wordpress:user:delete?id=9&user=ben&password=password123")
                        .to("mock:resultDelete");
                from("direct:insertUser").to("wordpress:user?user=ben&password=password123").to("mock:resultInsert");
                from("direct:updateUser").to("wordpress:user?id=9&user=ben&password=password123").to("mock:resultUpdate");
            }
        };
    }

}
