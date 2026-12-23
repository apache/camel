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
import org.apache.camel.dataformat.bindy.annotation.CsvRecord;
import org.apache.camel.dataformat.bindy.annotation.DataField;
import org.apache.camel.dataformat.bindy.annotation.FixedLengthRecord;
import org.apache.camel.dataformat.bindy.annotation.Link;
import org.apache.camel.model.dataformat.BindyType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A model with an abstract class as the type of a {@link Link} field can be marshalled, as marshal reads the linked
 * object that the model has. Unmarshal needs to create the linked object, so it fails with a clear message.
 */
public class BindyLinkAbstractTypeTest extends CamelTestSupport {

    @Test
    public void testMarshalCsvWithAbstractLinkType() {
        CsvOrder order = new CsvOrder();
        order.name = "Camel";
        order.address = new CsvHomeAddress();
        order.address.city = "Amsterdam";

        String csv = template.requestBody("direct:marshal-csv", order, String.class);

        assertEquals("Camel,Amsterdam", csv.trim());
    }

    @Test
    public void testMarshalFixedLengthWithAbstractLinkType() {
        FixedOrder order = new FixedOrder();
        order.fieldA = "AAA";
        order.fieldC = "CCC";
        order.subRec = new FixedConcreteSubRec();
        order.subRec.fieldB = "BBB";

        String fixed = template.requestBody("direct:marshal-fixed", order, String.class);

        assertEquals("AAABBBCCC", fixed.trim());
    }

    @Test
    public void testUnmarshalCsvWithAbstractLinkTypeIsRejectedWithClearMessage() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:unmarshal-csv", "Camel,Amsterdam"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = cause.getMessage();
        assertTrue(message.contains("@Link field address"), message);
        assertTrue(message.contains(CsvAddress.class.getName()), message);
        assertTrue(message.contains("concrete class"), message);
    }

    @Test
    public void testUnmarshalFixedLengthWithAbstractLinkTypeIsRejectedWithClearMessage() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:unmarshal-fixed", "AAABBBCCC\r\n"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = cause.getMessage();
        assertTrue(message.contains("@Link field subRec"), message);
        assertTrue(message.contains(FixedSubRec.class.getName()), message);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:marshal-csv").marshal().bindy(BindyType.Csv, CsvOrder.class);
                from("direct:unmarshal-csv").unmarshal().bindy(BindyType.Csv, CsvOrder.class);
                from("direct:marshal-fixed").marshal().bindy(BindyType.Fixed, FixedOrder.class);
                from("direct:unmarshal-fixed").unmarshal().bindy(BindyType.Fixed, FixedOrder.class);
            }
        };
    }

    @CsvRecord(separator = ",")
    public static class CsvOrder {
        @DataField(pos = 1)
        String name;

        @Link
        CsvAddress address;
    }

    @Link
    public abstract static class CsvAddress {
        @DataField(pos = 2)
        String city;
    }

    public static class CsvHomeAddress extends CsvAddress {
    }

    @FixedLengthRecord
    public static class FixedOrder {
        @DataField(pos = 1, length = 3)
        String fieldA;

        @Link
        FixedSubRec subRec;

        @DataField(pos = 7, length = 3)
        String fieldC;
    }

    @Link
    @FixedLengthRecord
    public abstract static class FixedSubRec {
        @DataField(pos = 4, length = 3)
        String fieldB;
    }

    public static class FixedConcreteSubRec extends FixedSubRec {
    }
}
