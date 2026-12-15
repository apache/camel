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
package org.apache.camel.component.rss;

import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.time.Duration;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class RssTimeoutTest extends CamelTestSupport {

    @Test
    void timeoutsDefaultTo30Seconds() {
        RssEndpoint endpoint = context.getEndpoint("rss:http://localhost/feed", RssEndpoint.class);

        assertEquals(30000, endpoint.getConnectTimeout());
        assertEquals(30000, endpoint.getReadTimeout());
    }

    @Test
    void timeoutsCanBeSetInTheUri() {
        RssEndpoint endpoint = context.getEndpoint("rss:http://localhost/feed?connectTimeout=1000&readTimeout=2000",
                RssEndpoint.class);

        assertEquals(1000, endpoint.getConnectTimeout());
        assertEquals(2000, endpoint.getReadTimeout());
    }

    @Test
    void readTimeoutStopsWaitingForAServerThatDoesNotAnswer() throws Exception {
        // the operating system accepts the connection, but nothing ever reads the request or answers it
        try (ServerSocket server = new ServerSocket(0)) {
            String feedUri = "http://localhost:" + server.getLocalPort() + "/feed";

            assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> assertThrows(SocketTimeoutException.class,
                            () -> RssUtils.createFeed(feedUri, getClass().getClassLoader(), 1000, 500)));
        }
    }
}
