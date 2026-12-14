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
package org.apache.camel.maven.packaging;

import java.util.Map;

import javax.inject.Inject;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProjectHelper;
import org.codehaus.plexus.build.BuildContext;

/**
 * Used by Apache Camel project itself - do NOT use as end user.
 */
@Mojo(name = "generate", threadSafe = true, requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME,
      defaultPhase = LifecyclePhase.PROCESS_CLASSES)
public class GenerateMojo extends AbstractGenerateMojo {

    /**
     * Whether the build fails when an option or header takes its description from Javadoc instead of the description of
     * its annotation (CAMEL-28308). A module turns this on, as a property in its pom.xml, once all its descriptions are
     * in the annotations.
     */
    @Parameter(property = OptionDocsReport.STRICT_PROPERTY, defaultValue = "false")
    protected boolean optionDocsStrict;
    /**
     * Whether to list each option and header that takes its description from Javadoc, and those whose annotation and
     * Javadoc have different texts (CAMEL-28308). The files are then generated also when nothing changed.
     */
    @Parameter(property = OptionDocsReport.REPORT_PROPERTY, defaultValue = "false")
    protected boolean optionDocsReport;
    /**
     * Whether to write the description of each option, as its annotation has it, into the Javadoc of its setter, fluent
     * builder method or header constant (CAMEL-28308).
     */
    @Parameter(property = OptionDocsReport.JAVADOC_PROPERTY, defaultValue = "false")
    protected boolean optionDocsJavadoc;
    /**
     * Whether a setter, fluent builder method or header constant without Javadoc gets one, when
     * {@code optionDocsJavadoc} is enabled.
     */
    @Parameter(property = OptionDocsReport.JAVADOC_ADD_PROPERTY, defaultValue = "false")
    protected boolean optionDocsJavadocAdd;

    @Inject
    public GenerateMojo(MavenProjectHelper projectHelper, BuildContext buildContext) {
        super(projectHelper, buildContext);
    }

    protected void doExecute() throws MojoFailureException, MojoExecutionException {
        // jandex
        invoke(PackageJandexMojo.class);
        Map<String, Object> optionDocs = Map.of("optionDocsStrict", optionDocsStrict, "optionDocsReport", optionDocsReport,
                "optionDocsJavadoc", optionDocsJavadoc, "optionDocsJavadocAdd", optionDocsJavadocAdd);
        // generate model json schema
        invoke(SchemaGeneratorMojo.class, optionDocs);
        // generate-type-converter-loader
        invoke(TypeConverterLoaderGeneratorMojo.class);
        // generate-spi
        invoke(SpiGeneratorMojo.class);
        // generate-jaxb-list
        invoke(PackageJaxbMojo.class);
        // generate-eips-list
        invoke(PackageModelMojo.class);
        // generate-endpoint-schema
        invoke(EndpointSchemaGeneratorMojo.class, optionDocs);
        // generate endpoint-uri-factory
        invoke(GenerateEndpointUriFactoryMojo.class);
        // generate configurer
        invoke(GenerateConfigurerMojo.class);
        // generate invoke-on-header
        invoke(GenerateInvokeOnHeaderMojo.class);
        // generate data-type-transformer
        invoke(GenerateDataTypeTransformerMojo.class);
        // generate pojo-beans
        invoke(GeneratePojoBeanMojo.class);
        // generate api-reference
        invoke(GenerateApiReferenceMojo.class);
        // generate dev-console
        invoke(GenerateDevConsoleMojo.class);
        // prepare-components
        invoke(PrepareComponentMojo.class);
        // prepare-main
        invoke(PrepareCamelMainMojo.class);
        // prepare-main-doc
        invoke(PrepareCamelMainDocMojo.class);
        // generate-xml-parser
        invoke(ModelXmlParserGeneratorMojo.class);
        // generate-legal
        invoke(PackageLegalMojo.class);
        // validate-components
        invoke(ValidateComponentMojo.class);
        // update-readme
        invoke(UpdateReadmeMojo.class);
        // santity-check
        invoke(SanityCheckGeneratedClassesMojo.class);
    }

    @Override
    protected String incrementalData() {
        // a module that turns on strict or the Javadoc is checked at once, not at the next change of a file
        StringBuilder sb = new StringBuilder();
        if (optionDocsStrict) {
            sb.append(OptionDocsReport.STRICT_PROPERTY).append("=true\n");
        }
        if (optionDocsJavadoc) {
            sb.append(OptionDocsReport.JAVADOC_PROPERTY).append("=true\n");
        }
        if (optionDocsJavadocAdd) {
            sb.append(OptionDocsReport.JAVADOC_ADD_PROPERTY).append("=true\n");
        }
        return sb.toString();
    }

    @Override
    protected boolean alwaysExecute() {
        return optionDocsReport;
    }

}
