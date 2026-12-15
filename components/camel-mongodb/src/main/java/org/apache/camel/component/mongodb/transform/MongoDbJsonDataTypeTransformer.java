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
package org.apache.camel.component.mongodb.transform;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import org.bson.BsonDocument;
import org.bson.Document;

/**
 * Transforms MongoDB response payloads to JSON strings in relaxed Extended JSON format. A {@link Document} body calls
 * {@link Document#toJson()}, a {@link BsonDocument} body calls {@link BsonDocument#toJson()}, and a {@code List} or
 * {@code Iterable} body is encoded as a JSON array using the bson codecs (documents and plain values such as those
 * returned by {@code findDistinct} are both supported). A {@link String} or {@code byte[]} body passes through
 * unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "mongodb:application-json",
                     description = "Transforms MongoDB Document payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "A Document, a BsonDocument, a List or Iterable of documents or values,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class MongoDbJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        if (body instanceof Document document) {
            message.setBody(document.toJson());
        } else if (body instanceof BsonDocument bsonDocument) {
            message.setBody(bsonDocument.toJson());
        } else if (body instanceof List<?> list) {
            message.setBody(listToJson(list));
        } else if (body instanceof Iterable<?> iterable) {
            List<Object> list = new ArrayList<>();
            iterable.forEach(list::add);
            message.setBody(listToJson(list));
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }

    // Wraps the list in a temporary Document so the bson codecs encode every element (documents and plain values alike)
    private static String listToJson(List<?> list) {
        String json = new Document("v", list).toJson();
        return json.substring(json.indexOf(':') + 1, json.length() - 1).trim();
    }
}
