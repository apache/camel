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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.models.PutObjectResult;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.oss.constants.OSSHeaders;
import org.apache.camel.component.file.FileConsumer;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * putObject needs an object name for each body, also for a file, and checks it before it sends a request.
 */
class PutObjectNameTest extends CamelTestSupport {

    private static final String OBJECT_NAME_MANDATORY = "Object name is mandatory to put objects into bucket";

    // the requests that the client got, each as the name of the method and the key of the object
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @BindToRegistry("ossClient")
    OSSClient ossClient = recordingClient();

    @TempDir
    Path dir;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put").to("alibaba-oss:bucket?operation=putObject&ossClient=#ossClient");
            }
        };
    }

    @Test
    void fileWithoutObjectNameFails() throws Exception {
        File file = file("one", "report.csv");

        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody(file));

        assertThat(requests).as("the requests that the client got").isEmpty();
        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(OBJECT_NAME_MANDATORY);
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void fileOfTheFileComponentWithoutObjectNameFails() throws Exception {
        File file = file("two", "report.csv");
        GenericFile<File> genericFile = FileConsumer.asGenericFile(dir.toString(), file, null, false);

        // the body and the headers that the consumer of the file component sets, CamelFileName included
        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
        });

        assertThat(requests).as("the requests that the client got").isEmpty();
        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(OBJECT_NAME_MANDATORY);
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void textWithoutObjectNameFails() {
        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody("a text"));

        assertThat(requests).as("the requests that the client got").isEmpty();
        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(OBJECT_NAME_MANDATORY);
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void fileWithObjectNameHeaderIsStoredUnderThatName() throws Exception {
        File file = file("one", "report.csv");

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(file);
            e.getIn().setHeader(OSSHeaders.OBJECT_NAME, "reports/one/report.csv");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(requests).containsExactly("putObjectFromFile reports/one/report.csv");
        Mockito.verify(ossClient).putObjectFromFile(Mockito.any(PutObjectRequest.class), Mockito.eq(file));
        @SuppressWarnings("unchecked")
        Map<String, Object> result = exchange.getMessage().getBody(Map.class);
        assertThat(result).containsEntry("objectKey", "reports/one/report.csv");
    }

    private File file(String folder, String name) throws IOException {
        Path path = Files.createDirectories(dir.resolve(folder)).resolve(name);
        Files.writeString(path, "a,b");
        return path.toFile();
    }

    private OSSClient recordingClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.putObjectFromFile(Mockito.any(PutObjectRequest.class), Mockito.any(File.class)))
                .thenAnswer(i -> record("putObjectFromFile", i.getArgument(0)));
        Mockito.when(client.putObject(Mockito.any(PutObjectRequest.class)))
                .thenAnswer(i -> record("putObject", i.getArgument(0)));
        return client;
    }

    private PutObjectResult record(String method, PutObjectRequest request) {
        requests.add(method + " " + request.key());
        return Mockito.mock(PutObjectResult.class);
    }
}
