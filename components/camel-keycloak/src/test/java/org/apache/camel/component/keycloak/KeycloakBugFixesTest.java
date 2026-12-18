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
package org.apache.camel.component.keycloak;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.core.Response;

import org.apache.camel.BindToRegistry;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RealmsResource;
import org.keycloak.admin.client.resource.RoleMappingResource;
import org.keycloak.admin.client.resource.RoleResource;
import org.keycloak.admin.client.resource.RoleScopeResource;
import org.keycloak.admin.client.resource.RolesResource;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for bug fixes in CAMEL-27954
 */
public class KeycloakBugFixesTest extends CamelTestSupport {

    @BindToRegistry("keycloakClient")
    private Keycloak keycloakClient = mock(Keycloak.class);

    private RealmsResource realmsResource = mock(RealmsResource.class);
    private RealmResource realmResource = mock(RealmResource.class);
    private UsersResource usersResource = mock(UsersResource.class);
    private UserResource userResource = mock(UserResource.class);
    private RolesResource rolesResource = mock(RolesResource.class);
    private RoleMappingResource roleMappingResource = mock(RoleMappingResource.class);
    private RoleScopeResource roleScopeResource = mock(RoleScopeResource.class);
    private Response response = mock(Response.class);

    @BeforeEach
    void setupMocks() {
        when(keycloakClient.realms()).thenReturn(realmsResource);
        when(keycloakClient.realm(anyString())).thenReturn(realmResource);
        when(realmsResource.realm(anyString())).thenReturn(realmResource);
        when(realmResource.users()).thenReturn(usersResource);
        when(realmResource.roles()).thenReturn(rolesResource);
        when(usersResource.get(anyString())).thenReturn(userResource);
        when(userResource.roles()).thenReturn(roleMappingResource);
        when(roleMappingResource.realmLevel()).thenReturn(roleScopeResource);
        when(response.getStatus()).thenReturn(204);
    }

