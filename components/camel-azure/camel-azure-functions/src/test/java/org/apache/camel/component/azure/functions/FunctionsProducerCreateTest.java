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

import com.azure.resourcemanager.appservice.AppServiceManager;
import com.azure.resourcemanager.appservice.models.FunctionApp;
import com.azure.resourcemanager.appservice.models.FunctionApps;
import com.azure.resourcemanager.storage.StorageManager;
import com.azure.resourcemanager.storage.models.StorageAccount;
import com.azure.resourcemanager.storage.models.StorageAccounts;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.component.azure.functions.client.FunctionsClientFactory;
import org.apache.camel.component.azure.functions.client.FunctionsInvocationClient;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the {@code createFunctionApp} operation of {@link FunctionsProducer}: runtime version defaults and
 * overrides, storage account lookup from the connection string, and endpoint validation when {@code appServiceManager}
 * is set without {@code subscriptionId}.
 */
class FunctionsProducerCreateTest {

    private static final String RESOURCE_GROUP = "myResourceGroup";
    private static final String FUNCTION_APP_NAME = "myapp";
    private static final String LOCATION = "eastus";
    private static final String STORAGE_CONNECTION_STRING
            = "DefaultEndpointsProtocol=https;AccountName=myaccount;AccountKey=abc123;EndpointSuffix=core.windows.net";

    private CamelContext camelContext;
    private AppServiceManager appServiceManager;
    private StorageAccount storageAccount;
    private StorageAccounts storageAccounts;

    // Mocks for the fluent builder chain.  FunctionApp.DefinitionStages.WithCreate extends
    // WebAppBase.DefinitionStages.WithCreate<FunctionApp>, so a single mock covers both and
    // .create() can be stubbed on it directly.
    private FunctionApps functionApps;
    private FunctionApp.DefinitionStages.Blank blank;
    private FunctionApp.DefinitionStages.NewAppServicePlanWithGroup withGroup;
    private FunctionApp.DefinitionStages.WithCreate withCreate;
    private FunctionApp createdApp;

    @BeforeEach
    void setUp() throws Exception {
        camelContext = new DefaultCamelContext();

        appServiceManager = mock(AppServiceManager.class);

        // Set appServiceManager on the component configuration BEFORE starting the context
        // so that FunctionsComponent.validateConfiguration skips the subscriptionId check.
        FunctionsComponent component = new FunctionsComponent(camelContext);
        component.getConfiguration().setAppServiceManager(appServiceManager);
        camelContext.addComponent("azure-functions", component);

        camelContext.start();

        functionApps = mock(FunctionApps.class);
        blank = mock(FunctionApp.DefinitionStages.Blank.class);
        withGroup = mock(FunctionApp.DefinitionStages.NewAppServicePlanWithGroup.class);
        withCreate = mock(FunctionApp.DefinitionStages.WithCreate.class);
        storageAccount = mock(StorageAccount.class);
        createdApp = mock(FunctionApp.class);

        // Storage manager chain: appServiceManager.storageManager().storageAccounts().getByResourceGroup(rg, name)
        StorageManager storageManager = mock(StorageManager.class);
        storageAccounts = mock(StorageAccounts.class);
        when(appServiceManager.storageManager()).thenReturn(storageManager);
        when(storageManager.storageAccounts()).thenReturn(storageAccounts);
        when(storageAccounts.getByResourceGroup(eq(RESOURCE_GROUP), eq("myaccount"))).thenReturn(storageAccount);

        // Function apps fluent builder chain:
        //   define(name) → Blank
        //   .withRegion(location) → NewAppServicePlanWithGroup
        //   .withExistingResourceGroup(rg) → WithCreate
        //   .withNewConsumptionPlan() → WithCreate
        //   .withRuntimeVersion(version) → WithCreate
        //   .withExistingStorageAccount(account) → WithCreate (which IS-A WebAppBase...WithCreate)
        //   .create() → FunctionApp
        when(appServiceManager.functionApps()).thenReturn(functionApps);
        when(functionApps.define(eq(FUNCTION_APP_NAME))).thenReturn(blank);
        when(blank.withRegion(eq(LOCATION))).thenReturn(withGroup);
        when(withGroup.withExistingResourceGroup(eq(RESOURCE_GROUP))).thenReturn(withCreate);
        when(withCreate.withNewConsumptionPlan()).thenReturn(withCreate);
        when(withCreate.withRuntimeVersion(anyString())).thenReturn(withCreate);
        when(withCreate.withExistingStorageAccount(eq(storageAccount))).thenReturn(withCreate);
        when(withCreate.withAppSetting(eq("AzureWebJobsStorage"), eq(STORAGE_CONNECTION_STRING))).thenReturn(withCreate);
        when(withCreate.withAppSetting(eq("FUNCTIONS_WORKER_RUNTIME"), anyString())).thenReturn(withCreate);
        when(withCreate.create()).thenReturn(createdApp);

        // Minimal stubs so functionAppToMap does not NPE
        when(createdApp.name()).thenReturn(FUNCTION_APP_NAME);
        when(createdApp.id()).thenReturn("/subscriptions/sub/resourceGroups/rg/providers/Microsoft.Web/sites/myapp");
        when(createdApp.defaultHostname()).thenReturn(FUNCTION_APP_NAME + ".azurewebsites.net");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (camelContext != null) {
            camelContext.stop();
        }
    }

    // -------------------------------------------------------------------------
    // Test 1: default runtimeVersion is '~4'
    // -------------------------------------------------------------------------

    @Test
    void createFunctionAppUsesDefaultRuntimeVersion() throws Exception {
        FunctionsProducer producer = createProducer(null);

        Exchange exchange = new DefaultExchange(camelContext);
        producer.process(exchange);

        verify(withCreate).withRuntimeVersion("~4");
    }

