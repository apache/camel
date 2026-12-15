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

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Endpoint options and headers of a module that other modules share, such as camel-kafka-common (CAMEL-28308).
 */
@UriParams
public class SomeSharedConfiguration {

    /**
     * A header of the shared module.
     */
    @Metadata(description = "A header of the shared module.")
    public static final String SHARED_HEADER = "CamelSharedHeader";
    @Metadata(description = "A header without Javadoc.")
    public static final String HEADER_WITHOUT_JAVADOC = "CamelHeaderWithoutJavadoc";
    @Metadata(description = "Not a header.")
    public static final int NOT_A_HEADER = 1;

    @UriParam(description = "An endpoint option of the shared module.")
    private String endpointOption;
    /**
     * A second copy of the description.
     */
    @UriParam(description = "An option whose field has Javadoc.")
    private String fieldJavadoc;
    @Metadata(description = "Not a component, so not an option.")
    private String notAnOption;

    public void setEndpointOption(String endpointOption) {
        this.endpointOption = endpointOption;
    }

    public void setFieldJavadoc(String fieldJavadoc) {
        this.fieldJavadoc = fieldJavadoc;
    }

    public void setNotAnOption(String notAnOption) {
        this.notAnOption = notAnOption;
    }
}
