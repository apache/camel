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

import net.sf.flatpack.DataSet;
import net.sf.flatpack.Record;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.flatpack.DataSetRow;
import org.apache.camel.component.flatpack.FlatpackConverter;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.MimeType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.util.json.Jsoner;

/**
 * Transforms Flatpack {@link DataSet} and {@link Record} payloads to JSON strings. A {@link DataSetRow} body (from
 * {@code splitRows=true}) is converted to a {@link java.util.Map} via {@link FlatpackConverter#toMap(Record)} and
 * serialized as a JSON object. A full {@link DataSet} body (from {@code splitRows=false}) is converted to a
 * {@link java.util.List} of maps via {@link FlatpackConverter#toList(DataSet)} and serialized as a JSON array. A
 * {@link String} or {@code byte[]} body passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "flatpack:application-json",
                     description = "Transforms Flatpack DataSet payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.LIST, Carrier.POJO },
                                     description = "A Flatpack DataSet, a DataSetRow, a Record,"
                                                   + " a String or a byte array"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json"))
public class FlatpackJsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        Object body = message.getBody();

        if (body == null || body instanceof String || body instanceof byte[]) {
            return;
        }

        if (body instanceof DataSetRow record) {
            message.setBody(Jsoner.serialize(FlatpackConverter.toMap(record)));
        } else if (body instanceof DataSet dataSet) {
            message.setBody(Jsoner.serialize(FlatpackConverter.toList(dataSet)));
        } else if (body instanceof Record record) {
            message.setBody(Jsoner.serialize(FlatpackConverter.toMap(record)));
        } else {
            return;
        }

        message.setHeader(Exchange.CONTENT_TYPE, MimeType.JSON.type());
    }
}
