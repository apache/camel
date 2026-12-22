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

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.aws2.ddb.Ddb2Constants;
import org.apache.camel.component.aws2.ddb.Ddb2Operations;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import software.amazon.awssdk.services.dynamodb.model.AttributeAction;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.AttributeValueUpdate;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;

/**
 * Maps Json body to DynamoDB attribute value map and sets the attribute map as Camel DynamoDB header entries.
 *
 * Json property names map to attribute keys and Json property values map to attribute values.
 *
 * During mapping the Json property types resolve to the respective attribute types
 * ({@code String, StringSet, Boolean, Number, NumberSet, List, Map, Null}). Unique string arrays map to
 * {@code StringSet} ({@code SS}) and unique number arrays map to {@code NumberSet} ({@code NS}); empty arrays, arrays
 * with duplicates, or other arrays (objects, booleans, mixed values, nested arrays, or {@code null} elements) map to
 * {@code List} ({@code L}) by transforming elements recursively.
 *
 * The input type supports the operations: PutItem, UpdateItem, DeleteItem
 *
 * The operation comes from the route: the {@code CamelAwsDdbOperation} header, else the exchange property
 * {@code operation}. The transformer then sets the operation header and the headers of that operation. When the route
 * names no operation, the transformer does not set the operation header, so the operation option of the endpoint
 * applies, and it sets the item, key and update values headers that PutItem, UpdateItem and DeleteItem need.
 *
 * For PutItem operation the Json body defines all item attributes.
 *
 * For DeleteItem operation the Json body defines only the primary key attributes that identify the item to delete.
 *
 * For UpdateItem operation the Json body defines both key attributes to identify the item to be updated and all item
 * attributes that get updated on the item.
 *
 * The given Json body can use "key" and "item" as top level properties that will be mapped to respective attribute
 * value maps:
 *
 * <pre>
 * {@code
 * {
 *   "key": {},
 *   "item": {}
 * }
 * }
 * </pre>
 *
 * A top level "operation" property of the Json body does not choose the operation: the transformer fails unless the
 * route names that same operation.
 *
 * The transformer will extract the objects and set respective attribute value maps as header entries. This is a
 * comfortable way to define different key and item attribute value maps e.g. on UpdateItem operation.
 *
 * In case key and item attribute value maps are identical you can omit the special top level properties completely. The
 * transformer will map the whole Json body as is then and use it as source for the attribute value map.
 */
@DataTypeTransformer(name = "aws2-ddb:application-json",
                     description = "Prepares the message to perform a DynamoDB operation with the aws2-ddb component")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                     format = "json",
                                     description = "A JSON object, or a Jackson JsonNode; the body is not read when the item or key header"
                                                   + " is set already"),
           transformerOut = @BodyType(value = Carrier.UNCHANGED,
                                      description = "Sets the item, key, update values and operation headers of the aws2-ddb producer"))
public class Ddb2JsonDataTypeTransformer extends Transformer {

    private static final String JACKSON2_NODE_PACKAGE = "com.fasterxml.jackson.databind.";
    private static final String JACKSON3_NODE_PACKAGE = "tools.jackson.databind.";

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        if (message.getHeaders().containsKey(Ddb2Constants.ITEM) ||
                message.getHeaders().containsKey(Ddb2Constants.KEY)) {
            return;
        }

        Map<String, Object> jsonBody = getBodyAsMap(message);

        String operation = null;
        if (message.getExchange().hasProperties()
                && ObjectHelper.isNotEmpty(message.getExchange().getProperty("operation", String.class))) {
            operation = message.getExchange().getProperty("operation", String.class);
        }

        if (message.getHeaders().containsKey(Ddb2Constants.OPERATION)) {
            operation = message.getHeader(Ddb2Constants.OPERATION, Ddb2Operations.class).name();
        }

        Object bodyOperation = jsonBody.get("operation");
        if (bodyOperation != null) {
            checkBodyOperation(bodyOperation.toString(), operation);
            // the operation field is no attribute of the item or key
            jsonBody = new LinkedHashMap<>(jsonBody);
            jsonBody.remove("operation");
        }

