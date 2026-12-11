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
package org.apache.camel.dsl.jbang.assist;

/**
 * A choice of a completion, for any editor: the TUI Source tab, an editor plugin, a language server.
 *
 * @param key             what the choice is, as shown
 * @param description     its documentation, or null
 * @param type            its type (string, boolean, component, kamelet...), or null
 * @param defaultValue    its default value, or null
 * @param deprecated      whether it is deprecated
 * @param deprecationNote why it is deprecated, or null
 * @param group           the group it belongs to (the group of an option, the labels of a component), or null
 * @param required        whether it is required
 * @param insert          the text that goes into the source when it differs from the key (a simple function is listed
 *                        as date:command and inserted as date:), or null
 */
public record CompletionItem(String key, String description, String type, Object defaultValue,
        boolean deprecated, String deprecationNote, String group, boolean required, String insert) {

    /** The group of the properties of a Kamelet, followed by its name: they are listed before the other options. */
    public static final String KAMELET_GROUP = "kamelet ";

    public CompletionItem(String key, String description, String type, Object defaultValue,
                          boolean deprecated, String deprecationNote, String group, boolean required) {
        this(key, description, type, defaultValue, deprecated, deprecationNote, group, required, null);
    }

    public CompletionItem(String key, String description, String type, Object defaultValue,
                          boolean deprecated, String deprecationNote, String group) {
        this(key, description, type, defaultValue, deprecated, deprecationNote, group, false, null);
    }

    /** The text that goes into the source. */
    public String insertText() {
        return insert != null ? insert : key;
    }
}
