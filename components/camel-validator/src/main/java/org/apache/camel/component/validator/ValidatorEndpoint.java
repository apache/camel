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
package org.apache.camel.component.validator;

import javax.xml.XMLConstants;
import javax.xml.validation.SchemaFactory;

import org.w3c.dom.ls.LSResourceResolver;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.api.management.ManagedOperation;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.processor.validation.DefaultValidationErrorHandler;
import org.apache.camel.support.processor.validation.SchemaReader;
import org.apache.camel.support.processor.validation.ValidatingProcessor;
import org.apache.camel.support.processor.validation.ValidatorErrorHandler;

/**
 * Validate the XML message body, or a header, against an XML schema with the JAXP Validation API.
 */
@ManagedResource(description = "Managed ValidatorEndpoint")
@UriEndpoint(firstVersion = "1.1.0", scheme = "validator", title = "Validator", syntax = "validator:resourceUri",
             remote = false, producerOnly = true, category = { Category.CORE, Category.VALIDATION })
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml", dependsOn = "headerName",
                                  byOption = @BodyType.When(option = "failOnNullBody", value = "false",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE, Carrier.POJO }),
                                  description = "The XML to validate: text, bytes, a stream, a file, a DOM or another"
                                                + " javax.xml.transform.Source. A Map, a List or no body fails; with headerName"
                                                + " the header is validated instead"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged: XML that is not valid fails with a SchemaValidationException"))
public class ValidatorEndpoint extends DefaultEndpoint {

    @UriPath(description = "The location of the XML schema to validate against. Without a prefix, the resource is loaded"
                           + " from the classpath; use file: for the file system, http: or https: for a remote URL, or ref:"
                           + " for a String bean in the Registry that holds the schema. The schema is read and compiled when"
                           + " the producer is created, so a missing or invalid schema fails then.")
    @Metadata(required = true, supportFileReference = true)
    private String resourceUri;
    @UriParam(defaultValue = XMLConstants.W3C_XML_SCHEMA_NS_URI, label = "advanced",
              description = "The schema language, as the namespace URI that SchemaFactory.newInstance() looks up a"
                            + " javax.xml.validation.SchemaFactory for. The JDK supports only W3C XML Schema"
                            + " (http://www.w3.org/2001/XMLSchema); another language, such as RELAX NG, needs a SchemaFactory"
                            + " implementation for it on the classpath. Not used when schemaFactory is set.")
    private String schemaLanguage = XMLConstants.W3C_XML_SCHEMA_NS_URI;
    @UriParam(label = "advanced",
              description = "A custom javax.xml.validation.SchemaFactory to compile the schema with. By default, Camel"
                            + " creates one for schemaLanguage, sets the resource resolver on it and sets its accessExternalDTD"
                            + " and accessExternalSchema properties to empty, so the schema can load other schemas only through"
                            + " the resource resolver. When a custom SchemaFactory is set, Camel uses it as-is: it sets neither"
                            + " the resource resolver nor the accessExternalDTD or accessExternalSchema properties. The Validator"
                            + " of each message gets accessExternalDTD and accessExternalSchema set to empty in both cases, so a"
                            + " message cannot load an external DTD or external entity (unless the global option"
                            + " CamelXmlValidatorAccessExternalDTD is true, which turns off all these restrictions).")
    private SchemaFactory schemaFactory;
    @UriParam(label = "advanced",
              description = "A custom org.apache.camel.support.processor.validation.ValidatorErrorHandler, a SAX ErrorHandler"
                            + " that collects the warnings and errors that the Validator reports, and then decides in"
                            + " handleErrors() whether the message fails. Camel creates a new instance of its class for each"
                            + " message with the public no-argument constructor, so the state of the configured instance is"
                            + " not used. The default, DefaultValidationErrorHandler, throws a SchemaValidationException when"
                            + " there is an error or a fatal error; warnings do not fail the message. XML that is not"
                            + " well-formed always fails with a SchemaValidationException.")
    private ValidatorErrorHandler errorHandler = new DefaultValidationErrorHandler();
    @UriParam(defaultValue = "true", label = "advanced",
              description = "Whether to compile the schema once and share the javax.xml.validation.Schema instance between"
                            + " all messages (a Schema is thread-safe). When false, Camel reads the schema resource and"
                            + " compiles a new Schema for every message, which is slow but picks up changes of the resource."
                            + " A shared schema can be reloaded with the JMX operation clearCachedSchema.")
    private boolean useSharedSchema = true;
    @UriParam(label = "advanced",
              description = "A custom org.w3c.dom.ls.LSResourceResolver that the SchemaFactory uses to load the schemas that"
                            + " the schema refers to with xs:import, xs:include and xs:redefine. It is used only to compile the"
                            + " schema, not to validate the messages. Takes precedence over resourceResolverFactory. Not used"
                            + " when schemaFactory is set.")
    private LSResourceResolver resourceResolver;
    @UriParam(label = "advanced",
              description = "A factory that creates the LSResourceResolver of this endpoint from the CamelContext and the"
                            + " resourceUri, so that the resolver can load the imported and included schemas relative to the"
                            + " location of the schema. The default factory resolves a schemaLocation relative to the folder"
                            + " of resourceUri and loads it the same way as resourceUri (a schemaLocation that already has a"
                            + " scheme — such as http:, https:, file:, classpath: or ref: — is used as-is). When not set, the"
                            + " factory of the component is used. Not used when resourceResolver or schemaFactory is set.")
    private ValidatorResourceResolverFactory resourceResolverFactory;
    @UriParam(defaultValue = "true",
              description = "Whether to fail with a NoXmlBodyValidationException when the message body is null. When false,"
                            + " a null body is not validated and the message passes. Not used when headerName is set.")
    private boolean failOnNullBody = true;
    @UriParam(defaultValue = "true",
              description = "Whether to fail with a NoXmlHeaderValidationException when headerName is set and the header is"
                            + " missing or null. When false, the message passes without validation. When the header value is"
                            + " present but cannot be converted to a javax.xml.transform.Source, the same rule applies: when"
                            + " true it fails with an ExpectedBodyTypeException; when false the message passes."
                            + " Not used when headerName is not set.")
    private boolean failOnNullHeader = true;
    @UriParam(description = "The name of the header to validate instead of the message body. The header can hold the same"
                            + " types as the body: text, bytes, a stream, a file, a DOM or another javax.xml.transform.Source."
                            + " The body is then not validated.")
    private String headerName;

