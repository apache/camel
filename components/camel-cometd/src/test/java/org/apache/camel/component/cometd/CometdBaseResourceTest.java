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
package org.apache.camel.component.cometd;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.cometd.server.http.jakarta.CometDServlet;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.server.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CometdBaseResourceTest extends CamelTestSupport {

    @TempDir
    Path tempDir;

    @Test
    void testFileLocationWithColon() throws Exception {
        // only the first colon separates the prefix, as in file:C:/web on Windows
        Path dir = Files.createDirectory(tempDir.resolve("web:app"));

        ServletContextHandler handler = createServlet("file:" + dir);

        assertEquals(dir.toRealPath(), handler.getBaseResource().getPath().toRealPath());
    }

    @Test
    void testClasspathLocation() throws Exception {
        ServletContextHandler handler = createServlet("classpath:webapp");

        assertTrue(Files.isDirectory(handler.getBaseResource().getPath()));
    }

    @Test
    void testMissingPrefix() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> createServlet("webapp"));
        assertTrue(e.getMessage().contains("must start with file: or classpath:"), e.getMessage());
    }

    @Test
    void testUnknownPrefix() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> createServlet("http:webapp"));
        assertTrue(e.getMessage().contains("must start with file: or classpath:"), e.getMessage());
    }

    @Test
    void testClasspathLocationNotFound() {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> createServlet("classpath:no-such-webapp"));
        assertTrue(e.getMessage().contains("is not found on the classpath"), e.getMessage());
    }

    private ServletContextHandler createServlet(String baseResource) throws Exception {
        // the server is not started: the endpoint does not listen on its port
        CometdEndpoint endpoint = context.getEndpoint("cometd://127.0.0.1/service/test", CometdEndpoint.class);
        endpoint.setBaseResource(baseResource);
        Server server = new Server();
        CometDServlet servlet = endpoint.getComponent().createServletForConnector(server, endpoint);
        assertNotNull(servlet);
        return (ServletContextHandler) server.getHandler();
    }
}
