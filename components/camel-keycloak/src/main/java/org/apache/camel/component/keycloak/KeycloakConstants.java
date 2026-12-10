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

    @Metadata(description = "The operation to perform, in place of the operation of the endpoint. Ignored unless the"
                            + " endpoint sets allowOperationHeader=true, because the operation decides what the endpoint"
                            + " does with its admin client, such as deleting a realm.",
              javaType = "org.apache.camel.component.keycloak.KeycloakOperations")
    public static final String OPERATION = "CamelKeycloakOperation";

    @Metadata(description = "The name of the realm. Most producer operations require it, and createRealm names the new realm"
                            + " with it; revokeAccessToken, revokeRefreshToken and introspectToken use the realm option when"
                            + " it is not set. The consumer sets it to the realm of the event.",
              javaType = "String")
    public static final String REALM_NAME = "CamelKeycloakRealmName";

    @Metadata(description = "The user ID", javaType = "String")
    public static final String USER_ID = "CamelKeycloakUserId";

    @Metadata(description = "The username", javaType = "String")
    public static final String USERNAME = "CamelKeycloakUsername";

    @Metadata(description = "The user email", javaType = "String")
    public static final String USER_EMAIL = "CamelKeycloakUserEmail";

    @Metadata(description = "The user first name", javaType = "String")
    public static final String USER_FIRST_NAME = "CamelKeycloakUserFirstName";

    @Metadata(description = "The user last name", javaType = "String")
    public static final String USER_LAST_NAME = "CamelKeycloakUserLastName";

    @Metadata(description = "The role ID", javaType = "String",
              deprecationNote = "Never read by the component: the role operations address a role by its name"
                                + " (CamelKeycloakRoleName)")
    @Deprecated
    public static final String ROLE_ID = "CamelKeycloakRoleId";

    @Metadata(description = "The role name", javaType = "String")
    public static final String ROLE_NAME = "CamelKeycloakRoleName";

    @Metadata(description = "The role description", javaType = "String")
    public static final String ROLE_DESCRIPTION = "CamelKeycloakRoleDescription";

    @Metadata(description = "The group ID", javaType = "String")
    public static final String GROUP_ID = "CamelKeycloakGroupId";

    @Metadata(description = "The group name", javaType = "String")
    public static final String GROUP_NAME = "CamelKeycloakGroupName";

    @Metadata(description = "The client ID of the client that createClient creates."
                            + " Also required by executeActionsEmail when a redirect URI is provided.",
              javaType = "String")
    public static final String CLIENT_ID = "CamelKeycloakClientId";

    @Metadata(description = "The internal ID (a UUID) of the client, which the client, client role, client secret and"
                            + " authorization operations use to address the client.",
              javaType = "String")
    public static final String CLIENT_UUID = "CamelKeycloakClientUuid";

    @Metadata(description = "The user password", javaType = "String")
    public static final String USER_PASSWORD = "CamelKeycloakUserPassword";

    @Metadata(description = "Whether the password that resetUserPassword sets is temporary, so that the user must change it"
                            + " at the next login. Default false.",
              javaType = "Boolean")
    public static final String PASSWORD_TEMPORARY = "CamelKeycloakPasswordTemporary";

    @Metadata(description = "The text that searchUsers looks for in the username, first name, last name and email of the"
                            + " users. If not set, searchUsers lists all users.",
              javaType = "String")
    public static final String SEARCH_QUERY = "CamelKeycloakSearchQuery";

    @Metadata(description = "The maximum number of results of searchUsers, listOrganizations, searchOrganizations and"
                            + " listOrganizationMembers. searchUsers uses it only together with CamelKeycloakFirstResult.",
              javaType = "Integer")
    public static final String MAX_RESULTS = "CamelKeycloakMaxResults";

    @Metadata(description = "The index of the first result of searchUsers, listOrganizations, searchOrganizations and"
                            + " listOrganizationMembers. searchUsers uses it only together with CamelKeycloakMaxResults.",
              javaType = "Integer")
    public static final String FIRST_RESULT = "CamelKeycloakFirstResult";

    @Metadata(description = "The client scope ID", javaType = "String")
    public static final String CLIENT_SCOPE_ID = "CamelKeycloakClientScopeId";

    @Metadata(description = "The client scope name", javaType = "String")
    public static final String CLIENT_SCOPE_NAME = "CamelKeycloakClientScopeName";

    @Metadata(description = "Set by the consumer: event for a user event, or admin-event for an admin event.",
              javaType = "String")
    public static final String EVENT_TYPE = "CamelKeycloakEventType";

    @Metadata(description = "Set by the consumer to the time of the event, in milliseconds since the epoch.", javaType = "Long")
    public static final String EVENT_ID = "CamelKeycloakEventId";

    // Identity Provider constants
    @Metadata(description = "The identity provider alias", javaType = "String")
    public static final String IDP_ALIAS = "CamelKeycloakIdpAlias";

    @Metadata(description = "The identity provider ID", javaType = "String",
              deprecationNote = "Never read by the component: the identity provider operations address a provider by its alias"
                                + " (CamelKeycloakIdpAlias)")
    @Deprecated
    public static final String IDP_ID = "CamelKeycloakIdpId";

    // Authorization Services constants
    @Metadata(description = "The resource ID", javaType = "String")
    public static final String RESOURCE_ID = "CamelKeycloakResourceId";

    @Metadata(description = "The resource name", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_NAME = "CamelKeycloakResourceName";

    @Metadata(description = "The resource type", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_TYPE = "CamelKeycloakResourceType";

    @Metadata(description = "The resource URI", javaType = "String",
              deprecationNote = "Never read by the component: createResource and updateResource take a ResourceRepresentation"
                                + " as the POJO request body")
    @Deprecated
    public static final String RESOURCE_URI = "CamelKeycloakResourceUri";

    @Metadata(description = "The policy ID", javaType = "String")
    public static final String POLICY_ID = "CamelKeycloakPolicyId";

    @Metadata(description = "The policy name", javaType = "String",
              deprecationNote = "Never read by the component: the resource policy operations take a PolicyRepresentation as the"
                                + " POJO request body")
    @Deprecated
    public static final String POLICY_NAME = "CamelKeycloakPolicyName";

    @Metadata(description = "The policy type", javaType = "String",
              deprecationNote = "Never read by the component: the resource policy operations take a PolicyRepresentation as the"
                                + " POJO request body")
    @Deprecated
    public static final String POLICY_TYPE = "CamelKeycloakPolicyType";

    @Metadata(description = "The permission ID", javaType = "String")
    public static final String PERMISSION_ID = "CamelKeycloakPermissionId";

    @Metadata(description = "The permission name", javaType = "String",
              deprecationNote = "Never read by the component: createResourcePermission takes a"
                                + " ResourcePermissionRepresentation as the POJO request body, and the other permission"
                                + " operations identify the permission with CamelKeycloakPermissionId")
    @Deprecated
    public static final String PERMISSION_NAME = "CamelKeycloakPermissionName";

    @Metadata(description = "The scope name", javaType = "String",
              deprecationNote = "Never read by the component: there are no authorization-scope operations, and the client"
                                + " scope operations use CamelKeycloakClientScopeName")
    @Deprecated
    public static final String SCOPE_NAME = "CamelKeycloakScopeName";

    // User Attribute constants
    @Metadata(description = "The user attribute name", javaType = "String")
    public static final String ATTRIBUTE_NAME = "CamelKeycloakAttributeName";

    @Metadata(description = "The user attribute value", javaType = "String")
    public static final String ATTRIBUTE_VALUE = "CamelKeycloakAttributeValue";

    // User Credential constants
    @Metadata(description = "The credential ID", javaType = "String")
    public static final String CREDENTIAL_ID = "CamelKeycloakCredentialId";

    @Metadata(description = "The credential type", javaType = "String",
              deprecationNote = "Never read by the component: no credential operation takes a CredentialRepresentation request"
                                + " body. deleteUserCredential uses CamelKeycloakCredentialId, and resetUserPassword builds a"
                                + " password credential from CamelKeycloakUserPassword")
    @Deprecated
    public static final String CREDENTIAL_TYPE = "CamelKeycloakCredentialType";

    // User Action constants
    @Metadata(description = "The required action, such as UPDATE_PASSWORD or VERIFY_EMAIL, that addRequiredAction adds to"
                            + " the user or removeRequiredAction removes from the user.",
              javaType = "String")
    public static final String REQUIRED_ACTION = "CamelKeycloakRequiredAction";

    @Metadata(description = "The required actions, such as UPDATE_PASSWORD, that executeActionsEmail asks the user by email"
                            + " to perform.",
              javaType = "java.util.List<String>")
    public static final String ACTIONS = "CamelKeycloakActions";

    @Metadata(description = "The redirect URI", javaType = "String")
    public static final String REDIRECT_URI = "CamelKeycloakRedirectUri";

    @Metadata(description = "The lifespan in seconds", javaType = "Integer")
    public static final String LIFESPAN = "CamelKeycloakLifespan";

    // Bulk operations constants
    @Metadata(description = "The users that bulkCreateUsers creates or bulkUpdateUsers updates, as UserRepresentation, Map"
                            + " or JSON text. If not set, a List body is used.",
              javaType = "java.util.List<org.keycloak.representations.idm.UserRepresentation>")
    public static final String USERS = "CamelKeycloakUsers";

    @Metadata(description = "The IDs of the users for bulkDeleteUsers and bulkAssignRoleToUsers. If not set,"
                            + " CamelKeycloakUsernames is used, and then a List body.",
              javaType = "java.util.List<String>")
    public static final String USER_IDS = "CamelKeycloakUserIds";

    @Metadata(description = "The usernames of the users for bulkDeleteUsers and bulkAssignRoleToUsers, used when"
                            + " CamelKeycloakUserIds is not set.",
              javaType = "java.util.List<String>")
    public static final String USERNAMES = "CamelKeycloakUsernames";

    @Metadata(description = "The names of the realm roles that bulkAssignRolesToUser assigns to the user. If not set, a List"
                            + " body is used.",
              javaType = "java.util.List<String>")
    public static final String ROLE_NAMES = "CamelKeycloakRoleNames";

    @Metadata(description = "Whether a bulk operation goes on with the next element when one fails, and lists the failure in"
                            + " its result, instead of failing. Default false.",
              javaType = "Boolean")
    public static final String CONTINUE_ON_ERROR = "CamelKeycloakContinueOnError";

    @Metadata(description = "Batch size for bulk operations", javaType = "Integer",
              deprecationNote = "Never read by the component: the bulk operations send every element of the list one by one,"
                                + " with no batching")
    @Deprecated
    public static final String BATCH_SIZE = "CamelKeycloakBatchSize";

    // Permission evaluation constants
    @Metadata(description = "The access token of the caller whose permissions evaluatePermission evaluates. If not set,"
                            + " evaluatePermission signs in with the username and password options, or else with the client"
                            + " credentials.",
              javaType = "String")
    public static final String ACCESS_TOKEN = "CamelKeycloakAccessToken";

    @Metadata(description = "The token that revokeAccessToken, revokeRefreshToken or introspectToken works on. If not set,"
                            + " the body is used.",
              javaType = "String")
    public static final String TOKEN = "CamelKeycloakToken";

    @Metadata(description = "The token_type_hint that revokeAccessToken and revokeRefreshToken send, access_token or"
                            + " refresh_token. If not set, the type of the operation is sent.",
              javaType = "String")
    public static final String TOKEN_TYPE_HINT = "CamelKeycloakTokenTypeHint";

    @Metadata(description = "Comma-separated list of the resource names or IDs that evaluatePermission requests permissions"
                            + " for, each with the scopes of CamelKeycloakPermissionScopes when set.",
              javaType = "String")
    public static final String PERMISSION_RESOURCE_NAMES = "CamelKeycloakPermissionResourceNames";

    @Metadata(description = "Comma-separated list of the scopes that evaluatePermission requests permissions for.",
              javaType = "String")
    public static final String PERMISSION_SCOPES = "CamelKeycloakPermissionScopes";

    @Metadata(description = "A token of the user on whose behalf evaluatePermission evaluates the permissions, sent as the"
                            + " subject token of the authorization request.",
              javaType = "String")
    public static final String SUBJECT_TOKEN = "CamelKeycloakSubjectToken";

    @Metadata(description = "The client ID of the resource server whose permissions evaluatePermission evaluates, sent as"
                            + " the audience of the authorization request.",
              javaType = "String")
    public static final String PERMISSION_AUDIENCE = "CamelKeycloakPermissionAudience";

    @Metadata(description = "Whether evaluatePermission returns only the granted permissions, instead of obtaining a"
                            + " requesting party token (RPT) that holds them. Default false.",
              javaType = "Boolean")
    public static final String PERMISSIONS_ONLY = "CamelKeycloakPermissionsOnly";

    // Organization constants (Keycloak 26+)
    @Metadata(description = "The organization ID", javaType = "String")
    public static final String ORGANIZATION_ID = "CamelKeycloakOrganizationId";

    @Metadata(description = "The organization name", javaType = "String")
    public static final String ORGANIZATION_NAME = "CamelKeycloakOrganizationName";

    @Metadata(description = "The organization alias", javaType = "String")
    public static final String ORGANIZATION_ALIAS = "CamelKeycloakOrganizationAlias";

    @Metadata(description = "The organization description", javaType = "String")
    public static final String ORGANIZATION_DESCRIPTION = "CamelKeycloakOrganizationDescription";

    @Metadata(description = "The organization redirect URL", javaType = "String")
    public static final String ORGANIZATION_REDIRECT_URL = "CamelKeycloakOrganizationRedirectUrl";

    @Metadata(description = "The domain name that createOrganization adds to the new organization.", javaType = "String")
    public static final String ORGANIZATION_DOMAIN = "CamelKeycloakOrganizationDomain";

    @Metadata(description = "The text that searchOrganizations looks for in the name and domains of the organizations.",
              javaType = "String")
    public static final String ORGANIZATION_SEARCH = "CamelKeycloakOrganizationSearch";

    @Metadata(description = "The identity provider alias for a federated identity link", javaType = "String")
    public static final String IDENTITY_PROVIDER = "CamelKeycloakIdentityProvider";

    @Metadata(description = "The user id at the external identity provider", javaType = "String")
    public static final String FEDERATED_USER_ID = "CamelKeycloakFederatedUserId";

    @Metadata(description = "The username at the external identity provider", javaType = "String")
    public static final String FEDERATED_USERNAME = "CamelKeycloakFederatedUsername";

    private KeycloakConstants() {
        // Utility class
    }
}
