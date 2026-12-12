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
package org.apache.camel.component.es;

import java.util.List;
import java.util.Set;

import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.message.BasicHttpRequest;
import org.apache.http.protocol.HttpCoreContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NodeScopedApiKeyInterceptorTest {

    @Test
    void addsTheKeyOnlyOverTheSchemesOfTheConfiguredHosts() {
        // the configured hosts use https, and the client lists a node with http too, as the sniffer can
        List<HttpHost> nodes = List.of(new HttpHost("es1.example.com", 9200, "https"),
                new HttpHost("es2.example.com", 9200, "http"));
        NodeScopedApiKeyInterceptor interceptor = new NodeScopedApiKeyInterceptor("my-key", Set.of("https"), () -> nodes);

        assertEquals("ApiKey my-key", authorization(interceptor, new HttpHost("es1.example.com", 9200, "https")));
        assertNull(authorization(interceptor, new HttpHost("es2.example.com", 9200, "http")));
    }

    private static String authorization(NodeScopedApiKeyInterceptor interceptor, HttpHost target) {
        HttpRequest request = new BasicHttpRequest("GET", "/");
        HttpCoreContext context = HttpCoreContext.create();
        context.setTargetHost(target);
        interceptor.process(request, context);
        Header header = request.getFirstHeader(HttpHeaders.AUTHORIZATION);
        return header != null ? header.getValue() : null;
    }
}
