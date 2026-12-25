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
package org.apache.camel.component.google.storage.unit;

import java.nio.charset.StandardCharsets;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.CopyWriter;
import com.google.cloud.storage.Storage;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.google.storage.GoogleCloudStorageComponent;
import org.apache.camel.component.google.storage.GoogleCloudStorageConstants;
import org.apache.camel.component.google.storage.localstorage.LocalStorageHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProducerCopyObjectTest extends GoogleCloudStorageBaseTest {

    @EndpointInject
    private ProducerTemplate template;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:store").to("google-storage://myCamelBucket?autoCreateBucket=true");
                from("direct:copy").to("google-storage://myCamelBucket?autoCreateBucket=true&operation=copyObject");
            }
        };
    }

    @Test
    void copyObjectFinishesARewriteThatTakesSeveralCalls() {
        template.sendBodyAndHeader("direct:store", "Hello copy", GoogleCloudStorageConstants.OBJECT_NAME, "source.txt");
        // as a rewrite of a large object between locations or storage classes
        LocalStorageHelper.rewriteInTwoCalls();

        Exchange exchange = template.request("direct:copy", e -> {
            e.getIn().setHeader(GoogleCloudStorageConstants.OBJECT_NAME, "source.txt");
            e.getIn().setHeader(GoogleCloudStorageConstants.DESTINATION_BUCKET_NAME, "myCopyBucket");
            e.getIn().setHeader(GoogleCloudStorageConstants.DESTINATION_OBJECT_NAME, "copy.txt");
        });
        assertThat(exchange.getException()).isNull();

        // the copy is finished without the route calling getResult() of the CopyWriter
        Storage storage = context.getComponent("google-storage", GoogleCloudStorageComponent.class)
                .getConfiguration().getStorageClient();
        Blob copy = storage.get(BlobId.of("myCopyBucket", "copy.txt"));
        assertThat(copy).isNotNull();
        assertThat(new String(copy.getContent(), StandardCharsets.UTF_8)).isEqualTo("Hello copy");

        CopyWriter copyWriter = exchange.getMessage().getBody(CopyWriter.class);
        assertThat(copyWriter.isDone()).isTrue();
        assertThat(copyWriter.getResult().getName()).isEqualTo("copy.txt");
    }
}
