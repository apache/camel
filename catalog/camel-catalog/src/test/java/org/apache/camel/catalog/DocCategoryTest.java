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
package org.apache.camel.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The lists in the documentation can be filtered by category, which are the labels. So each entry needs a label that
 * not all entries of its list have.
 */
class DocCategoryTest {

    private final CamelCatalog catalog = new DefaultCamelCatalog();

    @Test
    void dataFormatHasCategory() {
        List<String> missing = new ArrayList<>();
        for (String name : catalog.findDataFormatNames()) {
            if (!hasCategory(catalog.dataFormatModel(name).getLabel(), Set.of("dataformat", "transformation"))) {
                missing.add(name);
            }
        }
        assertEquals(List.of(), missing, "Add a label in @Metadata of the model class");
    }

    @Test
    void languageHasCategory() {
        List<String> missing = new ArrayList<>();
        for (String name : catalog.findLanguageNames()) {
            if (!hasCategory(catalog.languageModel(name).getLabel(), Set.of("language"))) {
                missing.add(name);
            }
        }
        assertEquals(List.of(), missing, "Add a label in @Metadata of the model class");
    }

    @Test
    void miscellaneousComponentHasCategory() {
        List<String> missing = new ArrayList<>();
        for (String name : catalog.findOtherNames()) {
            if (!hasCategory(catalog.otherModel(name).getLabel(), Set.of())) {
                missing.add(name);
            }
        }
        assertEquals(List.of(), missing, "Add a label property in pom.xml");
    }

    private static boolean hasCategory(String label, Set<String> common) {
        return label != null && !label.isBlank() && !common.containsAll(List.of(label.split(",")));
    }
}
