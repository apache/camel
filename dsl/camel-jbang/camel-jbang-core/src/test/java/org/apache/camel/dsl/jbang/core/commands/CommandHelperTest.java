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
package org.apache.camel.dsl.jbang.core.commands;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class CommandHelperTest {

    @Test
    void cleanExportDirKeepsNamesThatStartWithADot(@TempDir Path dir) throws Exception {
        // on Windows these do not have the hidden attribute (CAMEL-28390)
        Path env = Files.writeString(dir.resolve(".env"), "A=1");
        Path head = Files.writeString(Files.createDirectories(dir.resolve(".git")).resolve("HEAD"), "ref");
        Path pom = Files.writeString(dir.resolve("pom.xml"), "");
        Path src = Files.createDirectories(dir.resolve("src"));

        CommandHelper.cleanExportDir(dir.toString());
        assertThat(env).hasContent("A=1");
        assertThat(head).hasContent("ref");
        assertThat(pom).doesNotExist();
        assertThat(src).doesNotExist();

        // unless the hidden files are to be deleted too
        CommandHelper.cleanExportDir(dir.toString(), false);
        assertThat(dir).isEmptyDirectory();
    }
}
