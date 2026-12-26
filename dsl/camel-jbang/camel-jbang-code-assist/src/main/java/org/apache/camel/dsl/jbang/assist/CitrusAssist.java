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

import java.util.List;
import java.util.Set;

/**
 * What a Citrus test (test/orders.citrus.it.yaml) is completed and documented with: the test schema and the catalog of
 * Citrus, which the Camel CLI has (camel-jbang-core gives one to {@link SourceAssist#setCitrusAssist}). A path is the
 * keys from the top of the test to a node, joined by /, such as actions/http for the keys of an http action; the empty
 * path is the top of the test. The items of a list go by the key of the list: actions is the path of an action.
 * <p/>
 * {@link CitrusYamlContext} finds where the cursor is, {@link SourceCompletions} and {@link CitrusQuickDoc} ask this.
 */
public interface CitrusAssist {

    /**
     * The keys of the node at the path that the test does not have yet: the top keys of a test, the actions, the keys
     * of an action or endpoint.
     *
     * @param path     the path of the node
     * @param existing the keys the node has already
     */
    List<CompletionItem> keys(String path, Set<String> existing);

    /** The values of a key, such as the values of an enum or true and false; empty for a key of any value. */
    List<CompletionItem> values(String path, String key);

    /**
     * The functions, written citrus:name(arguments): the key is the name, the text to insert is the name with its
     * parentheses, and {@link XmlCompletions#CARET} inside them when it takes arguments.
     */
    List<CompletionItem> functions();

    /**
     * The validation matchers, written @name(arguments)@: the key is the name, the text to insert is the name with its
     * parentheses and the closing @ (@ignore@ has no parentheses), and {@link XmlCompletions#CARET} inside the
     * parentheses when it takes arguments.
     */
    List<CompletionItem> matchers();

    /** Whether the node at the path is a list of maps, such as actions, whose keys start a new item with "- ". */
    boolean isList(String path);

    /** The doc of a key of the node at the path: an action, a key of an action, an endpoint type. */
    List<DocEntry> keyDoc(String path, String key);

    /** The doc of a function: its call with the arguments in order, its description. */
    List<DocEntry> functionDoc(String name);

    /** The doc of a validation matcher: its call with the arguments in order, its description. */
    List<DocEntry> matcherDoc(String name);
}
