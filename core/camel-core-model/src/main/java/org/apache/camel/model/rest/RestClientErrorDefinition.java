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
package org.apache.camel.model.rest;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlValue;

import org.apache.camel.spi.Metadata;

/**
 * The answer to the requests that Rest DSL refuses with a HTTP status code
 */
@Metadata(label = "rest",
          description = "Defines the answer to the requests that Rest DSL refuses itself with a HTTP status code, as a Simple template")
@XmlRootElement(name = "clientError")
@XmlAccessorType(XmlAccessType.FIELD)
public class RestClientErrorDefinition {

    @XmlAttribute(required = true)
    @Metadata(description = "The HTTP status code (400 to 499) that this is the answer for, or default for every status code without an answer of its own.",
              required = true)
    private String status;
    @XmlValue
    @Metadata(description = "The body of the answer, as a Simple template."
                            + " Use resource: to load the template from a file, such as resource:classpath:errors/400.json.",
              required = true)
    private String body;

    public RestClientErrorDefinition() {
    }

    public RestClientErrorDefinition(String status, String body) {
        this.status = status;
        this.body = body;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }
}
