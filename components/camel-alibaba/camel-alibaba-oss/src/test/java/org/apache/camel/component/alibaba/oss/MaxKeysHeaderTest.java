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
package org.apache.camel.component.alibaba.oss;

import java.util.List;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Request;
import com.aliyun.sdk.service.oss2.models.ListObjectsV2Result;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.alibaba.oss.constants.OSSProperties;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The producer reads the maxKeys header and the exchange property of the same name only for listObjects. An empty text
 * counts as not set. A value that does not convert fails with a message that names the header or the exchange property.
 */
class MaxKeysHeaderTest extends CamelTestSupport {

    @BindToRegistry("ossClient")
    OSSClient ossClient = Mockito.mock(OSSClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putObject")
                        .to("alibaba-oss:test-bucket?operation=putObject&objectName=test.txt&ossClient=#ossClient");
                from("direct:listObjects")
                        .to("alibaba-oss:test-bucket?operation=listObjects&maxKeys=5&ossClient=#ossClient");
            }
        };
    }

    @Test
    void putObjectDoesNotReadTheMaxKeysHeader() {
        Mockito.when(ossClient.putObject(Mockito.any(PutObjectRequest.class)))
                .thenReturn(Mockito.mock(PutObjectResult.class));

        Exchange exchange = template.send("direct:putObject", e -> {
            e.getMessage().setBody("hello oss");
            e.getMessage().setHeader(OSSHeaders.MAX_KEYS, "abc");
        });

        assertThat(exchange.getException()).isNull();
        Mockito.verify(ossClient).putObject(Mockito.any(PutObjectRequest.class));
    }

    @Test
    void listObjectsTakesAnEmptyMaxKeysHeaderAsNotSet() {
        ListObjectsV2Result page = Mockito.mock(ListObjectsV2Result.class);
        Mockito.when(page.contents()).thenReturn(List.of());
        Mockito.when(ossClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(page);

        Exchange exchange = template.send("direct:listObjects", e -> e.getMessage().setHeader(OSSHeaders.MAX_KEYS, ""));

        assertThat(exchange.getException()).isNull();
        ArgumentCaptor<ListObjectsV2Request> request = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        Mockito.verify(ossClient).listObjectsV2(request.capture());
        // the maxKeys option of the endpoint
        assertThat(request.getValue().maxKeys()).isEqualTo(5L);
    }

    @Test
    void anEmptyMaxKeysHeaderFallsThroughToTheExchangeProperty() {
        ListObjectsV2Result page = Mockito.mock(ListObjectsV2Result.class);
        Mockito.when(page.contents()).thenReturn(List.of());
        Mockito.when(ossClient.listObjectsV2(Mockito.any(ListObjectsV2Request.class))).thenReturn(page);

        Exchange exchange = template.send("direct:listObjects", e -> {
            e.getMessage().setHeader(OSSHeaders.MAX_KEYS, "");
            e.setProperty(OSSProperties.MAX_KEYS, 3);
        });

        assertThat(exchange.getException()).isNull();
        ArgumentCaptor<ListObjectsV2Request> request = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        Mockito.verify(ossClient).listObjectsV2(request.capture());
        assertThat(request.getValue().maxKeys()).isEqualTo(3L);
    }

    @Test
    void aMaxKeysHeaderThatIsNoNumberNamesTheHeader() {
        Exchange exchange = template.send("direct:listObjects", e -> e.getMessage().setHeader(OSSHeaders.MAX_KEYS, "abc"));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMaxKeys header must be a number of type Integer, but it is abc");
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void aMaxKeysExchangePropertyThatIsNoNumberNamesTheExchangeProperty() {
        Exchange exchange = template.send("direct:listObjects", e -> e.setProperty(OSSProperties.MAX_KEYS, "abc"));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaOssMaxKeys exchange property must be a number of type Integer, but it is abc");
        Mockito.verifyNoInteractions(ossClient);
    }
}
