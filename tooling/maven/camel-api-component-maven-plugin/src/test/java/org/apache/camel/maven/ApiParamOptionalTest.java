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
package org.apache.camel.maven;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.component.test.TestProxy;
import org.apache.camel.support.component.ApiMethodArg;
import org.apache.camel.support.component.ApiMethodParser;
import org.apache.camel.support.component.ArgumentSubstitutionParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Whether an API parameter is optional is decided per method, as a parameter can be required for one method and
 * optional for another (the catalog shows it per method).
 */
public class ApiParamOptionalTest {

    private final JavaSourceApiMethodGeneratorMojo mojo = new JavaSourceApiMethodGeneratorMojo();

    private static List<ApiMethodParser.ApiMethodModel> parse() {
        ArgumentSubstitutionParser<TestProxy> parser
                = new ArgumentSubstitutionParser<>(TestProxy.class, new ArgumentSubstitutionParser.Substitution[0]);
        parser.setSignatures(List.of(
                "String sayHi()",
                "String sayHi(String name)",
                "String greetMe(String name)",
                "String greetUs(String name1, String name2)"));
        parser.addSignatureArguments("String sayHi(String name)", args("name"));
        parser.addSignatureArguments("String greetMe(String name)", args("name"));
        parser.addSignatureArguments("String greetUs(String name1, String name2)", args("name1", "name2"));
        // title is set with a setter of the API (not a method argument), which makes it optional for greetUs
        parser.addSignatureProperties("String greetUs(String name1, String name2)", args("title"));
        return parser.parse();
    }

    private static Map<String, String> args(String... names) {
        Map<String, String> answer = new LinkedHashMap<>();
        for (String name : names) {
            answer.put(name, "java.lang.String");
        }
        return answer;
    }

    private static ApiMethodArg argument(List<ApiMethodParser.ApiMethodModel> models, String name) {
        return models.stream().flatMap(m -> m.getArgumentsAndProperties().stream())
                .filter(a -> a.getName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    public void testOptionalWhenMissingFromAnOverload() {
        List<ApiMethodParser.ApiMethodModel> models = parse();

        // sayHi() has no name, so name is optional for sayHi; greetMe has a single signature that needs it
        assertTrue(mojo.isOptionalParameter(models, "sayHi", "name"));
        assertFalse(mojo.isOptionalParameter(models, "greetMe", "name"));
        assertEquals("{@ApiMethod(methodName = \"greetMe\"), @ApiMethod(methodName = \"sayHi\", optional = true)}",
                mojo.getApiMethodsForParam(sorted(models), argument(models, "name")));
        // the field is not optional for every method
        assertFalse(mojo.isOptionalParameter(models, argument(models, "name")));
    }

    @Test
    public void testSetterIsOptional() {
        List<ApiMethodParser.ApiMethodModel> models = parse();

        assertFalse(mojo.isOptionalParameter(models, "greetUs", "name1"));
        assertTrue(mojo.isOptionalParameter(models, "greetUs", "title"));
        assertTrue(mojo.isOptionalParameter(models, argument(models, "title")));
    }

    @Test
    public void testRequiredOptionWinsOverSetter() {
        List<ApiMethodParser.ApiMethodModel> models = parse();
        // the API itself requires the value although it is set with a setter
        mojo.requiredOptions = new String[] { "title" };

        assertFalse(mojo.isOptionalParameter(models, "greetUs", "title"));
        assertFalse(mojo.isOptionalParameter(models, argument(models, "title")));
        assertEquals("{@ApiMethod(methodName = \"greetUs\")}",
                mojo.getApiMethodsForParam(models, argument(models, "title")));
    }

    @Test
    public void testNullableOptionIsOptional() {
        List<ApiMethodParser.ApiMethodModel> models = parse();
        // a nullable option can be left out, then null is passed to the method
        mojo.nullableOptions = new String[] { "name" };

        assertTrue(mojo.isOptionalParameter(models, "greetMe", "name"));
        assertTrue(mojo.isOptionalParameter(models, argument(models, "name")));
    }

    @Test
    public void testOneEntryPerMethodWhenEveryOverloadHasTheParameter() {
        ArgumentSubstitutionParser<TestProxy> parser
                = new ArgumentSubstitutionParser<>(TestProxy.class, new ArgumentSubstitutionParser.Substitution[0]);
        parser.setSignatures(List.of("String sayHi()", "String sayHi(String name)", "String greetMe(String name)"));
        parser.addSignatureArguments("String sayHi(String name)", args("name"));
        parser.addSignatureArguments("String greetMe(String name)", args("name"));
        // sayHi() takes the name with a setter, so every overload has it
        parser.addSignatureProperties("String sayHi()", args("name"));
        List<ApiMethodParser.ApiMethodModel> models = parser.parse();

        // each method is listed once (the overloads of sayHi used to list it twice), and the setter makes name
        // optional for sayHi
        assertEquals("{@ApiMethod(methodName = \"greetMe\"), @ApiMethod(methodName = \"sayHi\", optional = true)}",
                mojo.getApiMethodsForParam(sorted(models), argument(models, "name")));
    }

    @Test
    public void testExtraOptionThatNoMethodDeclares() {
        List<ApiMethodParser.ApiMethodModel> models = parse();
        // an extra option of the plugin configuration, which no method signature has
        ApiMethodArg extra = ApiMethodArg.arg("keyPredicate", String.class);

        assertEquals("{}", mojo.getApiMethodsForParam(models, extra));
        assertFalse(mojo.isOptionalParameter(models, extra));
        mojo.nullableOptions = new String[] { "keyPredicate" };
        assertTrue(mojo.isOptionalParameter(models, extra));
        mojo.requiredOptions = new String[] { "keyPredicate" };
        assertFalse(mojo.isOptionalParameter(models, extra));
    }

    private static List<ApiMethodParser.ApiMethodModel> sorted(List<ApiMethodParser.ApiMethodModel> models) {
        return models.stream().sorted((a, b) -> a.getName().compareTo(b.getName())).toList();
    }
}
