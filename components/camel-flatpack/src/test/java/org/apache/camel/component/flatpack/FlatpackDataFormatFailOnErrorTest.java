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

import java.util.List;
import java.util.Map;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The failOnError option of the data format: unmarshal fails on a line that FlatPack leaves out, and by default the
 * line is left out of the result.
 */
class FlatpackDataFormatFailOnErrorTest extends CamelTestSupport {

    private static final String MAPPING = "INVENTORY-Delimited.pzmap.xml";
    private static final String HEADER = "\"ITEM_DESC\",\"IN_STOCK\",\"PRICE\",\"LAST_RECV_DT\"\n";
    // the third line has an odd number of text qualifiers, which FlatPack leaves out with a warning
    private static final String ODD_QUALIFIERS = HEADER
                                                 + "\"SOME VALVE\",\"2\",\"5.00\",\"20050101\"\n"
                                                 + "\"AN ENGINE,\"100\",\"1000.00\",\"20040601\"\n"
                                                 + "\"A BELT\",\"45\",\"300.00\",\"20030101\"\n";
    // the second line is short, the third line is long
    private static final String SHORT_AND_LONG = HEADER
                                                 + "\"SOME VALVE\",\"2\"\n"
                                                 + "\"A BELT\",\"45\",\"300.00\",\"20030101\",\"EXTRA\"\n";

    @Test
    void oddQualifiersFailWithFailOnError() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:fail", ODD_QUALIFIERS));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(1, fe.getErrors().size());
        assertEquals("Odd number of Qualifier characters", fe.getErrors().get(0).getErrorDesc());
        assertEquals(3, fe.getErrors().get(0).getLineNo());
        assertTrue(fe.getMessage().contains("Line:3"), fe.getMessage());
    }

    @Test
    void oddQualifiersAreLeftOutByDefault() {
        List<?> rows = template.requestBody("direct:default", ODD_QUALIFIERS, List.class);

        assertEquals(2, rows.size());
        assertEquals("SOME VALVE", ((Map<?, ?>) rows.get(0)).get("ITEM_DESC"));
        assertEquals("A BELT", ((Map<?, ?>) rows.get(1)).get("ITEM_DESC"));
    }

    @Test
    void oddQualifiersFailWithFailOnErrorAndAllowShortLines() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:fail-short-long", ODD_QUALIFIERS));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(1, fe.getErrors().size());
        assertEquals(3, fe.getErrors().get(0).getLineNo());
    }

    @Test
    void paddedAndTruncatedLinesAreNoErrors() {
        List<?> rows = template.requestBody("direct:fail-short-long", SHORT_AND_LONG, List.class);

        assertEquals(2, rows.size());
        assertEquals("SOME VALVE", ((Map<?, ?>) rows.get(0)).get("ITEM_DESC"));
        assertEquals("", ((Map<?, ?>) rows.get(0)).get("PRICE"));
        assertEquals("A BELT", ((Map<?, ?>) rows.get(1)).get("ITEM_DESC"));
    }

    @Test
    void shortLineFailsWithFailOnError() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:fail", SHORT_AND_LONG));

        FlatpackException fe = assertInstanceOf(FlatpackException.class, e.getCause());
        assertEquals(2, fe.getErrors().size());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // the data format of the model, so the option goes through the reifier
                from("direct:fail")
                        .unmarshal(dataFormat().flatpack().definition(MAPPING).failOnError(true).end());
                from("direct:default")
                        .unmarshal(dataFormat().flatpack().definition(MAPPING).end());
                from("direct:fail-short-long")
                        .unmarshal(dataFormat().flatpack().definition(MAPPING).failOnError(true)
                                .allowShortLines(true).ignoreExtraColumns(true).end());
            }
        };
    }
}
