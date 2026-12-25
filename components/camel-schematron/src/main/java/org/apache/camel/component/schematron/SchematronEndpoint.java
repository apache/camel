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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.net.URL;

import javax.xml.XMLConstants;
import javax.xml.transform.Templates;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.URIResolver;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.schematron.constant.Constants;
import org.apache.camel.component.schematron.exception.SchematronConfigException;
import org.apache.camel.component.schematron.processor.ClassPathURIResolver;
import org.apache.camel.component.schematron.processor.TemplatesFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.schematron.constant.Constants.LINE_NUMBERING;
import static org.apache.camel.component.schematron.constant.Constants.SAXON_TRANSFORMER_FACTORY_CLASS_NAME;

/**
 * Validate XML payloads against ISO Schematron rules and report the result in SVRL.
 */
@UriEndpoint(firstVersion = "2.15.0", scheme = "schematron", title = "Schematron", syntax = "schematron:path",
             remote = false, producerOnly = true, category = { Category.VALIDATION },
             headersClass = SchematronConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                  format = "xml",
                                  description = "The XML to validate: text, bytes, a stream, a file, a DOM or another"
                                                + " javax.xml.transform.Source. A Map or another POJO is read as its"
                                                + " toString(): marshal it first; no body fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged: the CamelSchematronValidationStatus header is SUCCESS or FAILED,"
                                                 + " and CamelSchematronValidationReport holds the SVRL report. With abort, a"
                                                 + " failed assert throws a SchematronValidationException"))
