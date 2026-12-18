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

import org.apache.camel.spi.Metadata;

public final class KeycloakConstants {

    /**
     * The operation to perform, in place of the operation of the endpoint. Ignored unless the endpoint sets
     * allowOperationHeader=true, because the operation decides what the endpoint does with its admin client, such as
     * deleting a realm.
     */
    @Metadata(description = "The operation to perform, in place of the operation of the endpoint. Ignored unless the"
                            + " endpoint sets allowOperationHeader=true, because the operation decides what the endpoint"
                            + " does with its admin client, such as deleting a realm.",
              javaType = "org.apache.camel.component.keycloak.KeycloakOperations")
    public static final String OPERATION = "CamelKeycloakOperation";

    /**
     * The name of the realm. Most producer operations require it, and createRealm names the new realm with it;
     * revokeAccessToken, revokeRefreshToken and introspectToken use the realm option when it is not set. The consumer
     * sets it to the realm of the event.
     */
    @Metadata(description = "The name of the realm. Most producer operations require it, and createRealm names the new realm"
                            + " with it; revokeAccessToken, revokeRefreshToken and introspectToken use the realm option when"
                            + " it is not set. The consumer sets it to the realm of the event.",
              javaType = "String")
    public static final String REALM_NAME = "CamelKeycloakRealmName";

    /**
     * The user ID
     */
    @Metadata(description = "The user ID", javaType = "String")
    public static final String USER_ID = "CamelKeycloakUserId";

    /**
     * The username
     */
    @Metadata(description = "The username", javaType = "String")
    public static final String USERNAME = "CamelKeycloakUsername";

    /**
     * The user email
     */
    @Metadata(description = "The user email", javaType = "String")
    public static final String USER_EMAIL = "CamelKeycloakUserEmail";

    /**
     * The user first name
     */
    @Metadata(description = "The user first name", javaType = "String")
    public static final String USER_FIRST_NAME = "CamelKeycloakUserFirstName";

    /**
     * The user last name
     */
    @Metadata(description = "The user last name", javaType = "String")
    public static final String USER_LAST_NAME = "CamelKeycloakUserLastName";

    /**
     * The role ID
     */
    @Metadata(description = "The role ID", javaType = "String",
              deprecationNote = "Never read by the component: the role operations address a role by its name"
                                + " (CamelKeycloakRoleName)")
    @Deprecated
    public static final String ROLE_ID = "CamelKeycloakRoleId";

    /**
     * The role name
     */
    @Metadata(description = "The role name", javaType = "String")
    public static final String ROLE_NAME = "CamelKeycloakRoleName";

    /**
     * The role description
     */
    @Metadata(description = "The role description", javaType = "String")
    public static final String ROLE_DESCRIPTION = "CamelKeycloakRoleDescription";

    /**
     * The group ID
     */
    @Metadata(description = "The group ID", javaType = "String")
    public static final String GROUP_ID = "CamelKeycloakGroupId";

    /**
     * The group name
     */
    @Metadata(description = "The group name", javaType = "String")
    public static final String GROUP_NAME = "CamelKeycloakGroupName";

    /**
     * The client ID of the client that createClient creates. Also required by executeActionsEmail when a redirect URI
     * is provided.
     */
    @Metadata(description = "The client ID of the client that createClient creates."
                            + " Also required by executeActionsEmail when a redirect URI is provided.",
              javaType = "String")
    public static final String CLIENT_ID = "CamelKeycloakClientId";

    /**
     * The internal ID (a UUID) of the client, which the client, client role, client secret and authorization operations
     * use to address the client.
     */
    @Metadata(description = "The internal ID (a UUID) of the client, which the client, client role, client secret and"
                            + " authorization operations use to address the client.",
              javaType = "String")
    public static final String CLIENT_UUID = "CamelKeycloakClientUuid";

    /**
     * The user password
     */
    @Metadata(description = "The user password", javaType = "String")
    public static final String USER_PASSWORD = "CamelKeycloakUserPassword";

