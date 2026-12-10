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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.component.test.TestProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@link ApiComponentGeneratorMojo} for javasource parser
 */
public class ApiJavaSourceComponentGeneratorMojoTest extends AbstractGeneratorMojoTest {

    @Test
    public void testExecute() throws Exception {

        final File collectionFile = new File(OUT_DIR, PACKAGE_PATH + COMPONENT_NAME + "ApiCollection.java");

        // delete target files to begin
        collectionFile.delete();

        final ApiComponentGeneratorMojo mojo = createGeneratorMojo();

        mojo.execute();

        // check target file was generated
        assertExists(collectionFile);
    }

    @Test
    public void testSignaturesUseSubstitutedArgumentNames() throws Exception {
        final File configFile = new File(OUT_DIR, COMPONENT_PACKAGE_PATH + "TestProxyEndpointConfiguration.java");
        configFile.delete();

        final ApiComponentGeneratorMojo mojo = createGeneratorMojo();
        mojo.apis[0].setSubstitutions(new Substitution[] {
                new Substitution("^greetUs$", "name1", null, "firstName", false),
                new Substitution("^greetAll$", "names", "java.util.List", "nameList", false),
                new Substitution("^greetWildcard$", "wildcardNames", null, "wildcards", false) });

        mojo.execute();

        assertExists(configFile);
        final String config = Files.readString(configFile.toPath());
        // the signatures in @ApiMethod (which goes into the catalog) must use the names the endpoint expects
        assertTrue(config.contains("greetUs(String firstName, String name2)"), config);
        assertTrue(config.contains("greetAll(java.util.List<String> nameList)"), config);
        assertTrue(config.contains("greetAll(java.util.Map peopleMap)"), config);
        assertTrue(config.contains("greetWildcard(String[] wildcards)"), config);
        assertTrue(config.contains("greetTimes(String name, int times)"), config);
        assertFalse(config.contains("String name1"), config);
        assertFalse(config.contains("List<String> names)"), config);
    }

    @Test
    public void testDescriptionsFile(@TempDir Path dir) throws Exception {
        final File configFile = new File(OUT_DIR, COMPONENT_PACKAGE_PATH + "TestProxyEndpointConfiguration.java");
        configFile.delete();

        final Path descriptions = dir.resolve("api-descriptions.properties");
        Files.writeString(descriptions, """
                # greetTimes and greetWildcard have no Javadoc
                test.greetTimes = Greets the name several times
                test.greetTimes.times = How many times to greet "the name"
                test.greetWildcard.wildcards = The names to greet, by their catalog name
                *.name = The name from the descriptions file
                # sayHi has Javadoc, which the descriptions file overrides
                test.sayHi = Says hi from the descriptions file
                test.*.hello = Whether to say hello instead of hi
                # greetList has a return type with a space in it
                test.greetList.people = The names of the descriptions file
                """);

        final ApiComponentGeneratorMojo mojo = createGeneratorMojo();
        mojo.apiDescriptionsFile = descriptions.toFile();
        mojo.apis[0].setSubstitutions(new Substitution[] {
                new Substitution("^greetWildcard$", "wildcardNames", null, "wildcards", false) });

        mojo.execute();

        assertExists(configFile);
        final String config = Files.readString(configFile.toPath());
        assertTrue(config.contains("methodName = \"greetTimes\", description=\"Greets the name several times\""), config);
        assertTrue(config.contains("description=\"How many times to greet \\\"the name\\\"\""), config);
        assertTrue(config.contains("description=\"The names to greet, by their catalog name\""), config);
        assertTrue(config.contains("methodName = \"greetTimes\", description=\"The name from the descriptions file\""), config);
        // the descriptions file wins over the Javadoc of the source
        assertTrue(config.contains("methodName = \"sayHi\", description=\"Says hi from the descriptions file\""), config);
        assertTrue(config.contains("description=\"Whether to say hello instead of hi\""), config);
        assertFalse(config.contains("Just saying hi"), config);
        assertFalse(config.contains("Should we say hello or hi"), config);
        // the Javadoc of the method is found although its return type has a space
        assertTrue(config.contains("methodName = \"greetList\", description=\"Greets the names of a list\""), config);
        assertTrue(config.contains("methodName = \"greetList\", description=\"The names of the descriptions file\""), config);
    }

