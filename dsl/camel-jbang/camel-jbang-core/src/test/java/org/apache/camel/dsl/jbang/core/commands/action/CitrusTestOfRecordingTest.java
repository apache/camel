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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.apache.camel.dsl.jbang.core.commands.ai.CitrusTestChecks;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Citrus test of a recording (CAMEL-29097).
 */
class CitrusTestOfRecordingTest {

    private static final String CALLS = """
            [ { "endpoint": "http://localhost:8080/items/MUG", "request": {}, "answer": { "body": "x" } } ]
            """;

    @TempDir
    Path project;

    private Path recording;

    @BeforeEach
    void aProject() throws IOException {
        recording = Files.createDirectories(project.resolve("recordings/orders"));
        write("orders.camel.yaml", "- from:\n    uri: platform-http:/orders\n");
    }

    private void write(String file, String text) throws IOException {
        Files.writeString(project.resolve(file), text);
    }

    /** A recorded request with its answer. */
    private void record(String number, String request, String headers, String body, String reply, String replyHeaders)
            throws IOException {
        String folder = "recordings/orders/" + number;
        write(folder + "." + TraceRecorder.extension(body), body);
        write(folder + ".properties", headers);
        if (request != null) {
            write(folder + ".request.properties", request);
        }
        if (reply != null) {
            write(folder + ".reply." + TraceRecorder.extension(reply), reply);
            write(folder + ".reply.properties", replyHeaders);
        }
    }

    private CitrusTestOfRecording.Created create(String... ignore) throws IOException {
        CitrusTestOfRecording.Created created = CitrusTestOfRecording.create(new CitrusTestOfRecording.Options(
                recording, List.of(ignore), "orders", CitrusTestOfRecording.sources(project), "test"));
        Path testDir = Files.createDirectories(project.resolve("test/orders")).getParent();
        for (Map.Entry<String, String> file : created.files().entrySet()) {
            Files.writeString(testDir.resolve(file.getKey()), file.getValue());
        }
        // every test is one that Citrus takes
        assertThat(CitrusTestChecks.validate(test(created), project, "test/orders.citrus.it.yaml")).isEmpty();
        return created;
    }

    private static String test(CitrusTestOfRecording.Created created) {
        return created.files().get("orders.citrus.it.yaml");
    }

    /** The value at a path of keys and indexes in the test. */
    private static Object value(CitrusTestOfRecording.Created created, Object... path) {
        Object answer = new Yaml().load(test(created));
        for (Object part : path) {
            answer = part instanceof Integer i ? ((List<?>) answer).get(i) : ((Map<?, ?>) answer).get(part);
        }
        return answer;
    }

    @Test
    void sendsTheRequestsAndChecksTheAnswers() throws IOException {
        record("001", "method=POST\npath=/orders\nquery=item=a%20b&item=MUG\n",
                "Accept=*/*\nContent-Type=application/json\nHost=localhost\\:8080\nUser-Agent=curl\nitem=MUG\nX-Tenant=acme\n",
                "{\"qty\": 2}", "{\"id\": 1, \"createdAt\": \"11:09\", \"lines\": [{\"id\": 7, \"item\": \"MUG\"}]}",
                "CamelHttpResponseCode=201\nContent-Type=application/json; charset\\=utf-8\nitem=MUG\n");
        write("recordings/orders/001.calls.json", CALLS);

        CitrusTestOfRecording.Created created = create("/createdAt", "/lines/*/id", "/gone");

        assertThat(created.tests()).isEqualTo(1);
        assertThat(created.notes()).containsExactly("--ignore=/gone is in none of the answers");
        assertThat(created.files()).containsOnlyKeys("orders.citrus.it.yaml", "orders/001.calls.json")
                .containsEntry("orders/001.calls.json", CALLS);
        assertThat(value(created, "name")).isEqualTo("orders-test");
        assertThat(value(created, "actions", 0, "camel", "cli", "run", "integration", "file"))
                .isEqualTo("../orders.camel.yaml");
        assertThat(value(created, "actions", 0, "camel", "cli", "run", "args"))
                .isEqualTo(List.of("--stub-answers=test/orders", "--stub-delay=none"));
        assertThat(value(created, "actions", 1, "http", "sendRequest")).isEqualTo(Map.of("POST", Map.of(
                "path", "/orders?item=a%20b&item=MUG", "contentType", "application/json",
                "headers", List.of(Map.of("name", "X-Tenant", "value", "acme")),
                "body", Map.of("data", "{\"qty\": 2}"))));
        assertThat(value(created, "actions", 2, "http", "receiveResponse", "response")).isEqualTo(Map.of(
                "status", 201,
                "headers", List.of(Map.of("name", "Content-Type", "value", "@startsWith('application/json')@")),
                "body", Map.of("data",
                        "{\"id\":1,\"createdAt\":\"@ignore@\",\"lines\":[{\"id\":\"@ignore@\",\"item\":\"MUG\"}]}")));
    }

