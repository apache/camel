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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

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
import static org.awaitility.Awaitility.await;

/**
 * An object name from the header or the option wins, and then putObject does not read the CamelFileName header. Without
 * one, a GenericFile of a java.io.File goes under its CamelFileName header with forward slashes, if the header names
 * it. Otherwise the key is the file name, also for a java.io.File, and each other body fails before a request.
 */
class PutObjectNameTest extends CamelTestSupport {

    // the keys of the objects that the client got a request for
    private final List<String> keys = new CopyOnWriteArrayList<>();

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
    void recursiveFileRouteKeepsTheFoldersInTheKeys() throws Exception {
        file("top.csv");
        file("one", "report.csv");
        file("two", "report.csv");

        // noop=true leaves each file where it is
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("file:" + dir + "?recursive=true&noop=true&initialDelay=0&delay=10")
                        .to("alibaba-oss:bucket?operation=putObject&ossClient=#ossClient");
            }
        });

        await().atMost(20, TimeUnit.SECONDS).until(() -> keys.size() >= 3);
        assertThat(keys).containsExactlyInAnyOrder("top.csv", "one/report.csv", "two/report.csv");
    }

    @Test
    void separatorsOfTheSystemInTheFileNameHeaderBecomeForwardSlashes() throws Exception {
        GenericFile<File> genericFile = genericFile(file("one", "two", "report.csv"));

        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            // the header as the consumer of the file component sets it, with the separator of the system
            e.getIn().setHeader(Exchange.FILE_NAME, String.join(File.separator, "one", "two", "report.csv"));
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("one/two/report.csv");
    }

    @Test
    void foldersThatARouteSetsInTheFileNameHeaderGoInFrontOfTheFileName() throws Exception {
        GenericFile<File> genericFile = genericFile(file("report.csv"));

        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            // a route sets the header, with a folder in front of the name of the file
            e.getIn().setHeader(Exchange.FILE_NAME, "archive/report.csv");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("archive/report.csv");
    }

    @Test
    void fileNameHeaderWithAnotherNameDoesNotCount() throws Exception {
        GenericFile<File> genericFile = genericFile(file("report.csv"));

        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            // a header that ends with another name does not rename the file
            e.getIn().setHeader(Exchange.FILE_NAME, "archive/other.csv");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("report.csv");
    }

    @Test
    void fileOfTheFileComponentWithoutFileNameHeaderGoesToItsFileName() throws Exception {
        GenericFile<File> genericFile = genericFile(file("one", "report.csv"));

        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            e.getIn().removeHeader(Exchange.FILE_NAME);
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("report.csv");
    }

    @Test
    void genericFileWithFileNameHeaderThatIsNoTextGoesToItsFileName() throws Exception {
        GenericFile<File> genericFile = genericFile(file("one", "report.csv"));

        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            e.getIn().setHeader(Exchange.FILE_NAME, missingFile());
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("report.csv");
    }

    @Test
    void javaIoFileGoesToItsFileNameWhateverTheFileNameHeaderSays() throws Exception {
        File file = file("one", "report.csv");

        Exchange exchange = template.send("direct:put", e -> {
            e.getIn().setBody(file);
            e.getIn().setHeader(Exchange.FILE_NAME, "one/other.csv");
        });

        assertThat(exchange.getException()).isNull();
        assertThat(keys).containsExactly("report.csv");
    }

    @Test
    void objectNameHeaderWinsOverTheFileNameHeader() throws Exception {
        GenericFile<File> genericFile = genericFile(file("one", "report.csv"));

        // with the CamelFileName header that bindToExchange sets, a relative path
        Exchange exchange = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            e.getIn().setHeader(OSSHeaders.OBJECT_NAME, "reports/2026/report.csv");
        });
        // with a CamelFileName header that is no text, which the producer must not convert when it has an object name
        Exchange noText = template.send("direct:put", e -> {
            genericFile.bindToExchange(e);
            e.getIn().setBody(genericFile);
            e.getIn().setHeader(OSSHeaders.OBJECT_NAME, "reports/2026/report.csv");
            e.getIn().setHeader(Exchange.FILE_NAME, missingFile());
        });

        assertThat(exchange.getException()).isNull();
        assertThat(noText.getException()).isNull();
        assertThat(keys).containsExactly("reports/2026/report.csv", "reports/2026/report.csv");
    }

    @Test
    void textWithoutObjectNameFails() {
        Exchange exchange = template.send("direct:put", e -> e.getIn().setBody("a text"));

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Object name is mandatory when body is not a file");
        assertThat(keys).isEmpty();
        Mockito.verifyNoInteractions(ossClient);
    }

    @Test
    void objectNameOfGivesTheHeaderWithForwardSlashesWhenItNamesTheFile() {
        // the separator of Windows
        assertThat(OSSProducer.objectNameOf("one\\two\\report.csv", "report.csv", '\\')).isEqualTo("one/two/report.csv");
        // the separator of Linux and macOS
        assertThat(OSSProducer.objectNameOf("one/two/report.csv", "report.csv", '/')).isEqualTo("one/two/report.csv");
        assertThat(OSSProducer.objectNameOf("report.csv", "report.csv", '\\')).isEqualTo("report.csv");
        assertThat(OSSProducer.objectNameOf("report.csv", "report.csv", '/')).isEqualTo("report.csv");
        // a route of Linux sets this header, and the backslash is a character of the name
        assertThat(OSSProducer.objectNameOf("one/a\\b.csv", "a\\b.csv", '/')).isEqualTo("one/a\\b.csv");
    }

    @Test
    void objectNameOfGivesNullWhenTheHeaderDoesNotNameTheFile() {
        // the header of the file component for the file a\b.csv on Linux
        assertThat(OSSProducer.objectNameOf("a/b.csv", "a\\b.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("archive/other.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("archive/other.csv", "report.csv", '\\')).isNull();

        // a path with an empty part, or with a part "." or ".."
        assertThat(OSSProducer.objectNameOf("../report.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("one/../report.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("./report.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("one//report.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("/one/report.csv", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("one/", "report.csv", '/')).isNull();
        assertThat(OSSProducer.objectNameOf("\\one\\report.csv", "report.csv", '\\')).isNull();

        assertThat(OSSProducer.objectNameOf(null, "report.csv", File.separatorChar)).isNull();
        assertThat(OSSProducer.objectNameOf("  ", "report.csv", File.separatorChar)).isNull();
        assertThat(OSSProducer.objectNameOf(new File("one", "report.csv"), "report.csv", File.separatorChar)).isNull();
        // the temporary directory is an absolute path on each system
        assertThat(OSSProducer.objectNameOf(dir.toAbsolutePath().resolve("report.csv").toString(), "report.csv",
                File.separatorChar)).isNull();
    }

    private File file(String... names) throws IOException {
        Path path = Path.of(dir.toString(), names);
        Files.createDirectories(path.getParent());
        Files.writeString(path, "a,b");
        return path.toFile();
    }

    // a file as the consumer of the file component gives it, below the temporary directory
    private GenericFile<File> genericFile(File file) {
        return FileConsumer.asGenericFile(dir.toString(), file, null, false);
    }

    // a header value that is no text: its text names the file, and converting it reads a missing file
    private File missingFile() {
        return new File("one", "report.csv");
    }

    private OSSClient recordingClient() {
        OSSClient client = Mockito.mock(OSSClient.class);
        Mockito.when(client.putObjectFromFile(Mockito.any(PutObjectRequest.class), Mockito.any(File.class)))
                .thenAnswer(i -> record(i.getArgument(0)));
        Mockito.when(client.putObject(Mockito.any(PutObjectRequest.class)))
                .thenAnswer(i -> record(i.getArgument(0)));
        return client;
    }

    private PutObjectResult record(PutObjectRequest request) {
        keys.add(request.key());
        return Mockito.mock(PutObjectResult.class);
    }
}
