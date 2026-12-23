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
package org.apache.camel.component.schematron;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import javax.xml.transform.Source;
import javax.xml.transform.TransformerException;
import javax.xml.transform.URIResolver;
import javax.xml.transform.stream.StreamSource;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Producer;
import org.apache.camel.component.schematron.constant.Constants;
import org.apache.camel.component.schematron.exception.SchematronValidationException;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the validation status, the rules that include other rules and the reload of the rules.
 */
public class SchematronRulesTest extends CamelTestSupport {

    private static final String VALID = "<doc><chapter><title>Title</title></chapter></doc>";
    private static final String INVALID = "<doc><chapter><para>No title</para></chapter></doc>";

    @TempDir
    Path tempDir;

    @Test
    public void testReportTextWithFailedAssertIsSuccess() throws Exception {
        Exchange exchange = validate("schematron:sch/schematron-report-text.sch", VALID);

        String report = exchange.getMessage().getHeader(Constants.VALIDATION_REPORT, String.class);
        assertTrue(report.contains("no failed-assert here"), report);
        assertEquals(Constants.SUCCESS, exchange.getMessage().getHeader(Constants.VALIDATION_STATUS));
    }

    @Test
    public void testReportTextWithFailedAssertAndAbortDoesNotThrow() throws Exception {
        Exchange exchange = validate("schematron:sch/schematron-report-text.sch?abort=true", VALID);

        assertEquals(Constants.SUCCESS, exchange.getMessage().getHeader(Constants.VALIDATION_STATUS));
    }

    @Test
    public void testFailedAssertIsFailed() throws Exception {
        Exchange exchange = validate("schematron:sch/schematron-report-text.sch", INVALID);

        assertEquals(Constants.FAILED, exchange.getMessage().getHeader(Constants.VALIDATION_STATUS));
    }

    @Test
    public void testAbortSetsTheHeaders() throws Exception {
        Producer producer = context.getEndpoint("schematron:sch/schematron-1.sch?abort=true").createProducer();
        Exchange exchange = new DefaultExchange(context, ExchangePattern.InOut);
        exchange.getIn().setBody(INVALID);

        assertThrows(SchematronValidationException.class, () -> producer.process(exchange));

        assertEquals(Constants.FAILED, exchange.getMessage().getHeader(Constants.VALIDATION_STATUS));
        assertNotNull(exchange.getMessage().getHeader(Constants.VALIDATION_REPORT));
    }

    @Test
    public void testIncludeWithResolverFromClassPath() throws Exception {
        RelativeUriResolver resolver = new RelativeUriResolver();
        context.getRegistry().bind("relativeResolver", resolver);
        String uri = "schematron:sch-include/rules-with-include.sch?uriResolver=#relativeResolver";

        assertEquals(Constants.SUCCESS, validate(uri, VALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
        assertEquals(Constants.FAILED, validate(uri, INVALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
        // the resolver is given the location of the rules as the base URI
        assertEquals(ClassLoader.getSystemResource("sch-include/rules-with-include.sch").toExternalForm(),
                resolver.base);
    }

    @Test
    public void testIncludeWithResolverFromFileSystem() throws Exception {
        copy("sch-include/rules-with-include.sch", tempDir.resolve("rules-with-include.sch"));
        copy("sch-include/included-rules.sch", tempDir.resolve("included-rules.sch"));
        RelativeUriResolver resolver = new RelativeUriResolver();
        context.getRegistry().bind("relativeResolver", resolver);
        String uri = "schematron:" + tempDir.resolve("rules-with-include.sch").toAbsolutePath()
                     + "?uriResolver=#relativeResolver";

        assertEquals(Constants.SUCCESS, validate(uri, VALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
        assertEquals(Constants.FAILED, validate(uri, INVALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
        assertEquals(tempDir.resolve("rules-with-include.sch").toUri(), URI.create(resolver.base));
    }

    @Test
    public void testIncludeWithDocumentedClasspathResolver() throws Exception {
        // the resolver of the "Rules that include other rules" section of schematron-component.adoc
        context.getRegistry().bind("includeResolver", new ClasspathIncludeResolver("sch-include"));
        String uri = "schematron:sch-include/rules-with-include.sch?uriResolver=#includeResolver";

        assertEquals(Constants.SUCCESS, validate(uri, VALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
        assertEquals(Constants.FAILED, validate(uri, INVALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
    }

    @Test
    public void testIncludeWithoutResolverIsNotNullPointerException() {
        Exception e = assertThrows(Exception.class,
                () -> context.getEndpoint("schematron:sch-include/rules-with-include.sch"));

        // the transformer resolves the include itself, which the hardened transformer factory refuses
        Throwable cause = e;
        while (cause != null) {
            assertFalse(cause instanceof NullPointerException, "NullPointerException in the causes of " + e);
            assertFalse(String.valueOf(cause.getMessage()).contains("spec is null"), String.valueOf(cause.getMessage()));
            cause = cause.getCause();
        }
    }

    @Test
    public void testRulesAreLoadedAgainWhenTheEndpointStartsAgain() throws Exception {
        Path rules = tempDir.resolve("rules.sch");
        copy("sch/schematron-1.sch", rules);
        String uri = "schematron:file:" + rules.toAbsolutePath();
        SchematronEndpoint endpoint = context.getEndpoint(uri, SchematronEndpoint.class);

        assertEquals(Constants.FAILED, validate(uri, INVALID).getMessage().getHeader(Constants.VALIDATION_STATUS));

        // rules that accept a chapter without a title
        Files.writeString(rules, Files.readString(rules).replace("test=\"title | p:title\"", "test=\"true()\""));
        endpoint.stop();
        endpoint.start();

        assertEquals(Constants.SUCCESS, validate(uri, INVALID).getMessage().getHeader(Constants.VALIDATION_STATUS));
    }

    private Exchange validate(String uri, String body) throws Exception {
        Producer producer = context.getEndpoint(uri).createProducer();
        Exchange exchange = new DefaultExchange(context, ExchangePattern.InOut);
        exchange.getIn().setBody(body);
        producer.process(exchange);
        return exchange;
    }

    /**
     * Resolves a URI relative to the base URI
     */
    private static class RelativeUriResolver implements URIResolver {
        private volatile String base;

        @Override
        public Source resolve(String href, String base) throws TransformerException {
            this.base = base;
            try {
                URI uri = URI.create(base).resolve(href);
                return new StreamSource(uri.toURL().openStream(), uri.toString());
            } catch (IOException e) {
                throw new TransformerException(e);
            }
        }
    }

    /**
     * The example resolver of the documentation: loads the included rules from a classpath folder
     */
    private static class ClasspathIncludeResolver implements URIResolver {

        private final String folder;

        ClasspathIncludeResolver(String folder) {
            this.folder = folder;
        }

        @Override
        public Source resolve(String href, String base) throws TransformerException {
            String name = folder + "/" + href;
            URL url = ClasspathIncludeResolver.class.getClassLoader().getResource(name);
            if (url == null) {
                throw new TransformerException("Included rules not found on the classpath: " + name);
            }
            try {
                return new StreamSource(url.openStream(), url.toExternalForm());
            } catch (IOException e) {
                throw new TransformerException(e);
            }
        }
    }

    private static void copy(String resource, Path target) throws IOException {
        try (InputStream is = ClassLoader.getSystemResourceAsStream(resource)) {
            assertNotNull(is, resource);
            Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
