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
package org.apache.camel.component.validator;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.Test;

/**
 * Integration test for CAMEL-27866: validates that a schema with a {@code file:} schemaLocation import is correctly
 * resolved by {@link DefaultLSResourceResolver}.
 */
class ValidatorFileImportTest extends ContextTestSupport {

    private static final String VALID_MSG
            = "<r:root xmlns:r='http://example.com/root'><r:name>Alice</r:name></r:root>";
    private static final String INVALID_MSG
            = "<r:root xmlns:r='http://example.com/root'></r:root>";

    private Path mainXsd;

    @Test
    void testValidMessagePassesWithFileImport() throws Exception {
        MockEndpoint valid = getMockEndpoint("mock:valid");
        valid.expectedMessageCount(1);

        template.sendBody("direct:start", VALID_MSG);

        MockEndpoint.assertIsSatisfied(valid);
    }

    @Test
    void testInvalidMessageFailsWithFileImport() throws Exception {
        MockEndpoint invalid = getMockEndpoint("mock:invalid");
        invalid.expectedMessageCount(1);

        template.sendBody("direct:start-catch", INVALID_MSG);

        MockEndpoint.assertIsSatisfied(invalid);
    }

    @Override
    protected RouteBuilder createRouteBuilder() throws Exception {
        Path schemaDir = testDirectory("schemas", true);

        // Write the imported type schema
        Path typesXsd = schemaDir.resolve("types.xsd");
        Files.writeString(typesXsd,
                "<?xml version='1.0' encoding='UTF-8'?>\n"
                                    + "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'\n"
                                    + "  targetNamespace='http://example.com/types'\n"
                                    + "  elementFormDefault='qualified'>\n"
                                    + "  <xs:simpleType name='nameType'>\n"
                                    + "    <xs:restriction base='xs:string'/>\n"
                                    + "  </xs:simpleType>\n"
                                    + "</xs:schema>\n");

        // Write the main schema that imports types.xsd via a file: URI
        mainXsd = schemaDir.resolve("main.xsd");
        String typesFileUri = typesXsd.toUri().toString();
        Files.writeString(mainXsd,
                "<?xml version='1.0' encoding='UTF-8'?>\n"
                                   + "<xs:schema xmlns:xs='http://www.w3.org/2001/XMLSchema'\n"
                                   + "  xmlns:t='http://example.com/types'\n"
                                   + "  targetNamespace='http://example.com/root'\n"
                                   + "  elementFormDefault='qualified'>\n"
                                   + "  <xs:import namespace='http://example.com/types' schemaLocation='" + typesFileUri
                                   + "'/>\n"
                                   + "  <xs:element name='root'>\n"
                                   + "    <xs:complexType><xs:sequence>\n"
                                   + "      <xs:element name='name' type='t:nameType'/>\n"
                                   + "    </xs:sequence></xs:complexType>\n"
                                   + "  </xs:element>\n"
                                   + "</xs:schema>\n");

        String validatorUri = "validator:" + mainXsd.toUri();

        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to(validatorUri)
                        .to("mock:valid");

                from("direct:start-catch")
                        .doTry()
                        .to(validatorUri)
                        .to("mock:valid")
                        .doCatch(ValidationException.class)
                        .to("mock:invalid")
                        .end();
            }
        };
    }
}