    /**
     * Whether the password that resetUserPassword sets is temporary, so that the user must change it at the next login.
     * Default false.
     */
    @Metadata(description = "Whether the password that resetUserPassword sets is temporary, so that the user must change it"
                            + " at the next login. Default false.",
              javaType = "Boolean")
    public static final String PASSWORD_TEMPORARY = "CamelKeycloakPasswordTemporary";

    /**
     * The text that searchUsers looks for in the username, first name, last name and email of the users. If not set,
     * searchUsers lists all users.
     */
    @Metadata(description = "The text that searchUsers looks for in the username, first name, last name and email of the"
                            + " users. If not set, searchUsers lists all users.",
              javaType = "String")
    public static final String SEARCH_QUERY = "CamelKeycloakSearchQuery";

    /**
     * The maximum number of results of searchUsers, listOrganizations, searchOrganizations and listOrganizationMembers.
     * searchUsers uses it only together with CamelKeycloakFirstResult.
     */
    @Metadata(description = "The maximum number of results of searchUsers, listOrganizations, searchOrganizations and"
                            + " listOrganizationMembers. searchUsers uses it only together with CamelKeycloakFirstResult.",
              javaType = "Integer")
    public static final String MAX_RESULTS = "CamelKeycloakMaxResults";

    /**
     * The index of the first result of searchUsers, listOrganizations, searchOrganizations and listOrganizationMembers.
     * searchUsers uses it only together with CamelKeycloakMaxResults.
     */
    @Metadata(description = "The index of the first result of searchUsers, listOrganizations, searchOrganizations and"
                            + " listOrganizationMembers. searchUsers uses it only together with CamelKeycloakMaxResults.",
              javaType = "Integer")
    public static final String FIRST_RESULT = "CamelKeycloakFirstResult";

    /**
     * The client scope ID
     */
    @Metadata(description = "The client scope ID", javaType = "String")
    public static final String CLIENT_SCOPE_ID = "CamelKeycloakClientScopeId";

    /**
     * The client scope name
     */
    @Metadata(description = "The client scope name", javaType = "String")
    public static final String CLIENT_SCOPE_NAME = "CamelKeycloakClientScopeName";

    /**
     * Set by the consumer: event for a user event, or admin-event for an admin event.
     */
    @Metadata(description = "Set by the consumer: event for a user event, or admin-event for an admin event.",
              javaType = "String")
    public static final String EVENT_TYPE = "CamelKeycloakEventType";

    /**
     * Set by the consumer to the time of the event, in milliseconds since the epoch.
     */
    @Metadata(description = "Set by the consumer to the time of the event, in milliseconds since the epoch.", javaType = "Long")
    public static final String EVENT_ID = "CamelKeycloakEventId";

    // Identity Provider constants
    /**
     * The identity provider alias
     */
    @Metadata(description = "The identity provider alias", javaType = "String")
    public static final String IDP_ALIAS = "CamelKeycloakIdpAlias";

    /**
     * The identity provider ID
     */
    @Metadata(description = "The identity provider ID", javaType = "String",
              deprecationNote = "Never read by the component: the identity provider operations address a provider by its alias"
                                + " (CamelKeycloakIdpAlias)")
    @Deprecated
    public static final String IDP_ID = "CamelKeycloakIdpId";

    // Authorization Services constants
    /**
     * The resource ID
     */
    @Metadata(description = "The resource ID", javaType = "String")
    public static final String RESOURCE_ID = "CamelKeycloakResourceId";

