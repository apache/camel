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
package org.apache.camel.component.jsonvalidator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class JsonValidatorContentCacheTest extends CamelTestSupport {

    private static final String SCHEMA_ID_ONLY
            = "{ \"type\": \"object\", \"properties\": { \"id\": { \"type\": \"integer\" } } }";
    private static final String SCHEMA_NAME_REQUIRED
            = "{ \"type\": \"object\", \"properties\": { \"id\": { \"type\": \"integer\" } }, \"required\": [ \"name\" ] }";
    private static final String BODY = "{ \"id\": 1 }";

    @TempDir
    Path dir;

    private Path schemaFile;

    @BeforeEach
    void writeSchema() throws Exception {
        schemaFile = dir.resolve("schema.json");
        Files.writeString(schemaFile, SCHEMA_ID_ONLY);
    }

    private String uri(String options) {
        return "json-validator:file:" + schemaFile.toAbsolutePath() + options;
    }

    @Test
    void contentCacheFalseLoadsChangedSchema() throws Exception {
        String uri = uri("?contentCache=false");
        template.requestBody(uri, BODY);

        Files.writeString(schemaFile, SCHEMA_NAME_REQUIRED);

        assertThatThrownBy(() -> template.requestBody(uri, BODY))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(JsonValidationException.class);
    }

    @Test
    void contentCacheTrueKeepsSchemaUntilCleared() throws Exception {
        String uri = uri("");
        template.requestBody(uri, BODY);

        Files.writeString(schemaFile, SCHEMA_NAME_REQUIRED);

        // the cached schema is still used
        template.requestBody(uri, BODY);

        context.getEndpoint(uri, JsonValidatorEndpoint.class).clearContentCache();
        assertThatThrownBy(() -> template.requestBody(uri, BODY))
                .isInstanceOf(CamelExecutionException.class)
                .hasCauseInstanceOf(JsonValidationException.class);
    }

    @Test
    void errorHandlerGetsTheSchemaThatValidated() throws Exception {
        Files.writeString(schemaFile, SCHEMA_NAME_REQUIRED);
        String uri = uri("?contentCache=false");
        RecordingErrorHandler handler = new RecordingErrorHandler();
        context.getEndpoint(uri, JsonValidatorEndpoint.class).setErrorHandler(handler);

        // a validation error, and a body that is not JSON
        template.requestBody(uri, BODY);
        template.requestBody(uri, "not json");

        assertThat(handler.schemas).hasSize(2).doesNotContainNull();
    }

    private static final class RecordingErrorHandler implements JsonValidatorErrorHandler {
        private final List<Schema> schemas = new ArrayList<>();

        @Override
        public void handleErrors(Exchange exchange, Schema schema, Set<Error> errors) {
            schemas.add(schema);
        }

        @Override
        public void handleErrors(Exchange exchange, Schema schema, Exception e) {
            schemas.add(schema);
        }
    }
}
