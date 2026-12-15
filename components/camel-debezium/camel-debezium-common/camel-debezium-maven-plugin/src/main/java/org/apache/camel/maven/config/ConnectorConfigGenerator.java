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
package org.apache.camel.maven.config;

import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.processing.Generated;

import io.debezium.config.CommonConnectorConfig;
import io.debezium.config.Configuration;
import io.debezium.config.Field;
import io.debezium.storage.file.history.FileSchemaHistory;
import org.apache.camel.component.debezium.configuration.ConfigurationValidation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.tooling.util.srcgen.Annotation;
import org.apache.camel.tooling.util.srcgen.JavaClass;
import org.apache.camel.tooling.util.srcgen.Method;
import org.apache.camel.util.ObjectHelper;
import org.apache.kafka.common.config.ConfigDef;
import org.apache.kafka.connect.source.SourceConnector;

public final class ConnectorConfigGenerator {

    private static final Pattern XML_ELEMENT = Pattern.compile("<([\\w-]+)/>");
    private static final Pattern GENERIC_TYPE = Pattern.compile("(\\w)<([\\w.]+)>");
    private static final Pattern UNCLOSED_PLACEHOLDER = Pattern.compile("<([^<>]+)\\.<");
    private static final Pattern PLACEHOLDER = Pattern.compile("<([^<>]+)>");

    private static final String DEFAULT_PACKAGE_NAME = "org.apache.camel.component.debezium.configuration";
    private static final String PARENT_TYPE = "EmbeddedDebeziumConfiguration";
    private static final String CONNECTOR_SUFFIX = "ConnectorConfig";

    private final SourceConnector connector;
    private final Map<String, ConnectorConfigField> dbzConfigFields;
    private final String connectorName;
    private final String className;
    private final String packageName;

    private final JavaClass javaClass = new JavaClass(getClass().getClassLoader());

    private ConnectorConfigGenerator(final SourceConnector connector, final Map<String, ConnectorConfigField> dbzConfigFields,
                                     final String connectorName, final String packageName) {
        this.connector = connector;
        this.dbzConfigFields = dbzConfigFields;
        this.connectorName = connectorName;
        this.className = connectorName + "Connector" + PARENT_TYPE;
        this.packageName = packageName == null ? DEFAULT_PACKAGE_NAME : packageName;
        // generate our java class
        generateJavaClass();
    }

