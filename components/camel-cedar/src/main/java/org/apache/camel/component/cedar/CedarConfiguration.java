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
package org.apache.camel.component.cedar;

import org.apache.camel.Expression;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class CedarConfiguration {
    @UriParam
    @Metadata(required = true,
              description = "The location of the Cedar policies, as text in the Cedar policy language (permit and forbid"
                            + " policies, not the JSON policy format), with a classpath: or file: prefix; other prefixes"
                            + " are rejected. It is read as UTF-8, parsed and validated against the schema when the"
                            + " endpoint or policy bean starts and on an explicit reload. A missing resource, or a policy"
                            + " that fails to parse or validate, fails the start; a failed reload keeps the active policy"
                            + " set. Cedar denies by default: a request that no permit policy matches, also with an empty"
                            + " policy set, gives the DENY outcome, and a matching forbid policy overrides every permit.")
    private String policiesResource;
    @UriParam
    @Metadata(required = true,
              description = "The location of the Cedar schema, in the Cedar schema format (the human-readable format,"
                            + " not the JSON schema format), with a classpath: or file: prefix; other prefixes are"
                            + " rejected. The schema declares the entity types, the actions and the principal, resource and"
                            + " context types each action applies to. The policies and the static entities are validated"
                            + " against it at start and on reload, which fails as described for policiesResource. For each"
                            + " message the authorization request (principal, action, resource and context) and the"
                            + " entities of the entityProvider are validated against it: a mismatch gives the ERROR"
                            + " outcome.")
    private String schemaResource;
    @UriParam
    @Metadata(description = "The location of the static Cedar entities that the policies can read, such as the"
                            + " attributes and parents of users and resources, in the Cedar entities JSON format (an array"
                            + " of entities, each with uid, attrs and parents, and optionally tags), with a classpath: or"
                            + " file: prefix; other prefixes are rejected. They are loaded and validated against the schema"
                            + " together with the policies and the schema, as one revision: a failed load fails the start,"
                            + " and a failed reload keeps the active revision. Cedar has no floating-point numbers, so a"
                            + " number with a fractional part in the entities fails the load rather than being truncated"
                            + " to a whole number: use a whole number or a Decimal. When not set, there are no static"
                            + " entities.")
    private String entitiesResource;
    @UriParam
    @Metadata(required = true,
              description = "The principal of the Cedar authorization request, that is who asks for access. A reference"
                            + " to an Expression evaluated for each message, such as a CedarEntityUidExpression, that"
                            + " yields a Cedar EntityUID or a String with an entity UID in Cedar syntax (the entity type,"
                            + " two colons and the identifier in double quotes). Any other result, a String that is not an"
                            + " entity UID, or a failing expression gives the ERROR outcome. Use an exchange property set by an"
                            + " authentication step, not a header the caller can set.")
    private Expression principal;
    @UriParam
    @Metadata(required = true,
              description = "The action of the Cedar authorization request, that is what the principal wants to do. A"
                            + " reference to an Expression evaluated for each message, such as a CedarEntityUidExpression,"
                            + " that yields a Cedar EntityUID or a String with an entity UID in Cedar syntax (the entity"
                            + " type, two colons and the identifier in double quotes), usually of the entity type Action."
                            + " The schema must declare the action. Any other result, a String that is"
                            + " not an entity UID, or a failing expression gives the ERROR outcome.")
    private Expression action;
    @UriParam
    @Metadata(required = true,
              description = "The resource of the Cedar authorization request, that is what the principal wants to act"
                            + " on. A reference to an Expression evaluated for each message, such as a"
                            + " CedarEntityUidExpression, that yields a Cedar EntityUID or a String with an entity UID in"
                            + " Cedar syntax (the entity type, two colons and the identifier in double quotes). Any other"
                            + " result, a String that is not an"
                            + " entity UID, or a failing expression gives the ERROR outcome.")
    private Expression resource;
    @UriParam
    @Metadata(description = "The context of the Cedar authorization request: more request data that the policies read"
                            + " as context, such as the source IP address or the time. A reference to an Expression"
                            + " evaluated for each message that yields a Map or a POJO, which is converted to a Cedar record"
                            + " with the JSON mapping of Cedar Java: a String is a string, a whole number a Long, a"
                            + " Collection a set, a nested Map or POJO a record, and a Cedar Java value such as an"
                            + " EntityUID, IpAddress or Decimal an entity reference or extension value of that type. Cedar"
                            + " has no floating-point numbers, so a number with a fractional part gives the ERROR outcome"
                            + " rather than being truncated to a whole number: use a whole number or a Decimal."
                            + " When not set, the context is empty; the body and the headers are never"
                            + " added on their own. A null result, a result that cannot be converted, a context larger than"
                            + " maxResourceSize, or a context that does not match the type the schema declares for the"
                            + " action gives the ERROR outcome.")
    private Expression context;
    @UriParam
    @Metadata(description = "A CedarEntityProvider that returns, for each message, the Cedar entities JSON (the format of"
                            + " entitiesResource) of the entities this request needs in addition to the static entities,"
                            + " such as the attributes and parents of the principal or the resource loaded from a store."
                            + " They are added to the static entities for this message only and validated against the"
                            + " schema. A provider that throws an exception, or returns null, more than maxResourceSize"
                            + " bytes, JSON that is malformed, carries a number with a fractional part, or does not match"
                            + " the schema, or an entity UID that is"
                            + " already defined gives the ERROR outcome. The provider owns its I/O timeouts and caching:"
                            + " Camel neither limits how long it runs nor checks how current its data is.")
    private CedarEntityProvider entityProvider;
    @UriParam(defaultValue = "true")
    @Metadata(defaultValue = "true",
              description = "Whether a decision with evaluation errors gives the ERROR outcome. Cedar skips a policy"
                            + " whose evaluation fails (for example on an attribute that an entity does not have) and"
                            + " decides with the other policies, so an erroneous forbid policy can let a permit policy"
                            + " allow the request. When enabled (the default), any evaluation error gives the ERROR"
                            + " outcome, whatever the engine decision (allow or deny). When disabled, the engine decision"
                            + " is the outcome (ALLOW or DENY) and the errors are kept only as diagnostics in the result;"
                            + " disable it only when the skip-on-error semantics of Cedar are intended. A request that"
                            + " fails validation or cannot be evaluated gives the ERROR outcome in both cases. The"
                            + " CedarSecurityPolicy rejects ERROR like DENY.")
    private boolean strict = true;
    @UriParam(defaultValue = "1048576")
    @Metadata(defaultValue = "1048576",
              description = "The maximum size, in bytes, of each of the policies, schema and entities resources, of the"
                            + " context (measured as Cedar JSON) and of the entities JSON that the entityProvider returns"
                            + " for one message. A larger resource fails the start, or fails a reload, which keeps the"
                            + " active revision; a larger context or provider result gives the ERROR outcome. Must be"
                            + " between 1 and 2147483646, otherwise the start fails.")
    private int maxResourceSize = 1048576;

    public String getPoliciesResource() {
        return policiesResource;
    }

    /**
     * The location of the Cedar policies, as text in the Cedar policy language (permit and forbid policies, not the
     * JSON policy format), with a classpath: or file: prefix; other prefixes are rejected. It is read as UTF-8, parsed
     * and validated against the schema when the endpoint or policy bean starts and on an explicit reload. A missing
     * resource, or a policy that fails to parse or validate, fails the start; a failed reload keeps the active policy
     * set. Cedar denies by default: a request that no permit policy matches, also with an empty policy set, gives the
     * DENY outcome, and a matching forbid policy overrides every permit.
     */
    public void setPoliciesResource(String policiesResource) {
        this.policiesResource = policiesResource;
    }

    public String getSchemaResource() {
        return schemaResource;
    }

    /**
     * The location of the Cedar schema, in the Cedar schema format (the human-readable format, not the JSON schema
     * format), with a classpath: or file: prefix; other prefixes are rejected. The schema declares the entity types,
     * the actions and the principal, resource and context types each action applies to. The policies and the static
     * entities are validated against it at start and on reload, which fails as described for policiesResource. For each
     * message the authorization request (principal, action, resource and context) and the entities of the
     * entityProvider are validated against it: a mismatch gives the ERROR outcome.
     */
    public void setSchemaResource(String schemaResource) {
        this.schemaResource = schemaResource;
    }

    public String getEntitiesResource() {
        return entitiesResource;
    }

    /**
     * The location of the static Cedar entities that the policies can read, such as the attributes and parents of users
     * and resources, in the Cedar entities JSON format (an array of entities, each with uid, attrs and parents, and
     * optionally tags), with a classpath: or file: prefix; other prefixes are rejected. They are loaded and validated
     * against the schema together with the policies and the schema, as one revision: a failed load fails the start, and
     * a failed reload keeps the active revision. Cedar has no floating-point numbers, so a number with a fractional
     * part in the entities fails the load rather than being truncated to a whole number: use a whole number or a
     * Decimal. When not set, there are no static entities.
     */
    public void setEntitiesResource(String entitiesResource) {
        this.entitiesResource = entitiesResource;
    }

    public Expression getPrincipal() {
        return principal;
    }

    /**
     * The principal of the Cedar authorization request, that is who asks for access. A reference to an Expression
     * evaluated for each message, such as a CedarEntityUidExpression, that yields a Cedar EntityUID or a String with an
     * entity UID in Cedar syntax (the entity type, two colons and the identifier in double quotes). Any other result, a
     * String that is not an entity UID, or a failing expression gives the ERROR outcome. Use an exchange property set
     * by an authentication step, not a header the caller can set.
     */
    public void setPrincipal(Expression principal) {
        this.principal = principal;
    }

    public Expression getAction() {
        return action;
    }

    /**
     * The action of the Cedar authorization request, that is what the principal wants to do. A reference to an
     * Expression evaluated for each message, such as a CedarEntityUidExpression, that yields a Cedar EntityUID or a
     * String with an entity UID in Cedar syntax (the entity type, two colons and the identifier in double quotes),
     * usually of the entity type Action. The schema must declare the action. Any other result, a String that is not an
     * entity UID, or a failing expression gives the ERROR outcome.
     */
    public void setAction(Expression action) {
        this.action = action;
    }

    public Expression getResource() {
        return resource;
    }

    /**
     * The resource of the Cedar authorization request, that is what the principal wants to act on. A reference to an
     * Expression evaluated for each message, such as a CedarEntityUidExpression, that yields a Cedar EntityUID or a
     * String with an entity UID in Cedar syntax (the entity type, two colons and the identifier in double quotes). Any
     * other result, a String that is not an entity UID, or a failing expression gives the ERROR outcome.
     */
    public void setResource(Expression resource) {
        this.resource = resource;
    }

    public Expression getContext() {
        return context;
    }

    /**
     * The context of the Cedar authorization request: more request data that the policies read as context, such as the
     * source IP address or the time. A reference to an Expression evaluated for each message that yields a Map or a
     * POJO, which is converted to a Cedar record with the JSON mapping of Cedar Java: a String is a string, a whole
     * number a Long, a Collection a set, a nested Map or POJO a record, and a Cedar Java value such as an EntityUID,
     * IpAddress or Decimal an entity reference or extension value of that type. Cedar has no floating-point numbers, so
     * a number with a fractional part gives the ERROR outcome rather than being truncated to a whole number: use a
     * whole number or a Decimal. When not set, the context is empty; the body and the headers are never added on their
     * own. A null result, a result that cannot be converted, a context larger than maxResourceSize, or a context that
     * does not match the type the schema declares for the action gives the ERROR outcome.
     */
    public void setContext(Expression context) {
        this.context = context;
    }

    public CedarEntityProvider getEntityProvider() {
        return entityProvider;
    }

    /**
     * A CedarEntityProvider that returns, for each message, the Cedar entities JSON (the format of entitiesResource) of
     * the entities this request needs in addition to the static entities, such as the attributes and parents of the
     * principal or the resource loaded from a store. They are added to the static entities for this message only and
     * validated against the schema. A provider that throws an exception, or returns null, more than maxResourceSize
     * bytes, JSON that is malformed, carries a number with a fractional part, or does not match the schema, or an
     * entity UID that is already defined gives the ERROR outcome. The provider owns its I/O timeouts and caching: Camel
     * neither limits how long it runs nor checks how current its data is.
     */
    public void setEntityProvider(CedarEntityProvider entityProvider) {
        this.entityProvider = entityProvider;
    }

    public boolean isStrict() {
        return strict;
    }

    /**
     * Whether a decision with evaluation errors gives the ERROR outcome. Cedar skips a policy whose evaluation fails
     * (for example on an attribute that an entity does not have) and decides with the other policies, so an erroneous
     * forbid policy can let a permit policy allow the request. When enabled (the default), any evaluation error gives
     * the ERROR outcome, whatever the engine decision (allow or deny). When disabled, the engine decision is the
     * outcome (ALLOW or DENY) and the errors are kept only as diagnostics in the result; disable it only when the
     * skip-on-error semantics of Cedar are intended. A request that fails validation or cannot be evaluated gives the
     * ERROR outcome in both cases. The CedarSecurityPolicy rejects ERROR like DENY.
     */
    public void setStrict(boolean strict) {
        this.strict = strict;
    }

    public int getMaxResourceSize() {
        return maxResourceSize;
    }

    /**
     * The maximum size, in bytes, of each of the policies, schema and entities resources, of the context (measured as
     * Cedar JSON) and of the entities JSON that the entityProvider returns for one message. A larger resource fails the
     * start, or fails a reload, which keeps the active revision; a larger context or provider result gives the ERROR
     * outcome. Must be between 1 and 2147483646, otherwise the start fails.
     */
    public void setMaxResourceSize(int maxResourceSize) {
        this.maxResourceSize = maxResourceSize;
    }
}
