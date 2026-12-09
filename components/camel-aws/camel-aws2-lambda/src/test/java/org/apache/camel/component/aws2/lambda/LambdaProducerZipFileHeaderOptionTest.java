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
package org.apache.camel.component.aws2.lambda;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CamelAwsLambdaZipFile header with the default endpoint, where allowZipFileFromHeader is false, and with
 * allowZipFileFromHeader=true.
 */
public class LambdaProducerZipFileHeaderOptionTest extends CamelTestSupport {

    private static final byte[] ZIP_BYTES = new byte[] { 0x50, 0x4B, 0x03, 0x04, 1, 2, 3 };

    @BindToRegistry("awsLambdaClient")
    AmazonLambdaClientMock clientMock = new AmazonLambdaClientMock();

    @TempDir
    Path tempDir;

    private Path writeZipFile() throws Exception {
        return Files.write(tempDir.resolve("function.zip"), ZIP_BYTES);
    }

    private static Map<String, Object> createHeaders() {
        Map<String, Object> headers = new HashMap<>();
        headers.put(Lambda2Constants.RUNTIME, "nodejs22.x");
        headers.put(Lambda2Constants.HANDLER, "GetHelloWithName.handler");
        headers.put(Lambda2Constants.ROLE, "arn:aws:iam::643534317684:role/lambda-execution-role");
        return headers;
    }

    private static void assertNotAllowed(Runnable send) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class, send::run);
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("allowZipFileFromHeader"), cause.getMessage());
        assertTrue(cause.getMessage().contains(Lambda2Constants.ZIP_FILE), cause.getMessage());
    }

    @Test
    public void createFailsWhenTheZipFileHeaderIsNotAllowed() throws Exception {
        Map<String, Object> headers = createHeaders();
        headers.put(Lambda2Constants.ZIP_FILE, writeZipFile().toString());

        assertNotAllowed(() -> template.sendBodyAndHeaders("direct:createFunction", new byte[] { 1 }, headers));
        assertNull(clientMock.createFunctionRequest);
    }

    @Test
    public void updateFailsWhenTheZipFileHeaderIsNotAllowed() throws Exception {
        String zipFile = writeZipFile().toString();

        assertNotAllowed(
                () -> template.sendBodyAndHeader("direct:updateFunction", new byte[] { 1 }, Lambda2Constants.ZIP_FILE,
                        zipFile));
        assertNull(clientMock.updateFunctionCodeRequest);
    }

    @Test
    public void createTakesTheCodeFromAFileBody() throws Exception {
        template.sendBodyAndHeaders("direct:createFunction", writeZipFile().toFile(), createHeaders());

        assertArrayEquals(ZIP_BYTES, clientMock.createFunctionRequest.code().zipFile().asByteArray());
    }

    @Test
    public void updateTakesTheCodeFromAFileBody() throws Exception {
        template.sendBody("direct:updateFunction", writeZipFile().toFile());

        assertArrayEquals(ZIP_BYTES, clientMock.updateFunctionCodeRequest.zipFile().asByteArray());
    }

    @Test
    public void createTakesTheZipFileHeaderWhenAllowed() throws Exception {
        Map<String, Object> headers = createHeaders();
        headers.put(Lambda2Constants.ZIP_FILE, writeZipFile().toString());
        template.sendBodyAndHeaders("direct:createFunctionZipFileHeader", null, headers);

        assertArrayEquals(ZIP_BYTES, clientMock.createFunctionRequest.code().zipFile().asByteArray());
    }

    @Test
    public void updateTakesTheZipFileHeaderWhenAllowed() throws Exception {
        template.sendBodyAndHeader("direct:updateFunctionZipFileHeader", null, Lambda2Constants.ZIP_FILE,
                writeZipFile().toString());

        assertArrayEquals(ZIP_BYTES, clientMock.updateFunctionCodeRequest.zipFile().asByteArray());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:createFunction")
                        .to("aws2-lambda://GetHelloWithName?awsLambdaClient=#awsLambdaClient&operation=createFunction");
                from("direct:updateFunction")
                        .to("aws2-lambda://GetHelloWithName?awsLambdaClient=#awsLambdaClient&operation=updateFunction");
                from("direct:createFunctionZipFileHeader")
                        .to("aws2-lambda://GetHelloWithName?awsLambdaClient=#awsLambdaClient&operation=createFunction"
                            + "&allowZipFileFromHeader=true");
                from("direct:updateFunctionZipFileHeader")
                        .to("aws2-lambda://GetHelloWithName?awsLambdaClient=#awsLambdaClient&operation=updateFunction"
                            + "&allowZipFileFromHeader=true");
            }
        };
    }
}