        Map<String, Object> keyProps = jsonBody.get("key") != null ? asObject(message, jsonBody.get("key")) : jsonBody;
        Map<String, Object> itemProps = jsonBody.get("item") != null ? asObject(message, jsonBody.get("item")) : keyProps;

        final Map<String, AttributeValue> keyMap = getAttributeValueMap(keyProps);

        if (operation == null) {
            // the operation of the endpoint applies: set the headers that PutItem, UpdateItem and DeleteItem need,
            // but not the return values, as their default differs per operation
            message.setHeader(Ddb2Constants.ITEM, getAttributeValueMap(itemProps));
            message.setHeader(Ddb2Constants.KEY, keyMap);
            message.setHeader(Ddb2Constants.UPDATE_VALUES, getAttributeValueUpdateMap(itemProps));
            return;
        }

        switch (Ddb2Operations.valueOf(operation)) {
            case PutItem:
                message.setHeader(Ddb2Constants.OPERATION, Ddb2Operations.PutItem);
                message.setHeader(Ddb2Constants.ITEM, getAttributeValueMap(itemProps));
                setHeaderIfNotPresent(Ddb2Constants.RETURN_VALUES, ReturnValue.ALL_OLD.toString(), message);
                break;
            case UpdateItem:
                message.setHeader(Ddb2Constants.OPERATION, Ddb2Operations.UpdateItem);
                message.setHeader(Ddb2Constants.KEY, keyMap);
                message.setHeader(Ddb2Constants.UPDATE_VALUES, getAttributeValueUpdateMap(itemProps));
                setHeaderIfNotPresent(Ddb2Constants.RETURN_VALUES, ReturnValue.ALL_NEW.toString(), message);
                break;
            case DeleteItem:
                message.setHeader(Ddb2Constants.OPERATION, Ddb2Operations.DeleteItem);
                message.setHeader(Ddb2Constants.KEY, keyMap);
                setHeaderIfNotPresent(Ddb2Constants.RETURN_VALUES, ReturnValue.ALL_OLD.toString(), message);
                break;
            default:
                throw new UnsupportedOperationException(String.format("Unsupported operation '%s'", operation));
        }
    }

    private static void checkBodyOperation(String bodyOperation, String operation) {
        if (operation == null) {
            throw new IllegalArgumentException(
                    String.format("The JSON body names the operation %s: set the operation with the %s header or the operation"
                                  + " exchange property, the transformer no longer takes it from the body",
                            bodyOperation, Ddb2Constants.OPERATION));
        }
        if (!operation.equals(bodyOperation)) {
            throw new IllegalArgumentException(
                    String.format("The JSON body names the operation %s, but the route names %s: set the operation with the %s"
                                  + " header or the operation exchange property",
                            bodyOperation, operation, Ddb2Constants.OPERATION));
        }
    }

    /**
     * The body as a JSON object: a Jackson node of either line is its JSON text, any other body is read as text.
     */
    private Map<String, Object> getBodyAsMap(Message message) {
        try {
            Object body = message.getBody();
            String json = isJacksonNode(body) ? body.toString() : message.getMandatoryBody(String.class);
            return asObject(message, normalize(Jsoner.deserialize(json)));
        } catch (Exception e) {
            throw new CamelExecutionException("Failed to get mandatory Json node from message body", message.getExchange(), e);
        }
    }

    private static boolean isJacksonNode(Object body) {
        if (body == null) {
            return false;
        }
        String className = body.getClass().getName();
        return className.startsWith(JACKSON3_NODE_PACKAGE) || className.startsWith(JACKSON2_NODE_PACKAGE);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Message message, Object json) {
        if (json instanceof Map) {
            return (Map<String, Object>) json;
        }
        throw new CamelExecutionException(
                "Failed to get mandatory Json node from message body", message.getExchange(),
                new InvalidPayloadException(message.getExchange(), JsonObject.class));
    }

    /**
     * Gives the numbers of a parsed JSON value the types Jackson gives them: an integral literal is an Integer, Long or
     * BigInteger, any other number a Double.
     */
    @SuppressWarnings("unchecked")
    private static Object normalize(Object value) {
        if (value instanceof BigDecimal number) {
            return toJavaNumber(number);
        }
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<String, Object> entry : ((Map<String, Object>) map).entrySet()) {
                entry.setValue(normalize(entry.getValue()));
            }
        } else if (value instanceof List<?> list) {
            for (ListIterator<Object> it = ((List<Object>) list).listIterator(); it.hasNext();) {
                it.set(normalize(it.next()));
            }
        }
        return value;
    }

    private static Number toJavaNumber(BigDecimal number) {
        if (number.scale() != 0) {
            return number.doubleValue();
        }
        try {
            return number.intValueExact();
        } catch (ArithmeticException e) {
            // too large for an int
        }
        try {
            return number.longValueExact();
        } catch (ArithmeticException e) {
            return number.toBigInteger();
        }
    }

    private void setHeaderIfNotPresent(String headerName, Object value, Message message) {
        if (message.getHeader(headerName) == null) {
            message.setHeader(headerName, value);
        }
    }

    private Map<String, AttributeValue> getAttributeValueMap(Map<String, Object> body) {
        final Map<String, AttributeValue> attributeValueMap = new LinkedHashMap<>();

        for (Map.Entry<String, Object> attribute : body.entrySet()) {
            attributeValueMap.put(attribute.getKey(), getAttributeValue(attribute.getValue()));
        }

        return attributeValueMap;
    }

    private Map<String, AttributeValueUpdate> getAttributeValueUpdateMap(Map<String, Object> body) {
        final Map<String, AttributeValueUpdate> attributeValueMap = new LinkedHashMap<>();

        for (Map.Entry<String, Object> attribute : body.entrySet()) {
            attributeValueMap.put(attribute.getKey(), getAttributeValueUpdate(attribute.getValue()));
        }

        return attributeValueMap;
    }

    private static AttributeValue getAttributeValue(Object value) {
        if (value == null) {
            return AttributeValue.builder().nul(true).build();
        }

        if (value instanceof String) {
            return AttributeValue.builder().s(value.toString()).build();
        }

        if (value instanceof Number) {
            return AttributeValue.builder().n(value.toString()).build();
        }

        if (value instanceof Boolean booleanValue) {
            return AttributeValue.builder().bool(booleanValue).build();
        }

        if (value instanceof String[] stringArray) {
            return AttributeValue.builder().ss(stringArray).build();
        }

        if (value instanceof int[] intArray) {
            return AttributeValue.builder().ns(Stream.of(intArray).map(Object::toString).collect(Collectors.toList()))
                    .build();
        }

        if (value instanceof List<?> values) {
            if (values.isEmpty()) {
                return AttributeValue.builder().l(List.of()).build();
            }

            if (values.stream().allMatch(String.class::isInstance)) {
                List<String> strings = values.stream()
                        .map(String.class::cast)
                        .toList();
                if (new LinkedHashSet<>(strings).size() == strings.size()) {
                    return AttributeValue.builder().ss(strings).build();
                }
            } else if (values.stream().allMatch(Number.class::isInstance)) {
                List<String> numbers = values.stream()
                        .map(Object::toString)
                        .toList();
                if (new LinkedHashSet<>(numbers).size() == numbers.size()) {
                    return AttributeValue.builder().ns(numbers).build();
                }
            }

            List<AttributeValue> list = values.stream()
                    .map(Ddb2JsonDataTypeTransformer::getAttributeValue)
                    .toList();
            return AttributeValue.builder().l(list).build();
        }

        if (value instanceof Map) {
            Map<String, AttributeValue> nestedAttributes = new LinkedHashMap<>();

            for (Map.Entry<?, ?> nested : ((Map<?, ?>) value).entrySet()) {
                nestedAttributes.put(nested.getKey().toString(), getAttributeValue(nested.getValue()));
            }

            return AttributeValue.builder().m(nestedAttributes).build();
        }

        return AttributeValue.builder().s(value.toString()).build();
    }

    private static AttributeValueUpdate getAttributeValueUpdate(Object value) {
        return AttributeValueUpdate.builder()
                .action(AttributeAction.PUT)
                .value(getAttributeValue(value)).build();
    }
}
