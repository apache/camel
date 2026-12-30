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

import java.util.ArrayList;
import java.util.List;

/**
 * Model for Camel CLI CLI commands.
 */
public class JBangCommandModel {

    protected final List<JBangCommand> commands = new ArrayList<>();

    public List<JBangCommand> getCommands() {
        return commands;
    }

    public void addCommand(JBangCommand command) {
        commands.add(command);
    }

    /**
     * Represents a JBang CLI command.
     */
    public static class JBangCommand {

        private String name;
        private String fullName;
        private String description;
        private boolean deprecated;
        private String deprecationNote;
        private String sourceClass;
        private String examples;
        private String plugin;
        private String group;
        private Integer order;
        private String notes;
        private final List<JBangCommandArgument> arguments = new ArrayList<>();
        private final List<JBangCommandOption> options = new ArrayList<>();
        private final List<JBangCommand> subcommands = new ArrayList<>();

        public JBangCommand() {
        }

        public JBangCommand(String name, String description) {
            this.name = name;
            this.description = description;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getFullName() {
            return fullName;
        }

        public void setFullName(String fullName) {
            this.fullName = fullName;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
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

        public String getSourceClass() {
            return sourceClass;
        }

        public void setSourceClass(String sourceClass) {
            this.sourceClass = sourceClass;
        }

        public String getExamples() {
            return examples;
        }

        public void setExamples(String examples) {
            this.examples = examples;
        }

        /**
         * The name of the plugin that provides this command (as used with {@code camel plugin add}), or null for a
         * built-in command.
         */
        public String getPlugin() {
            return plugin;
        }

        public void setPlugin(String plugin) {
            this.plugin = plugin;
        }

        public boolean hasExamples() {
            return examples != null && !examples.isBlank();
        }

        /**
         * The group of the command in the help of the CLI, such as Running or Monitoring, or null.
         */
        public String getGroup() {
            return group;
        }

        public void setGroup(String group) {
            this.group = group;
        }

        /**
         * The place of the command in the help of the CLI, or null for a command without a group.
         */
        public Integer getOrder() {
            return order;
        }

        public void setOrder(Integer order) {
            this.order = order;
        }

        /**
         * What the help says about the command besides its description: paragraphs separated by an empty line, or null.
         */
        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }

        public List<JBangCommandArgument> getArguments() {
            return arguments;
        }

        public void addArgument(JBangCommandArgument argument) {
            arguments.add(argument);
        }

        public boolean hasArguments() {
            return !arguments.isEmpty();
        }

        /**
         * How to write the command, such as {@code camel run [options] [<files>...]}: one line, and a second one for a
         * command that both does something itself and has sub-commands.
         */
        public String getUsage() {
            String command = "camel " + (fullName != null ? fullName : name);
            // every command has the help option
            boolean onlyGroup = hasSubcommands() && !hasArguments()
                    && options.stream().allMatch(o -> o.getNames().contains("--help"));
            if (onlyGroup) {
                return command + " <subcommand>";
            }
            StringBuilder sb = new StringBuilder(command);
            if (hasOptions()) {
                sb.append(" [options]");
            }
            for (JBangCommandArgument argument : arguments) {
                sb.append(' ').append(argument.getUsage());
            }
            if (hasSubcommands()) {
                sb.append('\n').append(command).append(" <subcommand>");
            }
            return sb.toString();
        }

        public List<JBangCommandOption> getOptions() {
            return options;
        }

        public void addOption(JBangCommandOption option) {
            options.add(option);
        }

        public List<JBangCommand> getSubcommands() {
            return subcommands;
        }

        public void addSubcommand(JBangCommand subcommand) {
            subcommands.add(subcommand);
        }

        public boolean hasSubcommands() {
            return !subcommands.isEmpty();
        }

        public boolean hasOptions() {
            return !options.isEmpty();
        }

        /**
         * Gets the file name (without path) for this command's documentation page.
         */
        public String getDocFileName() {
            String fn = fullName != null ? fullName : name;
            return "camel-jbang-" + fn.replace(" ", "-") + ".adoc";
        }

        /**
         * Gets the relative path (including subfolder) for this command's documentation page.
         */
        public String getDocFilePath() {
            return "jbang-commands/" + getDocFileName();
        }

        /**
         * Gets the xref path for linking to this command's documentation page.
         */
        public String getDocXref() {
            return "jbang-commands/" + getDocFileName();
        }
    }

    /**
     * Represents an argument of a JBang CLI command: a value without a name, such as the files of {@code camel run}.
     */
    public static class JBangCommandArgument {

        private String name;
        private String description;
        private boolean required;
        private boolean many;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public boolean isRequired() {
            return required;
        }

        public void setRequired(boolean required) {
            this.required = required;
        }

        /**
         * Whether the argument takes several values.
         */
        public boolean isMany() {
            return many;
        }

        public void setMany(boolean many) {
            this.many = many;
        }

        /**
         * The argument as in the usage of the command: {@code <name>}, {@code [<name>]} or {@code [<name>...]}.
         */
        public String getUsage() {
            String usage = "<" + name + ">" + (many ? "..." : "");
            return required ? usage : "[" + usage + "]";
        }
    }

    /**
     * Represents an option for a JBang CLI command.
     */
    public static class JBangCommandOption {

        private String names;
        private String description;
        private Object defaultValue;
        private String javaType;
        private String type;
        private boolean required;
        private boolean deprecated;
        private String deprecationNote;
        private boolean hidden;
        private List<String> enums;
        private String paramLabel;

        public JBangCommandOption() {
        }

        public String getNames() {
            return names;
        }

        public void setNames(String names) {
            this.names = names;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public Object getDefaultValue() {
            return defaultValue;
        }

        public void setDefaultValue(Object defaultValue) {
            this.defaultValue = defaultValue;
        }

        public String getJavaType() {
            return javaType;
        }

        public void setJavaType(String javaType) {
            this.javaType = javaType;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public boolean isRequired() {
            return required;
        }

        public void setRequired(boolean required) {
            this.required = required;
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

        public boolean isHidden() {
            return hidden;
        }

        public void setHidden(boolean hidden) {
            this.hidden = hidden;
        }

        public List<String> getEnums() {
            return enums;
        }

        public void setEnums(List<String> enums) {
            this.enums = enums;
        }

        public String getParamLabel() {
            return paramLabel;
        }

        public void setParamLabel(String paramLabel) {
            this.paramLabel = paramLabel;
        }

        public String getShortJavaType() {
            return Strings.getClassShortName(javaType);
        }

        public String getShortDefaultValue() {
            return defaultValue != null ? defaultValue.toString() : "";
        }
    }
}
