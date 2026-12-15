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

/**
 * Component options, which the generator reads from the setters, with the description in Javadoc only (CAMEL-28308).
 */
public class SomeComponentWithOptionDocs {

    @Metadata
    private String javadocOnly;
    @Metadata(description = "In the annotation.")
    private String annotated;

    /**
     * A component option described in the Javadoc of the setter.
     */
    public void setJavadocOnly(String javadocOnly) {
        this.javadocOnly = javadocOnly;
    }

    public void setAnnotated(String annotated) {
        this.annotated = annotated;
    }
}
