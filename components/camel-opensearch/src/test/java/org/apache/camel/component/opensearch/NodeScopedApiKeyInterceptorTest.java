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
package org.apache.camel.component.opensearch;

import java.util.List;
import java.util.Set;

import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpRequest;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NodeScopedApiKeyInterceptorTest {

    @Test
    void addsTheKeyOnlyOverTheSchemesOfTheConfiguredHosts() {
        // the configured hosts use https, and the client lists a node with http too, as the sniffer can
        List<HttpHost> nodes = List.of(new HttpHost("https", "os1.example.com", 9200),
                new HttpHost("http", "os2.example.com", 9200));
        NodeScopedApiKeyInterceptor interceptor = new NodeScopedApiKeyInterceptor("my-key", Set.of("https"), () -> nodes);

        assertEquals("ApiKey my-key", authorization(interceptor, new HttpHost("https", "os1.example.com", 9200)));
        assertNull(authorization(interceptor, new HttpHost("http", "os2.example.com", 9200)));
    }

    private static String authorization(NodeScopedApiKeyInterceptor interceptor, HttpHost target) {
        HttpRequest request = new BasicHttpRequest("GET", target, "/");
        interceptor.process(request, null, null);
        Header header = request.getFirstHeader(HttpHeaders.AUTHORIZATION);
        return header != null ? header.getValue() : null;
    }
}
