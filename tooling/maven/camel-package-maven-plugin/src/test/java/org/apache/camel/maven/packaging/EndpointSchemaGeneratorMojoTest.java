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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.apache.camel.maven.packaging.endpoint.SomeApiWithBooleanOptions;
import org.apache.camel.maven.packaging.endpoint.SomeApiWithOptionalOnTheField;
import org.apache.camel.maven.packaging.endpoint.SomeApiWithOptionalPerMethod;
import org.apache.camel.maven.packaging.endpoint.SomeApiWithoutParameters;
import org.apache.camel.maven.packaging.endpoint.SomeComponentWithBooleanOptions;
import org.apache.camel.maven.packaging.endpoint.SomeComponentWithOptionDocs;
import org.apache.camel.maven.packaging.endpoint.SomeComponentsWithConfigurationSetter;
import org.apache.camel.maven.packaging.endpoint.SomeEndpoint;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointExtendingBodyTypes;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointUsingEnumConstants;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointUsingEnumConstantsByField;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointUsingEnumConstantsByMethod;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointUsingInterfaceConstants;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithBadBodyTypes;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithBadExpressionOption;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithBadHeaders;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithBodyTypes;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithBooleanOptions;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithEnumStyleBodyTypes;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithExpressionOptions;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithFilter;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithHeaderClassHierarchy;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithHeaderInterfaceHierarchy;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithJavadocAsDescription;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithOptionDocs;
import org.apache.camel.maven.packaging.endpoint.SomeEndpointWithoutHeaders;
import org.apache.camel.maven.packaging.endpoint.SomeExtendingEndpoint;
import org.apache.camel.maven.packaging.endpoint.SomeInternalRemoteEndpoint;
import org.apache.camel.maven.packaging.endpoint.SomeSharedComponent;
import org.apache.camel.maven.packaging.endpoint.SomeSharedConfiguration;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.tooling.model.ApiMethodModel;
import org.apache.camel.tooling.model.ApiModel;
import org.apache.camel.tooling.model.BaseOptionModel;
import org.apache.camel.tooling.model.BodyTypeModel;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.ComponentModel.EndpointHeaderModel;
import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.util.json.JsonObject;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The unit test of {@link EndpointSchemaGeneratorMojo}.
 */
class EndpointSchemaGeneratorMojoTest {

    private final EndpointSchemaGeneratorMojo mojo = new EndpointSchemaGeneratorMojo();
    private final ComponentModel model = new ComponentModel();

    @BeforeEach
    void init() throws Exception {
        mojo.sourceRoots = List.of(
                Paths.get(EndpointSchemaGeneratorMojoTest.class.getResource("/").toURI())
                        .resolve("../../src/test/java/"));
        mojo.project = new MavenProject();
    }

