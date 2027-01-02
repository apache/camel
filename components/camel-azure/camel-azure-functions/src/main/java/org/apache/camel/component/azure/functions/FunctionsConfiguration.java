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

import com.azure.core.credential.TokenCredential;
import com.azure.resourcemanager.appservice.AppServiceManager;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * Configuration for Azure Functions component.
 */
@UriParams
public class FunctionsConfiguration implements Cloneable {

    // URI Path parameters
    @UriPath(description = "The name of the function app. For invokeFunction, it can also be the full host name of the app, which"
                           + " must end with .azurewebsites.net, such as myapp-a1b2c3d4e5.westeurope-01.azurewebsites.net: use"
                           + " it for an app with a unique default host name.")
    @Metadata(required = true)
    private String functionApp;

    @UriPath(description = "The function within the function app. Required for the invokeFunction and getFunction operations.")
    private String functionName;

    // Security parameters
    @UriParam(label = "security", security = "secret",
              description = "The ID of the Azure subscription of the function app, used by the management operations. Required when the"
                            + " operation of the endpoint is a management operation (any operation other than invokeFunction),"
                            + " unless appServiceManager is set.")
    private String subscriptionId;

    @UriParam(label = "security",
              description = "The name of the resource group of the function app, used by the management operations: listFunctionApps"
                            + " lists the function apps of this resource group. Required when the operation of the endpoint is a"
                            + " management operation (any operation other than invokeFunction).")
    private String resourceGroup;

    @UriParam(label = "security", security = "secret",
              description = "The function key that invokeFunction sends in the x-functions-key HTTP header. Takes precedence over hostKey."
                            + " Not used by the management operations.")
    private String functionKey;

    @UriParam(label = "security", security = "secret",
              description = "The host key of the function app that invokeFunction sends in the x-functions-key HTTP header when"
                            + " functionKey is not set. Not used by the management operations.")
    private String hostKey;

    @UriParam(label = "security", security = "secret",
              description = "The client ID of the Microsoft Entra application (service principal) that the management operations"
                            + " authenticate with. Used only when clientId, clientSecret and tenantId are all set and credentialType"
                            + " is AZURE_IDENTITY or FUNCTION_KEY.")
    private String clientId;

    @UriParam(label = "security", security = "secret",
              description = "The client secret of the Microsoft Entra application (service principal) that the management operations"
                            + " authenticate with. Used only when clientId, clientSecret and tenantId are all set and credentialType"
                            + " is AZURE_IDENTITY or FUNCTION_KEY.")
    private String clientSecret;

    @UriParam(label = "security",
              description = "The Microsoft Entra tenant ID of the management operations: used with clientId and clientSecret, and as the"
                            + " tenant of the Azure profile of the management client.")
    private String tenantId;

    @UriParam(label = "security",
              description = "The TokenCredential that the management operations authenticate with when credentialType is"
                            + " TOKEN_CREDENTIAL.")
    @Metadata(autowired = true)
    private TokenCredential tokenCredential;

    @UriParam(label = "security",
              enums = "AZURE_IDENTITY,FUNCTION_KEY,TOKEN_CREDENTIAL",
              defaultValue = "AZURE_IDENTITY",
              description = "How the management operations authenticate to Azure. AZURE_IDENTITY and FUNCTION_KEY use the client"
                            + " secret credential when clientId, clientSecret and tenantId are all set, else DefaultAzureCredential;"
                            + " TOKEN_CREDENTIAL uses the tokenCredential option. Not used when appServiceManager is set, nor by"
                            + " invokeFunction, which sends the functionKey or hostKey when one is set.")
    private CredentialType credentialType = CredentialType.AZURE_IDENTITY;

    // Producer parameters
    @UriParam(label = "producer", defaultValue = "invokeFunction",
              description = "The operation to perform. invokeFunction calls an HTTP-triggered function; the other operations manage the"
                            + " function app through Azure Resource Manager and need subscriptionId and resourceGroup. The"
                            + " CamelAzureFunctionsOperation header overrides it.")
    private FunctionsOperations operation = FunctionsOperations.invokeFunction;

    @UriParam(label = "producer", defaultValue = "POST",
              description = "The HTTP method of the invokeFunction request, such as GET, POST, PUT or DELETE. GET and DELETE send no"
                            + " body.")
    private String httpMethod = "POST";

    @UriParam(label = "producer", defaultValue = "30000",
              description = "The timeout in milliseconds to connect to the function app for invokeFunction. Must be greater than 0.")
    private int connectionTimeout = 30000;

