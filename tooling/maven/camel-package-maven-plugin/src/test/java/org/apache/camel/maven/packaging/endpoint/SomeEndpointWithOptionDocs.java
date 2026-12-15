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

import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;

/**
 * Endpoint options that take their description from the annotation, from Javadoc, or that have both (CAMEL-28308).
 */
@UriEndpoint(scheme = "some", syntax = "some:javadocPath", title = "some")
public class SomeEndpointWithOptionDocs {

    /**
     * A path option described in the Javadoc of the field.
     */
    @UriPath
    private String javadocPath;
    @UriParam
    private String javadocSetter;
    @UriParam(description = "Short text.")
    private String differentText;
    @UriParam(description = "The same text in both.")
    private String sameText;
    @UriParam(description = "Only in the annotation.")
    private String annotationOnly;
    /**
     * Described in the annotation.
     */
    @UriParam(description = "Described in the annotation.")
    private String fieldJavadoc;

    /**
     * An option described in the Javadoc of the setter.
     */
    public void setJavadocSetter(String javadocSetter) {
        this.javadocSetter = javadocSetter;
    }

    /**
     * A longer and more complete text than the annotation has.
     */
    public void setDifferentText(String differentText) {
        this.differentText = differentText;
    }

    /**
     * The same text in both
     */
    public void setSameText(String sameText) {
        this.sameText = sameText;
    }

    public void setAnnotationOnly(String annotationOnly) {
        this.annotationOnly = annotationOnly;
    }
}
