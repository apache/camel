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
package org.apache.camel.component.box.internal;

import org.apache.camel.spi.Metadata;

/**
 * Constants for Box component.
 */
public interface BoxConstants {

    // prefix for parameters when passed as exchange header properties
    /**
     * The prefix of the headers that carry the parameters of the API method: the header CamelBox.fileName holds the
     * fileName parameter.
     */
    @Metadata(description = "The prefix of the headers that carry the parameters of the API method: the header"
                            + " CamelBox.fileName holds the fileName parameter.",
              javaType = "Object")
    String PROPERTY_PREFIX = "CamelBox.";

    // thread profile name for this component
    String THREAD_PROFILE_NAME = "CamelBox";
}