    @Test
    void aRouteThatFailsOrHasNoBody() throws IOException {
        record("001", "method=GET\npath=/orders/7\n", "id=7\nAuthorization=xxxxxx\n", "", null, null);
        write("recordings/orders/001.reply.properties", "CamelExceptionCaught=java.io.IOException\n");
        record("002", "method=DELETE\npath=/orders/7\n", "id=7\n", "", "", "");

        CitrusTestOfRecording.Created created = create();

        // id is of the path
        assertThat(value(created, "actions", 1, "http", "sendRequest", "GET")).isEqualTo(Map.of(
                "path", "/orders/7", "headers", List.of(Map.of("name", "Authorization", "value", "xxxxxx"))));
        assertThat(created.notes()).containsExactly(
                "The recording hides the value of the header Authorization: set it in the test");
        assertThat(value(created, "actions", 2, "http", "receiveResponse", "response")).isEqualTo(Map.of("status", 500));
        assertThat(value(created, "actions", 3, "http", "sendRequest", "DELETE")).isEqualTo(Map.of("path", "/orders/7"));
        assertThat(value(created, "actions", 4, "http", "receiveResponse", "response")).isEqualTo(Map.of("status", 204));
        // no calls were recorded: no real system is called either
        assertThat(value(created, "actions", 0, "camel", "cli", "run", "args")).isEqualTo(List.of("--stub=remote"));
    }

    @Test
    void theBodiesAreAsTheyWere() throws IOException {
        String lines = "it's \"quoted\"\n\n  ${name}: 1\n#x";
        String odd = " starts with a space\r\nand ends with a line\n";
        String large = "<order>" + "x".repeat(3000) + "</order>";
        record("001", "method=POST\npath=/orders\n", "", lines, odd, "");
        record("002", "method=POST\npath=/orders\n", "", odd, large, "");

        CitrusTestOfRecording.Created created = create();

        assertThat(value(created, "actions", 1, "http", "sendRequest", "POST", "body", "data"))
                .isEqualTo(lines.replace("${name}", "${//name//}"));
        assertThat(value(created, "actions", 2, "http", "receiveResponse", "response", "body", "data"))
                .isEqualTo(odd.strip());
        assertThat(value(created, "actions", 3, "http", "sendRequest", "POST", "body", "data")).isEqualTo(odd);
        assertThat(value(created, "actions", 4, "http", "receiveResponse", "response", "body", "resource", "file"))
                .isEqualTo("orders/002.reply.xml");
        assertThat(created.files()).containsEntry("orders/002.reply.xml", large);
    }

    @Test
    void whatLooksLikeAVariableOfTheTest() throws IOException {
        // checked with Citrus: it resolves the variables of JSON and text twice, and those of XML once
        record("001", "method=GET\npath=/orders\n", "X-Text=${a}\n", "", "{\"a\":\"${a}\"}", "");
        record("002", "method=GET\npath=/orders\n", "", "", "pay ${a}", "");
        record("003", "method=GET\npath=/orders\n", "", "", "<a>${a}</a>", "");

        CitrusTestOfRecording.Created created = create();

        assertThat(value(created, "actions", 1, "http", "sendRequest", "GET", "headers", 0, "value"))
                .isEqualTo("${//a//}");
        assertThat(value(created, "actions", 2, "http", "receiveResponse", "response", "body", "data"))
                .isEqualTo("{\"a\":\"${////a////}\"}");
        assertThat(value(created, "actions", 4, "http", "receiveResponse", "response", "body", "data"))
                .isEqualTo("pay ${////a////}");
        assertThat(value(created, "actions", 6, "http", "receiveResponse", "response", "body", "data"))
                .isEqualTo("<a>${//a//}</a>");
    }

    @Test
    void theOtherFilesOfTheProjectAreStartedToo() throws IOException {
        write("a.camel.yaml", "- from:\n    uri: direct:a\n");
        write("Beans.java", "class Beans {}");
        write("pom.xml", "<project/>");
        write("other.citrus.it.yaml", "name: other\nactions: []\n");
        record("001", "method=GET\npath=/orders\n", "", "", "ok", "");

        CitrusTestOfRecording.Created created = create();

        assertThat(value(created, "actions", 0, "camel", "cli", "run", "integration", "file"))
                .isEqualTo("../orders.camel.yaml");
        assertThat(value(created, "actions", 0, "camel", "cli", "run", "resources"))
                .isEqualTo(List.of("Beans.java", "a.camel.yaml"));
    }

    @Test
    void theMessagesThatATestCannotSend() throws IOException {
        record("001", "method=GET\npath=/orders\n", "", "", "ok", "");
        record("002", "method=POST\npath=/orders\n", "Content-Type=multipart/form-data; boundary\\=x\n", "x", "ok", "");
        record("003", "method=GET\npath=/orders\n", "", "", null, null);
        record("004", null, "", "x", "ok", "");

        assertThat(create().notes()).containsExactly(
                "Message 002 is left out: a multipart form is not recorded as the client sent it",
                "Message 003 is left out: no answer was recorded",
                "1 message that did not come in over HTTP, left out");
    }

    @Test
    void aRecordingWithoutRequests() throws IOException {
        record("001", null, "", "x", "ok", "");

        assertThatThrownBy(this::create).isInstanceOf(CliException.class)
                .hasMessageContaining("did not come in over HTTP").hasMessageContaining("camel cmd replay");
        assertThatThrownBy(() -> create("createdAt")).isInstanceOf(CliException.class).hasMessageContaining("--ignore");
    }
}