    @UriParam(label = "producer", defaultValue = "60000",
              description = "The timeout in milliseconds to wait for the response of the function for invokeFunction (the request timeout"
                            + " of the Java HTTP client): the exchange fails with an HttpTimeoutException when it elapses. Must be"
                            + " greater than 0.")
    private int readTimeout = 60000;

    @UriParam(label = "producer", defaultValue = "true",
              description = "Option to disable throwing the HttpOperationFailedException when the function answers"
                            + " invokeFunction with an HTTP status of 400 or above. This allows you to get all responses"
                            + " regardless of the HTTP status code, with the status in the CamelAzureFunctionsStatusCode header.")
    private boolean throwExceptionOnFailure = true;

    // Function app creation parameters
    @UriParam(label = "producer",
              description = "The Azure region of the function app that createFunctionApp creates, such as eastus or westeurope."
                            + " Required for createFunctionApp.")
    private String location;

    @UriParam(label = "producer",
              description = "The language runtime of the function app that createFunctionApp creates: java, node, python or dotnet"
                            + " (case-insensitive), set as the FUNCTIONS_WORKER_RUNTIME app setting. Another value or no value sets"
                            + " no FUNCTIONS_WORKER_RUNTIME.")
    private String runtime;

    @UriParam(label = "producer", defaultValue = "~4",
              description = "The runtime version of the function app that createFunctionApp creates, such as '~4'. Defaults to '~4'.")
    private String runtimeVersion = "~4";

    @UriParam(label = "producer", security = "secret",
              description = "The connection string of the storage account of the function app that createFunctionApp creates."
                            + " The account name is parsed from the connection string and used to look up the storage account via"
                            + " the Azure SDK; the connection string is then set as the AzureWebJobsStorage app setting."
                            + " Required for createFunctionApp.")
    private String storageAccountConnectionString;

    // Advanced parameters
    @UriParam(label = "advanced",
              description = "The AppServiceManager that the management operations use, instead of one that the component creates from"
                            + " the subscriptionId, tenantId and credential options.")
    @Metadata(autowired = true)
    private AppServiceManager appServiceManager;

    // Getters and setters

    public String getFunctionApp() {
        return functionApp;
    }

    /**
     * The name of the function app. For invokeFunction, it can also be the full host name of the app, which must end
     * with .azurewebsites.net, such as myapp-a1b2c3d4e5.westeurope-01.azurewebsites.net: use it for an app with a
     * unique default host name.
     */
    public void setFunctionApp(String functionApp) {
        this.functionApp = functionApp;
    }

    public String getFunctionName() {
        return functionName;
    }

    /**
     * The function within the function app. Required for the invokeFunction and getFunction operations.
     */
    public void setFunctionName(String functionName) {
        this.functionName = functionName;
    }

    public String getSubscriptionId() {
        return subscriptionId;
    }

    /**
     * The ID of the Azure subscription of the function app, used by the management operations. Required when the
     * operation of the endpoint is a management operation (any operation other than invokeFunction), unless
     * appServiceManager is set.
     */
    public void setSubscriptionId(String subscriptionId) {
        this.subscriptionId = subscriptionId;
    }

    public String getResourceGroup() {
        return resourceGroup;
    }

    /**
     * The name of the resource group of the function app, used by the management operations: listFunctionApps lists the
     * function apps of this resource group. Required when the operation of the endpoint is a management operation (any
     * operation other than invokeFunction).
     */
    public void setResourceGroup(String resourceGroup) {
        this.resourceGroup = resourceGroup;
    }

    public String getFunctionKey() {
        return functionKey;
    }

    /**
     * The function key that invokeFunction sends in the x-functions-key HTTP header. Takes precedence over hostKey. Not
     * used by the management operations.
     */
    public void setFunctionKey(String functionKey) {
        this.functionKey = functionKey;
    }

    public String getHostKey() {
        return hostKey;
    }

