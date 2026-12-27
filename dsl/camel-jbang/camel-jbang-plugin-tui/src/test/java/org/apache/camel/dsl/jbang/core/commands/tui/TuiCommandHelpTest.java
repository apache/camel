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
package org.apache.camel.dsl.jbang.core.commands.tui;

import org.apache.camel.dsl.jbang.core.commands.CamelJBangMain;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CommandLineTestHelper;
import org.apache.camel.dsl.jbang.core.common.CommandTree;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guards what {@code camel tui --help} (and its delegate {@link CamelMonitor}) tells the user about the options.
 */
class TuiCommandHelpTest {

    @Test
    void recordNeedsATapeFile() {
        // --record plays a tape: without the file it used to be accepted and then ignored
        assertThatThrownBy(() -> CommandLineTestHelper.parse(tuiCommand(), "--record"))
                .isInstanceOf(CliException.class);
        assertThatThrownBy(() -> CommandLineTestHelper.parse(monitor(), "--record"))
                .isInstanceOf(CliException.class);
    }

    @Test
    void helpShowsTheRecordFileAndEachDefaultOnce() throws Exception {
        for (Object command : new Object[] { tuiCommand(), monitor() }) {
            String help = new CommandTree(command).parser().printHelp();

            assertThat(help)
                    .contains("--record=<file>")
                    .doesNotContain("[--record]")
                    // the help prints the default of an option itself, as "Default: ..."
                    .doesNotContain("(default:")
                    .doesNotContain("DEFAULT-VALUE")
                    .contains("Default: 8123");
            // the name argument also takes the directory of a project (the help wraps the text)
            assertThat(help.replaceAll("\\s+", " ")).contains("or the directory of a project to open");
        }
    }

    private TuiCommand tuiCommand() {
        return new CamelJBangMain().command(new TuiCommand(getClass().getClassLoader()));
    }

    private CamelMonitor monitor() {
        return new CamelJBangMain().command(new CamelMonitor(getClass().getClassLoader()));
    }
}
