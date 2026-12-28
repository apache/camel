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

package org.apache.camel.component.aws2.ddb.transform;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.component.aws2.ddb.Ddb2Constants;
import org.apache.camel.component.aws2.ddb.Ddb2Operations;
import org.apache.camel.component.jackson3.transform.Json;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.services.dynamodb.model.AttributeAction;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.AttributeValueUpdate;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;

public class Ddb2JsonDataTypeTransformerTest {

    public static final String AWS_2_DDB_APPLICATION_JSON_TRANSFORMER = "aws2-ddb:application-json";
    private DefaultCamelContext camelContext;

    private final Ddb2JsonDataTypeTransformer transformer = new Ddb2JsonDataTypeTransformer();

    private final String keyJson = "{" +
                                   "\"name\": \"Rajesh Koothrappali\"" +
                                   "}";

    private final String itemJson = "{" +
                                    "\"name\": \"Rajesh Koothrappali\"," +
                                    "\"age\": 29," +
                                    "\"super-heroes\": [\"batman\", \"spiderman\", \"wonderwoman\"]," +
                                    "\"issues\": [5, 3, 9, 1]," +
                                    "\"girlfriend\": null," +
                                    "\"doctorate\": true" +
                                    "}";

    @BeforeEach
    void setup() {
        this.camelContext = new DefaultCamelContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapPutItemHeaders() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree(itemJson));
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertTrue(exchange.getMessage().hasHeaders());
        Assertions.assertEquals(Ddb2Operations.PutItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertEquals(ReturnValue.ALL_OLD.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        assertAttributeValueMap(exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapUpdateItemHeaders() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage()
                .setBody(Json.mapper().readTree("{\"key\": " + keyJson + ", \"item\": " + itemJson + "}"));
        exchange.setProperty("operation", Ddb2Operations.UpdateItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertTrue(exchange.getMessage().hasHeaders());
        Assertions.assertEquals(Ddb2Operations.UpdateItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertEquals(ReturnValue.ALL_NEW.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        Map<String, AttributeValue> attributeValueMap = exchange.getMessage().getHeader(Ddb2Constants.KEY, Map.class);
        Assertions.assertEquals(1L, attributeValueMap.size());
        Assertions.assertEquals(AttributeValue.builder().s("Rajesh Koothrappali").build(), attributeValueMap.get("name"));

        assertAttributeValueUpdateMap(exchange.getMessage().getHeader(Ddb2Constants.UPDATE_VALUES, Map.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapDeleteItemHeaders() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"key\": " + keyJson + "}"));
        exchange.setProperty("operation", Ddb2Operations.DeleteItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertTrue(exchange.getMessage().hasHeaders());
        Assertions.assertEquals(Ddb2Operations.DeleteItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertEquals(ReturnValue.ALL_OLD.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        Map<String, AttributeValue> attributeValueMap = exchange.getMessage().getHeader(Ddb2Constants.KEY, Map.class);
        Assertions.assertEquals(1L, attributeValueMap.size());
        Assertions.assertEquals(AttributeValue.builder().s("Rajesh Koothrappali").build(), attributeValueMap.get("name"));
    }

    @Test
    void shouldKeepExplicitReturnValuesOnPutItem() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree(itemJson));
        exchange.getMessage().setHeader(Ddb2Constants.RETURN_VALUES, ReturnValue.NONE.toString());
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertEquals(ReturnValue.NONE.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));
    }

    @Test
    void shouldKeepExplicitReturnValuesOnUpdateItem() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage()
                .setBody(Json.mapper().readTree("{\"key\": " + keyJson + ", \"item\": " + itemJson + "}"));
        exchange.getMessage().setHeader(Ddb2Constants.OPERATION, Ddb2Operations.UpdateItem);
        exchange.getMessage().setHeader(Ddb2Constants.RETURN_VALUES, ReturnValue.UPDATED_OLD.toString());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertEquals(ReturnValue.UPDATED_OLD.toString(),
                exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));
    }

    @Test
    void shouldKeepExplicitReturnValuesOnDeleteItem() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"key\": " + keyJson + "}"));
        exchange.getMessage().setHeader(Ddb2Constants.RETURN_VALUES, ReturnValue.NONE.toString());
        exchange.setProperty("operation", Ddb2Operations.DeleteItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertEquals(ReturnValue.NONE.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapNestedObjects() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"user\":" + itemJson + "}"));
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertTrue(exchange.getMessage().hasHeaders());
        Assertions.assertEquals(Ddb2Operations.PutItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertEquals(ReturnValue.ALL_OLD.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        Map<String, AttributeValue> attributeValueMap = exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class);
        Assertions.assertEquals(1L, attributeValueMap.size());

        Assertions.assertEquals("AttributeValue(M={name=AttributeValue(S=Rajesh Koothrappali), " +
                                "age=AttributeValue(N=29), " +
                                "super-heroes=AttributeValue(SS=[batman, spiderman, wonderwoman]), " +
                                "issues=AttributeValue(NS=[5, 3, 9, 1]), " +
                                "girlfriend=AttributeValue(NUL=true), " +
                                "doctorate=AttributeValue(BOOL=true)})",
                attributeValueMap.get("user").toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapEmptyJson() {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody("{}");
        exchange.getMessage().setHeader(Ddb2Constants.OPERATION, Ddb2Operations.PutItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertTrue(exchange.getMessage().hasHeaders());
        Assertions.assertEquals(Ddb2Operations.PutItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertEquals(ReturnValue.ALL_OLD.toString(), exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        Map<String, AttributeValue> attributeValueMap = exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class);
        Assertions.assertEquals(0L, attributeValueMap.size());
    }

    @Test
    void shouldFailForWrongBodyType() {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody("Hello");

        Assertions.assertThrows(CamelExecutionException.class, () -> transformer.transform(exchange.getMessage(), DataType.ANY,
                new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
    }

    @Test
    void shouldFailForUnsupportedOperation() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{}"));
        exchange.setProperty("operation", Ddb2Operations.BatchGetItems.name());

        Assertions.assertThrows(UnsupportedOperationException.class, () -> transformer.transform(exchange.getMessage(),
                DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldLeaveOperationToEndpointWhenRouteNamesNone() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree(itemJson));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        // no operation header, so the operation option of the endpoint applies
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        // the default of the return values differs per operation, so it is left to the operation
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        assertAttributeValueMap(exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class));
        assertAttributeValueMap(exchange.getMessage().getHeader(Ddb2Constants.KEY, Map.class));
        assertAttributeValueUpdateMap(exchange.getMessage().getHeader(Ddb2Constants.UPDATE_VALUES, Map.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldLeaveOperationToEndpointWithKeyAndItem() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage()
                .setBody(Json.mapper().readTree("{\"key\": " + keyJson + ", \"item\": " + itemJson + "}"));

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.RETURN_VALUES));

        Map<String, AttributeValue> keyMap = exchange.getMessage().getHeader(Ddb2Constants.KEY, Map.class);
        Assertions.assertEquals(1L, keyMap.size());
        Assertions.assertEquals(AttributeValue.builder().s("Rajesh Koothrappali").build(), keyMap.get("name"));
        assertAttributeValueMap(exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class));
        assertAttributeValueUpdateMap(exchange.getMessage().getHeader(Ddb2Constants.UPDATE_VALUES, Map.class));
    }

    @Test
    void shouldFailForBodyOperationThatDiffersFromTheRoute() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"operation\": \"DeleteItem\", \"key\": " + keyJson + "}"));
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());

        IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> transformer.transform(exchange.getMessage(), DataType.ANY,
                        new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
        Assertions.assertEquals("The JSON body names the operation DeleteItem, but the route names PutItem: set the operation"
                                + " with the CamelAwsDdbOperation header or the operation exchange property",
                e.getMessage());
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.ITEM));
    }

