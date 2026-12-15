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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.parser.apache.pdfbox.ApachePdfBoxDocumentParser;
import dev.langchain4j.data.segment.TextSegment;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The parsers by name and as a bean, with a PDF and a Word document written by the tests (no binary fixtures).
 */
class ChunkerParserTest extends CamelTestSupport {

    static final String LINE_1 = "One red fox. Two red foxes.";
    static final String LINE_2 = "Three red foxes. Four red foxes.";

    @TempDir
    Path dir;

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("pdfWithMetadata", ApachePdfBoxDocumentParser.builder().includeMetadata(true).build());
    }

    @Test
    void pdfWithApachePdfbox() throws IOException {
        Path pdf = writePdf(dir.resolve("foxes.pdf"), true, null);
        List<?> segments = template.requestBody("direct:pdf", pdf.toFile(), List.class);
        assertThat(segments).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(LINE_1, LINE_2);
        // the same bytes in memory
        assertThat(template.requestBody("direct:pdf", Files.readAllBytes(pdf), List.class))
                .containsExactly(LINE_1, LINE_2);
    }

    @Test
    void wordWithApachePoi() throws IOException {
        Path docx = dir.resolve("foxes.docx");
        try (XWPFDocument document = new XWPFDocument(); OutputStream out = Files.newOutputStream(docx)) {
            document.createParagraph().createRun().setText(LINE_1);
            document.createParagraph().createRun().setText(LINE_2);
            document.write(out);
        }
        List<?> segments = template.requestBody("direct:docx", docx.toFile(), List.class);
        assertThat(segments).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactly(LINE_1, LINE_2);
    }

    @Test
    void aParserBeanCanExtractTheMetadata() throws IOException {
        Path pdf = writePdf(dir.resolve("report.pdf"), true, "Fox report");
        List<?> segments = template.requestBody("direct:bean", pdf.toFile(), List.class);
        assertThat(segments).hasSize(2);
        TextSegment first = (TextSegment) segments.get(0);
        assertThat(first.text()).isEqualTo(LINE_1);
        assertThat(first.metadata().getString("Title")).isEqualTo("Fox report");
        assertThat(first.metadata().getString(Document.FILE_NAME)).isEqualTo("report.pdf");
        assertThat(first.metadata().getString("index")).isEqualTo("0");
    }

    @Test
    void aPdfWithoutTextGivesAnEmptyList() throws IOException {
        Path pdf = writePdf(dir.resolve("scan.pdf"), false, null);
        assertThat(template.requestBody("direct:pdf", pdf.toFile(), List.class)).isEmpty();
    }

    @Test
    void aMalformedPdfFailsTheExchange() {
        Exchange exchange = template.send("direct:pdf",
                e -> e.getMessage().setBody("%PDF-1.7 not really".getBytes(StandardCharsets.US_ASCII)));
        assertThat(exchange.getException()).isNotNull();
    }

    /** A PDF of one page with the two lines, or with no text at all. */
    static Path writePdf(Path file, boolean withText, String title) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            if (withText) {
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(LINE_1);
                    content.newLineAtOffset(0, -20);
                    content.showText(LINE_2);
                    content.endText();
                }
            }
            if (title != null) {
                PDDocumentInformation information = new PDDocumentInformation();
                information.setTitle(title);
                document.setDocumentInformation(information);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return Files.write(file, out.toByteArray());
        }
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:pdf").chunk(chunker().line().maxSegmentSize(40).parser("apache-pdfbox").end());
                from("direct:docx").chunk(chunker().line().maxSegmentSize(40).parser("apache-poi").end());
                from("direct:bean")
                        .chunk(chunker().line().maxSegmentSize(40).parser("#pdfWithMetadata").textSegments().end());
            }
        };
    }
}
