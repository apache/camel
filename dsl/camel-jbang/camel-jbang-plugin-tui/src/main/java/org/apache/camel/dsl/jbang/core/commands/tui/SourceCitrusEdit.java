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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Path;
import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.CitrusAssist;
import org.apache.camel.dsl.jbang.assist.CitrusQuickDoc;
import org.apache.camel.dsl.jbang.assist.CitrusYamlContext;
import org.apache.camel.dsl.jbang.assist.SourceCompletions;
import org.apache.camel.dsl.jbang.core.commands.ai.CitrusTestAssist;
import org.apache.camel.dsl.jbang.core.commands.ai.SourceValidator;

/**
 * A Citrus test (test/orders.citrus.it.yaml) in the Source tab (CAMEL-28887). It is no route: the keys of the test
 * schema of Citrus are completed, and the functions (citrus:) and validation matchers (@) of a value, with their quick
 * doc; and the checks of a Citrus test run as it is typed, as camel validate runs them. Their problems are said but do
 * not block the save (the YAML DSL schema of Camel refused to save any test); none of the checks and notes of a Camel
 * route run.
 */
final class SourceCitrusEdit {

    private SourceCitrusEdit() {
    }

    /**
     * Gives the viewer the completions, quick doc and checks of a Citrus test.
     *
     * @param  rootDir the directory of the project, which a file of the test is relative to; may be null
     * @param  catalog the catalog the checks are given (a Citrus test does not use it)
     * @return         whether the file is a Citrus test; nothing is given for another file
     */
    static boolean configure(
            SourceViewer viewer, Path file, Path rootDir, CamelCatalog catalog, MonitorContext.AskAi askAi) {
        if (!CitrusYamlContext.isCitrusTest(file.getFileName().toString())) {
            return false;
        }
        CitrusAssist citrus = CitrusTestAssist.get();
        viewer.setRouteValidator(content -> problems(file, rootDir, catalog, content));
        viewer.setNotes(null);
        viewer.setEndpointValidator(null);
        viewer.setSimpleValidator(null);
        viewer.setKameletValidator(null);
        viewer.setDeprecatedLineScanner(null);
        viewer.setAskAi(askAi);
        SourceCompletion completion = viewer.completion();
        completion.setUriCompletion(null);
        completion.setSimpleCompletion(null);
        completion.setJavaCompletion(null);
        completion.setXmlCompletion(null);
        completion.setSemanticCompletion(null);
        SourceCompletions.Providers providers = SourceCompletions.Providers.citrus(citrus);
        completion.setAutocompleteProvider(providers.keys()::apply);
        completion.setAutocompleteValueProvider(providers.values()::apply);
        completion.setListItemNodeChecker(providers.listItemNode());
        viewer.setEditQuickDocProvider((lines, row) -> CitrusQuickDoc.forLine(citrus, lines, row));
        viewer.setCursorQuickDocProvider((lines, row, col) -> CitrusQuickDoc.at(citrus, lines, row, col));
        return true;
    }

    /** The problems of a Citrus test: its YAML syntax, then the checks of the test schema and the actions of Citrus. */
    static List<String> problems(Path file, Path rootDir, CamelCatalog catalog, String content) {
        Path test = file.toAbsolutePath().normalize();
        Path root = rootDir != null ? rootDir.toAbsolutePath().normalize() : null;
        Path dir = root != null && test.startsWith(root) ? root : test.getParent();
        return SourceValidator.validate(dir.relativize(test).toString(), content, catalog, null, dir);
    }
}