    /**
     * @deprecated use {@link #create(SourceConnector, Class, String)} instead
     */
    @Deprecated(since = "4.9.0", forRemoval = true)
    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass) {
        return create(connector, dbzConfigClass, null, Collections.emptySet(), Collections.emptyMap());
    }

    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass, final String targetPackageName) {
        return create(connector, dbzConfigClass, targetPackageName, Collections.emptySet(), Collections.emptyMap());
    }

    /**
     * @deprecated use {@link #create(SourceConnector, Class, String, Set)} instead
     */
    @Deprecated(since = "4.9.0", forRemoval = true)
    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass,
            final Set<String> requiredFields) {
        return create(connector, dbzConfigClass, null, requiredFields, Collections.emptyMap());
    }

    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass, final String targetPackageName,
            final Set<String> requiredFields) {
        return create(connector, dbzConfigClass, targetPackageName, requiredFields, Collections.emptyMap());
    }

    /**
     * @deprecated use {@link #create(SourceConnector, Class, String, Map)} instead
     */
    @Deprecated(since = "4.9.0", forRemoval = true)
    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass,
            final Map<String, Object> overriddenDefaultValues) {
        return create(connector, dbzConfigClass, null, Collections.emptySet(), overriddenDefaultValues);
    }

    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass, final String targetPackageName,
            final Map<String, Object> overriddenDefaultValues) {
        return create(connector, dbzConfigClass, targetPackageName, Collections.emptySet(), overriddenDefaultValues);
    }

    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass, final String targetPackageName,
            final Set<String> requiredFields, final Map<String, Object> overriddenDefaultValues) {
        return create(connector, dbzConfigClass, targetPackageName, requiredFields, overriddenDefaultValues,
                Collections.emptyList());
    }

    /**
     * @param additionalFields names of public static {@link Field} constants of the configuration class to add as
     *                         options when the connector does not publish them in its config definition
     */
    public static ConnectorConfigGenerator create(
            final SourceConnector connector, final Class<?> dbzConfigClass, final String targetPackageName,
            final Set<String> requiredFields, final Map<String, Object> overriddenDefaultValues,
            final List<String> additionalFields) {
        ObjectHelper.notNull(connector, "connector");
        ObjectHelper.notNull(dbzConfigClass, "dbzConfigClass");
        ObjectHelper.notNull(requiredFields, "requiredFields");
        ObjectHelper.notNull(overriddenDefaultValues, "overriddenDefaultValues");
        ObjectHelper.notNull(additionalFields, "additionalFields");

        // check if config class is correct
        if (!isConfigClassValid(dbzConfigClass)) {
            throw new IllegalArgumentException(
                    String.format("Class '%s' is not valid Debezium configuration class", dbzConfigClass.getName()));
        }

        final ConfigDef configDef = connector.config();
        // add additional fields
        Field.group(configDef, "additionalFields", FileSchemaHistory.FILE_PATH);
        for (String name : additionalFields) {
            Field field = getConfigClassField(dbzConfigClass, name);
            // a connector that publishes the field again must not get it twice
            if (!configDef.names().contains(field.name())) {
                Field.group(configDef, "additionalFields", field);
            }
        }
        // get the name of the connector from the configClass
        final String connectorName = dbzConfigClass.getSimpleName().replace(CONNECTOR_SUFFIX, "");

        return new ConnectorConfigGenerator(
                connector, ConnectorConfigFieldsFactory.createConnectorFieldsAsMap(configDef, dbzConfigClass, requiredFields,
                        overriddenDefaultValues),
                connectorName, targetPackageName);
    }

    public String getConnectorName() {
        return connectorName;
    }

    public String getClassName() {
        return className;
    }

    public String getPackageName() {
        return packageName;
    }

    public String printClassAsString() {
        return javaClass.printClass(true);
    }

    @Override
    public String toString() {
        return printClassAsString();
    }

    private static Field getConfigClassField(final Class<?> configClass, final String name) {
        try {
            java.lang.reflect.Field javaField = configClass.getField(name);
            if (!Modifier.isStatic(javaField.getModifiers())) {
                throw new IllegalArgumentException(
                        String.format("Field '%s' of class '%s' is not static", name, configClass.getName()));
            }
            if (javaField.get(null) instanceof Field field) {
                return field;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(
                    String.format("Class '%s' has no public static field '%s'", configClass.getName(), name), e);
        }
        throw new IllegalArgumentException(
                String.format("Field '%s' of class '%s' is not a Debezium Field", name, configClass.getName()));
    }

    private static boolean isConfigClassValid(final Class<?> configClass) {
        // config class should be a subtype of CommonConnectorConfig
        Class<?> clazz = configClass;
        while (clazz != null) {
            if (clazz == CommonConnectorConfig.class) {
                return true;
            }
            clazz = clazz.getSuperclass();
        }
        return false;
    }

    private void generateJavaClass() {
        setPackage();
        setImports();
        setClassNameAndType();
        setClassFields();
        setSettersAndGettersMethods();
        setCreateConnectorConfigurationMethod();
        setConfigureConnectorClassMethod();
        setValidateConnectorConfiguration();
        setGetConnectorDatabaseType();
    }

    private void setPackage() {
        javaClass.setPackage(packageName);
    }

    private void setImports() {
        javaClass.addImport(Generated.class);
        javaClass.addImport(Configuration.class);
        javaClass.addImport(connector.getClass());
        javaClass.addImport(Metadata.class);
        javaClass.addImport(UriParam.class);
        javaClass.addImport(UriParams.class);
        javaClass.addImport("%s.%s".formatted(DEFAULT_PACKAGE_NAME, PARENT_TYPE));
    }

    private void setClassNameAndType() {
        javaClass.addAnnotation(Generated.class).setStringValue("value", "org.apache.camel.maven.GenerateConnectorConfigMojo");

        javaClass.setName(className)
                .extendSuperType(PARENT_TYPE)
                .addAnnotation(UriParams.class);
    }

    private void setClassFields() {
        // String LABEL_NAME
        javaClass.addField()
                .setName("LABEL_NAME")
                .setFinal(true)
                .setStatic(true)
                .setPrivate()
                .setType(String.class)
                .setLiteralInitializer(String.format("\"consumer,%s\"", connectorName.toLowerCase()));

        // connector fields
        dbzConfigFields.forEach((fieldName, fieldConfig) -> {
            if (!isFieldInternalOrDeprecated(fieldConfig)) {
                final org.apache.camel.tooling.util.srcgen.Field field = javaClass.addField()
                        .setName(fieldConfig.getFieldName())
                        .setType(fieldConfig.getRawType())
                        .setPrivate();

                // especial case for database.server.id, we don't set the default value, we let debezium do that
                if (!fieldConfig.getRawName().equals("database.server.id")) {
                    field.setLiteralInitializer(fieldConfig.getDefaultValueAsString());
                }

                // the description of the option is in the annotation, from which the build writes the javadoc of the
                // setter (CAMEL-28308)
                final Annotation annotation = field.addAnnotation(UriParam.class)
                        .setLiteralValue("label", "LABEL_NAME")
                        .setStringValue("description", description(fieldName, fieldConfig));

                // especial case for database.server.id, we don't set the default value, we let debezium do that
                if (fieldConfig.getDefaultValue() != null && !fieldConfig.getRawName().equals("database.server.id")) {
                    if (fieldConfig.isTimeField()) {
                        final long defaultValueAsLong = Long.parseLong(fieldConfig.getDefaultValueAsString());
                        annotation.setLiteralValue("defaultValue",
                                String.format("\"%s\"", ConnectorConfigGeneratorUtils.toTimeAsString(defaultValueAsLong)));
                    } else {
                        annotation.setLiteralValue("defaultValue", fieldConfig.getDefaultValueAsStringLiteral());
                    }
                }

                // especial case for Duration field
                if (fieldConfig.isTimeField()) {
                    annotation.setLiteralValue("javaType", "\"java.time.Duration\"");
                }

                if (fieldConfig.isSecret()) {
                    annotation.setLiteralValue("secret", "true");
                }

                final String security = fieldConfig.getSecurityCategory();
                if (security != null) {
                    annotation.setLiteralValue("security", String.format("\"%s\"", security));
                }

                if (fieldConfig.isRequired()) {
                    field.addAnnotation(Metadata.class)
                            .setLiteralValue("required", "true");
                }
            }
        });
    }

    private void setSettersAndGettersMethods() {
        dbzConfigFields.forEach((fieldName, fieldConfig) -> {
            if (!isFieldInternalOrDeprecated(fieldConfig)) {
                // setters with javaDoc
                final Method method = javaClass.addMethod()
                        .setName(fieldConfig.getFieldSetterMethodName())
                        .addParameter(fieldConfig.getRawType(), fieldConfig.getFieldName())
                        .setPublic()
                        .setReturnType(Void.TYPE)
                        .setBody(String.format("this.%1$s = %1$s;", fieldConfig.getFieldName()));

                method.getJavaDoc().setFullText(description(fieldName, fieldConfig));

                // getters
                javaClass.addMethod()
                        .setName(fieldConfig.getFieldGetterMethodName())
                        .setPublic()
                        .setReturnType(fieldConfig.getRawType())
                        .setBody(String.format("return %s;", fieldConfig.getFieldName()));
            }
        });
    }

    /**
     * The description of an option: the documentation of its Debezium configuration key, with the text between angle
     * brackets reworded.
     */
    private static String description(String fieldName, ConnectorConfigField fieldConfig) {
        String description = fieldConfig.getDescription();
        if (description == null || description.isEmpty()) {
            description = String.format(
                    "Description is not available here, please check Debezium website for corresponding key '%s' description.",
                    fieldName);
        }
        return rewordAngleBrackets(description);
    }

    /**
     * Rewords the text between angle brackets of the Debezium documentation, which has placeholders, generic types and
     * XML elements but no HTML. The javadoc of the setter is the description of the option, and the generated metadata
     * removes everything between angle brackets, so this text would be lost (CAMEL-27452). An XML element
     * ({@code <cache/>}) becomes its quoted name, a generic type ({@code TableMappingStorage<a.b.Table>}) becomes
     * {@code TableMappingStorage of a.b.Table}, and a placeholder ({@code <converter.prefix>}) is written in braces. A
     * lone angle bracket, such as in {@code > 0}, is kept.
     */
    static String rewordAngleBrackets(String description) {
        String answer = XML_ELEMENT.matcher(description).replaceAll("'$1'");
        answer = GENERIC_TYPE.matcher(answer).replaceAll("$1 of $2");
        // a placeholder without its closing bracket before the next one, such as <post.processor.prefix.<option>
        answer = UNCLOSED_PLACEHOLDER.matcher(answer).replaceAll("<$1>.<");
        return PLACEHOLDER.matcher(answer).replaceAll("{$1}");
    }

    private void setCreateConnectorConfigurationMethod() {
        Method createConfig = javaClass.addMethod()
                .setName("createConnectorConfiguration")
                .setProtected()
                .setReturnType(Configuration.class);

        createConfig.addAnnotation(Override.class);

        // set config body
        final StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append("final Configuration.Builder configBuilder = Configuration.create();\n\n");
        dbzConfigFields.forEach((fieldName, fieldConfig) -> {
            if (!isFieldInternalOrDeprecated(fieldConfig)) {
                stringBuilder.append(String.format("addPropertyIfNotNull(configBuilder, \"%s\", %s);\n",
                        fieldConfig.getRawName(), fieldConfig.getFieldName()));
            }
        });
        stringBuilder.append("\n");
        stringBuilder.append("return configBuilder.build();");

        createConfig.setBody(stringBuilder.toString());
    }

    private void setConfigureConnectorClassMethod() {
        javaClass.addMethod()
                .setName("configureConnectorClass")
                .setProtected()
                .setReturnType(Class.class)
                .setBody(String.format("return %s.class;", connector.getClass().getSimpleName()))
                .addAnnotation(Override.class);
    }

    private void setValidateConnectorConfiguration() {
        // validate config
        Method validateConfig = javaClass.addMethod()
                .setName("validateConnectorConfiguration")
                .setReturnType(ConfigurationValidation.class)
                .setProtected();

        // set validate body
        final StringBuilder stringBuilder = new StringBuilder();
        dbzConfigFields.forEach((fieldName, fieldConfig) -> {
            if (!isFieldInternalOrDeprecated(fieldConfig) && fieldConfig.isRequired()) {
                stringBuilder.append(String.format("if (isFieldValueNotSet(%s)) {\n", fieldConfig.getFieldName()));
                stringBuilder.append(
                        String.format("\treturn ConfigurationValidation.notValid(\"Required field '%s' must be set.\");\n}\n",
                                fieldConfig.getFieldName()));
            }
        });

        stringBuilder.append("return ConfigurationValidation.valid();");

        validateConfig.setBody(stringBuilder.toString())
                .addAnnotation(Override.class);
    }

    private void setGetConnectorDatabaseType() {
        javaClass.addMethod()
                .setName("getConnectorDatabaseType")
                .setPublic()
                .setReturnType(String.class)
                .setBody(String.format("return \"%s\";", getConnectorName()).toLowerCase())
                .addAnnotation(Override.class);
    }

    private boolean isFieldInternalOrDeprecated(final ConnectorConfigField field) {
        return field.isInternal() || field.isDeprecated();
    }
}
