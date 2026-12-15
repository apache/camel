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

import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * With includeBody=false the consumer aborts the stream of a large object when its exchange is done. The SDK then drops
 * the connection, and does not read the rest of the object. The test uses the SDK client that the component creates
 * from the options, not a mock. The client sends its requests to a local server on 127.0.0.1. With alibabacloud-oss-v2
 * 0.6.1 the abort reads the rest of the object, so this test fails with that version.
 */
class OSSConsumerAbortStreamRealClientTest extends CamelTestSupport {

    private static final String BUCKET = "test-bucket";
    // more than the socket buffers of a connection hold. So the server can write all of it only to a client that
    // reads it
    private static final long SIZE = 64L * 1024 * 1024;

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
    void abortedStreamDoesNotReadTheRestOfTheObject() throws Exception {
        server.putLargeObject(BUCKET, "large.bin", SIZE);
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // one poll. The route turns off stream caching, which would read the stream, and it does not read the
                // body
                from(server.uri(BUCKET) + "&includeBody=false&initialDelay=0&repeatCount=1")
                        .streamCache(false)
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        assertThat(mock.getExchanges().get(0).getIn().getBody()).as("the body").isInstanceOf(InputStream.class);
        await("the server ends the answer with the object").atMost(20, TimeUnit.SECONDS)
                .until(() -> server.largeAnswers().size() == 1);
        assertThat(server.largeAnswers().get(0)).as("the bytes that the server wrote of the object").isLessThan(SIZE);
    }
}
