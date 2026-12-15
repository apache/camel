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
package org.apache.camel.maven.packaging.endpoint;

import org.apache.camel.Component;
import org.apache.camel.spi.Metadata;

/**
 * A base component of a module that other modules share, such as camel-kafka-common, which has no endpoint of its own
 * (CAMEL-28308).
 */
public abstract class SomeSharedComponent implements Component {

    @Metadata(description = "A component option of the shared module.")
    private String componentOption;
    @Metadata(description = "Not an option.", skip = true)
    private String skipped;

    public void setComponentOption(String componentOption) {
        this.componentOption = componentOption;
    }

    public void setSkipped(String skipped) {
        this.skipped = skipped;
    }
}
