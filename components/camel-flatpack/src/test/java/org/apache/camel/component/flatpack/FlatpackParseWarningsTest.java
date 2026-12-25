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
package org.apache.camel.component.flatpack;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dataformat.flatpack.FlatpackDataFormat;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * allowShortLines and ignoreExtraColumns accept only padded and truncated lines, and do not hide the other parse
 * warnings; the data format applies them without a definition too; the mapping of fixed-length data is read with the
 * charset of the exchange; and the body reader is closed when the mapping is missing.
 */
class FlatpackParseWarningsTest extends CamelTestSupport {

    private static final String MAPPING = "flatpack:delim:INVENTORY-Delimited.pzmap.xml";
    private static final String HEADER = "\"ITEM_DESC\",\"IN_STOCK\",\"PRICE\",\"LAST_RECV_DT\"\n";
    // the second line has an odd number of text qualifiers, which FlatPack leaves out with a warning
    private static final String ODD_QUALIFIERS = HEADER
                                                 + "\"SOME VALVE\",\"2\",\"5.00\",\"20050101\"\n"
                                                 + "\"AN ENGINE,\"100\",\"1000.00\",\"20040601\"\n"
                                                 + "\"A BELT\",\"45\",\"300.00\",\"20030101\"\n";

    @TempDir
    Path tempDir;

    @Test
    void oddQualifiersFailWithoutOptions() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody(MAPPING, ODD_QUALIFIERS));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(1, fe.getErrors().size());
        assertEquals("Odd number of Qualifier characters", fe.getErrors().get(0).getErrorDesc());
    }

    @Test
    void oddQualifiersFailWithAllowShortLines() throws Exception {
        MockEndpoint rows = getMockEndpoint("mock:short");
        rows.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody(MAPPING + "?allowShortLines=true", ODD_QUALIFIERS));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(1, fe.getErrors().size());
        assertEquals("Odd number of Qualifier characters", fe.getErrors().get(0).getErrorDesc());
        rows.assertIsSatisfied();
    }

    @Test
    void oddQualifiersFailWithIgnoreExtraColumns() throws Exception {
        MockEndpoint rows = getMockEndpoint("mock:long");
        rows.expectedMessageCount(0);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody(MAPPING + "?ignoreExtraColumns=true", ODD_QUALIFIERS));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(1, fe.getErrors().size());
        rows.assertIsSatisfied();
    }

    @Test
    void paddedAndTruncatedLinesAreAccepted() throws Exception {
        MockEndpoint rows = getMockEndpoint("mock:both");
        rows.expectedMessageCount(3);

        template.sendBody(MAPPING + "?allowShortLines=true&ignoreExtraColumns=true", HEADER
                                                                                     + "\"SOME VALVE\",\"2\"\n"
                                                                                     + "\"AN ENGINE\",\"100\",\"1000.00\",\"20040601\",\"extra\"\n"
                                                                                     + "\"A BELT\",\"45\",\"300.00\",\"20030101\"\n");

        rows.assertIsSatisfied();
        Map<?, ?> padded = rows.getReceivedExchanges().get(0).getIn().getBody(Map.class);
        assertEquals("SOME VALVE", padded.get("ITEM_DESC"));
        assertEquals("", padded.get("PRICE"));
        Map<?, ?> truncated = rows.getReceivedExchanges().get(1).getIn().getBody(Map.class);
        assertEquals("AN ENGINE", truncated.get("ITEM_DESC"));
        assertEquals("20040601", truncated.get("LAST_RECV_DT"));
    }

    @Test
    void dataFormatWithoutDefinitionAllowsShortLines() {
        List<?> rows = template.requestBody("direct:unmarshal-short", "A,B,C\n1,2\n3,4,5\n", List.class);

        assertEquals(2, rows.size());
        assertEquals("", ((Map<?, ?>) rows.get(0)).get("C"));
        assertEquals("5", ((Map<?, ?>) rows.get(1)).get("C"));
    }

    @Test
    void dataFormatWithoutDefinitionIgnoresExtraColumns() {
        List<?> rows = template.requestBody("direct:unmarshal-long", "A,B\n1,2,3\n4,5\n", List.class);

        assertEquals(2, rows.size());
        assertEquals("2", ((Map<?, ?>) rows.get(0)).get("B"));
        assertEquals("5", ((Map<?, ?>) rows.get(1)).get("B"));
    }

    @Test
    void fixedMappingIsReadWithTheExchangeCharset() throws Exception {
        Path mapping = tempDir.resolve("latin1.pzmap.xml");
        Files.writeString(mapping, "<?xml version='1.0' encoding='ISO-8859-1'?>\n"
                                   + "<PZMAP>\n"
                                   + "  <COLUMN name=\"CAFÉ\" length=\"5\" />\n"
                                   + "  <COLUMN name=\"PRICE\" length=\"3\" />\n"
                                   + "</PZMAP>\n",
                StandardCharsets.ISO_8859_1);
        String uri = "flatpack:fixed:file:" + mapping.toAbsolutePath() + "?splitRows=false";
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).convertBodyTo(List.class).to("mock:fixed");
            }
        });
        MockEndpoint fixed = getMockEndpoint("mock:fixed");
        fixed.expectedMessageCount(1);

        template.sendBodyAndProperty(uri, "LATTE120\n", Exchange.CHARSET_NAME, "ISO-8859-1");

        fixed.assertIsSatisfied();
        List<?> rows = fixed.getReceivedExchanges().get(0).getIn().getBody(List.class);
        assertEquals(1, rows.size());
        assertEquals("LATTE", ((Map<?, ?>) rows.get(0)).get("CAFÉ"));
        assertEquals("120", ((Map<?, ?>) rows.get(0)).get("PRICE"));
    }

    @Test
    void bodyReaderIsClosedWhenTheDelimitedMappingIsMissing() {
        TrackingReader body = new TrackingReader(HEADER);

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("flatpack:delim:missing.pzmap.xml", body));

        assertInstanceOf(IOException.class, e.getCause());
        assertTrue(body.closed, "the body reader should be closed");
    }

    @Test
    void bodyReaderIsClosedWhenTheFixedMappingIsMissing() {
        TrackingReader body = new TrackingReader("LATTE120\n");

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("flatpack:fixed:missing.pzmap.xml", body));

        assertInstanceOf(IOException.class, e.getCause());
        assertTrue(body.closed, "the body reader should be closed");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from(MAPPING + "?allowShortLines=true").to("mock:short");
                from(MAPPING + "?ignoreExtraColumns=true").to("mock:long");
                from(MAPPING + "?allowShortLines=true&ignoreExtraColumns=true").to("mock:both");

                FlatpackDataFormat shortLines = new FlatpackDataFormat();
                shortLines.setAllowShortLines(true);
                from("direct:unmarshal-short").unmarshal(shortLines);

                FlatpackDataFormat extraColumns = new FlatpackDataFormat();
                extraColumns.setIgnoreExtraColumns(true);
                from("direct:unmarshal-long").unmarshal(extraColumns);
            }
        };
    }

    private static final class TrackingReader extends StringReader {
        private boolean closed;

        TrackingReader(String s) {
            super(s);
        }

        @Override
        public void close() {
            closed = true;
            super.close();
        }
    }
}
