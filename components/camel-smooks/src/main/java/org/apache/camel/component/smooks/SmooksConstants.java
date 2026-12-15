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
package org.apache.camel.component.smooks;

import org.apache.camel.spi.Metadata;

/**
 * Smooks constants
 */
public final class SmooksConstants {

    /**
     * The Smooks ExecutionContext of the call. The component sets it on the message on every call, and reads it only
     * when allowExecutionContextFromHeader is true.
     */
    @Metadata(label = "advanced",
              description = "The Smooks ExecutionContext of the call. The component sets it on the message on"
                            + " every call, and reads it only when allowExecutionContextFromHeader"
                            + " is true.",
              javaType = "org.smooks.api.ExecutionContext")
    public static final String SMOOKS_EXECUTION_CONTEXT = "CamelSmooksExecutionContext";
}
