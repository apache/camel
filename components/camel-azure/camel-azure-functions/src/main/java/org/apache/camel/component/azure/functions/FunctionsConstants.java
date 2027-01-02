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
package org.apache.camel.component.azure.functions;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants for Azure Functions component headers.
 */
public final class FunctionsConstants {

    private static final String HEADER_PREFIX = "CamelAzureFunctions";

    private FunctionsConstants() {
    }

    // Operation override header
    /**
     * The operation to perform. Overrides the operation in the endpoint.
     */
    @Metadata(label = "producer",
              description = "The operation to perform. Overrides the operation in the endpoint.",
              javaType = "org.apache.camel.component.azure.functions.FunctionsOperations")
    public static final String OPERATION = HEADER_PREFIX + "Operation";

    // Common headers
    /**
     * The name of the function app, or for invokeFunction also its full host name that ends with .azurewebsites.net.
     * Overrides the function app of the endpoint.
     */
    @Metadata(label = "producer",
              description = "The name of the function app, or for invokeFunction also its full host name that ends with"
                            + " .azurewebsites.net. Overrides the function app of the endpoint.",
              javaType = "String")
    public static final String FUNCTION_APP = HEADER_PREFIX + "FunctionApp";

    /**
     * The function within the function app. Overrides the function name of the endpoint.
     */
    @Metadata(label = "producer",
              description = "The function within the function app. Overrides the function name of the endpoint.",
              javaType = "String")
    public static final String FUNCTION_NAME = HEADER_PREFIX + "FunctionName";

    /**
     * The name of the resource group of the function app. Overrides the resourceGroup option.
     */
    @Metadata(label = "producer",
              description = "The name of the resource group of the function app. Overrides the resourceGroup option.",
              javaType = "String")
    public static final String RESOURCE_GROUP = HEADER_PREFIX + "ResourceGroup";

    // HTTP invocation headers
    /**
     * The HTTP method of the invokeFunction request. Overrides the httpMethod option.
     */
    @Metadata(label = "producer",
              description = "The HTTP method of the invokeFunction request. Overrides the httpMethod option.",
              javaType = "String")
    public static final String HTTP_METHOD = HEADER_PREFIX + "HttpMethod";

    /**
     * The HTTP headers to send with the invokeFunction request, as a Map of header names to values.
     */
    @Metadata(label = "producer",
              description = "The HTTP headers to send with the invokeFunction request, as a Map of header names to values.",
              javaType = "Map<String, String>")
    public static final String HTTP_HEADERS = HEADER_PREFIX + "HttpHeaders";

    /**
     * The content type of the body that invokeFunction sends. Used when the request has a body and the
     * CamelAzureFunctionsHttpHeaders map sets no Content-Type; when neither sets one, application/json is sent.
     */
    @Metadata(label = "producer",
              description = "The content type of the body that invokeFunction sends. Used when the request has a body and the"
                            + " CamelAzureFunctionsHttpHeaders map sets no Content-Type; when neither sets one,"
                            + " application/json is sent.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;

    // Response headers
    /**
     * The HTTP status code of the response of invokeFunction.
     */
    @Metadata(label = "producer",
              description = "The HTTP status code of the response of invokeFunction.",
              javaType = "Integer")
    public static final String STATUS_CODE = HEADER_PREFIX + "StatusCode";

    /**
     * The HTTP headers of the response of invokeFunction.
     */
    @Metadata(label = "producer",
              description = "The HTTP headers of the response of invokeFunction.",
              javaType = "Map<String, List<String>>")
    public static final String RESPONSE_HEADERS = HEADER_PREFIX + "ResponseHeaders";

    // Function app details
    /**
     * The state of the function app, such as Running or Stopped. Set by getFunctionApp, startFunctionApp,
     * stopFunctionApp and restartFunctionApp.
     */
    @Metadata(label = "producer",
              description = "The state of the function app, such as Running or Stopped. Set by getFunctionApp, startFunctionApp,"
                            + " stopFunctionApp and restartFunctionApp.",
              javaType = "String")
    public static final String FUNCTION_APP_STATE = HEADER_PREFIX + "FunctionAppState";

    /**
     * The Azure resource ID of the function app. Set by getFunctionApp and createFunctionApp.
     */
    @Metadata(label = "producer",
              description = "The Azure resource ID of the function app. Set by getFunctionApp and createFunctionApp.",
              javaType = "String")
    public static final String RESOURCE_ID = HEADER_PREFIX + "ResourceId";

    /**
     * The default host name of the function app. Set by getFunctionApp and createFunctionApp.
     */
    @Metadata(label = "producer",
              description = "The default host name of the function app. Set by getFunctionApp and createFunctionApp.",
              javaType = "String")
    public static final String DEFAULT_HOSTNAME = HEADER_PREFIX + "DefaultHostname";

    // Configuration headers
    /**
     * The app settings that updateFunctionAppConfiguration adds or changes, as a Map of names to values. Required for
     * updateFunctionAppConfiguration.
     */
    @Metadata(label = "producer",
              description = "The app settings that updateFunctionAppConfiguration adds or changes, as a Map of names to values."
                            + " Required for updateFunctionAppConfiguration.",
              javaType = "Map<String, String>")
    public static final String APP_SETTINGS = HEADER_PREFIX + "AppSettings";

    // Tag operation headers
    /**
     * The tags that tagResource adds to the function app or changes, as a Map of names to values. Required for
     * tagResource.
     */
    @Metadata(label = "producer",
              description = "The tags that tagResource adds to the function app or changes, as a Map of names to values."
                            + " Required for tagResource.",
              javaType = "Map<String, String>")
    public static final String RESOURCE_TAGS = HEADER_PREFIX + "ResourceTags";

    /**
     * The names of the tags that untagResource removes from the function app. Required for untagResource.
     */
    @Metadata(label = "producer",
              description = "The names of the tags that untagResource removes from the function app. Required for untagResource.",
              javaType = "List<String>")
    public static final String TAG_KEYS = HEADER_PREFIX + "TagKeys";

    // Function creation headers
    /**
     * The Azure region of the function app that createFunctionApp creates. Overrides the location option.
     */
    @Metadata(label = "producer",
              description = "The Azure region of the function app that createFunctionApp creates. Overrides the location option.",
              javaType = "String")
    public static final String LOCATION = HEADER_PREFIX + "Location";

    /**
     * The language runtime of the function app that createFunctionApp creates. Overrides the runtime option.
     */
    @Metadata(label = "producer",
              description = "The language runtime of the function app that createFunctionApp creates. Overrides the runtime option.",
              javaType = "String")
    public static final String RUNTIME = HEADER_PREFIX + "Runtime";

    /**
     * The runtime version of the function app that createFunctionApp creates. Overrides the runtimeVersion option.
     */
    @Metadata(label = "producer",
              description = "The runtime version of the function app that createFunctionApp creates. Overrides the runtimeVersion option.",
              javaType = "String")
    public static final String RUNTIME_VERSION = HEADER_PREFIX + "RuntimeVersion";

    /**
     * The connection string of the storage account of the function app that createFunctionApp creates. Overrides the
     * storageAccountConnectionString option.
     */
    @Metadata(label = "producer",
              description = "The connection string of the storage account of the function app that createFunctionApp creates."
                            + " Overrides the storageAccountConnectionString option.",
              javaType = "String")
    public static final String STORAGE_CONNECTION_STRING = HEADER_PREFIX + "StorageConnectionString";
}
