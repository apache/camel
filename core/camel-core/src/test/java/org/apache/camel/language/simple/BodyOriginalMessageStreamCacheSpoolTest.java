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
package org.apache.camel.language.simple;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.apache.camel.CamelContext;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.StreamCachingStrategy;
import org.junit.jupiter.api.Test;

/**
 * The same as {@link BodyOriginalMessageStreamCacheTest}, but the original body is spooled to a file, so the reset of a
 * {@link org.apache.camel.converter.stream.FileInputStreamCache} is used.
 */
public class BodyOriginalMessageStreamCacheSpoolTest extends BodyOriginalMessageStreamCacheTest {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        StreamCachingStrategy strategy = context.getStreamCachingStrategy();
        strategy.setSpoolEnabled(true);
        strategy.setSpoolDirectory(testDirectory().toFile());
        // spool every stream, also a short one
        strategy.setSpoolThreshold(1);
        return context;
    }

    @Test
    public void testOriginalBodyIsSpooledAndReadTwice() throws Exception {
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedHeaderReceived("originalType", "FileInputStreamCache");
        result.expectedHeaderReceived("first", "World");
        result.expectedHeaderReceived("second", "World");
        result.expectedBodiesReceived("World");

        // a stream that is not a ByteArrayInputStream, so it is spooled to a file instead of cached in memory
        template.sendBody("direct:start",
                new BufferedInputStream(new ByteArrayInputStream("World".getBytes(StandardCharsets.UTF_8))));

        assertMockEndpointsSatisfied();
    }
}