public class SchematronEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(SchematronEndpoint.class);

    private TransformerFactory transformerFactory;

    @UriPath(description = "The location of the Schematron rules file, which is compiled to XSLT once, when the endpoint"
                           + " starts. It is loaded from the classpath by default; use the file:, http: or ref: prefix for"
                           + " another location. When it cannot be loaded that way, it is read as a path in the file system."
                           + " Not used when the rules option is set.")
    @Metadata(required = true, supportFileReference = true)
    private String path;
    @UriParam(description = "Whether to throw a SchematronValidationException, which fails the exchange, when the SVRL"
                            + " report has a failed assert (svrl:failed-assert). By default, the validation status and the"
                            + " report are set as headers and routing continues. The headers are also set when the exception"
                            + " is thrown. A successful report (svrl:successful-report) is not a failure.")
    private boolean abort;
    @UriParam(description = "The compiled Schematron rules to use instead of loading the rules from the path: a"
                            + " javax.xml.transform.Templates of the XSLT stylesheet that the ISO Schematron pipeline produces"
                            + " from the rules, which must output an SVRL report.")
    private Templates rules;
    @UriParam(label = "advanced",
              description = "A custom javax.xml.transform.URIResolver that resolves the files referenced by the rules, such"
                            + " as sch:include, when the rules are compiled. The component first looks up each URI among the"
                            + " ISO Schematron XSLT stylesheets it ships, and calls this resolver for the others, with the"
                            + " location of the rules as the base URI. Without this resolver, an sch:include of another file"
                            + " fails, as the hardened XSLT transformer refuses to load external files.")
    private URIResolver uriResolver;
    private volatile boolean rulesLoadedFromPath;

    public SchematronEndpoint() {
    }

    public SchematronEndpoint(String uri, String path, SchematronComponent component) {
        super(uri, component);
        this.path = path;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new SchematronProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer is not implemented for this component");
    }

    public String getPath() {
        return path;
    }

    /**
     * The location of the Schematron rules file, which is compiled to XSLT once, when the endpoint starts. It is loaded
     * from the classpath by default; use the file:, http: or ref: prefix for another location. When it cannot be loaded
     * that way, it is read as a path in the file system. Not used when the rules option is set.
     */
    public void setPath(String path) {
        this.path = path;
    }

    /**
     * Whether to throw a SchematronValidationException, which fails the exchange, when the SVRL report has a failed
     * assert (svrl:failed-assert). By default, the validation status and the report are set as headers and routing
     * continues. The headers are also set when the exception is thrown. A successful report (svrl:successful-report) is
     * not a failure.
     */
    public void setAbort(boolean abort) {
        this.abort = abort;
    }

    public boolean isAbort() {
        return abort;
    }

    public Templates getRules() {
        return rules;
    }

    /**
     * The compiled Schematron rules to use instead of loading the rules from the path: a javax.xml.transform.Templates
     * of the XSLT stylesheet that the ISO Schematron pipeline produces from the rules, which must output an SVRL
     * report.
     */
    public void setRules(Templates rules) {
        this.rules = rules;
    }

    /**
     * A custom javax.xml.transform.URIResolver that resolves the files referenced by the rules, such as sch:include,
     * when the rules are compiled. The component first looks up each URI among the ISO Schematron XSLT stylesheets it
     * ships, and calls this resolver for the others, with the location of the rules as the base URI. Without this
     * resolver, an sch:include of another file fails, as the hardened XSLT transformer refuses to load external files.
     */
    public void setUriResolver(URIResolver uriResolver) {
        this.uriResolver = uriResolver;
    }

    public URIResolver getUriResolver() {
        return uriResolver;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (transformerFactory == null) {
            createTransformerFactory();
        }

        if (rules == null) {
            try {
                // Attempt to read the schematron rules from the class path first.
                LOG.debug("Reading schematron rules from class path {}", path);
                Resource resource = ResourceHelper.resolveMandatoryResource(getCamelContext(), path);
                InputStream schRules = resource.getInputStream();
                if (schRules == null) {
                    throw new FileNotFoundException("Cannot find resource: " + path);
                }
                try {
                    rules = TemplatesFactory.newInstance().getTemplates(schRules, systemIdOf(resource), transformerFactory);
                } finally {
                    IOHelper.close(schRules);
                }
            } catch (Exception classPathException) {
                // Attempts from the file system.
                LOG.debug("Error loading schematron rules from class path, attempting file system {}", path);
                File file = new File(path);
                try (InputStream schRules = FileUtils.openInputStream(file)) {
                    rules = TemplatesFactory.newInstance().getTemplates(schRules, file.toURI().toString(),
                            transformerFactory);
                } catch (FileNotFoundException e) {
                    LOG.debug("Schematron rules not found in the file system {}", path);
                    throw classPathException; // Can be more meaningful, for example, xslt compilation error.
                }
            }

            // rules not found in class path nor in file system.
            if (rules == null) {
                LOG.error("Failed to load schematron rules {}", path);
                throw new SchematronConfigException("Failed to load schematron rules: " + path);
            }
            rulesLoadedFromPath = true;
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        // compile the rules again when the endpoint starts again, to pick up a changed rules file
        if (rulesLoadedFromPath) {
            rules = null;
            rulesLoadedFromPath = false;
        }
    }

    /**
     * The URI of the rules resource, which is the base URI of the files that the rules include, or null if it has none
     */
    private static String systemIdOf(Resource resource) {
        try {
            URL url = resource.getURL();
            return url != null ? url.toExternalForm() : null;
        } catch (Exception e) {
            LOG.debug("Cannot compute the URL of the schematron rules {}", resource.getLocation(), e);
            return null;
        }
    }

    private void createTransformerFactory() throws ClassNotFoundException, TransformerConfigurationException {
        // provide the class loader of this component to work in OSGi environments
        Class<TransformerFactory> factoryClass
                = getCamelContext().getClassResolver().resolveMandatoryClass(SAXON_TRANSFORMER_FACTORY_CLASS_NAME,
                        TransformerFactory.class, SchematronComponent.class.getClassLoader());

        LOG.debug("Using TransformerFactoryClass {}", factoryClass);
        transformerFactory = getCamelContext().getInjector().newInstance(factoryClass);
        // Harden the rules-compilation factory against XXE / external resource access, consistent with the
        // SAXParserFactory hardening in SchematronProcessorFactory. The ISO skeleton stylesheets are resolved
        // from the classpath via the URIResolver set below, so legitimate rule compilation is unaffected.
        transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        transformerFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        transformerFactory.setURIResolver(new ClassPathURIResolver(Constants.SCHEMATRON_TEMPLATES_ROOT_DIR, this.uriResolver));
        transformerFactory.setAttribute(LINE_NUMBERING, true);
    }

}
