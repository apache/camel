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
package org.apache.camel.tooling.model;

import java.util.List;
import java.util.Set;

@SuppressWarnings("unused")
public abstract class BaseOptionModel {

    private static final Set<String> VALID_SECURITY_CATEGORIES
            = Set.of("secret", "insecure:ssl", "insecure:serialization", "insecure:dev");

    protected String name;
    protected int index;
    protected String kind;
    protected String displayName;
    protected String group;
    protected String label;
    protected boolean required;
    protected String type;
    protected String javaType;
    protected List<String> enums;
    protected List<String> oneOfs;
    protected String prefix;
    protected String optionalPrefix;
    protected boolean multiValue;
    protected boolean multiEnum;
    protected boolean deprecated;
    protected String deprecationNote;
    protected boolean secret;
    protected String security;
    protected String insecureValue;
    protected boolean autowired;
    protected Object defaultValue;
    protected String defaultValueNote;
    protected boolean asPredicate;
    protected String setterMethod; // optional and currently only used by configurer
    protected String getterMethod; // optional and currently only used by configurer
    protected String configurationClass;
    protected String configurationField;
    protected String description;
    protected String nestedType;  // optional and currently only used by configurer
    protected boolean supportFileReference;
    protected boolean supportSimpleExpression;
    protected boolean simpleExpressionProducerOnly;
    protected boolean largeInput;
    protected String inputLanguage;
    protected boolean important;
    protected boolean endpointIdentity;

    // todo: move this as a helper method
    protected boolean newGroup; // special for documentation rendering

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getIndex() {
        return index;
    }

