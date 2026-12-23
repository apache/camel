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
package org.apache.camel.component.aws2.s3.transform;

import org.apache.camel.Message;
import org.apache.camel.component.aws.common.AwsJsonUtil;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeTransformer;
import org.apache.camel.spi.Transformer;

/**
 * Transforms AWS S3 response payloads to JSON strings. An AWS SDK v2 response or model object (such as
 * {@code ListObjectsResponse}, {@code CopyObjectResponse} or an {@code S3Object}), or a {@code List} of them (such as
 * the {@code List<S3Object>} body of {@code listObjects}), is written as JSON with the AWS member names of its fields
 * (such as {@code Contents} and {@code IsTruncated}). A {@code String}, {@code byte[]} or {@code InputStream} body
 * (such as the {@code getObject} response) passes through unchanged.
 *
 * @since 4.25
 */
@DataTypeTransformer(name = "aws2-s3:application-json",
                     description = "Transforms AWS S3 response payloads to JSON")
@BodyTypes(transformerIn = @BodyType(value = {
        Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.LIST,
        Carrier.POJO },
                                     description = "An AWS SDK v2 response or model object, or a List of them,"
                                                   + " a String, a byte array or a stream"),
           transformerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                      description = "JSON as a String, with the Content-Type application/json."
                                                    + " A String, byte array or stream body passes through unchanged"))
public class AWS2S3JsonDataTypeTransformer extends Transformer {

    @Override
    public void transform(Message message, DataType fromType, DataType toType) {
        AwsJsonUtil.transform(message);
    }
}
