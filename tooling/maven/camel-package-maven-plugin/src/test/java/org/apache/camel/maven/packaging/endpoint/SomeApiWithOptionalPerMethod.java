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

import org.apache.camel.spi.ApiMethod;
import org.apache.camel.spi.ApiParam;
import org.apache.camel.spi.ApiParams;
import org.apache.camel.spi.UriParam;

/**
 * A parameter that is optional for one method and required for another, as the API component plugin generates it (such
 * as the mimeType of google-drive files: optional for download, required for export).
 */
@ApiParams(apiName = "files",
           apiMethods = {
                   @ApiMethod(methodName = "download"), @ApiMethod(methodName = "export"),
                   @ApiMethod(methodName = "list", signatures = { "java.util.List<String> list()" }) })
public class SomeApiWithOptionalPerMethod {

    @UriParam(description = "The MIME type")
    @ApiParam(apiMethods = {
            @ApiMethod(methodName = "download", description = "The MIME type to download as", optional = true),
            @ApiMethod(methodName = "export", description = "The MIME type to export to") })
    private String mimeType;
}
