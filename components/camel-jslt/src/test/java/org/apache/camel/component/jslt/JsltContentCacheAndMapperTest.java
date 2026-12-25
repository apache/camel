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
package org.apache.camel.component.jslt;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class JsltContentCacheAndMapperTest extends CamelTestSupport {

    private static final String BODY = "{ \"foo\": \"foo\", \"bar\": \"bar\", \"num\": 321321321.123657891234 }";

    @TempDir
    Path dir;

    @Test
    public void testContentCacheFalseReloadsTheResource() throws Exception {
        Path file = dir.resolve("transformation.jslt");
        Files.writeString(file, ".foo", StandardCharsets.UTF_8);
        String uri = "jslt:file:" + file.toAbsolutePath() + "?contentCache=false";

        assertEquals("\"foo\"", template.requestBody(uri, BODY, String.class));

        Files.writeString(file, ".bar", StandardCharsets.UTF_8);
        assertEquals("\"bar\"", template.requestBody(uri, BODY, String.class));
    }

    @Test
    public void testContentCacheTrueKeepsTheExpressionUntilCleared() throws Exception {
        Path file = dir.resolve("transformation.jslt");
        Files.writeString(file, ".foo", StandardCharsets.UTF_8);
        String uri = "jslt:file:" + file.toAbsolutePath();

        assertEquals("\"foo\"", template.requestBody(uri, BODY, String.class));

        Files.writeString(file, ".bar", StandardCharsets.UTF_8);
        assertEquals("\"foo\"", template.requestBody(uri, BODY, String.class));

        context.getEndpoint(uri, JsltEndpoint.class).clearContentCache();
        assertEquals("\"bar\"", template.requestBody(uri, BODY, String.class));
    }

    @Test
    public void testMapBigDecimalAsFloatsDoesNotChangeTheConfiguredObjectMapper() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        context.getRegistry().bind("plainMapper", mapper);

        String result = template.requestBody(
                "jslt:org/apache/camel/component/jslt/simple/num.jslt?mapBigDecimalAsFloats=true&objectMapper=#plainMapper",
                BODY, String.class);

        assertEquals("321321321.123657891234", result);
        assertFalse(mapper.isEnabled(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS));
    }

    @Test
    public void testDefaultObjectMapperWithoutMapBigDecimalAsFloats() throws Exception {
        // a previous endpoint with mapBigDecimalAsFloats=true must not affect the default mapper of another one
        template.requestBody("jslt:org/apache/camel/component/jslt/simple/num.jslt?mapBigDecimalAsFloats=true", BODY,
                String.class);

        String result = template.requestBody("jslt:org/apache/camel/component/jslt/simple/num.jslt", BODY, String.class);

        // read as a double, so the exact decimal value is lost
        assertNotEquals("321321321.123657891234", result);
    }

    @Test
    public void testTemplateHeaderIsRemoved() {
        Exchange out = template.request("jslt:org/apache/camel/component/jslt/simple/transformation.jslt"
                                        + "?allowTemplateFromHeader=true",
                e -> {
                    e.getIn().setBody(BODY);
                    e.getIn().setHeader(JsltConstants.HEADER_JSLT_STRING, ".bar");
                });

        assertEquals("\"bar\"", out.getMessage().getBody(String.class));
        assertNull(out.getMessage().getHeader(JsltConstants.HEADER_JSLT_STRING));
    }
}