    @Override
    protected RouteBuilder createRouteBuilder() throws Exception {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("direct:executeActionsEmailWithClientIdAndRedirectUri")
                        .to("keycloak:test?keycloakClient=#keycloakClient&operation=executeActionsEmail")
                        .to("mock:result");

                from("direct:executeActionsEmailWithLifespanOnly")
                        .to("keycloak:test?keycloakClient=#keycloakClient&operation=executeActionsEmail")
                        .to("mock:result");

                from("direct:bulkDeleteUsersWithUsernames")
                        .to("keycloak:test?keycloakClient=#keycloakClient&operation=bulkDeleteUsers")
                        .to("mock:result");

                from("direct:bulkAssignRoleToUsersWithUsernames")
                        .to("keycloak:test?keycloakClient=#keycloakClient&operation=bulkAssignRoleToUsers")
                        .to("mock:result");
            }
        };
    }

    @Test
    @SuppressWarnings("unchecked")
    void testExecuteActionsEmailWithCorrectParameterOrder() throws Exception {
        // Test that executeActionsEmail sends clientId, redirectUri, lifespan, actions in the correct order
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        when(usersResource.get("user123")).thenReturn(userResource);

        template.sendBodyAndHeaders("direct:executeActionsEmailWithClientIdAndRedirectUri", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.USER_ID, "user123",
                KeycloakConstants.CLIENT_ID, "my-client",
                KeycloakConstants.REDIRECT_URI, "https://example.com/callback",
                KeycloakConstants.LIFESPAN, 3600,
                KeycloakConstants.ACTIONS, Arrays.asList("UPDATE_PASSWORD", "VERIFY_EMAIL")));

        mock.assertIsSatisfied();

        // Verify the correct overload was called with correct parameter order
        ArgumentCaptor<String> clientIdCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> redirectUriCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Integer> lifespanCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<List<String>> actionsCaptor = ArgumentCaptor.forClass(List.class);

        verify(userResource).executeActionsEmail(
                clientIdCaptor.capture(),
                redirectUriCaptor.capture(),
                lifespanCaptor.capture(),
                actionsCaptor.capture());

        assertEquals("my-client", clientIdCaptor.getValue());
        assertEquals("https://example.com/callback", redirectUriCaptor.getValue());
        assertEquals(3600, lifespanCaptor.getValue());
        assertEquals(Arrays.asList("UPDATE_PASSWORD", "VERIFY_EMAIL"), actionsCaptor.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testExecuteActionsEmailWithLifespanOnly() throws Exception {
        // Test that executeActionsEmail with only lifespan (no redirect URI) uses the correct overload
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        when(usersResource.get("user123")).thenReturn(userResource);

        template.sendBodyAndHeaders("direct:executeActionsEmailWithLifespanOnly", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.USER_ID, "user123",
                KeycloakConstants.LIFESPAN, 7200,
                KeycloakConstants.ACTIONS, Arrays.asList("UPDATE_PASSWORD")));

        mock.assertIsSatisfied();

        // Verify the (List actions, Integer lifespan) overload was called
        ArgumentCaptor<List<String>> actionsCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Integer> lifespanCaptor = ArgumentCaptor.forClass(Integer.class);

        verify(userResource).executeActionsEmail(actionsCaptor.capture(), lifespanCaptor.capture());

        assertEquals(Arrays.asList("UPDATE_PASSWORD"), actionsCaptor.getValue());
        assertEquals(7200, lifespanCaptor.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testBulkDeleteUsersTracksNotFoundUsernames() throws Exception {
        // Test that bulkDeleteUsers tracks usernames without a match and reports them as not_found
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        UserRepresentation user1 = new UserRepresentation();
        user1.setId("user-id-1");
        user1.setUsername("existingUser");

        // existingUser exists, nonExistentUser does not
        when(usersResource.searchByUsername("existingUser", true)).thenReturn(Arrays.asList(user1));
        when(usersResource.searchByUsername("nonExistentUser", true)).thenReturn(Arrays.asList());
        when(usersResource.delete("user-id-1")).thenReturn(response);

        template.sendBodyAndHeaders("direct:bulkDeleteUsersWithUsernames", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.USERNAMES, Arrays.asList("existingUser", "nonExistentUser"),
                KeycloakConstants.CONTINUE_ON_ERROR, true));

        mock.assertIsSatisfied();

        Map<String, Object> body = mock.getReceivedExchanges().get(0).getIn().getBody(Map.class);
        assertNotNull(body);
        assertEquals(2, body.get("total")); // Both users are counted
        assertEquals(1, body.get("success")); // Only one was successfully deleted
        assertEquals(0, body.get("failed")); // None failed during deletion
        assertEquals(1, body.get("notFound")); // One was not found

        List<Map<String, Object>> results = (List<Map<String, Object>>) body.get("results");
        assertEquals(2, results.size());

        // First result should be the not_found entry
        Map<String, Object> notFoundResult = results.get(0);
        assertEquals("not_found", notFoundResult.get("status"));
        assertEquals("nonExistentUser", notFoundResult.get("username"));
        assertNotNull(notFoundResult.get("error"));

        // Second result should be the successful deletion
        Map<String, Object> successResult = results.get(1);
        assertEquals("success", successResult.get("status"));
        assertEquals("existingUser", successResult.get("username"));
        assertEquals("user-id-1", successResult.get("userId"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testBulkAssignRoleToUsersTracksNotFoundUsernames() throws Exception {
        // Test that bulkAssignRoleToUsers tracks usernames without a match and reports them as not_found
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        UserRepresentation user1 = new UserRepresentation();
        user1.setId("user-id-1");
        user1.setUsername("existingUser");

        RoleRepresentation role = new RoleRepresentation();
        role.setName("test-role");
        role.setId("role-id-1");

        // existingUser exists, nonExistentUser does not
        when(usersResource.searchByUsername("existingUser", true)).thenReturn(Arrays.asList(user1));
        when(usersResource.searchByUsername("nonExistentUser", true)).thenReturn(Arrays.asList());
        when(rolesResource.get("test-role")).thenReturn(mock(RoleResource.class));
        when(rolesResource.get("test-role").toRepresentation()).thenReturn(role);

        template.sendBodyAndHeaders("direct:bulkAssignRoleToUsersWithUsernames", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.ROLE_NAME, "test-role",
                KeycloakConstants.USERNAMES, Arrays.asList("existingUser", "nonExistentUser"),
                KeycloakConstants.CONTINUE_ON_ERROR, true));

        mock.assertIsSatisfied();

        Map<String, Object> body = mock.getReceivedExchanges().get(0).getIn().getBody(Map.class);
        assertNotNull(body);
        assertEquals(2, body.get("total")); // Both users are counted
        assertEquals(1, body.get("success")); // Only one was successfully assigned
        assertEquals(0, body.get("failed")); // None failed during assignment
        assertEquals(1, body.get("notFound")); // One was not found
        assertEquals("test-role", body.get("roleName"));

        List<Map<String, Object>> results = (List<Map<String, Object>>) body.get("results");
        assertEquals(2, results.size());

        // First result should be the not_found entry
        Map<String, Object> notFoundResult = results.get(0);
        assertEquals("not_found", notFoundResult.get("status"));
        assertEquals("nonExistentUser", notFoundResult.get("username"));
        assertNotNull(notFoundResult.get("error"));

        // Second result should be the successful assignment
        Map<String, Object> successResult = results.get(1);
        assertEquals("success", successResult.get("status"));
        assertEquals("existingUser", successResult.get("username"));
        assertEquals("user-id-1", successResult.get("userId"));

        // Verify role was assigned
        verify(roleScopeResource).add(anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testBulkDeleteUsersTwoUnknownUsernames() throws Exception {
        // Test that bulkDeleteUsers correctly tracks two unknown usernames (regression for null-key bug)
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        UserRepresentation user1 = new UserRepresentation();
        user1.setId("user-id-1");
        user1.setUsername("existingUser");

        // existingUser exists, unknownUser1 and unknownUser2 do not
        when(usersResource.searchByUsername("existingUser", true)).thenReturn(Arrays.asList(user1));
        when(usersResource.searchByUsername("unknownUser1", true)).thenReturn(Arrays.asList());
        when(usersResource.searchByUsername("unknownUser2", true)).thenReturn(Arrays.asList());
        when(usersResource.delete("user-id-1")).thenReturn(response);

        template.sendBodyAndHeaders("direct:bulkDeleteUsersWithUsernames", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.USERNAMES, Arrays.asList("existingUser", "unknownUser1", "unknownUser2"),
                KeycloakConstants.CONTINUE_ON_ERROR, true));

        mock.assertIsSatisfied();

        Map<String, Object> body = mock.getReceivedExchanges().get(0).getIn().getBody(Map.class);
        assertNotNull(body);
        assertEquals(3, body.get("total")); // All three users are counted
        assertEquals(1, body.get("success")); // Only one was successfully deleted
        assertEquals(0, body.get("failed"));
        assertEquals(2, body.get("notFound")); // Both unknown usernames tracked

        List<Map<String, Object>> results = (List<Map<String, Object>>) body.get("results");
        assertEquals(3, results.size());

        // First two results should be not_found
        assertEquals("not_found", results.get(0).get("status"));
        assertEquals("unknownUser1", results.get(0).get("username"));
        assertEquals("not_found", results.get(1).get("status"));
        assertEquals("unknownUser2", results.get(1).get("username"));

        // Third result should be the successful deletion
        assertEquals("success", results.get(2).get("status"));
        assertEquals("existingUser", results.get(2).get("username"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testBulkAssignRoleToUsersTwoUnknownUsernames() throws Exception {
        // Test that bulkAssignRoleToUsers correctly tracks two unknown usernames (regression for null-key bug)
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        UserRepresentation user1 = new UserRepresentation();
        user1.setId("user-id-1");
        user1.setUsername("existingUser");

        RoleRepresentation role = new RoleRepresentation();
        role.setName("test-role");
        role.setId("role-id-1");

        // existingUser exists, unknownUser1 and unknownUser2 do not
        when(usersResource.searchByUsername("existingUser", true)).thenReturn(Arrays.asList(user1));
        when(usersResource.searchByUsername("unknownUser1", true)).thenReturn(Arrays.asList());
        when(usersResource.searchByUsername("unknownUser2", true)).thenReturn(Arrays.asList());
        when(rolesResource.get("test-role")).thenReturn(mock(RoleResource.class));
        when(rolesResource.get("test-role").toRepresentation()).thenReturn(role);

        template.sendBodyAndHeaders("direct:bulkAssignRoleToUsersWithUsernames", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.ROLE_NAME, "test-role",
                KeycloakConstants.USERNAMES, Arrays.asList("existingUser", "unknownUser1", "unknownUser2"),
                KeycloakConstants.CONTINUE_ON_ERROR, true));

        mock.assertIsSatisfied();

        Map<String, Object> body = mock.getReceivedExchanges().get(0).getIn().getBody(Map.class);
        assertNotNull(body);
        assertEquals(3, body.get("total")); // All three users are counted
        assertEquals(1, body.get("success")); // Only one was successfully assigned
        assertEquals(0, body.get("failed"));
        assertEquals(2, body.get("notFound")); // Both unknown usernames tracked
        assertEquals("test-role", body.get("roleName"));

        List<Map<String, Object>> results = (List<Map<String, Object>>) body.get("results");
        assertEquals(3, results.size());

        // First two results should be not_found
        assertEquals("not_found", results.get(0).get("status"));
        assertEquals("unknownUser1", results.get(0).get("username"));
        assertEquals("not_found", results.get(1).get("status"));
        assertEquals("unknownUser2", results.get(1).get("username"));

        // Third result should be the successful assignment
        assertEquals("success", results.get(2).get("status"));
        assertEquals("existingUser", results.get(2).get("username"));

        // Verify role was assigned
        verify(roleScopeResource).add(anyList());
    }

    @Test
    void testExecuteActionsEmailFailsWithRedirectUriButNoClientId() {
        // Test that executeActionsEmail throws when redirect URI is set but client ID is missing
        CamelExecutionException ex = assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeaders(
                        "direct:executeActionsEmailWithClientIdAndRedirectUri", null, Map.of(
                                KeycloakConstants.REALM_NAME, "test-realm",
                                KeycloakConstants.USER_ID, "user123",
                                KeycloakConstants.REDIRECT_URI, "https://example.com/callback",
                                KeycloakConstants.ACTIONS, Arrays.asList("UPDATE_PASSWORD"))));
        assertInstanceOf(IllegalArgumentException.class, ex.getCause());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testExecuteActionsEmailWithClientIdAndRedirectUriNoLifespan() throws Exception {
        // Test that executeActionsEmail with clientId+redirectUri but no lifespan calls the 3-arg overload
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        when(usersResource.get("user123")).thenReturn(userResource);

        template.sendBodyAndHeaders("direct:executeActionsEmailWithClientIdAndRedirectUri", null, Map.of(
                KeycloakConstants.REALM_NAME, "test-realm",
                KeycloakConstants.USER_ID, "user123",
                KeycloakConstants.CLIENT_ID, "my-client",
                KeycloakConstants.REDIRECT_URI, "https://example.com/callback",
                KeycloakConstants.ACTIONS, Arrays.asList("UPDATE_PASSWORD", "VERIFY_EMAIL")));

        mock.assertIsSatisfied();

        ArgumentCaptor<String> clientIdCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> redirectUriCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<String>> actionsCaptor = ArgumentCaptor.forClass(List.class);

        verify(userResource).executeActionsEmail(
                clientIdCaptor.capture(),
                redirectUriCaptor.capture(),
                actionsCaptor.capture());

        assertEquals("my-client", clientIdCaptor.getValue());
        assertEquals("https://example.com/callback", redirectUriCaptor.getValue());
        assertEquals(Arrays.asList("UPDATE_PASSWORD", "VERIFY_EMAIL"), actionsCaptor.getValue());
    }
}