    /**
     * The host key of the function app that invokeFunction sends in the x-functions-key HTTP header when functionKey is
     * not set. Not used by the management operations.
     */
    public void setHostKey(String hostKey) {
        this.hostKey = hostKey;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the Microsoft Entra application (service principal) that the management operations authenticate
     * with. Used only when clientId, clientSecret and tenantId are all set and credentialType is AZURE_IDENTITY or
     * FUNCTION_KEY.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the Microsoft Entra application (service principal) that the management operations
     * authenticate with. Used only when clientId, clientSecret and tenantId are all set and credentialType is
     * AZURE_IDENTITY or FUNCTION_KEY.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getTenantId() {
        return tenantId;
    }

    /**
     * The Microsoft Entra tenant ID of the management operations: used with clientId and clientSecret, and as the
     * tenant of the Azure profile of the management client.
     */
    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public TokenCredential getTokenCredential() {
        return tokenCredential;
    }

    /**
     * The TokenCredential that the management operations authenticate with when credentialType is TOKEN_CREDENTIAL.
     */
    public void setTokenCredential(TokenCredential tokenCredential) {
        this.tokenCredential = tokenCredential;
    }

    public CredentialType getCredentialType() {
        return credentialType;
    }

    /**
     * How the management operations authenticate to Azure. AZURE_IDENTITY and FUNCTION_KEY use the client secret
     * credential when clientId, clientSecret and tenantId are all set, else DefaultAzureCredential; TOKEN_CREDENTIAL
     * uses the tokenCredential option. Not used when appServiceManager is set, nor by invokeFunction, which sends the
     * functionKey or hostKey when one is set.
     */
    public void setCredentialType(CredentialType credentialType) {
        this.credentialType = credentialType;
    }

    public FunctionsOperations getOperation() {
        return operation;
    }

    /**
     * The operation to perform. invokeFunction calls an HTTP-triggered function; the other operations manage the
     * function app through Azure Resource Manager and need subscriptionId and resourceGroup. The
     * CamelAzureFunctionsOperation header overrides it.
     */
    public void setOperation(FunctionsOperations operation) {
        this.operation = operation;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    /**
     * The HTTP method of the invokeFunction request, such as GET, POST, PUT or DELETE. GET and DELETE send no body.
     */
    public void setHttpMethod(String httpMethod) {
        this.httpMethod = httpMethod;
    }

    public int getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The timeout in milliseconds to connect to the function app for invokeFunction. Must be greater than 0.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * The timeout in milliseconds to wait for the response of the function for invokeFunction (the request timeout of
     * the Java HTTP client): the exchange fails with an HttpTimeoutException when it elapses. Must be greater than 0.
     */
    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public boolean isThrowExceptionOnFailure() {
        return throwExceptionOnFailure;
    }

    /**
     * Option to disable throwing the HttpOperationFailedException when the function answers invokeFunction with an HTTP
     * status of 400 or above. This allows you to get all responses regardless of the HTTP status code, with the status
     * in the CamelAzureFunctionsStatusCode header.
     */
    public void setThrowExceptionOnFailure(boolean throwExceptionOnFailure) {
        this.throwExceptionOnFailure = throwExceptionOnFailure;
    }

    public String getLocation() {
        return location;
    }

    /**
     * The Azure region of the function app that createFunctionApp creates, such as eastus or westeurope. Required for
     * createFunctionApp.
     */
    public void setLocation(String location) {
        this.location = location;
    }

    public String getRuntime() {
        return runtime;
    }

    /**
     * The language runtime of the function app that createFunctionApp creates: java, node, python or dotnet
     * (case-insensitive), set as the FUNCTIONS_WORKER_RUNTIME app setting. Another value or no value sets no
     * FUNCTIONS_WORKER_RUNTIME.
     */
    public void setRuntime(String runtime) {
        this.runtime = runtime;
    }

    public String getRuntimeVersion() {
        return runtimeVersion;
    }

    /**
     * The runtime version of the function app that createFunctionApp creates, such as '~4'. Defaults to '~4'.
     */
    public void setRuntimeVersion(String runtimeVersion) {
        this.runtimeVersion = runtimeVersion;
    }

    public String getStorageAccountConnectionString() {
        return storageAccountConnectionString;
    }

    /**
     * The connection string of the storage account of the function app that createFunctionApp creates. The account name
     * is parsed from the connection string and used to look up the storage account via the Azure SDK; the connection
     * string is then set as the AzureWebJobsStorage app setting. Required for createFunctionApp.
     */
    public void setStorageAccountConnectionString(String storageAccountConnectionString) {
        this.storageAccountConnectionString = storageAccountConnectionString;
    }

    public AppServiceManager getAppServiceManager() {
        return appServiceManager;
    }

    /**
     * The AppServiceManager that the management operations use, instead of one that the component creates from the
     * subscriptionId, tenantId and credential options.
     */
    public void setAppServiceManager(AppServiceManager appServiceManager) {
        this.appServiceManager = appServiceManager;
    }

    /**
     * Creates a copy of this configuration.
     */
    public FunctionsConfiguration copy() {
        try {
            return (FunctionsConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
