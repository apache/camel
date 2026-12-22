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
package org.apache.camel.component.chunk;

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the extension, themeFolder and themeSubfolder options of {@link ChunkEndpoint}.
 */
public class ChunkThemeOptionsTest extends CamelTestSupport {

    @Test
    void testExtensionInDefaultThemeFolder() {
        String out = template.requestBodyAndHeader("direct:extension", "The Body", "name", "Andrew", String.class);
        assertEquals("Hello Andrew from the template with the txt extension.", out.trim());
    }

    @Test
    void testThemeSubfolderWithoutThemeFolder() {
        Exception e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("chunk:theme1?themeSubfolder=subfolder"));
        IllegalArgumentException cause = findCause(e);
        assertNotNull(cause, "Expected an IllegalArgumentException but was: " + e);
        assertTrue(cause.getMessage().startsWith("The themeSubfolder option subfolder needs the themeFolder option"),
                cause.getMessage());
    }

    @Test
    void testThemeFolderNotFound() {
        Exception e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("chunk:file_example?themeFolder=unknownfolder"));
        IllegalArgumentException cause = findCause(e);
        assertNotNull(cause, "Expected an IllegalArgumentException but was: " + e);
        assertTrue(cause.getMessage().startsWith("The themeFolder unknownfolder is not found on the classpath"),
                cause.getMessage());
    }

    private static IllegalArgumentException findCause(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof IllegalArgumentException iae) {
                return iae;
            }
            t = t.getCause();
        }
        return null;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:extension")
                        .to("chunk:hello_ext?extension=txt");
            }
        };
    }
}