    public void setIndex(int index) {
        this.index = index;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getJavaType() {
        return javaType;
    }

    public void setJavaType(String javaType) {
        this.javaType = javaType;
    }

    public List<String> getEnums() {
        return enums;
    }

    public void setEnums(List<String> enums) {
        this.enums = enums;
    }

    public List<String> getOneOfs() {
        return oneOfs;
    }

    public void setOneOfs(List<String> oneOfs) {
        this.oneOfs = oneOfs;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getOptionalPrefix() {
        return optionalPrefix;
    }

    public void setOptionalPrefix(String optionalPrefix) {
        this.optionalPrefix = optionalPrefix;
    }

    public boolean isMultiValue() {
        return multiValue;
    }

    public void setMultiValue(boolean multiValue) {
        this.multiValue = multiValue;
    }

    public boolean isMultiEnum() {
        return multiEnum;
    }

    public void setMultiEnum(boolean multiEnum) {
        this.multiEnum = multiEnum;
    }

    public boolean isDeprecated() {
        return deprecated;
    }

    public void setDeprecated(boolean deprecated) {
        this.deprecated = deprecated;
    }

    public String getDeprecationNote() {
        return deprecationNote;
    }

    public void setDeprecationNote(String deprecationNote) {
        this.deprecationNote = deprecationNote;
    }

    public boolean isSecret() {
        return secret;
    }

    public void setSecret(boolean secret) {
        this.secret = secret;
    }

    public String getSecurity() {
        return security;
    }

    public void setSecurity(String security) {
        if (security != null && !security.isEmpty() && !VALID_SECURITY_CATEGORIES.contains(security)) {
            throw new IllegalArgumentException(
                    "Invalid security category '" + security + "' on option '" + name
                                               + "'. Valid values are: " + VALID_SECURITY_CATEGORIES);
        }
        this.security = security;
    }

    public String getInsecureValue() {
        return insecureValue;
    }

    public void setInsecureValue(String insecureValue) {
        this.insecureValue = insecureValue;
    }

    public boolean isAutowired() {
        return autowired;
    }

    public void setAutowired(boolean autowired) {
        this.autowired = autowired;
    }

    public Object getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(Object defaultValue) {
        this.defaultValue = defaultValue;
    }

    public String getDefaultValueNote() {
        return defaultValueNote;
    }

    public void setDefaultValueNote(String defaultValueNote) {
        this.defaultValueNote = defaultValueNote;
    }

    public boolean isAsPredicate() {
        return asPredicate;
    }

    public void setAsPredicate(boolean asPredicate) {
        this.asPredicate = asPredicate;
    }

    public String getSetterMethod() {
        return setterMethod;
    }

    public void setSetterMethod(String setterMethod) {
        this.setterMethod = setterMethod;
    }

    public String getGetterMethod() {
        return getterMethod;
    }

    public void setGetterMethod(String getterMethod) {
        this.getterMethod = getterMethod;
    }

    public String getConfigurationClass() {
        return configurationClass;
    }

    public void setConfigurationClass(String configurationClass) {
        this.configurationClass = configurationClass;
    }

    public String getConfigurationField() {
        return configurationField;
    }

    public void setConfigurationField(String configurationField) {
        this.configurationField = configurationField;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isNewGroup() {
        return newGroup;
    }

    public void setNewGroup(boolean newGroup) {
        this.newGroup = newGroup;
    }

    public String getNestedType() {
        return nestedType;
    }

    public void setNestedType(String nestedType) {
        this.nestedType = nestedType;
    }

    public boolean isSupportFileReference() {
        return supportFileReference;
    }

    public void setSupportFileReference(boolean supportFileReference) {
        this.supportFileReference = supportFileReference;
    }

    public boolean isSupportSimpleExpression() {
        return supportSimpleExpression;
    }

    public void setSupportSimpleExpression(boolean supportSimpleExpression) {
        this.supportSimpleExpression = supportSimpleExpression;
    }

    public boolean isSimpleExpressionProducerOnly() {
        return simpleExpressionProducerOnly;
    }

    public void setSimpleExpressionProducerOnly(boolean simpleExpressionProducerOnly) {
        this.simpleExpressionProducerOnly = simpleExpressionProducerOnly;
    }

    public boolean isLargeInput() {
        return largeInput;
    }

    public void setLargeInput(boolean largeInput) {
        this.largeInput = largeInput;
    }

    public String getInputLanguage() {
        return inputLanguage;
    }

    public void setInputLanguage(String inputLanguage) {
        this.inputLanguage = inputLanguage;
    }

    public boolean isImportant() {
        return important;
    }

    public void setImportant(boolean important) {
        this.important = important;
    }

    public boolean isEndpointIdentity() {
        return endpointIdentity;
    }

    public void setEndpointIdentity(boolean endpointIdentity) {
        this.endpointIdentity = endpointIdentity;
    }

    public String getShortGroup() {
        if (group != null && group.endsWith(" (advanced)")) {
            return group.substring(0, group.length() - 11);
        }
        return group;
    }

    public String getShortJavaType() {
        return Strings.getClassShortName(javaType);
    }

    @Deprecated
    public String getShortJavaType(int watermark) {
        String text = Strings.getClassShortName(type);
        // if its some kind of java object then lets wrap it as its long
        if ("object".equals(type)) {
            text = Strings.wrapCamelCaseWords(text, watermark, " ");
        }
        return text;
    }

    public String getShortDefaultValue(int watermark) {
        String text = defaultValue != null ? defaultValue.toString() : "";
        if (text.endsWith("<T>")) {
            text = text.substring(0, text.length() - 3);
        } else if (text.endsWith("<T>>")) {
            text = text.substring(0, text.length() - 4);
        }
        return text;
    }

    @Deprecated
    public String getShortName(int watermark) {
        String text = Strings.wrapCamelCaseWords(name, watermark, "{zwsp}");
        // ensure the option name starts with lower-case
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    public Object resolveDefaultValue() {
        // special for boolean as the value should then not be a string
        if ("boolean".equals(type) || "java.lang.Boolean".equals(javaType)) {
            return defaultValue != null && "true".equalsIgnoreCase(defaultValue.toString());
        }
        if (defaultValue != null && "integer".equals(type) && !defaultValue.toString().isBlank()) {
            return Long.parseLong(defaultValue.toString());
        }
        return defaultValue;
    }

    @Override
    public String toString() {
        return name;
    }
}
