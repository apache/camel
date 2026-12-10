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

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.IntSupplier;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.apache.camel.dsl.jbang.run.common.StringPrinter;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticCommandTest {
    @Test
    void imageFileBodyIsSentAsExplicitMedia() throws Exception {
        Path image = home.resolve("input.png");
        Files.write(image, new byte[] { 1, 2, 3 });
        assertEquals(0, respondImage(main().command(new SemanticEvaluate()), request -> {
            assertEquals(Map.of("$semanticInput", List.of(Map.of("type", "image", "data", "data:image/png;base64,AQID"))),
                    request.get("body"));
            return jsonUnchecked("{\"status\":\"success\",\"value\":true}");
        }, 10_000_000, "--evaluation=inspect", "--body=image:" + image));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void expertImageLimitRejectsBeforeSendingAnEvaluation(boolean named) throws Exception {
        Path image = home.resolve("large.png");
        Files.write(image, new byte[] { 1, 2, 3 });
        String[] args = named
                ? new String[] { "--evaluation=inspect", "--body=image:" + image, "--json" }
                : new String[] { "--expert=inspector", "--operation=boolean", "--input=image:" + image, "--json" };
        assertEquals(2, respondImage(main().command(new SemanticEvaluate()), request -> {
            throw new AssertionError("Oversized image must not reach evaluation");
        }, 2, args));
        assertError(2, "expert maxImageBytes limit of 2 bytes");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "data:image/png;base64,AQID", "AQID",
            "json:{\"$semanticInput\":[{\"type\":\"image\",\"data\":\"data:image/png;base64,AQID\"}]}" })
    void expertLimitAlsoRejectsInlineImageBodies(String body) throws Exception {
        assertEquals(2, respondImage(main().command(new SemanticEvaluate()), request -> {
            throw new AssertionError("Oversized image must not reach evaluation");
        }, 2, "--evaluation=inspect", "--body=" + body, "--header=content-type=image/png", "--json"));
        assertError(2, "expert maxImageBytes limit of 2 bytes");
    }

    @Test
    void missingExpertImageLimitRejectsWithoutOpeningTheFile() throws Exception {
        assertEquals(2, respondImage(main().command(new SemanticEvaluate()), request -> {
            throw new AssertionError("Unbounded image must not reach evaluation");
        }, 0, "--expert=inspector", "--operation=boolean", "--input=image:" + home.resolve("missing.png"), "--json"));
        assertError(2, "positive maxImageBytes");
    }

    private int respondImage(
            SemanticActionCommand command, Function<JsonObject, JsonObject> response, int maxBytes,
            String... options)
            throws Exception {
        return respond(command, request -> {
            if ("semantic-metadata".equals(request.getString("action"))) {
                return new JsonObject(
                        Map.of("experts", List.of(Map.of("reference", "inspector", "operations", List.of(
                                Map.of("name", "boolean", "contract",
                                        Map.of("inputTypes", List.of("image"), "maxImageBytes", maxBytes))))),
                                "evaluations",
                                List.of(Map.of("name", "inspect", "expert", "inspector", "operation", "boolean"))));
            }
            return response.apply(request);
        }, options);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void imageAuditDisplaysTypeWithoutPrintingPayload(boolean json) throws Exception {
        var response = new JsonObject(
                Map.of("record", new JsonObject(
                        Map.of("eventId", "image-event", "inputType", "image",
                                "input", Map.of("$semanticInput",
                                        List.of(Map.of("type", "image", "data", "data:image/png;base64,AQID")))))));
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> response,
                "--event-id=image-event", "--json=" + json));
        if (json) {
            Map<?, ?> input = (Map<?, ?>) json(printer.getStdout()).getMap("record").get("input");
            List<?> parts = (List<?>) input.get("$semanticInput");
            assertEquals("image/png", ((Map<?, ?>) parts.get(0)).get("mediaType"));
        } else {
            assertTrue(printer.getOutput().contains("image/png"));
        }
        assertFalse(printer.getOutput().contains("base64"));
        if (!json) {
            assertTrue(printer.getOutput().contains("Input type: Image"));
            assertTrue(printer.getOutput().contains("preview unavailable"));
        }
    }

    @Test
    void explicitFileExportPreservesCapturedImageAndNeverOverwrites() throws Exception {
        Path target = home.resolve("audit.json");
        var response = new JsonObject(
                Map.of("record", new JsonObject(
                        Map.of("eventId", "image-event", "inputType", "image",
                                "input", Map.of("$semanticInput",
                                        List.of(Map.of("type", "image", "data", "data:image/png;base64,AQID")))))));
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> response,
                "--event-id=image-event", "--output=" + target));
        assertEquals(response, json(Files.readString(target)));
        assertFalse(printer.getOutput().contains("base64"));
        assertEquals(1, respond(main().command(new SemanticAudit()), request -> response,
                "--event-id=image-event", "--output=" + target));
        assertTrue(printer.getStderr().contains("file already exists"));
        assertEquals(response, json(Files.readString(target)));
    }

    @TempDir
    Path home;
    private final long pid = ProcessHandle.current().pid();
    private final StringPrinter printer = new StringPrinter();
    private ExecutorService executor;
    private Path previousHome;

    @BeforeEach
    void setup() throws Exception {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        Files.createDirectories(CommandLineHelper.getCamelDir());
        Files.writeString(CommandLineHelper.getCamelDir().resolve(pid + "-status.json"),
                "{\"context\":{\"name\":\"semantic-test\",\"phase\":4}}");
        executor = Executors.newCachedThreadPool();
    }

    @AfterEach
    void stop() throws Exception {
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void listsDefinitionsAndExperts() throws Exception {
        JsonObject response = json("""
                {"evaluations":[{"name":"safe","expert":"guard","operation":"detect",
                "state":"${body}","resultType":"boolean","error":"definition error"}],
                "experts":[{"reference":"guard","name":"Safety guard","error":"expert error"},
                {"reference":"classifier","name":"Classifier"}]}
                """);
        AtomicReference<JsonObject> request = new AtomicReference<>();
        assertEquals(0, respond(main().command(new CamelSemantic()), r -> {
            request.set(r);
            return response;
        }));
        assertEquals("semantic-metadata", request.get().get("action"));
        assertEquals(true, request.get().get("overview"));
        assertTrue(printer.getOutput().contains("RESULT TYPE"));
        assertTrue(printer.getOutput().lines().anyMatch(line -> line.trim().matches(
                "safe +guard +detect +\\$\\{body} +boolean +definition error")));
        assertFalse(printer.getOutput().contains("\t"));
        assertTrue(printer.getOutput().contains("Safety guard"));
        assertTrue(printer.getOutput().contains("expert error"));
        assertTrue(printer.getOutput().contains("Classifier"));
        assertFalse(printer.getOutput().contains("Default expert"));
        assertEquals("", printer.getStderr());
    }

    @Test
    void emitsMetadataAsOneJsonDocumentIncludingEmptyLists() throws Exception {
        JsonObject response = json("{\"evaluations\":[],\"experts\":[]}");
        assertEquals(0, respond(main().command(new CamelSemantic()), r -> response, "--json"));
        assertEquals(response, json(printer.getStdout()));
        assertEquals("", printer.getStderr());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void showsExpertOperationAndParameterContract(boolean jsonOutput) throws Exception {
        JsonObject response = json("""
                {"operations":[{"name":"rank","description":"Rank text","resultType":"score",
                "contract":{"inputTypes":["text"],"parameters":[{"name":"criteria","type":"List",
                "itemType":"String","required":true,"description":"Ordered levels","minSize":2,"maxSize":10},
                {"name":"threshold","type":"Number","minimum":0,"maximum":1,"omission":"Expert default"}],
                "minimum":0,"maximum":1,"resultMeaning":"quality","probability":true,
                "probabilityMeaning":"Likelihood","confidence":false}}]}
                """);
        assertEquals(0, respond(main().command(new CamelSemantic()), r -> {
            assertEquals("grader", r.get("expert"));
            assertFalse(r.containsKey("overview"));
            return response;
        }, "--expert=grader", "--json=" + jsonOutput));
        if (jsonOutput) {
            assertEquals(response, json(printer.getStdout()));
        } else {
            for (String value : List.of("rank (score): Rank text", "Input: text", "Result: quality", "Range: 0 to 1",
                    "Probability: Likelihood", "PARAMETER", "TYPE", "REQUIRED", "DETAILS", "criteria", "List<String>",
                    "yes", "Ordered levels", "Minimum items: 2", "Maximum items: 10", "When omitted: Expert default")) {
                assertTrue(printer.getOutput().contains(value), printer.getOutput());
            }
            assertFalse(printer.getOutput().contains("\"inputTypes\""));
            assertFalse(printer.getOutput().contains("Confidence:"));
        }
    }

    @Test
    void unavailableExpertReturnsNotFound() throws Exception {
        assertEquals(3, respond(main().command(new CamelSemantic()), r -> jsonUnchecked("{\"operations\":[]}"),
                "--expert=unknown", "--json"));
        assertError(3, "unknown");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void failedExpertLookupRetainsFailureExitCode(boolean json) throws Exception {
        assertEquals(1, respond(main().command(new CamelSemantic()), r -> jsonUnchecked(
                "{\"status\":\"failed\",\"error\":\"metadata dispatch failed\"}"),
                "--expert=guard", "--json=" + json));
        assertFalse(printer.getStderr().contains("NullPointerException"));
        if (json) {
            assertError(1, "metadata dispatch failed");
        } else {
            assertEquals("ERROR: metadata dispatch failed", printer.getStderr());
            assertEquals("", printer.getStdout());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void textParseErrorsKeepSuggestionsSynopsisAndHelp(boolean evaluate) throws Exception {
        SemanticActionCommand action
                = evaluate ? main().command(new SemanticEvaluate()) : main().command(new CamelSemantic());
        assertEquals(2, command(action).execute("--exper=guard"));
        assertTrue(printer.getStderr().contains("--expert"));
        assertTrue(printer.getStderr().contains("Usage:"));
        assertTrue(printer.getStderr().contains("--help'"));
        assertEquals("", printer.getStdout());
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void evaluatesNamedDefinitionWithSampleExchangeWithoutDoubleEscaping() throws Exception {
        String body = "A \"quote\"\nwith a backslash \\ and = sign";
        assertEquals(0, respond(main().command(new SemanticEvaluate()), r -> {
            assertEquals("semantic-evaluate", r.get("action"));
            assertEquals("safe", r.get("evaluation"));
            assertEquals(body, r.get("body"));
            assertEquals("a=b", r.getMap("headers").get("subject"));
            assertEquals(true, r.getMap("variables").get("enabled"));
            assertEquals(1000L, r.getLong("timeout"));
            return jsonUnchecked("{\"status\":\"success\",\"value\":false,\"elapsedMillis\":12}");
        }, "--evaluation=safe", "--body=" + body, "--header=subject=a=b", "--variable=enabled=json:true",
                "--evaluation-timeout=1000", "--json"));
        assertEquals(false, json(printer.getStdout()).get("value"));
        assertEquals("", printer.getStderr());
    }

    @Test
    void evaluatesDirectExpertWithTypedParameters() throws Exception {
        assertEquals(0, respond(main().command(new SemanticEvaluate()), r -> {
            assertEquals("grader", r.get("expert"));
            assertEquals("rank", r.get("operation"));
            assertEquals(List.of("one", "two"), r.get("input"));
            JsonObject parameters = r.getMap("parameters");
            assertEquals(List.of("poor", "good"), parameters.get("criteria"));
            assertEquals(0.7, parameters.getDouble("threshold"));
            assertEquals(true, parameters.get("strict"));
            assertEquals("plain text", parameters.get("description"));
            return jsonUnchecked("""
                    {"status":"success","value":0.8,"probability":0.9,"probabilities":{"good":0.9},
                    "confidence":0.85,"elapsedMillis":12}
                    """);
        }, "--expert=grader", "--operation=rank", "--input=json:[\"one\",\"two\"]",
                "--parameter=criteria=json:[\"poor\",\"good\"]", "--parameter=threshold=json:0.7",
                "--parameter=strict=json:true", "--parameter=description=plain text"));
        for (String key : List.of("Value", "Probability", "Probabilities", "Confidence", "Elapsed (ms)")) {
            assertTrue(printer.getOutput().contains(key + ":"));
        }
    }

    @Test
    void readsBodyFileAsText() throws Exception {
        Path input = home.resolve("sample.txt");
        Files.writeString(input, "json:literal\n");
        assertEquals(0, respond(main().command(new SemanticEvaluate()), r -> {
            assertEquals("json:literal\n", r.get("body"));
            return jsonUnchecked("{\"status\":\"success\",\"value\":true}");
        }, "--evaluation=safe", "--body=file:" + input));
    }

    @Test
    void providerFailureHasNonzeroExitAndRetainsTimingInJson() throws Exception {
        assertEquals(1, respond(main().command(new SemanticEvaluate()), r -> jsonUnchecked("""
                {"status":"failed","error":"provider unavailable","elapsedMillis":23}
                """), "--evaluation=safe", "--json"));
        assertError(1, "provider unavailable");
        assertEquals(23L, json(printer.getStdout()).getLong("elapsedMillis"));
    }

    @Test
    void providerFailureWithoutMessageStillHasDiagnostic() throws Exception {
        assertEquals(1, respond(main().command(new SemanticEvaluate()), r -> jsonUnchecked(
                "{\"status\":\"failed\",\"error\":null}"), "--evaluation=safe", "--json"));
        assertError(1, "Semantic action failed");
    }

    @Test
    void rejectsDuplicateParameterKeys() throws Exception {
        assertEquals(2, command(main().command(new SemanticEvaluate())).execute(Long.toString(pid), "--expert=grader",
                "--operation=rank", "--input=text", "--parameter=x=first", "--parameter=x=second", "--json"));
        assertError(2, "Duplicate --parameter key: x");
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void missingBodyFileIsUsageError() throws Exception {
        assertEquals(2, command(main().command(new SemanticEvaluate())).execute(Long.toString(pid), "--evaluation=safe",
                "--body=file:" + home.resolve("missing.txt"), "--json"));
        assertError(2, "Cannot read input file");
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void textUsageErrorsGoOnlyToStderr() throws Exception {
        assertEquals(2, command(main().command(new SemanticEvaluate())).execute(Long.toString(pid)));
        assertEquals("", printer.getStdout());
        assertTrue(printer.getStderr().contains("Choose --evaluation=<name>, or --expert with --operation and --input"));
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void unavailableConsoleReturnsNotFound() throws Exception {
        assertEquals(3,
                respond(main().command(new SemanticEvaluate()), r -> new JsonObject(), "--evaluation=safe", "--json"));
        assertError(3, "camel-semantic");
    }

    @Test
    void timeoutCleansRequestAndIgnoresLegacyReply() throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(pid + "-output.json"),
                "{\"status\":\"success\",\"value\":true}");
        assertEquals(124, command(main().command(new SemanticEvaluate())).execute(Long.toString(pid), "--evaluation=safe",
                "--timeout=150", "--json"));
        assertError(124, "No reply");
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--parameter=bad", "--parameter==value", "--parameter=x=json:[bad",
            "--variable=global:x=value", "--evaluation=", "--evaluation-timeout=50001", "--timeout=0",
            "--expert=other", "--unknown", "--timeout=not-a-number" })
    void rejectsBadUsageWithoutSendingAnAction(String invalid) throws Exception {
        assertEquals(2,
                command(main().command(new SemanticEvaluate())).execute(Long.toString(pid), "--evaluation=safe", invalid,
                        "--json"));
        assertError(2, "");
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "bad", "=value", "x=json:[bad", "x=json:1 2", "x=json:[1,]", "x=json:" })
    void rejectsMalformedDirectParameters(String parameter) throws Exception {
        assertEquals(2, command(main().command(new SemanticEvaluate())).execute(Long.toString(pid), "--expert=grader",
                "--operation=rank", "--input=text", "--parameter=" + parameter, "--json"));
        assertError(2, "");
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void requiresAnIntegrationStatusFileEvenForNumericPid() throws Exception {
        Files.delete(CommandLineHelper.getCamelDir().resolve(pid + "-status.json"));
        assertEquals(3, command(main().command(new CamelSemantic())).execute(Long.toString(pid), "--json"));
        assertError(3, "No running Camel integration");
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void rejectsAmbiguousIntegrationSelection() throws Exception {
        CamelSemantic semantic = new CamelSemantic() {
            @Override
            List<Long> findPids(String name) {
                return List.of(pid, pid);
            }
        };
        semantic.setCamelMain(main());
        assertEquals(3, command(semantic).execute("--json"));
        assertError(3, "Multiple Camel integrations");
        assertTrue(printer.getStderr().contains(Long.toString(pid)));
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void ioFailureIsInternalErrorRatherThanTimeout() throws Exception {
        CamelSemantic semantic = new CamelSemantic() {
            @Override
            List<Long> findPids(String name) {
                CommandLineHelper.useHomeDir(home.resolve("missing").toString());
                return List.of(pid);
            }

            @Override
            JsonObject loadStatus(long id) {
                return jsonUnchecked("{\"context\":{\"phase\":4}}");
            }
        };
        semantic.setCamelMain(main());
        assertEquals(70, command(semantic).execute(Long.toString(pid), "--json"));
        assertError(70, "");
        assertTrue(printer.getStderr().contains("NoSuchFileException"));
    }

    @Test
    void concurrentClientsReceiveOnlyTheirOwnResponse() throws Exception {
        StringPrinter secondPrinter = new StringPrinter();
        var first = CompletableFuture
                .supplyAsync(() -> command(main().command(new SemanticEvaluate())).execute(Long.toString(pid),
                        "--evaluation=first", "--json"), executor);
        var second = CompletableFuture.supplyAsync(() -> command(new CamelJBangMain()
                .withPrinter(secondPrinter).command(new SemanticEvaluate()))
                .execute(Long.toString(pid), "--evaluation=second", "--json"), executor);
        await().atMost(5, TimeUnit.SECONDS).until(() -> actionFiles().size() == 2);
        List<Path> requests = actionFiles();
        assertNotEquals(requests.get(0), requests.get(1));
        for (Path request : requests) {
            JsonObject action = json(Files.readString(request));
            JsonObject response = new JsonObject();
            response.put("status", "success");
            response.put("value", action.get("evaluation"));
            reply(request, response);
        }
        assertEquals(0, first.get(5, TimeUnit.SECONDS));
        assertEquals(0, second.get(5, TimeUnit.SECONDS));
        assertEquals("first", json(printer.getStdout()).get("value"));
        assertEquals("second", json(secondPrinter.getOutput()).get("value"));
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void mainRegistersSemanticCommandsAndFormatsParseErrorsAsJson() {
        CamelJBangMain main = new CamelJBangMain() {
            @Override
            public void postAddCommands(CommandTree command, String[] args) {
                CommandTree semantic = command.getSubcommands().get("semantic");
                assertNotNull(semantic);
                assertNotNull(semantic.getSubcommands().get("get"));
                assertNotNull(semantic.getSubcommands().get("eval"));
                assertNotNull(semantic.getSubcommands().get("audit"));
            }

            @Override
            public void preExecute(CommandTree command, String[] args) {
                // the usage errors go to the printer
            }

            @Override
            public void quit(int code) {
                assertEquals(2, code);
            }
        };
        main.withPrinter(printer);
        main.execute("semantic", "eval", "--bad-option", "--json");
        assertError(2, "is unknown");

        // the command line of camel semantic has only that command: all of them are on a new command line
        CommandTree all = main.newCommandLine();
        assertFalse(all.getSubcommands().get("get").getSubcommands().containsKey("semantic"));
        assertFalse(all.getSubcommands().get("cmd").getSubcommands().containsKey("semantic-evaluate"));
    }

    @ParameterizedTest
    @CsvSource({ "false, true", "false, false", "true, true", "true, false" })
    void jsonParseErrorsWorkBeforeAndAfterInvalidOption(boolean evaluate, boolean jsonFirst) throws Exception {
        SemanticActionCommand action
                = evaluate ? main().command(new SemanticEvaluate()) : main().command(new CamelSemantic());
        String[] args = jsonFirst
                ? new String[] { "--json", "--exper=guard" }
                : new String[] { "--exper=guard", "--json" };
        assertEquals(2, command(action).execute(args));
        assertError(2, "is unknown");
        assertFalse(printer.getStderr().contains("Usage:"));
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "--json=false", "--" })
    void textParseErrorsDoNotEnableJson(String option) throws Exception {
        assertEquals(2, command(main().command(new SemanticEvaluate())).execute("--exper=guard", option,
                "--".equals(option) ? "--json" : "--json=false"));
        assertTrue(printer.getStderr().contains("Usage:"));
        assertEquals("", printer.getStdout());
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({ "3.22.0,false", "4.9.9,true", "4.21.0,false", "4.22.1,true", "4.22.0.redhat-00001,false" })
    void rejectsOlderRuntimesWithoutPublishingRequest(String version, boolean evaluate) throws Exception {
        writeVersion(version);
        SemanticActionCommand action
                = evaluate ? main().command(new SemanticEvaluate()) : main().command(new CamelSemantic());
        String[] args = evaluate
                ? new String[] { Long.toString(pid), "--evaluation=safe", "--json" }
                : new String[] { Long.toString(pid), "--json" };
        assertEquals(3, command(action).execute(args));
        assertError(3, "requires Camel 4.23 or newer");
        assertTrue(printer.getStderr().contains(version));
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "4.23.0", "4.25.0-SNAPSHOT", "4.23.0.redhat-00001", "4.24.0", "5.0.0", "unknown" })
    void acceptsSupportedOrUnknownRuntimeVersions(String version) throws Exception {
        writeVersion(version);
        assertEquals(0,
                respond(main().command(new CamelSemantic()), r -> jsonUnchecked("{\"evaluations\":[]}"), "--json"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "get", "eval", "audit" })
    void mainDispatchesSemanticGroupIncludingDefaultGet(String subcommand) throws Exception {
        AtomicInteger exitCode = new AtomicInteger(-1);
        CamelJBangMain main = new CamelJBangMain() {
            @Override
            public void preExecute(CommandTree command, String[] args) {
                // the usage errors go to the printer
            }

            @Override
            public void quit(int code) {
                exitCode.set(code);
            }
        };
        main.withPrinter(printer);
        List<String> args = new ArrayList<>(List.of("semantic"));
        if (!subcommand.isEmpty()) {
            args.add(subcommand);
        }
        args.add(Long.toString(pid));
        args.add("--json");
        if ("eval".equals(subcommand)) {
            args.add("--evaluation=safe");
        }
        assertEquals(0, respond(() -> {
            main.execute(args.toArray(String[]::new));
            return exitCode.get();
        }, request -> {
            String action = switch (subcommand) {
                case "eval" -> "semantic-evaluate";
                case "audit" -> "semantic-audit";
                default -> "semantic-metadata";
            };
            assertEquals(action, request.get("action"));
            return jsonUnchecked("audit".equals(subcommand)
                    ? "{\"audit\":{\"reader\":\"memory\"},\"records\":[]}"
                    : "{\"status\":\"success\",\"evaluations\":[]}");
        }));
        if ("audit".equals(subcommand)) {
            assertEquals("memory", json(printer.getStdout()).getMap("audit").get("reader"));
        } else {
            assertEquals("success", json(printer.getStdout()).get("status"));
        }
    }

    @Test
    void monitoringPreservesProducerOwnedValuesAndOnlySendsReadOptions() throws Exception {
        assertEquals(0, respond(main().command(new SemanticMonitoring()), request -> {
            assertEquals("semantic-monitoring", request.get("action"));
            assertFalse(request.containsKey("history"));
            assertEquals("domainMetrics", request.get("source"));
            return jsonUnchecked("""
                    {"scope":"latest runtime measurements","snapshots":[{"name":"Case volume","source":"domain",
                    "meaning":"Supplied population","unit":"requests","kind":"counter","values":{"count":9}}]}
                    """);
        }, "--source=domainMetrics"));
        for (String value : List.of("Case volume", "Supplied population", "requests", "9")) {
            assertTrue(printer.getOutput().contains(value), printer.getOutput());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void monitoringRejectsRemovedTimeFilterAsAUsageErrorWithoutSendingARequest(boolean jsonOutput) throws Exception {
        assertEquals(2, command(main().command(new SemanticMonitoring())).execute(Long.toString(pid), "--since=yesterday",
                "--json=" + jsonOutput));
        assertTrue(printer.getStderr().contains("--since"), printer.getStderr());
        assertFalse(printer.getStderr().contains("DateTimeParseException"), printer.getStderr());
        assertFalse(printer.getStderr().contains("\tat "), printer.getStderr());
        assertTrue(actionFiles().isEmpty());
        if (jsonOutput) {
            assertError(2, "--since");
        } else {
            assertEquals("", printer.getStdout());
        }
    }

    @Test
    void caseAndBulkExportAreBoundedWithoutChangingInputPolicy() throws Exception {
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("anchor", request.get("caseEventId"));
            assertEquals(150L, request.getLong("maxRecords"));
            assertEquals(false, request.get("includeInput"));
            return jsonUnchecked("{\"records\":[],\"relationshipCompleteness\":\"unknown\",\"retrievalLimited\":true}");
        }, "--case-event-id=anchor", "--max-records=150"));
    }

    @Test
    void auditTableKeepsTypedResultsSeparateFromExecution() throws Exception {
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("semantic-audit", request.get("action"));
            assertEquals(50L, request.getLong("limit"));
            assertEquals(2, request.size());
            return jsonUnchecked(
                    """
                            {"audit":{"reader":"memory","enabled":false,"capturing":true,
                              "retained":9,"capacity":1000,"dropped":2,"sinkErrors":{"memory":0,"log":3},"observerErrors":1},
                             "records":[{"eventId":"decision-1","timestamp":"2026-10-10T08:00:00Z",
                               "category":"evaluation","definition":"classify","operation":"choice","executingRouteId":"support-request",
                               "semantics":{"resultType":"CHOICE"},"result":{"value":"billing"},
                               "breadcrumbId":"breadcrumb-123"},
                               {"eventId":"evaluation-1","timestamp":"2026-10-10T07:59:59Z","category":"evaluation",
                                "expert":"guard","status":"success","result":{"value":false}}],
                             "nextCursor":"opaque:cursor","evicted":7,"cursorExpired":false}
                            """);
        }));
        for (String value : List.of("EVENT ID", "TIMESTAMP", "RESULT", "EXECUTION", "BREADCRUMB ID", "decision-1",
                "evaluation-1",
                "billing", "success", "guard", "classify", "support-request", "breadcrumb-123",
                "Next cursor: opaque:cursor", "Evicted: 7", "Audit: enabled | Reader: memory | Retained: 9/1000 | Dropped: 2",
                "Sink errors (log): 3", "Observer errors: 1")) {
            assertTrue(printer.getOutput().contains(value), printer.getOutput());
        }
        assertFalse(printer.getOutput().contains("allow"));
        assertFalse(printer.getOutput().contains("Audit: {"));
        assertFalse(printer.getOutput().contains("Sink errors (memory)"));
        assertFalse(printer.getOutput().contains("CORRELATION ID"));
        assertFalse(printer.getOutput().contains("application-request"));
        assertEquals("", printer.getStderr());
    }

    @Test
    void auditFiltersKeepTheDispatchActionAndPreserveTheJsonPage() throws Exception {
        JsonObject page = json("""
                {"audit":{"reader":"custom"},"records":[],"nextCursor":"next-page","evicted":3,"cursorExpired":false}
                """);
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("semantic-audit", request.get("action"));
            assertEquals("evaluation", request.get("category"));
            assertEquals("guard", request.get("expert"));
            assertEquals("route-1", request.get("routeId"));
            assertEquals("breadcrumb=123", request.get("breadcrumbId"));
            assertEquals("2026-10-10T08:00:00Z", request.get("since"));
            assertEquals("opaque=cursor", request.get("cursor"));
            assertEquals(20L, request.getLong("limit"));
            return page;
        }, "--category=evaluation", "--expert=guard", "--route-id=route-1", "--breadcrumb-id=breadcrumb=123",
                "--since=2026-10-10T10:00:00+02:00", "--cursor=opaque=cursor",
                "--limit=20", "--json"));
        assertEquals(page, json(printer.getStdout()));
        assertEquals("", printer.getStderr());
    }

    @Test
    void auditForwardsBoundedTypedResultQueries() throws Exception {
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("2026-10-10T08:00:00Z", request.get("since"));
            assertEquals("2026-10-10T09:00:00Z", request.get("until"));
            assertEquals("routeRequest", request.get("definition"));
            assertEquals("choice", request.get("operation"));
            assertEquals("CHOICE", request.get("resultType"));
            assertEquals("none of these", request.get("resultValue"));
            return new JsonObject(Map.of("records", List.of()));
        }, "--since=2026-10-10T10:00:00+02:00", "--until=2026-10-10T11:00:00+02:00",
                "--definition=routeRequest", "--operation=choice", "--result-type=CHOICE", "--result-value=none of these"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--since=2026-10-10T10:00:00Z --until=2026-10-10T09:00:00Z",
            "--result-type=BOOLEAN --result-value=FALSE", "--result-type=CLASSIFICATION --result-value=billing",
            "--result-type=CHOICE --result-label=billing", "--result-type=SCORE --score-min=NaN",
            "--result-type=SCORE --score-min=2 --score-max=1" })
    void auditRejectsInvalidTypedPredicatesBeforeSending(String options) throws Exception {
        var args = new ArrayList<String>();
        args.add(Long.toString(pid));
        args.addAll(List.of(options.split(" ")));
        args.add("--json");
        assertEquals(2, command(main().command(new SemanticAudit())).execute(args.toArray(String[]::new)));
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void auditEventPreservesLegacyRecordExportWithoutEvidenceWorkflow(boolean jsonOutput) throws Exception {
        JsonObject response = json("""
                {"audit":{"reader":"memory","enabled":false},
                 "record":{"eventId":"decision-1","category":"decision","action":"block",
                           "evidence":["evaluation-1","evicted-1"]},
                 "evidence":[{"eventId":"evaluation-1","provider":"safety-provider","model":"guard-v1","revision":"r1",
                              "input":{"prompt":"stored prompt"},"inputRedacted":true,
                              "result":{"value":false},"semantics":{"meaning":"Injection detected"}},
                             {"eventId":"evicted-1","unavailable":true}]}
                """);
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("semantic-audit", request.get("action"));
            assertEquals("decision-1", request.get("eventId"));
            assertEquals(2, request.size());
            return response;
        }, "--event-id=decision-1", "--json=" + jsonOutput));
        if (jsonOutput) {
            assertEquals(response, json(printer.getStdout()));
        } else {
            for (String value : List.of("decision-1", "evaluation-1", "evicted-1")) {
                assertTrue(printer.getOutput().contains(value), printer.getOutput());
            }
        }
        assertEquals("", printer.getStderr());
    }

    @Test
    void auditShowsMultilineAndEmptyStoredInputWithoutTerminalControls() throws Exception {
        JsonObject record = new JsonObject();
        record.put("eventId", "evaluation-1");
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("text", "hello\nworld\u001b[31m");
        input.put("empty", "");
        input.put("missing", null);
        input.put("items", List.of());
        record.put("input", input);
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> new JsonObject(Map.of("record", record)),
                "--event-id=evaluation-1"));
        for (String value : List.of("text:\n", "hello\n", "world", "empty: \"\"", "missing: null", "items: []")) {
            assertTrue(printer.getOutput().contains(value), printer.getOutput());
        }
        assertFalse(printer.getOutput().contains("\u001b"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 200 })
    void auditAcceptsPageLimitBoundsAndEmptyHistory(int limit) throws Exception {
        assertEquals(0, respond(main().command(new SemanticAudit()), request -> {
            assertEquals((long) limit, request.getLong("limit"));
            return jsonUnchecked("""
                    {"audit":{"enabled":false,"reader":"memory"},"records":[],"evicted":0,"cursorExpired":false}
                    """);
        }, "--limit=" + limit));
        assertTrue(printer.getOutput().contains("No retained audit records match this query."));
        assertTrue(printer.getOutput().contains("Audit: disabled | Reader: memory"));
        assertEquals("", printer.getStderr());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--limit=0", "--limit=201", "--limit=not-a-number", "--since=yesterday", "--until=yesterday", "--expert=",
            "--definition=", "--operation=", "--result-type=unknown", "--result-value=false", "--result-label=billing",
            "--score-min=1",
            "--category=", "--action=", "--namespace=", "--correlation-id=", "--breadcrumb-id=", "--route-id=", "--cursor=",
            "--event-id=" })
    void auditRejectsInvalidArgumentsBeforeSendingARequest(String option) throws Exception {
        assertEquals(2, command(main().command(new SemanticAudit())).execute(Long.toString(pid), option, "--json"));
        assertError(2, "");
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({ "--expert,257", "--cursor,513", "--event-id,257", "--breadcrumb-id,257" })
    void auditRejectsOversizedIdentifiersBeforeSendingARequest(String option, int length) throws Exception {
        assertEquals(2, command(main().command(new SemanticAudit())).execute(Long.toString(pid),
                option + "=" + "x".repeat(length), "--json"));
        assertError(2, option);
        assertTrue(actionFiles().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--expert=guard", "--executing-route-id=nested", "--since=2026-10-10T08:00:00Z", "--cursor=older",
            "--limit=50", "--breadcrumb-id=breadcrumb-123", "--until=2026-10-10T09:00:00Z", "--definition=routeRequest",
            "--operation=choice", "--result-type=CHOICE" })
    void auditEventLookupRejectsIgnoredQueryOptions(String option) throws Exception {
        assertEquals(2, command(main().command(new SemanticAudit())).execute(Long.toString(pid), "--event-id=decision-1",
                option, "--json"));
        assertError(2, "cannot be combined");
        assertTrue(actionFiles().isEmpty());
    }

    @Test
    void auditQueryFailureHasNonzeroExitAndKeepsTheStableErrorCode() throws Exception {
        assertEquals(1, respond(main().command(new SemanticAudit()), request -> jsonUnchecked("""
                {"audit":{"reader":"remote"},"error":"audit_query_failed"}
                """), "--json"));
        assertError(1, "Audit query failed");
        assertEquals("audit_query_failed", json(printer.getStdout()).get("error"));
        assertEquals("remote", json(printer.getStdout()).getMap("audit").get("reader"));
    }

    @Test
    void auditUnavailableEventRetainsItsResponseWithNotFoundExitCode() throws Exception {
        assertEquals(3, respond(main().command(new SemanticAudit()), request -> jsonUnchecked("""
                {"audit":{"reader":"memory"},"record":null,"evidence":[]}
                """), "--event-id=missing-event", "--json"));
        assertError(3, "missing-event");
        assertTrue(json(printer.getStdout()).containsKey("record"));
        assertTrue(json(printer.getStdout()).getCollection("evidence").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void auditUnavailableCaseReportsTheRequestedAnchor(boolean jsonOutput) throws Exception {
        assertEquals(3, respond(main().command(new SemanticAudit()), request -> {
            assertEquals("missing-anchor", request.get("caseEventId"));
            return jsonUnchecked("{\"audit\":{\"reader\":\"memory\"},\"records\":[],\"unavailable\":true}");
        }, "--case-event-id=missing-anchor", "--json=" + jsonOutput));
        assertTrue(printer.getStderr().contains("missing-anchor"), printer.getStderr());
        assertFalse(printer.getStderr().contains("null"), printer.getStderr());
        if (jsonOutput) {
            assertError(3, "missing-anchor");
            assertEquals(true, json(printer.getStdout()).get("unavailable"));
        }
    }

    @Test
    void auditExpiredCursorIsAnExplicitFailureWithRetentionDetails() throws Exception {
        assertEquals(1, respond(main().command(new SemanticAudit()), request -> jsonUnchecked("""
                {"audit":{"reader":"memory"},"records":[],"cursorExpired":true,"evicted":9}
                """), "--cursor=old-page", "--json"));
        assertError(1, "cursor expired");
        assertEquals(true, json(printer.getStdout()).get("cursorExpired"));
        assertEquals(9L, json(printer.getStdout()).getLong("evicted"));
    }

    private void writeVersion(String version) throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(pid + "-status.json"),
                "{\"context\":{\"name\":\"semantic-test\",\"phase\":4,\"version\":\"" + version + "\"}}");
    }

    private CamelJBangMain main() {
        return new CamelJBangMain().withPrinter(printer);
    }

    // runs the command as the CLI does: the usage errors and the errors of the command go to the printer
    private Runner command(SemanticActionCommand command) {
        return args -> command.getMain().run(new CommandTree(command), args);
    }

    @FunctionalInterface
    private interface Runner {
        int execute(String... args);
    }

    private int respond(SemanticActionCommand command, Function<JsonObject, JsonObject> response, String... options)
            throws Exception {
        List<String> args = new ArrayList<>(List.of(options));
        args.add(Long.toString(pid));
        return respond(() -> command(command).execute(args.toArray(String[]::new)), response);
    }

    private int respond(IntSupplier call, Function<JsonObject, JsonObject> response) throws Exception {
        var completed = new AtomicBoolean();
        var responder = CompletableFuture.runAsync(() -> {
            try {
                // plays the integration, which polls for actions: by default Awaitility waits 100 millis before it
                // looks the first time, which three times per request was most of the time of this test
                while (!completed.get()) {
                    await().pollInterval(Duration.ofMillis(10)).atMost(5, TimeUnit.SECONDS)
                            .until(() -> completed.get() || !actionFiles().isEmpty());
                    if (completed.get()) {
                        break;
                    }
                    Path request = actionFiles().get(0);
                    await().pollInterval(Duration.ofMillis(10)).atMost(5, TimeUnit.SECONDS)
                            .until(() -> Files.size(request) > 0);
                    reply(request, response.apply(json(Files.readString(request))));
                    await().pollInterval(Duration.ofMillis(10)).atMost(5, TimeUnit.SECONDS)
                            .until(() -> !Files.exists(request));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, executor);
        int result;
        try {
            result = call.getAsInt();
        } finally {
            completed.set(true);
        }
        responder.get(5, TimeUnit.SECONDS);
        assertTrue(actionFiles().isEmpty());
        return result;
    }

    private static void reply(Path request, JsonObject response) throws Exception {
        Path output = request.resolveSibling(request.getFileName().toString().replace("-action-", "-output-"));
        Files.writeString(output, response.toJson());
    }

    private List<Path> actionFiles() throws Exception {
        try (var files = Files.list(CommandLineHelper.getCamelDir())) {
            return files.filter(path -> path.getFileName().toString().startsWith(pid + "-action-")).toList();
        }
    }

    private void assertError(int code, String message) {
        JsonObject result = jsonUnchecked(printer.getStdout());
        assertEquals("error", result.get("status"));
        assertEquals(code, result.getInteger("code"));
        assertTrue(result.getString("message").contains(message), result.toJson());
        assertFalse(printer.getStderr().isBlank());
    }

    private static JsonObject json(String value) throws Exception {
        JsonArray documents = Jsoner.deserializeMany(new StringReader(value));
        assertEquals(1, documents.size(), "Expected exactly one JSON document");
        return documents.getMap(0);
    }

    private static JsonObject jsonUnchecked(String value) {
        try {
            return json(value);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
