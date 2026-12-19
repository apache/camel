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
package org.apache.camel.dsl.jbang.core.commands.action;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * camel transform message: what it asks the Camel it started to transform, and how it shows the answer.
 */
@ExtendWith(MockitoExtension.class)
class TransformMessageActionTest extends ActionCommandTestSupport {

    @TempDir
    Path dir;

    @Test
    void transformsTheMessage() throws Exception {
        TransformMessageAction command = command("--body=Hello World", "--language=simple", "--template=Bye ${body}",
                "--header=id=1", "--option=trim=true");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "Bye World"))).isEqualTo(CliExitCode.OK);

        JsonObject action = readActionFile(TEST_PID);
        assertThat(action.getString("action")).isEqualTo("transform");
        assertThat(action.getString("language")).isEqualTo("simple");
        assertThat(action.getString("template")).isEqualTo("Bye ${body}");
        assertThat(action.getString("body")).isEqualTo("Hello World");
        JsonObject header = ((JsonArray) action.get("headers")).getMap(0);
        assertThat(header.getString("key") + "=" + header.getString("value")).isEqualTo("id=1");
        JsonObject option = ((JsonArray) action.get("options")).getMap(0);
        assertThat(option.getString("key") + "=" + option.getString("value")).isEqualTo("trim=true");
        assertThat(printer.getStdout()).contains("Message transformed (success)", " (3ms)", "Bye World");
    }

    @Test
    void outputGoesToTheFile() throws Exception {
        Path output = dir.resolve("out.json");
        TransformMessageAction command = command("--body=Hello", "--language=simple", "--template=Bye",
                "--output=" + output);

        assertThat(callWithResponse(command::doWatchCall, answer("success", "Bye"))).isEqualTo(CliExitCode.OK);

        assertThat(printer.getStdout()).contains("Output saved to file (success)").doesNotContain("Bye");
        JsonObject written = Jsoner.deserialize(Files.readString(output), (JsonObject) null);
        assertThat(written.getString("exchangeId")).isEqualTo("ex-1");
    }

    @Test
    void failedTransformationShowsTheException() throws Exception {
        TransformMessageAction command = command("--body=Hello", "--language=simple", "--template=${bean:nope}");
        JsonObject answer = answer("failed", null);
        answer.put("exception",
                new JsonObject(Map.of("type", "org.apache.camel.NoSuchBeanException", "message", "No bean: nope")));

        assertThat(callWithResponse(command::doWatchCall, answer)).isEqualTo(CliExitCode.FAILURE);

        assertThat(printer.getStdout()).contains("Failed (exception)", "No bean: nope");
    }

    @Test
    void anActionTheIntegrationFailsIsReported() throws Exception {
        TransformMessageAction command = command("--body=Hello", "--language=nope", "--template=Bye");
        // the answer of the camel-cli-connector when the action throws an exception: no message, no timestamp
        JsonObject failed = new JsonObject(Map.of("status", "failed", "error", "No language could be found for: nope"));

        assertThat(callWithResponse(command::doWatchCall, failed)).isEqualTo(CliExitCode.FAILURE);

        assertThat(printer.getStdout()).contains("Failed (exception)");
        assertThat(printer.getStderr()).contains("No language could be found for: nope");
    }

    @Test
    void coloredStatusLineIsKeptByThePrinter() throws Exception {
        TransformMessageAction command = command("--body=Hello", "--language=simple", "--template=Bye",
                "--logging-color=true");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "Bye"))).isEqualTo(CliExitCode.OK);

        String out = printer.getStdout().replaceAll("\u001B\\[[;\\d]*m", "");
        assertThat(out).contains(Long.toString(TEST_PID), "Message transformed (success)", " (3ms)");
    }

    @Test
    void headerWithoutValueIsAUsageError() {
        TransformMessageAction command = command("--body=Hello", "--language=simple", "--template=Bye", "--header=id");

        assertThatThrownBy(command::doWatchCall)
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessage("Header must be in key=value format, was: id");
    }

    @Test
    void templateAndLanguageAreRequired() throws Exception {
        assertThat(command("--body=Hello").doCall()).isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("Either source or template and one of language/component must be configured");

        assertThat(command("--body=Hello", "--language=simple").doCall()).isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("Both template and one of language/component must be configured");
    }

    @Test
    void templateFileThatDoesNotExistIsNotFound() throws Exception {
        Path template = dir.resolve("nope.txt");

        assertThat(command("--body=Hello", "--language=simple", "--template=file:" + template).doCall())
                .isEqualTo(CliExitCode.FILE_NOT_FOUND);

        assertThat(printer.getStderr()).contains("Template file does not exist: " + template);
    }

    /** CAMEL-28599: marshal sends the direction, and a body of JSON as the data it parses to. */
    @Test
    void marshalSendsTheDataOfAJsonBody() throws Exception {
        TransformMessageAction command
                = command("--body=[{\"sku\": \"MUG\"}]", "--dataformat=jacksonXml", "--direction=marshal");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "<ArrayList/>"))).isEqualTo(CliExitCode.OK);

        JsonObject action = readActionFile(TEST_PID);
        assertThat(action.getString("dataformat")).isEqualTo("jacksonXml");
        assertThat(action.getString("direction")).isEqualTo("marshal");
        assertThat(action.get("data")).isEqualTo(List.of(Map.of("sku", "MUG")));
    }

    @Test
    void unmarshalIsTheDirectionOfADataFormat() throws Exception {
        TransformMessageAction command = command("--body=a,b", "--dataformat=csv");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "[[a, b]]"))).isEqualTo(CliExitCode.OK);

        JsonObject action = readActionFile(TEST_PID);
        assertThat(action.getString("direction")).isEqualTo("unmarshal");
        assertThat(action.get("data")).isNull();
    }

    @Test
    void marshalNeedsADataFormat() throws Exception {
        assertThat(command("--body=Hello", "--language=simple", "--template=Bye", "--direction=marshal").doCall())
                .isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("--direction=marshal is for a data format: configure --dataformat");
    }

    @Test
    void anUnknownDirectionIsAUsageError() throws Exception {
        assertThat(command("--body={}", "--dataformat=json", "--direction=sideways").doCall())
                .isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("--direction is unmarshal or marshal, not sideways");
    }

    @Test
    void marshalNeedsCamel425() throws Exception {
        assertThat(command("--body={}", "--dataformat=json", "--direction=marshal", "--camel-version=4.24.0").doCall())
                .isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("--direction=marshal requires Camel version 4.25 or newer");
    }

    /** CAMEL-28599: the input and the output side by side, each under its class and shape. */
    @Test
    void compareShowsTheInputAndTheOutputSideBySide() throws Exception {
        Path csv = dir.resolve("orders.csv");
        Files.writeString(csv, "sku,qty\nMUG,2\n");
        TransformMessageAction command = command("--body=file:" + csv, "--dataformat=csv", "--option=useMaps=true",
                "--compare");
        JsonObject answer = answer("success", "[{sku=MUG, qty=2}]");
        JsonObject message = answer.getMap("message");
        JsonObject body = message.getMap("body");
        body.put("type", "java.util.ArrayList");
        answer.put("bodyShape", "a List of 1 element, a Map of 2 keys: sku, qty");
        answer.put("bodyJson", "[{\"sku\":\"MUG\",\"qty\":\"2\"}]");

        assertThat(callWithResponse(command::doWatchCall, answer)).isEqualTo(CliExitCode.OK);

        String out = printer.getStdout();
        assertThat(out).contains("Message transformed (success)");
        assertThat(out.lines().filter(l -> l.contains("Input: java.lang.String")).findFirst()).hasValueSatisfying(
                l -> assertThat(l).endsWith(" │ Output: java.util.ArrayList"));
        assertThat(out).contains(" │ a List of 1 element, a Map of 2 keys: sku, qty");
        assertThat(out.lines().filter(l -> l.startsWith("sku,qty")).findFirst())
                .hasValueSatisfying(l -> assertThat(l).endsWith(" │ [{\"sku\":\"MUG\",\"qty\":\"2\"}]"));
        assertThat(out).doesNotContain("Body");
    }

    @Test
    void compareShowsTheDataOfAMarshalAsItsClass() throws Exception {
        TransformMessageAction command = command("--body={\"a\": \"x/y\"}", "--dataformat=jacksonXml", "--direction=marshal",
                "--compare");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "<LinkedHashMap><a>x/y</a></LinkedHashMap>")))
                .isEqualTo(CliExitCode.OK);

        String out = printer.getStdout();
        // the Map the JSON parses to, as a route has it after unmarshal: json
        assertThat(out).contains("Input: java.util.LinkedHashMap", "a Map of 1 key: a",
                "Output: java.lang.String", "{\"a\":\"x/y\"}", "<LinkedHashMap><a>x/y</a></LinkedHashMap>");
    }

    /** Pretty prints JSON and XML for the view, and leaves other text, such as CSV, as it is. */
    @Test
    void prettyTextOfTheView() {
        assertThat(TransformMessageAction.prettyText("{\"a\":1}")).isEqualTo("{\n  \"a\": 1\n}");
        assertThat(TransformMessageAction.prettyText("<a><b>1</b></a>")).startsWith("<a>\n  <b>").endsWith("</a>");
        assertThat(TransformMessageAction.prettyText("sku,qty\nMUG,2\n")).isEqualTo("sku,qty\nMUG,2\n");
        assertThat(TransformMessageAction.prettyText("[not json")).isEqualTo("[not json");
    }

    /** A failed transformation shows the exception as before, not the view. */
    @Test
    void compareOfAFailureShowsTheException() throws Exception {
        TransformMessageAction command = command("--body=x", "--dataformat=json", "--compare");
        JsonObject answer = answer("failed", null);
        answer.put("exception",
                new JsonObject(Map.of("type", "java.io.IOException", "message", "Unrecognized token 'x'")));

        assertThat(callWithResponse(command::doWatchCall, answer)).isEqualTo(CliExitCode.FAILURE);

        assertThat(printer.getStdout()).contains("Failed (exception)", "Unrecognized token 'x'").doesNotContain("Input:");
    }

    /** CAMEL-28605: --json gives the answer of camel_eval_dataformat. */
    @Test
    void jsonGivesTheAnswerOfTheDataFormat() throws Exception {
        TransformMessageAction command = command("--body=sku,qty\nMUG,2", "--dataformat=csv", "--option=useMaps=true",
                "--json");
        JsonObject answer = answer("success", "[{sku=MUG, qty=2}]");
        JsonObject message = answer.getMap("message");
        JsonObject body = message.getMap("body");
        body.put("type", "java.util.ArrayList");
        answer.put("bodyShape", "a List of 1 element, a Map of 2 keys: sku, qty");
        answer.put("bodyJson", "[{\"sku\":\"MUG\",\"qty\":\"2\"}]");

        assertThat(callWithResponse(command::doWatchCall, answer)).isEqualTo(CliExitCode.OK);

        String out = printer.getStdout();
        assertThat(out).doesNotContain("Message transformed");
        JsonObject json = Jsoner.deserialize(out, (JsonObject) null);
        assertThat(json.getString("dataFormat")).isEqualTo("csv");
        assertThat(json.getString("direction")).isEqualTo("unmarshal");
        assertThat(json.getString("status")).isEqualTo("ok");
        assertThat(json.getString("output")).isEqualTo("[{\"sku\":\"MUG\",\"qty\":\"2\"}]");
        assertThat(json.getString("outputClass")).isEqualTo("java.util.ArrayList");
        assertThat(json.getString("outputShape")).isEqualTo("a List of 1 element, a Map of 2 keys: sku, qty");
        assertThat(json.getString("evaluatedIn")).isEqualTo("an empty Camel this command started (pid " + TEST_PID + ")");
    }

    /**
     * An option the data format does not have is an error that names the options it has; the integration would ignore
     * it, so the command stops before it asks.
     */
    @Test
    void jsonOfAnUnknownOptionNamesTheOptions() throws Exception {
        TransformMessageAction command = command("--body=a,b", "--dataformat=csv", "--option=useMap=true", "--json");

        assertThat(command.doWatchCall()).isEqualTo(CliExitCode.USAGE);

        JsonObject json = Jsoner.deserialize(printer.getStdout(), (JsonObject) null);
        assertThat(json.getString("status")).isEqualTo("error");
        assertThat(json.getString("error"))
                .startsWith("The data format csv has no option useMap; its options are: ")
                .contains("useMaps", "delimiter");
    }

    @Test
    void anUnknownOptionIsAUsageError() throws Exception {
        TransformMessageAction command = command("--body=a,b", "--dataformat=csv", "--option=useMap=true");

        assertThat(command.doWatchCall()).isEqualTo(CliExitCode.USAGE);

        assertThat(printer.getStderr()).contains("The data format csv has no option useMap; its options are: ");
    }

    @Test
    void jsonOfTheDataFormatOfJsonIsJackson() throws Exception {
        TransformMessageAction command = command("--body={\"a\":1}", "--dataformat=json", "--json");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "{a=1}"))).isEqualTo(CliExitCode.OK);

        // as camel_eval_dataformat: json is the jackson data format
        assertThat(readActionFile(TEST_PID).getString("dataformat")).isEqualTo("jackson");
        JsonObject json = Jsoner.deserialize(printer.getStdout(), (JsonObject) null);
        assertThat(json.getString("dataFormat")).isEqualTo("jackson");
        assertThat(json.getString("note")).contains("json is the jackson data format");
    }

    /** The command reads a body file:, and sends its text, as camel_eval_dataformat sends a sample. */
    @Test
    void theBodyFileIsSentAsText() throws Exception {
        Path csv = dir.resolve("orders.csv");
        Files.writeString(csv, "sku,qty\nMUG,2\n");
        TransformMessageAction command = command("--body=file:" + csv, "--dataformat=csv");

        assertThat(callWithResponse(command::doWatchCall, answer("success", "[[sku, qty], [MUG, 2]]")))
                .isEqualTo(CliExitCode.OK);

        JsonObject action = readActionFile(TEST_PID);
        assertThat(Jsoner.unescape(action.getString("body"))).isEqualTo("sku,qty\nMUG,2\n");
        assertThat(action.getBoolean("bodyIsText")).isTrue();
    }

    @Test
    void jsonNeedsADataFormat() throws Exception {
        assertThat(command("--body=Hello", "--language=simple", "--template=Bye", "--json").doCall())
                .isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("--json is for a data format: configure --dataformat");
    }

    @Test
    void jsonAndCompareAreTwoOutputs() throws Exception {
        assertThat(command("--body=a,b", "--dataformat=csv", "--json", "--compare").doCall())
                .isEqualTo(CliExitCode.USAGE);
        assertThat(printer.getStderr()).contains("--json and --compare are two outputs: configure one of them");
    }

    private TransformMessageAction command(String... args) {
        TransformMessageAction command = new CamelJBangMain().withPrinter(printer).command(new TransformMessageAction());
        CommandLineTestHelper.parse(command, args);
        if (!String.join(" ", args).contains("--logging-color")) {
            command.loggingColor = false;
        }
        // the Camel the command started, here the fake integration
        command.pid = TEST_PID;
        return command;
    }

    // the answer of the transform action of the integration
    private static JsonObject answer(String status, String transformed) {
        JsonObject answer = new JsonObject();
        answer.put("language", "simple");
        answer.put("exchangeId", "ex-1");
        answer.put("timestamp", 1_700_000_000_000L);
        answer.put("elapsed", 3L);
        answer.put("status", status);
        if (transformed != null) {
            JsonObject body = new JsonObject();
            body.put("type", "java.lang.String");
            body.put("value", transformed);
            JsonObject message = new JsonObject();
            message.put("body", body);
            answer.put("message", message);
        }
        return answer;
    }
}