    @Test
    void shouldFailForBodyOperationWhenRouteNamesNone() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"operation\": \"DeleteItem\", \"key\": " + keyJson + "}"));

        IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> transformer.transform(exchange.getMessage(), DataType.ANY,
                        new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
        Assertions.assertEquals("The JSON body names the operation DeleteItem: set the operation with the CamelAwsDdbOperation"
                                + " header or the operation exchange property, the transformer no longer takes it from the body",
                e.getMessage());
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Assertions.assertNull(exchange.getMessage().getHeader(Ddb2Constants.KEY));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldAcceptBodyOperationThatMatchesTheRoute() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage().setBody(Json.mapper().readTree("{\"operation\": \"DeleteItem\", \"key\": " + keyJson + "}"));
        exchange.getMessage().setHeader(Ddb2Constants.OPERATION, Ddb2Operations.DeleteItem);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Assertions.assertEquals(Ddb2Operations.DeleteItem, exchange.getMessage().getHeader(Ddb2Constants.OPERATION));
        Map<String, AttributeValue> keyMap = exchange.getMessage().getHeader(Ddb2Constants.KEY, Map.class);
        Assertions.assertEquals(1L, keyMap.size());
        Assertions.assertEquals(AttributeValue.builder().s("Rajesh Koothrappali").build(), keyMap.get("name"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldNotStoreBodyOperationAsAttribute() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);

        exchange.getMessage()
                .setBody(Json.mapper().readTree("{\"operation\": \"PutItem\", \"name\": \"Rajesh Koothrappali\"}"));
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Map<String, AttributeValue> itemMap = exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class);
        Assertions.assertEquals(Map.of("name", AttributeValue.builder().s("Rajesh Koothrappali").build()), itemMap);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theBodyTypesSayTheBody(@TempDir File dir) throws Exception {
        // CAMEL-25928: a JSON object in the bodies transformerIn says, and the same body after, as transformerOut says
        BodyTypes bodyTypes = Ddb2JsonDataTypeTransformer.class.getAnnotation(BodyTypes.class);
        Assertions.assertEquals(List.of(Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO),
                List.of(bodyTypes.transformerIn().value()));
        Assertions.assertEquals("json", bodyTypes.transformerIn().format());
        Assertions.assertEquals(Carrier.UNCHANGED, bodyTypes.transformerOut().value()[0]);
        File file = new File(dir, "item.json");
        Files.writeString(file.toPath(), itemJson);
        // a Jackson node of either line is its JSON
        for (Object body : List.of(itemJson, itemJson.getBytes(StandardCharsets.UTF_8),
                new ByteArrayInputStream(itemJson.getBytes(StandardCharsets.UTF_8)), file, Json.mapper().readTree(itemJson),
                new ObjectMapper().readTree(itemJson))) {
            Exchange exchange = new DefaultExchange(camelContext);
            exchange.getMessage().setBody(body);
            transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));
            Assertions.assertSame(body, exchange.getMessage().getBody(), body.getClass().getName());
            assertAttributeValueMap(exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class));
        }
        // a Map is no JsonNode and is not read as JSON
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(Map.of("name", "Rajesh Koothrappali"));
        Assertions.assertThrows(CamelExecutionException.class, () -> transformer.transform(exchange.getMessage(), DataType.ANY,
                new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
    }

    @Test
    public void shouldLookupDataType() {
        Transformer transformer = camelContext.getTransformerRegistry()
                .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER)));
        Assertions.assertNotNull(transformer);
    }

    @Test
    void shouldMapArraysAccordingToElementTypes() throws Exception {
        String json = """
                {
                  "strings": ["a", "b"],
                  "numbers": [1, 2],
                  "objects": [{"a": 1}, {"b": 2}],
                  "booleans": [true, false, true],
                  "mixed": ["a", 1, true],
                  "nestedArrays": [[1, 2], ["x", "y"]],
                  "duplicateNumbers": [1, 2, 1],
                  "duplicateStrings": ["a", "b", "a"],
                  "emptyList": [],
                  "arrayWithNull": ["a", null]
                }
                """;

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(json);
        exchange.setProperty("operation", Ddb2Operations.PutItem.name());

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(AWS_2_DDB_APPLICATION_JSON_TRANSFORMER));

        Map<String, AttributeValue> item = exchange.getMessage().getHeader(Ddb2Constants.ITEM, Map.class);
        Assertions.assertNotNull(item);

        Assertions.assertEquals(
                AttributeValue.builder().ss("a", "b").build(),
                item.get("strings"));

        Assertions.assertEquals(
                AttributeValue.builder().ns("1", "2").build(),
                item.get("numbers"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().m(Map.of("a", AttributeValue.builder().n("1").build())).build(),
                        AttributeValue.builder().m(Map.of("b", AttributeValue.builder().n("2").build())).build()).build(),
                item.get("objects"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().bool(true).build(),
                        AttributeValue.builder().bool(false).build(),
                        AttributeValue.builder().bool(true).build()).build(),
                item.get("booleans"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().s("a").build(),
                        AttributeValue.builder().n("1").build(),
                        AttributeValue.builder().bool(true).build()).build(),
                item.get("mixed"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().ns("1", "2").build(),
                        AttributeValue.builder().ss("x", "y").build()).build(),
                item.get("nestedArrays"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().n("1").build(),
                        AttributeValue.builder().n("2").build(),
                        AttributeValue.builder().n("1").build()).build(),
                item.get("duplicateNumbers"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().s("a").build(),
                        AttributeValue.builder().s("b").build(),
                        AttributeValue.builder().s("a").build()).build(),
                item.get("duplicateStrings"));

        Assertions.assertEquals(AttributeValue.builder().l(List.of()).build(), item.get("emptyList"));

        Assertions.assertEquals(
                AttributeValue.builder().l(
                        AttributeValue.builder().s("a").build(),
                        AttributeValue.builder().nul(true).build()).build(),
                item.get("arrayWithNull"));
    }

    private void assertAttributeValueMap(Map<String, AttributeValue> attributeValueMap) {
        Assertions.assertEquals(6L, attributeValueMap.size());
        Assertions.assertEquals(AttributeValue.builder().s("Rajesh Koothrappali").build(), attributeValueMap.get("name"));
        Assertions.assertEquals(AttributeValue.builder().n("29").build(), attributeValueMap.get("age"));
        Assertions.assertEquals(AttributeValue.builder().ss("batman", "spiderman", "wonderwoman").build(),
                attributeValueMap.get("super-heroes"));
        Assertions.assertEquals(AttributeValue.builder().ns("5", "3", "9", "1").build(), attributeValueMap.get("issues"));
        Assertions.assertEquals(AttributeValue.builder().nul(true).build(), attributeValueMap.get("girlfriend"));
        Assertions.assertEquals(AttributeValue.builder().bool(true).build(), attributeValueMap.get("doctorate"));
    }

    private void assertAttributeValueUpdateMap(Map<String, AttributeValueUpdate> attributeValueMap) {
        Assertions.assertEquals(6L, attributeValueMap.size());
        Assertions.assertEquals(AttributeValueUpdate.builder().value(AttributeValue.builder().s("Rajesh Koothrappali").build())
                .action(AttributeAction.PUT).build(), attributeValueMap.get("name"));
        Assertions.assertEquals(AttributeValueUpdate.builder().value(AttributeValue.builder().n("29").build())
                .action(AttributeAction.PUT).build(), attributeValueMap.get("age"));
        Assertions.assertEquals(
                AttributeValueUpdate.builder().value(AttributeValue.builder().ss("batman", "spiderman", "wonderwoman").build())
                        .action(AttributeAction.PUT).build(),
                attributeValueMap.get("super-heroes"));
        Assertions.assertEquals(AttributeValueUpdate.builder().value(AttributeValue.builder().ns("5", "3", "9", "1").build())
                .action(AttributeAction.PUT).build(), attributeValueMap.get("issues"));
        Assertions.assertEquals(AttributeValueUpdate.builder().value(AttributeValue.builder().nul(true).build())
                .action(AttributeAction.PUT).build(), attributeValueMap.get("girlfriend"));
        Assertions.assertEquals(AttributeValueUpdate.builder().value(AttributeValue.builder().bool(true).build())
                .action(AttributeAction.PUT).build(), attributeValueMap.get("doctorate"));
    }
}