    /**
     * We need a one-to-one relation between endpoint and schema reader in order to be able to clear the cached schema
     * in the schema reader. See method {@link #clearCachedSchema}.
     */
    private final SchemaReader schemaReader;
    private volatile boolean schemaReaderConfigured;

    public ValidatorEndpoint() {
        schemaReader = new SchemaReader();
    }

    public ValidatorEndpoint(String endpointUri, Component component, String resourceUri) {
        super(endpointUri, component);
        this.resourceUri = resourceUri;
        schemaReader = new SchemaReader(getCamelContext(), resourceUri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @ManagedOperation(description = "Clears the cached schema, forcing to re-load the schema on next request")
    public void clearCachedSchema() {
        // will cause to reload the schema
        schemaReader.setSchema(null);
    }

    @Override
    public Producer createProducer() throws Exception {
        if (!schemaReaderConfigured) {
            if (resourceResolver != null) {
                schemaReader.setResourceResolver(resourceResolver);
            } else if (resourceResolverFactory != null) {
                resourceResolver = resourceResolverFactory.createResourceResolver(getCamelContext(), resourceUri);
                // set the created resource resolver to the resourceResolver variable, so that it can
                // be accessed by the endpoint
                schemaReader.setResourceResolver(resourceResolver);
            } else {
                schemaReader.setResourceResolver(
                        new DefaultValidatorResourceResolverFactory().createResourceResolver(getCamelContext(), resourceUri));
            }
            schemaReader.setSchemaLanguage(getSchemaLanguage());
            schemaReader.setSchemaFactory(getSchemaFactory());

            // force loading of schema at create time otherwise concurrent
            // processing could cause thread safe issues for the
            // javax.xml.validation.SchemaFactory
            schemaReader.loadSchema();

            // configure only once
            schemaReaderConfigured = true;
        }

        ValidatingProcessor validator = new ValidatingProcessor(schemaReader);
        configureValidator(validator);

        return new ValidatorProducer(this, validator);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Cannot consume from validator");
    }

    protected void configureValidator(ValidatingProcessor validator) throws Exception {
        validator.setErrorHandler(getErrorHandler());
        validator.setUseSharedSchema(isUseSharedSchema());
        validator.setFailOnNullBody(isFailOnNullBody());
        validator.setFailOnNullHeader(isFailOnNullHeader());
        validator.setHeaderName(getHeaderName());
    }

    public String getResourceUri() {
        return resourceUri;
    }

    /**
     * The location of the XML schema to validate against. Without a prefix, the resource is loaded from the classpath;
     * use file: for the file system, http: or https: for a remote URL, or ref: for a String bean in the Registry that
     * holds the schema. The schema is read and compiled when the producer is created, so a missing or invalid schema
     * fails then.
     */
    public void setResourceUri(String resourceUri) {
        this.resourceUri = resourceUri;
    }

    public String getSchemaLanguage() {
        return schemaLanguage;
    }

    /**
     * The schema language, as the namespace URI that SchemaFactory.newInstance() looks up a
     * javax.xml.validation.SchemaFactory for. The JDK supports only W3C XML Schema (http://www.w3.org/2001/XMLSchema);
     * another language, such as RELAX NG, needs a SchemaFactory implementation for it on the classpath. Not used when
     * schemaFactory is set.
     */
    public void setSchemaLanguage(String schemaLanguage) {
        this.schemaLanguage = schemaLanguage;
    }

    public SchemaFactory getSchemaFactory() {
        return schemaFactory;
    }

    /**
     * A custom javax.xml.validation.SchemaFactory to compile the schema with. By default, Camel creates one for
     * schemaLanguage, sets the resource resolver on it and sets its accessExternalDTD and accessExternalSchema
     * properties to empty, so the schema can load other schemas only through the resource resolver. When a custom
     * SchemaFactory is set, Camel uses it as-is: it sets neither the resource resolver nor the accessExternalDTD or
     * accessExternalSchema properties. The Validator of each message gets accessExternalDTD and accessExternalSchema
     * set to empty in both cases, so a message cannot load an external DTD or external entity (unless the global option
     * CamelXmlValidatorAccessExternalDTD is true, which turns off all these restrictions).
     */
    public void setSchemaFactory(SchemaFactory schemaFactory) {
        this.schemaFactory = schemaFactory;
    }

    public ValidatorErrorHandler getErrorHandler() {
        return errorHandler;
    }

    /**
     * A custom org.apache.camel.support.processor.validation.ValidatorErrorHandler, a SAX ErrorHandler that collects
     * the warnings and errors that the Validator reports, and then decides in handleErrors() whether the message fails.
     * Camel creates a new instance of its class for each message with the public no-argument constructor, so the state
     * of the configured instance is not used. The default, DefaultValidationErrorHandler, throws a
     * SchemaValidationException when there is an error or a fatal error; warnings do not fail the message. XML that is
     * not well-formed always fails with a SchemaValidationException.
     */
    public void setErrorHandler(ValidatorErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
    }

    public boolean isUseSharedSchema() {
        return useSharedSchema;
    }

    /**
     * Whether to compile the schema once and share the javax.xml.validation.Schema instance between all messages (a
     * Schema is thread-safe). When false, Camel reads the schema resource and compiles a new Schema for every message,
     * which is slow but picks up changes of the resource. A shared schema can be reloaded with the JMX operation
     * clearCachedSchema.
     */
    public void setUseSharedSchema(boolean useSharedSchema) {
        this.useSharedSchema = useSharedSchema;
    }

    public LSResourceResolver getResourceResolver() {
        return resourceResolver;
    }

    /**
     * A custom org.w3c.dom.ls.LSResourceResolver that the SchemaFactory uses to load the schemas that the schema refers
     * to with xs:import, xs:include and xs:redefine. It is used only to compile the schema, not to validate the
     * messages. Takes precedence over resourceResolverFactory. Not used when schemaFactory is set.
     */
    public void setResourceResolver(LSResourceResolver resourceResolver) {
        this.resourceResolver = resourceResolver;
    }

    public ValidatorResourceResolverFactory getResourceResolverFactory() {
        return resourceResolverFactory;
    }

    /**
     * A factory that creates the LSResourceResolver of this endpoint from the CamelContext and the resourceUri, so that
     * the resolver can load the imported and included schemas relative to the location of the schema. The default
     * factory resolves a schemaLocation relative to the folder of resourceUri and loads it the same way as resourceUri
     * (a schemaLocation that already has a scheme — such as http:, https:, file:, classpath: or ref: — is used as-is).
     * When not set, the factory of the component is used. Not used when resourceResolver or schemaFactory is set.
     */
    public void setResourceResolverFactory(ValidatorResourceResolverFactory resourceResolverFactory) {
        this.resourceResolverFactory = resourceResolverFactory;
    }

    public boolean isFailOnNullBody() {
        return failOnNullBody;
    }

    /**
     * Whether to fail with a NoXmlBodyValidationException when the message body is null. When false, a null body is not
     * validated and the message passes. The option also decides what happens to a body (or, with headerName, a header)
     * that cannot be converted to a javax.xml.transform.Source: when true, it fails with an ExpectedBodyTypeException;
     * when false, it is validated as an empty document and passes. Not used when headerName is set.
     */
    public void setFailOnNullBody(boolean failOnNullBody) {
        this.failOnNullBody = failOnNullBody;
    }

    public boolean isFailOnNullHeader() {
        return failOnNullHeader;
    }

    /**
     * Whether to fail with a NoXmlHeaderValidationException when headerName is set and the header is missing or null.
     * When false, the message passes without validation. When the header value is present but cannot be converted to a
     * javax.xml.transform.Source, the same rule applies: when true it fails with an ExpectedBodyTypeException; when
     * false the message passes. Not used when headerName is not set.
     */
    public void setFailOnNullHeader(boolean failOnNullHeader) {
        this.failOnNullHeader = failOnNullHeader;
    }

    public String getHeaderName() {
        return headerName;
    }

    /**
     * The name of the header to validate instead of the message body. The header can hold the same types as the body:
     * text, bytes, a stream, a file, a DOM or another javax.xml.transform.Source. The body is then not validated.
     */
    public void setHeaderName(String headerName) {
        this.headerName = headerName;
    }
}