    /**
     * The resource name
     */
    @Metadata(description = "The resource name", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_NAME = "CamelKeycloakResourceName";

    /**
     * The resource type
     */
    @Metadata(description = "The resource type", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_TYPE = "CamelKeycloakResourceType";

    /**
     * The resource URI
     */
    @Metadata(description = "The resource URI", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_URI = "CamelKeycloakResourceUri";

    /**
     * The policy ID
     */
    @Metadata(description = "The policy ID", javaType = "String")
    public static final String POLICY_ID = "CamelKeycloakPolicyId";

    /**
     * The policy name
     */
    @Metadata(description = "The policy name", javaType = "String",
              deprecationNote = "Never read by the component: the resource policy operations take a PolicyRepresentation as the"
                                + " POJO request body")
    @Deprecated
    public static final String POLICY_NAME = "CamelKeycloakPolicyName";

    /**
     * The policy type
     */
    @Metadata(description = "The policy type", javaType = "String",
              deprecationNote = "Never read by the component: the resource policy operations take a PolicyRepresentation as the"
                                + " POJO request body")
    @Deprecated
    public static final String POLICY_TYPE = "CamelKeycloakPolicyType";

    /**
     * The permission ID
     */
    @Metadata(description = "The permission ID", javaType = "String")
    public static final String PERMISSION_ID = "CamelKeycloakPermissionId";

    /**
     * The permission name
     */
    @Metadata(description = "The permission name", javaType = "String",
              deprecationNote = "Never read by the component: createResourcePermission takes a"
                                + " ResourcePermissionRepresentation as the POJO request body, and the other permission"
                                + " operations identify the permission with CamelKeycloakPermissionId")
    @Deprecated
    public static final String PERMISSION_NAME = "CamelKeycloakPermissionName";

    /**
     * The scope name
     */
    @Metadata(description = "The scope name", javaType = "String",
              deprecationNote = "Never read by the component: there are no authorization-scope operations, and the client"
                                + " scope operations use CamelKeycloakClientScopeName")
    @Deprecated
    public static final String SCOPE_NAME = "CamelKeycloakScopeName";

    // User Attribute constants
    /**
     * The user attribute name
     */
    @Metadata(description = "The user attribute name", javaType = "String")
    public static final String ATTRIBUTE_NAME = "CamelKeycloakAttributeName";

    /**
     * The user attribute value
     */
    @Metadata(description = "The user attribute value", javaType = "String")
    public static final String ATTRIBUTE_VALUE = "CamelKeycloakAttributeValue";

    // User Credential constants
    /**
     * The credential ID
     */
    @Metadata(description = "The credential ID", javaType = "String")
    public static final String CREDENTIAL_ID = "CamelKeycloakCredentialId";

    /**
     * The credential type
     */
    @Metadata(description = "The credential type", javaType = "String",
              deprecationNote = "Never read by the component: no credential operation takes a CredentialRepresentation request"
                                + " body. deleteUserCredential uses CamelKeycloakCredentialId, and resetUserPassword builds a"
                                + " password credential from CamelKeycloakUserPassword")
    @Deprecated
    public static final String CREDENTIAL_TYPE = "CamelKeycloakCredentialType";

    // User Action constants
    /**
     * The required action, such as UPDATE_PASSWORD or VERIFY_EMAIL, that addRequiredAction adds to the user or
     * removeRequiredAction removes from the user.
     */
    @Metadata(description = "The required action, such as UPDATE_PASSWORD or VERIFY_EMAIL, that addRequiredAction adds to"
                            + " the user or removeRequiredAction removes from the user.",
              javaType = "String")
    public static final String REQUIRED_ACTION = "CamelKeycloakRequiredAction";

    /**
     * The required actions, such as UPDATE_PASSWORD, that executeActionsEmail asks the user by email to perform.
     */
    @Metadata(description = "The required actions, such as UPDATE_PASSWORD, that executeActionsEmail asks the user by email"
                            + " to perform.",
              javaType = "java.util.List<String>")
    public static final String ACTIONS = "CamelKeycloakActions";

    /**
     * The redirect URI
     */
    @Metadata(description = "The redirect URI", javaType = "String")
    public static final String REDIRECT_URI = "CamelKeycloakRedirectUri";

    /**
     * The lifespan in seconds
     */
    @Metadata(description = "The lifespan in seconds", javaType = "Integer")
    public static final String LIFESPAN = "CamelKeycloakLifespan";

    // Bulk operations constants
    /**
     * The users that bulkCreateUsers creates or bulkUpdateUsers updates, as UserRepresentation, Map or JSON text. If
     * not set, a List body is used.
     */
    @Metadata(description = "The users that bulkCreateUsers creates or bulkUpdateUsers updates, as UserRepresentation, Map"
                            + " or JSON text. If not set, a List body is used.",
              javaType = "java.util.List<org.keycloak.representations.idm.UserRepresentation>")
    public static final String USERS = "CamelKeycloakUsers";

    /**
     * The IDs of the users for bulkDeleteUsers and bulkAssignRoleToUsers. If not set, CamelKeycloakUsernames is used,
     * and then a List body.
     */
    @Metadata(description = "The IDs of the users for bulkDeleteUsers and bulkAssignRoleToUsers. If not set,"
                            + " CamelKeycloakUsernames is used, and then a List body.",
              javaType = "java.util.List<String>")
    public static final String USER_IDS = "CamelKeycloakUserIds";

    /**
     * The usernames of the users for bulkDeleteUsers and bulkAssignRoleToUsers, used when CamelKeycloakUserIds is not
     * set.
     */
    @Metadata(description = "The usernames of the users for bulkDeleteUsers and bulkAssignRoleToUsers, used when"
                            + " CamelKeycloakUserIds is not set.",
              javaType = "java.util.List<String>")
    public static final String USERNAMES = "CamelKeycloakUsernames";

    /**
     * The names of the realm roles that bulkAssignRolesToUser assigns to the user. If not set, a List body is used.
     */
    @Metadata(description = "The names of the realm roles that bulkAssignRolesToUser assigns to the user. If not set, a List"
                            + " body is used.",
              javaType = "java.util.List<String>")
    public static final String ROLE_NAMES = "CamelKeycloakRoleNames";

    /**
     * Whether a bulk operation goes on with the next element when one fails, and lists the failure in its result,
     * instead of failing. Default false.
     */
    @Metadata(description = "Whether a bulk operation goes on with the next element when one fails, and lists the failure in"
                            + " its result, instead of failing. Default false.",
              javaType = "Boolean")
    public static final String CONTINUE_ON_ERROR = "CamelKeycloakContinueOnError";

    /**
     * Batch size for bulk operations
     */
    @Metadata(description = "Batch size for bulk operations", javaType = "Integer",
              deprecationNote = "Never read by the component: the bulk operations send every element of the list one by one,"
                                + " with no batching")
    @Deprecated
    public static final String BATCH_SIZE = "CamelKeycloakBatchSize";

    // Permission evaluation constants
    /**
     * The access token of the caller whose permissions evaluatePermission evaluates. If not set, evaluatePermission
     * signs in with the username and password options, or else with the client credentials.
     */
    @Metadata(description = "The access token of the caller whose permissions evaluatePermission evaluates. If not set,"
                            + " evaluatePermission signs in with the username and password options, or else with the client"
                            + " credentials.",
              javaType = "String")
    public static final String ACCESS_TOKEN = "CamelKeycloakAccessToken";

    /**
     * The token that revokeAccessToken, revokeRefreshToken or introspectToken works on. If not set, the body is used.
     */
    @Metadata(description = "The token that revokeAccessToken, revokeRefreshToken or introspectToken works on. If not set,"
                            + " the body is used.",
              javaType = "String")
    public static final String TOKEN = "CamelKeycloakToken";

    /**
     * The token_type_hint that revokeAccessToken and revokeRefreshToken send, access_token or refresh_token. If not
     * set, the type of the operation is sent.
     */
    @Metadata(description = "The token_type_hint that revokeAccessToken and revokeRefreshToken send, access_token or"
                            + " refresh_token. If not set, the type of the operation is sent.",
              javaType = "String")
    public static final String TOKEN_TYPE_HINT = "CamelKeycloakTokenTypeHint";

    /**
     * Comma-separated list of the resource names or IDs that evaluatePermission requests permissions for, each with the
     * scopes of CamelKeycloakPermissionScopes when set.
     */
    @Metadata(description = "Comma-separated list of the resource names or IDs that evaluatePermission requests permissions"
                            + " for, each with the scopes of CamelKeycloakPermissionScopes when set.",
              javaType = "String")
    public static final String PERMISSION_RESOURCE_NAMES = "CamelKeycloakPermissionResourceNames";

    /**
     * Comma-separated list of the scopes that evaluatePermission requests permissions for.
     */
    @Metadata(description = "Comma-separated list of the scopes that evaluatePermission requests permissions for.",
              javaType = "String")
    public static final String PERMISSION_SCOPES = "CamelKeycloakPermissionScopes";

    /**
     * A token of the user on whose behalf evaluatePermission evaluates the permissions, sent as the subject token of
     * the authorization request.
     */
    @Metadata(description = "A token of the user on whose behalf evaluatePermission evaluates the permissions, sent as the"
                            + " subject token of the authorization request.",
              javaType = "String")
    public static final String SUBJECT_TOKEN = "CamelKeycloakSubjectToken";

    /**
     * The client ID of the resource server whose permissions evaluatePermission evaluates, sent as the audience of the
     * authorization request.
     */
    @Metadata(description = "The client ID of the resource server whose permissions evaluatePermission evaluates, sent as"
                            + " the audience of the authorization request.",
              javaType = "String")
    public static final String PERMISSION_AUDIENCE = "CamelKeycloakPermissionAudience";

    /**
     * Whether evaluatePermission returns only the granted permissions, instead of obtaining a requesting party token
     * (RPT) that holds them. Default false.
     */
    @Metadata(description = "Whether evaluatePermission returns only the granted permissions, instead of obtaining a"
                            + " requesting party token (RPT) that holds them. Default false.",
              javaType = "Boolean")
    public static final String PERMISSIONS_ONLY = "CamelKeycloakPermissionsOnly";

    // Organization constants (Keycloak 26+)
    /**
     * The organization ID
     */
    @Metadata(description = "The organization ID", javaType = "String")
    public static final String ORGANIZATION_ID = "CamelKeycloakOrganizationId";

    /**
     * The organization name
     */
    @Metadata(description = "The organization name", javaType = "String")
    public static final String ORGANIZATION_NAME = "CamelKeycloakOrganizationName";

    /**
     * The organization alias
     */
    @Metadata(description = "The organization alias", javaType = "String")
    public static final String ORGANIZATION_ALIAS = "CamelKeycloakOrganizationAlias";

    /**
     * The organization description
     */
    @Metadata(description = "The organization description", javaType = "String")
    public static final String ORGANIZATION_DESCRIPTION = "CamelKeycloakOrganizationDescription";

    /**
     * The organization redirect URL
     */
    @Metadata(description = "The organization redirect URL", javaType = "String")
    public static final String ORGANIZATION_REDIRECT_URL = "CamelKeycloakOrganizationRedirectUrl";

    /**
     * The domain name that createOrganization adds to the new organization.
     */
    @Metadata(description = "The domain name that createOrganization adds to the new organization.", javaType = "String")
    public static final String ORGANIZATION_DOMAIN = "CamelKeycloakOrganizationDomain";

    /**
     * The text that searchOrganizations looks for in the name and domains of the organizations.
     */
    @Metadata(description = "The text that searchOrganizations looks for in the name and domains of the organizations.",
              javaType = "String")
    public static final String ORGANIZATION_SEARCH = "CamelKeycloakOrganizationSearch";

    /**
     * The identity provider alias for a federated identity link
     */
    @Metadata(description = "The identity provider alias for a federated identity link", javaType = "String")
    public static final String IDENTITY_PROVIDER = "CamelKeycloakIdentityProvider";

    /**
     * The user id at the external identity provider
     */
    @Metadata(description = "The user id at the external identity provider", javaType = "String")
    public static final String FEDERATED_USER_ID = "CamelKeycloakFederatedUserId";

    /**
     * The username at the external identity provider
     */
    @Metadata(description = "The username at the external identity provider", javaType = "String")
    public static final String FEDERATED_USERNAME = "CamelKeycloakFederatedUsername";

    private KeycloakConstants() {
        // Utility class
    }
}