    // -------------------------------------------------------------------------
    // Test 2: runtimeVersion set to '~3' via endpoint URI option
    // -------------------------------------------------------------------------

    @Test
    void createFunctionAppUsesRuntimeVersionFromOption() throws Exception {
        FunctionsProducer producer = createProducer("~3");

        Exchange exchange = new DefaultExchange(camelContext);
        producer.process(exchange);

        verify(withCreate).withRuntimeVersion("~3");
    }

    // -------------------------------------------------------------------------
    // Test 3: runtimeVersion set to '~3' via header
    // -------------------------------------------------------------------------

    @Test
    void createFunctionAppUsesRuntimeVersionFromHeader() throws Exception {
        FunctionsProducer producer = createProducer(null);

        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getIn().setHeader(FunctionsConstants.RUNTIME_VERSION, "~3");
        producer.process(exchange);

        verify(withCreate).withRuntimeVersion("~3");
    }

    // -------------------------------------------------------------------------
    // Test 4: storage account looked up from the parsed connection string
    // -------------------------------------------------------------------------

    @Test
    void createFunctionAppLooksUpStorageAccountFromConnectionString() throws Exception {
        FunctionsProducer producer = createProducer(null);

        Exchange exchange = new DefaultExchange(camelContext);
        producer.process(exchange);

        // Verify the storage account was looked up with the name parsed from the connection string
        verify(storageAccounts).getByResourceGroup(RESOURCE_GROUP, "myaccount");
        // Verify the looked-up account was passed to the builder
        verify(withCreate).withExistingStorageAccount(storageAccount);
        // Verify the original connection string is still set as AzureWebJobsStorage
        verify(withCreate).withAppSetting("AzureWebJobsStorage", STORAGE_CONNECTION_STRING);
    }

    // -------------------------------------------------------------------------
    // Tests for parseAccountNameFromConnectionString (static helper)
    // -------------------------------------------------------------------------

    @Test
    void parseAccountNameIsCaseInsensitive() {
        // Azure connection strings can use lowercase 'accountname=' key
        String cs = "DefaultEndpointsProtocol=https;accountname=myaccount;AccountKey=abc123;EndpointSuffix=core.windows.net";
        assertEquals("myaccount", FunctionsProducer.parseAccountNameFromConnectionString(cs));
    }

    @Test
    void parseAccountNameThrowsForSasConnectionStringAndDoesNotLeakIt() {
        // A SAS connection string has no AccountName segment; the error must not contain the string
        String sasCs = "BlobEndpoint=https://myaccount.blob.core.windows.net;"
                       + "SharedAccessSignature=sv=2021-06-08&ss=b&srt=sco&sp=rwdlacupiytfx&se=2099-01-01T00:00:00Z"
                       + "&st=2024-01-01T00:00:00Z&spr=https&sig=SECRETTOKEN";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> FunctionsProducer.parseAccountNameFromConnectionString(sasCs));
        // The error message must not expose the connection string (which may contain a SAS token / account key)
        assertNotNull(ex.getMessage());
        assertFalse(ex.getMessage().contains(sasCs),
                "Error message must not contain the connection string");
    }

    // -------------------------------------------------------------------------
    // Test 5: appServiceManager without subscriptionId — no exception
    // -------------------------------------------------------------------------

    @Test
    void endpointCreationWithAppServiceManagerWithoutSubscriptionIdDoesNotThrow() {
        assertDoesNotThrow(() -> {
            // The component already has appServiceManager set (see setUp).
            // Creating an endpoint for a management operation without subscriptionId must succeed.
            FunctionsEndpoint endpoint = camelContext.getEndpoint(
                    "azure-functions:" + FUNCTION_APP_NAME
                                                                  + "?operation=createFunctionApp"
                                                                  + "&resourceGroup=" + RESOURCE_GROUP,
                    FunctionsEndpoint.class);
            assertNotNull(endpoint);
        });
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Creates and starts a {@link FunctionsProducer} wired to the mock {@link AppServiceManager}. The runtimeVersion is
     * set only when the parameter is non-null; otherwise the default ('~4') applies.
     */
    private FunctionsProducer createProducer(String runtimeVersion) throws Exception {
        // Build the configuration directly to avoid URI-encoding issues with the connection string
        // (the string contains '=', ';' and other chars that would corrupt a query string).
        FunctionsConfiguration config = new FunctionsConfiguration();
        config.setFunctionApp(FUNCTION_APP_NAME);
        config.setOperation(FunctionsOperations.createFunctionApp);
        config.setResourceGroup(RESOURCE_GROUP);
        config.setLocation(LOCATION);
        config.setStorageAccountConnectionString(STORAGE_CONNECTION_STRING);
        config.setAppServiceManager(appServiceManager);
        if (runtimeVersion != null) {
            config.setRuntimeVersion(runtimeVersion);
        }

        FunctionsEndpoint endpoint = new FunctionsEndpoint(
                "azure-functions:" + FUNCTION_APP_NAME, camelContext.getComponent("azure-functions"), config);

        // Replace the client factory so doStart does not connect to Azure
        endpoint.setClientFactory(new FunctionsClientFactory() {
            @Override
            public AppServiceManager createAppServiceManager(FunctionsConfiguration configuration) {
                return appServiceManager;
            }

            @Override
            public FunctionsInvocationClient createInvocationClient(
                    FunctionsConfiguration configuration) {
                return new FunctionsInvocationClient(
                        null, null, 30000, 60000);
            }
        });

        FunctionsProducer producer = (FunctionsProducer) endpoint.createProducer();
        producer.init();
        producer.start();

        return producer;
    }
}
