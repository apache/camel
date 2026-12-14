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
import jakarta.xml.bind.annotation.XmlTransient;

import org.apache.camel.model.OptionalIdentifiedDefinition;
import org.apache.camel.spi.Metadata;

/**
 * To use OpenApi as contract-first with Camel Rest DSL.
 */
@Metadata(label = "rest",
          description = "Configures a contract-first REST service using an OpenAPI specification, where Camel auto-generates routes for each operation")
@XmlRootElement(name = "openApi")
@XmlAccessorType(XmlAccessType.FIELD)
public class OpenApiDefinition extends OptionalIdentifiedDefinition<OpenApiDefinition> {

    @XmlTransient
    private RestDefinition rest;

    @XmlAttribute(required = true)
    @Metadata(description = "Path to the OpenAPI specification file.", required = true)
    private String specification;
    @XmlAttribute
    @Metadata(description = "Context path for exposing the OpenAPI specification file as a REST endpoint, allowing clients to obtain the specification from the running application.")
    private String apiContextPath;
    @XmlAttribute
    @Metadata(description = "The route id.")
    private String routeId;
    @XmlAttribute
    @Metadata(description = "Whether to disable all the REST services from the OpenAPI contract from the route during build time. Once an REST service has been disabled then it cannot be enabled later at runtime.",
              label = "advanced", javaType = "java.lang.Boolean")
    private String disabled;
    @XmlAttribute
    @Metadata(description = "Whether to fail, ignore or return a mock response for OpenAPI operations that are not mapped to a corresponding route.",
              enums = "fail,ignore,mock", defaultValue = "fail")
    private String missingOperation;
    @XmlAttribute
    @Metadata(description = "Who answers requests that match no operation in the OpenAPI specification: the HTTP layer (platform) or Camel via the unmatched request handler (camel).",
              enums = "platform,camel", defaultValue = "platform")
    private String unmatchedRequestHandling;
    @XmlAttribute
    @Metadata(description = "Used for inclusive filtering of mock data from directories. The pattern is using Ant-path style pattern. Multiple patterns can be specified separated by comma.",
              label = "advanced", defaultValue = "classpath:camel-mock/**")
    private String mockIncludePattern;
    @XmlAttribute
    @Metadata(description = "Which external references ($ref) the OpenAPI specification may use: all allows any reference, local allows references to the classpath and the file system only, and none allows only references inside the document. A reference the option does not allow fails the start.",
              label = "security", enums = "all,local,none", defaultValue = "all")
    private String externalReferences;

    public void setRest(RestDefinition rest) {
        this.rest = rest;
    }

    @Override
    public String getShortName() {
        return "openApi";
    }

    @Override
    public String getLabel() {
        return "openApi";
    }

    public String getSpecification() {
        return specification;
    }

    public void setSpecification(String specification) {
        this.specification = specification;
    }

    public String getApiContextPath() {
        return apiContextPath;
    }

    public void setApiContextPath(String apiContextPath) {
        this.apiContextPath = apiContextPath;
    }

    public String getDisabled() {
        return disabled;
    }

    public void setDisabled(String disabled) {
        this.disabled = disabled;
    }

    public String getMissingOperation() {
        return missingOperation;
    }

    public void setMissingOperation(String missingOperation) {
        this.missingOperation = missingOperation;
    }

    public String getUnmatchedRequestHandling() {
        return unmatchedRequestHandling;
    }

    public void setUnmatchedRequestHandling(String unmatchedRequestHandling) {
        this.unmatchedRequestHandling = unmatchedRequestHandling;
    }

    public String getMockIncludePattern() {
        return mockIncludePattern;
    }

    public void setMockIncludePattern(String mockIncludePattern) {
        this.mockIncludePattern = mockIncludePattern;
    }

    public String getExternalReferences() {
        return externalReferences;
    }

    public void setExternalReferences(String externalReferences) {
        this.externalReferences = externalReferences;
    }

    public String getRouteId() {
        return routeId;
    }

    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    // Fluent API
    // -------------------------------------------------------------------------

    /**
     * Path to the OpenAPI specification file.
     */
    public OpenApiDefinition specification(String specification) {
        this.specification = specification;
        return this;
    }

    /**
     * Context path for exposing the OpenAPI specification file as a REST endpoint, allowing clients to obtain the
     * specification from the running application.
     */
    public OpenApiDefinition apiContextPath(String apiContextPath) {
        this.apiContextPath = apiContextPath;
        return this;
    }

    /**
     * Whether to disable all the REST services from the OpenAPI contract from the route during build time. Once an REST
     * service has been disabled then it cannot be enabled later at runtime.
     */
    public OpenApiDefinition disabled(String disabled) {
        this.disabled = disabled;
        return this;
    }

    /**
     * Whether to disable all the REST services from the OpenAPI contract from the route during build time. Once an REST
     * service has been disabled then it cannot be enabled later at runtime.
     */
    public OpenApiDefinition disabled(boolean disabled) {
        this.disabled = disabled ? "true" : "false";
        return this;
    }

    /**
     * Whether to disable all the REST services from the OpenAPI contract from the route during build time. Once an REST
     * service has been disabled then it cannot be enabled later at runtime.
     */
    public OpenApiDefinition disabled() {
        return disabled(true);
    }

    /**
     * Whether to fail, ignore or return a mock response for OpenAPI operations that are not mapped to a corresponding
     * route.
     */
    public OpenApiDefinition missingOperation(String missingOperation) {
        this.missingOperation = missingOperation;
        return this;
    }

    /**
     * Who answers requests that match no operation in the OpenAPI specification: the HTTP layer (platform) or Camel via
     * the unmatched request handler (camel).
     */
    public OpenApiDefinition unmatchedRequestHandling(String unmatchedRequestHandling) {
        this.unmatchedRequestHandling = unmatchedRequestHandling;
        return this;
    }

    /**
     * Which external references ($ref) the OpenAPI specification may use: all allows any reference, local allows
     * references to the classpath and the file system only, and none allows only references inside the document. A
     * reference the option does not allow fails the start.
     */
    public OpenApiDefinition externalReferences(String externalReferences) {
        this.externalReferences = externalReferences;
        return this;
    }

    /**
     * Used for inclusive filtering of mock data from directories. The pattern is using Ant-path style pattern. Multiple
     * patterns can be specified separated by comma.
     */
    public OpenApiDefinition mockIncludePattern(String mockIncludePattern) {
        this.mockIncludePattern = mockIncludePattern;
        return this;
    }

    /**
     * The route id.
     */
    public OpenApiDefinition routeId(String routeId) {
        this.routeId = routeId;
        return this;
    }

    public RestDefinition end() {
        return rest;
    }

}
