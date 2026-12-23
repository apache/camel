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

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dataformat.bindy.model.csv.MyCsvRecordDuplicatePosition;
import org.apache.camel.dataformat.bindy.model.csv.MyCsvRecordLinkInterface;
import org.apache.camel.dataformat.bindy.model.csv.MyCsvRecordPositionGap;
import org.apache.camel.dataformat.bindy.model.csv.MyCsvRecordPrimitiveDefault;
import org.apache.camel.model.dataformat.BindyType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BindyCsvDataFieldPositionTest extends CamelTestSupport {

    @Test
    public void testDefaultValuesWithPositionGapAndShortLine() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:gap").unmarshal().bindy(BindyType.Csv, MyCsvRecordPositionGap.class).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // only the first field is in the line, so the default values of positions 2 and 4 are used
        template.sendBody("direct:gap", "Camel");

        mock.assertIsSatisfied();

        MyCsvRecordPositionGap rec = mock.getReceivedExchanges().get(0).getMessage().getBody(MyCsvRecordPositionGap.class);
        assertNotNull(rec);
        assertEquals("Camel", rec.getName());
        assertEquals("unknown", rec.getCity());
        assertEquals("NL", rec.getCountry());
    }

    @Test
    public void testDefaultValueOfLastPositionWithPositionGap() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:gap").unmarshal().bindy(BindyType.Csv, MyCsvRecordPositionGap.class).to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        // the line has the first two fields, so only the default value of position 4 is used
        template.sendBody("direct:gap", "Camel,Amsterdam");

        mock.assertIsSatisfied();

        MyCsvRecordPositionGap rec = mock.getReceivedExchanges().get(0).getMessage().getBody(MyCsvRecordPositionGap.class);
        assertNotNull(rec);
        assertEquals("Camel", rec.getName());
        assertEquals("Amsterdam", rec.getCity());
        assertEquals("NL", rec.getCountry());
    }

    @Test
    public void testDuplicatePositionIsRejected() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:duplicate").unmarshal().bindy(BindyType.Csv, MyCsvRecordDuplicatePosition.class)
                        .to("mock:result");
            }
        });

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:duplicate", "Camel,Amsterdam"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = cause.getMessage();
        assertTrue(message.contains("pos = 2"), message);
        assertTrue(message.contains(MyCsvRecordDuplicatePosition.class.getName()), message);
        assertTrue(message.contains("city"), message);
        assertTrue(message.contains("country"), message);
    }

    @Test
    public void testMoreValuesThanModelIsRejectedWithClearMessage() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:gap").unmarshal().bindy(BindyType.Csv, MyCsvRecordPositionGap.class).to("mock:result");
            }
        });

        // positions 1, 2 and 4 only: the third value has no @DataField
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:gap", "Camel,Amsterdam,extra,NL"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = cause.getMessage();
        assertTrue(message.contains("position 3 (extra)"), message);
        assertTrue(message.contains("no @DataField"), message);
        assertTrue(message.contains("skipField = true"), message);
    }

    @Test
    public void testUnmarshalWithLinkToInterfaceIsRejectedWithClearMessage() throws Exception {
        // the route starts, as a marshal-only route can use such a model; unmarshal needs to create the linked object
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:link").unmarshal().bindy(BindyType.Csv, MyCsvRecordLinkInterface.class)
                        .to("mock:result");
            }
        });

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:link", "Camel"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = cause.getMessage();
        assertTrue(message.contains("@Link field linked"), message);
        assertTrue(message.contains(MyCsvRecordLinkInterface.Linked.class.getName()), message);
        assertTrue(message.contains("concrete class"), message);
    }

    @Test
    public void testDefaultValueOfPrimitiveFieldOnShortLine() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:primitive").unmarshal().bindy(BindyType.Csv, MyCsvRecordPrimitiveDefault.class)
                        .to("mock:result");
            }
        });

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(2);

        // the line ends before the quantity, so it gets its default value, as a field that is not primitive does
        template.sendBody("direct:primitive", "Camel");
        // a value in the line is kept
        template.sendBody("direct:primitive", "Camel,7");

        mock.assertIsSatisfied();

        MyCsvRecordPrimitiveDefault shortLine
                = mock.getReceivedExchanges().get(0).getMessage().getBody(MyCsvRecordPrimitiveDefault.class);
        assertEquals("Camel", shortLine.getName());
        assertEquals(5, shortLine.getQuantity());
        MyCsvRecordPrimitiveDefault fullLine
                = mock.getReceivedExchanges().get(1).getMessage().getBody(MyCsvRecordPrimitiveDefault.class);
        assertEquals(7, fullLine.getQuantity());
    }
}
