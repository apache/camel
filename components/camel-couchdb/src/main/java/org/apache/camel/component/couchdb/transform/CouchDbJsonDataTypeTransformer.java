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
package org.apache.camel.component.couchdb.transform;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.ibm.cloud.cloudant.v1.model.Document;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;

/**
 * Transforms CouchDB response payloads to JSON strings. A {@link com.google.gson.JsonObject} or
 * {@link com.google.gson.JsonArray} body calls {@link JsonElement#toString()}, which produces valid JSON. A Cloudant
 * {@link Document} body (returned by the producer's GET method) is parsed into a {@link JsonElement} and serialised as
 * compact JSON. A {@link String} or {@code byte[]} body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "couchdb:application-json",
                     description = "Transforms CouchDB Gson payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.POJO },
                                     description = "A Gson JsonObject, a Gson JsonArray, a Cloudant Document,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class CouchDbJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        if (body instanceof JsonElement jsonElement) {
            message.setBody(jsonElement.toString());
        } else if (body instanceof Document document) {
            message.setBody(JsonParser.parseString(document.toString()).toString());
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }
}