    @ParameterizedTest
    @ValueSource(classes = {
            SomeEndpoint.class, SomeEndpointUsingEnumConstants.class, SomeEndpointUsingInterfaceConstants.class })
    void testCanRetrieveMetadataOfHeaders(Class<?> clazz) {
        UriEndpoint endpoint = clazz.getAnnotation(UriEndpoint.class);
        mojo.addEndpointHeaders(model, endpoint, "some");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(3, endpointHeaders.size());
        // Full
        EndpointHeaderModel headerFull = endpointHeaders.get(0);
        assertEquals("header", headerFull.getKind());
        assertEquals("KEY_FULL", headerFull.getName());
        assertEquals("key full desc", headerFull.getDescription());
        assertEquals("my display name", headerFull.getDisplayName());
        assertEquals("org.apache.camel.maven.packaging.endpoint.SomeEndpoint$MyEnum", headerFull.getJavaType());
        assertTrue(headerFull.isRequired());
        assertEquals("VAL1", headerFull.getDefaultValue());
        assertTrue(headerFull.isDeprecated());
        assertEquals("my deprecated note", headerFull.getDeprecationNote());
        assertTrue(headerFull.isSecret());
        assertEquals("my label", headerFull.getLabel());
        assertEquals(3, headerFull.getEnums().size());
        assertEquals("my label", headerFull.getGroup());
        assertEquals(String.format("%s#%s", endpoint.headersClass().getName(), headerFull.getName()),
                headerFull.getConstantName());
        // Empty
        EndpointHeaderModel headerEmpty = endpointHeaders.get(1);
        assertEquals("header", headerEmpty.getKind());
        assertEquals("KEY_EMPTY", headerEmpty.getName());
        assertTrue(headerEmpty.getDescription().isEmpty());
        assertTrue(headerEmpty.getDisplayName().isEmpty());
        assertTrue(headerEmpty.getJavaType().isEmpty());
        assertFalse(headerEmpty.isRequired());
        assertInstanceOf(String.class, headerEmpty.getDefaultValue());
        assertTrue(((String) headerEmpty.getDefaultValue()).isEmpty());
        assertFalse(headerEmpty.isDeprecated());
        assertTrue(headerEmpty.getDeprecationNote().isEmpty());
        assertFalse(headerEmpty.isSecret());
        assertTrue(headerEmpty.getLabel().isEmpty());
        assertNull(headerEmpty.getEnums());
        assertEquals("common", headerEmpty.getGroup());
        assertEquals(String.format("%s#%s", endpoint.headersClass().getName(), headerEmpty.getName()),
                headerEmpty.getConstantName());
        // Empty with Javadoc as description
        EndpointHeaderModel headerEmptyWithJavadoc = endpointHeaders.get(2);
        assertEquals("header", headerEmptyWithJavadoc.getKind());
        assertEquals("KEY_EMPTY_WITH_JAVA_DOC", headerEmptyWithJavadoc.getName());
        assertEquals("Some description", headerEmptyWithJavadoc.getDescription());
        assertTrue(headerEmptyWithJavadoc.getDisplayName().isEmpty());
        assertTrue(headerEmptyWithJavadoc.getJavaType().isEmpty());
        assertFalse(headerEmptyWithJavadoc.isRequired());
        assertInstanceOf(String.class, headerEmptyWithJavadoc.getDefaultValue());
        assertTrue(((String) headerEmptyWithJavadoc.getDefaultValue()).isEmpty());
        assertFalse(headerEmptyWithJavadoc.isDeprecated());
        assertTrue(headerEmptyWithJavadoc.getDeprecationNote().isEmpty());
        assertFalse(headerEmptyWithJavadoc.isSecret());
        assertTrue(headerEmptyWithJavadoc.getLabel().isEmpty());
        assertNull(headerEmptyWithJavadoc.getEnums());
        assertEquals("common", headerEmptyWithJavadoc.getGroup());
        assertEquals(String.format("%s#%s", endpoint.headersClass().getName(), headerEmptyWithJavadoc.getName()),
                headerEmptyWithJavadoc.getConstantName());
    }

    @Test
    void testHeadersNotProperlyDefinedAreIgnored() {
        mojo.addEndpointHeaders(model, SomeEndpointWithBadHeaders.class.getAnnotation(UriEndpoint.class), "some");
        assertEquals(0, model.getEndpointHeaders().size());
    }

