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
package org.apache.camel.component.salesforce.transform;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.salesforce.api.dto.AbstractDTOBase;
import org.apache.camel.component.salesforce.api.utils.JsonUtils;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Transforms Salesforce response payloads to JSON strings. A Salesforce DTO body (such as an {@code SObject}, a
 * {@code GlobalObjects}, a {@code Limits}, an {@code Approvals}, a composite response, a {@code PlatformEvent} or a
 * Bulk API {@code JobInfo}) is serialized with the Salesforce Jackson {@link ObjectMapper}, as is a {@link JsonNode}
 * body, preserving its field names. A {@code List} or {@code Iterable} body is encoded as a JSON array and a
 * {@code Map} body as a JSON object (the streaming {@code subscribe} consumer delivers push topic records and change
 * events as a {@code Map}). A {@link String}, {@code byte[]} or {@link InputStream} body passes through unchanged, so
 * raw payloads are left as they are. Streamed query results ({@code streamQueryResult=true}) arrive as an
 * {@link java.util.Iterator} and are not converted.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "salesforce:application-json",
                     description = "Transforms Salesforce DTO payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = {
        Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.LIST, Carrier.MAP,
        Carrier.POJO },
                                     description = "A Salesforce DTO, a List or Iterable of DTOs or values, a Map,"
                                                   + " a String, a byte array or an InputStream"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class SalesforceJsonDataTypeTransformer extends Transformer {

    // Jackson's ObjectMapper is thread-safe, so no need to create a pool nor synchronize access to it
    private static final ObjectMapper OBJECT_MAPPER = JsonUtils.createObjectMapper();

    private static final String DTO_PACKAGE = "org.apache.camel.component.salesforce.api.dto";

    @Override
    public void transform(Message message, DataType fromType, DataType toType) throws Exception {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[] || body instanceof InputStream) {
            return;
        }

        // JsonNode and some DTOs (such as ApprovalResult) are Iterable, so they must be
        // checked first, otherwise their field names and other properties would be lost
        Object value = body;
        if (body instanceof JsonNode || body instanceof AbstractDTOBase || isSalesforceDto(body)
                || body instanceof List<?> || body instanceof Map<?, ?>) {
            // serialize as is
        } else if (body instanceof Iterable<?> iterable) {
            List<Object> list = new ArrayList<>();
            iterable.forEach(list::add);
            value = list;
        } else {
            return;
        }

        message.setBody(OBJECT_MAPPER.writeValueAsString(value));
        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    private static boolean isSalesforceDto(Object body) {
        // not every Salesforce DTO extends AbstractDTOBase, for example Limits, Approvals,
        // the composite responses, PlatformEvent and the Bulk API v1 types
        String packageName = body.getClass().getPackageName();
        return DTO_PACKAGE.equals(packageName) || packageName.startsWith(DTO_PACKAGE + ".");
    }
}
