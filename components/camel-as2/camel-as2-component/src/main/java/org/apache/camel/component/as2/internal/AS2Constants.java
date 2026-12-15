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
package org.apache.camel.component.as2.internal;

import org.apache.camel.spi.Metadata;

/**
 * Constants for AS2 component.
 */
public interface AS2Constants {

    // suffix for parameters when passed as exchange header properties
    /**
     * The prefix of the headers that carry the parameters of the API method: the header CamelAs2.requestUri holds the
     * requestUri parameter. The name without the dot, such as CamelAs2RequestUri, works too.
     */
    @Metadata(label = "producer",
              description = "The prefix of the headers that carry the parameters of the API method: the header CamelAs2.requestUri holds the requestUri parameter."
                            + " The name without the dot, such as CamelAs2RequestUri, works too.",
              javaType = "Object")
    String PROPERTY_PREFIX = "CamelAs2.";

    // thread profile name for this component
    String THREAD_PROFILE_NAME = "CamelAs2";

    // header property containing the AS2 Interchange.
    String AS2_INTERCHANGE = PROPERTY_PREFIX + "interchange";
}
