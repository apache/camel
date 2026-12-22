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
package org.apache.camel.component.aws2.timestream;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.camel.BindToRegistry;
import org.apache.camel.component.aws2.timestream.query.AmazonTimestreamQueryClientMock;
import org.apache.camel.component.aws2.timestream.query.Timestream2QueryEndpoint;
import org.apache.camel.component.aws2.timestream.write.AmazonTimestreamWriteClientMock;
import org.apache.camel.component.aws2.timestream.write.Timestream2WriteEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The clientType and label of the path are stored on the configuration, and neither the label nor the operation option
 * is required.
 */
public class Timestream2EndpointPathTest extends CamelTestSupport {

    @BindToRegistry("awsTimestreamWriteClient")
    AmazonTimestreamWriteClientMock writeClientMock = new AmazonTimestreamWriteClientMock();

    @BindToRegistry("awsTimestreamQueryClient")
    AmazonTimestreamQueryClientMock queryClientMock = new AmazonTimestreamQueryClientMock();

    @Test
    public void clientTypeAndLabelAreSetOnTheConfiguration() {
        Timestream2WriteEndpoint write = context.getEndpoint(
                "aws2-timestream://write:myLabel?awsTimestreamWriteClient=#awsTimestreamWriteClient",
                Timestream2WriteEndpoint.class);
        Timestream2QueryEndpoint query = context.getEndpoint(
                "aws2-timestream://query:otherLabel?awsTimestreamQueryClient=#awsTimestreamQueryClient",
                Timestream2QueryEndpoint.class);

        assertThat(write.getConfiguration().getClientType()).isEqualTo(Timestream2ClientType.write);
        assertThat(write.getConfiguration().getLabel()).isEqualTo("myLabel");
        assertThat(query.getConfiguration().getClientType()).isEqualTo(Timestream2ClientType.query);
        assertThat(query.getConfiguration().getLabel()).isEqualTo("otherLabel");
    }

    @Test
    public void labelIsOptional() {
        Timestream2WriteEndpoint write = context.getEndpoint(
                "aws2-timestream://write?awsTimestreamWriteClient=#awsTimestreamWriteClient",
                Timestream2WriteEndpoint.class);

        assertThat(write.getConfiguration().getClientType()).isEqualTo(Timestream2ClientType.write);
        assertThat(write.getConfiguration().getLabel()).isNull();
    }

    @Test
    public void labelAndOperationAreNotRequiredInTheMetadata() throws Exception {
        String json;
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream("META-INF/org/apache/camel/component/aws2/timestream/aws2-timestream.json")) {
            assertThat(is).isNotNull();
            json = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        JsonObject properties = (JsonObject) ((JsonObject) Jsoner.deserialize(json)).get("properties");

        assertThat(required(properties, "clientType")).isTrue();
        assertThat(required(properties, "label")).isFalse();
        assertThat(required(properties, "operation")).isFalse();
    }

    private static Boolean required(JsonObject properties, String name) {
        return ((JsonObject) properties.get(name)).getBoolean("required");
    }
}
