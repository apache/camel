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

import java.util.Map;

import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiPanelValidatedSourceTest {

    @Test
    void appendsValidatedSourceWhenFinalAnswerOnlyContainsASummary() {
        String yaml = "- route:\n    id: saga-orchestrator\n";
        String answer = ValidatedSourceSupport.withValidatedSources("Validation passed. The Saga route is ready.",
                Map.of("recipe.camel.yaml", yaml));

        assertTrue(answer.contains("Validated source (`recipe.camel.yaml`):"));
        assertTrue(answer.contains("```yaml"));
        assertTrue(answer.contains(yaml.strip()));
    }

    @Test
    void capturesInlineYamlWithoutFileUsingTheValidatorDefaultName() {
        String yaml = "- route:\\n    id: inline-default-name\\n";
        JsonObject arguments = new JsonObject();
        arguments.put("content", yaml);

        ValidatedSourceSupport support = new ValidatedSourceSupport();
        JsonObject validation = new JsonObject();
        validation.put("valid", true);
        support.capture(TuiToolRegistry.VALIDATE_TOOL, arguments, validation.toJson());

        String answer = support.append("Validation passed.");
        assertTrue(answer.contains("Validated source (`routes.camel.yaml`):"));
        assertTrue(answer.contains("```yaml"));
        assertTrue(answer.contains(yaml.strip()));
    }

    @Test
    void doesNotAppendTheSameSourceTwice() {
        String yaml = "- route:\n    id: saga-orchestrator\n";
        String answer = "```yaml\n" + yaml + "```";

        assertEquals(answer, ValidatedSourceSupport.withValidatedSources(answer, Map.of("recipe.yaml", yaml)));
    }

    @Test
    void onlyCapturesSuccessfulValidationResults() {
        assertTrue(ValidatedSourceSupport.validationSucceeded("{\"valid\":true,\"errors\":[]}"));
        assertFalse(ValidatedSourceSupport.validationSucceeded("{\"valid\":false,\"errors\":[\"bad yaml\"]}"));
        assertFalse(ValidatedSourceSupport.validationSucceeded("not json"));
    }
}
