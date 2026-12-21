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
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.cli.connector.CliActionDispatcher;
import org.apache.camel.cli.connector.CliConnectorTransport;
import org.apache.camel.cli.connector.CliSnapshotProducer;
import org.apache.camel.cli.connector.DefaultCliConnectorFactory;
import org.apache.camel.cli.connector.LocalCliConnector;
import org.apache.camel.dsl.jbang.core.common.CommandLineHelper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.CliConnectorFactory;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The data format tool in the selected integration (CAMEL-24908): the transform action of its CLI connector runs the
 * data format the integration has, here one of the test that only the integration knows.
 */
class DataFormatInTheIntegrationTest {

    private static final long PID = 4712L;

    @TempDir
    Path home;

    private Path previousHome;
    private DefaultCamelContext context;
    private LocalCliConnector connector;
    private FakeIntegration integration;

    @BeforeEach
    void start() throws Exception {
        previousHome = CommandLineHelper.getHomeDir();
        CommandLineHelper.useHomeDir(home.toString());
        Files.createDirectories(CommandLineHelper.getCamelDir());
        context = new DefaultCamelContext();
        var disabled = new DefaultCliConnectorFactory();
        disabled.setEnabled(false);
        context.getCamelContextExtension().addContextPlugin(CliConnectorFactory.class, disabled);
        context.getRegistry().bind("lines", new LinesDataFormat());
        context.start();
        connector = new LocalCliConnector(new DefaultCliConnectorFactory()) {
            @Override
            protected CliConnectorTransport createTransport(String name) {
                // the fake integration takes the action files; the connector only answers them
                return new CliConnectorTransport() {
                    @Override
                    public void configure(
                            CamelContext camelContext, CliActionDispatcher dispatcher,
                            CliSnapshotProducer snapshots, Runnable shutdown) {
                    }

                    @Override
                    public void start() {
                    }

                    @Override
                    public void stop() {
                    }
                };
            }
        };
        connector.setCamelContext(context);
        connector.start();
        integration = new FakeIntegration(PID, this::transform);
    }

    @AfterEach
    void stop() throws Exception {
        integration.close();
        connector.stop();
        context.close();
        CommandLineHelper.useHomeDir(previousHome.toString());
    }

    @Test
    void unmarshalInTheIntegration() {
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("lines", false, "a\nb", null));

        assertThat(result.getString("evaluatedIn")).startsWith("the running integration");
        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("outputClass")).isEqualTo("java.util.ArrayList");
        assertThat(result.getString("outputShape")).isEqualTo("a List of 2 elements, each a String");
        assertThat(integration.lastAction().getString("direction")).isEqualTo("unmarshal");
    }

    @Test
    void marshalSendsTheBodyAsData() {
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("lines", true, "[\"a\",\"b\"]", null));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("output")).isEqualTo("a\nb");
        assertThat(integration.lastAction().get("data")).isEqualTo(List.of("a", "b"));
    }

    @Test
    void theOptionsGoToTheAction() {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("separator", ";");
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("lines", false, "a;b", options));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("outputShape")).isEqualTo("a List of 2 elements, each a String");
    }

    /**
     * CAMEL-28605: the dataformat endpoint of an integration ignores an option the data format does not have, so it is
     * an error that names the options it has, before the integration is asked.
     */
    @Test
    void anUnknownOptionIsAnErrorBeforeTheIntegrationIsAsked() {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("useMap", true);
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("csv", false, "a,b", options));

        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).startsWith("The data format csv has no option useMap; its options are: ")
                .contains("useMaps");
        assertThat(integration.lastAction()).isNull();
    }

    /** The error of the data format in the integration is answered, as a local one is. */
    @Test
    void anErrorOfTheDataFormatIsAnswered() {
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("lines", true, "not a list", null));

        assertThat(result.getString("evaluatedIn")).startsWith("the running integration");
        assertThat(result.getString("status")).isEqualTo("error");
        assertThat(result.getString("error")).contains("cannot be cast to class java.util.List");
    }

    /** A sample body that starts with file: is text, never a file the integration reads. */
    @Test
    void aBodyThatLooksLikeAFileIsText() {
        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("lines", false, "file:/no/such/file.txt", null));

        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(result.getString("output")).isEqualTo("[\"file:/no/such/file.txt\"]");
        assertThat(integration.lastAction().getBoolean("bodyIsText")).isTrue();
    }

    /** An integration before Camel 4.25 reads a body file:path as a file: it runs locally instead. */
    @Test
    void anIntegrationBefore425DoesNotGetABodyThatLooksLikeAFile() throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\": {\"name\": \"orders\", \"version\": \"4.24.0\"}}");

        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("json", false, "file:/etc/hosts", null));

        assertThat(result.getString("evaluatedIn")).startsWith("a local scratch context");
        assertThat(result.getString("note")).contains("reads a body that starts with file: as a file");
        assertThat(integration.actions()).isEmpty();
    }

    /** The transform action of an integration before Camel 4.25 only unmarshals: marshal is done locally. */
    @Test
    void anIntegrationBefore425MarshalsLocally() throws Exception {
        Files.writeString(CommandLineHelper.getCamelDir().resolve(PID + "-status.json"),
                "{\"context\": {\"name\": \"orders\", \"version\": \"4.24.0\"}}");

        JsonObject result = DataFormatEvaluator.evaluate(ctx(),
                new DataFormatEvaluator.Request("json", true, "{\"a\":1}", null));

        assertThat(result.getString("evaluatedIn")).startsWith("a local scratch context");
        assertThat(result.getString("note")).contains("runs Camel 4.24.0, which only unmarshals here");
        assertThat(result.getString("status")).as(result.toJson()).isEqualTo("ok");
        assertThat(integration.actions()).isEmpty();
    }

    private static ToolContext ctx() {
        ToolContext ctx = new ToolContext();
        ctx.selectProcess(PID);
        return ctx;
    }

    // the CLI connector answers the action, as in the integration
    private Object transform(JsonObject root) {
        try {
            AtomicReference<JsonObject> answer = new AtomicReference<>();
            assertThat(connector.dispatchAsync(root, answer::set).get(20, TimeUnit.SECONDS)).isTrue();
            return answer.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Text to its lines, and a List back to text, one element a line; the separator is an option. */
    public static final class LinesDataFormat extends ServiceSupport implements DataFormat {

        private String separator = "\n";

        public String getSeparator() {
            return separator;
        }

        public void setSeparator(String separator) {
            this.separator = separator;
        }

        @Override
        public void marshal(Exchange exchange, Object graph, OutputStream stream) throws Exception {
            List<String> lines = new ArrayList<>();
            ((List<?>) graph).forEach(o -> lines.add(String.valueOf(o)));
            stream.write(String.join(separator, lines).getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public Object unmarshal(Exchange exchange, InputStream stream) throws Exception {
            return new ArrayList<>(List.of(IOHelper.loadText(stream).strip().split(separator)));
        }
    }
}
