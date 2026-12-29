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
package org.apache.camel.java.out;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.apache.camel.model.A2ASubTaskDefinition;
import org.apache.camel.model.ChoiceDefinition;
import org.apache.camel.model.ChunkDefinition;
import org.apache.camel.model.FilterDefinition;
import org.apache.camel.model.FromDefinition;
import org.apache.camel.model.LogDefinition;
import org.apache.camel.model.MulticastDefinition;
import org.apache.camel.model.OtherwiseDefinition;
import org.apache.camel.model.RemoveHeaderDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SetHeaderDefinition;
import org.apache.camel.model.SetVariableDefinition;
import org.apache.camel.model.SplitDefinition;
import org.apache.camel.model.SwitchDefinition;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.model.ToDynamicDefinition;
import org.apache.camel.model.TransformDefinition;
import org.apache.camel.model.WhenDefinition;
import org.apache.camel.model.WireTapDefinition;
import org.apache.camel.model.chunker.RecursiveSplitterDefinition;
import org.apache.camel.model.chunker.WordSplitterDefinition;
import org.apache.camel.model.language.ConstantExpression;
import org.apache.camel.model.language.HeaderExpression;
import org.apache.camel.model.language.JsonPathExpression;
import org.apache.camel.model.language.SimpleExpression;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class JavaDslModelWriterTest {

    @Test
    void switchExportPreservesDisabledAndCaseMetadata() {
        SwitchDefinition sw = new RouteDefinition().doSwitch().header("decision");
        sw.id("dispatch").disabled(true).description("Table dispatch").note("dispatch note");
        sw.doCase("billing").id("billingCase").description("Billing destination").note("case note").to("mock:billing");
        sw.otherwise("mock:review");
        JavaDslModelWriter writer = new JavaDslModelWriter();
        String java = writer.writeSwitchDefinition(sw);
        Assertions.assertTrue(java.contains(".doSwitch(header(\"decision\"))"), java);
        Assertions.assertTrue(java.contains(".disabled(\"true\")"), java);
        Assertions.assertTrue(java.contains(".id(\"dispatch\")"), java);
        Assertions.assertTrue(java.contains(".description(\"Table dispatch\")"), java);
        Assertions.assertTrue(java.contains(".id(\"billingCase\")"), java);
        Assertions.assertTrue(java.contains(".note(\"case note\")"), java);
        Assertions.assertTrue(java.contains(".otherwise(\"mock:review\")"), java);
        sw.setCustomId(false);
        sw.getCases().get(0).setCustomId(false);
        java = writer.writeSwitchDefinition(sw);
        Assertions.assertFalse(java.contains(".id("), java);
    }

    private String loadExpected(String name) throws IOException {
        return Files.readString(Paths.get("src/test/resources/" + name));
    }

    @Test
    public void testSimpleRoute() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));
        route.addOutput(new LogDefinition("${body}"));
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-simple.txt"), out);
    }

    @Test
    public void testChoice() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        ChoiceDefinition choice = new ChoiceDefinition();

        WhenDefinition when1 = new WhenDefinition();
        when1.setExpression(new SimpleExpression("${header.type} == 'a'"));
        when1.addOutput(new ToDefinition("mock:a"));
        choice.getWhenClauses().add(when1);

        WhenDefinition when2 = new WhenDefinition();
        when2.setExpression(new SimpleExpression("${header.type} == 'b'"));
        when2.addOutput(new ToDefinition("mock:b"));
        choice.getWhenClauses().add(when2);

        OtherwiseDefinition ow = new OtherwiseDefinition();
        ow.addOutput(new ToDefinition("mock:other"));
        choice.setOtherwise(ow);

        route.addOutput(choice);
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-choice.txt"), out);
    }

    @Test
    public void testFilter() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        FilterDefinition filter = new FilterDefinition();
        filter.setExpression(new SimpleExpression("${header.foo} == 'bar'"));
        filter.addOutput(new ToDefinition("mock:filtered"));
        route.addOutput(filter);
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-filter.txt"), out);
    }

    @Test
    public void testSplit() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        SplitDefinition split = new SplitDefinition();
        split.setExpression(new SimpleExpression("${body}"));
        split.setStreaming("true");
        split.addOutput(new ToDefinition("mock:split"));
        route.addOutput(split);
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-split.txt"), out);
    }

    @Test
    public void testSetHeaderAndTransform() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        SetHeaderDefinition sh = new SetHeaderDefinition();
        sh.setName("myHeader");
        sh.setExpression(new ConstantExpression("myValue"));
        route.addOutput(sh);

        SetVariableDefinition sv = new SetVariableDefinition();
        sv.setName("myVar");
        sv.setExpression(new SimpleExpression("${body}"));
        route.addOutput(sv);

        TransformDefinition transform = new TransformDefinition();
        transform.setExpression(new SimpleExpression("Hello ${body}"));
        route.addOutput(transform);

        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-set-header.txt"), out);
    }

    @Test
    public void testWireTap() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        WireTapDefinition<?> wt = new WireTapDefinition<>();
        wt.setUri("mock:tap");
        route.addOutput(wt);
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertEquals(loadExpected("java-dsl-wiretap.txt"), out);
    }

    @Test
    public void testMulticast() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        MulticastDefinition multicast = new MulticastDefinition();
        multicast.addOutput(new ToDefinition("mock:a"));
        multicast.addOutput(new ToDefinition("mock:b"));
        multicast.addOutput(new ToDefinition("mock:c"));
        route.addOutput(multicast);

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.contains(".multicast()"));
        Assertions.assertTrue(out.contains(".to(\"mock:a\")"));
        Assertions.assertTrue(out.contains(".to(\"mock:b\")"));
        Assertions.assertTrue(out.contains(".to(\"mock:c\")"));
        Assertions.assertTrue(out.contains(".end()"));
    }

    @Test
    public void testToD() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));
        route.addOutput(new ToDynamicDefinition("${header.target}"));
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.contains(".toD(\"${header.target}\")"));
    }

    @Test
    public void testRemoveHeader() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));
        route.addOutput(new RemoveHeaderDefinition("CamelHttpPath"));
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.contains(".removeHeader(\"CamelHttpPath\")"));
    }

    @Test
    public void testA2ASubTask() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        A2ASubTaskDefinition subTask = new A2ASubTaskDefinition();
        subTask.setEmitBefore("Before ${body}");
        subTask.setEmitAfter("After ${body}");
        subTask.setEmitOnError("Failed ${exception.message}");
        subTask.setFailIfNoTaskContext("true");
        subTask.addOutput(new ToDefinition("mock:result"));
        route.addOutput(subTask);

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.contains(".a2aSubTask()"));
        Assertions.assertTrue(out.contains(".emitBefore(\"Before ${body}\")"));
        Assertions.assertTrue(out.contains(".emitAfter(\"After ${body}\")"));
        Assertions.assertTrue(out.contains(".emitOnError(\"Failed ${exception.message}\")"));
        Assertions.assertTrue(out.contains(".failIfNoTaskContext(true)"));
    }

    @Test
    public void testChunker() throws Exception {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setId("myRoute");
        route.setInput(new FromDefinition("direct:start"));

        RecursiveSplitterDefinition recursive = new RecursiveSplitterDefinition();
        recursive.setMaxSegmentSize("512");
        recursive.setMaxOverlap("{{chunk.overlap}}");
        recursive.setTokenCountEstimator("open-ai");
        recursive.setModelName("gpt-4o-mini");
        recursive.setParser("#myParser");
        recursive.setTextSegments("true");
        ChunkDefinition chunk = new ChunkDefinition(recursive);
        chunk.setId("chunk1");
        chunk.setDisabled("true");
        route.addOutput(chunk);
        route.addOutput(new ToDefinition("mock:result"));

        // one line, to compare the chain
        String out = writer.writeRouteDefinition(route).replaceAll("\\s*\\n\\s*", "");
        Assertions.assertTrue(out.contains(".chunk(chunker().recursive().maxSegmentSize(512)"
                                           + ".maxOverlap(\"{{chunk.overlap}}\").tokenCountEstimator(\"open-ai\")"
                                           + ".modelName(\"gpt-4o-mini\").parser(\"#myParser\").textSegments().end())"
                                           + ".id(\"chunk1\").disabled(\"true\")"),
                out);
        Assertions.assertTrue(out.contains(".to(\"mock:result\")"), out);
    }

    @Test
    public void testChunkerSizeWithLeadingZero() throws Exception {
        // Camel reads 010 as the decimal 10, Java as the octal 8: the String variant keeps it
        JavaDslModelWriter writer = new JavaDslModelWriter();
        RouteDefinition route = new RouteDefinition();
        route.setInput(new FromDefinition("direct:start"));
        WordSplitterDefinition word = new WordSplitterDefinition();
        word.setMaxSegmentSize("010");
        word.setMaxOverlap("0");
        route.addOutput(new ChunkDefinition(word));

        String out = writer.writeRouteDefinition(route).replaceAll("\\s*\\n\\s*", "");
        Assertions.assertTrue(out.contains(".chunk(chunker().word().maxSegmentSize(\"010\").maxOverlap(0).end())"), out);
    }

    @Test
    public void testExpressionLanguages() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setInput(new FromDefinition("direct:start"));

        FilterDefinition filter1 = new FilterDefinition();
        filter1.setExpression(new SimpleExpression("${header.foo}"));
        filter1.addOutput(new ToDefinition("mock:simple"));
        route.addOutput(filter1);

        FilterDefinition filter2 = new FilterDefinition();
        filter2.setExpression(new HeaderExpression("bar"));
        filter2.addOutput(new ToDefinition("mock:header"));
        route.addOutput(filter2);

        FilterDefinition filter3 = new FilterDefinition();
        filter3.setExpression(new JsonPathExpression("$.store.book"));
        filter3.addOutput(new ToDefinition("mock:jsonpath"));
        route.addOutput(filter3);

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.contains("filter(simple(\"${header.foo}\"))"));
        Assertions.assertTrue(out.contains("filter(header(\"bar\"))"));
        Assertions.assertTrue(out.contains("filter(jsonpath(\"$.store.book\"))"));
    }

    @Test
    public void testRouteWithoutId() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route = new RouteDefinition();
        route.setInput(new FromDefinition("direct:start"));
        route.addOutput(new ToDefinition("mock:result"));

        String out = writer.writeRouteDefinition(route);
        Assertions.assertTrue(out.startsWith("from(\"direct:start\")"));
        Assertions.assertFalse(out.contains(".routeId("));
        Assertions.assertTrue(out.contains(".to(\"mock:result\")"));
    }

    @Test
    public void testWriterIsReusable() {
        JavaDslModelWriter writer = new JavaDslModelWriter();

        RouteDefinition route1 = new RouteDefinition();
        route1.setId("route1");
        route1.setInput(new FromDefinition("direct:a"));
        route1.addOutput(new ToDefinition("mock:a"));

        RouteDefinition route2 = new RouteDefinition();
        route2.setId("route2");
        route2.setInput(new FromDefinition("direct:b"));
        route2.addOutput(new ToDefinition("mock:b"));

        String out1 = writer.writeRouteDefinition(route1);
        String out2 = writer.writeRouteDefinition(route2);

        Assertions.assertTrue(out1.contains("direct:a"));
        Assertions.assertTrue(out2.contains("direct:b"));
        Assertions.assertFalse(out1.contains("direct:b"));
        Assertions.assertFalse(out2.contains("direct:a"));
    }

    @Test
    public void testRestConfigurationClientError() {
        RestConfigurationDefinition rc = new RestConfigurationDefinition()
                .clientError(400, "{\"reasons\": ${toJson(${variable.CamelRestErrorReasons})}}");

        String java = new JavaDslModelWriter().writeRestConfiguration(rc);

        assertTrue(java.contains(
                ".clientError(\"400\", \"{\\\"reasons\\\": ${toJson(${variable.CamelRestErrorReasons})}}\")"), java);
    }

    @Test
    public void testRestConfigurationProperties() {
        RestConfigurationDefinition rc = new RestConfigurationDefinition()
                .apiProperty("api.title", "My API")
                .corsHeaderProperty("Access-Control-Allow-Origin", "*")
                .validationLevelProperty("validation.request", "WARN");

        String java = new JavaDslModelWriter().writeRestConfiguration(rc);

        // CAMEL-28995: not corsHeaders and validationLevels, which are not methods of the Java DSL
        assertTrue(java.contains(".apiProperty(\"api.title\", \"My API\")"), java);
        assertTrue(java.contains(".corsHeaderProperty(\"Access-Control-Allow-Origin\", \"*\")"), java);
        assertTrue(java.contains(".validationLevelProperty(\"validation.request\", \"WARN\")"), java);
    }
}
