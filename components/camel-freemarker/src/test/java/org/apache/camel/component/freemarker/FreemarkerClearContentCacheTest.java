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
package org.apache.camel.component.freemarker;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import freemarker.cache.CacheStorageWithGetSize;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FreemarkerClearContentCacheTest extends CamelTestSupport {

    @TempDir
    Path dir;

    @Test
    public void testClearContentCacheOfResourceWithScheme() throws Exception {
        Path file = dir.resolve("hello.ftl");
        Files.writeString(file, "Hello ${headers.name}", StandardCharsets.UTF_8);

        String uri = "freemarker:file:" + file.toAbsolutePath() + "?contentCache=true";
        FreemarkerEndpoint endpoint = context.getEndpoint(uri, FreemarkerEndpoint.class);

        assertEquals("Hello London", template.requestBodyAndHeader(uri, "Body", "name", "London", String.class));

        // the content is cached
        Files.writeString(file, "Bye ${headers.name}", StandardCharsets.UTF_8);
        assertEquals("Hello Paris", template.requestBodyAndHeader(uri, "Body", "name", "Paris", String.class));

        endpoint.clearContentCache();
        assertTrue(endpoint.isContentCacheCleared());
        assertEquals("Bye Paris", template.requestBodyAndHeader(uri, "Body", "name", "Paris", String.class));
    }

    @Test
    public void testEndpointsHaveTheirOwnTemplateCache() throws Exception {
        String uriA = "freemarker:org/apache/camel/component/freemarker/header.ftl";
        FreemarkerEndpoint endpointA = context.getEndpoint(uriA, FreemarkerEndpoint.class);

        assertEquals("Dear Ibsen, Claus", template.requestBodyAndHeaders(uriA, "Body",
                Map.of("firstName", "Claus", "lastName", "Ibsen"), String.class).trim());
        assertEquals(1, cacheSize(endpointA));

        // creating another endpoint does not clear the cached templates of endpoint A
        FreemarkerEndpoint endpointB = context.getEndpoint(
                "freemarker:org/apache/camel/component/freemarker/letter.ftl", FreemarkerEndpoint.class);
        assertNotSame(endpointA.getConfiguration().getCacheStorage(), endpointB.getConfiguration().getCacheStorage());
        assertEquals(1, cacheSize(endpointA));

        // nor does clearing the cache of endpoint B
        endpointB.clearContentCache();
        assertEquals(1, cacheSize(endpointA));

        endpointA.clearContentCache();
        assertEquals(0, cacheSize(endpointA));
    }

    private static int cacheSize(FreemarkerEndpoint endpoint) {
        return ((CacheStorageWithGetSize) endpoint.getConfiguration().getCacheStorage()).getSize();
    }
}
