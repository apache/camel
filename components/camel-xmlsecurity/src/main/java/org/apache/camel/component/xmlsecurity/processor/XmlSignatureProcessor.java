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
package org.apache.camel.component.xmlsecurity.processor;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.crypto.XMLCryptoContext;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.xml.sax.SAXException;

import org.apache.camel.CamelContext;
import org.apache.camel.Message;
import org.apache.camel.Processor;
import org.apache.camel.component.validator.DefaultLSResourceResolver;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureConstants;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureException;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.xml.BytesSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class XmlSignatureProcessor implements Processor {

    private static final Logger LOG = LoggerFactory.getLogger(XmlSignatureProcessor.class);

    /**
     * The schemes that the CamelXmlSignatureSchemaResourceUri header may use.
     */
    private static final List<String> HEADER_SCHEMES = List.of("classpath", "file", "http", "https");

    static {
        try {
            SantuarioUtil.initializeSantuario();
            SantuarioUtil.addSantuarioJSR105Provider();
        } catch (Exception t) {
            // provider not in classpath, ignore and fall back to jre default
            LOG.info("Cannot add the SantuarioJSR105Provider due to {0}, fall back to JRE default.", t);
        }
    }

    protected final CamelContext context;

    protected XmlSignatureProcessor(CamelContext context) {
        this.context = context;
    }

    public CamelContext getCamelContext() {
        return context;
    }

    public abstract XmlSignatureConfiguration getConfiguration();

    void setUriDereferencerAndBaseUri(XMLCryptoContext context) {
        setUriDereferencer(context);
        setBaseUri(context);
    }

    private void setUriDereferencer(XMLCryptoContext context) {
        if (getConfiguration().getUriDereferencer() != null) {
            context.setURIDereferencer(getConfiguration().getUriDereferencer());
            LOG.debug("URI dereferencer set");
        }
    }

    private void setBaseUri(XMLCryptoContext context) {
        if (getConfiguration().getBaseUri() != null) {
            context.setBaseURI(getConfiguration().getBaseUri());
            LOG.debug("Base URI {} set", context.getBaseURI());
        }
    }

    protected void setCryptoContextProperties(XMLCryptoContext cryptoContext) {
        Map<String, ? extends Object> props = getConfiguration().getCryptoContextProperties();
        if (props == null) {
            return;
        }
        for (Map.Entry<String, ?> prop : props.entrySet()) {
            Object val = prop.getValue();
            cryptoContext.setProperty(prop.getKey(), val);
            LOG.debug("Context property {} set to value {}", prop, val);
        }
    }

    protected void clearMessageHeaders(Message message) {
        if (getConfiguration().getClearHeaders() != null && getConfiguration().getClearHeaders()) {
            Map<String, Object> headers = message.getHeaders();
            for (Field f : XmlSignatureConstants.class.getFields()) {
                String key = ObjectHelper.lookupConstantFieldValue(XmlSignatureConstants.class, f.getName());
                if (!XmlSignatureConstants.CHARSET_NAME.equals(key)) {
                    // keep charset header
                    headers.remove(key);
                }
            }
        }
    }

    protected Schema getSchema(Message message) throws SAXException, XmlSignatureException, IOException {

        String schemaResourceUri = getSchemaResourceUri(message);
        if (schemaResourceUri == null) {
            return null;
        }
        InputStream is = ResourceHelper.resolveResourceAsInputStream(getCamelContext(),
                schemaResourceUri);
        if (is == null) {
            throw new XmlSignatureException(
                    "XML Signature component is wrongly configured: No XML schema found for specified schema resource URI "
                                            + schemaResourceUri);
        }
        byte[] bytes;
        try {
            bytes = message.getExchange().getContext().getTypeConverter().convertTo(byte[].class, is);
        } finally {
            // and make sure to close the input stream after the schema has been loaded
            IOHelper.close(is);
        }
        SchemaFactory schemaFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
        schemaFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        schemaFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        LOG.debug("Configuring SchemaFactory to not allow access to external DTD/Schema");
        schemaFactory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        schemaFactory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        schemaFactory.setResourceResolver(new DefaultLSResourceResolver(
                getCamelContext(), getConfiguration()
                        .getSchemaResourceUri()));
        LOG.debug("Instantiating schema for validation");
        return schemaFactory.newSchema(new BytesSource(bytes));
    }

    /**
     * The URI of the schema to validate the message body against: the CamelXmlSignatureSchemaResourceUri header when
     * the allowSchemaFromHeader option is enabled and the header is not blank, otherwise the schemaResourceUri option.
     *
     * @return the schema resource URI, or <code>null</code> when no schema is set
     */
    protected String getSchemaResourceUri(Message message) throws XmlSignatureException {
        String schemaResourceUri = null;
        if (getConfiguration().isAllowSchemaFromHeader()) {
            String fromHeader = message.getHeader(XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, String.class);
            if (fromHeader != null && !fromHeader.isBlank()) {
                checkSchemeOfHeaderValue(fromHeader);
                schemaResourceUri = fromHeader;
            }
        }
        if (schemaResourceUri == null) {
            schemaResourceUri = getConfiguration().getSchemaResourceUri();
        }
        if (schemaResourceUri != null && schemaResourceUri.isBlank()) {
            schemaResourceUri = null;
        }
        LOG.debug("schema resource URI: {}", schemaResourceUri);
        return schemaResourceUri;
    }

    private static void checkSchemeOfHeaderValue(String schemaResourceUri) throws XmlSignatureException {
        String scheme = StringHelper.before(schemaResourceUri, ":");
        if (scheme != null && !HEADER_SCHEMES.contains(scheme)) {
            throw new XmlSignatureException(
                    "The " + XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI + " header uses the scheme " + scheme
                                            + ", which is not supported. Use a classpath resource or one of the schemes "
                                            + HEADER_SCHEMES + ".");
        }
    }

}
