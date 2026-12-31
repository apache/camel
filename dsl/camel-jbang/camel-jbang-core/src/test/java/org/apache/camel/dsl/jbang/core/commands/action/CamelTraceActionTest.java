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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.cli.connector.RepeatedSend;
import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.IOHelper;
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
 * camel trace: the status of tracing in the integrations, starting, stopping and clearing it, and the traced messages.
 */
@ExtendWith(MockitoExtension.class)
class CamelTraceActionTest extends ActionCommandTestSupport {

    @Test
    void statusAsJson() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));

        assertThat(callWithSingleProcess(command("--json"))).isZero();

        JsonArray rows = Jsoner.deserialize(printer.getStdout(), (JsonArray) null);
        JsonObject row = rows.getMap(0);
        // a number, as in the other listings: it was text (CAMEL-26929)
        assertThat(row.get("pid")).isInstanceOf(Number.class);
        assertThat(row.getLong("pid")).isEqualTo(TEST_PID);
        assertThat(row.getString("name")).isEqualTo("orders");
        assertThat(row.getString("status")).isEqualTo("Started");
        assertThat(row.getLong("total")).isEqualTo(7L);
        assertThat(row.getLong("queue")).isEqualTo(2L);
        assertThat(row.getString("pattern")).isEqualTo("route*");
    }

    @Test
    void statusOfStandbyTracing() throws Exception {
        writeStatusFile(TEST_PID, status(false, true));

        assertThat(callWithSingleProcess(command())).isZero();

        assertThat(printer.getStdout()).contains("Standby");
    }

    @Test
    void statusOfStoppedTracing() throws Exception {
        writeStatusFile(TEST_PID, status(false, false));

        assertThat(callWithSingleProcess(command())).isZero();

        assertThat(printer.getStdout()).contains("Stopped");
    }

    @Test
    void startAndStopSendTheAction() throws Exception {
        writeStatusFile(TEST_PID, status(false, false));

        assertThat(callWithSingleProcess(command("--action=start"))).isZero();
        assertThat(readActionFile(TEST_PID).getString("action")).isEqualTo("trace");
        assertThat(readActionFile(TEST_PID).getString("enabled")).isEqualTo("true");

        assertThat(callWithSingleProcess(command("--action=stop"))).isZero();
        assertThat(readActionFile(TEST_PID).getString("enabled")).isEqualTo("false");
    }

    @Test
    void clearEmptiesTheTraceFile() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        Path traceFile = CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json");
        Files.writeString(traceFile, "{\"traces\":[{\"uid\":1}]}");

        assertThat(callWithSingleProcess(command("--action=clear"))).isZero();

        assertThat(traceFile).isEmptyFile();
        // the next batch of the connector, which appends a line, is read
        IOHelper.appendText("{\"traces\":[{\"uid\":2}]}" + System.lineSeparator(), traceFile.toFile());
        List<String> lines = Files.readAllLines(traceFile);
        assertThat(lines).hasSize(1);
        JsonObject next = (JsonObject) Jsoner.deserialize(lines.get(0));
        JsonArray traces = next.getCollection("traces");
        assertThat(traces).hasSize(1);
    }

    @Test
    void statusWithAnUnknownSortIsAUsageError() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));

        CamelTraceAction command = command("--sort=size");

        assertThatThrownBy(() -> callWithSingleProcess(command))
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.USAGE))
                .hasMessageContaining("--sort must be one of pid, name, age");
    }

    @Test
    void aFailedMessageIsNotASuccessWhenItsExceptionIsNotShown() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        JsonObject exception = new JsonObject();
        exception.put("type", "java.lang.IllegalArgumentException");
        exception.put("message", "Forced error");
        exception.put("stackTrace", "java.lang.IllegalArgumentException: Forced error");
        JsonObject[] traces = exchange();
        for (int i = 1; i < traces.length; i++) {
            traces[i].put("failed", true);
            traces[i].put("exception", exception);
        }
        writeTraces(traces);

        assertThat(callWithSingleProcess(dump())).isZero();
        assertThat(printer.getOutput()).contains("Completed (exception)", "Forced error").doesNotContain("(success)");

        printer = new StringPrinter();
        assertThat(callWithSingleProcess(dump("--show-exception=false"))).isZero();
        assertThat(printer.getOutput()).contains("Completed (failed)").doesNotContain("(success)", "Forced error");
    }

    @Test
    void dumpPrintsTheTracedMessages() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump())).isZero();

        String out = printer.getOutput();
        assertThat(out).contains("Created", "route1/*-->", "route1/log1", "Processed", "Completed (success)",
                "Hello Camel", "orderId")
                .as("the elapsed time of a step").contains(" (5ms)");
    }

    @Test
    void dumpWithColorsKeepsAllTheOutputWithThePrinter() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--logging-color=true"))).isZero();

        // the timestamp, pid, thread and node of each trace are colored, and printed with the printer of the command
        String out = printer.getOutput().replaceAll("\u001B\\[[;\\d]*m", "");
        assertThat(out).contains(Long.toString(TEST_PID), "[", "route1/log1", "Completed (success)", "(5ms)");
    }

    @Test
    void dumpTheSourceLocationInsteadOfTheIds() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--source"))).isZero();

        assertThat(printer.getOutput()).contains("route.yaml:3").doesNotContain("route1/log1");
    }

    @Test
    void dumpOnlyCreatedAndCompletedAtDepthZero() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--depth=0"))).isZero();

        assertThat(printer.getOutput()).contains("Created", "Completed (success)").doesNotContain("route1/log1");
    }

    @Test
    void dumpTheMatchingTraces() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--grep=world"))).isZero();

        // the message of the step after the log matches
        assertThat(printer.getOutput()).contains("route1/log1").doesNotContain("Created", "Completed");
    }

    @Test
    void dumpTheLastTraces() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--tail=1"))).isZero();

        assertThat(printer.getOutput()).contains("Completed (success)").doesNotContain("Created", "route1/log1");
    }

    @Test
    void dumpOfANameThatMatchesNoIntegrationIsNotFound() throws Exception {
        writeStatusFile(TEST_PID, status(true, false));

        CamelTraceAction command = command("payments", "--action=dump", "--follow=false");

        assertThatThrownBy(() -> callWithSingleProcess(command))
                .isInstanceOfSatisfying(CliException.class,
                        e -> assertThat(e.getExitCode()).isEqualTo(CliExitCode.NOT_FOUND))
                .hasMessage("No running Camel integration matches: payments");
    }

    private CamelTraceAction dump(String... args) {
        List<String> all = new ArrayList<>(List.of("--action=dump", "--follow=false"));
        if (Arrays.stream(args).noneMatch(a -> a.startsWith("--logging-color"))) {
            all.add("--logging-color=false");
        }
        all.addAll(Arrays.asList(args));
        return command(all.toArray(String[]::new));
    }

    // the traces of an exchange, a line per step as the camel-cli-connector writes them
    private static void writeTraces(JsonObject... traces) throws Exception {
        Path f = CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json");
        Files.write(f, Arrays.stream(traces).map(t -> {
            JsonObject line = new JsonObject();
            line.put("traces", new JsonArray(List.of(t)));
            return line.toJson();
        }).toList());
    }

    private static JsonObject[] exchange() {
        return new JsonObject[] {
                trace(1, true, false, null, false, 0, "Hello Camel"),
                trace(2, false, false, "log1", true, 5, "Hello World"),
                trace(3, false, true, null, true, 7, "Hello Camel") };
    }

    private static JsonObject trace(
            long uid, boolean first, boolean last, String nodeId, boolean done, long elapsed, String text) {
        JsonObject header = new JsonObject();
        header.put("key", "orderId");
        header.put("type", "java.lang.String");
        header.put("value", "42");
        JsonObject body = new JsonObject();
        body.put("type", "java.lang.String");
        body.put("value", text);
        JsonObject message = new JsonObject();
        message.put("exchangeId", "A-1");
        message.put("exchangePattern", "InOnly");
        message.put("headers", new JsonArray(List.of(header)));
        message.put("body", body);
        JsonObject trace = new JsonObject();
        trace.put("uid", uid);
        trace.put("first", first);
        trace.put("last", last);
        trace.put("location", "route.yaml:" + (uid + 1));
        trace.put("routeId", "route1");
        trace.put("nodeId", nodeId);
        trace.put("timestamp", System.currentTimeMillis());
        trace.put("elapsed", elapsed);
        trace.put("failed", false);
        trace.put("done", done && !last);
        trace.put("threadName", "Camel (orders) thread #1 - timer://tick");
        trace.put("message", message);
        return trace;
    }

    @Test
    void saveTheInputMessagesOfARoute(@TempDir Path dir) throws Exception {
        // CAMEL-26805
        writeStatusFile(TEST_PID, status(true, false));
        Path traceFile = CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json");
        Files.writeString(traceFile, String.join(System.lineSeparator(),
                TraceRecorderTest.line(
                        TraceRecorderTest.trace(true, "orders", "E1", "{\"id\": 1}", Map.of("country", "DK")),
                        TraceRecorderTest.trace(true, "orders", "E2", "big... [Body clipped after 3 chars, total length is 9]",
                                Map.of())),
                TraceRecorderTest.line(TraceRecorderTest.trace(true, "orders", "E3", "{\"id\": 3}", Map.of()),
                        TraceRecorderTest.trace(true, "orders", "E4", "{\"id\": 4}", Map.of())))
                                     + System.lineSeparator());
        Path folder = dir.resolve("orders");

        assertThat(callWithSingleProcess(
                command("--save=" + folder, "--route=orders", "--count=2", "--follow=false"))).isZero();

        assertThat(folder.resolve("001.json")).hasContent("{\"id\": 1}");
        assertThat(folder.resolve("001.properties")).hasContent("country=DK");
        assertThat(folder.resolve("002.json")).hasContent("{\"id\": 3}");
        assertThat(folder.resolve("003.json")).doesNotExist();
        assertThat(printer.getStdout()).contains(
                "Saved 2 messages of route orders in " + folder
                                                 + " (1 not saved: the tracer cut its body (raise camel.trace.bodyMaxChars))",
                "Send them again: camel cmd send orders --endpoint=orders --body=file:" + folder);
        assertThat(printer.getStderr()).contains("do not commit " + folder);

        // a folder with messages already is refused, so recordings do not mix
        CamelTraceAction again = command("--save=" + folder, "--route=orders", "--follow=false");
        assertThatThrownBy(() -> callWithSingleProcess(again)).isInstanceOf(CliException.class)
                .hasMessageContaining("has messages already");
    }

    @Test
    void saveWithTheAnswersOfTheRoute(@TempDir Path dir) throws Exception {
        // CAMEL-28994
        writeStatusFile(TEST_PID, status(true, false));
        Path traceFile = CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json");
        Files.writeString(traceFile, TraceRecorderTest.line(
                TraceRecorderTest.trace(true, "orders", "E1", "{\"id\": 1}", Map.of()),
                TraceRecorderTest.last("orders", "E1", "{\"total\": 5}", Map.of("Content-Type", "application/json"), null),
                TraceRecorderTest.trace(true, "orders", "E2", "{\"id\": 2}", Map.of()),
                TraceRecorderTest.last("orders", "E2", "[Body is instance of java.io.InputStream]", Map.of(), null),
                TraceRecorderTest.trace(true, "orders", "E3", "{\"id\": 3}", Map.of())) + System.lineSeparator());
        Path folder = dir.resolve("orders");

        assertThat(callWithSingleProcess(
                command("--save=" + folder, "--route=orders", "--with-reply", "--follow=false"))).isZero();

        assertThat(folder.resolve("001.json")).hasContent("{\"id\": 1}");
        assertThat(folder.resolve("001.reply.json")).hasContent("{\"total\": 5}");
        assertThat(folder.resolve("001.reply.properties")).hasContent("Content-Type=application/json");
        // saved without an answer, and the command says why
        assertThat(folder.resolve("002.json")).exists();
        assertThat(folder.resolve("003.json")).exists();
        assertThat(TraceRecorder.readReply(folder, "002")).isNull();
        assertThat(TraceRecorder.readReply(folder, "003")).isNull();
        assertThat(printer.getStdout()).contains("Saved 3 messages of route orders in " + folder,
                "2 without the answer of the route: the tracer did not read its body", "; the route was not done yet",
                "Compare the answers: camel cmd replay orders --endpoint=orders --from=" + folder);

        CamelTraceAction noFolder = command("--with-reply");
        assertThatThrownBy(() -> callWithSingleProcess(noFolder)).isInstanceOf(CliException.class)
                .hasMessageContaining("--save");
    }

    @Test
    void saveTheCallsToExternalSystems(@TempDir Path dir) throws Exception {
        // CAMEL-29022
        writeStatusFile(TEST_PID, status(true, false));
        JsonObject last = TraceRecorderTest.last("orders", "E1", "ok", Map.of(), null);
        last.put("calls", new JsonArray(
                List.of(
                        RecordedCallsTest.traced("sql:lookup", "7", "{\"type\": \"java.lang.String\", \"value\": \"Ann\"}"),
                        RecordedCallsTest.traced("http:shop", "7",
                                "{\"type\": \"java.io.InputStream\", \"value\": \"[Body is instance of java.io.InputStream]\"}"))));
        Files.writeString(CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json"),
                TraceRecorderTest.line(TraceRecorderTest.trace(true, "orders", "E1", "7", Map.of()), last)
                                                                                             + System.lineSeparator());

        assertThat(callWithSingleProcess(
                command("--save=" + dir.resolve("a"), "--route=orders", "--with-reply", "--follow=false"))).isZero();

        assertThat(RecordedCalls.read(dir.resolve("a"), "001")).hasSize(2);
        assertThat(printer.getStdout())
                .contains("Without the answer of an external system: http:shop: the tracer did not read its body");
        // it is no message to send
        assertThat(RepeatedSend.isMessage("001.calls.json")).isFalse();
    }

    @Test
    void saveTheHttpRequests(@TempDir Path dir) throws Exception {
        // CAMEL-29019: a message cannot be sent to platform-http, but the request can be replayed
        JsonObject status = status(true, false);
        status.putAll(HttpRouteTest.status("http://0.0.0.0:8080", "Camel", Map.of("orders", "platform-http:///orders")));
        writeStatusFile(TEST_PID, status);
        JsonObject first = TraceRecorderTest.trace(true, "orders", "E1", "{\"id\": 1}",
                Map.of("CamelHttpMethod", "POST", "CamelHttpUri", "/orders"));
        first.put("endpointUri", "platform-http:///orders");
        Files.writeString(CommandLineHelper.getCamelDir().resolve(TEST_PID + "-trace.json"),
                TraceRecorderTest.line(first, TraceRecorderTest.last("orders", "E1", "ok", Map.of(), null))
                                                                                             + System.lineSeparator());

        assertThat(callWithSingleProcess(
                command("--save=" + dir.resolve("a"), "--route=orders", "--with-reply", "--follow=false"))).isZero();

        assertThat(dir.resolve("a/001.request.properties")).hasContent("method=POST\npath=/orders");
        assertThat(printer.getStdout())
                .contains("Compare the answers: camel cmd replay orders --endpoint=orders --from=" + dir.resolve("a"))
                .doesNotContain("camel cmd send");

        assertThat(callWithSingleProcess(
                command("--save=" + dir.resolve("b"), "--route=orders", "--follow=false"))).isZero();

        assertThat(printer.getStdout()).contains("record the answers too: add --with-reply")
                .doesNotContain("camel cmd send");
    }

    @Test
    void saveWithoutTracesSaysToStartTracing(@TempDir Path dir) throws Exception {
        writeStatusFile(TEST_PID, status(false, true));

        CamelTraceAction command = command("--save=" + dir.resolve("orders"), "--route=orders", "--follow=false");

        assertThatThrownBy(() -> callWithSingleProcess(command)).isInstanceOf(CliException.class)
                .hasMessage("No messages of route orders in the traces of orders: tracing is off, start it with camel trace"
                            + " orders --action=start, then send messages to the route");
        assertThat(dir.resolve("orders")).doesNotExist();
        CamelTraceAction noRoute = command("--save=" + dir.resolve("orders"));
        assertThatThrownBy(() -> callWithSingleProcess(noRoute)).isInstanceOf(CliException.class)
                .hasMessageContaining("--route=<id>");
    }

    private CamelTraceAction command(String... args) {
        CamelTraceAction command = new CamelJBangMain().withPrinter(printer).command(new CamelTraceAction());
        CommandLineTestHelper.parse(command, args);
        return command;
    }

    private static JsonObject status(boolean enabled, boolean standby) {
        JsonObject trace = new JsonObject();
        trace.put("enabled", enabled);
        trace.put("standby", standby);
        trace.put("counter", 7);
        trace.put("queueSize", 2);
        trace.put("traceFilter", "*");
        trace.put("tracePattern", "route*");
        JsonObject context = new JsonObject();
        context.put("name", "orders");
        JsonObject root = new JsonObject();
        root.put("context", context);
        root.put("trace", trace);
        return root;
    }

    @Test
    void aTraceFileThatGotSmallerIsANewFile() {
        // CAMEL-26929: the integration starts a new trace file when it is full, and camel trace reads it from its start
        assertThat(CamelTraceAction.isNewFile(10_000, 120)).isTrue();
        assertThat(CamelTraceAction.isNewFile(10_000, 10_000)).isFalse();
        assertThat(CamelTraceAction.isNewFile(10_000, 12_000)).isFalse();
        assertThat(CamelTraceAction.isNewFile(0, 120)).isFalse();
    }

    @Test
    void dumpAsJsonLines() throws Exception {
        // CAMEL-26929: the dump had no --json; now each trace is a JSON object of its own line
        writeStatusFile(TEST_PID, status(true, false));
        writeTraces(exchange());

        assertThat(callWithSingleProcess(dump("--json"))).isZero();

        List<String> lines = printer.getStdout().lines().toList();
        assertThat(lines).isNotEmpty().allSatisfy(line -> assertThat(Jsoner.deserialize(line)).isInstanceOf(JsonObject.class));
        JsonObject first = (JsonObject) Jsoner.deserialize(lines.get(0));
        assertThat(first.getLong("pid")).isEqualTo(TEST_PID);
        assertThat(first.getBoolean("first")).isTrue();
        assertThat(lines).anySatisfy(line -> assertThat(line).contains("Hello Camel"));
    }
}