    @Test
    public void testOptionalPerMethodInGeneratedConfiguration() throws Exception {
        final String config = generateConfiguration(createGeneratorMojo());

        // name is optional for sayHi (sayHi() and sayHi(boolean) lack it) but required for greetMe and greetTimes,
        // so the field is not optional for every method
        assertTrue(config
                .contains(
                        "@ApiParam(optional = false, apiMethods = {@ApiMethod(methodName = \"greetMe\", description=\"Your name\"), "
                          + "@ApiMethod(methodName = \"greetTimes\"), @ApiMethod(methodName = \"sayHi\", description=\"Your name\", optional = true)})"),
                config);
        // hello is only in sayHi(boolean), so it is optional for its only method and for the field
        assertTrue(config.contains(
                "@ApiParam(optional = true, apiMethods = {@ApiMethod(methodName = \"sayHi\", description=\"Should we say hello or hi\", optional = true)})"),
                config);
    }

    @Test
    public void testRequiredOptionsInheritedFromTheCommonConfiguration() throws Exception {
        final ApiComponentGeneratorMojo mojo = createGeneratorMojo();
        // set for all the apis, as the api sets no required options of its own
        mojo.requiredOptions = new String[] { "hello" };

        final String config = generateConfiguration(mojo);

        assertTrue(config.contains(
                "@ApiParam(optional = false, apiMethods = {@ApiMethod(methodName = \"sayHi\", description=\"Should we say hello or hi\")})"),
                config);
        assertTrue(config
                .contains(
                        "@ApiParam(optional = false, apiMethods = {@ApiMethod(methodName = \"greetMe\", description=\"Your name\"), "
                          + "@ApiMethod(methodName = \"greetTimes\"), @ApiMethod(methodName = \"sayHi\", description=\"Your name\", optional = true)})"),
                config);
    }

    @Test
    public void testRequiredOptionsOfTheApiReplaceTheCommonOnes() throws Exception {
        final ApiComponentGeneratorMojo mojo = createGeneratorMojo();
        mojo.requiredOptions = new String[] { "hello" };
        // the api has its own list, which replaces the common one (it is not merged with it)
        mojo.apis[0].setRequiredOptions(new String[] { "name" });

        final String config = generateConfiguration(mojo);

        assertTrue(config.contains(
                "@ApiParam(optional = true, apiMethods = {@ApiMethod(methodName = \"sayHi\", description=\"Should we say hello or hi\", optional = true)})"),
                config);
        assertTrue(config
                .contains(
                        "@ApiParam(optional = false, apiMethods = {@ApiMethod(methodName = \"greetMe\", description=\"Your name\"), "
                          + "@ApiMethod(methodName = \"greetTimes\"), @ApiMethod(methodName = \"sayHi\", description=\"Your name\")})"),
                config);
    }

    private static String generateConfiguration(ApiComponentGeneratorMojo mojo) throws Exception {
        final File configFile = new File(OUT_DIR, COMPONENT_PACKAGE_PATH + "TestProxyEndpointConfiguration.java");
        configFile.delete();
        mojo.execute();
        return Files.readString(configFile.toPath());
    }

    @Override
    protected ApiComponentGeneratorMojo createGeneratorMojo() {
        final ApiComponentGeneratorMojo mojo = new ApiComponentGeneratorMojo();
        configureSourceGeneratorMojo(mojo);

        mojo.apis = new ApiProxy[1];
        mojo.apis[0] = new ApiProxy();
        mojo.apis[0].setApiName("test");
        mojo.apis[0].setProxyClass(TestProxy.class.getName());
        final FromJavasource fromJavasource = new FromJavasource();
        fromJavasource.setExcludePackages(JavaSourceApiMethodGeneratorMojo.DEFAULT_EXCLUDE_PACKAGES);
        mojo.apis[0].setFromJavasource(fromJavasource);

        return mojo;
    }

}