    @Test
    void testInternalEndpointMustNotBeRemote() {
        UriEndpoint endpoint = SomeInternalRemoteEndpoint.class.getAnnotation(UriEndpoint.class);
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> mojo.findComponentProperties(endpoint, SomeInternalRemoteEndpoint.class, "some", "some", null, null,
                        null));
        assertTrue(e.getMessage().contains("needs remote = false"), e.getMessage());
    }

    @Test
    void testEndpointWithoutHeadersAreIgnored() {
        mojo.addEndpointHeaders(model, SomeEndpointWithoutHeaders.class.getAnnotation(UriEndpoint.class), "some");
        assertEquals(0, model.getEndpointHeaders().size());
    }

    @Test
    void testEndpointWithFilterKeepOnlyApplicableHeaders() {
        mojo.addEndpointHeaders(model, SomeEndpointWithFilter.class.getAnnotation(UriEndpoint.class), "some");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(2, endpointHeaders.size());
        for (int i = 0; i < endpointHeaders.size(); i++) {
            EndpointHeaderModel headerEmpty = endpointHeaders.get(i);
            assertEquals("header", headerEmpty.getKind());
            assertEquals(String.format("keep-%d", i + 1), headerEmpty.getName());
        }
    }

    @Test
    void testEndpointWithCleanedJavadocAsDescription() {
        mojo.addEndpointHeaders(model, SomeEndpointWithJavadocAsDescription.class.getAnnotation(UriEndpoint.class), "some");
        mojo.enhanceComponentModel(model, null, "", "");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(1, endpointHeaders.size());
        EndpointHeaderModel headerEmpty = endpointHeaders.get(0);
        assertEquals("header", headerEmpty.getKind());
        assertEquals("no-description", headerEmpty.getName());
        assertEquals("Some description about NO_DESCRIPTION.", headerEmpty.getDescription());
    }

    @Test
    void testHeaderWithJavadocAsDescriptionIsReported() {
        mojo.addEndpointHeaders(model, SomeEndpointWithJavadocAsDescription.class.getAnnotation(UriEndpoint.class), "some");
        assertEquals(1, mojo.optionDocs.javadocOnlyCount());
        MojoFailureException e = assertThrows(MojoFailureException.class,
                () -> mojo.optionDocs.complete(new SystemStreamLog(), true, false));
        assertTrue(e.getMessage().contains(SomeEndpointWithJavadocAsDescription.class.getName() + ": header NO_DESCRIPTION"),
                e.getMessage());
    }

    @Test
    void testOnlyHeaderWithJavadocAsDescriptionIsReported() {
        mojo.optionDocsReport = true;
        mojo.addEndpointHeaders(model, SomeEndpoint.class.getAnnotation(UriEndpoint.class), "some");
        // KEY_FULL has its description in the annotation, KEY_EMPTY has none at all
        assertEquals(1, mojo.optionDocs.javadocOnlyCount());
        assertEquals(0, mojo.optionDocs.differentCount());
        MojoFailureException e = assertThrows(MojoFailureException.class,
                () -> mojo.optionDocs.complete(new SystemStreamLog(), true, false));
        assertTrue(e.getMessage().contains("header KEY_EMPTY_WITH_JAVA_DOC"), e.getMessage());
    }

    @Test
    void testEndpointOptionsWithJavadocAsDescriptionAreReported() {
        // CAMEL-28308: the description comes from the annotation, else from Javadoc, and the report says which
        mojo.findClassProperties(model, SomeEndpointWithOptionDocs.class, Set.of(), "", null, null, false);
        List<ComponentModel.EndpointOptionModel> options = model.getEndpointOptions();
        assertEquals("A path option described in the Javadoc of the field.", option(options, "javadocPath").getDescription());
        assertEquals("An option described in the Javadoc of the setter.", option(options, "javadocSetter").getDescription());
        assertEquals("Short text.", option(options, "differentText").getDescription());
        assertEquals(2, mojo.optionDocs.javadocOnlyCount());
        // the texts are only compared in report mode
        assertEquals(0, mojo.optionDocs.differentCount());

        MojoFailureException e = assertThrows(MojoFailureException.class,
                () -> mojo.optionDocs.complete(new SystemStreamLog(), true, false));
        String name = SomeEndpointWithOptionDocs.class.getName();
        assertTrue(e.getMessage().contains(name + ": javadocPath (" + name + "#javadocPath)"), e.getMessage());
        assertTrue(e.getMessage().contains(name + ": javadocSetter (" + name + "#setJavadocSetter)"), e.getMessage());
    }

    @Test
    void testEndpointOptionsWithDifferentTextsAreReported() {
        mojo.optionDocsReport = true;
        mojo.findClassProperties(model, SomeEndpointWithOptionDocs.class, Set.of(), "", null, null, false);
        assertEquals(2, mojo.optionDocs.javadocOnlyCount());
        // only differentText: sameText differs only by its period, and annotationOnly has no Javadoc
        assertEquals(1, mojo.optionDocs.differentCount());
    }

    @Test
    void testOptionFieldsWithJavadocAreReported() {
        // CAMEL-28308: the Javadoc of an option field is a second copy of the description of its annotation
        mojo.optionDocsStrict = true;
        mojo.findClassProperties(model, SomeEndpointWithOptionDocs.class, Set.of(), "", null, null, false);
        assertEquals(2, mojo.optionDocs.fieldJavadocCount());

        MojoFailureException e = assertThrows(MojoFailureException.class,
                () -> mojo.optionDocs.complete(new SystemStreamLog(), true, false));
        String name = SomeEndpointWithOptionDocs.class.getName();
        assertTrue(e.getMessage().contains("    " + name + "#fieldJavadoc"), e.getMessage());
        assertTrue(e.getMessage().contains("    " + name + "#javadocPath"), e.getMessage());
    }

    @Test
    void testOptionFieldsWithJavadocAreOnlyCheckedInStrictOrReportMode() {
        mojo.findClassProperties(model, SomeEndpointWithOptionDocs.class, Set.of(), "", null, null, false);
        assertEquals(0, mojo.optionDocs.fieldJavadocCount());
    }

    @Test
    void testSettersGetTheJavadocOfTheAnnotation() throws Exception {
        mojo.findClassProperties(model, SomeEndpointWithOptionDocs.class, Set.of(), "", null, null, false);
        Path file = mojo.sourceRoots.get(0).resolve(SomeEndpointWithOptionDocs.class.getName().replace('.', '/') + ".java");
        String out = mojo.optionJavadoc.update(Files.readString(file));
        assertTrue(out.contains("     * Short text.\n     */\n    public void setDifferentText("), out);
        assertFalse(out.contains("A longer and more complete text than the annotation has."), out);
        // the description of this option is the Javadoc itself
        assertTrue(
                out.contains(
                        "     * An option described in the Javadoc of the setter.\n     */\n    public void setJavadocSetter("),
                out);
        // a setter of a component without Javadoc gets one
        assertTrue(out.contains("    /**\n     * Only in the annotation.\n     */\n    public void setAnnotationOnly("), out);
    }

    @Test
    void testOptionsAndHeadersOfASharedModuleGetTheJavadocOfTheAnnotation() throws Exception {
        Indexer indexer = new Indexer();
        indexer.indexClass(SomeSharedComponent.class);
        indexer.indexClass(SomeSharedConfiguration.class);
        mojo.indexView = indexer.complete();
        mojo.optionDocsStrict = true;
        mojo.addModuleOptionJavadoc();

        String component = mojo.optionJavadoc.update(source(SomeSharedComponent.class));
        // a @Metadata field of a component is a component option
        assertTrue(component.contains(
                "    /**\n     * A component option of the shared module.\n     */\n    public void setComponentOption("),
                component);
        assertTrue(component.contains("    }\n\n    public void setSkipped("), component);

        String configuration = mojo.optionJavadoc.update(source(SomeSharedConfiguration.class));
        assertTrue(configuration.contains(
                "    /**\n     * An endpoint option of the shared module.\n     */\n    public void setEndpointOption("),
                configuration);
        // a String constant with @Metadata is a header
        assertTrue(configuration.contains(
                "    /**\n     * A header without Javadoc.\n     */\n    @Metadata(description = \"A header without Javadoc.\")"),
                configuration);
        assertFalse(configuration.contains("     * Not a header.\n"), configuration);
        // a @Metadata field of a class that is not a component is not an option
        assertFalse(configuration.contains("     * Not a component, so not an option.\n"), configuration);
        // the field with Javadoc fails the strict mode
        assertEquals(1, mojo.optionDocs.fieldJavadocCount());
    }

    private String source(Class<?> type) throws IOException {
        return Files.readString(mojo.sourceRoots.get(0).resolve(type.getName().replace('.', '/') + ".java"));
    }

    @Test
    void testComponentOptionWithJavadocAsDescriptionIsReported() {
        mojo.findComponentClassProperties(model, SomeComponentWithOptionDocs.class, "", null, null);
        List<ComponentModel.ComponentOptionModel> options = model.getComponentOptions();
        assertEquals("A component option described in the Javadoc of the setter.",
                option(options, "javadocOnly").getDescription());
        assertEquals("In the annotation.", option(options, "annotated").getDescription());
        assertEquals(1, mojo.optionDocs.javadocOnlyCount());
    }

    @ParameterizedTest
    @ValueSource(classes = {
            SomeComponentsWithConfigurationSetter.SomeComponentWithSetterFirst.class,
            SomeComponentsWithConfigurationSetter.SomeComponentWithConfigurationFirst.class })
    void testComponentSetterReplacesTheOptionOfItsConfigurationInEitherOrder(Class<?> clazz) {
        mojo.findComponentClassProperties(model, clazz, "", null, null);
        List<ComponentModel.ComponentOptionModel> options = model.getComponentOptions();
        assertEquals(1, options.stream().filter(o -> "secretId".equals(o.getName())).count());
        ComponentModel.ComponentOptionModel secretId = option(options, "secretId");
        assertNull(secretId.getConfigurationClass());
        assertEquals("The ID of the secret of the component.", secretId.getDescription());
        assertTrue(secretId.isDeprecated());
        // the other options of the configuration are kept
        assertEquals(SomeComponentsWithConfigurationSetter.SomeConfiguration.class.getName().replace('$', '.'),
                option(options, "region").getConfigurationClass());
    }

    private static <T extends BaseOptionModel> T option(List<T> options, String name) {
        return options.stream().filter(o -> name.equals(o.getName())).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(classes = {
            SomeEndpointWithHeaderClassHierarchy.class, SomeEndpointWithHeaderInterfaceHierarchy.class })
    void testEndpointWithHeadersInHierarchy(Class<?> clazz) {
        mojo.addEndpointHeaders(model, clazz.getAnnotation(UriEndpoint.class), "some");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(2, endpointHeaders.size());
        EndpointHeaderModel header = endpointHeaders.get(0);
        assertEquals("header", header.getKind());
        assertEquals("KEY_FROM_SPECIFIC", header.getName());
        header = endpointHeaders.get(1);
        assertEquals("header", header.getKind());
        assertEquals("KEY_FROM_COMMON", header.getName());
    }

    @ParameterizedTest
    @ValueSource(classes = {
            SomeEndpointUsingEnumConstantsByField.class, SomeEndpointUsingEnumConstantsByMethod.class })
    void testEndpointWithNameProvider(Class<?> clazz) {
        UriEndpoint endpoint = clazz.getAnnotation(UriEndpoint.class);
        mojo.addEndpointHeaders(model, endpoint, "some");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(1, endpointHeaders.size());
        EndpointHeaderModel header = endpointHeaders.get(0);
        assertEquals("header", header.getKind());
        assertEquals("SomeName", header.getName());
        assertEquals(
                String.format("%s#SOME_VALUE@%s", endpoint.headersClass().getName(),
                        endpoint.headersNameProvider() + (clazz.getName().contains("Method") ? "()" : "")),
                header.getConstantName());
    }

    @Test
    void testEndpointWithHeadersOnSelfAndSuperclass() {
        ComponentModel parentModel = new ComponentModel();
        mojo.addEndpointHeaders(parentModel, SomeEndpoint.class.getAnnotation(UriEndpoint.class), "some");
        assertEquals(3, parentModel.getEndpointHeaders().size());
        mojo.addEndpointHeaders(model, SomeExtendingEndpoint.class.getAnnotation(UriEndpoint.class), "someext");
        mojo.enhanceComponentModel(model, parentModel, "", "");
        List<EndpointHeaderModel> endpointHeaders = model.getEndpointHeaders();
        assertEquals(4, endpointHeaders.size());
        EndpointHeaderModel headerExtended = endpointHeaders.get(1);
        assertEquals("header", headerExtended.getKind());
        assertEquals("key on extended class", headerExtended.getDescription());
        EndpointHeaderModel headerOverridden = endpointHeaders.get(0);
        assertEquals("header", headerOverridden.getKind());
        assertEquals("key on extended overriding parent", headerOverridden.getDescription());
        EndpointHeaderModel headerFromParent = endpointHeaders.get(3);
        assertEquals("header", headerFromParent.getKind());
        assertEquals("KEY_EMPTY_WITH_JAVA_DOC", headerFromParent.getName());

    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Use mcpServer.<name>.url to set the URL.", "The grantee as id=<canonical-user-id>.",
            "The operator: ==, <, >, <= or >=.", "A <code>List<String></code> of names.",
            "Use {@code Map<String, Object>}." })
    void failsOnAnOptionDescriptionWithTextBetweenAngleBrackets(String description) {
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setKind("parameter");
        option.setName("query");
        option.setDescription(description);
        model.setScheme("some");
        model.addEndpointOption(option);

        MojoExecutionException e = assertThrows(MojoExecutionException.class, () -> mojo.validateDescriptions(model));
        assertTrue(e.getMessage().contains("The some component"), e.getMessage());
        assertTrue(e.getMessage().contains("parameter query ("), e.getMessage());
    }

    @Test
    void failsOnAHeaderDescriptionWithAPlaceholderAndNamesTheRemovedText() {
        EndpointHeaderModel header = new EndpointHeaderModel();
        header.setKind("header");
        header.setName("CamelSomeGrant");
        header.setDescription("The grantee as id=<canonical-user-id>.");
        ComponentModel.ComponentOptionModel option = new ComponentModel.ComponentOptionModel();
        option.setKind("property");
        option.setName("path");
        option.setDescription("A path such as <Edge Node ID>-bdSeqNum.");
        model.setScheme("some");
        model.addEndpointHeader(header);
        model.addComponentOption(option);

        MojoExecutionException e = assertThrows(MojoExecutionException.class, () -> mojo.validateDescriptions(model));
        assertTrue(e.getMessage().contains("property path (<Edge Node ID>)"), e.getMessage());
        assertTrue(e.getMessage().contains("header CamelSomeGrant (<canonical-user-id>)"), e.getMessage());
    }

    @Test
    void failsOnADeprecationNoteWithAPlaceholder() {
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setKind("parameter");
        option.setName("query");
        option.setDescription("The query.");
        option.setDeprecationNote("Use the <name> option instead.");
        model.addEndpointOption(option);

        assertThrows(MojoExecutionException.class, () -> mojo.validateDescriptions(model));
    }

    @Test
    void acceptsDescriptionsWithOnlyHtmlTags() throws MojoExecutionException {
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setKind("parameter");
        option.setName("query");
        option.setDescription("The <b>query</b> to run.<p/> See <a href=\"https://example.com\">the docs</a>,"
                              + " <code>{@code foo}</code> and <ul><li>one</li><li>two</li></ul><br />");
        EndpointHeaderModel header = new EndpointHeaderModel();
        header.setKind("header");
        header.setName("CamelSomeQuery");
        header.setDescription("Use 5 or more, a value > 0, a -> b, {@link Map}, {@code a=b} and x <= 5.");
        model.addEndpointOption(option);
        model.addEndpointHeader(header);

        mojo.validateDescriptions(model);
    }

    @Test
    void ignoresAnOptionThatIsNotGenerated() throws MojoExecutionException {
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setKind("parameter");
        option.setName("query");
        option.setLabel("producer");
        option.setDescription("Use mcpServer.<name>.url to set the URL.");
        model.setConsumerOnly(true);
        model.addEndpointOption(option);

        mojo.validateDescriptions(model);
    }

    @Test
    void testEndpointWithBodyTypes() throws Exception {
        // CAMEL-24961: the body a step needs and the body it leaves, in the order of the annotation
        addEndpointOptions("resultHandlerFactory");
        addEnumOption("output", "string", "bytes");
        mojo.addBodyTypes(model, SomeEndpointWithBodyTypes.class);
        assertEquals(List.of(BodyTypeModel.CONSUMER_OUT, BodyTypeModel.PRODUCER_IN, BodyTypeModel.PRODUCER_OUT),
                List.copyOf(model.getBodyTypes().keySet()));

        BodyTypeModel consumerOut = model.getBodyType(BodyTypeModel.CONSUMER_OUT);
        assertEquals(List.of("file"), consumerOut.getCarriers());
        assertEquals("org.apache.camel.component.file.GenericFile", consumerOut.getJavaType());
        assertEquals("The file as read", consumerOut.getDescription());
        assertNull(consumerOut.getFormat());
        assertTrue(consumerOut.getDependsOn().isEmpty());

        assertEquals(List.of("text", "bytes", "stream", "file"),
                model.getBodyType(BodyTypeModel.PRODUCER_IN).getCarriers());

        BodyTypeModel producerOut = model.getBodyType(BodyTypeModel.PRODUCER_OUT);
        assertEquals(List.of("text"), producerOut.getCarriers());
        assertEquals("xml", producerOut.getFormat());
        assertEquals(List.of("resultHandlerFactory"), producerOut.getDependsOn());
        assertEquals(1, producerOut.getByOption().size());
        BodyTypeModel.OptionBodyTypeModel bytes = producerOut.getByOption().get(0);
        assertEquals("output", bytes.getOption());
        assertEquals("bytes", bytes.getValue());
        assertEquals(List.of("bytes"), bytes.getCarriers());
        assertEquals("byte[]", bytes.getJavaType());
    }

    @Test
    void testEndpointWithBodyTypesForEnumValuesInOtherStyles() throws Exception {
        // the catalog and the enum type converter take convert-to-json and chunkHybrid as CONVERT_TO_JSON and
        // CHUNK_HYBRID, so the build takes them too
        addEnumOption("operation", "CONVERT_TO_MARKDOWN", "CONVERT_TO_JSON", "CHUNK_HYBRID");
        mojo.addBodyTypes(model, SomeEndpointWithEnumStyleBodyTypes.class);
        List<BodyTypeModel.OptionBodyTypeModel> values = model.getBodyType(BodyTypeModel.PRODUCER_OUT).getByOption();
        assertEquals(List.of("convert-to-json", "chunkHybrid"),
                values.stream().map(BodyTypeModel.OptionBodyTypeModel::getValue).toList());
    }

    @Test
    void testEndpointDoesNotInheritBodyTypes() throws Exception {
        // a subclass may change the body, so it declares its own
        mojo.addBodyTypes(model, SomeEndpointExtendingBodyTypes.class);
        assertTrue(model.getBodyTypes().isEmpty());
    }

    @Test
    void testEndpointWithoutBodyTypes() throws Exception {
        mojo.addBodyTypes(model, SomeEndpointWithoutHeaders.class);
        assertTrue(model.getBodyTypes().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(classes = {
            SomeEndpointWithBadBodyTypes.DataFormatSide.class, SomeEndpointWithBadBodyTypes.ProducerSideOfConsumer.class,
            SomeEndpointWithBadBodyTypes.UnchangedInput.class, SomeEndpointWithBadBodyTypes.AnyOutput.class,
            SomeEndpointWithBadBodyTypes.UnknownInput.class,
            SomeEndpointWithBadBodyTypes.UnknownWithOthers.class, SomeEndpointWithBadBodyTypes.NoCarriers.class,
            SomeEndpointWithBadBodyTypes.UnknownOption.class, SomeEndpointWithBadBodyTypes.OptionValueWithoutCarriers.class,
            SomeEndpointWithBadBodyTypes.ValueTheOptionDoesNotHave.class })
    void testEndpointWithBadBodyTypes(Class<?> clazz) {
        addEnumOption("output", "string", "bytes");
        model.setConsumerOnly(clazz.getAnnotation(UriEndpoint.class).consumerOnly());
        MojoExecutionException e = assertThrows(MojoExecutionException.class, () -> mojo.addBodyTypes(model, clazz));
        assertTrue(e.getMessage().startsWith(clazz.getName() + ": the @BodyTypes "), e.getMessage());
        assertTrue(model.getBodyTypes().isEmpty());
    }

    @Test
    void testEndpointOptionThatOnlyTheProducerEvaluates() {
        // CAMEL-28884: a dynamic pollEnrich gives the consumer the computed value of such an option
        mojo.findClassProperties(model, SomeEndpointWithExpressionOptions.class, Set.of(), "", null, null, false);
        List<ComponentModel.EndpointOptionModel> options = model.getEndpointOptions();
        assertEquals(Boolean.TRUE, optionJson(options, "parameters").get("supportSimpleExpression"));
        assertEquals(Boolean.TRUE, optionJson(options, "parameters").get("simpleExpressionProducerOnly"));
        assertEquals(Boolean.TRUE, optionJson(options, "fileName").get("supportSimpleExpression"));
        assertFalse(optionJson(options, "fileName").containsKey("simpleExpressionProducerOnly"));
    }

    @Test
    void testProducerOnlyExpressionOptionThatIsNotAnExpressionFails() {
        // the uri factory ignores the flag then, so the catalog must not say that the producer evaluates the option
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> mojo.findClassProperties(
                        model, SomeEndpointWithBadExpressionOption.class, Set.of(), "", null, null, false));
        assertEquals("@Metadata(simpleExpressionProducerOnly = true) on option query needs supportSimpleExpression = true too",
                e.getMessage());
    }

    @Test
    void testBooleanEndpointOptionWithoutDefaultValueHasNone() {
        // CAMEL-26894: a java.lang.Boolean option that is not set is not false, so it has no default value unless it
        // declares one, while a boolean option keeps false
        mojo.findClassProperties(model, SomeEndpointWithBooleanOptions.class, Set.of(), "", null, null, false);
        List<ComponentModel.EndpointOptionModel> options = model.getEndpointOptions();
        assertFalse(optionJson(options, "wrapperPath").containsKey("defaultValue"));
        assertFalse(optionJson(options, "wrapperWithoutDefault").containsKey("defaultValue"));
        assertEquals(Boolean.FALSE, optionJson(options, "wrapperFalse").get("defaultValue"));
        assertEquals(Boolean.TRUE, optionJson(options, "wrapperTrue").get("defaultValue"));
        assertEquals(Boolean.TRUE, optionJson(options, "wrapperMetadataTrue").get("defaultValue"));
        assertEquals(Boolean.FALSE, optionJson(options, "primitiveWithoutDefault").get("defaultValue"));
    }

    @Test
    void testBooleanComponentOptionWithoutDefaultValueHasNone() {
        // CAMEL-26894: the same for component options, which the generator reads from the setters
        mojo.findComponentClassProperties(model, SomeComponentWithBooleanOptions.class, "", null, null);
        List<ComponentModel.ComponentOptionModel> options = model.getComponentOptions();
        assertFalse(optionJson(options, "wrapperWithoutDefault").containsKey("defaultValue"));
        assertEquals(Boolean.TRUE, optionJson(options, "wrapperTrue").get("defaultValue"));
        assertEquals(Boolean.FALSE, optionJson(options, "primitiveWithoutDefault").get("defaultValue"));
    }

    @Test
    void testBooleanApiParameterWithoutDefaultValueHasNone() {
        // CAMEL-26894: the same for the parameters of an API component, which cannot declare a default value
        model.setApi(true);
        mojo.findClassProperties(model, SomeApiWithBooleanOptions.class, Set.of(), "", null, null, false);
        List<ComponentModel.ApiOptionModel> parameters = model.getApiOptions().stream()
                .filter(api -> "test".equals(api.getName())).findFirst().orElseThrow()
                .getMethods().stream().filter(method -> "m".equals(method.getName())).findFirst().orElseThrow()
                .getOptions();
        assertFalse(optionJson(parameters, "wrapperParameter").containsKey("defaultValue"));
        assertEquals(Boolean.FALSE, optionJson(parameters, "primitiveParameter").get("defaultValue"));
    }

    @Test
    void testApiWithoutParametersIsInTheModel() {
        // CAMEL-28068: an API whose methods have no parameters must still be in the catalog, as it is a valid apiName
        model.setApi(true);
        mojo.findClassProperties(model, SomeApiWithoutParameters.class, Set.of(), "", null, null, false);
        ApiModel api = model.getApiOptions().stream()
                .filter(a -> "noParams".equals(a.getName())).findFirst().orElseThrow();
        assertEquals("Lists the add-ons", api.getDescription());
        assertEquals(List.of("np"), api.getAliases());
        assertTrue(api.isConsumerOnly());
        ApiMethodModel method = api.getMethods().stream()
                .filter(m -> "all".equals(m.getName())).findFirst().orElseThrow();
        assertEquals("Lists all the add-ons", method.getDescription());
        assertEquals(Set.of("java.util.List<com.braintreegateway.AddOn> all()"), method.getSignatures());
        assertTrue(method.getOptions().isEmpty());
    }

    @Test
    void testApiParameterOptionalIsPerMethod() {
        // CAMEL-28068: a parameter can be optional for one method and required for another
        model.setApi(true);
        mojo.findClassProperties(model, SomeApiWithOptionalPerMethod.class, Set.of(), "", null, null, false);
        ApiModel api = model.getApiOptions().stream()
                .filter(a -> "files".equals(a.getName())).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, optionJson(methodOptions(api, "download"), "mimeType").get("optional"));
        assertEquals(Boolean.FALSE, optionJson(methodOptions(api, "export"), "mimeType").get("optional"));
        // the parameterless method of the class joins the methods that come from the field
        assertEquals(List.of("download", "export", "list"), api.getMethods().stream().map(ApiMethodModel::getName).toList());
        ApiMethodModel list = api.getMethods().stream().filter(m -> "list".equals(m.getName())).findFirst().orElseThrow();
        assertEquals(Set.of("java.util.List<String> list()"), list.getSignatures());
        assertTrue(list.getOptions().isEmpty());
    }

    @Test
    void testApiParameterOptionalOnTheFieldOnly() {
        // a configuration class generated before ApiMethod had optional sets it only on ApiParam, which then still
        // makes the parameter optional for its methods
        model.setApi(true);
        mojo.findClassProperties(model, SomeApiWithOptionalOnTheField.class, Set.of(), "", null, null, false);
        ApiModel api = model.getApiOptions().stream()
                .filter(a -> "files".equals(a.getName())).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, optionJson(methodOptions(api, "download"), "mimeType").get("optional"));
    }

    private static List<ComponentModel.ApiOptionModel> methodOptions(ApiModel api, String methodName) {
        return api.getMethods().stream().filter(m -> methodName.equals(m.getName())).findFirst().orElseThrow()
                .getOptions();
    }

    private static JsonObject optionJson(Collection<? extends BaseOptionModel> options, String name) {
        return JsonMapper.asJsonObject(options.stream().filter(o -> name.equals(o.getName())).findFirst().orElseThrow());
    }

    private void addEndpointOptions(String... names) {
        for (String name : names) {
            ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
            option.setName(name);
            model.addEndpointOption(option);
        }
    }

    private void addEnumOption(String name, String... values) {
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setName(name);
        option.setType("enum");
        option.setEnums(List.of(values));
        model.addEndpointOption(option);
    }

    @ParameterizedTest
    @ValueSource(strings = { "consumer,producer", "producer,consumer", "consumer,producer,advanced" })
    void failsOnAnOptionLabelledConsumerAndProducer(String label) {
        ComponentModel model = new ComponentModel();
        model.setScheme("some");
        ComponentModel.EndpointOptionModel option = new ComponentModel.EndpointOptionModel();
        option.setKind("parameter");
        option.setName("query");
        option.setLabel(label);
        model.addEndpointOption(option);

        MojoExecutionException e
                = assertThrows(MojoExecutionException.class, () -> EndpointSchemaGeneratorMojo.validateLabels(model));
        assertTrue(e.getMessage().contains("parameter query"), e.getMessage());
    }

    @Test
    void failsOnAHeaderLabelledConsumerAndProducer() {
        ComponentModel model = new ComponentModel();
        model.setScheme("some");
        EndpointHeaderModel header = new EndpointHeaderModel();
        header.setKind("header");
        header.setName("CamelSomeProperties");
        header.setLabel("consumer,producer");
        model.addEndpointHeader(header);

        MojoExecutionException e
                = assertThrows(MojoExecutionException.class, () -> EndpointSchemaGeneratorMojo.validateLabels(model));
        assertTrue(e.getMessage().contains("header CamelSomeProperties"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "common", "consumer", "producer,advanced", "consumer,advanced" })
    void acceptsAnOptionWithOneSideOrCommon(String label) throws MojoExecutionException {
        ComponentModel model = new ComponentModel();
        model.setScheme("some");
        ComponentModel.ComponentOptionModel option = new ComponentModel.ComponentOptionModel();
        option.setKind("property");
        option.setName("query");
        option.setLabel(label);
        model.addComponentOption(option);

        EndpointSchemaGeneratorMojo.validateLabels(model);
    }
}
