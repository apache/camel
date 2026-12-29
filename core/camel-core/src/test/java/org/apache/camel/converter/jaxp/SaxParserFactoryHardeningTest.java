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
package org.apache.camel.converter.jaxp;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.sax.SAXSource;

import org.xml.sax.InputSource;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The SAX factory and the DOM factory in {@link XmlConverter} are both reachable from a converted message body, so they
 * must not disagree about DOCTYPE declarations and external-resource resolution.
 * <p/>
 * The assertions about external resources are on the factory configuration rather than on parse behaviour deliberately:
 * whether a given JDK would have fetched the resource anyway varies by version, and the point is that Camel states the
 * intent itself.
 */
class SaxParserFactoryHardeningTest {

    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    private static final String EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities";
    private static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    // only an internal entity: nothing external to block, so only the DOCTYPE itself can be the reason to refuse it
    private static final String XML_WITH_DOCTYPE = "<!DOCTYPE foo [<!ENTITY ok \"bar\">]><foo>&ok;</foo>";

    @Test
    void saxFactoryBlocksExternalResourceResolution() throws Exception {
        SAXParserFactory factory = new XmlConverter().createSAXParserFactory();

        assertThat(factory.getFeature(XMLConstants.FEATURE_SECURE_PROCESSING)).isTrue();
        assertThat(factory.getFeature(EXTERNAL_GENERAL_ENTITIES)).isFalse();
        assertThat(factory.getFeature(EXTERNAL_PARAMETER_ENTITIES)).isFalse();
        assertThat(factory.getFeature(LOAD_EXTERNAL_DTD)).isFalse();
    }

    @Test
    void saxFactoryAgreesWithTheDomFactoryOnSharedFeatures() throws Exception {
        SAXParserFactory sax = new XmlConverter().createSAXParserFactory();
        var dom = new XmlConverter().createDocumentBuilderFactory();

        assertThat(sax.getFeature(XMLConstants.FEATURE_SECURE_PROCESSING))
                .isEqualTo(dom.getFeature(XMLConstants.FEATURE_SECURE_PROCESSING));
        assertThat(sax.getFeature(EXTERNAL_GENERAL_ENTITIES))
                .isEqualTo(dom.getFeature(EXTERNAL_GENERAL_ENTITIES));
        assertThat(sax.getFeature(DISALLOW_DOCTYPE)).isTrue()
                .isEqualTo(dom.getFeature(DISALLOW_DOCTYPE));
    }

    @Test
    void doctypeIsRejectedByTheSaxAndTheDomConversion() throws Exception {
        XmlConverter converter = new XmlConverter();
        SAXSource source = converter.toSAXSource(stream(XML_WITH_DOCTYPE), null);

        assertThatThrownBy(() -> converter.toString(source, null))
                .hasRootCauseInstanceOf(SAXParseException.class)
                .hasStackTraceContaining(DISALLOW_DOCTYPE);
        assertThatThrownBy(() -> converter.toDOMDocument(stream(XML_WITH_DOCTYPE), null))
                .isInstanceOf(SAXParseException.class)
                .hasMessageContaining(DISALLOW_DOCTYPE);
    }

    @Test
    void xmlWithoutDoctypeIsConverted() throws Exception {
        XmlConverter converter = new XmlConverter();

        assertThat(converter.toString(converter.toSAXSource(stream("<foo>bar</foo>"), null), null))
                .isEqualTo("<foo>bar</foo>");
    }

    @Test
    void pooledReaderRefusesADoctypeAgainAfterTheParse() throws Exception {
        XmlConverter converter = new XmlConverter();
        XMLReader first = converter.createXMLReader();
        XMLReaderPool.allowDoctype(first);
        first.parse(new InputSource(stream(XML_WITH_DOCTYPE)));

        XMLReader second = converter.createXMLReader();
        // proves that both wrap the same pooled reader, and keeps it reachable, as the pool only has a weak reference
        DefaultHandler marker = new DefaultHandler();
        second.setContentHandler(marker);
        assertThat(first.getContentHandler()).isSameAs(marker);

        assertThat(second.getFeature(DISALLOW_DOCTYPE)).isTrue();
    }

    @Test
    void readerThatCannotBeRestoredIsNotUsedAgain() throws Exception {
        XMLReader stuck = mock(XMLReader.class);
        when(stuck.getFeature(DISALLOW_DOCTYPE)).thenReturn(true);
        doThrow(new SAXNotSupportedException("stuck")).when(stuck).setFeature(DISALLOW_DOCTYPE, true);
        SAXParser parser = mock(SAXParser.class);
        when(parser.getXMLReader()).thenReturn(stuck);
        SAXParserFactory factory = mock(SAXParserFactory.class);
        when(factory.newSAXParser()).thenReturn(parser);

        XMLReaderPool pool = new XMLReaderPool(factory);
        XMLReader first = pool.createXMLReader();
        XMLReaderPool.allowDoctype(first);
        first.parse(new InputSource(stream(XML_WITH_DOCTYPE)));
        pool.createXMLReader();

        // the second reader is a new one, and not the first one that still accepts a DOCTYPE
        verify(factory, times(2)).newSAXParser();
    }

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }
}
