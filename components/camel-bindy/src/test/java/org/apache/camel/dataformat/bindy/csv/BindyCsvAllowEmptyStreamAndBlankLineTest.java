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
package org.apache.camel.dataformat.bindy.csv;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.dataformat.bindy.annotation.CsvRecord;
import org.apache.camel.dataformat.bindy.annotation.DataField;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BindyCsvAllowEmptyStreamAndBlankLineTest extends CamelTestSupport {

    @Test
    public void testHeaderOnlyWithAllowEmptyStreamAnnotation() {
        List<?> result = template.requestBody("direct:headerOnly", "id,name\n", List.class);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testBlankLinesAreSkipped() {
        String csv = "id,name\n1,Alice\n\n   \n2,Bob\n";
        @SuppressWarnings("unchecked")
        List<ItemWithHeader> result = template.requestBody("direct:headerOnly", csv, List.class);
        assertEquals(2, result.size());
        assertEquals("Alice", result.get(0).name);
        assertEquals("Bob", result.get(1).name);
    }

    @Test
    public void testStreamWithZeroAvailableIsStillRead() {
        InputStream in = new FilterInputStream(
                new ByteArrayInputStream("id,name\n1,Alice\n".getBytes(StandardCharsets.UTF_8))) {
            @Override
            public int available() {
                return 0;
            }
        };

        ItemWithHeader result = template.requestBody("direct:headerOnly", in, ItemWithHeader.class);
        assertEquals(1, result.id);
        assertEquals("Alice", result.name);
    }

    @Test
    public void testBlankOnlyWithoutAllowEmptyStreamFails() {
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:strict", "\n   \n"));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertEquals("No records have been defined in the CSV", ex.getCause().getMessage());
    }

    @Test
    public void testParseErrorAfterBlankLineCountsSkippedLine() {
        String csv = "id,name\n1,Alice\n\nx,Bob\n";
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:headerOnly", csv));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
        assertTrue(ex.getCause().getMessage().contains("line: 3"),
                "Expected line 3 (after skipped header, including blank line) in error message, got: "
                                                                   + ex.getCause().getMessage());
    }

    @Test
    public void testTrimLineFalseSkipsEmptyButKeepsWhitespaceLine() {
        String csv = "text\nfirst\n\n \nsecond\n";
        @SuppressWarnings("unchecked")
        List<UntrimmedItem> result = template.requestBody("direct:untrimmed", csv, List.class);
        assertEquals(3, result.size());
        assertEquals("first", result.get(0).text);
        assertEquals(" ", result.get(1).text);
        assertEquals("second", result.get(2).text);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:headerOnly")
                        .unmarshal(new BindyCsvDataFormat(ItemWithHeader.class));

                from("direct:strict")
                        .unmarshal(new BindyCsvDataFormat(StrictItem.class));

                from("direct:untrimmed")
                        .unmarshal(new BindyCsvDataFormat(UntrimmedItem.class));
            }
        };
    }

    @CsvRecord(separator = ",", skipFirstLine = true, allowEmptyStream = true)
    public static class ItemWithHeader {
        @DataField(pos = 1)
        public int id;

        @DataField(pos = 2)
        public String name;
    }

    @CsvRecord(separator = ",")
    public static class StrictItem {
        @DataField(pos = 1)
        public int id;

        @DataField(pos = 2)
        public String name;
    }

    @CsvRecord(separator = ",", skipFirstLine = true, trimLine = false)
    public static class UntrimmedItem {
        @DataField(pos = 1)
        public String text;
    }
}
