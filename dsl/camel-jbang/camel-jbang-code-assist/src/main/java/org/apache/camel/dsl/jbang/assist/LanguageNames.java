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

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.LanguageModel;

/**
 * The languages to offer when completing camel.language.<name>.<option>.
 */
public final class LanguageNames {

    private LanguageNames() {
    }

    /**
     * The languages that have options of their own, as camel.language.<name>.<option> of any other fails at startup.
     */
    public static List<String> withOptions(CamelCatalog catalog) {
        return catalog.findLanguageNames().stream()
                .filter(name -> {
                    LanguageModel model = catalog.languageModel(name);
                    return model != null && !model.getConfigurationOptions().isEmpty();
                }).toList();
    }
}
