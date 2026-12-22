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
package org.apache.camel.component.jolt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.joltcommunity.jolt.Transform;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * When the endpoint builds its transform again, what it uses in place of the spec, and the defaults of its options.
 */
public class JoltTransformCacheTest extends CamelTestSupport {

    @TempDir
    Path tempDir;

    @Test
    public void testContentCacheFalseReadsChangedSpec() throws Exception {
        Path spec = tempDir.resolve("spec.json");
        Files.writeString(spec, "{\"a\": \"x\"}", StandardCharsets.UTF_8);
        String uri = "jolt:file:" + spec.toAbsolutePath() + "?transformDsl=Shiftr&contentCache=false";

        assertEquals(Map.of("x", 1), template.requestBody(uri, Map.of("a", 1)));

        Files.writeString(spec, "{\"a\": \"y\"}", StandardCharsets.UTF_8);
        assertEquals(Map.of("y", 1), template.requestBody(uri, Map.of("a", 1)));
    }

    @Test
    public void testContentCacheTrueKeepsSpecUntilCleared() throws Exception {
        Path spec = tempDir.resolve("cached.json");
        Files.writeString(spec, "{\"a\": \"x\"}", StandardCharsets.UTF_8);
        String uri = "jolt:file:" + spec.toAbsolutePath() + "?transformDsl=Shiftr&contentCache=true";

        assertEquals(Map.of("x", 1), template.requestBody(uri, Map.of("a", 1)));

        Files.writeString(spec, "{\"a\": \"y\"}", StandardCharsets.UTF_8);
        assertEquals(Map.of("x", 1), template.requestBody(uri, Map.of("a", 1)));

        context.getEndpoint(uri, JoltEndpoint.class).clearContentCache();
        assertEquals(Map.of("y", 1), template.requestBody(uri, Map.of("a", 1)));
    }

    @Test
    public void testContextHeaderIgnoredByTransformWithoutContext() {
        Object out = template.requestBodyAndHeader(
                "jolt:org/apache/camel/component/jolt/shiftr.json?transformDsl=Shiftr&allowTemplateFromHeader=true",
                Map.of("name", "Camel"), JoltConstants.JOLT_CONTEXT, Map.of("key", "value"));

        assertEquals(Map.of("fullName", "Camel"), out);
    }

    @Test
    public void testComponentTransformKeptAfterClearContentCache() {
        JoltComponent component = new JoltComponent();
        component.setTransform((Transform) input -> Map.of("fixed", "yes"));
        context.addComponent("joltfixed", component);

        String uri = "joltfixed:dummy";
        assertEquals(Map.of("fixed", "yes"), template.requestBody(uri, Map.of("a", 1)));

        context.getEndpoint(uri, JoltEndpoint.class).clearContentCache();
        assertEquals(Map.of("fixed", "yes"), template.requestBody(uri, Map.of("a", 1)));
    }

    @Test
    public void testInputAndOutputTypeDefaultToHydrated() {
        JoltEndpoint endpoint = context.getEndpoint("jolt:org/apache/camel/component/jolt/shiftr.json", JoltEndpoint.class);

        assertEquals(JoltInputOutputType.Hydrated, endpoint.getInputType());
        assertEquals(JoltInputOutputType.Hydrated, endpoint.getOutputType());
    }
}
