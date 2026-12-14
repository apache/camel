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
package org.apache.camel.component.langchain4j.chunker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * File consumer routes with no bean and no processor: the chunker reads the GenericFile of the file consumer, as a text
 * or parsed as a PDF, and the file is moved once the exchange is done.
 */
class ChunkerFileRouteTest extends CamelTestSupport {

    @TempDir
    static Path dir;

    @Test
    void textFileToSegments() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:text");
        mock.expectedMessageCount(1);
        // written next to the watched directory, then moved in, so the consumer never sees a partial file
        Path text = Files.writeString(dir.resolve("foxes.txt"), ChunkerSplittersTest.FOXES);
        Files.move(text, dir.resolve("text/foxes.txt"));

        mock.assertIsSatisfied();
        List<?> segments = mock.getReceivedExchanges().get(0).getMessage().getBody(List.class);
        assertThat(segments).hasSize(3);
        TextSegment first = (TextSegment) segments.get(0);
        assertThat(first.text()).isEqualTo("One red fox. Two red foxes.");
        assertThat(first.metadata().getString(Document.FILE_NAME)).isEqualTo("foxes.txt");
        await().atMost(20, TimeUnit.SECONDS).until(() -> Files.exists(dir.resolve("text/.camel/foxes.txt")));
    }

    @Test
    void pdfFileWithACharsetIsParsedFromItsBytes() throws Exception {
        // the charset of the file endpoint is for text: the PDF is given to the parser as it is
        MockEndpoint mock = getMockEndpoint("mock:pdf");
        mock.expectedMessageCount(2);
        Path pdf = ChunkerParserTest.writePdf(dir.resolve("foxes.pdf"), true, null);
        Files.move(pdf, dir.resolve("pdf/foxes.pdf"));

        mock.assertIsSatisfied();
        assertThat(mock.getReceivedExchanges()).extracting(e -> e.getMessage().getBody(String.class))
                .containsExactly(ChunkerParserTest.LINE_1, ChunkerParserTest.LINE_2);
        await().atMost(20, TimeUnit.SECONDS).until(() -> Files.exists(dir.resolve("pdf/.camel/foxes.pdf")));
    }

    @Test
    void aBodyThatAnEnricherKeptIsNotNamedAfterThePolledFile() throws Exception {
        // pollEnrich with variableReceive leaves the file of the polled exchange on this exchange, but restores the
        // original body and headers: the body is not the content of that file
        Path polled = Files.writeString(dir.resolve("polled.txt"), "The polled file.");
        Files.move(polled, dir.resolve("poll/polled.txt"));

        Exchange exchange = template.request("direct:poll", e -> e.getMessage().setBody(ChunkerSplittersTest.FOXES));
        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getVariable("polled", GenericFile.class).getFileNameOnly()).isEqualTo("polled.txt");
        assertThat(exchange.getProperty(ExchangePropertyKey.FILE_EXCHANGE_FILE)).isNotNull();
        List<?> segments = exchange.getMessage().getBody(List.class);
        assertThat(segments).hasSize(3).allSatisfy(
                s -> assertThat(((TextSegment) s).metadata().containsKey(Document.FILE_NAME)).isFalse());
    }

    @Override
    protected RoutesBuilder createRouteBuilder() throws Exception {
        Files.createDirectories(dir.resolve("text"));
        Files.createDirectories(dir.resolve("pdf"));
        Files.createDirectories(dir.resolve("poll"));
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("file:%s?initialDelay=0&delay=10", dir.resolve("text"))
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).textSegments().end())
                        .to("mock:text");

                from("direct:poll")
                        .pollEnrich().simple("file:" + dir.resolve("poll") + "?fileName=polled.txt")
                        .timeout(20000).variableReceive("polled")
                        .chunk(chunker().recursive().maxSegmentSize(32).maxOverlap(14).textSegments().end());

                fromF("file:%s?initialDelay=0&delay=10&charset=UTF-8", dir.resolve("pdf"))
                        .chunk(chunker().line().maxSegmentSize(40).parser("apache-pdfbox").end())
                        .split(body())
                        .to("mock:pdf");
            }
        };
    }
}
