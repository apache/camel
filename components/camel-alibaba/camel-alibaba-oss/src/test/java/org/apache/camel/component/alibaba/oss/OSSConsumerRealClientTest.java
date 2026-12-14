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
package org.apache.camel.component.alibaba.oss;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.NotifyBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.FakeOssServer.Request;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

/**
 * The consumer, with the SDK client that the component creates from the options, not a mock. The client sends its
 * requests to a local server on 127.0.0.1, which each test starts and stops. The test uses a made-up region and
 * AccessKey pair. Each route polls a fixed number of times, so that it sends no request after the test.
 */
class OSSConsumerRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";

    private FakeOssServer server;

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        server = new FakeOssServer();
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (server != null) {
            server.close();
        }
        super.cleanupResources();
    }

    @Test
    void consumesTheObjectsUnderThePrefixAndDeletesThem() throws Exception {
        // the key outside the prefix comes first, so a poll without the prefix routes it before the two expected
        // objects
        server.putObject(BUCKET, "a/c.txt", "c".getBytes(StandardCharsets.UTF_8));
        server.putObject(BUCKET, "in/a.txt", "a".getBytes(StandardCharsets.UTF_8));
        server.putObject(BUCKET, "in/b.txt", "b".getBytes(StandardCharsets.UTF_8));
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(2);
        NotifyBuilder done = new NotifyBuilder(context).whenDone(2).create();

        // one poll, which lists both objects under the prefix
        addRoute("&prefix=in/&deleteAfterRead=true&repeatCount=1");

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges())
                .extracting(OSSConsumerRealClientTest::key, OSSConsumerRealClientTest::text)
                .containsExactlyInAnyOrder(tuple("in/a.txt", "a"), tuple("in/b.txt", "b"));
        await("both exchanges are done").atMost(20, TimeUnit.SECONDS).until(done::matches);
        // the consumer deleted each object when its exchange was done
        assertThat(server.keys(BUCKET)).containsExactly("a/c.txt");
    }

    @Test
    void consumesAllObjectsOverThePollsWithTheContinuationToken() throws Exception {
        for (int i = 1; i <= 5; i++) {
            server.putObject(BUCKET, i + ".txt", String.valueOf(i).getBytes(StandardCharsets.UTF_8));
        }
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(5);

        // three polls of at most two objects. The objects stay. So a later poll reaches the next objects only with the
        // continuation token
        addRoute("&maxMessagesPerPoll=2&repeatCount=3");

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges())
                .extracting(OSSConsumerRealClientTest::key, OSSConsumerRealClientTest::text)
                .containsExactlyInAnyOrder(tuple("1.txt", "1"), tuple("2.txt", "2"), tuple("3.txt", "3"),
                        tuple("4.txt", "4"), tuple("5.txt", "5"));
        assertThat(server.requests())
                .filteredOn(request -> request.path().equals("/" + BUCKET + "/"))
                .extracting(Request::query)
                .as("the listings of the three polls")
                .hasSize(3)
                .satisfiesExactly(
                        query -> assertThat(query).contains("max-keys=2").doesNotContain("continuation-token="),
                        query -> assertThat(query).contains("max-keys=2", "continuation-token="),
                        query -> assertThat(query).contains("max-keys=2", "continuation-token="));
    }

    private void addRoute(String options) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(server.uri(BUCKET) + "&initialDelay=0&delay=10" + options)
                        .to("mock:result");
            }
        });
    }

    private static String key(Exchange exchange) {
        return exchange.getIn().getHeader(OSSHeaders.OBJECT_KEY, String.class);
    }

    private static String text(Exchange exchange) {
        return new String(exchange.getIn().getBody(byte[].class), StandardCharsets.UTF_8);
    }
}
