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
package org.apache.camel.test.infra.wolfdefender.services;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.spi.annotations.InfraService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ResourceLock("java.lang.System.properties")
class WolfDefenderLocalInfraServiceTest {
    private static final String FILE = "onnx/onnx_fp32/model.onnx";
    private static final byte[] CONTENT = "model fixture".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path directory;
    private final String previous = System.getProperty(WolfDefenderService.MODEL_DIRECTORY);

    @AfterEach
    void restore() {
        if (previous == null) {
            System.clearProperty(WolfDefenderService.MODEL_DIRECTORY);
        } else {
            System.setProperty(WolfDefenderService.MODEL_DIRECTORY, previous);
        }
    }

    @Test
    void isTheWolfDefenderInfraService() {
        var annotation = WolfDefenderLocalInfraService.class.getAnnotation(InfraService.class);
        assertThat(annotation.service()).isEqualTo(WolfDefenderInfraService.class);
        assertThat(annotation.serviceAlias()).containsExactly("wolf-defender");
    }

    @Test
    void downloadsOnceAndReportsTheModelDirectory() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/" + FILE, exchange -> {
            exchange.sendResponseHeaders(200, CONTENT.length);
            try (var output = exchange.getResponseBody()) {
                output.write(CONTENT);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var source = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            var artifacts = Map.of(FILE,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CONTENT)));
            var infra = new WolfDefenderLocalInfraService(new WolfDefenderService(directory, true, source, artifacts));
            infra.initialize();
            infra.shutdown();
            assertThat(infra.modelDirectory()).isEqualTo(directory.toString());
            assertThat(infra.revision()).isEqualTo(WolfDefenderService.REVISION);
            assertThat(System.getProperty(WolfDefenderService.MODEL_DIRECTORY)).isEqualTo(directory.toString());
            assertThat(Files.readAllBytes(directory.resolve(FILE))).isEqualTo(CONTENT);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void checksAnExistingDirectoryWithoutDownloading() {
        System.setProperty(WolfDefenderService.MODEL_DIRECTORY, directory.toString());
        var infra = new WolfDefenderLocalInfraService();
        assertThatThrownBy(infra::initialize).hasRootCauseInstanceOf(NoSuchFileException.class);
        assertThat(directory).isEmptyDirectory();
    }
}
