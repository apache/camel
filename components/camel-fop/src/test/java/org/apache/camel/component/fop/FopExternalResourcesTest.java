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
package org.apache.camel.component.fop;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import javax.imageio.ImageIO;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.fop.apps.FopFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that the FOP producer does not load the external file, HTTP or HTTPS resources that a rendered document
 * references, unless {@code allowExternalResources} is enabled, while inline {@code data:} resources and the temporary
 * files of a {@code conserveMemoryPolicy} rendering keep working.
 */
class FopExternalResourcesTest extends CamelTestSupport {

    // a fop endpoint configured from a FOP configuration file that carries an absolute <base>
    private static final String CONF_URI = "fop:pdf?userConfigURL=classpath:myconf/restricted-base-abs.xml";

    @Test
    void externalEmbeddedFileIsNotLoadedByDefault(@TempDir Path tempDir) throws IOException {
        // the referenced file exists and is perfectly readable, so the rendering would succeed if the producer
        // loaded it. The failure below therefore proves the file was never read, without depending on the wording
        // of any error message
        Path file = tempDir.resolve("external.txt");
        Files.writeString(file, "embedded content\n");

        String body = embeddedFileDocument(file.toUri().toString());

        assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:start", body));
    }

    @Test
    void externalEmbeddedFileIsLoadedWhenAllowed(@TempDir Path tempDir) throws IOException {
        // guards the test above from passing for the wrong reason: the very same document and file render fine once
        // the endpoint is told to load external resources, so the only difference is the option
        Path file = tempDir.resolve("external.txt");
        Files.writeString(file, "embedded content\n");

        String body = embeddedFileDocument(file.toUri().toString());

        assertDoesNotThrow(() -> template.sendBody("direct:allow", body));
    }

    @Test
    void inlineDataImageIsRenderedByDefault() throws IOException {
        String body = FopHelper.decorateTextWithXSLFO("<fo:external-graphic src=\"url('" + onePixelPngDataUri() + "')\"/>");

        assertDoesNotThrow(() -> template.sendBody("direct:start", body));
    }

    @Test
    void conserveMemoryPolicyIsRenderedByDefault() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append("<fo:block break-before=\"page\">Page ").append(i).append("</fo:block>");
        }
        String body = FopHelper.decorateTextWithXSLFO(sb.toString());

        assertDoesNotThrow(
                () -> template.sendBodyAndHeader("direct:start", body, "CamelFop.Render.conserveMemoryPolicy", true));
    }

    @Test
    void externalGraphicWithFileUriIsRenderedWithoutImage(@TempDir Path tempDir) throws IOException {
        // the referenced file is a valid image, so it would be embedded if the producer loaded it. A declined
        // fo:external-graphic is left out of the document and the failure is logged, unlike a declined
        // pdf:embedded-file which fails the rendering, so the document still renders here
        Path png = tempDir.resolve("pixel.png");
        Files.write(png, onePixelPngBytes());

        String body = FopHelper.decorateTextWithXSLFO("<fo:external-graphic src=\"url('" + png.toUri() + "')\"/>");

        assertDoesNotThrow(() -> template.sendBody("direct:start", body));
    }

    @Test
    void inlineSvgImageWithFileReferenceIsNotLoaded(@TempDir Path tempDir) throws IOException {
        // an image inside an inline SVG is resolved against the base URI by Batik, not through the resource
        // resolver. With the restricted base URI the file: reference is cross-origin and is not loaded, and a
        // failed inline-SVG image is non-fatal, so the document still renders
        Path png = tempDir.resolve("pixel.png");
        Files.write(png, onePixelPngBytes());

        String body = inlineSvgImageDocument(png.toUri().toString());

        assertDoesNotThrow(() -> template.sendBody("direct:start", body));
    }

    @Test
    void userConfigURLBranchRendersSimpleDocument() {
        // exercises the createFopFactory(InputStream) branch that builds the factory from a FOP configuration file
        assertDoesNotThrow(() -> template.sendBody("direct:conf", FopHelper.decorateTextWithXSLFO("Hello")));
    }

    @Test
    void userConfigURLBranchStillDeclinesEmbeddedFile(@TempDir Path tempDir) throws IOException {
        // the restricted resource resolver is installed on the factory built from the configuration file too, so a
        // pdf:embedded-file is declined and the rendering fails even though the referenced file exists
        Path file = tempDir.resolve("external.txt");
        Files.writeString(file, "embedded content\n");

        String body = embeddedFileDocument(file.toUri().toString());

        assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:conf", body));
    }

    @Test
    void userConfigURLBranchResetsBaseURIToRestricted() {
        // FopConfParser resolves the configuration file's absolute <base> and would install it as the factory base
        // URI, which an inline SVG image is resolved against. The branch resets it, so the factory keeps the
        // restricted base rather than the file:/// base the configuration asked for
        FopEndpoint endpoint = context.getEndpoint(CONF_URI, FopEndpoint.class);
        FopFactory factory = endpoint.getFopFactory();
        assertNotNull(factory, "the userConfigURL branch should have built a FopFactory");

        URI baseURI = factory.newFOUserAgent().getResourceResolver().getBaseURI();
        assertEquals(URI.create("https://unresolved.invalid/"), baseURI);
    }

    private static String embeddedFileDocument(String srcUri) {
        return "<fo:root xmlns:fo=\"http://www.w3.org/1999/XSL/Format\""
               + " xmlns:pdf=\"http://xmlgraphics.apache.org/fop/extensions/pdf\">\n"
               + "  <fo:layout-master-set>\n"
               + "    <fo:simple-page-master master-name=\"only\">\n"
               + "      <fo:region-body region-name=\"xsl-region-body\" margin=\"0.7in\"/>\n"
               + "    </fo:simple-page-master>\n"
               + "  </fo:layout-master-set>\n"
               + "  <fo:declarations>\n"
               + "    <pdf:embedded-file filename=\"attachment.txt\" src=\"" + srcUri + "\"/>\n"
               + "  </fo:declarations>\n"
               + "  <fo:page-sequence master-reference=\"only\">\n"
               + "    <fo:flow flow-name=\"xsl-region-body\">\n"
               + "      <fo:block>Document</fo:block>\n"
               + "    </fo:flow>\n"
               + "  </fo:page-sequence>\n"
               + "</fo:root>";
    }

    private static String inlineSvgImageDocument(String href) {
        return FopHelper.decorateTextWithXSLFO(
                "<fo:instream-foreign-object>"
                                               + "<svg xmlns=\"http://www.w3.org/2000/svg\""
                                               + " xmlns:xlink=\"http://www.w3.org/1999/xlink\" width=\"16\" height=\"16\">"
                                               + "<image x=\"0\" y=\"0\" width=\"16\" height=\"16\" xlink:href=\"" + href
                                               + "\"/>"
                                               + "</svg>"
                                               + "</fo:instream-foreign-object>");
    }

    private static String onePixelPngDataUri() throws IOException {
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(onePixelPngBytes());
    }

    private static byte[] onePixelPngBytes() throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:start")
                        .to("fop:pdf")
                        .to("mock:result");
                from("direct:allow")
                        .to("fop:pdf?allowExternalResources=true")
                        .to("mock:result");
                from("direct:conf")
                        .to(CONF_URI)
                        .to("mock:result");
            }
        };
    }
}
