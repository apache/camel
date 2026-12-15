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
package org.apache.camel.component.jte;

import java.nio.file.Path;
import java.util.Map;

import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component("jte")
public class JteComponent extends DefaultComponent {

    private static final Logger LOG = LoggerFactory.getLogger(JteComponent.class);

    private JteCodeResolver codeResolver;
    private TemplateEngine templateEngine;

    @Metadata(defaultValue = "jte-classes",
              description = "The directory where the jte TemplateEngine writes the Java source and class files of the"
                            + " templates it compiles, or, with preCompile=true, the directory it loads the precompiled"
                            + " template classes from. A relative path is resolved against the working directory of the"
                            + " JVM. With preCompile=false, the component deletes the compiled templates in this directory"
                            + " (the gg/jte/generated/ondemand subdirectory) when it starts and when it shuts down.")
    private String workDir = "jte-classes";
    @Metadata(description = "Whether the jte TemplateEngine uses templates that were precompiled at build time, such as"
                            + " with the jte Maven or Gradle plugin, instead of compiling each template the first time it is"
                            + " used. The precompiled classes (package gg.jte.generated.precompiled) are loaded from the"
                            + " workDir directory or the classpath of the application. In this mode the template sources"
                            + " are not read: the endpoint resourceUri is only the name of the template, and the"
                            + " CamelJteTemplate header is ignored.")
    private boolean preCompile;
    @Metadata(defaultValue = "Plain",
              description = "The jte ContentType of all the templates of the component. Plain writes the output of the"
                            + " template expressions as it is. Html makes the TemplateEngine check the HTML of the templates"
                            + " when it compiles them, and escape the output of each template expression for the HTML"
                            + " context it is in, such as element text or an attribute value. With preCompile=true, use the"
                            + " ContentType that the templates were precompiled with.")
    private ContentType contentType = ContentType.Plain;
    @Metadata(defaultValue = "true", description = "Sets whether to use resource content cache or not")
    private boolean contentCache = true;
    @Metadata(description = "Whether the producer reads the CamelJteResourceUri, CamelJteTemplate and CamelJteDataModel"
                            + " headers. If false, the producer ignores all three headers. jte compiles a template to Java"
                            + " code, so a template from the CamelJteTemplate header can run any Java code in the JVM, and"
                            + " the CamelJteResourceUri header can name any resource, such as a file, an http URL or a bean."
                            + " Enable it only when the route sets these headers, not a message sender.")
    private boolean allowTemplateFromHeader;
    @Metadata(description = "Sets whether the context map should allow access to all details. By default only the "
                            + "message body and headers can be accessed. This option can be enabled for full access "
                            + "to the current Exchange and CamelContext. Doing so imposes a potential security risk as "
                            + "this opens access to the full power of CamelContext API.")
    private boolean allowContextMapAll;

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        JteEndpoint endpoint = new JteEndpoint(uri, this, remaining);
        endpoint.setAllowTemplateFromHeader(allowTemplateFromHeader);
        endpoint.setAllowContextMapAll(allowContextMapAll);
        endpoint.setContentCache(contentCache);

        setProperties(endpoint, parameters);

        // if its a http resource then append any remaining parameters and update the resource uri
        if (ResourceHelper.isHttpUri(remaining)) {
            remaining = ResourceHelper.appendParameters(remaining, parameters);
            endpoint.setResourceUri(remaining);
        }

        return endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        Path dir = Path.of(workDir);
        if (preCompile) {
            LOG.info("Using pre-compiling JTE templates: {}", workDir);
            templateEngine
                    = TemplateEngine.createPrecompiled(dir, contentType, getCamelContext().getApplicationContextClassLoader());
        } else {
            LOG.info("Using runtime compiled JTE templates: {}", workDir);
            codeResolver = new JteCodeResolver(getCamelContext());
            templateEngine = TemplateEngine.create(codeResolver, dir, contentType,
                    getCamelContext().getApplicationContextClassLoader());
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();

        if (templateEngine != null) {
            templateEngine.cleanAll();
        }
    }

    public TemplateEngine getTemplateEngine() {
        return templateEngine;
    }

    public JteCodeResolver getCodeResolver() {
        return codeResolver;
    }

    public String getWorkDir() {
        return workDir;
    }

    /**
     * The directory where the jte TemplateEngine writes the Java source and class files of the templates it compiles,
     * or, with preCompile=true, the directory it loads the precompiled template classes from. A relative path is
     * resolved against the working directory of the JVM. With preCompile=false, the component deletes the compiled
     * templates in this directory (the gg/jte/generated/ondemand subdirectory) when it starts and when it shuts down.
     */
    public void setWorkDir(String workDir) {
        this.workDir = workDir;
    }

    public boolean isPreCompile() {
        return preCompile;
    }

    /**
     * Whether the jte TemplateEngine uses templates that were precompiled at build time, such as with the jte Maven or
     * Gradle plugin, instead of compiling each template the first time it is used. The precompiled classes (package
     * gg.jte.generated.precompiled) are loaded from the workDir directory or the classpath of the application. In this
     * mode the template sources are not read: the endpoint resourceUri is only the name of the template, and the
     * CamelJteTemplate header is ignored.
     */
    public void setPreCompile(boolean preCompile) {
        this.preCompile = preCompile;
    }

    public ContentType getContentType() {
        return contentType;
    }

    /**
     * The jte ContentType of all the templates of the component. Plain writes the output of the template expressions as
     * it is. Html makes the TemplateEngine check the HTML of the templates when it compiles them, and escape the output
     * of each template expression for the HTML context it is in, such as element text or an attribute value. With
     * preCompile=true, use the ContentType that the templates were precompiled with.
     */
    public void setContentType(ContentType contentType) {
        this.contentType = contentType;
    }

    public boolean isContentCache() {
        return contentCache;
    }

    /**
     * Sets whether to use resource content cache or not
     */
    public void setContentCache(boolean contentCache) {
        this.contentCache = contentCache;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the producer reads the CamelJteResourceUri, CamelJteTemplate and CamelJteDataModel headers. If false, the
     * producer ignores all three headers. jte compiles a template to Java code, so a template from the CamelJteTemplate
     * header can run any Java code in the JVM, and the CamelJteResourceUri header can name any resource, such as a
     * file, an http URL or a bean. Enable it only when the route sets these headers, not a message sender.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isAllowContextMapAll() {
        return allowContextMapAll;
    }

    /**
     * Sets whether the context map should allow access to all details. By default only the message body and headers can
     * be accessed. This option can be enabled for full access to the current Exchange and CamelContext. Doing so
     * imposes a potential security risk as this opens access to the full power of CamelContext API.
     */
    public void setAllowContextMapAll(boolean allowContextMapAll) {
        this.allowContextMapAll = allowContextMapAll;
    }

}
