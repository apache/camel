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
package org.apache.camel.component.flatpack.transform;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.sf.flatpack.DataSet;
import net.sf.flatpack.DefaultParserFactory;
import org.apache.camel.Exchange;
import org.apache.camel.component.flatpack.DataSetList;
import org.apache.camel.component.flatpack.DataSetRow;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class FlatpackJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "flatpack:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final FlatpackJsonDataTypeTransformer transformer = new FlatpackJsonDataTypeTransformer();

    @Test
    void shouldTransformDataSetRow() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        DataSet dataSet = parseDelimited("NAME,CITY\nCamel,Berlin\nKaraf,Paris\n");
        dataSet.next();
        DataSetRow row = new DataSetRow(dataSet);
        exchange.getMessage().setBody(row);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Camel", parsed.get("NAME"));
        Assertions.assertEquals("Berlin", parsed.get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDataSet() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        DataSet dataSet = parseDelimited("NAME,CITY\nCamel,Berlin\nKaraf,Paris\n");
        exchange.getMessage().setBody(dataSet);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray parsed = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("Camel", ((JsonObject) parsed.get(0)).get("NAME"));
        Assertions.assertEquals("Berlin", ((JsonObject) parsed.get(0)).get("CITY"));
        Assertions.assertEquals("Karaf", ((JsonObject) parsed.get(1)).get("NAME"));
        Assertions.assertEquals("Paris", ((JsonObject) parsed.get(1)).get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformDataSetList() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        DataSetList dataSetList = new DataSetList(parseDelimited("NAME,CITY\nCamel,Berlin\nKaraf,Paris\n"));
        exchange.getMessage().setBody(dataSetList);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray parsed = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("Camel", ((JsonObject) parsed.get(0)).get("NAME"));
        Assertions.assertEquals("Paris", ((JsonObject) parsed.get(1)).get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformRecord() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        DataSet dataSet = parseDelimited("NAME,CITY\nCamel,Berlin\n");
        dataSet.next();
        exchange.getMessage().setBody(dataSet.getRecord().get());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Camel", parsed.get("NAME"));
        Assertions.assertEquals("Berlin", parsed.get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformSingleRowDataSet() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        DataSet dataSet = parseDelimited("NAME,CITY\nCamel,Berlin\n");
        exchange.getMessage().setBody(dataSet);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray parsed = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(1, parsed.size());
        Assertions.assertEquals("Camel", ((JsonObject) parsed.get(0)).get("NAME"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfMaps() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        Map<String, Object> row1 = new LinkedHashMap<>();
        row1.put("NAME", "Camel");
        row1.put("CITY", "Berlin");
        Map<String, Object> row2 = new LinkedHashMap<>();
        row2.put("NAME", "Karaf");
        row2.put("CITY", "Paris");
        exchange.getMessage().setBody(List.of(row1, row2));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray parsed = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("Camel", ((JsonObject) parsed.get(0)).get("NAME"));
        Assertions.assertEquals("Paris", ((JsonObject) parsed.get(1)).get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformMap() throws DeserializationException {
        Exchange exchange = new DefaultExchange(camelContext);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("NAME", "Camel");
        map.put("CITY", "Berlin");
        exchange.getMessage().setBody(map);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject parsed = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Camel", parsed.get("NAME"));
        Assertions.assertEquals("Berlin", parsed.get("CITY"));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        Exchange exchange = new DefaultExchange(camelContext);
        String json = "{\"NAME\": \"Camel\"}";
        exchange.getMessage().setBody(json);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(json, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        Exchange exchange = new DefaultExchange(camelContext);
        byte[] bytes = "{\"NAME\": \"Camel\"}".getBytes(StandardCharsets.UTF_8);
        exchange.getMessage().setBody(bytes);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertSame(bytes, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(null);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertNull(exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldLookupDataType() {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
        Assertions.assertNotNull(transformer);
    }

    private static DataSet parseDelimited(String csv) {
        return DefaultParserFactory.getInstance()
                .newDelimitedParser(new StringReader(csv), ',', '"').parse();
    }
}
