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
package org.apache.camel.component.file;

import java.io.File;
import java.nio.file.Files;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28757: with localWorkDirectory, a second file producer on the same exchange must read the renamed target file
 * instead of failing on the moved work file, and a missing local work file (such as in a multicast branch) must fail
 * with a clear error.
 */
public class FileProducerLocalWorkPathSecondProducerTest extends ContextTestSupport {

    @Test
    public void testSequentialFileProducersWithFileBody() throws Exception {
        File workFile = testFile("work/seq-file.txt").toFile();
        workFile.getParentFile().mkdirs();
        Files.writeString(workFile.toPath(), "hello file");

        template.sendBodyAndHeader("direct:sequential", workFile, Exchange.FILE_LOCAL_WORK_PATH,
                workFile.getAbsolutePath());

        assertFalse(workFile.exists(), "Local work file should have been moved");
        assertEquals("hello file", Files.readString(testFile("out1/data.txt")));
        assertEquals("hello file", Files.readString(testFile("out2/data.txt")));
    }

    @Test
    public void testSequentialFileProducersWithRemoteStyleGenericFile() throws Exception {
        File workFile = testFile("work/seq-remote.txt").toFile();
        workFile.getParentFile().mkdirs();
        Files.writeString(workFile.toPath(), "hello remote");

        // Simulates a remote file consumer (FTP/SFTP) with localWorkDirectory: getFile() is a non-File handle while
        // getBody() holds the local java.io.File
        GenericFile<Object> remoteFile = new GenericFile<>();
        remoteFile.setFile(new Object());
        remoteFile.setBody(workFile);
        remoteFile.setFileName("data.txt");

        template.sendBodyAndHeader("direct:sequential", remoteFile, Exchange.FILE_LOCAL_WORK_PATH,
                workFile.getAbsolutePath());

        assertFalse(workFile.exists(), "Local work file should have been moved");
        assertEquals("hello remote", Files.readString(testFile("out1/data.txt")));
        assertEquals("hello remote", Files.readString(testFile("out2/data.txt")));
    }

    @Test
    public void testSequentialFileProducersWithLocalGenericFile() throws Exception {
        File workFile = testFile("work/seq-local-gf.txt").toFile();
        workFile.getParentFile().mkdirs();
        Files.writeString(workFile.toPath(), "hello generic");

        GenericFile<File> localGf = new GenericFile<>();
        localGf.setFile(workFile);
        localGf.setBody(workFile);
        localGf.setFileName("data.txt");

        template.sendBodyAndHeader("direct:sequential", localGf, Exchange.FILE_LOCAL_WORK_PATH,
                workFile.getAbsolutePath());

        assertFalse(workFile.exists(), "Local work file should have been moved");
        assertEquals("hello generic", Files.readString(testFile("out1/data.txt")));
        assertEquals("hello generic", Files.readString(testFile("out2/data.txt")));
    }

    @Test
    public void testSequentialFileProducersWithTempFileName() throws Exception {
        File workFile = testFile("work/seq-temp.txt").toFile();
        workFile.getParentFile().mkdirs();
        Files.writeString(workFile.toPath(), "hello temp");

        template.sendBodyAndHeader("direct:sequentialTemp", workFile, Exchange.FILE_LOCAL_WORK_PATH,
                workFile.getAbsolutePath());

        assertFalse(workFile.exists(), "Local work file should have been moved");
        assertFalse(Files.exists(testFile("out1/tmp-data.txt")), "Temp file should have been renamed");
        assertEquals("hello temp", Files.readString(testFile("out1/data.txt")));
        assertEquals("hello temp", Files.readString(testFile("out2/data.txt")));
    }

    @Test
    public void testMissingLocalWorkFileThrowsClearError() throws Exception {
        File missing = testFile("work/missing.txt").toFile();

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:single", missing, Exchange.FILE_LOCAL_WORK_PATH,
                        missing.getAbsolutePath()));
        GenericFileOperationFailedException cause
                = assertInstanceOf(GenericFileOperationFailedException.class, e.getCause());
        assertTrue(cause.getMessage().contains("Local work file does not exist"), cause.getMessage());
        assertTrue(cause.getMessage().contains(missing.getAbsolutePath()), cause.getMessage());
    }

    @Test
    public void testMulticastSecondBranchFailsWithClearError() throws Exception {
        File workFile = testFile("work/multi.txt").toFile();
        workFile.getParentFile().mkdirs();
        Files.writeString(workFile.toPath(), "hello multi");

        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:multicast", workFile, Exchange.FILE_LOCAL_WORK_PATH,
                        workFile.getAbsolutePath()));
        CamelExchangeException exchangeException = assertInstanceOf(CamelExchangeException.class, e.getCause());
        GenericFileOperationFailedException cause
                = assertInstanceOf(GenericFileOperationFailedException.class, exchangeException.getCause());
        assertTrue(cause.getMessage().contains("Local work file does not exist"), cause.getMessage());
        assertTrue(cause.getMessage().contains(workFile.getAbsolutePath()), cause.getMessage());
        assertEquals("hello multi", Files.readString(testFile("multi1/data.txt")));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:sequential")
                        .to(fileUri("out1?fileName=data.txt"))
                        .to(fileUri("out2?fileName=data.txt"));

                from("direct:sequentialTemp")
                        .to(fileUri("out1?fileName=data.txt&tempFileName=tmp-${file:name}"))
                        .to(fileUri("out2?fileName=data.txt"));

                from("direct:single")
                        .to(fileUri("single?fileName=data.txt"));

                from("direct:multicast")
                        .multicast().stopOnException()
                        .to(fileUri("multi1?fileName=data.txt"))
                        .to(fileUri("multi2?fileName=data.txt"));
            }
        };
    }
}
