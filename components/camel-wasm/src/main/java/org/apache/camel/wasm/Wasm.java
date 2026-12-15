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
package org.apache.camel.wasm;

import org.apache.camel.spi.Metadata;

public final class Wasm {
    public static final String SCHEME = "wasm";

    private Wasm() {
    }

    public static class Headers {

        /**
         * The exit code of the module: 0 when it returned from its {@code _start} function, otherwise the value it
         * passed to {@code proc_exit}. Not set when the module trapped, timed out or exceeded maxOutputSize.
         */
        @Metadata(description = "The exit code of the module: 0 when it returned from its `_start` function, otherwise the"
                                + " value it passed to `proc_exit`. Not set when the module trapped, timed out or exceeded"
                                + " maxOutputSize.",
                  javaType = "Integer")
        public static final String EXIT_CODE = "CamelWasmExitCode";

        /**
         * What the module wrote to its standard error, decoded as UTF-8. Not set when the module wrote nothing or timed
         * out.
         */
        @Metadata(description = "What the module wrote to its standard error, decoded as UTF-8. Not set when the module"
                                + " wrote nothing or timed out.",
                  javaType = "String")
        public static final String STDERR = "CamelWasmStderr";
    }

}
